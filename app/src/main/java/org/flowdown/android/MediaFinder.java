// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import org.json.JSONArray;
import java.util.*;
import static org.flowdown.android.MediaPage.Kind;

/** Read-only, bounded snapshot. No JS object or Java callback is exposed to the page. */
final class MediaFinder {
    static final String SNAPSHOT="""
        (function(){
          const out=[], seen=new Set();
          let left=150000, roots=0, nodes=0, playing='';
          function add(src,type,base,active){
            if(!src || src.length>8192 || left<=0 || out.length>=350)return;
            try{
              const url=new URL(src,base);
              if(!/^https?:$/.test(url.protocol)||url.username||url.password)return;
              url.hash='';
              const link=url.href;
              if(active)playing=link;
              if(seen.has(link)||link.length>8192)return;
              seen.add(link);out.push([link,type]);left-=link.length;
            }catch(e){}
          }
          function walk(root){
            if(!root || ++roots>12 || left<=0)return;
            const base=root.baseURI;
            for(const v of root.querySelectorAll('video,video source')){
              if(++nodes>2400)return;
              const src=v.currentSrc||v.src||v.getAttribute('data-src');
              add(src,/mpegurl/i.test(v.type)?'h':'v',base,v.paused===false);
              add(v.poster,'i',base);
            }
            for(const img of root.querySelectorAll('img,picture source,[data-srcset],meta[property="og:image"]')){
              if(++nodes>2400||left<=0)return;
              add(img.currentSrc||img.src||img.content,'i',base);
              for(const k of ['data-src','data-original','data-lazy-src'])add(img.getAttribute(k),'i',base);
              const set=img.srcset||img.getAttribute('data-srcset');
              if(set && set.length<16000 && !set.includes('data:'))
                for(const item of set.split(',').slice(0,12))add(item.trim().split(/\\s+/)[0],'i',base);
            }
            const tree=document.createTreeWalker(root,NodeFilter.SHOW_ELEMENT);
            for(let e=tree.nextNode();e && ++nodes<2400 && left>0;e=tree.nextNode()){
              try{
                if(e.hasAttribute('style')){
                  const bg=e.style.backgroundImage;
                  if(bg && bg.length<8192)
                    for(const m of bg.matchAll(/url\\(["']?([^"')]+)["']?\\)/g))add(m[1],'i',base);
                }
                if(e.shadowRoot)walk(e.shadowRoot);
                if(e.tagName==='IFRAME')walk(e.contentDocument);
              }catch(err){}
            }
          }
          walk(document);
          for(const r of performance.getEntriesByType('resource').slice(-250)){
            if(r.startTime < MIN_TIME)continue;
            const mime=r.contentType||'';
            const t=/mpegurl/i.test(mime)?'h':mime.startsWith('image/')||r.initiatorType==='img'?'i':
              mime.startsWith('video/')||r.initiatorType==='video'?'v':'';
            if(t||/\\.(m3u8|mp4|webm|mov|m4v|jpe?g|webp|avif|png|gif)([?#]|$)/i.test(r.name))
              add(r.name,t,document.baseURI);
          }
          return [playing,out];
        })()
        """;
    final MediaPage page;
    String playing="";
    private final Set<String> observed=new HashSet<>();
    private static final java.util.regex.Pattern PIECE=java.util.regex.Pattern.compile(
        "(?i).*/(?:favicon\\.[^/]+|init(?:ialization)?(?:[-_.][^/]*)?\\.mp4|[^/]*\\.(?:ts|m4s|m4a|cmfv|cmfa|mpd|vtt|ico))$");
    MediaFinder(String url){page=new MediaPage(url);}
    void observe(String link,Kind hint){
        if(link==null || link.length()>8192 || !link.startsWith("http"))return;
        if(observed.contains(link)){
            if(hint==Kind.HLS){
                for(int n=0;n<page.videos.size();n++){
                    MediaPage.Entry e=page.videos.get(n);
                    if(e.kind!=Kind.HLS && e.url.equals(link))page.videos.set(n,new MediaPage.Entry(Kind.HLS,e.url,e.title));
                }
            }
            return;
        }
        String clean=MediaHttp.resolve(page.origin,link);
        if(clean.isEmpty() || PIECE.matcher(java.net.URI.create(clean).getPath()).matches())return;
        if(hint==null && MediaPage.kind(clean,"")==null)return;
        if(observed.size()<800)observed.add(link);
        page.add(clean,hint,"");
    }
    void collect(String json){
        if(json==null||json.length()>220000)return;
        try{
            JSONArray data=new JSONArray(json);
            JSONArray rows=data.getJSONArray(1);
            for(int i=0;i<Math.min(rows.length(),350);i++){
                JSONArray pair=rows.optJSONArray(i);
                if(pair==null || !(pair.opt(0) instanceof String))continue;
                observe(pair.getString(0),switch(pair.optString(1)){
                    case "v" -> Kind.VIDEO;case "i" -> Kind.IMAGE;case "h" -> Kind.HLS;default -> null;
                });
            }
            playing=MediaHttp.resolve(page.origin,data.optString(0));
        }catch(Exception ignored){/* A frame may be navigating or a script may alter the DOM APIs. */}
    }
    MediaPage copy(){
        MediaPage copy=new MediaPage(page.origin);
        copy.limited=page.limited;copy.playing=playing;copy.images.addAll(page.images);
        for(MediaPage.Entry e:page.videos){
            if(e.url.equals(playing))copy.videos.add(0,e);
            else copy.videos.add(e);
        }
        return copy;
    }
}
