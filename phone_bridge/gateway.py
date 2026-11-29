"""Opt-in operator attachment to an EXISTING two-party Asterisk mixing bridge.
No dialing, call forwarding changes, recording files, or audio injection.
Run on the PBX host, with ARI HTTP and media bound to loopback.
"""
import argparse
import asyncio
import base64
import getpass
import re
import secrets
import sys
import uuid
from pathlib import Path
import httpx
import uvicorn
from websockets.asyncio.client import connect
from stream import Feed,app_for,decode_packet

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"caption_server"))
from server import OfflineEngine,TARGETS

class Receiver(asyncio.DatagramProtocol):
    def __init__(self,feed,queue):
        self.feed=feed;self.queue=queue;self.port=None;self.last=None;self.buf=bytearray()
    def clear(self):
        self.buf[:]=b"\x00"*len(self.buf);self.buf.clear();self.last=None
    def datagram_received(self,data,addr):
        if not self.feed.viewing() or addr!=("127.0.0.1",self.port):return
        decoded=decode_packet(data)
        if decoded is None:return
        seq,ts,ssrc,pcm=decoded
        if self.last is not None and (seq,ts,ssrc)!=((self.last[0]+1)&65535,(self.last[1]+160)&0xffffffff,self.last[2]):
            self.clear();self.feed.dropped+=1
        self.last=(seq,ts,ssrc)
        self.buf.extend(pcm);pcm[:]=b"\x00"*len(pcm)
        if len(self.buf)>=96000:
            chunk=self.buf;self.buf=bytearray()
            try:self.queue.put_nowait(chunk)
            except asyncio.QueueFull:chunk[:]=b"\x00"*len(chunk);self.feed.dropped+=1

async def run(args,password,engine,token):
    feed=Feed(token,args.ttl)
    queue=asyncio.Queue(1)
    receiver=Receiver(feed,queue)
    transport,_=await asyncio.get_running_loop().create_datagram_endpoint(lambda:receiver,local_addr=("127.0.0.1",0))
    port=transport.get_extra_info("sockname")[1]
    app="ci-"+uuid.uuid4().hex
    media="ci-media-"+uuid.uuid4().hex
    auth="Basic "+base64.b64encode((args.user+":"+password).encode()).decode()
    base="http://127.0.0.1:8088/ari"
    async with httpx.AsyncClient(base_url=base+"/",auth=(args.user,password),timeout=4,trust_env=False,follow_redirects=False) as ari:
        async def request(method,path,**params):
            response=await ari.request(method,path,params=params);response.raise_for_status()
            return response.json() if response.content else None
        server=None;tasks=[]
        try:
            async with connect("ws://127.0.0.1:8088/ari/events?app="+app,additional_headers={"Authorization":auth},open_timeout=5,max_size=65536,proxy=None) as events:
                async def drain():
                    async for _ in events:pass
                tasks.append(asyncio.create_task(drain()))
                bridge=await request("GET","bridges/"+args.bridge)
                members=set(bridge.get("channels",[]))
                if len(members)!=2 or bridge.get("bridge_type")!="mixing":raise RuntimeError("Two-party mixing bridge required")
                await request("POST","channels/externalMedia",channelId=media,app=app,external_host="127.0.0.1:"+str(port),format="ulaw",encapsulation="rtp",transport="udp",connection_type="client",direction="both")
                await request("POST","bridges/"+args.bridge+"/addChannel",channel=media)
                var=await request("GET","channels/"+media+"/variable",variable="UNICASTRTP_LOCAL_PORT")
                receiver.port=int(var["value"])
                if not 1<=receiver.port<=65535:raise RuntimeError("Invalid media port")
                async def unchanged():
                    current=await request("GET","bridges/"+args.bridge)
                    return set(current.get("channels",[]))==members|{media}
                async def watch():
                    try:
                        while feed.active():
                            if tasks[0].done() or not await unchanged():break
                            await asyncio.sleep(.8)
                    finally:feed.close()
                async def infer():
                    while feed.active():
                        audio=await queue.get()
                        try:
                            work=asyncio.create_task(asyncio.to_thread(engine.process,audio,args.target))
                            try:result=await asyncio.shield(work)
                            except asyncio.CancelledError:
                                # Native inference cannot be stopped safely by cancelling its awaiter.
                                await asyncio.gather(work,return_exceptions=True)
                                raise
                            if feed.viewing() and await unchanged():feed.publish(result)
                        except Exception:feed.dropped+=1
                        finally:audio[:]=b"\x00"*len(audio);queue.task_done()
                tasks.extend([asyncio.create_task(watch()),asyncio.create_task(infer())])
                server=uvicorn.Server(uvicorn.Config(app_for(feed),host="127.0.0.1",port=8770,access_log=False,log_level="warning",limit_concurrency=8))
                tasks.append(asyncio.create_task(server.serve()))
                print("Temporary viewer token (share privately): "+token,flush=True)
                while feed.active() and not any(task.done() for task in tasks):
                    await asyncio.sleep(.25)
        finally:
            feed.close();receiver.clear();transport.close()
            if server:server.should_exit=True
            # Let active native inference complete, but never publish after close.
            try:await ari.delete("channels/"+media)
            except httpx.HTTPError:pass
            for task in tasks:
                if not task.done():task.cancel()
            await asyncio.gather(*tasks,return_exceptions=True)
            while not queue.empty():
                chunk=queue.get_nowait();chunk[:]=b"\x00"*len(chunk)

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--bridge",required=True)
    parser.add_argument("--user",required=True)
    parser.add_argument("--model",required=True,type=Path)
    parser.add_argument("--target",choices=sorted(TARGETS),default="es")
    parser.add_argument("--ttl",type=int,default=900)
    args=parser.parse_args()
    if not re.fullmatch(r"[A-Za-z0-9_.-]{1,100}",args.bridge) or not re.fullmatch(r"[A-Za-z0-9_.-]{1,64}",args.user) or not 60<=args.ttl<=1800:parser.error("Invalid bridge, user or TTL")
    if input("All participants informed and explicitly consent to live transcription/translation? Type YES: ")!="YES":return
    password=getpass.getpass("Local ARI password: ")
    engine=OfflineEngine(args.model)
    asyncio.run(run(args,password,engine,secrets.token_urlsafe(32)))

if __name__=="__main__":main()
