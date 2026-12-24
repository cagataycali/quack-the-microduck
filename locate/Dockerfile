# LocateAnything-3B for NVIDIA GPUs. The model itself is not in this image: see README.md for its license.
FROM python:3.12-slim-trixie
COPY requirements.txt /tmp/
# Only ready-made wheels, so that no package runs a setup script.
RUN pip install --no-cache-dir --only-binary :all: -r /tmp/requirements.txt
# A new volume takes over the owner of this folder.
RUN mkdir -p /run/locate && chown 10001:10001 /run/locate
COPY stubs /opt/stubs
COPY *.py /opt/locate/
ENV PYTHONPATH=/opt/stubs PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 TOKENIZERS_PARALLELISM=false \
    NVIDIA_VISIBLE_DEVICES=all NVIDIA_DRIVER_CAPABILITIES=compute,utility \
    HF_HUB_OFFLINE=1 HF_HOME=/tmp/hf HF_MODULES_CACHE=/tmp/hf/modules HOME=/tmp USER=locate
WORKDIR /opt/locate
USER 10001:10001
CMD ["python", "server.py"]
