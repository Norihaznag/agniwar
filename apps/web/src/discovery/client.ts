import type {Device, ServerMessage} from '../../../../packages/shared/src/types';
export class Discovery extends EventTarget {
  private ws?: WebSocket;
  private delay=1000;
  private timer?:number;
  private stopped=false;
  private discovered:Device[]=[];
  private paired=new Map<string,Device>();
  device?:Device;
  peers:Device[]=[];
  connect(){
    const env=import.meta.env.VITE_SIGNAL_URL;
    const url=env || `${location.protocol==='https:'?'wss:':'ws:'}//${location.hostname}:8787/signal`;
    this.ws=new WebSocket(url);
    this.ws.onopen=()=>{this.delay=1000;this.emit('status','online');};
    this.ws.onmessage=e=>{
      let m:ServerMessage;
      try{m=JSON.parse(e.data)}catch{return;}
      if(m.type==='hello'){this.device=m.device;this.emit('hello',m);}
      if(m.type==='peers'){this.discovered=m.peers;this.publishPeers();}
      if(m.type==='signal')this.emit('signal',m);
      if(m.type==='error')this.emit('error',m.message);
      if(m.type==='pair-code')this.emit('pair-code',m);
      if(m.type==='pair-peer'){this.paired.set(m.device.id,m.device);this.publishPeers();this.emit('paired',m.device);}
      if(m.type==='pair-ended'){this.paired.delete(m.deviceId);this.publishPeers();this.emit('pair-ended',m.deviceId);}
      if(m.type==='pair-error')this.emit('pair-error',m.message);
    };
    this.ws.onclose=()=>{this.peers=[];this.discovered=[];this.paired.clear();this.emit('peers',[]);this.emit('status','offline');if(!this.stopped){this.timer=window.setTimeout(()=>this.connect(),this.delay);this.delay=Math.min(30000,this.delay*2);}};
    this.ws.onerror=()=>this.ws?.close();
  }
  private publishPeers(){
    const merged=new Map<string,Device>();
    for(const peer of this.discovered)merged.set(peer.id,peer);
    for(const peer of this.paired.values())merged.set(peer.id,peer);
    this.peers=[...merged.values()];
    this.emit('peers',this.peers);
  }
  private emit(type:string,detail:any){this.dispatchEvent(new CustomEvent(type,{detail}));}
  private sendMessage(message:unknown){
    if(this.ws?.readyState!==WebSocket.OPEN)throw new Error('Signaling is disconnected');
    this.ws.send(JSON.stringify(message));
  }
  send(to:string,data:unknown){this.sendMessage({type:'signal',to,data});}
  createPairCode(){this.sendMessage({type:'pair-create'});}
  joinPairCode(code:string){this.sendMessage({type:'pair-join',code});}
  close(){this.stopped=true;clearTimeout(this.timer);this.ws?.close();}
}
