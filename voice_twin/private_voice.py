"""Private, explicitly approved synthesis using the operator's enrolled profile.
Bind to loopback; a private TLS reverse proxy is required for Android access.
No enrollment/upload API, no text history, no automatic calling.
"""
import argparse
import getpass
import hmac
import io
import json
import re
import tempfile
import threading
from pathlib import Path

from starlette.applications import Starlette
from starlette.responses import Response, JSONResponse
from starlette.routing import Route
from starlette.concurrency import run_in_threadpool
from vault import MAX_PROFILE, open_profile
from voice_lab import converter, model_digest, LANGUAGES

MAX_BODY = 4096
MAX_WAV = 4 * 1024 * 1024
PREFIX = {"en":"Synthesized voice message. ","es":"Mensaje de voz sintetizada. ","fr":"Message vocal synthétisé. ","zh-Hans":"这是一条合成语音消息。","ja":"合成音声によるメッセージです。","ko":"합성 음성 메시지입니다. "}
ENGINE_LANGUAGE = {"en": "en", "es": "es", "fr": "fr", "zh-Hans": "zh", "ja": "ja", "ko": "ko"}

def validate(payload):
    if not isinstance(payload, dict) or set(payload) != {"text", "language", "confirmed", "disclosed"}:
        raise ValueError("Invalid request")
    language = payload["language"]
    text = payload["text"]
    if not isinstance(language, str) or language not in PREFIX or not isinstance(text, str):
        raise ValueError("Unsupported language or text")
    if payload["confirmed"] is not True or payload["disclosed"] is not True:
        raise ValueError("Approval and disclosure required")
    if not text.startswith(PREFIX[language]) or not 1 <= len(text.removeprefix(PREFIX[language]).strip()) <= 220:
        raise ValueError("Disclosure prefix or length invalid")
    if any(ord(c) < 32 or 127 <= ord(c) <= 159 for c in text):
        raise ValueError("Control characters")
    return text, language

class Synthesizer:
    def __init__(self, checkpoints, profile, password, device):
        import numpy as np
        import torch
        if profile.stat().st_size > MAX_PROFILE:
            raise ValueError("Oversized profile")
        meta, data = open_profile(profile.read_bytes(), password)
        if meta["engine"] != "openvoice-v2" or meta["model_sha256"] != model_digest(checkpoints):
            raise ValueError("Profile mismatch")
        self.allowed = {tag for tag, engine in ENGINE_LANGUAGE.items() if engine in meta["languages"]}
        array = np.load(io.BytesIO(data), allow_pickle=False)
        if array.dtype != np.float32 or array.size > 16384 or not np.isfinite(array).all():
            raise ValueError("Invalid embedding")
        self.target = torch.from_numpy(array.copy()).to(device)
        array.fill(0)
        self.checkpoints = checkpoints
        self.device = device
        self.converter = converter(checkpoints, device)
        self.base = None
        self.language = None
        self.lock = threading.Lock()

    def render(self, text, language):
        import torch
        import soundfile as sf
        from melo.api import TTS
        if language not in self.allowed or not self.lock.acquire(blocking=False):
            raise ValueError("Model busy or language unavailable")
        try:
            if self.language != language:
                self.base = TTS(language=LANGUAGES[ENGINE_LANGUAGE[language]], device=self.device)
                self.language = language
            speakers = self.base.hps.data.spk2id
            selected = None
            for name in speakers:
                path = self.checkpoints / "base_speakers/ses" / (name.lower().replace("_", "-") + ".pth")
                if path.is_file():
                    selected = (speakers[name], path)
                    break
            if selected is None:
                raise ValueError("No compatible base")
            source = torch.load(str(selected[1]), map_location=self.device, weights_only=True)
            with tempfile.TemporaryDirectory(prefix="ci-private-") as directory:
                root = Path(directory)
                raw, output = root / "base.wav", root / "synthetic.wav"
                self.base.tts_to_file(text, selected[0], str(raw), speed=1.0)
                self.converter.convert(audio_src_path=str(raw), src_se=source, tgt_se=self.target,
                                       output_path=str(output), message="@MyShell")
                info = sf.info(output)
                if info.duration > 20 or info.channels not in (1, 2) or not 8000 <= info.samplerate <= 48000:
                    raise ValueError("Output outside media limits")
                audio, rate = sf.read(output, dtype="float32")
                try:
                    buffer = io.BytesIO()
                    sf.write(buffer, audio, rate, format="WAV", subtype="PCM_16")
                    result = buffer.getvalue()
                    if len(result) > MAX_WAV:
                        raise ValueError("Oversized audio")
                    return result
                finally:
                    audio.fill(0)
        finally:
            self.lock.release()

def create_app(synth, token):
    if not re.fullmatch(r"[A-Za-z0-9_-]{43}", token):
        raise ValueError("Use a random 256-bit base64url token")
    async def endpoint(request):
        header = request.headers.get("authorization", "")
        if not header.isascii() or not hmac.compare_digest(header, "Bearer " + token):
            return JSONResponse({"error": "unauthorized"}, 401)
        try:
            body = bytearray()
            async for chunk in request.stream():
                if len(body) + len(chunk) > MAX_BODY:
                    return JSONResponse({"error": "request_too_large"}, 413)
                body.extend(chunk)
            text, language = validate(json.loads(body))
            audio = await run_in_threadpool(synth.render, text, language)
            return Response(audio, media_type="audio/wav", headers={"Cache-Control": "no-store"})
        except Exception:
            return JSONResponse({"error": "synthesis_unavailable"}, 422)
    return Starlette(routes=[Route("/v1/synthesize", endpoint, methods=["POST"])])

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--profile", required=True, type=Path)
    parser.add_argument("--checkpoints", required=True, type=Path)
    parser.add_argument("--device", choices=["cpu", "cuda:0"], default="cpu")
    args = parser.parse_args()
    if input("Confirma que es tu propia voz y autorizas este servidor privado: MI VOZ: ").strip() != "MI VOZ":
        return 1
    token = getpass.getpass("Token privado aleatorio de 43 caracteres: ")
    password = getpass.getpass("Frase de paso del perfil: ")
    if not re.fullmatch(r"[A-Za-z0-9_-]{43}", token):
        return 1
    synth = Synthesizer(args.checkpoints, args.profile, password, args.device)
    del password
    import uvicorn
    uvicorn.run(create_app(synth, token), host="127.0.0.1", port=8765, access_log=False, limit_concurrency=4)
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
