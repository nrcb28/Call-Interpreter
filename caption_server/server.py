"""Private, separately deployed offline ASR and translation. No audio files or transcript logs."""
import argparse
import asyncio
import getpass
import hmac
import re
import threading
from pathlib import Path
from starlette.applications import Starlette
from starlette.responses import JSONResponse
from starlette.routing import Route
from starlette.concurrency import run_in_threadpool

MAX_AUDIO=192000
TARGETS={"en","es","fr","de","it","pt"}
TOKEN=re.compile(r"[A-Za-z0-9_-]{43}")

class OfflineEngine:
    def __init__(self, path):
        from faster_whisper import WhisperModel
        import argostranslate.translate as mt
        if not path.is_dir():raise ValueError("A local CTranslate2 model directory is required")
        self.asr=WhisperModel(str(path),device="cpu",compute_type="int8",cpu_threads=2,num_workers=1,local_files_only=True)
        self.mt=mt
        self.lock=threading.Lock()
    def process(self, audio, target):
        import numpy as np
        if not self.lock.acquire(blocking=False):raise RuntimeError("Busy")
        samples=None
        try:
            samples=np.frombuffer(audio,dtype="<i2").astype(np.float32)/32768.0
            segments, info=self.asr.transcribe(samples,beam_size=1,condition_on_previous_text=False,temperature=0.0)
            text=" ".join(segment.text.strip() for segment in segments).strip()[:2000]
            language=info.language
            translated=None
            if language==target:translated=text
            elif text and info.language_probability>=0.65:
                installed=self.mt.get_installed_languages()
                source=next((x for x in installed if x.code==language),None)
                destination=next((x for x in installed if x.code==target),None)
                if source and destination:
                    try:translated=source.get_translation(destination).translate(text)[:2000]
                    except Exception:pass
            return {"text":text,"language":language,"translation":translated}
        finally:
            if samples is not None:samples.fill(0)
            self.lock.release()

def create_app(engine,token):
    if not TOKEN.fullmatch(token):raise ValueError("Generate a 256-bit token")
    # Reject overload rather than accumulate audio in memory.
    gate=asyncio.Lock()
    async def caption(request):
        header=request.headers.get("authorization","")
        if not header.isascii() or not hmac.compare_digest(header,"Bearer "+token):
            return JSONResponse({"error":"unauthorized"},401)
        target=request.query_params.get("target")
        if target not in TARGETS or request.headers.get("content-type")!="application/octet-stream":
            return JSONResponse({"error":"invalid_format"},400)
        if gate.locked():return JSONResponse({"error":"busy"},429)
        async with gate:
            audio=bytearray()
            try:
                async def receive():
                    async for chunk in request.stream():
                        if len(audio)+len(chunk)>MAX_AUDIO:raise ValueError("Audio too large")
                        audio.extend(chunk)
                await asyncio.wait_for(receive(),timeout=5)
                if not 6400<=len(audio)<=MAX_AUDIO or len(audio)%2:raise ValueError("Invalid PCM")
                result=await run_in_threadpool(engine.process,audio,target)
                return JSONResponse(result,headers={"Cache-Control":"no-store"})
            except (ValueError,asyncio.TimeoutError):
                return JSONResponse({"error":"invalid_audio"},400)
            except Exception:
                return JSONResponse({"error":"unavailable"},503)
            finally:audio[:]=b"\x00"*len(audio)
    return Starlette(routes=[Route("/v1/caption",caption,methods=["POST"])])

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--model",required=True,type=Path)
    args=parser.parse_args()
    token=getpass.getpass("Private random 43-character token: ")
    engine=OfflineEngine(args.model)
    import uvicorn
    uvicorn.run(create_app(engine,token),host="127.0.0.1",port=8766,access_log=False,limit_concurrency=8)
if __name__=="__main__":main()
