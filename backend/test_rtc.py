import hashlib
import secrets
from starlette.testclient import TestClient
from starlette.websockets import WebSocketDisconnect
import pytest
from relay import app
from rtc_signaling import parse_signal

def test_invalid_signals():
    for value in ["{}",'{"type":"ice","mid":"a","index":true,"candidate":"candidate:x"}',"x"*40000]:
        with pytest.raises(ValueError):parse_signal(value)

def test_signal_flow():
    token=secrets.token_bytes(32)
    path="/v1/rtc/"+hashlib.sha256(token).hexdigest()
    headers={"Authorization":"Bearer "+token.hex()}
    with TestClient(app) as client:
        with client.websocket_connect(path,headers=headers) as a:
            assert a.receive_json()["type"]=="waiting"
            with client.websocket_connect(path,headers=headers) as b:
                assert a.receive_json()["role"]=="offerer"
                assert b.receive_json()["role"]=="answerer"
                offer={"type":"offer","sdp":"v=0\r\n"}
                a.send_json(offer);assert b.receive_json()==offer
                answer={"type":"answer","sdp":"v=0\r\n"}
                b.send_json(answer);assert a.receive_json()==answer
                ice={"type":"ice","mid":"0","index":0,"candidate":"candidate:test"}
                a.send_json(ice);assert b.receive_json()==ice
            assert a.receive_json()["type"]=="peer_left"
        with pytest.raises(WebSocketDisconnect):
            with client.websocket_connect(path,headers=headers):pass
