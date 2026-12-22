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
        Entry(Kind kind,String url,String title){
            this.kind=kind;this.url=url;this.title=title.isEmpty()?Links.name(url):Links.clean(title);
        }
        String host(){return URI.create(url).getHost();}
        Item job(boolean proxy,int limit){
            Item i=new Item();i.proxy=proxy;i.limit=limit;i.url=url;
            i.hls=kind==Kind.HLS;i.video=kind!=Kind.IMAGE;i.autoName=!i.hls;
            i.name=i.hls?Links.clean(title.replaceFirst("(?i)\\.m3u8$","")+".ts"):Links.name(url);
            return i;
        }
    }
    static final int MAX=120;
    final List<Entry> images=new ArrayList<>(),videos=new ArrayList<>();
    private final Set<String> seen=new HashSet<>();
    final String origin;
    String playing="";
    final Set<String> loaded=new HashSet<>();
    String dimensions="";
    String base;
    boolean limited;
    MediaPage(String url){origin=base=url;}
    private static final Pattern VIDEO=Pattern.compile("(?i)\\.(mp4|webm|m4v|mov|mkv|avi|3gp|ogv|flv|mpeg|mpg)$");
    private static final Pattern IMAGE=Pattern.compile("(?i)\\.(png|jpe?g|gif|webp|avif|heic|bmp|svg|jxl|tiff?)$");
    private static final Pattern LITERAL=Pattern.compile("[\"']([^\"'<>\\s]{1,2048})[\"']");
    private static final Pattern CSS=Pattern.compile("(?i)url\\(\\s*['\"]?([^'\"()]+)['\"]?\\s*\\)");
    static Kind kind(String url,String mime){
        String path=URI.create(url).getPath();
        if(path.toLowerCase(Locale.ROOT).endsWith(".m3u8") || mime.contains("mpegurl"))return Kind.HLS;
        if(mime.startsWith("image/"))return Kind.IMAGE;
        if(mime.startsWith("video/"))return Kind.VIDEO;
        if(mime.startsWith("text/html"))return null;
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
        if(k==null)return;
        List<Entry> out=k==Kind.IMAGE?images:videos;
        if(out.size()>=MAX){limited=true;return;}
        seen.add(url);
        out.add(new Entry(k,url,label));
    }
    boolean has(String url){return seen.contains(url);}
    void forget(String url){
        seen.remove(url);loaded.remove(url);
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
        while(m.find()&&images.size()<MAX)add(m.group(1),null,"");
    }
    void parse(Document doc) throws InterruptedIOException {
        Element b=doc.selectFirst("base[href]");
        if(b!=null){
            String candidate=MediaHttp.resolve(origin,b.attr("href"));
            if(!candidate.isEmpty())base=candidate;
        }
        for(Element e:doc.getAllElements()){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            if(e.hasAttr("style"))css(e.attr("style"));
            String tag=e.normalName();
            switch(tag){
                case "img","source","video" -> {
                    boolean image=tag.equals("img")||e.parent()!=null&&e.parent().normalName().equals("picture")
                            ||e.attr("type").startsWith("image/");
                    if(!image && tag.equals("source") && e.parent()!=null && e.parent().normalName().equals("audio"))continue;
                    Kind k=image?Kind.IMAGE:e.attr("type").toLowerCase(Locale.ROOT).contains("mpegurl")?Kind.HLS:Kind.VIDEO;
                    for(String key:new String[]{"data-original","data-lazy-src","data-src","src"})
                        add(e.attr(key),k,image?"":e.attr("title"));
                    srcset(e.attr("srcset"));srcset(e.attr("data-srcset"));
                    add(e.attr("poster"),Kind.IMAGE,"");
                }
                case "a","link" -> {
                    if(tag.equals("link") && e.attr("rel").toLowerCase(Locale.ROOT).contains("icon"))continue;
                    String as=e.attr("as");
                    add(e.attr("href"),as.equals("image")?Kind.IMAGE:as.equals("video")?Kind.VIDEO:null,"");
                }
                case "meta" -> {
                    String key=(e.attr("property")+e.attr("name")+e.attr("itemprop")).toLowerCase(Locale.ROOT);
                    if(key.matches("((og|twitter):image(:(url|secure_url|src))?|image|thumbnailurl)"))
                        add(e.attr("content"),Kind.IMAGE,"");
                    if(key.matches("(og:video(:(url|secure_url))?|twitter:player:stream|contenturl)"))
                        add(e.attr("content"),Kind.VIDEO,"");
                }
                case "style" -> css(e.data());
                case "script" -> {
                    // Read media-literal URLs, without executing page scripts.
                    String script=e.data().replace("\\/","/").replace("\\u0026","&");
                    Matcher m=LITERAL.matcher(script);
                    while(m.find()){
                        String ref=m.group(1);
                        if(ref.indexOf('.')>0 && (ref.startsWith("/")||ref.startsWith("http")||
                                ref.matches("(?i).+\\.(m3u8|mp4|webm|jpe?g|webp|png)(\\?.*)?")))
                            add(ref,null,"");
                    }
                }
            }
            if(images.size()>=MAX && videos.size()>=MAX){limited=true;break;}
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
            if(k==Kind.HLS || new String(raw,0,Math.min(raw.length,12),StandardCharsets.UTF_8).trim().startsWith("#EXTM3U")){
                Playlist list=Playlist.parse(res.url,raw);
                if(list.variants.isEmpty())page.add(res.url,Kind.HLS,"");
                for(Playlist.Variant v:list.variants)page.add(v.url,Kind.HLS,v.label);
            }else{
                page.parse(Jsoup.parse(new ByteArrayInputStream(raw),null,res.url));
            }
            return page;
        }
    }
}
