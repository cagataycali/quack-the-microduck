import re
import subprocess
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parent.parent
FENCE = re.compile(r"^```.*?^```", re.MULTILINE | re.DOTALL)
LINK = re.compile(r"\]\(([^)\s]+)[^)]*\)|(?:src|href|srcset)=\"([^\"]+)\"")


def documents():
    if not (ROOT / ".git").exists():
        pytest.skip("Needs a git checkout to tell the docs from ignored files")
    listed = subprocess.run(
        ["git", "ls-files", "--cached", "--others", "--exclude-standard", "--", "*.md"],
        cwd=ROOT,
        capture_output=True,
        text=True,
        check=True,
    ).stdout.split()
    return [ROOT / name for name in listed if (ROOT / name).exists()]


def anchors(path):
    seen, found = {}, set()
    for heading in re.findall(r"^#{1,6}\s+(.+)$", FENCE.sub("", path.read_text()), re.MULTILINE):
        slug = re.sub(r"[^\w\- ]", "", heading.strip().lower()).replace(" ", "-")
        count = seen.get(slug, 0)
        seen[slug] = count + 1
        found.add(slug if count == 0 else f"{slug}-{count}")
    return found


def test_every_docs_link_and_anchor_resolves():
    problems = []
    for doc in documents():
        for groups in LINK.findall(FENCE.sub("", doc.read_text())):
            link = groups[0] or groups[1]
            if re.match(r"^(https?:|mailto:)", link):
                continue
            target, _, fragment = link.partition("#")
            dest = (doc.parent / target).resolve() if target else doc
            if not dest.exists():
                problems.append(f"{doc.relative_to(ROOT)}: {link} is missing")
            elif fragment and dest.suffix == ".md" and fragment not in anchors(dest):
                problems.append(f"{doc.relative_to(ROOT)}: {link} has no such section")
    assert documents() and not problems, "\n".join(problems)
