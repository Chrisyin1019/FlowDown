// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.json.*;
import java.io.*;
import java.net.URL;
import java.util.Arrays;
import static org.junit.Assert.*;

public class FeatureTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();

    @Test public void searchOrAddress(){
        assertEquals("https://example.org/a",Search.resolve("example.org/a",1,""));
        assertEquals("http://example.org:88/a",Search.resolve("http://example.org:88/a",3,""));
        assertEquals("https://www.bing.com/search?q=%E5%AD%97%20%26%20%2B",Search.resolve("字 & +",1,""));
        assertEquals("https://example.org/q/a%20b",Search.resolve("a b",Search.ENGINES.length,"https://example.org/q/{query}"));
        for(String pattern:new String[]{"http://example.org/?q={query}","https://{query}.example.org/",
                "https://example.org/q","https://example.org/{query}/{query}","https://x:y@example.org/{query}"})
            assertFalse(Search.valid(pattern));
        for(String s:new String[]{"javascript:alert(1)","file:///x","https://u:p@example.org","email@example.org","a\nb"})
            assertEquals("",Search.resolve(s,2,""));
    }
    private static final String SHARE="https://v.douyin.com/Abc_-12/";
    private static final String POST="https://www.iesdouyin.com/share/video/123456/";
    private static final String ITEM="""
        {"aweme_id":"123456","desc":"Clouds","author":{"nickname":"Sky"},
         "video":{"play_addr":{"url_list":["https://v.douyinvod.com/v","https://v.douyinvod.com/extra"]}}}
        """;
    @Test public void onlySharedPost()throws Exception{
        assertEquals(SHARE,Douyin.clean(Links.parse("分享文字 "+SHARE+"?tracking=1  10/10")));
        assertEquals(POST,Douyin.clean("https://www.douyin.com/video/123456?source=example"));
        assertFalse(Douyin.accepts("https://v.douyin.com.example.org/123456/"));
        assertFalse(Douyin.accepts("https://www.douyin.com/user/123456"));
        assertTrue(Douyin.validEndpoint("https://example.org/api/hybrid/video_data"));
        assertFalse(Douyin.validEndpoint("https://example.org/?url=bad"));
        String html="<script>window._ROUTER_DATA = {\"loaderData\":{\"video_(id)/page\":{\"videoInfoRes\":{\"item_list\":["+
            ITEM+","+ITEM+"]}}}};</script>";
        MediaPage p=Douyin.parse(POST,html,false);
        assertTrue(p.publicPost);
        assertEquals(1,p.videos.size());
        assertEquals("Sky · Clouds.mp4",p.videos.get(0).title);
        assertEquals("https://v.douyinvod.com/v",p.videos.get(0).url);
        assertThrows(MediaHttp.Problem.class,()->Douyin.parse(POST,html.replace("123456","987654"),false));
    }
    private static String sharePage(String id,String filters,String items){
        return "<script>window._ROUTER_DATA={\"loaderData\":{\"video_(id)/page\":{\"itemId\":\""+id+
            "\",\"videoInfoRes\":{\"status_code\":0,\"filter_list\":["+filters+"],\"item_list\":["+items+"]}}}};</script>";
    }
    private static String feed(String items){
        return "{\"status_code\":0,\"aweme_list\":["+items+"]}";
    }
    private static MediaPage missingVideo()throws IOException{
        return Douyin.parse(POST,sharePage("123456","{\"aweme_id\":\"123456\"}",""),false);
    }
    @Test public void feedOnlyReturnsOriginalAndUsesSelectedProxy()throws Exception{
        String other=ITEM.replace("123456","654321").replace("Clouds","Unrelated");
        String match=withCover("\"cover\":{\"url_list\":[\""+STILL+"\"]}");
        int[] count={0,0};
        MediaPage page=Douyin.withFeed(FeatureTest::missingVideo,"http://proxy.example.org:8080",(url,proxy)->{
            assertEquals("http://proxy.example.org:8080",proxy);
            String host=count[0]++==0?"api5-normal-c-hl.amemv.com":"aweme.snssdk.com";
            assertEquals("https://"+host+"/aweme/v1/feed/?aweme_id=123456&aid=1128",url);
            return count[0]==1?feed(other):feed(other+","+match);
        },()->count[1]++);
        assertArrayEquals(new int[]{2,1},count);
        assertEquals(POST,page.origin);assertTrue(page.publicPost);
        assertEquals(1,page.videos.size());assertTrue(page.videos.get(0).title.contains("Clouds"));
        assertEquals(STILL,page.cover.url);assertEquals(1,page.images.size());
    }
    @Test public void feedCannotReplaceAnUnresolvedOrRestrictedShare()throws Exception{
        Douyin.FeedCall no=(url,proxy)->{throw new AssertionError("Unexpected feed request");};
        Runnable progress=()->fail("Unexpected feed progress");
        assertEquals(1,Douyin.withFeed(()->Douyin.parse(POST,sharePage("123456","",ITEM),false),
            "",no,progress).videos.size());
        for(String url:new String[]{SHARE,POST.replace("video","slides")})
            assertThrows(Douyin.Unavailable.class,()->Douyin.withFeed(
                ()->Douyin.parse(url,sharePage("123456","",""),false),"",no,progress));
        for(String item:new String[]{ITEM.replace("123456","987654"),ITEM.replace("\"video\":","\"allow_download\":false,\"video\":")})
            assertThrows(Douyin.Unavailable.class,()->Douyin.withFeed(
                ()->Douyin.parse(POST,sharePage("123456","",item),false),"",no,progress));
        assertThrows(MediaHttp.Problem.class,()->Douyin.withFeed(
            ()->{throw new MediaHttp.Problem("HTTP 403");},"",no,progress));
    }
    @Test public void unrelatedAdsAndBrokenFeedNeverOfferMedia(){
        for(String body:new String[]{feed(ITEM.replace("123456","654321")),feed(ITEM.replace("aweme_id","video_id")),
                feed(ITEM.replace("\"video\":","\"is_ads\":true,\"video\":")),feed(ITEM.replace("douyinvod.com","example.org")),
                feed(ITEM).replace("code\":0","code\":1"),feed(""),"not JSON"}){
            int[] requests={0};
            Douyin.Unavailable e=assertThrows(Douyin.Unavailable.class,()->Douyin.withFeed(
                FeatureTest::missingVideo,"",(url,proxy)->{requests[0]++;return body;},()->{}));
            assertEquals(Douyin.postUrl(POST),e.post);assertEquals("未取得原作品",e.title);
            assertTrue(requests[0]<=2);
        }
    }
    @Test public void feedPreservesCoverButRespectsRestrictions()throws Exception{
        String still="{\"aweme_id\":\"123456\",\"video\":{\"cover\":{\"url_list\":[\""+STILL+"\"]}}}";
        Douyin.PageCall share=()->Douyin.parse(POST,sharePage("123456","",still),false);
        for(String body:new String[]{feed(""),feed(ITEM)}){
            MediaPage p=Douyin.withFeed(share,"",(url,proxy)->body,()->{});
            assertEquals(STILL,p.cover.url);assertEquals(1,p.images.size());
            assertEquals(body.equals(feed(ITEM))?1:0,p.videos.size());
        }
        for(String flag:new String[]{"\"status\":{\"is_private\":true}","\"video_control\":{\"allow_download\":false}",
                "\"prevent_download\":true","\"status\":{\"is_delete\":true}","\"status\":{\"is_private\":1}",
                "\"video_control\":{\"allow_download\":0}","\"prevent_download\":1"}){
            int[] requests={0};
            Douyin.Unavailable blocked=assertThrows(Douyin.Unavailable.class,()->Douyin.withFeed(share,"",
                (url,proxy)->{requests[0]++;return feed(ITEM.replace("\"video\":",flag+",\"video\":"));},()->{}));
            assertEquals("",blocked.post);assertEquals("作品不開放下載",blocked.title);assertEquals(1,requests[0]);
        }
    }
    @Test public void feedStopsOnRefusalOrCancellationButCanRecoverFromTimeout()throws Exception{
        for(IOException failure:new IOException[]{new MediaHttp.Problem("HTTP 429"),new javax.net.ssl.SSLException("certificate")}){
            int[] calls={0};
            assertThrows(Douyin.Unavailable.class,()->Douyin.withFeed(FeatureTest::missingVideo,"",
                (url,proxy)->{calls[0]++;throw failure;},()->{}));
            assertEquals(1,calls[0]);
        }
        int[] calls={0};
        assertEquals(1,Douyin.withFeed(FeatureTest::missingVideo,"",(url,proxy)->{
            if(calls[0]++==0)throw new java.net.SocketTimeoutException();
            return feed(ITEM);
        },()->{}).videos.size());
        assertEquals(2,calls[0]);
        try{
            assertThrows(InterruptedIOException.class,()->Douyin.withFeed(FeatureTest::missingVideo,"",
                (url,proxy)->{Thread.currentThread().interrupt();return feed(ITEM);},()->{}));
        }finally{Thread.interrupted();}
    }
    @Test public void missingShareDataDoesNotEstablishPostVisibility(){
        String filter="{\"aweme_id\":\"123456\",\"filter_reason\":\"author_level_ban&status_audit_self_see\"}";
        for(String link:new String[]{SHARE,POST}){
            for(String items:new String[]{"",ITEM.replace("123456","654321"),ITEM}){
                Douyin.Unavailable e=assertThrows(Douyin.Unavailable.class,
                    ()->Douyin.parse(link,sharePage("123456",filter,items),false));
                assertEquals("分享頁未提供媒體",e.title);
                assertFalse(e.getMessage().contains("僅作者"));
                assertEquals(link.equals(POST)?"https://www.douyin.com/video/123456":"",e.post);
                assertFalse(e.getMessage().contains("123456"));
            }
        }
    }
    @Test public void unknownFilterIsNotDisplayedOrCalledPrivate(){
        String unknown="{\"aweme_id\":\"123456\",\"filter_reason\":\"<unknown>\"}";
        Douyin.Unavailable hidden=assertThrows(Douyin.Unavailable.class,
            ()->Douyin.parse(POST,sharePage("123456",unknown,""),false));
        assertEquals("分享頁未提供媒體",hidden.title);
        assertFalse(hidden.getMessage().contains("<unknown>"));
        Douyin.Unavailable empty=assertThrows(Douyin.Unavailable.class,
            ()->Douyin.parse(POST,sharePage("123456","",""),false));
        assertEquals("分享頁未提供媒體",empty.title);
    }
    @Test public void playerFollowsOnlyTheSameWork(){
        String post=Douyin.postUrl(POST+"?source=test");
        assertEquals("https://www.douyin.com/video/123456",post);
        assertEquals("snssdk1128://aweme/detail/123456",Douyin.appLink(POST+"?source=tracking"));
        assertEquals("",Douyin.appLink(SHARE));
        assertEquals("",Douyin.appLink("https://example.org/video/123456"));
        assertEquals(post,Douyin.postUrl("https://m.douyin.com/share/video/123456/?source=a"));
        assertEquals("https://www.douyin.com/note/123456",Douyin.postUrl("https://www.iesdouyin.com/share/slides/123456/"));
        for(String url:new String[]{SHARE,"https://www.douyin.com/","https://www.douyin.com/?recommend=123456",
                "https://www.douyin.com.example.org/video/123456","http://www.douyin.com/video/123456",""})
            assertEquals("",Douyin.postUrl(url));
        assertNotEquals(post,Douyin.postUrl("https://www.douyin.com/video/654321"));
        assertEquals("",assertThrows(Douyin.Unavailable.class,
            ()->Douyin.parse(POST,sharePage("654321","",ITEM),false)).post);
        String blocked=ITEM.replace("\"video\":","\"allow_download\":false,\"video\":");
        assertEquals("",assertThrows(Douyin.Unavailable.class,
            ()->Douyin.parse(POST,sharePage("123456","",blocked),false)).post);
        assertEquals("",assertThrows(Douyin.Unavailable.class,
            ()->Douyin.parse(POST,sharePage("123456","{\"aweme_id\":\"123456\"}",blocked),false)).post);
    }
    @Test public void retryOnceOnlyForTransientShareRead()throws Exception{
        int[] calls={0};
        MediaPage result=Douyin.readShare(()->{
            if(++calls[0]==1)throw new java.net.SocketTimeoutException();
            return Douyin.parse(POST,sharePage("123456","",ITEM),false);
        });
        assertEquals(1,result.videos.size());
        assertEquals(2,calls[0]);
        calls[0]=0;
        assertThrows(EOFException.class,()->Douyin.readShare(()->{calls[0]++;throw new EOFException();}));
        assertEquals(2,calls[0]);
        for(IOException failure:new IOException[]{new MediaHttp.Problem("403"),new InterruptedIOException(),
                new javax.net.ssl.SSLHandshakeException("TLS")}){
            calls[0]=0;
            assertSame(failure,assertThrows(IOException.class,()->Douyin.readShare(()->{calls[0]++;throw failure;})));
            assertEquals(1,calls[0]);
        }
    }
    @Test public void matchOnlyTheRequestedPostEvenIfAnotherIsFirst()throws Exception{
        String other=ITEM.replace("123456","999999").replace("Clouds","Other");
        String filter="{\"aweme_id\":\"999999\",\"filter_reason\":\"author_level_ban\"}";
        String html=sharePage("123456",filter,other+","+ITEM);
        for(String link:new String[]{POST,SHARE}){
            MediaPage page=Douyin.parse(link,html,false);
            assertEquals(1,page.videos.size());
            assertEquals("Sky · Clouds.mp4",page.videos.get(0).title);
            assertThrows(Douyin.Unavailable.class,()->Douyin.parse(link,sharePage("123456",filter,other),false));
        }
        assertThrows(Douyin.Unavailable.class,()->Douyin.parse(POST,sharePage("999999","",ITEM),false));
    }
    @Test public void corruptedUnrelatedScriptDoesNotHideThePost()throws Exception{
        String page="<script>window._ROUTER_DATA = { invalid }</script>"+sharePage("123456","",ITEM);
        assertEquals(1,Douyin.parse(POST,page,false).videos.size());
    }
    @Test public void serviceResponseAndLimits()throws Exception{
        String api="{\"code\":200,\"data\":{\"aweme_detail\":"+ITEM+"}}";
        assertEquals(1,Douyin.parse(POST,api,true).videos.size());
        for(String bad:new String[]{api.replace("douyinvod.com","example.org"),
                api.replace("\"video\":","\"allow_download\":false,\"video\":"),
                api.replace("\"video\":","\"status\":{\"private_status\":1},\"video\":"),
                api.replace("200","403")})
            assertThrows(MediaHttp.Problem.class,()->Douyin.parse(POST,bad,true));
        String images="{\"data\":{\"aweme_id\":\"123456\",\"images\":[{\"url_list\":[\"https://a.douyinpic.com/a.jpg\"]}]}}";
        assertEquals(1,Douyin.parse(SHARE,images,true).images.size());
    }
    private static final String STILL="https://p3.douyinpic.com/image.webp?size=1";
    private static String withCover(String fields){
        return ITEM.replace("\"play_addr\":",fields+",\"play_addr\":");
    }
    @Test public void oneStaticCoverForTheRequestedVideo()throws Exception{
        String data=withCover("\"cover\":{\"url_list\":[\"https://example.org/a\","
            +"\"https://v.douyinvod.com/preview.mp4\",\""+STILL+"\",\"https://p5.douyinpic.com/other.jpg\"]},"
            +"\"origin_cover\":{\"url_list\":[\"https://p5.douyinpic.com/raw.jpg\"]}");
        String other=data.replace("123456","654321").replace("image.webp","unrelated.webp");
        for(boolean api:new boolean[]{false,true}){
            String response=api?"{\"data\":{\"aweme_detail\":"+data+"}}":sharePage("123456","",other+","+data);
            MediaPage p=Douyin.parse(POST,response,api);
            assertEquals(1,p.videos.size());assertEquals(1,p.images.size());
            assertSame(p.cover,p.images.get(0));assertEquals(STILL,p.cover.url);
            Item film=p.job(p.videos.get(0),true,12,"");
            Item cover=new Item(p.job(p.cover,true,12,"").json());
            assertTrue(film.video&&film.proxy&&!film.cover&&film.streaming());assertEquals(12,film.limit);
            assertEquals("Sky · Clouds.mp4",film.name);
            assertTrue(cover.cover&&cover.proxy&&!cover.video&&!cover.autoName&&cover.streaming());
            assertEquals(1,cover.limit);assertEquals("Sky · Clouds - 封面",cover.name);
            assertNotEquals(film.id,cover.id);assertEquals(STILL,cover.url);
        }
    }
    @Test public void coverFallbackExcludesDynamicAndNonPostArt()throws Exception{
        for(String attr:new String[]{"\"origin_cover\":{\"url_list\":[\""+STILL+"\"]}",
                "\"originCover\":{\"urlList\":[\""+STILL+"\"]}","\"cover\":\""+STILL+"\""}){
            MediaPage p=Douyin.parse(POST,sharePage("123456","",withCover(attr)),false);
            assertEquals(STILL,p.cover.url);
        }
        String bad=withCover("\"cover\":{\"url_list\":[\"http://p3.douyinpic.com/a\","
            +"\"https://douyinpic.com.example.org/b\",\"https://x.douyinpic.com/c.m3u8\"]},"
            +"\"dynamic_cover\":{\"url_list\":[\""+STILL+"\"]}");
        MediaPage plain=Douyin.parse(POST,sharePage("123456","",bad),false);
        assertNull(plain.cover);assertTrue(plain.images.isEmpty());assertEquals(1,plain.videos.size());
        String gallery=withCover("\"cover\":\""+STILL+"\"").replace("\"video\":",
            "\"images\":[{\"url_list\":[\"https://p1.douyinpic.com/p.jpg\"]}],\"video\":");
        MediaPage album=Douyin.parse(POST,sharePage("123456","",gallery),false);
        assertNull(album.cover);assertEquals(1,album.images.size());assertTrue(album.videos.isEmpty());
    }
    @Test public void validCoverCanStandAloneButCannotOverridePermissions()throws Exception{
        String still="{\"aweme_id\":\"123456\",\"video\":{\"cover\":{\"url_list\":[\""+STILL+"\"]}}}";
        MediaPage page=Douyin.parse(POST,sharePage("123456","",still),false);
        assertTrue(page.videos.isEmpty());assertEquals(STILL,page.cover.url);
        assertThrows(Douyin.Unavailable.class,()->Douyin.parse(POST,sharePage("123456","",
            still.replace("\"video\":","\"prevent_download\":true,\"video\":")),false));
        assertThrows(Douyin.Unavailable.class,()->Douyin.parse(POST,sharePage("123456","{\"aweme_id\":\"123456\"}",still),false));
    }
    @Test public void coverNameUsesDecodedFormatAndReservesSuffix()throws Exception{
        assertEquals("Fog - 封面.jpg",Douyin.coverName("Fog","image/jpeg"));
        assertEquals("Fog - 封面.webp",Douyin.coverName("Fog","image/webp"));
        String longName=Douyin.coverName("山景🌁".repeat(50),"image/png");
        assertTrue(longName.endsWith(" - 封面.png"));
        assertTrue(longName.getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=180);
        assertThrows(MediaHttp.Problem.class,()->Douyin.coverName("Fog","text/html"));
    }
    @Test public void onlyCurrentDouyinPlayerCanOfferItsPoster()throws Exception{
        MediaFinder finder=new MediaFinder(POST);
        String frame=new JSONArray().put(new JSONArray().put("https://p3.douyinpic.com/avatar.jpg"))
            .put(new JSONObject().put("mode","url").put("url","https://v.douyinvod.com/play")
                .put("width",1080).put("height",720).put("area",800)).put(STILL).toString();
        finder.collect(frame);MediaPage p=finder.copy();p.matchPoster(true);
        assertEquals(1,p.images.size());assertEquals(STILL,p.cover.url);
        finder.collect(frame);MediaPage same=finder.copy();same.matchPoster(true);
        assertSame(p.cover,same.cover);
        finder.collect("[[],null,\""+STILL+"\"]");
        MediaPage idle=finder.copy();idle.matchPoster(true);assertNull(idle.cover);assertTrue(idle.images.isEmpty());
        MediaFinder other=new MediaFinder("https://example.org/video/123456");
        other.collect(frame);assertNull(other.copy().cover);
    }
    static final String HASH="ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
    @Test public void publicReleaseOnly()throws Exception{
        assertTrue(Releases.compare("1.10.0","1.9.9")>0);
        assertThrows(Releases.Invalid.class,()->Releases.api("a/b?c"));
        String json="""
            {"tag_name":"v1.2.3","draft":false,"prerelease":false,"assets":[{"name":"FlowDown-1.2.3.apk",
            "state":"uploaded","digest":"sha256:HASH","size":3,
            "browser_download_url":"https://github.com/a/b/releases/download/v1.2.3/FlowDown-1.2.3.apk"}]}
            """.replace("HASH",HASH);
        assertEquals(HASH,Releases.parse("a/b",new JSONObject(json)).digest());
        for(String bad:new String[]{json.replace("false","true"),json.replace("github.com","example.org"),json.replace(HASH,"none")})
            assertThrows(Releases.Invalid.class,()->Releases.parse("a/b",new JSONObject(bad)));
        assertFalse(Releases.trusted(new URL("https://github.com.example.org/file")));
        assertFalse(Releases.trusted(new URL("http://github.com/file")));
        assertTrue(Releases.trusted(new URL("https://release-assets.githubusercontent.com/file")));
    }
    @Test public void incompleteOrCancelledUpdatesRemoved()throws Exception{
        Releases.Release r=new Releases.Release("1.2.3","","",HASH,3);
        File apk=temp.newFile();
        for(String body:new String[]{"a","abcde","xyz"}){
            assertThrows(Releases.Invalid.class,()->new Releases().receive(r,apk,n->{},new ByteArrayInputStream(body.getBytes())));
            assertFalse(apk.exists());
        }
        Releases job=new Releases();
        assertThrows(InterruptedIOException.class,()->job.receive(r,apk,n->job.stop(),new ByteArrayInputStream("abc".getBytes())));
        assertFalse(apk.exists());
        new Releases().receive(r,apk,n->assertEquals(3,n),new ByteArrayInputStream("abc".getBytes()));
        assertEquals(3,apk.length());
    }
    @Test public void notificationProgressUsesComparableUnits(){
        Item a=new Item(),b=new Item(),c=new Item();
        a.state=b.state=Item.State.ACTIVE;c.state=Item.State.WAITING;
        a.done=50;a.total=100;a.speed=100;b.done=10;b.total=200;b.speed=300;
        DownloadProgress p=DownloadProgress.of(Arrays.asList(a,b,c));
        assertEquals(20,p.percent());assertEquals(400,p.speed());assertEquals(2,p.active());assertEquals(1,p.waiting());
        b.total=0;
        assertEquals(-1,DownloadProgress.of(Arrays.asList(a,b)).percent());
        b.hls=true;b.segments=12;b.segment=3;
        assertEquals(-1,DownloadProgress.of(Arrays.asList(a,b)).percent());
        a.state=Item.State.PAUSED;
        assertEquals(25,DownloadProgress.of(Arrays.asList(a,b)).percent());
        b.state=Item.State.SAVING;
        assertEquals(0,DownloadProgress.of(Arrays.asList(a,b)).active());
    }
}
