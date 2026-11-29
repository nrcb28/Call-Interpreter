import { PrivateCaptions } from "./captions.js";
import { Web } from "sip.js";

const el=id=>document.getElementById(id);
let user=null, epoch=0, phase="idle", busy=false;
const status=value=>{el("status").textContent=value;};
const captions=new PrivateCaptions((speaker,text,translation,language)=>{
  const node=el(speaker==="local"?"localCaption":"remoteCaption");
  node.textContent=language+": "+text+"\n"+(translation||"Traducción no disponible");
},value=>{el("captionStatus").textContent=value;});
function stopCaptions(){void captions.stop();el("captionToken").value="";el("captionConsent").checked=false;el("localCaption").textContent="";el("remoteCaption").textContent="";el("captionStatus").textContent="Subtítulos detenidos";}
function refresh(){
  el("settings").disabled=busy||user!==null;
  el("controls").disabled=busy||!user;
  el("call").disabled=phase!=="registered";
  el("answer").disabled=phase!=="ringing";
  el("hangup").disabled=!["dialing","ringing","active"].includes(phase);
  el("captionControls").disabled=phase!=="active";
}
function domain(value){
  if(!/^[a-zA-Z0-9.-]{1,253}$/.test(value)||value.startsWith(".")||value.endsWith("."))throw Error("Invalid domain");
  return value;
}
function endpoint(value){
  const u=new URL(value);
  if(u.protocol!=="wss:"||u.username||u.password||u.search||u.hash)throw Error("WSS required");
  return u.href;
}
async function stop(){
  stopCaptions();const old=user;user=null;++epoch;phase="idle";busy=false;
  el("password").value="";el("consent").checked=false;
  const stream=el("audio").srcObject;
  if(stream)stream.getTracks().forEach(track=>track.stop());
  el("audio").srcObject=null;refresh();
  if(old){
    try{old.localAudioTrack?.stop();}catch{}
    try{await old.hangup();}catch{}
    try{await old.unregister();}catch{}
    try{await old.disconnect();}catch{}
  }
}
async function register(){
  if(user||busy||!el("consent").checked)return;
  if(!window.isSecureContext||!navigator.mediaDevices){status("Se necesita un origen HTTPS seguro.");return;}
  const id=++epoch;busy=true;refresh();
  try{
    const host=domain(el("domain").value.trim()), server=endpoint(el("server").value.trim());
    const ext=el("extension").value, pass=el("password").value;
    if(!["1001","1002"].includes(ext)||pass.length<16)throw Error("Private test credentials required");
    const u=new Web.SimpleUser(server,{
      aor:"sip:"+ext+"@"+host,
      media:{constraints:{audio:true,video:false},remote:{audio:el("audio")}},
      userAgentOptions:{authorizationUsername:ext,authorizationPassword:pass,logLevel:"error",logBuiltinEnabled:false}
    });
    user=u;el("password").value="";
    u.delegate={
      onCallReceived:()=>{if(epoch===id){phase="ringing";status("Llamada entrante. Responde manualmente.");refresh();}},
      onCallAnswered:()=>{if(epoch===id){phase="active";status("Llamada activa.");refresh();}},
      onCallHangup:()=>{if(epoch===id){stopCaptions();phase="registered";status("Llamada finalizada.");refresh();}},
      onServerDisconnect:()=>{if(epoch===id){void stop();status("Centralita desconectada.");}}
    };
    await u.connect();if(epoch!==id)return;
    await u.register();if(epoch!==id)return;
    phase="registered";status("Registrado en la centralita de pruebas.");
  }catch{await stop();status("Registro no disponible: revisa TLS, cuenta y centralita.");}
  finally{busy=false;refresh();}
}
async function command(action){
  if(!user||busy)return;
  const id=epoch, u=user;busy=true;refresh();
  try{
    if(action==="call"&&phase==="registered"){
      const target=el("target").value;
      if(!["1001","1002"].includes(target)||target===el("extension").value)throw Error("Internal peer required");
      phase="dialing";status("Llamando…");await u.call("sip:"+target+"@"+domain(el("domain").value.trim()));
    }else if(action==="answer"&&phase==="ringing"){await u.answer();}
    else if(action==="hangup"&&["ringing","dialing","active"].includes(phase)){await u.hangup();}
  }catch{if(epoch===id){await stop();status("Operación SIP fallida; conexión cerrada.");}}
  finally{busy=false;refresh();}
}
el("captionStart").onclick=async()=>{
  if(phase!=="active"||!user||!el("captionConsent").checked)return;
  const token=el("captionToken").value;el("captionToken").value="";el("captionConsent").checked=false;
  try{
    const streams=[["local",user.localMediaStream],["remote",user.remoteMediaStream]].filter(([,stream])=>stream?.getAudioTracks().length);
    await captions.start(streams,token,el("captionTarget").value);
  }catch{stopCaptions();el("captionStatus").textContent="No se pudo iniciar: revisa las pistas, navegador y servidor privado.";}
};
el("captionStop").onclick=stopCaptions;
el("connect").onclick=()=>void register();
el("call").onclick=()=>void command("call");
el("answer").onclick=()=>void command("answer");
el("hangup").onclick=()=>void command("hangup");
el("disconnect").onclick=()=>void stop().then(()=>status("Desconectado."));
document.addEventListener("visibilitychange",()=>{if(document.hidden&&user){void stop();status("Sesión detenida al ocultar la página.");}});
window.addEventListener("pagehide",()=>void stop());
refresh();
