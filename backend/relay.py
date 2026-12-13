"""Experimental two-peer encrypted PCM relay. No media decryption or storage."""
import asyncio
import hashlib
import hmac
import re
import time
from dataclasses import dataclass, field

from anyio import CancelScope
from starlette.applications import Starlette
from starlette.responses import JSONResponse
from starlette.routing import Route, WebSocketRoute
from starlette.websockets import WebSocket, WebSocketDisconnect

PACKET_SIZE = 668  # 12-byte nonce + 640 bytes PCM + 16-byte GCM tag
MAX_ROOMS = 128
MAX_QUEUE = 32
MAX_RETIRED = 4096
RETIRED_TTL = 24 * 60 * 60
MAX_LIFETIME = 45 * 60
JOIN_TIMEOUT = 120
HEX = re.compile(r"[0-9a-f]{64}")

@dataclass(eq=False)
class Peer:
    ws: WebSocket
    queue: asyncio.Queue = field(default_factory=lambda: asyncio.Queue(MAX_QUEUE))

@dataclass
class Room:
    peers: list[Peer] = field(default_factory=list)
    sealed: bool = False

rooms: dict[str, Room] = {}
retired: dict[str, float] = {}
lock = asyncio.Lock()

def authorized(room_id: str, header: str) -> bool:
    if not HEX.fullmatch(room_id) or not header.startswith("Bearer "):
        return False
    token = header[7:]
    if not HEX.fullmatch(token):
        return False
    return hmac.compare_digest(hashlib.sha256(bytes.fromhex(token)).hexdigest(), room_id)

async def join(room_id: str, peer: Peer) -> Room | None:
    async with lock:
        now = time.monotonic()
        for expired in [key for key, until in retired.items() if until <= now]:
            retired.pop(expired, None)
        if room_id in retired:
            return None
        room = rooms.get(room_id)
        if room is None:
            if len(rooms) >= MAX_ROOMS or len(retired) + len(rooms) >= MAX_RETIRED:
                return None
            room = rooms[room_id] = Room()
        if room.sealed or len(room.peers) >= 2:
            return None
        room.peers.append(peer)
        if len(room.peers) == 2:
            room.sealed = True
            for member in room.peers:
                member.queue.put_nowait("ready")
        else:
            peer.queue.put_nowait("waiting")
        return room

async def leave(room_id: str, room: Room, peer: Peer) -> None:
    async with lock:
        if peer in room.peers:
            room.peers.remove(peer)
        for other in room.peers:
            while not other.queue.empty():
                other.queue.get_nowait()
            other.queue.put_nowait("peer_left")
        if not room.peers and rooms.get(room_id) is room:
            rooms.pop(room_id, None)
            retired[room_id] = time.monotonic() + RETIRED_TTL

async def relay_packet(room: Room, sender: Peer, packet: bytes) -> None:
    async with lock:
        if not room.sealed or len(room.peers) != 2:
            return
        for other in room.peers:
            if other is not sender and not other.queue.full():
                other.queue.put_nowait(packet)

async def writer(peer: Peer) -> None:
    while True:
        packet = await peer.queue.get()
        if isinstance(packet, str):
            await asyncio.wait_for(peer.ws.send_text(packet), timeout=5)
            if packet == "peer_left":
                await peer.ws.close(code=1000)
                return
        else:
            await asyncio.wait_for(peer.ws.send_bytes(packet), timeout=5)

async def reader(room: Room, peer: Peer) -> None:
    deadline = time.monotonic() + MAX_LIFETIME
    tokens = 100.0
    last = time.monotonic()
    while True:
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            await peer.ws.close(code=1000)
            return
        try:
            event = await asyncio.wait_for(peer.ws.receive(), timeout=min(JOIN_TIMEOUT, remaining))
        except asyncio.TimeoutError:
            await peer.ws.close(code=1000)
            return
        if event["type"] == "websocket.disconnect":
            return
        packet = event.get("bytes")
        if not isinstance(packet, bytes) or len(packet) != PACKET_SIZE:
            await peer.ws.close(code=1008)
            return
        now = time.monotonic()
        tokens = min(100.0, tokens + (now - last) * 70)
        last = now
        if tokens < 1:
            await peer.ws.close(code=1008)
            return
        tokens -= 1
        await relay_packet(room, peer, packet)

async def endpoint(ws: WebSocket) -> None:
    room_id = ws.path_params["room_id"]
    if not authorized(room_id, ws.headers.get("authorization", "")):
        await ws.close(code=1008)
        return
    peer = Peer(ws)
    room = await join(room_id, peer)
    if room is None:
        await ws.close(code=1008)
        return
    tasks = set()
    try:
        await ws.accept()
        tasks = {asyncio.create_task(reader(room, peer)), asyncio.create_task(writer(peer))}
        done, pending = await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
        for task in done:
            try:
                task.result()
            except (WebSocketDisconnect, RuntimeError, OSError, asyncio.TimeoutError):
                pass
    finally:
        # A cancelled ASGI scope must still retire the room and notify the peer.
        with CancelScope(shield=True):
            for task in tasks:
                task.cancel()
            try:
                if tasks:
                    await asyncio.gather(*tasks, return_exceptions=True)
            finally:
                await leave(room_id, room, peer)

async def health(_request):
    return JSONResponse({"status": "ok", "protocol": 1})

from rtc_signaling import endpoint as rtc_endpoint

app = Starlette(routes=[
    Route("/health", health),
    WebSocketRoute("/v1/rooms/{room_id}", endpoint),
    WebSocketRoute("/v1/rtc/{room_id}", rtc_endpoint),
])
