import { timingSafeEqual } from 'node:crypto';
import { get, put } from '@vercel/blob';

const cameras = {camera1:'Entrance',camera2:'Counter'};
const env = process.env;
const headers = {'Cache-Control':'private, no-store','X-Content-Type-Options':'nosniff'};
const json = (body,status=200) => Response.json(body,{status,headers});
function equal(a,b){
  if(!a||!b)return false;
  const x=Buffer.from(a), y=Buffer.from(b);
  return x.length===y.length && timingSafeEqual(x,y);
}
function ready(){
  const secrets=[env.CCTV_VIEWER_PASSWORD,env.CCTV_CAMERA1_TOKEN,env.CCTV_CAMERA2_TOKEN];
  return secrets.every(s=>typeof s==='string'&&s.length>=24) &&
    new Set(secrets).size===3 && Boolean(env.BLOB_READ_WRITE_TOKEN || env.BLOB_STORE_ID);
}
const blobPath = id => 'cctv/latest/'+id+'.json';
async function latest(id){
  const result=await get(blobPath(id),{access:'private',useCache:false});
  if(!result || result.statusCode!==200)return null;
  return new Response(result.stream).json();
}
export default {
 async fetch(req){
   const url=new URL(req.url), op=url.searchParams.get('operation')||'status';
   if(req.method==='GET'&&op==='health')return json({service:'Saketh CCTV',configured:ready(),mode:'remote-snapshot'});
   if(!ready())return json({error:'Cloud storage and credentials must be configured first'},503);
   try{
     if(req.method==='POST'&&op==='frame'){
       const id=url.searchParams.get('camera');
       if(!Object.hasOwn(cameras,id))return json({error:'Unknown camera'},404);
       const token=id==='camera1'?env.CCTV_CAMERA1_TOKEN:env.CCTV_CAMERA2_TOKEN;
       if(!equal(req.headers.get('X-Camera-Token'),token))return json({error:'Invalid camera token'},401);
       if(!/^image\/jpeg(?:;|$)/i.test(req.headers.get('content-type')||''))return json({error:'JPEG required'},415);
       const declared=Number(req.headers.get('content-length')||0);
       if(declared>1024*1024)return json({error:'Frame too large'},413);
       const jpeg=Buffer.from(await req.arrayBuffer());
       if(jpeg.length<4||jpeg.length>1024*1024||jpeg[0]!==255||jpeg[1]!==216||jpeg.at(-2)!==255||jpeg.at(-1)!==217)
         return json({error:'Invalid JPEG'},400);
       const previous=await latest(id);
       if(previous&&Date.now()-previous.time<25000)return new Response(null,{status:204,headers});
       await put(blobPath(id),JSON.stringify({time:Date.now(),jpeg:jpeg.toString('base64')}),{
         access:'private',allowOverwrite:true,addRandomSuffix:false,contentType:'application/json'
       });
       return new Response(null,{status:204,headers});
     }
     if(req.method==='GET'&&op==='status'){
       if(!equal(req.headers.get('Authorization'),'Bearer '+env.CCTV_VIEWER_PASSWORD))return json({error:'Incorrect viewer password'},401);
       const list=await Promise.all(Object.entries(cameras).map(async([id,name])=>{
         const frame=await latest(id);
         const time=frame?.time||0, online=time>0&&Date.now()-time<90000;
         return {id,name,time,online,jpeg:online?frame.jpeg:null};
       }));
       return json({cameras:list});
     }
     return json({error:'Not found'},404);
   }catch(err){
     console.error('CCTV operation failed',err?.name||'Error');
     return json({error:'Cloud storage unavailable. Check configuration.'},502);
   }
 }
};
