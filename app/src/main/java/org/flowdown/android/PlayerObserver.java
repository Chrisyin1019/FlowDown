// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

/** Document-start observer. Reports the displayed player, never candidate network requests. */
final class PlayerObserver {
    static final String INSTALL="""
        (function(){
          'use strict';
          if(!/^https?:$/.test(location.protocol))return;
          const key=Symbol.for('flowdown.player.v2');
          if(window[key])return;
          const port=window.FlowDownPlayer;
          const objects=new Map(), sources=new WeakMap(), tracks=new WeakMap(), denied=new WeakSet();
          const ceiling=20*1024*1024, piece=192*1024;
          let current=null, transfer=null, serial=0, lastClick=0, lastSent=0, cached=0;
          const held=new Set();
          const post=obj=>{if(port)port.postMessage(JSON.stringify(obj))};
          function wrap(obj,key,hook){
            const original=obj[key];
            if(typeof original!=='function')return;
            try{obj[key]=function(...args){
              const result=Reflect.apply(original,this,args);
              try{hook(this,args,result)}catch(e){}
              return result;
            }}catch(e){}
          }
          function drop(s){
            if(!s||s.bad)return;
            s.bad=true;cached-=s.bytes;s.bytes=0;s.queue=[];held.delete(s);
          }
          function source(obj){
            if(!sources.has(obj))sources.set(obj,{tracks:[],queue:[],bytes:0,bad:false});
            return sources.get(obj);
          }
          if(port){
            wrap(URL,'createObjectURL',(_,args,url)=>{
              const obj=args[0];
              let record;
              if(window.MediaSource && obj instanceof MediaSource)record={mse:source(obj)};
              else if(obj instanceof Blob && !/^(image|audio|text)\\//.test(obj.type))
                record={blob:typeof WeakRef==='function'?new WeakRef(obj):null};
              if(record){
                if(objects.size===32)objects.delete(objects.keys().next().value);
                objects.set(url,record);
              }
            });
            // Players often revoke a MediaSource URL immediately after attaching it.
            // Keep only the bounded record until the element emits its playing event.
            if(window.MediaSource && window.SourceBuffer){
              wrap(MediaSource.prototype,'addSourceBuffer',(obj,args,buffer)=>{
                const s=source(obj),mime=String(args[0]).split(';')[0].trim().toLowerCase();
                if(!/^(audio|video)\\/(mp4|webm)$/.test(mime)||s.tracks.length>=2){drop(s);return}
                const index=s.tracks.push(mime)-1;
                tracks.set(buffer,{s,index});
                buffer.addEventListener('error',()=>drop(s));
              });
              wrap(SourceBuffer.prototype,'appendBuffer',(buffer,args)=>{
                const t=tracks.get(buffer);
                if(!t||t.s.bad)return;
                const {s,index}=t, data=args[0], size=data.byteLength;
                if(!size)return;
                if(size>ceiling||s.queue.length>=4096){drop(s);return}
                if(cached+size>ceiling){
                  for(const old of held){
                    if(old!==s && old!==transfer?.entry.mse && old!==current?.mse)drop(old);
                    if(cached+size<=ceiling)break;
                  }
                }
                if(cached+size>ceiling){drop(s);return}
                const blob=new Blob([data]);
                held.add(s);cached+=size;s.bytes+=size;
                s.queue.push({blob,index});
              });
              wrap(SourceBuffer.prototype,'changeType',buffer=>drop(tracks.get(buffer)?.s));
            }
          }
          function visible(v){
            const r=v.getBoundingClientRect(),w=Math.min(innerWidth,r.right)-Math.max(0,r.left),
              h=Math.min(innerHeight,r.bottom)-Math.max(0,r.top);
            if(w<36||h<36||document.hidden||!v.isConnected)return 0;
            const css=getComputedStyle(v);
            if(css.visibility==='hidden'||+css.opacity===0)return 0;
            return Math.round(w*h);
          }
          function invalid(entry){
            const v=entry.video;
            return denied.has(v)||v.mediaKeys||v.error||v.srcObject||entry.url!==v.currentSrc||
              !v.videoWidth||!v.videoHeight||!v.isConnected;
          }
          function info(){
            if(!current||invalid(current))return null;
            const v=current.video,area=visible(v);
            if(!area)return null;
            return {op:'player',id:current.id,area,manual:current.manual,paused:v.paused||v.ended,
              width:v.videoWidth,height:v.videoHeight,duration:Number.isFinite(v.duration)?v.duration:0,
              url:current.mode==='url'?current.url:'',mode:current.mode};
          }
          Object.defineProperty(window,key,{value:{info}});
          function announce(force){
            const now=performance.now();
            if(!force && now-lastSent<700)return;
            lastSent=now;
            const entry=info();
            if(entry)post(entry);
            else if(current)post({op:'gone',id:current.id});
          }
          function update(v,force){
            if(!(v instanceof HTMLVideoElement)||v.paused||v.ended||v.readyState<2||!v.videoWidth||!v.currentSrc)return;
            if(v.mediaKeys||v.srcObject||denied.has(v)||!visible(v))return;
            if(current?.video!==v||current.url!==v.currentSrc){
              const manual=performance.now()-lastClick<1900 && lastClick>0;
              if(current&&!manual&&!invalid(current)&&!current.video.paused&&visible(current.video)>visible(v))return;
              const obj=objects.get(v.currentSrc),blob=obj?.blob?.deref();
              const online=/^https?:\\/\\//i.test(v.currentSrc);
              const inPage=port&&online&&location.protocol==='https:'&&
                /(^|\\.)tiktok\\.com$/i.test(location.hostname)&&new URL(v.currentSrc).protocol==='https:';
              const mode=online?(inPage?'stream':'url'):blob?'blob':obj?.mse?'mse':'';
              if(!mode)return;
              current={id:String(++serial),url:v.currentSrc,video:v,mode,blob,mse:obj?.mse,manual};
              force=true;
            }
            announce(force);
          }
          document.addEventListener('pointerdown',()=>{lastClick=performance.now()},true);
          document.addEventListener('playing',e=>update(e.target,true),true);
          document.addEventListener('timeupdate',e=>update(e.target,false),true);
          for(const type of ['pause','ended','emptied','error','encrypted']){
            document.addEventListener(type,e=>{
              const v=e.target;
              if(type==='encrypted'){denied.add(v);drop(objects.get(v.currentSrc)?.mse)}
              if(current&&current.video===v)announce(true);
            },true);
          }
          setInterval(()=>{if(current)announce(false)},1000);
          if(!port)return;
          function respond(t,op,extra={}){
            if(t===transfer)post({op,token:t.token,...extra});
          }
          async function begin(t){
            const entry=t.entry;
            if(entry.mode!=='stream'){
              respond(t,'begin',{tracks:entry.mse?.tracks||['video/blob'],size:entry.blob?.size||0});
              return;
            }
            try{
              // Only the selected currentSrc, through this player's own browser session.
              t.abort=new AbortController();
              const target=new URL(entry.url);
              const firstParty=/(^|\\.)tiktok\\.com$/i.test(target.hostname);
              const r=await fetch(target.href,{credentials:firstParty?'include':'same-origin',
                headers:{Range:'bytes=0-'},cache:'force-cache',signal:t.abort.signal});
              if(t!==transfer){t.abort.abort();return}
              const type=(r.headers.get('content-type')||'').toLowerCase();
              if(!r.ok||!r.body||/html|json|mpegurl/.test(type))throw Error();
              const range=r.headers.get('content-range');
              let size=Number(r.headers.get('content-length'))||0;
              if(range){
                const m=/^bytes 0-(\\d+)\\/(\\d+)$/i.exec(range);
                if(!m||Number(m[1])+1!==Number(m[2]))throw Error();
                size=Number(m[2]);
              }
              t.reader=r.body.getReader();
              respond(t,'begin',{tracks:['video/blob'],size});
            }catch(e){respond(t,'unavailable')}
          }
          async function pull(t){
            if(t.busy)return;
            t.busy=true;
            try{
              const e=t.entry,s=e.mse,v=e.video;
              if(invalid(e)||e!==current||s?.bad)return respond(t,'incomplete');
              if(t.reader&&!t.part){
                const blocks=[];let count=0;
                while(count<piece && !t.done){
                  const read=await t.reader.read();
                  if(read.done){t.done=true;break}
                  blocks.push(read.value);count+=read.value.byteLength;
                }
                if(!count)return respond(t,'end');
                t.part={blob:new Blob(blocks),index:0};
              }
              let part=t.part||(e.blob?{blob:e.blob,index:0}:s.queue[0]);
              if(!part){
                if(v.ended||v.buffered.length===1&&v.buffered.start(0)<0.25&&
                    v.buffered.end(0)>=v.duration-0.18 && Number.isFinite(v.duration))
                  return respond(t,'end');
                return respond(t,'wait');
              }
              if(e.blob && t.offset===e.blob.size)return respond(t,'end');
              const chunk=part.blob.slice(t.offset,t.offset+piece);
              const data=await new Promise((resolve,reject)=>{
                const r=new FileReader();r.onload=()=>resolve(r.result.split(',')[1]);r.onerror=reject;r.readAsDataURL(chunk);
              });
              if(t!==transfer||invalid(e)||s?.bad)return respond(t,'incomplete');
              t.offset+=chunk.size;
              if(t.reader&&t.offset===part.blob.size){t.part=null;t.offset=0}
              if(s && t.offset===part.blob.size){
                s.queue.shift();cached-=part.blob.size;s.bytes-=part.blob.size;t.offset=0;
              }
              respond(t,'data',{track:part.index,data});
            }catch(e){respond(t,'incomplete')}finally{t.busy=false}
          }
          port.onmessage=e=>{
            try{
              const c=JSON.parse(e.data);
              if(c.op==='start'&&current&&c.id===current.id&&current.mode!=='url'){
                transfer={entry:current,token:c.token,offset:0,busy:false};
                begin(transfer);
              }else if(transfer&&c.token===transfer.token){
                if(c.op==='next')pull(transfer);
                if(c.op==='stop'){transfer.abort?.abort();drop(transfer.entry.mse);transfer=null}
              }
            }catch(err){}
          };
        })();
        """;
}
