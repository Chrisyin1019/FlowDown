// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import java.io.*;
import java.net.*;
import java.util.Locale;

/** No browser session unless explicitly attached by the in-app media picker. */
final class MediaHttp implements Closeable {
    final HttpURLConnection connection;
    final String url, type;
    static final int PAGE_LIMIT=3*1024*1024;
    static class Problem extends IOException {
        Problem(String text){super(text);}
    }
    private MediaHttp(HttpURLConnection c){
        connection=c;
        url=c.getURL().toString();
        String header=c.getHeaderField("Content-Type");
        type=header==null?"":header.split(";",2)[0].trim().toLowerCase(Locale.ROOT);
    }
    static String resolve(String base,String ref){
        if(ref==null || ref.trim().isEmpty() || ref.trim().startsWith("#"))return "";
        try{
            URL u=new URL(new URL(base),ref.trim().replace(" ","%20"));
            String s=u.toExternalForm().split("#",2)[0];
            URI uri=Links.validate(s);
            if(!uri.getScheme().matches("https?") || uri.getUserInfo()!=null ||
                    (base.startsWith("https:") && !s.startsWith("https:")))return "";
            return uri.toASCIIString();
        }catch(Exception ex){return "";}
    }
    // A public page must not trigger background requests to a different local host.
    private static void checkTarget(String origin,URL target,String proxy) throws IOException {
        String host=target.getHost().toLowerCase(Locale.ROOT);
        if(new URL(origin).getHost().equalsIgnoreCase(host))return;
        if(host.equals("localhost")||host.endsWith(".local")||host.endsWith(".localhost"))
            throw new Problem("已略過本機資源");
        // With a user-selected proxy, keep hostname resolution on the proxy.
        if(!proxy.isEmpty() && !host.matches("[0-9.]+") && !host.contains(":"))return;
        for(InetAddress addr:InetAddress.getAllByName(host)){
            if(addr.isAnyLocalAddress()||addr.isLoopbackAddress()||addr.isLinkLocalAddress()||
                addr.isSiteLocalAddress()||addr.isMulticastAddress()||
                (addr instanceof Inet6Address && (addr.getAddress()[0]&254)==252))
                throw new Problem("已略過區域網路資源");
        }
    }
    static MediaHttp open(String origin,String link,String proxy) throws IOException {
        return open(origin,link,proxy,null,0,"");
    }
    static MediaHttp open(String origin,String link,String proxy,WebSession session,long offset,String validator) throws IOException {
        return open(origin,link,proxy,session,offset,validator,false);
    }
    static MediaHttp open(String origin,String link,String proxy,WebSession session,long offset,String validator,boolean video) throws IOException {
        return open(origin,link,proxy,session,offset,validator,video,-1);
    }
    static MediaHttp open(String origin,String link,String proxy,WebSession session,long offset,String validator,boolean video,long last) throws IOException {
        boolean trusted=session!=null && session.matches(origin);
        boolean requestRange=video||offset>0;
        for(int hop=0;hop<7;){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            String resolved=resolve(origin,link);
            if(resolved.isEmpty())throw new Problem("需要有效的 HTTP 或 HTTPS 網址");
            URL target=new URL(resolved);
            checkTarget(origin,target,proxy);
            HttpURLConnection c=(HttpURLConnection)target.openConnection(Links.proxy(proxy));
            boolean keep=false;
            try{
                c.setInstanceFollowRedirects(false);c.setConnectTimeout(9000);c.setReadTimeout(12000);
                c.setUseCaches(false);
                c.setRequestProperty("User-Agent",session!=null?session.agent:
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Mobile Safari/537.36 FlowDown/"+BuildConfig.VERSION_NAME);
                c.setRequestProperty("Accept-Encoding","identity");
                if(session!=null){
                    trusted=trusted && session.matches(resolved);
                    if(trusted)session.attach(c,resolved);
                    if(video && hop==0&&!trusted&&session.site.startsWith("https:")&&resolved.startsWith("https:"))
                        c.setRequestProperty("Referer",session.site);
                }
                if(requestRange){
                    c.setRequestProperty("Range","bytes="+offset+"-"+(last<0?"":Long.toString(last)));
                    if(!validator.isEmpty())c.setRequestProperty("If-Range",validator);
                }
                int code=c.getResponseCode();
                if(code==301||code==302||code==303||code==307||code==308){
                    link=resolve(resolved,c.getHeaderField("Location"));
                    if(link.isEmpty())throw new Problem("無法安全開啟轉址");
                    hop++;
                    continue;
                }
                if(code==401||code==403)throw new Problem("網站拒絕存取，可能需要登入");
                // Retry only the initial open-ended video request. Keep this hop's trust
                // boundary, and never turn a resume, join check or piece into a full GET.
                if(requestRange&&video&&offset==0&&last<0&&validator.isEmpty()&&
                        (code==400||code==405||code==416||code==501)){
                    requestRange=false;
                    continue;
                }
                // Flow applies bounded backoff to I/O failures, including HLS pieces.
                if(code==408||code==500||code==502||code==503||code==504)throw new IOException("HTTP "+code);
                if(offset>0&&code==412&&!validator.isEmpty())throw new Playlist.Changed("網站未接受原本的版本標記");
                if(offset>0 && (code==200||code==416))
                    throw new Playlist.Changed(code==200?"網站未接受續傳，已保留進度":"網站拒絕指定範圍，已保留進度");
                if(code!=(offset>0?206:200)&&!(requestRange&&offset==0&&code==206))throw new Problem("網站回應 HTTP "+code);
                MediaHttp result=new MediaHttp(c);
                keep=true;return result;
            }finally{if(!keep)c.disconnect();}
        }
        throw new Problem("網頁轉址次數過多");
    }
    // The mobile feed is a single anonymous JSON request. Never forward its query to a redirect.
    static String feed(String url,String proxy)throws IOException{
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection(Links.proxy(proxy));
        try{
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setConnectTimeout(4000);c.setReadTimeout(4000);
            c.setRequestProperty("User-Agent","FlowDown/"+BuildConfig.VERSION_NAME+" (Android)");
            c.setRequestProperty("Accept","application/json");
            c.setRequestProperty("Accept-Encoding","identity");
            int code=c.getResponseCode();
            if(code>=500)throw new IOException("HTTP "+code);
            if(code!=200)throw new Problem("抖音行動端未接受請求");
            return new String(new MediaHttp(c).read(PAGE_LIMIT),java.nio.charset.StandardCharsets.UTF_8);
        }finally{c.disconnect();}
    }
    byte[] read(int bound) throws IOException {
        long length=connection.getContentLengthLong();
        if(length>bound)throw new Problem("內容太大，無法解析");
        try(InputStream raw=connection.getInputStream();
                InputStream in="gzip".equalsIgnoreCase(connection.getContentEncoding())?
                    new java.util.zip.GZIPInputStream(raw):raw;
                ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] block=new byte[16384];
            int n;
            while((n=in.read(block))!=-1){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                if(out.size()+n>bound)throw new Problem("內容太大，無法解析");
                out.write(block,0,n);
            }
            return out.toByteArray();
        }
    }
    public void close(){connection.disconnect();}
}
