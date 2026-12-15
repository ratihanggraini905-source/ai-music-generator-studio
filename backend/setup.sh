#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
python3 -m venv .venv
source .venv/bin/activate
python -m pip install --upgrade pip
# Install a CUDA 12.6 PyTorch build on a compatible NVIDIA Linux server.
python -m pip install torch torchvision torchaudio --index-url https://download.pytorch.org/whl/cu126
if [ ! -d ACE-Step-1.5 ]; then
  git clone --depth 1 https://github.com/ACE-Music/ACE-Step-1.5.git ACE-Step-1.5
fi
python -m pip install -e ./ACE-Step-1.5
python -m pip install -r requirements.txt
echo "Setup selesai. Jalankan: source .venv/bin/activate && uvicorn main:app --host 0.0.0.0 --port 8000"
