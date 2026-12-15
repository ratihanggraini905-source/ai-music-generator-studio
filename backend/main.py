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

app = FastAPI(title="AI Music Generator API", version="1.0.0")
app.add_middleware(CORSMiddleware, allow_origins=["*"], allow_methods=["*"], allow_headers=["*"])

dit_handler = None
llm_handler = None
startup_error = None

@app.on_event("startup")
def load_model():
    global dit_handler, llm_handler, startup_error
    try:
        import torch
        from acestep.handler import AceStepHandler
        from acestep.llm_inference import LLMHandler

        if not torch.cuda.is_available():
            raise RuntimeError("CUDA GPU tidak ditemukan. Backend AI membutuhkan server dengan GPU NVIDIA yang kompatibel.")
        dit_handler = AceStepHandler()
        dit_handler.initialize_service(
            project_root=os.getenv("ACE_PROJECT_ROOT", str(ROOT / "ACE-Step-1.5")),
            config_path=os.getenv("ACE_CONFIG", "acestep-v15-turbo"),
            device="cuda",
        )
        llm_handler = LLMHandler()
        llm_handler.initialize(
            checkpoint_dir=os.getenv("ACE_CHECKPOINT_DIR", str(ROOT / "checkpoints")),
            lm_model_path=os.getenv("ACE_LM_MODEL", "acestep-5Hz-lm-0.6B"),
            backend=os.getenv("ACE_LM_BACKEND", "vllm"),
            device="cuda",
        )
    except Exception as exc:
        startup_error = str(exc)

@app.get("/health")
def health():
    return {"status": "ready" if dit_handler is not None and llm_handler is not None else "not_ready",
            "engine": "ACE-Step 1.5", "error": startup_error}

@app.post("/generate")
async def generate(
    mode: str = Form(...),
    genre: str = Form(...),
    prompt: str = Form(""),
    audio: UploadFile = File(...),
):
    if dit_handler is None or llm_handler is None:
        raise HTTPException(status_code=503, detail=f"Model belum siap: {startup_error or 'inisialisasi belum selesai'}")
    if mode not in ("cover", "recreate"):
        raise HTTPException(status_code=400, detail="Mode tidak dikenal")
    ext = Path(audio.filename or "source.mp3").suffix or ".mp3"
    source = UPLOADS / f"{uuid.uuid4().hex}{ext}"
    with source.open("wb") as target:
        shutil.copyfileobj(audio.file, target)
    caption = (f"{genre} arrangement. {prompt}").strip()
    try:
        from acestep.inference import GenerationParams, GenerationConfig, generate_music
        if mode == "cover":
            params = GenerationParams(
                task_type="cover", src_audio=str(source), caption=caption,
                audio_cover_strength=0.8, inference_steps=8, shift=3.0,
            )
        else:
            params = GenerationParams(
                task_type="text2music", reference_audio=str(source), caption=caption,
                duration=-1, inference_steps=8, shift=3.0,
            )
        result = generate_music(
            dit_handler, llm_handler, params,
            GenerationConfig(batch_size=1, audio_format="mp3"),
            save_dir=str(OUTPUTS),
        )
        if not result.success or not result.audios:
            raise RuntimeError(result.error or result.status_message or "Model tidak menghasilkan audio")
        generated = Path(result.audios[0]["path"])
        if not generated.exists():
            raise RuntimeError("File hasil tidak ditemukan")
        output_name = f"{uuid.uuid4().hex}{generated.suffix or '.mp3'}"
        final_path = OUTPUTS / output_name
        if generated.resolve() != final_path.resolve():
            shutil.copy2(generated, final_path)
        return {"success": True, "audio_url": f"/audio/{output_name}", "file": output_name,
                "message": "Generasi selesai"}
    except Exception as exc:
        raise HTTPException(status_code=500, detail=str(exc))
    finally:
        source.unlink(missing_ok=True)

@app.get("/audio/{filename}")
def get_audio(filename: str):
    path = (OUTPUTS / filename).resolve()
    if path.parent != OUTPUTS.resolve() or not path.is_file():
        raise HTTPException(status_code=404, detail="Audio tidak ditemukan")
    return FileResponse(path, media_type="audio/mpeg", filename=filename)
