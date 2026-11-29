export class PrivateCaptions {
  constructor(onLine,onStatus){this.onLine=onLine;this.onStatus=onStatus;this.active=false;this.epoch=0;this.nodes=[];this.pending=new Map();this.context=null;}
  async start(streams,token,target){
    await this.stop();
    if(!/^[A-Za-z0-9_-]{43}$/.test(token)||!["en","es","fr","de","it","pt"].includes(target))throw Error("Invalid configuration");
    if(!window.isSecureContext||document.hidden||!streams.length)throw Error("No authorized stream");
    const id=++this.epoch;
    const context=new AudioContext();this.context=context;
    try{
      await context.audioWorklet.addModule("./caption-worklet.js");
      await context.resume();
      if(id!==this.epoch||document.hidden)throw Error("Cancelled");
      this.active=true;
      for(const [speaker,stream] of streams){
        if(!stream?.getAudioTracks().length)continue;
        const source=context.createMediaStreamSource(stream);
        const worklet=new AudioWorkletNode(context,"ci-caption",{numberOfInputs:1,numberOfOutputs:1,outputChannelCount:[1]});
        const silent=context.createGain();silent.gain.value=0;
        source.connect(worklet);worklet.connect(silent);silent.connect(context.destination);
        this.nodes.push([source,worklet,silent]);
        worklet.port.onmessage=event=>void this.submit(id,speaker,event.data,token,target);
      }
      if(!this.nodes.length)throw Error("No audio tracks");
      this.onStatus("Subtítulos activos · servidor privado · sin grabación persistente");
    }catch(error){await this.stop();throw error;}
  }
  async submit(id,speaker,buffer,token,target){
    if(!(buffer instanceof ArrayBuffer)||buffer.byteLength>192000)return;
    const wipe=()=>new Uint8Array(buffer).fill(0);
    if(!this.active||id!==this.epoch||document.hidden||this.pending.has(speaker)){wipe();return;}
    const controller=new AbortController();this.pending.set(speaker,controller);
    const timer=setTimeout(()=>controller.abort(),25000);
    try{
      const response=await fetch("/v1/caption?target="+encodeURIComponent(target),{
        method:"POST",headers:{"Content-Type":"application/octet-stream","Authorization":"Bearer "+token},
        body:buffer,cache:"no-store",credentials:"omit",redirect:"error",signal:controller.signal});
      if(!response.ok)throw Error("Private server unavailable");
      const result=await response.json();
      if(this.active&&id===this.epoch&&!document.hidden&&typeof result.text==="string"){
        this.onLine(speaker,result.text.slice(0,2000),typeof result.translation==="string"?result.translation.slice(0,2000):"",String(result.language||"").slice(0,16));
      }
    }catch{if(this.active&&id===this.epoch)this.onStatus("Fragmento omitido: servidor ocupado, modelo ausente o conexión interrumpida.");}
    finally{clearTimeout(timer);wipe();if(this.pending.get(speaker)===controller)this.pending.delete(speaker);}
  }
  async stop(){
    ++this.epoch;this.active=false;
    for(const controller of this.pending.values())controller.abort();this.pending.clear();
    for(const [source,worklet,silent] of this.nodes){worklet.port.onmessage=null;source.disconnect();worklet.disconnect();silent.disconnect();worklet.port.close();}
    this.nodes=[];
    const context=this.context;this.context=null;if(context)await context.close().catch(()=>{});
  }
}
