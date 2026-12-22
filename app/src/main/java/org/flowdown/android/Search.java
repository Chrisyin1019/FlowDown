// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import java.net.*;
import java.util.Locale;

/** A query is sent only on submit. Invalid URLs and unsupported schemes stay local. */
final class Search {
    static final String[] NAMES={"Google","Bing","DuckDuckGo","Yahoo 奇摩","百度","自訂"};
    static final String[] ENGINES={
        "https://www.google.com/search?q={query}",
        "https://www.bing.com/search?q={query}",
        "https://duckduckgo.com/?q={query}",
        "https://tw.search.yahoo.com/search?p={query}",
        "https://www.baidu.com/s?wd={query}"
    };
    static final String TOKEN="{query}";
    static int index(int i){return i>=0&&i<NAMES.length?i:0;}
    static String name(int i,String custom){
        if(index(i)<ENGINES.length)return NAMES[index(i)];
        try{return URI.create(custom.replace(TOKEN,"q")).getHost();}catch(Exception e){return "自訂";}
    }
    static boolean valid(String pattern){
        try{
            int start=pattern.indexOf(TOKEN);
            if(start<0||start!=pattern.lastIndexOf(TOKEN)||pattern.length()>2048)return false;
            URI u=Links.validate(pattern.replace(TOKEN,"q"));
            return "https".equals(u.getScheme())&&u.getRawFragment()==null&&
                start>=8+u.getRawAuthority().length()&&u.getRawUserInfo()==null;
        }catch(Exception bad){return false;}
    }
    static String resolve(String text,int engine,String custom){
        String s=text.trim();
        if(s.isEmpty()||s.length()>4096||s.matches("(?s).*[\\p{Cc}\\p{Cf}\\\\].*"))return "";
        String scheme=s.toLowerCase(Locale.ROOT);
        if(scheme.startsWith("https://")||scheme.startsWith("http://"))return Browser.normalize(s);
        if(s.startsWith("//"))return Browser.normalize("https:"+s);
        if(!s.matches("(?s).*\\s.*")){
            String host=s.split("[/?#]",2)[0];
            if(host.contains("@"))return "";
            if(host.contains(".")||host.matches("(?i)localhost(:\\d+)?|\\[.+\\](:\\d+)?|[\\w-]+:\\d+")||s.contains("/")){
                String url=Browser.normalize(s);
                if(!url.isEmpty())return url;
                if(host.contains(".")&&!host.contains(":")){
                    try{
                        String ascii=IDN.toASCII(host,IDN.USE_STD3_ASCII_RULES);
                        return Browser.normalize(ascii+s.substring(host.length()));
                    }catch(Exception ignored){}
                }
                return "";
            }
        }
        if(s.contains("://")||s.matches("(?is)^[a-z][a-z0-9+.-]*:.*")||
            s.matches("(?s).*\\S+@\\S+.*")||s.startsWith("/"))return "";
        String pattern=index(engine)<ENGINES.length?ENGINES[index(engine)]:custom;
        if(!valid(pattern))return "";
        try{
            return Browser.normalize(pattern.replace(TOKEN,URLEncoder.encode(s,"UTF-8").replace("+","%20")));
        }catch(Exception ignored){return "";}
    }
}
