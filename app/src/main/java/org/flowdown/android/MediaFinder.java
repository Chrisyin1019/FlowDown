// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import org.json.JSONArray;
import java.util.*;
import static org.flowdown.android.MediaPage.Kind;

/** Bounded DOM and player snapshots. No Java object is exposed to page scripts. */
final class MediaFinder {
    static final String SNAPSHOT="""
        (function(){
          const out=[], events=[], seen=new Set();
          let left=124000, roots=0, nodes=0, playing='',resolution='',budget=72000;
          const key=Symbol.for('flowdown.player.events.v1');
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
            let observer;
            try{
              observer=(root.defaultView||root.ownerDocument.defaultView)[key];
              if(observer && root.defaultView){
                for(const row of observer.drain().slice(-100)){
                  if(row[2]<performance.timeOrigin+MIN_TIME||row[0].length>budget)continue;
                  budget-=row[0].length;events.push([row[0],row[1]]);
                }
              }
            }catch(e){}
            for(const v of root.querySelectorAll('video,video source')){
              if(++nodes>2400)return;
              const src=(observer&&observer.source(v))||v.currentSrc||v.src||v.getAttribute('data-src');
              const active=v.paused===false && v.readyState>=2 && !v.ended && v.videoWidth>0;
              if(active)resolution=v.videoWidth+'×'+v.videoHeight;
              if(!v.error)add(src,/mpegurl/i.test(v.type)?'h':'v',base,active);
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
          return [playing,out,events,resolution];
        })()
        """;
    final MediaPage page;
    String playing="";
    private final Set<String> observed=new HashSet<>();
    private final Set<String> rejected=new LinkedHashSet<>();
    private static final java.util.regex.Pattern PIECE=java.util.regex.Pattern.compile(
        "(?i).*/(?:favicon\\.[^/]+|init(?:ialization)?(?:[-_.][^/]*)?\\.mp4|(?:frag(?:ment)?|segment|chunk|part|seg)[-_.]?\\d+[^/]*\\.mp4|[^/]*\\.(?:ts|m4s|m4a|cmfv|cmfa|mpd|vtt|ico))$");
    MediaFinder(String url){page=new MediaPage(url);}

    // Only known signature parameters may rotate. Keep the complete original URL for transfers.
    static String key(String link){
        int q=link.indexOf('?');
        if(q<0)return link;
        List<String> keep=new ArrayList<>();
        boolean signed=false;
        for(String part:link.substring(q+1).split("&")){
            String field=part.split("=",2)[0].toLowerCase(Locale.ROOT);
            if(field.matches("signature|sig|x-amz-signature|x-goog-signature|expires|exp|hdnts|policy"))signed=true;
            if(!field.matches("signature|sig|expires|exp|hdnts|policy|token|key-pair-id|x-(amz|goog)-(signature|credential|date|expires|security-token)"))
                keep.add(part);
        }
        return signed?link.substring(0,q)+"?"+String.join("&",keep):link;
    }
    private void reject(String url){
        if(rejected.size()>=512)rejected.remove(rejected.iterator().next());
        rejected.add(url);observed.remove(url);page.forget(url);
    }
    void failed(String url){
        String clean=MediaHttp.resolve(page.origin,url);
        if(!clean.isEmpty())reject(clean);
    }
    private void confirmed(String link,Kind hint){
        String clean=MediaHttp.resolve(page.origin,link);
        if(clean.isEmpty()||PIECE.matcher(java.net.URI.create(clean).getPath()).matches())return;
        rejected.remove(clean);
        if(hint!=Kind.IMAGE && !page.loaded.contains(clean)){
            String id=key(clean);
            if(!id.equals(clean)){
                for(MediaPage.Entry old:new ArrayList<>(page.videos))
                    if(!old.url.equals(clean)&&key(old.url).equals(id))reject(old.url);
            }
            if(page.videos.size()>=MediaPage.MAX && page.videos.stream().noneMatch(e->e.url.equals(clean))){
                MediaPage.Entry stale=page.videos.stream().filter(e->!page.loaded.contains(e.url)).findFirst().orElse(page.videos.get(0));
                reject(stale.url);page.limited=true;
            }
        }
        observe(clean,hint);
        if(hint!=Kind.IMAGE && page.videos.stream().anyMatch(e->e.url.equals(clean)))page.loaded.add(clean);
    }
    void observe(String link,Kind hint){
        if(link==null||link.length()>8192||!link.startsWith("http")||rejected.contains(link))return;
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
        if(clean.isEmpty() || rejected.contains(clean) || PIECE.matcher(java.net.URI.create(clean).getPath()).matches())return;
        if(hint==null && MediaPage.kind(clean,"")==null)return;
        page.add(clean,hint,"");
        if(page.has(clean))observed.add(clean);
    }
    private void read(JSONArray rows,boolean actual)throws Exception{
        if(rows==null)return;
        for(int i=0;i<Math.min(rows.length(),350);i++){
            JSONArray pair=rows.optJSONArray(i);
            if(pair==null || !(pair.opt(0) instanceof String))continue;
            String link=pair.getString(0);
            if(link.length()>8192 || !link.startsWith("http"))continue;
            String type=pair.optString(1);
            Kind hint=switch(type){
                case "v" -> Kind.VIDEO;case "i" -> Kind.IMAGE;case "h" -> Kind.HLS;default -> null;
            };
            if(actual && type.equals("x")){
                failed(link);
            }else if(actual && hint!=null)confirmed(link,hint);
            else observe(link,hint);
        }
    }
    void collect(String json){
        if(json==null||json.length()>240000)return;
        try{
            JSONArray data=new JSONArray(json);
            read(data.getJSONArray(1),false);
            read(data.optJSONArray(2),true);
            playing=MediaHttp.resolve(page.origin,data.optString(0));
            if(!playing.isEmpty()&&!rejected.contains(playing))confirmed(playing,Kind.VIDEO);
            String size=data.optString(3);
            page.dimensions=size.matches("[0-9]{1,5}×[0-9]{1,5}")?size:"";
        }catch(Exception ignored){/* A document can disappear mid-scan. */}
    }
    MediaPage copy(){
        MediaPage copy=new MediaPage(page.origin);
        copy.limited=page.limited;copy.playing=playing;copy.images.addAll(page.images);
        copy.loaded.addAll(page.loaded);copy.dimensions=page.dimensions;
        copy.videos.addAll(page.videos);
        copy.videos.sort(Comparator.comparingInt(e->e.url.equals(playing)?0:page.loaded.contains(e.url)?1:2));
        return copy;
    }
}
