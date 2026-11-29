"""Bounded RTP PCMU decoder and single-session RAM caption feed."""
import hashlib
import hmac
import re
import struct
import time
from collections import deque
from starlette.applications import Starlette
from starlette.responses import JSONResponse
from starlette.routing import Route

TOKEN=re.compile(r"[A-Za-z0-9_-]{43}",re.ASCII)
def ulaw(value):
    value=(~value)&255
    magnitude=(((value&15)<<3)+132)<<((value>>4)&7)
    return 132-magnitude if value&128 else magnitude-132

def decode_packet(packet):
    # This prototype accepts only Asterisk's plain PCMU, 20 ms, RTP v2.
    if len(packet)!=172 or packet[0]!=128 or packet[1]&127!=0:
        return None
    sequence,timestamp,ssrc=struct.unpack_from("!HII",packet,2)
    samples=[ulaw(v) for v in packet[12:]]
    pcm=bytearray(640)
    for i,value in enumerate(samples):
        struct.pack_into("<hh",pcm,i*4,value,(value+samples[min(i+1,159)])//2)
    return sequence,timestamp,ssrc,pcm

class Feed:
    def __init__(self,token,ttl=1800,clock=time.monotonic):
        if not TOKEN.fullmatch(token) or not 1<=ttl<=1800:raise ValueError("Invalid session")
        self.key=hashlib.sha256(token.encode("ascii")).digest()
        self.clock=clock;self.end=clock()+ttl;self.closed=False;self.seq=0
        self.lines=deque(maxlen=8);self.dropped=0
        self.join_deadline=clock()+60;self.last_view=None
    def active(self):
        now=self.clock()
        return not self.closed and now<self.end and (now<self.join_deadline if self.last_view is None else now-self.last_view<10)
    def viewing(self):return self.active() and self.last_view is not None
    def touch(self):
        if self.active():self.last_view=self.clock()
    def authorized(self,header):
        if not header.startswith("Bearer ") or not TOKEN.fullmatch(header[7:]):return False
        return hmac.compare_digest(self.key,hashlib.sha256(header[7:].encode("ascii")).digest())
    def publish(self,result):
        if not self.viewing():return
        text=result.get("text");translation=result.get("translation")
        if not isinstance(text,str) or not text.strip():return
        self.seq+=1
        self.lines.append({"seq":self.seq,"text":text[:2000],
            "translation":translation[:2000] if isinstance(translation,str) else None,
            "language":str(result.get("language",""))[:16]})
    def close(self):
        self.closed=True;self.lines.clear()
    def snapshot(self):
        if not self.active():self.close()
        return {"active":self.active(),"lines":list(self.lines),"dropped":self.dropped}

def app_for(feed):
    async def captions(request):
        headers={"Cache-Control":"no-store","X-Content-Type-Options":"nosniff"}
        if not feed.authorized(request.headers.get("authorization","")):
            return JSONResponse({"error":"unauthorized"},401,headers=headers)
        feed.touch()
        return JSONResponse(feed.snapshot(),headers=headers)
    return Starlette(routes=[Route("/v1/phone/captions",captions)])
