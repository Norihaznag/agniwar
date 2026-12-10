import { randomBytes, randomUUID } from 'node:crypto';
import type { IncomingMessage } from 'node:http';
import type { WebSocket } from 'ws';
import { peers, discoveryScopes, broadcast, canSignal, type Peer } from './presence.js';
import { clientAddress } from './security.js';
import { newCode, CODE_TTL } from './sessions.js';

const colors = ['Blue','Silver','Green','Orange','Violet','Golden','Quiet','Swift'];
const animals = ['Panther','Fox','Falcon','Tiger','Otter','Lynx','Robin','Wolf'];
const pick = (a:string[]) => a[randomBytes(1)[0] % a.length];
function deviceType(ua:string):string {
 if(/iPad/i.test(ua))return 'Tablet';
 if(/iPhone|iPod/i.test(ua))return 'iPhone';
 if(/Android/i.test(ua))return /Mobile/i.test(ua)?'Android phone':'Tablet';
 if(/Windows/i.test(ua))return 'Windows PC';
 if(/Macintosh|Mac OS/i.test(ua))return 'Mac';
 if(/Linux/i.test(ua))return 'Linux PC';
 return 'Device';
}
function send(p:Peer,data:unknown){if(p.ws.readyState===1)p.ws.send(JSON.stringify(data));}

type PairSession={hostId:string;expiresAt:number};
const pairings=new Map<string,PairSession>();
const hostCodes=new Map<string,string>();
const attempts=new Map<string,{count:number;resetAt:number}>();
const CODE_PATTERN=/^[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{10}$/;

function cleanPairings(now=Date.now()){
 for(const [code,pair] of pairings){
  if(pair.expiresAt<=now || !peers.has(pair.hostId)){
   pairings.delete(code);
   if(hostCodes.get(pair.hostId)===code)hostCodes.delete(pair.hostId);
  }
 }
 for(const [address,entry] of attempts)if(entry.resetAt<=now)attempts.delete(address);
}
function removePeerPairs(peer:Peer){
 const code=hostCodes.get(peer.device.id);
 if(code){pairings.delete(code);hostCodes.delete(peer.device.id);}
 for(const id of peer.pairedWith){
  const other=peers.get(id);
  if(other){other.pairedWith.delete(peer.device.id);send(other,{type:'pair-ended',deviceId:peer.device.id});}
 }
 peer.pairedWith.clear();
}
function createPairCode(peer:Peer){
 cleanPairings();
 if(peer.pairedWith.size){send(peer,{type:'pair-error',message:'Finish the current paired connection before creating another code.'});return;}
 const previous=hostCodes.get(peer.device.id);
 if(previous)pairings.delete(previous);
 let code=newCode();
 while(pairings.has(code))code=newCode();
 const expiresAt=Date.now()+CODE_TTL;
 pairings.set(code,{hostId:peer.device.id,expiresAt});
 hostCodes.set(peer.device.id,code);
 send(peer,{type:'pair-code',code,expiresAt});
}
function joinPairCode(peer:Peer,rawCode:unknown,address:string){
 cleanPairings();
 const now=Date.now();
 const entry=attempts.get(address);
 if(!entry || entry.resetAt<=now)attempts.set(address,{count:1,resetAt:now+60000});
 else if(++entry.count>8){send(peer,{type:'pair-error',message:'Too many code attempts. Wait one minute and try again.'});return;}
 const code=typeof rawCode==='string'?rawCode.trim().toUpperCase().replace(/[ -]/g,''):'';
 if(!CODE_PATTERN.test(code)){send(peer,{type:'pair-error',message:'Enter the complete 10-character connection code.'});return;}
 const session=pairings.get(code);
 if(!session || session.expiresAt<=now){send(peer,{type:'pair-error',message:'This code is invalid, expired or already used.'});return;}
 const host=peers.get(session.hostId);
 if(!host || host.device.id===peer.device.id){pairings.delete(code);send(peer,{type:'pair-error',message:'This code is invalid, expired or already used.'});return;}
 if(peer.pairedWith.size || host.pairedWith.size){send(peer,{type:'pair-error',message:'One of these devices is already paired. Finish its current connection first.'});return;}
 pairings.delete(code);
 hostCodes.delete(host.device.id);
 host.pairedWith.add(peer.device.id);
 peer.pairedWith.add(host.device.id);
 send(host,{type:'pair-peer',device:peer.device});
 send(peer,{type:'pair-peer',device:host.device});
}

export function attach(ws:WebSocket,req:IncomingMessage){
 if(peers.size>=Number(process.env.MAX_CONNECTIONS||1000)){ws.close(1013,'Server busy');return;}
 const device={id:randomUUID(),name:`${pick(colors)} ${pick(animals)}`,type:deviceType(req.headers['user-agent']||'')};
 const peer:Peer={ws,device,scopes:discoveryScopes(clientAddress(req),process.argv.includes('--lan')),pairedWith:new Set(),endsAt:Date.now()+12*60*60*1000,alive:true,count:0,reset:Date.now()+10000};
 peers.set(device.id,peer);send(peer,{type:'hello',device});broadcast();
 ws.on('pong',()=>{peer.alive=true;});
 ws.on('message',raw=>{
  if(Date.now()>peer.reset){peer.reset=Date.now()+10000;peer.count=0;}
  if(++peer.count>100){ws.close(1008,'Rate limit');return;}
  let msg:any;try{msg=JSON.parse(raw.toString());}catch{ws.close(1003,'Invalid message');return;}
  if(msg?.type==='pair-create'){createPairCode(peer);return;}
  if(msg?.type==='pair-join'){joinPairCode(peer,msg.code,clientAddress(req));return;}
  if(msg && msg.type==='signal' && typeof msg.to==='string' && msg.data && typeof msg.data==='object'){
   const dest=peers.get(msg.to);
   if(dest && canSignal(peer,dest))send(dest,{type:'signal',from:device.id,data:msg.data});
  }
 });
 ws.on('close',()=>{removePeerPairs(peer);const code=hostCodes.get(device.id);if(code){pairings.delete(code);hostCodes.delete(device.id);}peers.delete(device.id);broadcast();});
 ws.on('error',()=>ws.terminate());
}
