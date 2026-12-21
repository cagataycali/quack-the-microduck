import asyncio
import contextlib
import hashlib
import json
import math
import re
import sys
import time
from dataclasses import dataclass
from pathlib import Path
from urllib.parse import quote

import httpx

from .protocol import SOUNDS, TRACKS, Refused

HUB = "https://huggingface.co"
FEED = "https://pollen-robotics.com/data/microduck-policies.json"
PREVIEWS = HUB + "/datasets/pollen-robotics/robot-previews/resolve/main/"
SEARCH = "microduck"
# Manifests read from Hugging Face at the same time while a search pages through repositories.
READ_AT_ONCE = 12
OFFICIAL = "pollen-robotics/microduck-policies"
REPO = re.compile(r"[A-Za-z0-9][\w.-]{0,95}/[A-Za-z0-9][\w.-]{0,95}")
COMMIT = re.compile(r"[0-9a-f]{40}")
FILE = re.compile(r"[A-Za-z0-9][\w.-]{0,120}\.onnx")
INHERITED = ("schema_version", "model_api", "obs_len", "action_len", "robot")
SHAPES = ((61, 14), (65, 15))
TAKEN = {"sit", "stand", "wait", "stop", "sit_toggle", *SOUNDS, *TRACKS}
LISTING_AGE = 600
MANIFEST_BYTES, WEIGHT_BYTES = 256 << 10, 8 << 20
HOLD = 4.0


def line(text, limit):
    text = " ".join(str(text or "").split())
    text = "".join(ch for ch in text if ch.isprintable())
    return text if len(text) <= limit else text[: limit - 1].rstrip() + "…"


def preview_index(data):
    clips = {}
    for item in data["items"]:
        repo, sha = item.get("id"), item.get("sha")
        files = item.get("files")
        if (
            not isinstance(repo, str)
            or not REPO.fullmatch(repo)
            or ".." in repo
            or not isinstance(sha, str)
            or not COMMIT.fullmatch(sha)
            or item.get("status") not in ("ok", "author-video")
            or not isinstance(files, dict)
        ):
            continue
        stem = repo.replace("/", "--") + "/" + sha[:7]
        if files.get("mp4") != stem + ".mp4":
            continue
        url = PREVIEWS + "microduck/policies/" + stem
        clips[repo] = {
            "video": url + ".mp4",
            "poster": url + ".jpg" if files.get("poster") == stem + ".jpg" else "",
            "webm": url + ".webm" if files.get("webm") == stem + ".webm" else "",
            "sha": sha,
            "authorVideo": item["status"] == "author-video",
        }
    if not clips:
        raise ValueError
    return clips


def number(value, low, high):
    return (
        float(value)
        if type(value) in (int, float) and math.isfinite(value) and low <= value <= high
        else None
    )


def triple(value):
    if isinstance(value, list) and len(value) == 3 and all(number(v, -5, 5) is not None for v in value):
        return tuple(float(v) for v in value)
    return None


def label(name):
    words = re.sub(r"[-_]+", " ", name).strip()
    return words[:1].upper() + words[1:]


@dataclass(frozen=True)
class Policy:
    repo: str
    file: str
    sha: str
    name: str
    about: str = ""
    kind: str = ""
    slot: str = ""
    encoding: str = "constant"
    seconds: float | None = None
    unwind: float = 0
    idle: tuple = (0, 0, 0)
    command: tuple = (0, 0, 0)
    phase: float | None = None
    scale: float | None = None
    seated: bool = False
    likes: int = 0
    problem: str = ""
    mode: str = "walk"
    slot_compatible: bool = False

    def fits(self, slot, mode):
        if not self.slot_compatible or self.mode != mode:
            return False
        if self.slot != slot:
            return False
        if slot in ("stand", "walk"):
            return self.kind in ("", "perpetual") and self.seconds is None and self.encoding == "constant"
        if slot == "sitstand":
            return self.encoding == "posture_flag"
        if slot == "ground_pick":
            return self.encoding == "phase" and self.phase is not None
        return self.encoding == "constant" and self.seconds is not None

    @property
    def id(self):
        return f"{self.repo}#{self.file}"

    @property
    def official(self):
        return self.repo == OFFICIAL

    def public(self):
        return {
            "id": self.id,
            "sha": self.sha,
            "name": self.name,
            "label": label(self.name),
            "about": self.about,
            "author": self.repo.split("/")[0],
            "url": f"{HUB}/{self.repo}/tree/{self.sha}",
            "likes": self.likes,
            "slot": self.slot,
            "mode": self.mode,
            "official": self.official,
            "seconds": self.seconds,
            "seated": self.seated,
            "command": list(self.command),
            "problem": self.problem,
        }


