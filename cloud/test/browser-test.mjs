// Local simulated-camera integration test. Requires Node and Playwright.
import http from 'node:http';
import {readFile} from 'node:fs/promises';
import {fileURLToPath} from 'node:url';
import path from 'node:path';
import {createRequire} from 'node:module';
import assert from 'node:assert/strict';
import {createLiveHandler} from '../lib/live.mjs';
const require=createRequire(import.meta.url);
const {chromium}=require('playwright');
const root=fileURLToPath(new URL('../public/',import.meta.url));
const password='test-viewer-password-123456789',token='test-camera1-token-123456789';
const mem=new Map();const handler=createLiveHandler({env:{CCTV_VIEWER_PASSWORD:password,CCTV_CAMERA1_TOKEN:token,CCTV_CAMERA2_TOKEN:'test-camera2-token-123456789',CCTV_STUN_URLS:'disabled'},store:{get:async k=>mem.get(k),put:async(k,v)=>mem.set(k,v)}});
const server=http.createServer(async(req,res)=>{
 try{
  const u=new URL(req.url,'http://localhost');
  if(u.pathname==='/api/live'){
    const chunks=[];for await(const c of req)chunks.push(c);
    const response=await handler(new Request('http://localhost'+req.url,{method:req.method,headers:req.headers,...(req.method==='POST'?{body:Buffer.concat(chunks)}:{})}));
    res.writeHead(response.status,Object.fromEntries(response.headers));res.end(Buffer.from(await response.arrayBuffer()));return;
  }
  const file=path.join(root,u.pathname.replace(/^\//,''));if(!file.startsWith(root))throw Error();
  const type=file.endsWith('.js')?'text/javascript':file.endsWith('.css')?'text/css':'text/html';
  res.writeHead(200,{'Content-Type':type});res.end(await readFile(file));
 }catch{res.writeHead(404);res.end()}
});
await new Promise(r=>server.listen(0,'127.0.0.1',r));const origin='http://127.0.0.1:'+server.address().port;
const browser=await chromium.launch({...(process.env.CHROMIUM_PATH?{executablePath:process.env.CHROMIUM_PATH}:{}),headless:true,args:['--use-fake-device-for-media-stream','--use-fake-ui-for-media-stream','--no-sandbox']});
try{
 const context=await browser.newContext({permissions:['camera']});
 const camera=await context.newPage(),viewer=await context.newPage();
 camera.on('pageerror',e=>console.error('Camera page:',e.message));viewer.on('pageerror',e=>console.error('Viewer page:',e.message));
 await camera.goto(origin+'/camera.html');await camera.locator('#token').fill(token);await camera.locator('#start').click();
 await camera.waitForFunction(()=>document.querySelector('#state').textContent==='Waiting for viewer',{},{timeout:15000});
 await viewer.goto(origin+'/live.html');await viewer.locator('#password').fill(password);await viewer.locator('#login button').click();
 await viewer.locator('.connect').first().click();
 await viewer.waitForFunction(()=>{const v=document.querySelector('.tile video');return document.querySelector('.tile .pill').textContent==='Live'&&v.videoWidth>0&&v.currentTime>0},{},{timeout:55000});
 const resolution=await viewer.locator('.tile video').first().evaluate(v=>({width:v.videoWidth,height:v.videoHeight,currentTime:v.currentTime}));
 assert.ok(resolution.width>0&&resolution.currentTime>0);
 console.log('Verified real WebRTC media using simulated camera:',resolution);
 await viewer.locator('.disconnect').first().click();await camera.locator('#stop').click();
}finally{await browser.close();await new Promise(r=>server.close(r))}
