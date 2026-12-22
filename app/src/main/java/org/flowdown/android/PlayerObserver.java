// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

/**
 * A page-local event queue, polled from the UI. No Java object is exposed.
 * Do not read request headers, bodies, form fields or storage.
 */
final class PlayerObserver {
    static final String INSTALL="""
        (function(){
          'use strict';
          if(!/^https?:$/.test(location.protocol))return;
          const key=Symbol.for('flowdown.player.events.v1');
          if(window[key])return;
          const blobs=new WeakMap(), gets=new WeakSet(), objects=new Map(), queue=[];
          let size=0;
          function record(url,type){
            if(typeof url!=='string'||url.length>8192||!/^https?:\\/\\//i.test(url))return;
            if(/\\.(ts|cmfv|cmfa|m4s|m4a|vtt|mpd)([?#]|$)/i.test(url))return;
            while(queue.length>=100||size+url.length>72000)size-=queue.shift()[0].length;
            queue.push([url,type,performance.timeOrigin+performance.now()]);
            size+=url.length;
          }
          function response(url,status,mime){
            if(!url)return;
            const m=(mime||'').toLowerCase().split(';')[0].trim();
            const candidate=/\\.(m3u8|mp4|webm|m4v|mov)([?#]|$)/i.test(url);
            if(status===0)return;
            if(status<200||status>=300||/^(text\\/html|application\\/(json|xhtml\\+xml))$/.test(m)){
              if(candidate)record(url,'x');
              return;
            }
            if(m.includes('mpegurl')||/\\.m3u8([?#]|$)/i.test(url))record(url,'h');
            else if(m==='video/mp2t'||m==='video/iso.segment'||m==='video/mp4.segment')record(url,'x');
            else if(m.startsWith('video/')||candidate)record(url,'v');
            else if(m.startsWith('image/'))record(url,'i');
          }
          function source(v){
            const url=v.currentSrc||v.src;
            return objects.get(url)||url;
          }
          Object.defineProperty(window,key,{value:{
            drain:()=>{size=0;return queue.splice(0);},
            source
          }});
          for(const type of ['play','loadedmetadata','playing','error']){
            document.addEventListener(type,e=>{
              const v=e.target;
              if(!(v instanceof HTMLVideoElement))return;
              const url=source(v);
              if(type==='error'){if(v.error)record(url,'x');return;}
              if(v.readyState>=1 && v.videoWidth>0)record(url,'v');
            },true);
          }
          function wrap(obj,name,handler){
            const original=obj[name];
            if(typeof original!=='function')return;
            try{obj[name]=function(...args){return handler(original,this,args);};}catch(e){}
          }
          wrap(window,'fetch',(fn,ctx,args)=>{
            const result=Reflect.apply(fn,ctx,args);
            try{
              const method=(args[1]&&args[1].method)||(args[0]&&args[0].method)||'GET';
              if(String(method).toUpperCase()==='GET')
                result.then(r=>{try{gets.add(r);response(r.url,r.status,r.headers.get('content-type'));}catch(e){}},()=>{});
            }catch(e){}
            return result;
          });
          wrap(Response.prototype,'blob',(fn,ctx,args)=>{
            const result=Reflect.apply(fn,ctx,args);
            if(gets.has(ctx))result.then(blob=>{if(ctx.ok&&ctx.url&&blob.type.startsWith('video/'))blobs.set(blob,ctx.url);},()=>{});
            return result;
          });
          const methods=new WeakMap();
          wrap(XMLHttpRequest.prototype,'open',(fn,ctx,args)=>{
            const result=Reflect.apply(fn,ctx,args);
            methods.set(ctx,String(args[0]).toUpperCase());
            return result;
          });
          wrap(XMLHttpRequest.prototype,'send',(fn,ctx,args)=>{
            if(methods.get(ctx)==='GET'){
              const inspect=()=>{
                if(ctx.readyState!==4)return;
                ctx.removeEventListener('readystatechange',inspect,true);
                try{
                  response(ctx.responseURL,ctx.status,ctx.getResponseHeader('Content-Type'));
                  if(ctx.status>=200&&ctx.status<300&&ctx.responseType==='blob'&&ctx.response&&ctx.response.type.startsWith('video/'))
                    blobs.set(ctx.response,ctx.responseURL);
                }catch(e){}
              };
              ctx.addEventListener('readystatechange',inspect,true);
              ctx.addEventListener('loadend',()=>ctx.removeEventListener('readystatechange',inspect,true),{once:true});
            }
            return Reflect.apply(fn,ctx,args);
          });
          wrap(URL,'createObjectURL',(fn,ctx,args)=>{
            const url=Reflect.apply(fn,ctx,args);
            if(blobs.has(args[0])){
              if(objects.size>=64)objects.delete(objects.keys().next().value);
              objects.set(url,blobs.get(args[0]));
            }
            return url;
          });
        })();
        """;
}
