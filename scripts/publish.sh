#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
repo=${REPO:?Set REPO=owner/repository}
printf '%s\n' "$repo" | grep -Eq '^[A-Za-z0-9_-]+/[A-Za-z0-9_.-]+$' || exit 1
url="https://github.com/$repo.git"
git rev-parse --verify refs/heads/main >/dev/null
if ! git remote get-url origin >/dev/null 2>&1; then
    git remote add origin "$url"
fi
case "$(git remote get-url --push origin)" in
    "$url"|"git@github.com:$repo.git") ;;
    *) echo "Check the origin remote. Expected $repo." >&2; exit 1 ;;
esac
if git ls-files | grep -Eq '(^|/)(instances|\.data|\.venv)/|(^|/)\.env$|\.(key|pem|db|token)$'; then
    echo 'Remove private deployment files from Git before publishing.' >&2
    exit 1
fi
if command -v gh >/dev/null; then
    if ! gh repo view "$repo" --json name >/dev/null 2>&1; then
        test "$(gh api user --jq .login)" = "${repo%/*}" || {
            echo 'Select the repository owner account in GitHub CLI.' >&2
            exit 1
        }
        gh repo create "$repo" --private --description 'One Strands dashboard per Pollen Robotics MicroDuck'
    fi
    git -c credential.https://github.com.helper= -c 'credential.https://github.com.helper=!gh auth git-credential' \
        push --set-upstream origin main
else
    if ! git ls-remote origin >/dev/null 2>&1; then
        echo "Create an empty private $repo or authenticate GitHub CLI, then run make publish." >&2
        exit 1
    fi
    git push --set-upstream origin main
fi
