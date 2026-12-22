// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;
import org.json.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;

/** Resolve one public post. Do not run scripts, crawl recommendations or rewrite media links. */
final class Douyin {
    private static final Pattern POST=Pattern.compile("/(?:share/)?(video|note|slides)/(\\d{5,24})/?");
    private static final Pattern ROUTER=Pattern.compile("(?:window\\s*\\.\\s*)?_ROUTER_DATA\\s*=\\s*(?=\\{)");
    static String clean(String input){
        try{
            URI u=Links.validate(input);
            if(!"https".equalsIgnoreCase(u.getScheme())||u.getPort()!=-1&&u.getPort()!=443)return "";
            String host=u.getHost().toLowerCase(Locale.ROOT),path=u.getRawPath();
            if(host.equals("v.douyin.com")&&path.matches("/[A-Za-z0-9_-]{3,100}/?"))return "https://"+host+path;
            if(!host.matches("(?:www\\.|m\\.)?(?:ies)?douyin\\.com"))return "";
            Matcher post=POST.matcher(path);
            if(!post.matches())return "";
            return "https://www.iesdouyin.com/share/"+(post.group(1).equals("video")?"video":"slides")+"/"+post.group(2)+"/";
        }catch(Exception invalid){return "";}
    }
    static boolean accepts(String value){return !clean(value).isEmpty();}
    private static String id(String url){
        Matcher m=POST.matcher(URI.create(url).getPath());
        return m.matches()?m.group(2):"";
    }
    static boolean validEndpoint(String value){
        try{return "https".equals(Links.endpoint(value).getScheme());}
        catch(Exception invalid){return false;}
    }
    private static MediaHttp.Problem unavailable(){
        return new MediaHttp.Problem("無法取得這一篇的公開媒體。請確認分享連結仍有效，或改在瀏覽器開啟。");
    }
    static MediaPage scan(String input,String proxy,String endpoint)throws IOException{
        String link=clean(input);
        if(link.isEmpty())throw unavailable();
        boolean api=!endpoint.isEmpty();
        if(api&&!validEndpoint(endpoint))throw new MediaHttp.Problem("請檢查抖音解析服務的 HTTPS 網址");
        String publicLink=id(link).isEmpty()?link:
            "https://www.douyin.com/"+(link.contains("/slides/")?"note/":"video/")+id(link);
        String request=api?endpoint+"?url="+URLEncoder.encode(publicLink,"UTF-8")+"&minimal=false":link;
        try(MediaHttp r=MediaHttp.open(request,request,proxy)){
            String actual=api?link:clean(r.url);
            if(actual.isEmpty()||!id(link).isEmpty()&&!id(link).equals(id(actual)))throw unavailable();
            String body=new String(r.read(MediaHttp.PAGE_LIMIT),StandardCharsets.UTF_8);
            return parse(actual,body,api);
        }catch(MediaHttp.Problem known){throw known;}
        catch(IOException e){throw new MediaHttp.Problem(api?"解析服務沒有回應，請檢查設定":"讀取分享頁失敗，請檢查網路或改用瀏覽器");}
    }
    static MediaPage parse(String link,String body,boolean api)throws MediaHttp.Problem{
        try{
            if(api){
                JSONObject response=new JSONObject(body);
                int code=response.optInt("code",200);
                if(code!=200&&code!=0)throw unavailable();
                JSONObject data=response.optJSONObject("data");
                if(data==null)throw unavailable();
                JSONObject item=data.optJSONObject("aweme_detail");
                return fromItem(link,item==null?data:item);
            }
            for(Element script:Jsoup.parse(body).select("script:not([src])")){
                String text=script.data();
                Matcher marker=ROUTER.matcher(text);
                if(!marker.find())continue;
                Object parsed=new JSONTokener(text.substring(marker.end())).nextValue();
                if(!(parsed instanceof JSONObject obj))continue;
                JSONObject loader=obj.optJSONObject("loaderData");
                if(loader==null)continue;
                for(String key:new String[]{"video_(id)/page","slides_(id)/page","note_(id)/page"}){
                    JSONObject node=loader.optJSONObject(key);
                    if(node==null)continue;
                    JSONObject result=node.optJSONObject("videoInfoRes");
                    if(result==null)result=node.optJSONObject("noteInfoRes");
                    JSONArray items=result==null?null:result.optJSONArray("item_list");
                    if(items!=null&&items.length()>0)return fromItem(link,items.getJSONObject(0));
                }
            }
        }catch(JSONException | IllegalArgumentException ignored){}
        throw unavailable();
    }
    private static String media(String value){
        try{
            if(value.startsWith("//"))value="https:"+value;
            URI u=Links.validate(value);
            if(!"https".equalsIgnoreCase(u.getScheme())||u.getPort()!=-1&&u.getPort()!=443)return "";
            String host=u.getHost().toLowerCase(Locale.ROOT);
            for(String site:new String[]{"douyin.com","iesdouyin.com","douyinvod.com","douyinpic.com","douyincdn.com",
                    "snssdk.com","byteimg.com","pstatp.com","amemv.com","bytedance.com","bytecdn.cn","bytegoofy.com"})
                if(host.equals(site)||host.endsWith("."+site))return u.toASCIIString();
        }catch(Exception ignored){}
        return "";
    }
    private static String address(JSONObject node){
        if(node==null)return "";
        JSONArray list=node.optJSONArray("url_list");
        if(list!=null)for(int i=0;i<Math.min(list.length(),8);i++){
            String url=media(list.optString(i));if(!url.isEmpty())return url;
        }
        return "";
    }
    private static MediaPage fromItem(String link,JSONObject item)throws MediaHttp.Problem{
        String expected=id(link),actual=item.optString("aweme_id",item.optString("video_id",""));
        if(!actual.matches("\\d{5,24}")||!expected.isEmpty()&&!expected.equals(actual))throw unavailable();
        JSONObject control=item.optJSONObject("video_control"),status=item.optJSONObject("status");
        if(item.optBoolean("prevent_download")||!item.optBoolean("allow_download",true)||
            control!=null&&(!control.optBoolean("allow_download",true)||control.optBoolean("prevent_download"))||
            status!=null&&(status.optBoolean("is_delete")||status.optBoolean("is_prohibited")||status.optInt("private_status")!=0))
            throw new MediaHttp.Problem("這篇作品不允許公開下載");
        MediaPage page=new MediaPage(link);page.publicPost=true;
        JSONObject author=item.optJSONObject("author");
        String who=author==null?"":author.optString("nickname","");
        String title=item.optString("desc","").replaceAll("\\s+"," ").trim();
        if(title.isEmpty())title="抖音 "+actual;
        if(!who.isEmpty())title=who+" · "+title;
        JSONArray images=item.optJSONArray("images");
        if(images!=null&&images.length()>0){
            for(int n=0;n<Math.min(images.length(),MediaPage.MAX);n++){
                String url=address(images.optJSONObject(n));
                if(!url.isEmpty())page.add(url,MediaPage.Kind.IMAGE,"圖片 "+(n+1));
            }
            page.limited=images.length()>MediaPage.MAX;
        }else{
            JSONObject video=item.optJSONObject("video");
            String url=video==null?"":address(video.optJSONObject("download_addr"));
            if(url.isEmpty()&&video!=null)url=address(video.optJSONObject("play_addr"));
            if(!url.isEmpty())page.add(url,MediaPage.Kind.VIDEO,Links.clean(title+".mp4"));
        }
        if(page.videos.isEmpty()&&page.images.isEmpty())throw unavailable();
        return page;
    }
}
