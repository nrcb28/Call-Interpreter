import secrets
from starlette.testclient import TestClient
from server import create_app

class FakeEngine:
    def process(self,audio,target):
        assert len(audio)==6400
        return {"text":"hello","language":"en","translation":"hola"}
    def translate(self,text,source,target):return "hola"
def test_authenticated_caption():
    root=secrets.token_urlsafe(32)
    with TestClient(create_app(FakeEngine(),root)) as client:
        url="/v1/caption?target=es"
        admin={"Authorization":"Bearer "+root}
        assert client.post(url,content=bytes(6400)).status_code==401
        assert client.post(url,content=bytes(6400),headers=admin).status_code==401
        token=client.post("/v1/sessions",headers=admin,json={"scopes":["caption"],"ttl":600}).json()["token"]
        headers={"Authorization":"Bearer "+token,"Content-Type":"application/octet-stream"}
        assert client.post(url,content=bytes(6400),headers=headers).json()["translation"]=="hola"
        assert client.post(url,content=bytes(6399),headers=headers).status_code==400
        assert client.post(url,content=bytes(192001),headers=headers).status_code==400
        assert client.post("/v1/caption?target=xx",content=bytes(6400),headers=headers).status_code==400
        assert client.post(url,content=bytes(6400),headers=headers).status_code==429
        assert client.post("/v1/translate",headers=headers,json={}).status_code==403
        assert client.post("/v1/sessions/revoke",headers=admin,json={"token":token}).status_code==200
        assert client.post(url,content=bytes(6400),headers=headers).status_code==401
def test_translate_and_capabilities():
    root=secrets.token_urlsafe(32)
    with TestClient(create_app(FakeEngine(),root)) as client:
        admin={"Authorization":"Bearer "+root}
        assert client.post("/v1/sessions",headers=admin,json={"scopes":["voice"],"ttl":600}).status_code==400
        token=client.post("/v1/sessions",headers=admin,json={"scopes":["translate"],"ttl":60}).json()["token"]
        headers={"Authorization":"Bearer "+token}
        assert client.get("/v1/capabilities",headers=headers).json()["cloud_fallback"] is False
        assert client.post("/v1/translate",headers=headers,json={"text":"hello","source":"en","target":"es"}).json()["translation"]=="hola"
        assert client.post("/v1/sessions",headers=headers,json={"scopes":["translate"],"ttl":60}).status_code==401
