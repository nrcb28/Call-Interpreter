import asyncio
import hashlib
import secrets

from starlette.testclient import TestClient
from starlette.websockets import WebSocketDisconnect
import pytest

from relay import app, authorized, retired, PACKET_SIZE

def credentials():
    token = secrets.token_bytes(32)
    return hashlib.sha256(token).hexdigest(), {"Authorization": "Bearer " + token.hex()}

def test_authentication():
    room, headers = credentials()
    assert authorized(room, headers["Authorization"])
    assert not authorized(room, "Bearer " + "00" * 32)
    assert not authorized("invalid", headers["Authorization"])

def test_two_peers_and_relay():
    room, headers = credentials()
    path = "/v1/rooms/" + room
    with TestClient(app) as client:
        with client.websocket_connect(path, headers=headers) as a:
            assert a.receive_text() == "waiting"
            with client.websocket_connect(path, headers=headers) as b:
                assert a.receive_text() == "ready"
                assert b.receive_text() == "ready"
                packet = secrets.token_bytes(PACKET_SIZE)
                a.send_bytes(packet)
                assert b.receive_bytes() == packet
                packet2 = secrets.token_bytes(PACKET_SIZE)
                b.send_bytes(packet2)
                assert a.receive_bytes() == packet2
                with pytest.raises(WebSocketDisconnect):
                    with client.websocket_connect(path, headers=headers):
                        pass
            assert a.receive_text() == "peer_left"

def test_invalid_packet():
    room, headers = credentials()
    with TestClient(app) as client:
        with client.websocket_connect("/v1/rooms/" + room, headers=headers) as a:
            assert a.receive_text() == "waiting"
            a.send_bytes(b"bad")
            with pytest.raises(WebSocketDisconnect):
                a.receive_bytes()

def test_bad_token():
    room, _ = credentials()
    with TestClient(app) as client:
        with pytest.raises(WebSocketDisconnect):
            with client.websocket_connect("/v1/rooms/" + room, headers={"Authorization":"Bearer "+"00"*32}):
                pass


def test_invite_cannot_be_reused_after_close():
    room, headers = credentials()
    path = "/v1/rooms/" + room
    with TestClient(app) as client:
        with client.websocket_connect(path, headers=headers) as a:
            assert a.receive_text() == "waiting"
        async def wait_for_retirement():
            async with asyncio.timeout(2):
                while room not in retired:
                    await asyncio.sleep(0.01)

        # The client can finish its close before the server processes the disconnect.
        client.portal.call(wait_for_retirement)
        with pytest.raises(WebSocketDisconnect):
            with client.websocket_connect(path, headers=headers):
                pass
