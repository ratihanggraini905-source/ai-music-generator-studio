FROM nvidia/cuda:12.8.1-cudnn-runtime-ubuntu24.04

ENV DEBIAN_FRONTEND=noninteractive \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    ACE_CONFIG=acestep-v15-turbo \
    ACE_LM_MODEL=acestep-5Hz-lm-0.6B \
    ACE_LM_BACKEND=pt \
    ACE_PROJECT_ROOT=/srv/music-api/ACE-Step-1.5 \
    ACE_CHECKPOINT_DIR=/srv/music-api/ACE-Step-1.5/checkpoints

RUN apt-get update && apt-get install -y --no-install-recommends \
    python3 python3-venv git ffmpeg libsndfile1 curl ca-certificates \
    && rm -rf /var/lib/apt/lists/*

COPY requirements.txt /tmp/backend-requirements.txt
RUN curl -LsSf https://astral.sh/uv/install.sh | sh
ENV PATH="/root/.local/bin:$PATH"

WORKDIR /srv/music-api
RUN git clone --depth 1 https://github.com/ACE-Music/ACE-Step-1.5.git /srv/music-api/ACE-Step-1.5 \
    && uv venv --python python3 /opt/ace-venv \
    && uv pip install --python /opt/ace-venv/bin/python -e /srv/music-api/ACE-Step-1.5 \
    && uv pip install --python /opt/ace-venv/bin/python -r /tmp/backend-requirements.txt

COPY main.py /srv/music-api/backend/main.py
COPY start.sh /srv/music-api/backend/start.sh
RUN chmod +x /srv/music-api/backend/start.sh \
    && mkdir -p /srv/music-api/ACE-Step-1.5/checkpoints /srv/music-api/backend/outputs /srv/music-api/backend/uploads

WORKDIR /srv/music-api/backend
ENV PATH="/opt/ace-venv/bin:$PATH" \
    PYTHONPATH="/srv/music-api/ACE-Step-1.5"

EXPOSE 8000
CMD ["/srv/music-api/backend/start.sh"]
