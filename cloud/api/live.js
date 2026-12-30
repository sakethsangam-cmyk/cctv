import {get,put} from '@vercel/blob';
import {createLiveHandler} from '../lib/live.mjs';

const store={
 async get(path){
   const r=await get(path,{access:'private',useCache:false});
   return r?.statusCode===200?new Response(r.stream).json():null;
 },
 async put(path,value){
   await put(path,JSON.stringify(value),{access:'private',allowOverwrite:true,addRandomSuffix:false,contentType:'application/json'});
 }
};
export default {fetch:createLiveHandler({store})};
