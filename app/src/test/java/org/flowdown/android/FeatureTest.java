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
