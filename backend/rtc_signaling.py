"""Bounded two-party WebRTC signaling. TLS server is trusted for SDP/ICE integrity."""
import asyncio
import hashlib
import hmac
import json
import re
import time
from dataclasses import dataclass, field

from anyio import CancelScope
from starlette.websockets import WebSocket, WebSocketDisconnect

MAX_ROOMS = 64
MAX_MESSAGE = 32 * 1024
MAX_LIFETIME = 45 * 60
MAX_RETIRED = 2048
HEX = re.compile(r"[a-f0-9]{64}")

@dataclass(eq=False)
class Peer:
    ws: WebSocket
    role: str
    queue: asyncio.Queue = field(default_factory=lambda: asyncio.Queue(64))

@dataclass
class Room:
    peers: list[Peer] = field(default_factory=list)
    sealed: bool = False
    offered: bool = False
    answered: bool = False

rooms: dict[str,Room] = {}
retired: dict[str,float] = {}
lock = asyncio.Lock()

def authorized(room_id, header):
    if not HEX.fullmatch(room_id) or not header.startswith("Bearer "):
        return False
    token = header[7:]
    return bool(HEX.fullmatch(token)) and hmac.compare_digest(hashlib.sha256(bytes.fromhex(token)).hexdigest(),room_id)

def parse_signal(raw):
    if not isinstance(raw,str) or len(raw.encode("utf-8")) > MAX_MESSAGE:
        raise ValueError("Invalid signal size")
    obj=json.loads(raw)
    if not isinstance(obj,dict):
        raise ValueError("Invalid signal")
    kind=obj.get("type")
    if kind in ("offer","answer"):
        if set(obj)!={"type","sdp"} or not isinstance(obj["sdp"],str) or not obj["sdp"].startswith("v=0"):
            raise ValueError("Invalid SDP")
    elif kind=="ice":
        if set(obj)!={"type","mid","index","candidate"}:
            raise ValueError("Invalid ICE")
        if not isinstance(obj["mid"],str) or len(obj["mid"])>100 or type(obj["index"]) is not int or not 0<=obj["index"]<=8:
            raise ValueError("Invalid ICE mid")
        if not isinstance(obj["candidate"],str) or not obj["candidate"].startswith("candidate:") or len(obj["candidate"])>2048:
            raise ValueError("Invalid candidate")
    else:
        raise ValueError("Unknown signal")
    return obj

async def endpoint(ws):
    room_id=ws.path_params["room_id"]
    if not authorized(room_id,ws.headers.get("authorization","")):
        await ws.close(code=1008);return
    async with lock:
        now=time.monotonic()
        for key in [key for key,expiry in retired.items() if expiry<=now]:
            retired.pop(key,None)
        room=rooms.get(room_id)
        if room_id in retired or (room is None and (len(rooms)>=MAX_ROOMS or len(rooms)+len(retired)>=MAX_RETIRED)) or (room is not None and room.sealed):
            rejected=True
        else:
            rejected=False
            if room is None:
                room=rooms[room_id]=Room()
            peer=Peer(ws,"offerer" if not room.peers else "answerer")
            room.peers.append(peer)
            if len(room.peers)==2:
                room.sealed=True
                for member in room.peers:
                    member.queue.put_nowait(json.dumps({"type":"ready","role":member.role}))
            else:
                peer.queue.put_nowait('{"type":"waiting"}')
    if rejected:
        await ws.close(code=1008);return
    tasks=[]
    async def writer():
        while True:
            msg=await peer.queue.get()
            await asyncio.wait_for(peer.ws.send_text(msg),timeout=5)
            if msg=='{"type":"peer_left"}':
                await peer.ws.close(code=1000);return
    async def reader():
        deadline=time.monotonic()+MAX_LIFETIME
        messages=0
        while True:
            remaining=deadline-time.monotonic()
            if remaining<=0:
                return
            event=await asyncio.wait_for(ws.receive(),timeout=min(120 if not room.sealed else remaining,remaining))
            if event["type"]=="websocket.disconnect":
                return
            obj=parse_signal(event.get("text"))
            messages+=1
            if messages>256:
                raise ValueError("Signal limit")
            async with lock:
                if not room.sealed or len(room.peers)!=2:
                    raise ValueError("Peer unavailable")
                kind=obj["type"]
                if kind=="offer":
                    if peer.role!="offerer" or room.offered:
                        raise ValueError("Unexpected offer")
                    room.offered=True
                if kind=="answer":
                    if peer.role!="answerer" or not room.offered or room.answered:
                        raise ValueError("Unexpected answer")
                    room.answered=True
                if kind=="ice" and not room.offered:
                    raise ValueError("ICE before offer")
                other=next(p for p in room.peers if p is not peer)
                if other.queue.full():
                    raise ValueError("Peer queue full")
                other.queue.put_nowait(json.dumps(obj,separators=(",",":")))
    try:
        await ws.accept()
        tasks=[asyncio.create_task(reader()),asyncio.create_task(writer())]
        done,_=await asyncio.wait(tasks,return_when=asyncio.FIRST_COMPLETED)
        for task in done:
            try:task.result()
            except (ValueError,RuntimeError,WebSocketDisconnect,asyncio.TimeoutError):
                try:await ws.close(code=1008)
                except (RuntimeError,WebSocketDisconnect):pass
    finally:
        with CancelScope(shield=True):
            for task in tasks:
                task.cancel()
            try:
                if tasks:
                    await asyncio.gather(*tasks, return_exceptions=True)
            finally:
                async with lock:
                    if peer in room.peers:room.peers.remove(peer)
                    for other in room.peers:
                        while not other.queue.empty():other.queue.get_nowait()
                        other.queue.put_nowait('{"type":"peer_left"}')
                    if not room.peers and rooms.get(room_id) is room:
                        rooms.pop(room_id,None);retired[room_id]=time.monotonic()+86400
