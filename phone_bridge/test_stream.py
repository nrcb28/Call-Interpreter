import secrets
import struct
from starlette.testclient import TestClient
from stream import Feed,app_for,decode_packet,ulaw

def test_pcmu():
    packet=struct.pack("!BBHII",128,0,65535,160,1)+bytes([255])*160
    seq,ts,ssrc,pcm=decode_packet(packet)
    assert (seq,ts,ssrc)==(65535,160,1)
    assert pcm==bytes(640)
    assert ulaw(0)<0 and ulaw(128)>0
    assert decode_packet(packet[:-1]) is None
    assert decode_packet(bytes([144])+packet[1:]) is None

def test_private_feed():
    clock=[0]
    token=secrets.token_urlsafe(32)
    feed=Feed(token,60,lambda:clock[0])
    client=TestClient(app_for(feed))
    path="/v1/phone/captions"
    assert client.get(path).status_code==401
    assert client.get(path,headers={"Authorization":"Bearer "+secrets.token_urlsafe(32)}).status_code==401
    headers={"Authorization":"Bearer "+token}
    feed.publish({"text":"not started"})
    assert not feed.lines
    assert client.get(path,headers=headers).json()["active"]
    for _ in range(10):feed.publish({"text":"hello","translation":"hola","language":"en"})
    response=client.get(path,headers=headers)
    assert response.headers["cache-control"]=="no-store"
    assert len(response.json()["lines"])==8
    assert response.json()["lines"][-1]["seq"]==10
    clock[0]=60
    assert client.get(path,headers=headers).json()=={"active":False,"lines":[],"dropped":0}
    feed.publish({"text":"no"})
    assert not feed.lines

def test_viewer_lease():
    clock=[0]
    feed=Feed(secrets.token_urlsafe(32),1800,lambda:clock[0])
    assert feed.active() and not feed.viewing()
    feed.touch()
    assert feed.viewing()
    clock[0]=9
    feed.touch()
    clock[0]=19
    assert not feed.active()
    feed.touch()
    assert not feed.viewing()
