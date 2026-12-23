import asyncio
import hashlib
import re
import tempfile
from dataclasses import asdict, dataclass
from pathlib import Path
from zipfile import ZipFile

from pydantic import BaseModel, ConfigDict, SecretStr, field_validator

from .protocol import Refused


class Destination(BaseModel):
    model_config = ConfigDict(strict=True, extra="forbid")
    repo: str
    count: int
    token: SecretStr
    create: bool = False
    public: bool = False
    id: str = ""
    duck: str = ""
    outcome: str = ""
    q: str = ""

    @field_validator("repo")
    @classmethod
    def repository(cls, value):
        value = value.strip().removeprefix("https://huggingface.co/datasets/").rstrip("/")
        if (
            not re.fullmatch(r"[\w-]+/[\w][\w.-]{0,95}", value, re.ASCII)
            or ".." in value
            or "--" in value
            or value.endswith((".", ".git", "-"))
        ):
            raise ValueError
        return value

    @field_validator("token")
    @classmethod
    def secret(cls, value):
        if not re.fullmatch(r"hf_[a-zA-Z0-9]+", value.get_secret_value()):
            raise ValueError
        return value


@dataclass
class Progress:
    repo: str = ""
    total: int = 0
    checked: int = 0
    changed: int = 0
    running: bool = False
    error: str = ""

    def view(self):
        return asdict(self)


def client(token):
    from huggingface_hub import HfApi

    return HfApi(endpoint="https://huggingface.co", token=token)


def same(source, remote):
    if not remote:
        return False
    if getattr(remote, "lfs", None):
        return source.upload_info.sha256.hex() == remote.lfs.sha256
    digest = hashlib.sha1(f"blob {source.upload_info.size}\0".encode(), usedforsecurity=False)
    with source.as_file() as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest() == getattr(remote, "blob_id", None)


def transfer(path, ids, form, progress, share=()):
    from huggingface_hub import CommitOperationAdd
    from huggingface_hub.errors import RepositoryNotFoundError

    from .dataset import archive

    api = client(form.token.get_secret_value())
    target = {"repo_id": form.repo, "repo_type": "dataset"}
    try:
        api.repo_info(**target, timeout=15)
    except RepositoryNotFoundError:
        if not form.create:
            raise Refused("Dataset not found. Check access or choose Create private dataset.") from None
        api.create_repo(**target, private=True, exist_ok=False)
    for start in range(0, len(ids), 8):
        batch = ids[start : start + 8]
        with tempfile.TemporaryDirectory(prefix=".duck-sync-", dir=path.parent) as root:
            files = {}
            for key in batch:
                if not re.fullmatch("[a-f0-9]{24}", key):
                    raise Refused("Invalid run identifier.")
                packed = Path(root) / (key + ".zip")
                with packed.open("wb") as out:
                    for part in archive(path, [key], share):
                        out.write(part)
                with ZipFile(packed) as src:
                    trace = f"episodes/{key}/ecot.json"
                    if trace not in src.namelist():
                        raise Refused("A run was removed. Refresh and sync again.")
                    for kind, suffix, content in (
                        ("runs", "zip", packed),
                        ("ecot", "jsonl", src.read(trace) + b"\n"),
                    ):
                        name = f"microduck/{kind}/{key[:2]}/{key}.{suffix}"
                        files[name] = CommitOperationAdd(path_in_repo=name, path_or_fileobj=content)
            info = api.repo_info(**target, timeout=15)
            if info.id.lower() != form.repo.lower():
                raise Refused("This dataset moved. Enter its current name.")
            if info.private is not True and not form.public:
                raise Refused("This dataset is public. Confirm public sharing or choose a private dataset.")

            def changed(revision):
                remote = {
                    item.path: item
                    for item in api.get_paths_info(**target, paths=list(files), revision=revision)
                }
                return [op for name, op in files.items() if not same(op, remote.get(name))]

            additions = changed(info.sha)
            if additions:
                count = len({Path(op.path_in_repo).stem for op in additions})
                result = api.create_commit(
                    **target,
                    operations=additions,
                    parent_commit=info.sha,
                    commit_message=f"Sync {count} MicroDuck runs",
                )
                if changed(result.oid):
                    raise Refused("Hugging Face did not confirm every file. Sync again to retry.")
                progress.changed += count
            progress.checked += len(batch)


class Sync:
    def __init__(self):
        self.progress = Progress()
        self.task = None

    def start(self, path, ids, form, share=()):
        if self.progress.running:
            raise Refused("A dataset sync is already running.")
        if len(ids) != form.count:
            raise Refused("The run selection changed. Review the list and sync again.")
        if not ids:
            raise Refused("No completed runs match this selection.")
        self.progress = Progress(repo=form.repo, total=len(ids), running=True)
        self.task = asyncio.create_task(self.run(path, ids, form, share))
        return self.progress.view()

    async def run(self, path, ids, form, share):
        try:
            await asyncio.to_thread(transfer, path, ids, form, self.progress, share)
        except Refused as exc:
            self.progress.error = str(exc)
        except Exception as exc:
            code = getattr(getattr(exc, "response", None), "status_code", 0)
            self.progress.error = {
                401: "Check your Hugging Face token.",
                403: "The token needs write access to this dataset.",
                409: "The dataset changed. Sync again to retry.",
                412: "The dataset changed. Sync again to retry.",
                429: "Hugging Face is busy. Try again later.",
            }.get(
                code, "Sync failed. Check the repository, write permissions and connection. You can retry."
            )
        finally:
            self.progress.running = False
