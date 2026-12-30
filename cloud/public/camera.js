import {Signal,wait,gather,iceConnection,connectionMessage} from './rtc.js';
const $=id=>document.getElementById(id);
let generation=0,pc=null,stream=null,wake=null,lastSession=null;
function state(label,key='idle',message=''){$('state').textContent=label;$('state').dataset.state=key;$('message').textContent=message}
async function cleanup(){
 generation++;
 if(pc){pc.onconnectionstatechange=null;pc.close();pc=null}
 if(stream){stream.getTracks().forEach(t=>t.stop());stream=null}
 $('video').srcObject=null;$('video').hidden=true;
 if(wake){try{await wake.release()}catch{}wake=null}
 $('start').disabled=false;$('stop').disabled=true;$('id').disabled=false;$('token').disabled=false;
}
$('stop').onclick=async()=>{await cleanup();state('Stopped','idle','Camera is off. Start again to pair.')};
$('form').onsubmit=async ev=>{
 ev.preventDefault();if($('start').disabled)return;
 const id=$('id').value, token=$('token').value.trim();
 const run=++generation;let signal;let localPc;
 $('start').disabled=true;$('stop').disabled=false;$('id').disabled=true;$('token').disabled=true;
 try{
  state('Authenticating','idle','Checking camera token…');
  signal=new Signal(id,'camera',token);const config=await signal.config();
  if(run!==generation)return;
  $('relay').textContent=config.relayConfigured?'TURN relay configured.':'Direct WebRTC mode. Some remote networks require a TURN relay.';
  if(typeof RTCPeerConnection==='undefined')throw Error('This WebView does not support WebRTC. Update Android System WebView.');
  if(!navigator.mediaDevices?.getUserMedia)throw Error('Camera access requires HTTPS and a compatible browser.');
  const capture=await navigator.mediaDevices.getUserMedia({video:{facingMode:{ideal:'environment'},width:{ideal:640},height:{ideal:480},frameRate:{ideal:20,max:30}},audio:false});
  if(run!==generation){capture.getTracks().forEach(t=>t.stop());return}
  stream=capture;$('video').srcObject=stream;$('video').hidden=false;await $('video').play().catch(()=>{});
  try{if('wakeLock'in navigator){const w=await navigator.wakeLock.request('screen');if(run!==generation){await w.release();return}wake=w}}catch{}
  if(run!==generation)return;
  state('Waiting for viewer','idle','Open the viewer and connect this camera now.');
  const start=Date.now();let offer;
  // Ignore offers created before this pairing window (allow 30s clock skew).
  while(run===generation&&Date.now()-start<120000){
   const out=await signal.request('offer');if(run!==generation)return;
   if(out.signal&&out.signal.session!==lastSession&&(!config.serverTime||out.signal.createdAt>=config.serverTime-30000)){offer=out.signal;break}
   await wait(2500);
  }
  if(run!==generation)return;
  if(!offer)throw Error('Pairing timed out. Start camera again and connect the viewer.');
  lastSession=offer.session;
  localPc=new RTCPeerConnection({iceServers:config.iceServers});pc=localPc;
  iceConnection(localPc,s=>{if(run===generation)state(s==='connected'?'Live':s,s,connectionMessage(s,config.relayConfigured))});
  await localPc.setRemoteDescription(offer.description);
  for(const track of stream.getTracks())localPc.addTrack(track,stream);
  await localPc.setLocalDescription(await localPc.createAnswer());await gather(localPc);
  if(run!==generation)return;
  await signal.request('answer',{method:'POST',body:{session:offer.session,description:localPc.localDescription.toJSON()}});
  if(run!==generation)return;
  if(localPc.connectionState!=='connected')state('Connecting','idle','Answer sent. Establishing the encrypted video connection…');
 }catch(e){if(run===generation){await cleanup();state('Error','failed',e.message)}}
};
addEventListener('pagehide',()=>{if(pc)pc.close();stream?.getTracks().forEach(t=>t.stop());wake?.release().catch(()=>{})});
