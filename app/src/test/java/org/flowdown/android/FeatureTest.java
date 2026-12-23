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
