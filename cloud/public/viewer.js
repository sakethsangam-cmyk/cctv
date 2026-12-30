import {Signal,wait,gather,iceConnection,connectionMessage} from './rtc.js';
const $=id=>document.getElementById(id);
let password='',loginGeneration=0;
const slots=new Map();
for(const [id,name] of [['camera1','Entrance'],['camera2','Counter']]){
 const tile=document.createElement('article');tile.className='tile';
 tile.innerHTML='<div class="head"><strong></strong><span class="pill" data-state="idle">Offline</span></div><div class="frame"><span>Start the phone camera first</span><video autoplay muted playsinline hidden></video></div><div class="foot"><div class="controls"><button class="connect">Connect live</button><button class="disconnect secondary" disabled>Disconnect</button></div><p class="note" role="status">Not connected.</p></div>';
 tile.querySelector('strong').textContent=name;$('cameras').append(tile);
 const s={id,tile,pc:null,run:0,video:tile.querySelector('video'),pill:tile.querySelector('.pill'),note:tile.querySelector('.note'),connect:tile.querySelector('.connect'),stop:tile.querySelector('.disconnect')};slots.set(id,s);
 s.connect.onclick=()=>connect(s);s.stop.onclick=()=>disconnect(s);
}
function status(s,label,state,msg){s.pill.textContent=label;s.pill.dataset.state=state;s.note.textContent=msg}
function disconnect(s){s.run++;if(s.pc){s.pc.onconnectionstatechange=null;s.pc.close();s.pc=null}s.video.srcObject=null;s.video.hidden=true;s.connect.disabled=false;s.stop.disabled=true;status(s,'Offline','idle','Not connected.')}
async function connect(s){
 if(!password||s.connect.disabled)return;
 if(typeof RTCPeerConnection==='undefined'){status(s,'Unsupported','failed','Update Android System WebView to enable live video.');return;}
 const run=++s.run,signal=new Signal(s.id,'viewer',password);let pc;
 s.connect.disabled=true;s.stop.disabled=false;status(s,'Pairing','idle','Creating a connection offer…');
 try{
  const cfg=await signal.config();if(run!==s.run)return;
  pc=new RTCPeerConnection({iceServers:cfg.iceServers});s.pc=pc;
  pc.addTransceiver('video',{direction:'recvonly'});
  pc.ontrack=ev=>{if(run!==s.run)return;s.video.srcObject=ev.streams[0]||new MediaStream([ev.track]);s.video.hidden=false;s.video.play().catch(()=>{})};
  iceConnection(pc,v=>{if(run===s.run){status(s,v==='connected'?'Live':v,v,connectionMessage(v,cfg.relayConfigured));if(v==='failed')s.video.hidden=true}});
  await pc.setLocalDescription(await pc.createOffer());await gather(pc);if(run!==s.run)return;
  const session=typeof crypto.randomUUID==='function'?crypto.randomUUID():Array.from(crypto.getRandomValues(new Uint8Array(16)),(b,i)=>((i===4||i===6||i===8||i===10)?'-':'')+b.toString(16).padStart(2,'0')).join('');
  await signal.request('offer',{method:'POST',body:{session,description:pc.localDescription.toJSON()}});
  if(run!==s.run)return;
  status(s,'Waiting','idle','Offer sent. Waiting for the phone to answer…');
  const start=Date.now();let answer;
  while(run===s.run&&Date.now()-start<120000){
   const r=await signal.request('answer',{session});if(run!==s.run)return;
   if(r.signal){answer=r.signal;break}
   await wait(2500);
  }
  if(run!==s.run)return;
  if(!answer)throw Error('Camera did not answer. Restart the camera page and pair again.');
  await pc.setRemoteDescription(answer.description);if(run!==s.run)return;
  if(pc.connectionState!=='connected')status(s,'Connecting','idle','Establishing encrypted video…');
 }catch(e){if(run===s.run){disconnect(s);status(s,'Error','failed',e.message)}}
}
$('login').onsubmit=async ev=>{
 ev.preventDefault();const run=++loginGeneration,secret=$('password').value.trim();$('loginmsg').textContent='Checking credentials…';
 try{const cfg=await new Signal('camera1','viewer',secret).config();if(run!==loginGeneration)return;password=secret;$('password').value='';$('login').hidden=true;$('viewer').hidden=false;$('relay').textContent=cfg.relayConfigured?'TURN relay is configured.':'Direct WebRTC: TURN relay not configured. Some remote networks will not connect.';$('loginmsg').textContent=''}
 catch(e){if(run===loginGeneration)$('loginmsg').textContent=e.message}
};
$('logout').onclick=()=>{loginGeneration++;for(const s of slots.values())disconnect(s);password='';$('viewer').hidden=true;$('login').hidden=false};
addEventListener('pagehide',()=>{for(const s of slots.values())if(s.pc)s.pc.close()});
