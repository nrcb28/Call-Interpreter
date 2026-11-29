import secrets
from starlette.testclient import TestClient
from private_voice import create_app

class FakeSynth:
    def render(self,text,language):
        return b"fixture"

def test_requires_auth_and_confirmation():
    token=secrets.token_urlsafe(32)
    with TestClient(create_app(FakeSynth(),token)) as client:
        body={"text":"Synthesized voice message. Hello","language":"en","confirmed":True,"disclosed":True}
        assert client.post("/v1/synthesize",json=body).status_code==401
        headers={"Authorization":"Bearer "+token}
        assert client.post("/v1/synthesize",json={**body,"confirmed":False},headers=headers).status_code==422
        assert client.post("/v1/synthesize",json={**body,"text":"Hello"},headers=headers).status_code==422
        assert client.post("/v1/synthesize",json=body,headers=headers).content==b"fixture"


def test_multilingual_disclosure():
    from private_voice import validate, PREFIX
    for language, prefix in PREFIX.items():
        assert validate({"text":prefix+"Test","language":language,"confirmed":True,"disclosed":True})==(prefix+"Test",language)
