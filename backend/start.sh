#!/usr/bin/env bash
set -euo pipefail

ACE_REPO="${ACE_PROJECT_ROOT:-/srv/music-api/ACE-Step-1.5}"
CHECKPOINTS="${ACE_CHECKPOINT_DIR:-$ACE_REPO/checkpoints}"
LM_MODEL="${ACE_LM_MODEL:-acestep-5Hz-lm-0.6B}"

mkdir -p "$CHECKPOINTS"
cd "$ACE_REPO"

# Download the base DiT/VAE/embedding models once if the main model is absent.
if [ ! -d "$CHECKPOINTS/acestep-v15-turbo" ]; then
  echo "Downloading ACE-Step base models. This is a large first-time download."
  python -m acestep.model_downloader
fi

# The lightweight 0.6B LM is an optional separate download.
if [ "$LM_MODEL" = "acestep-5Hz-lm-0.6B" ] && [ ! -d "$CHECKPOINTS/$LM_MODEL" ]; then
  echo "Downloading ACE-Step 0.6B language model."
  python -m acestep.model_downloader --model "$LM_MODEL"
fi

cd /srv/music-api/backend
exec python -m uvicorn main:app --host 0.0.0.0 --port 8000 --workers 1
