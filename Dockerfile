FROM node:24-bookworm-slim AS web
WORKDIR /build
COPY frontend/package*.json ./
RUN npm ci --no-fund --no-audit
COPY frontend ./
RUN npm run build

FROM debian:bookworm-slim AS bluetooth
RUN apt-get update && apt-get install -y --no-install-recommends xdg-dbus-proxy && \
    rm -rf /var/lib/apt/lists/* && install -d -o nobody -g nogroup /run/duck
USER nobody
CMD ["sh", "-c", "rm -f /run/duck/bus; umask 0; exec xdg-dbus-proxy unix:path=/run/dbus/system_bus_socket /run/duck/bus --filter --talk=org.bluez"]

FROM python:3.12-slim-bookworm
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 DUCK_DATA=/data HOME=/tmp
WORKDIR /opt/duck
COPY requirements.txt requirements-robot.txt ./
RUN pip install --no-cache-dir -r requirements-robot.txt && pip check && \
    python -c 'import aiortc, noise.connection, fido2.server, strands, PIL.Image, mujoco, onnxruntime' && \
    groupadd --gid 10001 duck && useradd --uid 10001 --gid duck --no-create-home duck && \
    install -d -m 700 -o duck -g duck /data
COPY app ./app
COPY licenses ./licenses
COPY LICENSE ./
COPY --from=web /build/dist ./frontend/dist
RUN chmod -R u=rwX,go=rX app licenses LICENSE frontend/dist
USER 10001:10001
RUN python - <<'ASSETS'
from pathlib import Path
from app.protocol import SOUNDS, TRACKS

assert TRACKS, "No expression tracks loaded"
assets = [Path("app/physics/duck.xml"), Path("app/physics/servos.json")]
assets.extend(Path(f"app/emotions/{name}.wav") for name in TRACKS)
assets.extend(Path(f"app/sounds/{name}-{i}.wav") for name in SOUNDS for i in range(2))
for asset in assets:
    with asset.open("rb") as stream:
        assert stream.read(1), asset
ASSETS
CMD ["python", "-m", "app"]
