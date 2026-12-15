# GPU server image: install CUDA-compatible PyTorch first, then ACE-Step 1.5.
FROM nvidia/cuda:12.6.3-cudnn-runtime-ubuntu22.04
ENV DEBIAN_FRONTEND=noninteractive PYTHONUNBUFFERED=1
RUN apt-get update && apt-get install -y python3 python3-pip python3-venv git ffmpeg libsndfile1 && rm -rf /var/lib/apt/lists/*
WORKDIR /srv/music-api
COPY requirements.txt .
RUN python3 -m pip install --upgrade pip && python3 -m pip install -r requirements.txt
# ACE-Step weights are downloaded on first initialization; persist /srv/music-api/checkpoints.
COPY . .
EXPOSE 8000
CMD ["python3", "-m", "uvicorn", "main:app", "--host", "0.0.0.0", "--port", "8000"]
