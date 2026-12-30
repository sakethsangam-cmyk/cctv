import test from 'node:test';
import assert from 'node:assert/strict';
import {createLiveHandler} from '../lib/live.mjs';

const env={CCTV_VIEWER_PASSWORD:'viewer-test-password-123456789',CCTV_CAMERA1_TOKEN:'camera1-test-token-123456789',CCTV_CAMERA2_TOKEN:'camera2-test-token-123456789'};
test('authenticated signaling, session isolation, expiration and two-camera separation',async()=>{
 let now=100000000;const map=new Map();
 const handler=createLiveHandler({env,clock:()=>now,store:{get:async k=>map.get(k),put:async(k,v)=>map.set(k,v)}});
 const s1='12345678-1234-1234-1234-123456789abc',s2='12345678-1234-1234-1234-123456789def';
 const call=(op,role='viewer',cam='camera1',body,session,secret)=>handler(new Request('https://example.test/api/live?'+new URLSearchParams({op,camera:cam,role,...(session?{session}:{})}),{method:body?'POST':'GET',headers:role==='viewer'?{authorization:'Bearer '+(secret??env.CCTV_VIEWER_PASSWORD)}:{'x-camera-token':secret??(cam==='camera1'?env.CCTV_CAMERA1_TOKEN:env.CCTV_CAMERA2_TOKEN)},body:body?JSON.stringify(body):undefined}));
 assert.equal((await call('config','camera','camera1',undefined,undefined,'wrong')).status,401);
 assert.equal((await call('config','viewer')).status,200);
 assert.equal((await call('offer','camera','camera1')).status,200);
 assert.equal((await call('offer','camera','camera1',undefined,undefined,env.CCTV_CAMERA2_TOKEN)).status,401);
 assert.equal((await call('offer','viewer','camera1',{session:s1,description:{type:'offer',sdp:'offer1'}})).status,200);
 assert.equal((await (await call('offer','camera')).json()).signal.session,s1);
 assert.equal((await (await call('offer','camera','camera2')).json()).signal,null);
 assert.equal((await call('answer','camera','camera1',{session:s2,description:{type:'answer',sdp:'answer'}})).status,409);
 assert.equal((await call('answer','camera','camera1',{session:s1,description:{type:'answer',sdp:'answer'}})).status,200);
 assert.equal((await (await call('answer','viewer','camera1',undefined,s2)).json()).signal,null);
 assert.equal((await (await call('answer','viewer','camera1',undefined,s1)).json()).signal.description.sdp,'answer');
 now+=180001;
 assert.equal((await (await call('offer','camera')).json()).signal,null);
 assert.equal((await call('answer','camera','camera1',{session:s1,description:{type:'answer',sdp:'answer'}})).status,409);
});
