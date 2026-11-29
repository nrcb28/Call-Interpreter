import secrets
from starlette.testclient import TestClient
from server import create_app

class FakeEngine:
    def process(self,audio,target):
        assert len(audio)==6400
        return {"text":"hello","language":"en","translation":"hola"}
def test_authenticated_caption():
    token=secrets.token_urlsafe(32)
    with TestClient(create_app(FakeEngine(),token)) as client:
        url="/v1/caption?target=es"
        headers={"Authorization":"Bearer "+token,"Content-Type":"application/octet-stream"}
        assert client.post(url,content=bytes(6400)).status_code==401
        assert client.post(url,content=bytes(6400),headers=headers).json()["translation"]=="hola"
        assert client.post(url,content=bytes(6399),headers=headers).status_code==400
        assert client.post(url,content=bytes(192001),headers=headers).status_code==400
        assert client.post("/v1/caption?target=xx",content=bytes(6400),headers=headers).status_code==400
