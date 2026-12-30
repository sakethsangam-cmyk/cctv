// Shared browser-only signaling and WebRTC helpers.
export class Signal {
 constructor(camera,role,secret){this.camera=camera;this.role=role;this.secret=secret}
 async request(op,{method='GET',body,session}={}){
  const q=new URLSearchParams({op,camera:this.camera,role:this.role});
  if(session)q.set('session',session);
  const headers=this.role==='viewer'?{Authorization:'Bearer '+this.secret}:{'X-Camera-Token':this.secret};
  if(body)headers['Content-Type']='application/json';
  const r=await fetch('/api/live?'+q,{method,headers,body:body?JSON.stringify(body):undefined,cache:'no-store'});
  const data=await r.json().catch(()=>({}));
  if(!r.ok)throw Error(data.error||('Signaling error HTTP '+r.status));
  return data;
 }
 config(){return this.request('config')}
}
export function wait(ms){return new Promise(resolve=>setTimeout(resolve,ms))}
export async function gather(pc){
 if(pc.iceGatheringState==='complete')return;
 await new Promise(resolve=>{
  let timer;
  const finish=()=>{clearTimeout(timer);pc.removeEventListener('icegatheringstatechange',check);resolve()};
  const check=()=>{if(pc.iceGatheringState==='complete')finish()};
  pc.addEventListener('icegatheringstatechange',check);
  timer=setTimeout(finish,18000);
  check();
 });
 if(!pc.localDescription)throw Error('No local WebRTC description');
}
export function iceConnection(pc,onState){
 pc.onconnectionstatechange=()=>onState(pc.connectionState);
 pc.oniceconnectionstatechange=()=>{if(pc.iceConnectionState==='failed')onState('failed')};
}
export function connectionMessage(state,relayConfigured){
 if(state==='connected')return 'Live stream connected';
 if(state==='failed')return relayConfigured?'Connection failed. Retry pairing; check TURN relay.':'Direct connection failed. A TURN relay is required on some mobile networks.';
 if(state==='disconnected')return 'Connection interrupted. Stop and start a new pairing if it does not recover.';
 if(state==='closed')return 'Connection closed';
 return 'Connecting…';
}
