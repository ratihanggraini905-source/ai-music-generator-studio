# NVIDIA GPU backend. Requires Docker with NVIDIA Container Toolkit on the host.
FROM nvidia/cuda:12.6.3-cudnn-runtime-ubuntu22.04
ENV DEBIAN_FRONTEND=noninteractive PYTHONUNBUFFERED=1 PIP_NO_CACHE_DIR=1
RUN apt-get update && apt-get install -y python3 python3-pip git ffmpeg libsndfile1 && rm -rf /var/lib/apt/lists/*
WORKDIR /srv/music-api
COPY requirements.txt .
RUN python3 -m pip install --upgrade pip \
 && python3 -m pip install torch torchvision torchaudio --index-url https://download.pytorch.org/whl/cu126 \
 && git clone --depth 1 https://github.com/ACE-Music/ACE-Step-1.5.git /srv/music-api/ACE-Step-1.5 \
 && python3 -m pip install -e /srv/music-api/ACE-Step-1.5 \
 && python3 -m pip install -r requirements.txt
COPY main.py .
RUN mkdir -p /srv/music-api/checkpoints /srv/music-api/outputs /srv/music-api/uploads
EXPOSE 8000
CMD ["python3", "-m", "uvicorn", "main:app", "--host", "0.0.0.0", "--port", "8000"]
