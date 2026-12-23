// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import org.json.JSONArray;
import java.util.*;
import static org.flowdown.android.MediaPage.Kind;

/** Image discovery is separate from the player. Network traffic cannot create video rows. */
final class MediaFinder {
    static final String SNAPSHOT="""
        (function(){
          const out=[], seen=new Set();
          let left=124000, roots=0, nodes=0;
          const key=Symbol.for('flowdown.player.v2');
          function add(src,type,base){
            if(!src || src.length>8192 || left<=0 || out.length>=350)return;
            try{
              const url=new URL(src,base);
              if(!/^https?:$/.test(url.protocol)||url.username||url.password)return;
              url.hash='';
              const link=url.href;
              if(seen.has(link)||link.length>8192)return;
              seen.add(link);out.push(link);left-=link.length;
            }catch(e){}
          }
          function walk(root){
            if(!root || ++roots>12 || left<=0)return;
            const base=root.baseURI;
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
            if(mime.startsWith('image/')||r.initiatorType==='img')add(r.name,'i',document.baseURI);
          }
          const poster=/(^|\\.)(ies)?douyin\\.com$/i.test(location.hostname)?window[key]?.poster?.():'';
          return [out,window.FlowDownPlayer?null:window[key]?.info(),poster];
        })()
        """;
    final MediaPage page;
    private final Set<String> rejected=new LinkedHashSet<>();
    private MediaPage.Entry fallback,poster;
    private final String post;
    MediaFinder(String url){page=new MediaPage(url);post=Douyin.postUrl(url);}
    void failed(String link){
        String clean=MediaHttp.resolve(page.origin,link);
        if(!page.has(clean))return;
        if(rejected.size()>=256)rejected.remove(rejected.iterator().next());
        rejected.add(clean);page.forget(clean);
    }
    void image(String link){
        if(link==null||link.length()>8192||!link.startsWith("http")||page.has(link))return;
        String clean=MediaHttp.resolve(page.origin,link);
        if(clean.isEmpty()||rejected.contains(clean))return;
        Kind kind=MediaPage.kind(clean,"");
        if(kind!=null&&kind!=Kind.IMAGE||java.net.URI.create(clean).getPath().endsWith(".ico"))return;
        page.add(clean,Kind.IMAGE,"");
    }
    void collect(String json){
        page.videos.clear();page.playing="";page.dimensions="";page.paused=false;
        page.cover=null;
        if(json==null||json.length()>240000)return;
        try{
            JSONArray data=new JSONArray(json),images=data.getJSONArray(0);
            for(int i=0;i<Math.min(images.length(),350);i++)image(images.optString(i));
            if(post.contains("/video/")){
                String link=Douyin.poster(data.optString(2,""));
                if(!link.isEmpty()){
                    if(poster==null||!poster.url.equals(link))
                        poster=new MediaPage.Entry(Kind.IMAGE,link,"抖音 "+post.substring(post.lastIndexOf('/')+1));
                    page.cover=poster;
                }
            }
            // Older WebViews lack the frame message API. Use only the actual top-level player.
            var player=data.optJSONObject(1);
            if(player==null||!"url".equals(player.optString("mode")))return;
            String link=MediaHttp.resolve(page.origin,player.getString("url"));
            int w=player.getInt("width"),h=player.getInt("height");
            if(link.isEmpty()||w<1||h<1||w>32768||h>32768||player.optLong("area")<=0)return;
            if(fallback==null||!fallback.url.equals(link))fallback=new MediaPage.Entry(Kind.VIDEO,link,"");
            page.videos.add(fallback);page.playing=link;page.paused=player.optBoolean("paused");page.dimensions=w+"×"+h;
        }catch(Exception ignored){/* WebView can navigate during evaluation. */}
    }
    MediaPage copy(){
        MediaPage copy=new MediaPage(page.origin);
        copy.cover=page.cover;
        copy.limited=page.limited;copy.playing=page.playing;copy.paused=page.paused;
        copy.images.addAll(page.images);copy.dimensions=page.dimensions;copy.videos.addAll(page.videos);
        return copy;
    }
}
