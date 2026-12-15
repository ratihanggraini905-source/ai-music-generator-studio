# AI Music Generator Studio

Android client + optional self-hosted AI inference backend.

## Android app
- Imports MP3/WAV/FLAC audio through Android's document picker.
- Previews source audio with Media3.
- Sends source audio, mode, genre and prompt to the configured backend.
- Plays the generated result returned by the backend.
- No fake generation: the app reports connection/model errors from the server.

## AI backend (ACE-Step 1.5)
The backend is a separate GPU service. It is not hosted by GitHub Actions and is not bundled into the APK.
ACE-Step 1.5 is an Apache-2.0 project and documents source-audio cover tasks plus reference-audio conditioning. Read the official [inference API guide](https://github.com/ACE-Music/ACE-Step-1.5/blob/main/docs/en/INFERENCE.md) and [model repository](https://github.com/ACE-Music/ACE-Step-1.5).

### Setup
1. Provision a Linux server with a compatible NVIDIA GPU, CUDA 12.6 runtime and NVIDIA Container Toolkit (for Docker).
2. Recommended: build the backend image from the repository root with `docker build -f backend/Dockerfile -t ai-music-backend backend`.
3. Run it with GPU access and a persistent model cache, for example: `docker run --gpus all -p 8000:8000 -v ace-checkpoints:/srv/music-api/checkpoints ai-music-backend`.
4. Wait for the model to initialize, then check `GET /health`. It must report `ready` before generating.
5. In the Android app, set the backend URL to the server's reachable HTTPS URL (or LAN URL for local testing).

For manual installation instead, enter `backend`, run `bash setup.sh`, then activate `.venv` and start `uvicorn main:app --host 0.0.0.0 --port 8000`.

### Important
- A compatible GPU host is required for practical inference; this backend will not run the model inside an ordinary Android phone.
- Free public hosting with sufficient GPU memory is not guaranteed. This repo does not silently connect to a paid service.
- The first model load downloads large checkpoints and can take time.
- The API is a development endpoint without user authentication. Do not expose it publicly until HTTPS, authentication and rate limiting are added.
- Use only audio you own or have permission to adapt. AI Cover/Remix can retain protected melody/structure.
- Recreate uses the uploaded audio as a reference condition; output is a new generation and may not reproduce the source exactly. Test with the selected model checkpoint before production.