def read(fields, repo, file, sha, likes=0):
    command = fields.get("command") if isinstance(fields.get("command"), dict) else {}
    robot = fields.get("robot") if isinstance(fields.get("robot"), dict) else {}
    stem = re.sub(r"\.onnx$", "", file)
    raw = fields.get("name") or (stem if stem != "policy" else repo.split("/")[1])
    name = re.sub(r"[^a-z0-9_]+", "-", line(raw, 60).lower()).strip("-_")
    name = re.sub(r"^microduck-", "", name)[:40].strip("-_") or "move"
    encoding = line(command.get("encoding") or "constant", 20)
    kind, mode = line(fields.get("kind"), 20), line(fields.get("mode") or "walk", 20)
    arena = fields.get("arena")
    if isinstance(robot.get("accessories"), list) and "rollers" in robot["accessories"]:
        mode = "roller"
    if isinstance(arena, dict) and str(arena.get("event")).startswith("roller-"):
        mode = "roller"
    sizes = (fields.get("obs_len", 61), fields.get("action_len", 14))
    problem = ""
    if robot.get("model", "microduck") != "microduck":
        problem = f"Made for {line(robot['model'], 30)}"
    elif robot.get("hardware_modifications_required"):
        problem = "Requires modified hardware"
    elif fields.get("model_api", 1) not in (1, 2, 3):
        problem = "Unsupported model API"
    elif sizes not in SHAPES:
        problem = "Made for another version of the robot"
    compatible = not problem
    if not problem and (encoding not in ("constant", "phase") or kind == "scripted"):
        problem = "The robot runs this one by itself"
    elif not problem and encoding == "phase" and repo != OFFICIAL:
        problem = "Needs a command that a move cannot send"
    phase = number(command.get("period_s"), 0.2, 60) if encoding == "phase" else None
    seconds = number(fields.get("duration_s"), 0.1, 60)
    if encoding == "phase" and phase and seconds is None:
        seconds = phase * (number(command.get("end_phase"), 0, 1) or 1)
    if mode != "walk" and not problem:
        problem = f"Only for {mode} mode"
    slot = line(fields.get("slot"), 20)
    if not slot and repo == OFFICIAL:
        if encoding == "posture_flag":
            slot = "sitstand"
        elif encoding == "phase":
            slot = "ground_pick"
        elif kind == "perpetual":
            slot = {
                "velstand": "walk",
                "alpha_walking": "walk",
                "roller": "walk",
                "alpha_stand": "stand",
            }.get(stem, "")
        elif kind == "episodic":
            slot = name
    return Policy(
        repo,
        file,
        sha,
        name,
        line(fields.get("description"), 240),
        kind,
        slot,
        encoding,
        seconds,
        number(fields.get("unwind_s"), 0, 10) or 0,
        triple(command.get("idle")) or (0, 0, 0),
        triple(command.get("active")) or (0, 0, 0),
        phase,
        number(fields.get("action_scale"), 0.05, 2),
        str(fields.get("entry_pose") or "").strip().lower() in ("seated", "sitting"),
        likes,
        problem,
        mode,
        compatible,
    )


def word_stem(word):
    return re.sub(r"(?:ing|ed|s)$", "", word) if len(word) > 4 else word


