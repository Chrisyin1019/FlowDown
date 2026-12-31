// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.*;

final class Links {
    static final String USER_AGENT="FlowDown/"+BuildConfig.VERSION_NAME;
    static final Pattern RANGE = Pattern.compile("bytes (\\d+)-(\\d+)/(\\d+)", Pattern.CASE_INSENSITIVE);
    static final Pattern SHARED = Pattern.compile("(?i)(?:https?://|s?ftp://|magnet:\\?)[^\\s<>]+");
    static String parse(String text) {
        Matcher m = SHARED.matcher(text);
        return m.find() ? m.group() : text.trim();
    }
    static boolean tiktok(String input){
        try{
            URI u=validate(input);
            String host=u.getHost().toLowerCase(Locale.ROOT),path=u.getPath();
            if(!"https".equalsIgnoreCase(u.getScheme())||u.getPort()!=-1&&u.getPort()!=443)return false;
            if(host.equals("vm.tiktok.com")||host.equals("vt.tiktok.com"))return path.length()>1;
            return (host.equals("tiktok.com")||host.equals("www.tiktok.com")||host.equals("m.tiktok.com"))
                && path.matches("/(?:@[^/]+/video/[0-9]+/?|t/[^/]+/?|v/[0-9]+(?:\\.html)?/?)");
        }catch(Exception invalid){return false;}
    }
    static String tiktokPlayer(String url){
        if(!tiktok(url))return url;
        Matcher id=Pattern.compile("/(?:@[^/]+/video/|v/)([0-9]{1,24})(?:\\.html)?/?$").matcher(URI.create(url).getPath());
        return id.matches()?"https://www.tiktok.com/player/v1/"+id.group(1):url;
    }
    static URI validate(String url) {
        if (url.length()>8192 || url.matches("(?is).*%(?:0a|0d|00).*")) throw new IllegalArgumentException();
        URI u = URI.create(url);
        if ("magnet".equalsIgnoreCase(u.getScheme()) && url.matches("(?i)magnet:\\?.*xt=urn:btih:([a-f0-9]{40}|[a-z2-7]{32})(&.*)?")) return u;
        if (u.getScheme()==null || u.getHost()==null || !u.getScheme().matches("(?i)https?|s?ftp") || u.getPort()>65535 || u.getPort()==0)
            throw new IllegalArgumentException();
        if (u.getRawUserInfo()!=null && u.getScheme().matches("(?i)https?")) throw new IllegalArgumentException();
        return u;
    }
    static URI endpoint(String s) {
        URI u=validate(s);
        if (!(u.getScheme().equals("https") || (u.getScheme().equals("http") &&
                ("localhost".equals(u.getHost()) || "127.0.0.1".equals(u.getHost()))))
                || u.getUserInfo()!=null || u.getFragment()!=null || u.getQuery()!=null) throw new IllegalArgumentException();
        return u;
    }
    static Proxy proxy(String s) {
        if (s.isEmpty()) return Proxy.NO_PROXY;
        URI u = validate(s);
        if (!"http".equals(u.getScheme()) || u.getRawUserInfo()!=null || u.getPort()<1 ||
            !u.getPath().isEmpty() || u.getQuery()!=null || u.getFragment()!=null) throw new IllegalArgumentException();
        return new Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(u.getHost(),u.getPort()));
    }
    static String name(String link) {
        try {
            URI u=URI.create(link);
            if ("magnet".equalsIgnoreCase(u.getScheme())) {
                for(String field:u.getRawSchemeSpecificPart().substring(1).split("&")){
                    if(field.startsWith("dn="))return clean(URLDecoder.decode(field.substring(3),"UTF-8"));
                }
                return "磁力下載";
            }
            String path=u.getPath();
            return clean(path.substring(path.lastIndexOf('/')+1));
        } catch(Exception e) {return "download";}
    }
    static String clean(String text) {
        String n=text.replaceAll("[\\p{Cc}\\p{Cf}\\\\/:*?\"<>|]","_").replaceFirst("^[. ]+","").trim();
        int end=n.length();
        while(end>0 && (n.charAt(end-1)=='.'||n.charAt(end-1)==' '))end--;
        if(end==0)return "download";
        n=n.substring(0,end);
        if(n.getBytes(StandardCharsets.UTF_8).length<=180)return n;
        int dot=n.lastIndexOf('.');
        String suffix=dot>0 && n.length()-dot<=17?n.substring(dot):"";
        return withSuffix(n.substring(0,n.length()-suffix.length()),suffix);
    }
    // Reserve room for a trusted suffix even when the UTF-8 title fills the length budget.
    static String withSuffix(String n,String suffix){
        int budget=180-suffix.getBytes(StandardCharsets.UTF_8).length;
        int end=0;
        while(end<n.length()){
            int cp=n.codePointAt(end);
            budget-=cp<128?1:cp<2048?2:cp<65536?3:4;
            if(budget<0)break;
            end+=Character.charCount(cp);
        }
        return n.substring(0,end).trim()+suffix;
    }

    static final class Probe {
        final long total;
        final boolean ranges;
        final String validator, name;
        Probe(long total, boolean ranges, String validator, String name) {
            this.total=total; this.ranges=ranges; this.validator=validator; this.name=name;
        }
        boolean same(long length, String old) {
            return length>0 && length==total && !old.isEmpty() && old.equals(validator);
        }
    }
    static final class Status extends IOException {
        final int code;
        Status(int value){ code=value; }
    }
    static Probe probe(String link,String proxy,long known,String old) throws IOException {
        // A bounded probe checks both ends. Do not trust Accept-Ranges on its own.
        long start=known>=20000?10000:0, end=start==0?0:19999;
        URL url=new URL(link);
        for(int hop=0;hop<7;hop++) {
            HttpURLConnection c=(HttpURLConnection)url.openConnection(proxy(proxy));
            try {
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(10000); c.setReadTimeout(12000);
                c.setRequestProperty("User-Agent",USER_AGENT);
                c.setRequestProperty("Accept-Encoding","identity");
                c.setRequestProperty("Range","bytes="+start+"-"+end);
                if (!old.isEmpty()) c.setRequestProperty("If-Range",old);
                int code=c.getResponseCode();
                if(code==301||code==302||code==303||code==307||code==308){
                    URL next=new URL(url,c.getHeaderField("Location"));
                    if(!next.getProtocol().matches("https?") || next.getUserInfo()!=null ||
                       ("https".equals(url.getProtocol())&&!"https".equals(next.getProtocol()))) throw new Status(code);
                    url=next; continue;
                }
                String v=c.getHeaderField("ETag");
                if(v==null || !v.startsWith("\"")) v=c.getHeaderField("Last-Modified");
                if(v==null || v.length()>512 || !v.matches("[ -~]+")) v="";
                String name=(code==200 || code==206)?DownloadName.suggest(link,url.toString(),
                    c.getHeaderField("Content-Disposition"),c.getHeaderField("Content-Type")):"";
                if(code==206){
                    String header=c.getHeaderField("Content-Range");
                    Matcher m=RANGE.matcher(header==null?"":header);
                    if(!m.matches()) throw new Status(416);
                    long total=Long.parseLong(m.group(3));
                    if(Long.parseLong(m.group(1))!=start || Long.parseLong(m.group(2))!=end || total<=end ||
                        (c.getContentLengthLong()!=-1 && c.getContentLengthLong()!=end-start+1)) throw new Status(416);
                    return new Probe(total,true,v,name);
                }
                if(code==200) return new Probe(c.getContentLengthLong(),false,v,name);
                // Some origins forbid Range even though an ordinary GET succeeds.
                if(known<=0 && (code==400||code==403||code==405||code==416||code==501)) return new Probe(-1,false,"","");
                throw new Status(code);
            } finally {c.disconnect();}
        }
        throw new Status(310);
    }
}

