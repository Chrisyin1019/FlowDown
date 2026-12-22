// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import java.net.*;
import java.util.Locale;
import java.util.function.Function;

/** Only a confirmed local browser job may ask WebView for a cookie, per URL. */
final class WebSession {
    final String site,agent;
    private final Function<String,String> lookup;

    WebSession(String origin,String agent,Function<String,String> lookup){
        site=origin(origin);this.agent=agent;this.lookup=lookup;
        if(site.isEmpty())throw new IllegalArgumentException();
    }
    static String origin(String url){
        try{
            URI u=Links.validate(url);
            String scheme=u.getScheme().toLowerCase(Locale.ROOT);
            if(!scheme.matches("https?"))return "";
            int port=u.getPort();
            boolean omit=port==-1 || port==(scheme.equals("https")?443:80);
            return scheme+"://"+u.getHost().toLowerCase(Locale.ROOT)+(omit?"":":"+port)+"/";
        }catch(Exception bad){return "";}
    }
    boolean matches(String url){return site.equals(origin(url));}
    void attach(HttpURLConnection request,String url){
        if(!matches(url))return;
        request.setRequestProperty("Referer",site);
        String value=lookup.apply(url);
        if(value!=null&&!value.isEmpty()&&!value.contains("\r")&&!value.contains("\n"))
            request.setRequestProperty("Cookie",value);
    }
}
