import { timingSafeEqual, createHmac } from 'node:crypto';

const CAMERAS = new Set(['camera1','camera2']);
const MAX_SDP = 64 * 1024;
const SESSION_MS = 180000;
const HEADER = {'Cache-Control':'private, no-store','X-Content-Type-Options':'nosniff'};
const json = (data,status=200)=>Response.json(data,{status,headers:HEADER});
function eq(a,b){
  if(!a||!b)return false;
  const x=Buffer.from(a),y=Buffer.from(b);
  return x.length===y.length && timingSafeEqual(x,y);
}
function validSession(s){return typeof s==='string' && /^[0-9a-f-]{36}$/i.test(s)}
function description(x,type){
  return x?.type===type && typeof x.sdp==='string' && x.sdp.length>0 && x.sdp.length<=MAX_SDP;
}
function iceConfig(env,now){
  const stun=(env.CCTV_STUN_URLS||'stun:stun.l.google.com:19302').split(',').map(x=>x.trim()).filter(x=>/^stuns?:/i.test(x));
  const turn=(env.CCTV_TURN_URLS||'').split(',').map(x=>x.trim()).filter(x=>/^turns?:/i.test(x));
  const iceServers=stun.length?[{urls:stun}]:[];
  const relayConfigured=turn.length>0&&Boolean(env.CCTV_TURN_SHARED_SECRET);
  if(relayConfigured){
    // coturn REST API: time-limited credentials, secret remains server-side.
    const username=(Math.floor(now/1000)+3600)+':cctv';
    const credential=createHmac('sha1',env.CCTV_TURN_SHARED_SECRET).update(username).digest('base64');
    iceServers.push({urls:turn,username,credential});
  }
  return {iceServers,relayConfigured,serverTime:now};
}
export function createLiveHandler({store,env=process.env,clock=Date.now}){
 return async function handle(req){
  const u=new URL(req.url),op=u.searchParams.get('op'),cam=u.searchParams.get('camera'),method=req.method;
  if(!CAMERAS.has(cam))return json({error:'Invalid camera'},400);
  const route=method+' '+op;
  const role=route==='GET config'?u.searchParams.get('role'):
    ({'POST offer':'viewer','GET offer':'camera','POST answer':'camera','GET answer':'viewer'})[route];
  if(role!=='viewer'&&role!=='camera')return json({error:'Not found'},404);
  const password=env.CCTV_VIEWER_PASSWORD;
  const token=cam==='camera1'?env.CCTV_CAMERA1_TOKEN:env.CCTV_CAMERA2_TOKEN;
  if(!password||password.length<24||!token||token.length<24)return json({error:'Live authentication is not configured'},503);
  if(role==='viewer'?!eq(req.headers.get('authorization'),'Bearer '+password):!eq(req.headers.get('x-camera-token'),token))
    return json({error:role==='viewer'?'Incorrect viewer password':'Invalid camera token'},401);
  if(op==='config'){console.info('WebRTC authenticated '+role+' '+cam);return json(iceConfig(env,clock()));}
  const now=clock(),offerPath='cctv/live/'+cam+'/offer.json',answerPath='cctv/live/'+cam+'/answer.json';
  const fresh=x=>x&&typeof x.createdAt==='number'&&now-x.createdAt>=0&&now-x.createdAt<SESSION_MS;
  try{
   if(method==='POST'){
     if(Number(req.headers.get('content-length')||0)>MAX_SDP+4096)return json({error:'Payload too large'},413);
     const raw=await req.text();
     if(raw.length>MAX_SDP+4096)return json({error:'Payload too large'},413);
     let body;
     try{body=JSON.parse(raw)}catch{return json({error:'Invalid JSON'},400)}
     if(!validSession(body.session)||!description(body.description,op))return json({error:'Invalid session or SDP'},400);
     if(op==='answer'){
       const offer=await store.get(offerPath);
       if(!fresh(offer)||offer.session!==body.session)return json({error:'Pairing offer expired or replaced'},409);
     }
     await store.put(op==='offer'?offerPath:answerPath,{session:body.session,description:{type:op,sdp:body.description.sdp},createdAt:now});
     console.info('WebRTC '+op+' accepted '+cam);return json({ok:true});
   }
   const session=u.searchParams.get('session');
   if(op==='answer'&&!validSession(session))return json({error:'Invalid session'},400);
   const value=await store.get(op==='offer'?offerPath:answerPath);
   if(!fresh(value)||(op==='answer'&&value.session!==session))return json({signal:null});
   // Never expose other data or credentials.
   return json({signal:{session:value.session,description:value.description,createdAt:value.createdAt}});
  }catch(err){
   console.error('WebRTC signaling storage error',err?.name||'Error');
   return json({error:'Private signaling storage unavailable'},502);
  }
 };
}