class Library:
    def __init__(self, folder: Path, transport=None):
        self.folder = folder / "policies"
        self.http = httpx.AsyncClient(
            base_url=HUB,
            transport=transport,
            follow_redirects=True,
            max_redirects=4,
            timeout=httpx.Timeout(20, connect=8),
            headers={"User-Agent": "quack-the-microduck"},
            event_hooks={"request": [self.only_the_hub]},
        )
        self.clip_lock = asyncio.Lock()
        self.clips = {}
        self.clips_at = -math.inf
        self.gallery_lock = asyncio.Lock()
        self.feed = None
        self.refreshed = -math.inf
        self.transport = transport
        self.resolved = {}
        self.listing, self.listed = {}, -math.inf
        self.listing_lock, self.fetching, self.rehearsing = (
            asyncio.Lock(),
            asyncio.Semaphore(8),
            asyncio.Semaphore(1),
        )

    @staticmethod
    async def only_the_hub(request):
        host = request.url.host
        if request.url.scheme != "https" or not (
            host == "huggingface.co" or host.endswith((".huggingface.co", ".hf.co"))
        ):
            raise Refused("Hugging Face sent the download somewhere unexpected")

    async def get(self, url, limit, query=None):
        try:
            async with self.fetching, self.http.stream("GET", url, params=query) as answer:
                if answer.status_code in (401, 403, 404):
                    raise Refused("That policy is not public on Hugging Face")
                if answer.status_code == 429:
                    raise Refused("Hugging Face is busy. Try again in a minute.")
                if answer.status_code != 200:
                    raise Refused(f"Hugging Face answered {answer.status_code}. Try again later.")
                body = bytearray()
                async for part in answer.aiter_bytes():
                    body += part
                    if len(body) > limit:
                        raise Refused("That file is too large for a MicroDuck policy")
                return bytes(body), answer.links.get("next", {}).get("url")
        except httpx.HTTPError:
            raise Refused("Cannot reach Hugging Face from this server") from None

    async def replay(self, repo):
        try:
            data, _ = await self.get("/api/models/" + repo, 2 << 20)
            row = json.loads(data)
            sha = row.get("sha")
            files = [f.get("rfilename") for f in row["siblings"]]
            if (
                row.get("id") == repo
                and not row.get("gated")
                and COMMIT.fullmatch(sha)
                and "replay.mp4" in files
            ):
                return repo, {
                    "video": f"{HUB}/{repo}/resolve/{sha}/replay.mp4",
                    "authorVideo": True,
                    "poster": "",
                    "sha": sha,
                }
        except (Refused, ValueError, KeyError, TypeError, AttributeError):
            pass

    async def previews(self):
        async with self.clip_lock:
            if time.monotonic() - self.clips_at < LISTING_AGE:
                return self.clips
            try:
                data, _ = await self.get(PREVIEWS + "microduck/policies/index.json", 8 << 20)
                clips = preview_index(json.loads(data))
            except (Refused, ValueError, KeyError, TypeError, AttributeError):
                return self.clips
            with contextlib.suppress(Refused):
                feed = await self.gallery()
                missing = [c["id"] for c in feed["policies"] if not c["video"] and c["id"] not in clips]
                for entry in await asyncio.gather(*(self.replay(repo) for repo in missing[:12])):
                    if entry:
                        clips[entry[0]] = entry[1]
            self.clips, self.clips_at = clips, time.monotonic()
            return clips

    async def gallery(self):
        async with self.gallery_lock:
            if time.monotonic() - self.refreshed < LISTING_AGE:
                return self.feed
            try:
                async with (
                    httpx.AsyncClient(transport=self.transport, timeout=12) as client,
                    client.stream("GET", FEED) as response,
                ):
                    response.raise_for_status()
                    body = bytearray()
                    async for part in response.aiter_bytes():
                        body.extend(part)
                        if len(body) > 4 << 20:
                            raise ValueError
                data = json.loads(body)
                cards = {}
                for row in data["policies"]:
                    if not isinstance(row, dict) or not REPO.fullmatch(str(row.get("id"))):
                        continue
                    repo = row["id"]
                    preview = row.get("preview") or {}
                    clip = str(preview.get("mp4")) if isinstance(preview, dict) else ""
                    folder = "microduck/policies/" + repo.replace("/", "--") + "/"
                    video = (
                        PREVIEWS + clip
                        if clip.startswith(folder)
                        and re.fullmatch(r"[\w.-]+\.mp4", clip[len(folder) :])
                        and ".." not in clip
                        else ""
                    )
                    poster = clip.removesuffix(".mp4") + ".jpg"
                    cards[repo] = {
                        "id": repo,
                        "description": line(row.get("description"), 320),
                        "event": line(row.get("event"), 60),
                        "rollers": bool(row.get("rollers")),
                        "mods": bool(row.get("hardwareMods")),
                        "license": line(row.get("license"), 60),
                        "likes": row.get("likes") if type(row.get("likes")) is int else 0,
                        "downloads": row.get("downloads") if type(row.get("downloads")) is int else 0,
                        "modified": line(row.get("lastModified"), 40),
                        "video": video,
                        "poster": PREVIEWS + poster if video and preview.get("poster") == poster else "",
                        "authorVideo": bool(video and preview.get("author")),
                        "simulator": HUB
                        + "/spaces/pollen-robotics/microduck-simulator?move="
                        + quote(repo, safe=""),
                    }
                if not cards:
                    raise ValueError
            except (httpx.HTTPError, ValueError, KeyError, TypeError):
                if self.feed:
                    return {**self.feed, "stale": True}
                raise Refused("Pollen’s gallery is unavailable. Try Hub search.") from None
            self.refreshed = time.monotonic()
            self.feed = {
                "policies": list(cards.values()),
                "generated": line(data.get("generatedAt"), 40),
                "stale": False,
            }
            return self.feed

    async def repos(self):
        async with self.listing_lock:
            if time.monotonic() - self.listed < LISTING_AGE:
                return self.listing
            url, query, found, read = (
                "/api/models",
                {"search": SEARCH, "full": "true", "limit": 1000},
                {},
                set(),
            )
            try:
                while url and url not in read:
                    read.add(url)
                    body, url = await self.get(url, 16 << 20, query)
                    found |= self.listed_in(body)
                    query = None
            except Refused:
                if not self.listing:
                    raise
                return self.listing
            self.listing, self.listed = found, time.monotonic()
            return found

    @staticmethod
    def listed_in(body):
        try:
            data = json.loads(body)
            rows = [data] if isinstance(data, dict) else [row for row in data if isinstance(row, dict)]
        except (ValueError, TypeError):
            raise Refused("Hugging Face sent an unexpected answer") from None
        found = {}
        for row in rows:
            files = [str(s.get("rfilename")) for s in row.get("siblings") or [] if isinstance(s, dict)]
            networks = [f for f in files if FILE.fullmatch(f)]
            if (
                REPO.fullmatch(str(row.get("id")))
                and COMMIT.fullmatch(str(row.get("sha")))
                and networks
                and "manifest.json" in files
                and not row.get("gated")
            ):
                found[row["id"]] = {
                    "sha": row["sha"],
                    "networks": networks,
                    "videos": [f for f in files if re.fullmatch(r"[\w.-]+\.mp4", f) and ".." not in f],
                    "likes": row["likes"] if type(row.get("likes")) is int else 0,
                    "downloads": row["downloads"] if type(row.get("downloads")) is int else 0,
                    "words": " ".join([row["id"], *map(str, row.get("tags") or [])]).lower(),
                }
        return found

    def video(self, policy):
        for row in (self.resolved.get(policy.repo), self.listing.get(policy.repo)):
            if not row or row["sha"] != policy.sha:
                continue
            names = [policy.file.removesuffix(".onnx")]
            if len(row["networks"]) == 1:
                names.extend(("replay", "preview", "demo"))
            for name in names:
                if name + ".mp4" in row.get("videos", []):
                    return f"{HUB}/{policy.repo}/resolve/{policy.sha}/{name}.mp4"
        return ""

    async def resolve(self, repo):
        if not REPO.fullmatch(repo):
            raise Refused("Use a public Hugging Face owner/repository")
        body, _ = await self.get(f"/api/models/{repo}", 2 << 20)
        row = self.listed_in(body).get(repo)
        if not row:
            raise Refused(
                "This repository needs a public manifest.json and a root ONNX file. Open it on the Hub for details."
            )
        if len(self.resolved) >= 1024:
            self.resolved.pop(next(iter(self.resolved)))
        self.resolved[repo] = row
        return await self.policies(repo, row["sha"])

    async def policies(self, repo, sha=None):
        if not REPO.fullmatch(repo) or sha and not COMMIT.fullmatch(sha):
            raise Refused("That is not a policy from the list")
        row = self.resolved.get(repo) if sha else None
        if not row or row["sha"] != sha:
            row = (await self.repos()).get(repo, {})
        sha = sha or row.get("sha")
        if not sha:
            raise Refused("No public MicroDuck policy there")
        saved = self.folder / f"{repo.replace('/', '--')}--{sha}.manifest.json"
        if saved.exists():
            body = saved.read_bytes()
        else:
            body, _ = await self.get(f"/{repo}/resolve/{sha}/manifest.json", MANIFEST_BYTES)
        try:
            manifest = json.loads(body)
            entries = manifest.get("policies")
        except (ValueError, AttributeError):
            raise Refused("That policy has no readable manifest") from None
        if not saved.exists():
            self.save(saved, body)
        likes = row.get("likes", 0)
        if isinstance(entries, list):
            shared = {key: manifest[key] for key in INHERITED if key in manifest}
            return [
                read({**shared, **e}, repo, e["file"], sha, likes)
                for e in entries
                if isinstance(e, dict) and isinstance(e.get("file"), str) and FILE.fullmatch(e["file"])
            ]
        if entries is not None:
            raise Refused("This multi-network layout needs its own controller")
        networks = row.get("networks") or ["policy.onnx"]
        named = manifest.get("policy_file")
        if named and named not in networks:
            raise Refused(f"The manifest names {line(named, 60)}, which is not in the repository")
        if len(networks) > 1 and not named:
            # Like the robot's own updater, never guess: the wrong one would run on a real robot.
            raise Refused(
                f"It has {len(networks)} networks ({', '.join(sorted(networks)[:4])}). "
                "Name the move's one in the manifest's policy_file."
            )
        file = named or networks[0]
        return [read(manifest, repo, file, sha, likes)]

    async def search(self, text="", limit=12, *, slot="", mode="walk"):
        return (await self.page(text, limit, slot=slot, mode=mode))[0]

    async def page(self, text="", limit=12, *, slot="", mode="walk", skip=0):
        """The policies that match, best first: `limit` of them after the first `skip`, and whether more
        follow. Usable ones come before those that cannot run. Repositories are read in rank order only
        as far as the page needs, so a long list costs nothing until someone pages through it."""
        if REPO.fullmatch(text):
            options = [p for p in await self.resolve(text) if not slot or p.fits(slot, mode)]
            return options[skip : skip + limit], len(options) > skip + limit
        repos = await self.repos()
        words = [
            word_stem(w)
            for w in re.findall(r"[a-z0-9]+", text.lower())
            if w not in ("microduck", "a", "the")
        ]

        def rank(repo):
            row = repos[repo]
            hits = sum(word in row["words"] for word in words)
            return -hits, repo != OFFICIAL, -row["likes"], -row["downloads"], repo

        chosen = [
            r for r in sorted(repos, key=rank) if not words or any(w in repos[r]["words"] for w in words)
        ]
        chosen = list(dict.fromkeys([*([OFFICIAL] if OFFICIAL in repos else []), *chosen]))
        wanted = skip + limit + 1
        usable, broken = [], []
        for at in range(0, len(chosen), READ_AT_ONCE):
            batch = chosen[at : at + READ_AT_ONCE]
            answers = await asyncio.gather(*(self.policies(repo) for repo in batch), return_exceptions=True)
            for repo, answer in zip(batch, answers, strict=True):
                if isinstance(answer, BaseException):
                    if not isinstance(answer, Refused):
                        raise answer
                    if not slot:
                        name = re.sub(r"^microduck-", "", repo.split("/")[1].lower())
                        broken.append(Policy(repo, "", repos[repo]["sha"], name, problem=str(answer)))
                    continue
                for policy in answer:
                    own = f"{policy.repo} {policy.name} {policy.about}".lower()
                    if slot:
                        if not policy.fits(slot, mode) or words and not any(w in own for w in words):
                            continue
                    elif policy.official and (
                        policy.problem or not policy.seconds or words and not any(w in own for w in words)
                    ):
                        continue
                    (broken if policy.problem else usable).append(policy)
            if len(usable) >= wanted:
                break
        found = usable + broken
        return found[skip : skip + limit], len(found) > skip + limit

    async def find(self, key, sha=None):
        repo, _, file = key.strip().partition("#")
        options = await self.policies(repo, sha)
        chosen = [p for p in options if p.file == file] if file else options
        if len(chosen) != 1:
            raise Refused("Choose one policy from that set" if chosen or options else "No policy there")
        return chosen[0]

    async def official(self):
        return await self.policies(OFFICIAL)

    def save(self, path, body):
        path.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
        part = path.with_suffix(path.suffix + ".part")
        part.write_bytes(body)
        part.replace(path)

    async def weights(self, policy):
        path = self.folder / f"{policy.repo.replace('/', '--')}--{policy.sha}--{policy.file}"
        if not path.exists():
            body, _ = await self.get(f"/{policy.repo}/resolve/{policy.sha}/{policy.file}", WEIGHT_BYTES)
            self.save(path, body)
        return path

    async def rehearse(self, policy, seconds=None, command=None):
        seconds = policy.seconds or seconds or HOLD
        command = command or policy.command
        official = await self.official()
        stand = min(
            (p for p in official if p.slot == "walk" and not p.problem),
            key=lambda p: p.file != "velstand.onnx",
            default=None,
        )
        seat = next((p for p in official if p.encoding == "posture_flag"), None)
        if not stand or not seat:
            raise Refused("The official set has no standing policy to rehearse with")
        job = {
            "seated": policy.seated,
            "seconds": seconds,
            "unwind_s": policy.unwind,
            "twist": command,
            "idle": policy.idle,
            "phase": policy.phase,
            "scale": policy.scale,
        }
        about = json.dumps([5, policy.id, policy.sha, stand.id, stand.sha, seat.id, job], sort_keys=True)
        key = hashlib.sha256(about.encode()).hexdigest()[:24]
        if known := self.saved(key):
            return known
        paths = await asyncio.gather(*(self.weights(p) for p in (policy, stand, seat)))
        job |= dict(zip(("policy", "stand", "seat"), map(str, paths), strict=True))
        answer = await self.run(job)
        if "error" in answer:
            raise Refused(f"That policy did not load: {line(answer['error'], 160)}")
        answer["key"] = key
        self.save(self.folder / f"run-{key}.json", json.dumps(answer, separators=(",", ":")).encode())
        return answer

    def saved(self, key):
        with contextlib.suppress(OSError, ValueError):
            return json.loads((self.folder / f"run-{key}.json").read_bytes())
        return None

    async def run(self, job):
        async with self.rehearsing:
            process = await asyncio.create_subprocess_exec(
                sys.executable,
                "-I",
                str(Path(__file__).with_name("rehearse.py")),
                env={"OMP_NUM_THREADS": "1"},
                stdin=asyncio.subprocess.PIPE,
                stdout=asyncio.subprocess.PIPE,
                stderr=asyncio.subprocess.DEVNULL,
            )
            try:
                async with asyncio.timeout(60):
                    out, _ = await process.communicate(json.dumps(job).encode())
                return json.loads(out)
            except TimeoutError:
                raise Refused("The rehearsal took too long") from None
            except ValueError:
                return {"error": "the rehearsal stopped early"}
            finally:
                if process.returncode is None:
                    process.kill()
                    await process.wait()

    async def close(self):
        await self.http.aclose()
