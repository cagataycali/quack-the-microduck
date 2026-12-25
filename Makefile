SHELL := /bin/sh
.DEFAULT_GOAL := help
ID ?= duck
PORT ?= 8098
MICRODUCK ?= ../microduck
PYTHON ?= python3.12
PY := .venv/bin/python
DUCK := python3 scripts/duck.py
WEB_FILES := $(shell find frontend/src frontend/public -type f) frontend/index.html frontend/tsconfig.json frontend/vite.config.ts

.PHONY: help setup install web start dev-api test e2e media webrtc protocol lint check docs-motion docs docs-serve init list up deploy tunnel token probe verify provision logs down publish
help: ## Show available commands
	@awk 'BEGIN { FS = ":.*?## " } /^[a-z-]+:.*?## / { printf "  %-15s %s\n", $$1, $$2 }' $(MAKEFILE_LIST)

$(PY):
	@if command -v uv >/dev/null; then uv venv --python 3.12 .venv; else $(PYTHON) -m venv .venv; fi

.venv/.base: requirements.txt requirements-robot.txt | $(PY)
	@if command -v uv >/dev/null; then uv pip install --python $(PY) -r requirements-robot.txt; else $(PY) -m pip install -r requirements-robot.txt; fi
	@touch $@

setup: .venv/.base web ## Install everything that the dashboard needs, and build its page

install: .venv/.base web ## Install what the tests need too
	@if command -v uv >/dev/null; then uv pip install --python $(PY) -r requirements-test.txt; else $(PY) -m pip install -r requirements-test.txt; fi

frontend/node_modules/.ready: frontend/package-lock.json frontend/package.json
	cd frontend && npm ci --no-audit --no-fund
	@touch $@

frontend/dist/.ready: frontend/node_modules/.ready $(WEB_FILES)
	cd frontend && npm run build
	@touch $@

web: frontend/dist/.ready ## Build the dashboard

start: setup ## Start the dashboard on this computer and open it, with a simulated duck
	$(PY) -m app --open --port $(PORT)

dev-api: .venv/.base ## Run the API for Vite (run npm run dev in frontend too)
	$(PY) -m app --vite --port 8098

test: web ## Run Python and frontend tests after make install
	$(PY) -m pytest -q
	cd frontend && npm test

e2e: web ## Run Chromium against the ASGI app, including a real WebAuthn flow
	cd frontend && npm run e2e

protocol: ## Check real JSON packets against a local MicroDuck checkout using Cargo
	MICRODUCK="$(MICRODUCK)" $(PY) -m pytest -q tests/upstream_protocol.py

media: ## Test encrypted H.264 and the control channel with in-memory datagrams
	$(PY) -m pytest -q tests/webrtc_loopback.py::test_in_memory

webrtc: ## Run WebRTC and live Thinker loopback tests with local sockets
	$(PY) -m pytest -q tests/webrtc_loopback.py tests/thinker_loopback.py

lint: ## Check Python and TypeScript style after make install
	$(PY) -m ruff check app tests scripts client locate
	$(PY) -m ruff format --check app tests scripts client locate
	cd frontend && npx --yes prettier@3.10.3 --check src tests

check: test e2e ## Run all offline test suites
	git diff --check

MKDOCS := NO_MKDOCS_2_WARNING=1 uv run --no-project --python 3.12 --with-requirements requirements-docs.txt mkdocs

# The site's 3D scenes play in the dashboard's own duck model and code, built into docs/assets/motion/.
docs-motion:
	@test -d frontend/node_modules || (cd frontend && npm ci)
	cd frontend && npm run docs

docs: docs-motion ## Build the documentation site into site/ and fail on any warning (needs uv and Node)
	@command -v uv >/dev/null || { echo "make docs needs uv: https://docs.astral.sh/uv/"; exit 1; }
	$(MKDOCS) build --strict

docs-serve: docs-motion ## Preview the documentation site on 127.0.0.1:8000 with live reload (needs uv and Node)
	@command -v uv >/dev/null || { echo "make docs-serve needs uv: https://docs.astral.sh/uv/"; exit 1; }
	$(MKDOCS) serve --strict

init: ## Create a profile for ID=duck or another name
	@$(DUCK) init "$(ID)"

list: ## Validate instance isolation and show public details only
	@$(DUCK) list

up: ## Build and start an authenticated local origin on the Linux host
	@$(DUCK) up "$(ID)"

tunnel: ## Enter a preconfigured tunnel token without shell history
	@$(DUCK) tunnel "$(ID)"

provision: ## Create the Cloudflare Tunnel and DNS record for ID
	@$(DUCK) provision "$(ID)"

deploy: ## Run the dashboard and its tunnel, then verify the public URL
	@$(DUCK) deploy "$(ID)"

probe: ## Read the running instance and robot state without issuing commands
	@$(DUCK) probe "$(ID)"

verify: ## Check HTTPS and anonymous access restrictions
	@$(DUCK) verify "$(ID)"

token: ## Print the recovery token to your private terminal
	@$(DUCK) token "$(ID)"

logs: ## Show recent container logs
	@$(DUCK) logs "$(ID)"

down: ## Stop one deployment and retain its data
	@$(DUCK) down "$(ID)"

publish: ## Push main to REPO=owner/repository, creating a private repository if needed
	@sh scripts/publish.sh
