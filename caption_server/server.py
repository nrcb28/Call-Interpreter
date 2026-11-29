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
from security import SessionTokens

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
    def translate(self,text,source,target):
        if source==target:return text
        installed=self.mt.get_installed_languages()
        a=next((x for x in installed if x.code==source),None)
        b=next((x for x in installed if x.code==target),None)
        if not a or not b:return None
        try:return a.get_translation(b).translate(text)[:4000]
        except Exception:return None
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
                translated=self.translate(text,language,target)
            return {"text":text,"language":language,"translation":translated}
        finally:
            if samples is not None:samples.fill(0)
            self.lock.release()

def create_app(engine,token):
    tokens=SessionTokens(token)
    gate=asyncio.Lock()
    def response(data,status=200):
        return JSONResponse(data,status,headers={"Cache-Control":"no-store","X-Content-Type-Options":"nosniff"})
    async def body(request,limit):
        import json
        data=bytearray()
        try:
            async def receive():
                async for chunk in request.stream():
                    if len(data)+len(chunk)>limit:raise ValueError("Too large")
                    data.extend(chunk)
            await asyncio.wait_for(receive(),timeout=5)
            parsed=json.loads(data)
            if not isinstance(parsed,dict):raise ValueError("Object required")
            return parsed
        finally:data[:]=b"\x00"*len(data)
    async def issue(request):
        if not tokens.admin(request.headers.get("authorization","")):return response({"error":"unauthorized"},401)
        try:
            payload=await body(request,1024)
            if set(payload)!={"scopes","ttl"}:raise ValueError("Invalid fields")
            token=tokens.issue(payload["scopes"],payload["ttl"])
            return response({"token":token,"expires_in":payload["ttl"],"scopes":payload["scopes"]},201)
        except (ValueError,TypeError,asyncio.TimeoutError):return response({"error":"invalid_request"},400)
        except OverflowError:return response({"error":"capacity"},429)
    async def revoke(request):
        if not tokens.admin(request.headers.get("authorization","")):return response({"error":"unauthorized"},401)
        try:
            payload=await body(request,1024)
            if set(payload)!={"token"}:raise ValueError("Invalid fields")
            tokens.revoke(payload["token"])
            return response({"revoked":True})
        except (ValueError,TypeError,asyncio.TimeoutError):return response({"error":"invalid_request"},400)
    async def capabilities(request):
        header=request.headers.get("authorization","")
        if not tokens.admin(header) and all(tokens.allow(header,s,False)!=200 for s in ("caption","translate")):
            return response({"error":"unauthorized"},401)
        return response({"version":1,"caption":{"pcm":"s16le","sample_rate":16000,"max_bytes":MAX_AUDIO},"translation":{"targets":sorted(TARGETS),"max_chars":2000},"cloud_fallback":False})
    async def translate(request):
        code=tokens.allow(request.headers.get("authorization",""),"translate")
        if code!=200:return response({"error":"access_denied"},code)
        try:
            payload=await body(request,12000)
            if set(payload)!={"text","source","target"}:raise ValueError("Invalid fields")
            text=payload["text"];source=payload["source"];target=payload["target"]
            if not isinstance(text,str) or not 1<=len(text.strip())<=2000 or not isinstance(source,str) or not isinstance(target,str) or source not in TARGETS or target not in TARGETS:
                raise ValueError("Invalid text or language")
            if gate.locked():return response({"error":"busy"},429)
            async with gate:
                result=await run_in_threadpool(engine.translate,text,source,target)
            return response({"translation":result,"source":source,"target":target})
        except (ValueError,TypeError,asyncio.TimeoutError):return response({"error":"invalid_request"},400)
        except Exception:return response({"error":"unavailable"},503)
    async def caption(request):
        code=tokens.allow(request.headers.get("authorization",""),"caption")
        if code!=200:return response({"error":"access_denied"},code)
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
    return Starlette(routes=[Route("/v1/caption",caption,methods=["POST"]),Route("/v1/translate",translate,methods=["POST"]),Route("/v1/capabilities",capabilities),Route("/v1/sessions",issue,methods=["POST"]),Route("/v1/sessions/revoke",revoke,methods=["POST"])])

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--model",required=True,type=Path)
    args=parser.parse_args()
    token=getpass.getpass("Private random 43-character token: ")
    engine=OfflineEngine(args.model)
    import uvicorn
    uvicorn.run(create_app(engine,token),host="127.0.0.1",port=8766,access_log=False,limit_concurrency=8)
if __name__=="__main__":main()
