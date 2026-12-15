# AI Music Generator Studio

Android client + optional self-hosted AI inference backend.

## Android app
- Imports audio through Android's document picker.
- Previews source audio with Media3.
- Sends source audio, mode, genre and prompt to the configured backend.
- Plays the generated result returned by the backend.
- No fake generation: the app reports connection/model errors from the server.

## AI backend (ACE-Step 1.5)
The backend is a separate GPU service. It is not hosted by GitHub Actions and is not bundled into the APK.
ACE-Step 1.5 supports source-audio cover tasks and reference-audio conditioning. See the official [inference API guide](https://github.com/ACE-Music/ACE-Step-1.5/blob/main/docs/en/INFERENCE.md) and [Apache-2.0 repository](https://github.com/ACE-Music/ACE-Step).

1. Provision a Linux server with a compatible NVIDIA GPU and CUDA.
2. Clone the official ACE-Step 1.5 repository into `backend/ACE-Step-1.5` (or set `ACE_PROJECT_ROOT`).
3. Install the exact ACE-Step dependencies using its official installation guide, including a CUDA-enabled PyTorch build.
4. Install `backend/requirements.txt`.
5. Set model config/checkpoint environment variables if using non-default paths.
6. Run from the backend folder: `uvicorn main:app --host 0.0.0.0 --port 8000`.
7. Check `GET /health`. It must report `ready` before generating.
8. In the Android app, set the backend URL to the server's reachable HTTPS URL (or LAN URL for local testing).

### Important
- A GPU host is required for practical inference; this backend will not run the model inside an ordinary Android phone.
- Free public hosting with sufficient GPU memory is not guaranteed. This repo does not silently connect to a paid service.
- Use only audio you own or have permission to adapt. AI Cover/Remix can retain protected melody/structure.
- The Recreate mode uses the uploaded audio as a reference condition; the result is a new generation and may not reproduce the source exactly. Verify behavior on the selected ACE-Step checkpoint before production.
- The backend's first model load downloads large checkpoints and can take time.
- Do not expose this unauthenticated API to the public internet. Put it behind HTTPS and authentication/rate limits before public deployment.
