// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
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
    // A direct post URL survives a mobile redirect. A short code by itself is not a post ID.
    static String postUrl(String value){
        String link=clean(value);
        String key=id(link);
        return key.isEmpty()?"":"https://www.douyin.com/"+(link.contains("/slides/")?"note/":"video/")+key;
    }
    static String appLink(String value){
        String key=id(clean(value));
        return key.isEmpty()?"":"snssdk1128://aweme/detail/"+key;
    }
    static boolean validEndpoint(String value){
        try{return "https".equals(Links.endpoint(value).getScheme());}
        catch(Exception invalid){return false;}
    }
    static final class Unavailable extends MediaHttp.Problem {
        final String title,post;
        Unavailable(String title,String explanation){this(title,explanation,"");}
        Unavailable(String title,String explanation,String post){
            super(explanation);this.title=title;this.post=post;
        }
    }
    private static Unavailable unavailable(String link){
        return new Unavailable("分享頁未提供媒體","這次從抖音分享頁讀不到影片或圖片。作品仍可能在抖音 App 或網頁播放。",postUrl(link));
    }
    private static Unavailable mismatch(){
        return new Unavailable("作品與連結不符","分享頁回傳的是其他作品。請重新複製原作品的分享連結。");
    }
    private static String itemId(JSONObject item){
        return item.optString("aweme_id",item.optString("video_id",""));
    }
    private static MediaPage fromResult(String link,JSONObject node,JSONObject result)throws MediaHttp.Problem{
        String expected=id(link),pageId=node.optString("itemId","");
        if(pageId.matches("\\d{5,24}")){
            if(!expected.isEmpty()&&!expected.equals(pageId))throw mismatch();
            expected=pageId;
        }
        // The filter applies to this response. It cannot establish visibility in the app or player.
        JSONArray filters=result.optJSONArray("filter_list");
        boolean filtered=false;
        for(int i=0;filters!=null&&i<filters.length();i++){
            JSONObject filter=filters.optJSONObject(i);
            if(filter!=null&&!expected.isEmpty()&&expected.equals(itemId(filter))){filtered=true;break;}
        }
        JSONArray items=result.optJSONArray("item_list");
        if(items==null||items.length()==0)throw unavailable(link);
        for(int n=0;n<items.length();n++){
            JSONObject item=items.optJSONObject(n);
            if(item==null)continue;
            if(expected.isEmpty()?items.length()==1:expected.equals(itemId(item))){
                MediaPage page=fromItem(link,item);
                if(filtered)throw unavailable(link);
                return page;
            }
        }
        if(filtered)throw unavailable(link);
        throw mismatch();
    }
    interface PageCall { MediaPage load()throws IOException; }
    static MediaPage readShare(PageCall request)throws IOException{
        try{return request.load();}
        catch(SocketException|SocketTimeoutException|EOFException|UnknownHostException transientError){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            return request.load();
        }
    }
    static MediaPage scan(String input,String proxy,String endpoint)throws IOException{
        String link=clean(input);
        if(link.isEmpty())throw unavailable("");
        boolean api=!endpoint.isEmpty();
        if(api&&!validEndpoint(endpoint))throw new MediaHttp.Problem("請檢查抖音解析服務的 HTTPS 網址");
        try{
            if(!api)return readShare(()->fetch(link,link,proxy,false));
            String post=postUrl(link);
            String request=endpoint+"?url="+URLEncoder.encode(post.isEmpty()?link:post,"UTF-8")+"&minimal=false";
            return fetch(request,link,proxy,true);
        }catch(MediaHttp.Problem known){throw known;}
        catch(IOException e){throw new MediaHttp.Problem(api?"解析服務沒有回應，請檢查設定":"讀取分享頁失敗，請檢查網路或稍後重試");}
    }
    private static MediaPage fetch(String request,String link,String proxy,boolean api)throws IOException{
        try(MediaHttp r=MediaHttp.open(request,request,proxy)){
            String actual=api?link:clean(r.url);
            if(actual.isEmpty())throw unavailable(link);
            if(!id(link).isEmpty()&&!id(link).equals(id(actual)))throw mismatch();
            String body=new String(r.read(MediaHttp.PAGE_LIMIT),StandardCharsets.UTF_8);
            return parse(actual,body,api);
        }
    }
    static MediaPage parse(String link,String body,boolean api)throws MediaHttp.Problem{
        try{
            if(api){
                JSONObject response=new JSONObject(body);
                int code=response.optInt("code",200);
                if(code!=200&&code!=0)throw unavailable(link);
                JSONObject data=response.optJSONObject("data");
                if(data==null)throw unavailable(link);
                JSONObject item=data.optJSONObject("aweme_detail");
                return fromItem(link,item==null?data:item);
            }
            for(Element script:Jsoup.parse(body).select("script:not([src])")){
                String text=script.data();
                Matcher marker=ROUTER.matcher(text);
                if(!marker.find())continue;
                Object parsed;
                try{parsed=new JSONTokener(text.substring(marker.end())).nextValue();}
                catch(JSONException invalid){continue;}
                if(!(parsed instanceof JSONObject obj))continue;
                JSONObject loader=obj.optJSONObject("loaderData");
                if(loader==null)continue;
                for(String key:new String[]{"video_(id)/page","slides_(id)/page","note_(id)/page"}){
                    JSONObject node=loader.optJSONObject(key);
                    if(node==null)continue;
                    JSONObject result=node.optJSONObject("videoInfoRes");
                    if(result==null)result=node.optJSONObject("noteInfoRes");
                    if(result!=null)return fromResult(link,node,result);
                }
            }
        }catch(JSONException | IllegalArgumentException ignored){}
        throw unavailable(link);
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
    // Mirrors and encodings represent one still. Never use an avatar, music art or a dynamic clip.
    static String poster(String value){
        String url=media(value);
        if(url.isEmpty())return "";
        MediaPage.Kind kind=MediaPage.kind(url,"");
        return kind==null||kind==MediaPage.Kind.IMAGE?url:"";
    }
    private static String cover(JSONObject video,JSONObject item){
        for(JSONObject source:new JSONObject[]{video,item}){
            if(source==null)continue;
            for(String field:new String[]{"cover","origin_cover","originCover"}){
                Object candidate=source.opt(field);
                if(candidate instanceof String text){
                    String url=poster(text);
                    if(!url.isEmpty())return url;
                }else if(candidate instanceof JSONObject image){
                    JSONArray urls=image.optJSONArray("url_list");
                    if(urls==null)urls=image.optJSONArray("urlList");
                    for(int i=0;urls!=null&&i<Math.min(8,urls.length());i++){
                        String url=poster(urls.optString(i));
                        if(!url.isEmpty())return url;
                    }
                }
            }
        }
        return "";
    }
    static String coverName(String title,String mime)throws MediaHttp.Problem{
        if(mime==null)throw new MediaHttp.Problem("無法辨識封面圖片，請重新解析作品");
        String ext=switch(mime){
            case "image/jpeg" -> ".jpg";
            case "image/webp" -> ".webp";
            case "image/png" -> ".png";
            case "image/gif" -> ".gif";
            case "image/avif" -> ".avif";
            case "image/heif" -> ".heic";
            default -> throw new MediaHttp.Problem("封面格式無法辨識，請重新解析作品");
        };
        return Links.withSuffix(Links.clean(title)," - 封面"+ext);
    }
    private static MediaPage fromItem(String link,JSONObject item)throws MediaHttp.Problem{
        String expected=id(link),actual=itemId(item);
        if(!actual.matches("\\d{5,24}"))throw unavailable(link);
        if(!expected.isEmpty()&&!expected.equals(actual))throw mismatch();
        JSONObject control=item.optJSONObject("video_control"),status=item.optJSONObject("status");
        if(item.optBoolean("prevent_download")||!item.optBoolean("allow_download",true)||
            control!=null&&(!control.optBoolean("allow_download",true)||control.optBoolean("prevent_download"))||
            status!=null&&(status.optBoolean("is_delete")||status.optBoolean("is_prohibited")||status.optInt("private_status")!=0))
            throw new Unavailable("作品不開放下載","抖音標示這篇作品不允許公開下載。請向分享者確認作品權限。");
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
            String still=cover(video,item);
            if(!still.isEmpty()&&!page.has(still)){
                page.cover=new MediaPage.Entry(MediaPage.Kind.IMAGE,still,Links.clean(title));
                page.images.add(page.cover);
            }
        }
        if(page.videos.isEmpty()&&page.images.isEmpty())throw unavailable(link);
        return page;
    }
}
