package com.callinterpreter

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import com.callinterpreter.core.RoomInvite
import okhttp3.*
import org.json.JSONObject
import org.webrtc.*
import org.webrtc.audio.JavaAudioDeviceModule
import java.net.URI
import java.util.concurrent.TimeUnit

/** Foreground human-audio-only WebRTC lab. No access to other apps' audio. */
internal class RtcEngine(private val context:Context,private val onStatus:(String)->Unit):AutoCloseable {
    companion object{const val included=true}
    private val main=Handler(Looper.getMainLooper())
    private var running=false
    private var generation=0L
    private var factory:PeerConnectionFactory?=null
    private var adm:JavaAudioDeviceModule?=null
    private var peer:PeerConnection?=null
    private var source:AudioSource?=null
    private var track:AudioTrack?=null
    private var ws:WebSocket?=null
    private var client:OkHttpClient?=null
    private var localSdpSent=false
    private var remoteSdpSet=false
    private var role=""
    private val localIce=ArrayDeque<IceCandidate>()
    private val remoteIce=ArrayDeque<IceCandidate>()
    private val audio=context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var previousMode:Int?=null
    private fun post(id:Long,action:()->Unit){main.post{if(running&&generation==id)action()}}
    private fun fail(){close();onStatus("WebRTC detenido: revisa red, certificado, permisos y señalización.")}
    private fun send(obj:JSONObject){check(ws?.send(obj.toString())==true)}
    fun start(endpoint:String,invite:String,stun:String) {
        if(running)return
        try{
            check(audio.mode==AudioManager.MODE_NORMAL && !VoipServiceStore.isActive() && LiveStore.state.value.session==null)
            val uri=URI(endpoint.trim())
            require(uri.scheme=="wss"&&!uri.host.isNullOrBlank()&&uri.userInfo==null&&uri.rawQuery==null&&uri.rawFragment==null&&uri.path.orEmpty() in listOf("","/"))
            require(stun.isBlank()||stun.matches(Regex("stuns?:[A-Za-z0-9.-]+(:[0-9]{1,5})?")))
            running=true;val id=++generation;onStatus("Preparando WebRTC…")
            main.postDelayed({if(running&&generation==id&&peer?.iceConnectionState() !in setOf(PeerConnection.IceConnectionState.CONNECTED,PeerConnection.IceConnectionState.COMPLETED))fail()},125_000)
            previousMode=audio.mode;audio.mode=AudioManager.MODE_IN_COMMUNICATION
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions())
            val module=JavaAudioDeviceModule.builder(context).createAudioDeviceModule();adm=module
            val f=PeerConnectionFactory.builder().setAudioDeviceModule(module).createPeerConnectionFactory();factory=f
            val ice=if(stun.isBlank())emptyList() else listOf(PeerConnection.IceServer.builder(stun).createIceServer())
            val config=PeerConnection.RTCConfiguration(ice).apply{sdpSemantics=PeerConnection.SdpSemantics.UNIFIED_PLAN}
            val p=f.createPeerConnection(config,object:PeerConnection.Observer{
                override fun onSignalingChange(state:PeerConnection.SignalingState){}
                override fun onIceConnectionChange(state:PeerConnection.IceConnectionState){
                    post(id){
                        onStatus("ICE: "+state.name)
                        if(state in setOf(PeerConnection.IceConnectionState.FAILED,PeerConnection.IceConnectionState.CLOSED))fail()
                    }
                }
                override fun onIceConnectionReceivingChange(receiving:Boolean){}
                override fun onIceGatheringChange(state:PeerConnection.IceGatheringState){}
                override fun onIceCandidate(candidate:IceCandidate){post(id){
                    try{if(localSdpSent)sendIce(candidate) else{check(localIce.size<64);localIce.addLast(candidate)}}catch(e:Exception){fail()}
                }}
                override fun onIceCandidatesRemoved(candidates:Array<out IceCandidate>){}
                override fun onAddStream(stream:MediaStream){}
                override fun onRemoveStream(stream:MediaStream){}
                override fun onDataChannel(channel:DataChannel){channel.close()}
                override fun onRenegotiationNeeded(){}
                override fun onAddTrack(receiver:RtpReceiver,streams:Array<out MediaStream>){}
            })?:error("No PeerConnection")
            peer=p
            val src=f.createAudioSource(MediaConstraints());source=src
            val tx=f.createAudioTrack("ci-voice",src);track=tx
            tx.setEnabled(false) // Only enable when signaling has paired two explicitly consenting peers.
            check(p.addTrack(tx,listOf("ci-audio"))!=null)
            val c=OkHttpClient.Builder().connectTimeout(10,TimeUnit.SECONDS).pingInterval(20,TimeUnit.SECONDS)
                .followRedirects(false).followSslRedirects(false).build();client=c
            RoomInvite.parse(invite).use{code->
                val request=Request.Builder().url(endpoint.trim().trimEnd('/')+"/v1/rtc/"+code.roomId)
                    .header("Authorization",code.authorization).build()
                ws=c.newWebSocket(request,object:WebSocketListener(){
                    override fun onMessage(webSocket:WebSocket,text:String){post(id){try{signal(JSONObject(text))}catch(e:Exception){fail()}}}
                    override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?){post(id){fail()}}
                    override fun onClosed(webSocket:WebSocket,code:Int,reason:String){post(id){fail()}}
                    override fun onClosing(webSocket:WebSocket,code:Int,reason:String){post(id){fail()}}
                })
            }
        }catch(e:Exception){fail()}catch(e:LinkageError){fail()}
    }
    private fun sendIce(c:IceCandidate){
        send(JSONObject().put("type","ice").put("mid",c.sdpMid.orEmpty()).put("index",c.sdpMLineIndex).put("candidate",c.sdp))
    }
    private fun signal(obj:JSONObject){
        when(obj.getString("type")){
            "waiting"->onStatus("Esperando al otro participante…")
            "ready"->{
                role=obj.getString("role");check(role in setOf("offerer","answerer"))
                track?.setEnabled(true);onStatus("Negociando DTLS-SRTP…")
                if(role=="offerer")create(true)
            }
            "offer"->{check(role=="answerer");setRemote(SessionDescription.Type.OFFER,obj.getString("sdp"))}
            "answer"->{check(role=="offerer");setRemote(SessionDescription.Type.ANSWER,obj.getString("sdp"))}
            "ice"->{
                val c=IceCandidate(obj.getString("mid"),obj.getInt("index"),obj.getString("candidate"))
                if(remoteSdpSet)check(peer?.addIceCandidate(c)==true)
                else{check(remoteIce.size<64);remoteIce.addLast(c)}
            }
            "peer_left"->{close();onStatus("El otro participante ha salido.")}
            else->error("Unexpected signaling")
        }
    }
    private fun create(offer:Boolean){
        val p=peer?:error("No peer");val id=generation
        val listener=object:SdpObserver{
            override fun onCreateSuccess(sdp:SessionDescription){post(id){
                p.setLocalDescription(object:SdpObserver{
                    override fun onCreateSuccess(s:SessionDescription){}
                    override fun onSetSuccess(){post(id){try{
                        send(JSONObject().put("type",if(offer)"offer" else "answer").put("sdp",sdp.description))
                        localSdpSent=true;while(localIce.isNotEmpty())sendIce(localIce.removeFirst())
                    }catch(e:Exception){fail()}}}
                    override fun onCreateFailure(error:String){post(id){fail()}}
                    override fun onSetFailure(error:String){post(id){fail()}}
                },sdp)
            }}
            override fun onSetSuccess(){}
            override fun onCreateFailure(error:String){post(id){fail()}}
            override fun onSetFailure(error:String){post(id){fail()}}
        }
        if(offer)p.createOffer(listener,MediaConstraints())else p.createAnswer(listener,MediaConstraints())
    }
    private fun setRemote(type:SessionDescription.Type,sdp:String){
        require(sdp.length<=32768)
        val p=peer?:error("No peer");val id=generation
        p.setRemoteDescription(object:SdpObserver{
            override fun onCreateSuccess(s:SessionDescription){}
            override fun onSetSuccess(){post(id){try{
                remoteSdpSet=true;while(remoteIce.isNotEmpty())check(p.addIceCandidate(remoteIce.removeFirst()))
                if(type==SessionDescription.Type.OFFER)create(false)
            }catch(e:Exception){fail()}}}
            override fun onCreateFailure(error:String){post(id){fail()}}
            override fun onSetFailure(error:String){post(id){fail()}}
        },SessionDescription(type,sdp))
    }
    fun mute(value:Boolean){if(running&&role.isNotBlank())track?.setEnabled(!value)}
    override fun close(){
        running=false;generation++
        ws?.cancel();ws=null;client?.dispatcher?.cancelAll();client?.connectionPool?.evictAll();client?.dispatcher?.executorService?.shutdown();client=null
        runCatching{peer?.close();peer?.dispose()};peer=null
        runCatching{track?.dispose()};track=null;runCatching{source?.dispose()};source=null
        runCatching{factory?.dispose()};factory=null;runCatching{adm?.release()};adm=null
        previousMode?.let{if(audio.mode==AudioManager.MODE_IN_COMMUNICATION)runCatching{audio.mode=it}};previousMode=null
        localIce.clear();remoteIce.clear();role="";localSdpSent=false;remoteSdpSet=false
    }
}
