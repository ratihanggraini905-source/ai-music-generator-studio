import os
import shutil
import uuid
from pathlib import Path

from fastapi import FastAPI, File, Form, HTTPException, UploadFile
from fastapi.responses import FileResponse
from fastapi.middleware.cors import CORSMiddleware

ROOT = Path(__file__).resolve().parent
UPLOADS = ROOT / "uploads"
OUTPUTS = ROOT / "outputs"
UPLOADS.mkdir(exist_ok=True)
OUTPUTS.mkdir(exist_ok=True)

app = FastAPI(title="AI Music Generator API", version="1.1.0")
# Configure explicit origins in production. The Android client calls this API directly.
allowed_origins = [x.strip() for x in os.getenv("CORS_ORIGINS", "*").split(",") if x.strip()]
app.add_middleware(
    CORSMiddleware,
    allow_origins=allowed_origins,
    allow_methods=["GET", "POST"],
    allow_headers=["Content-Type", "Authorization"],
)

dit_handler = None
llm_handler = None
startup_error = None
model_status = "starting"

@app.on_event("startup")
def load_model():
    global dit_handler, llm_handler, startup_error, model_status
    model_status = "loading"
    try:
        import torch
        from acestep.handler import AceStepHandler
        from acestep.llm_inference import LLMHandler

        if not torch.cuda.is_available():
            raise RuntimeError(
                "GPU NVIDIA CUDA tidak terdeteksi. Model musik memerlukan server GPU yang kompatibel; "
                "aplikasi Android tidak menjalankan model ini secara lokal."
            )

        project_root = os.getenv("ACE_PROJECT_ROOT", str(ROOT.parent / "ACE-Step-1.5"))
        checkpoint_dir = os.getenv("ACE_CHECKPOINT_DIR", str(Path(project_root) / "checkpoints"))
        dit_name = os.getenv("ACE_CONFIG", "acestep-v15-turbo")
        lm_name = os.getenv("ACE_LM_MODEL", "acestep-5Hz-lm-1.7B")
        lm_backend = os.getenv("ACE_LM_BACKEND", "vllm")

        dit_handler = AceStepHandler()
        init_result = dit_handler.initialize_service(
            project_root=project_root,
            config_path=dit_name,
            device="cuda",
        )
        # Some ACE-Step releases return (message, success); fail clearly if initialization fails.
        if isinstance(init_result, tuple) and len(init_result) > 1 and init_result[1] is False:
            raise RuntimeError(str(init_result[0]))

        llm_handler = LLMHandler()
        llm_result = llm_handler.initialize(
            checkpoint_dir=checkpoint_dir,
            lm_model_path=lm_name,
            backend=lm_backend,
            device="cuda",
        )
        if isinstance(llm_result, tuple) and len(llm_result) > 1 and llm_result[1] is False:
            raise RuntimeError(str(llm_result[0]))

        model_status = "ready"
        startup_error = None
    except Exception as exc:
        startup_error = f"{type(exc).__name__}: {exc}"
        model_status = "not_ready"

@app.get("/health")
def health():
    return {
        "status": model_status,
        "engine": "ACE-Step 1.5",
        "mode_support": ["cover", "recreate"],
        "error": startup_error,
    }

@app.post("/generate")
async def generate(
    mode: str = Form(...),
    genre: str = Form(...),
    prompt: str = Form(""),
    audio: UploadFile = File(...),
):
    if model_status != "ready" or dit_handler is None or llm_handler is None:
        raise HTTPException(
            status_code=503,
            detail=f"Mesin AI belum siap: {startup_error or 'model sedang dimuat'}",
        )
    if mode not in ("cover", "recreate"):
        raise HTTPException(status_code=400, detail="Mode harus cover atau recreate.")
    if not audio.filename:
        raise HTTPException(status_code=400, detail="File audio sumber tidak valid.")

    suffix = Path(audio.filename).suffix.lower()
    if suffix not in (".mp3", ".wav", ".flac", ".m4a", ".ogg"):
        suffix = ".audio"
    source = UPLOADS / f"{uuid.uuid4().hex}{suffix}"
    try:
        with source.open("wb") as target:
            shutil.copyfileobj(audio.file, target)
        if source.stat().st_size == 0:
            raise HTTPException(status_code=400, detail="File audio kosong.")
        if source.stat().st_size > 100 * 1024 * 1024:
            raise HTTPException(status_code=413, detail="Ukuran audio maksimal 100 MB.")

        from acestep.inference import GenerationParams, GenerationConfig, generate_music

        caption = f"{genre} music arrangement. {prompt}".strip()
        if mode == "cover":
            # Official ACE-Step task: source audio is supplied as src_audio.
            params = GenerationParams(
                task_type="cover",
                src_audio=str(source),
                caption=caption,
                audio_cover_strength=0.8,
                inference_steps=8,
                shift=3.0,
            )
        else:
            # A new composition guided by reference audio style, not a direct cover.
            params = GenerationParams(
                task_type="text2music",
                reference_audio=str(source),
                caption=f"Create a new original composition inspired by the style and mood of this reference. {caption}",
                duration=-1,
                inference_steps=8,
                shift=3.0,
            )

        result = generate_music(
            dit_handler,
            llm_handler,
            params,
            GenerationConfig(batch_size=1, audio_format="mp3"),
            save_dir=str(OUTPUTS),
        )
        if not result.success or not result.audios:
            raise RuntimeError(result.error or result.status_message or "Model tidak menghasilkan audio.")
        generated = Path(result.audios[0]["path"]).resolve()
        if not generated.is_file():
            raise RuntimeError("File hasil generasi tidak ditemukan.")
        output_name = f"{uuid.uuid4().hex}{generated.suffix or '.mp3'}"
        final_path = OUTPUTS / output_name
        if generated != final_path.resolve():
            shutil.copy2(generated, final_path)
        return {
            "success": True,
            "audio_url": f"/audio/{output_name}",
            "file": output_name,
            "message": "Generasi selesai",
        }
    except HTTPException:
        raise
    except Exception as exc:
        raise HTTPException(status_code=500, detail=f"Generasi gagal: {type(exc).__name__}: {exc}")
    finally:
        source.unlink(missing_ok=True)
        await audio.close()

@app.get("/audio/{filename}")
def get_audio(filename: str):
    path = (OUTPUTS / filename).resolve()
    if path.parent != OUTPUTS.resolve() or not path.is_file():
        raise HTTPException(status_code=404, detail="Audio tidak ditemukan.")
    return FileResponse(path, media_type="audio/mpeg", filename=filename)
