// Processes only the MediaStream attached by the consenting application.
class CaptionWorklet extends AudioWorkletProcessor {
  constructor(){
    super();this.ratio=sampleRate/16000;this.phase=0;this.sum=0;this.count=0;
    this.frame=new Int16Array(320);this.offset=0;this.buffer=new Int16Array(96000);
    this.frames=0;this.voiced=0;this.silent=0;
  }
  accept(value){
    this.frame[this.offset++]=Math.max(-32768,Math.min(32767,Math.round(value*32768)));
    if(this.offset!==320)return;
    this.offset=0;
    let energy=0;for(const sample of this.frame)energy+=(sample/32768)**2;
    const speaking=energy/320>0.00005;
    if(!this.frames&&!speaking)return;
    this.buffer.set(this.frame,this.frames++*320);
    if(speaking){this.voiced++;this.silent=0;}else this.silent++;
    if(this.frames<300&&this.silent<30)return;
    if(this.voiced>=10){
      const chunk=this.buffer.slice(0,this.frames*320);
      this.port.postMessage(chunk.buffer,[chunk.buffer]);
    }
    this.buffer.fill(0);this.frames=0;this.voiced=0;this.silent=0;
  }
  process(inputs){
    const channel=inputs[0]?.[0];
    if(!channel)return true;
    for(const sample of channel){
      this.sum+=sample;this.count++;this.phase++;
      if(this.phase>=this.ratio){
        this.accept(this.sum/this.count);this.phase-=this.ratio;this.sum=0;this.count=0;
      }
    }
    return true;
  }
}
registerProcessor("ci-caption",CaptionWorklet);
