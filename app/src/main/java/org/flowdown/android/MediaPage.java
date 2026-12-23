// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import org.jsoup.Jsoup;
import org.jsoup.nodes.*;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;

final class MediaPage {
    enum Kind { VIDEO, IMAGE, HLS }
    static final class Entry {
        final Kind kind;
        final String url,title;
        final boolean buffered;
        Entry(Kind kind,String url,String title){
            this(kind,url,title,false);
        }
        Entry(Kind kind,String url,String title,boolean buffered){
            this.buffered=buffered;
            this.kind=kind;this.url=url;this.title=title.isEmpty()?Links.name(url):Links.clean(title);
        }
        String host(){return URI.create(url).getHost();}
        Item job(boolean proxy,int limit){
            if(buffered)throw new IllegalStateException("Player transfer only");
            Item i=new Item();i.proxy=proxy;i.limit=limit;i.url=url;
            i.hls=kind==Kind.HLS;i.video=kind!=Kind.IMAGE;i.autoName=!i.hls;
            i.name=i.hls?Links.clean(title.replaceFirst("(?i)\\.m3u8$","")+".ts"):Links.name(url);
            return i;
        }
    }
    static final int MAX=120;
    final List<Entry> images=new ArrayList<>(),videos=new ArrayList<>();
    Entry cover;
    private final Set<String> seen=new HashSet<>();
    final String origin;
    String playing="";
    boolean paused;
    String dimensions="";
    String base;
    boolean limited,publicPost;
    MediaPage(String url){origin=base=url;}
    void matchPoster(boolean scopedVideo){
        if(cover!=null&&(videos.isEmpty()||cover.url.equals(playing)))cover=null;
        if(scopedVideo||cover!=null){
            images.clear();limited=false;
            if(cover!=null)images.add(cover);
        }
    }
    Item job(Entry entry,boolean proxy,int connections,String site){
        Item i=entry.job(proxy,entry.kind==Kind.IMAGE?1:connections);
        i.pageOrigin=site;
        if(publicPost&&i.video){
            i.name=entry.title;i.autoName=false;i.pageOrigin=WebSession.origin(origin);
        }else if(entry==cover){
            i.cover=true;i.autoName=false;i.name=Links.withSuffix(entry.title," - 封面");
            i.pageOrigin=WebSession.origin(origin);
        }
        return i;
    }
    private static final Pattern VIDEO=Pattern.compile("(?i)\\.(mp4|webm|m4v|mov|mkv|avi|3gp|ogv|flv|mpeg|mpg)$");
    private static final Pattern IMAGE=Pattern.compile("(?i)\\.(png|jpe?g|gif|webp|avif|heic|bmp|svg|jxl|tiff?)$");
    private static final Pattern CSS=Pattern.compile("(?i)url\\(\\s*['\"]?([^'\"()]+)['\"]?\\s*\\)");
    static Kind kind(String url,String mime){
        String path=URI.create(url).getPath();
        if(mime.contains("mpegurl"))return Kind.HLS;
        if(mime.startsWith("image/"))return Kind.IMAGE;
        if(mime.startsWith("video/"))return Kind.VIDEO;
        if(mime.startsWith("text/html") || mime.contains("json"))return null;
        if(path.toLowerCase(Locale.ROOT).endsWith(".m3u8"))return Kind.HLS;
        if(VIDEO.matcher(path).find())return Kind.VIDEO;
        if(IMAGE.matcher(path).find())return Kind.IMAGE;
        return null;
    }
    void add(String ref,Kind hint,String label){
        if(ref==null || ref.isEmpty() || ref.length()>8192)return;
        String url=MediaHttp.resolve(base,ref);
        if(url.isEmpty() || seen.contains(url))return;
        Kind k=kind(url,"");
        if(k==null || hint==Kind.HLS)k=hint;
        if(k==null||k!=Kind.IMAGE&&(!videos.isEmpty()||hint==Kind.IMAGE))return;
        List<Entry> out=k==Kind.IMAGE?images:videos;
        if(out.size()>=MAX){limited=true;return;}
        seen.add(url);
        out.add(new Entry(k,url,label));
    }
    boolean has(String url){return seen.contains(url);}
    void forget(String url){
        seen.remove(url);
        videos.removeIf(e->e.url.equals(url));
        images.removeIf(e->e.url.equals(url));
    }
    private void srcset(String text){
        int pos=0;
        while(pos<text.length() && images.size()<MAX){
            while(pos<text.length() && (Character.isWhitespace(text.charAt(pos))||text.charAt(pos)==','))pos++;
            int start=pos;
            boolean inline=text.regionMatches(true,pos,"data:",0,5);
            while(pos<text.length() && !Character.isWhitespace(text.charAt(pos)) &&
                    (inline || text.charAt(pos)!=','))pos++;
            if(!inline && pos>start)add(text.substring(start,pos),Kind.IMAGE,"");
            while(pos<text.length() && text.charAt(pos)!=',')pos++;
        }
    }
    private void css(String text){
        Matcher m=CSS.matcher(text);
        while(m.find()&&images.size()<MAX)add(m.group(1),Kind.IMAGE,"");
    }
    void parse(Document doc) throws InterruptedIOException {
        Element b=doc.selectFirst("base[href]");
        if(b!=null){
            String candidate=MediaHttp.resolve(origin,b.attr("href"));
            if(!candidate.isEmpty())base=candidate;
        }
        // A pasted page may have many recommendations. Take one declared player, never script literals.
        Element video=doc.selectFirst("video[src],video[data-src],video[data-original],video > source[src]");
        if(video!=null){
            for(String key:new String[]{"src","data-src","data-original"}){
                if(!video.attr(key).isBlank()){
                    add(video.attr(key),Kind.VIDEO,video.attr("title"));break;
                }
            }
        }else{
            Element declared=doc.selectFirst("meta[property=og:video],meta[property=og:video:url],meta[name=twitter:player:stream]");
            if(declared!=null)add(declared.attr("content"),Kind.VIDEO,"");
        }
        for(Element e:doc.getAllElements()){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            if(e.hasAttr("style"))css(e.attr("style"));
            String tag=e.normalName();
            switch(tag){
                case "img","source" -> {
                    if(tag.equals("source") && (e.parent()==null||!e.parent().normalName().equals("picture")))continue;
                    for(String key:new String[]{"data-original","data-lazy-src","data-src","src"})
                        add(e.attr(key),Kind.IMAGE,"");
                    srcset(e.attr("srcset"));srcset(e.attr("data-srcset"));
                }
                case "video" -> add(e.attr("poster"),Kind.IMAGE,"");
                case "a","link" -> {
                    if(tag.equals("link") && e.attr("rel").toLowerCase(Locale.ROOT).contains("icon"))continue;
                    String as=e.attr("as");
                    if(!as.equals("image") && !IMAGE.matcher(e.attr("href").split("[?#]",2)[0]).find())continue;
                    add(e.attr("href"),Kind.IMAGE,"");
                }
                case "meta" -> {
                    String key=(e.attr("property")+e.attr("name")+e.attr("itemprop")).toLowerCase(Locale.ROOT);
                    if(key.matches("((og|twitter):image(:(url|secure_url|src))?|image|thumbnailurl)"))
                        add(e.attr("content"),Kind.IMAGE,"");
                }
                case "style" -> css(e.data());
            }
            if(images.size()>=MAX&&!videos.isEmpty()){limited=true;break;}
        }
    }
    static MediaPage scan(String url,String proxy)throws IOException{
        try(MediaHttp res=MediaHttp.open(url,url,proxy)){
            MediaPage page=new MediaPage(res.url);
            Kind k=kind(res.url,res.type);
            if(k==Kind.IMAGE || k==Kind.VIDEO){
                page.add(res.url,k,"");return page;
            }
            byte[] raw=res.read(MediaHttp.PAGE_LIMIT);
            if(new String(raw,0,Math.min(raw.length,32),StandardCharsets.UTF_8).replace("\uFEFF","").trim().startsWith("#EXTM3U")){
                Playlist list=Playlist.parse(res.url,raw);
                if(list.variants.isEmpty())page.add(res.url,Kind.HLS,"");
                else {Playlist.Variant v=list.variants.get(0);page.add(v.url,Kind.HLS,v.label);}
            }else{
                page.parse(Jsoup.parse(new ByteArrayInputStream(raw),null,res.url));
            }
            return page;
        }
    }
}
