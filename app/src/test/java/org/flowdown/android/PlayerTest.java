// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import org.junit.Test;
import static org.junit.Assert.*;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;

public class PlayerTest {
    private static final String SITE="https://example.org/";
    private static String snapshot(String url,int width)throws Exception{
        return new JSONArray().put(new JSONArray()).put(new org.json.JSONObject()
            .put("mode","url").put("url",url).put("width",width).put("height",720).put("area",12345)).toString();
    }
    @Test public void noVideoUntilFramesAreVisible()throws Exception{
        MediaFinder f=new MediaFinder(SITE);
        JSONArray resources=new JSONArray();
        for(int n=0;n<300;n++)resources.put(SITE+n+".m3u8");
        f.collect(new JSONArray().put(resources).toString());
        assertTrue(f.copy().videos.isEmpty());
        assertTrue(f.copy().images.isEmpty());
        f.collect(snapshot(SITE+"player",0));assertTrue(f.copy().videos.isEmpty());
        f.collect(snapshot(SITE+"player",1280));
        MediaPage p=f.copy();
        assertEquals(1,p.videos.size());
        assertEquals(SITE+"player",p.videos.get(0).url);
        assertEquals("1280×720",p.dimensions);
        assertTrue(new Item(p.videos.get(0).job(false,1).json()).video);
        f.collect("[[]]");
        assertTrue(f.copy().videos.isEmpty());
        assertEquals(1,p.videos.size());
    }
    @Test public void replacementOnlyKeepsSelectionForSamePlayer()throws Exception{
        MediaFinder f=new MediaFinder(SITE);
        f.collect(snapshot(SITE+"watch?sig=first",640));
        MediaPage.Entry first=f.copy().videos.get(0);
        f.collect(snapshot(SITE+"watch?sig=first",640));
        assertSame(first,f.copy().videos.get(0));
        f.collect(snapshot(SITE+"watch?sig=next",640));
        assertEquals(1,f.copy().videos.size());
        assertFalse(f.copy().videos.contains(first));
    }
    @Test public void tiktokPostOnly(){
        assertTrue(Links.tiktok(Links.parse("範例 https://www.tiktok.com/@sample/video/12345?share=1 分享")));
        assertTrue(Links.tiktok("https://vt.tiktok.com/abc/"));
        assertTrue(Links.tiktok("https://vm.tiktok.com/abc/"));
        assertTrue(Links.tiktok("https://www.tiktok.com/t/abcd/"));
        assertEquals("https://www.tiktok.com/player/v1/12345",Links.tiktokPlayer("https://www.tiktok.com/@sample/video/12345?share=1"));
        assertEquals("https://vm.tiktok.com/abc/",Links.tiktokPlayer("https://vm.tiktok.com/abc/"));
        assertFalse(Links.tiktok("https://tiktok.com.attacker.invalid/@example/video/123"));
        assertFalse(Links.tiktok("https://www.tiktok.com/@sample"));
        assertFalse(Links.tiktok("https://tiktok.com@example.org/@name/video/123"));
    }
    @Test public void buffersCanNeverBeEnqueuedAsUrls(){
        MediaPage.Entry e=new MediaPage.Entry(MediaPage.Kind.VIDEO,SITE,"title",true);
        assertThrows(IllegalStateException.class,()->e.job(false,1));
    }
    private String type(String s)throws Exception{
        byte[] b=s.getBytes(StandardCharsets.UTF_8);
        return VideoFile.signature(b,b.length);
    }
    @org.junit.Rule public org.junit.rules.TemporaryFolder temp=new org.junit.rules.TemporaryFolder();
    @Test public void videoResponseIsActuallyAPlaylist()throws Exception{
        String site=System.getenv("FLOW_FIXTURE");
        org.junit.Assume.assumeNotNull(site);
        WebSession session=new WebSession(site,"Test",url->null);
        BrowserTest.Watch watch=new BrowserTest.Watch();
        watch.limit=Integer.MAX_VALUE;
        java.io.File dir=temp.newFolder();
        String url=site+"/untitled";
        BrowserFile.Manifest result=assertThrows(BrowserFile.Manifest.class,
            ()->BrowserFile.download(dir,url,"",watch,session,true));
        assertEquals(2,result.playlist.parts.size());
        assertFalse(Playlist.download(dir,url,"",watch,session,result.playlist));
        assertEquals(376,new java.io.File(dir,"payload").length());
        assertThrows(MediaHttp.Problem.class,
            ()->BrowserFile.download(temp.newFolder(),site+"/gallery","",watch,session,true));
    }
    @Test public void noScriptOrLinkEnumeration()throws Exception{
        MediaPage page=new MediaPage(SITE);
        String junk="<a href='/ad.mp4'>ad</a><script>fetch('/background.m3u8')</script>";
        page.parse(org.jsoup.Jsoup.parse(junk.repeat(300)));
        assertTrue(page.videos.isEmpty());
        page.parse(org.jsoup.Jsoup.parse("<video src='/first.mp4'></video><video src='/second.mp4'></video>"));
        assertEquals(1,page.videos.size());
        assertEquals(SITE+"first.mp4",page.videos.get(0).url);
        assertNull(MediaPage.kind(SITE+"denied.m3u8","text/html"));
    }
    @Test public void mimeAloneDoesNotMakeAnHlsManifest()throws Exception{
        String site=System.getenv("FLOW_FIXTURE");
        org.junit.Assume.assumeNotNull(site);
        WebSession session=new WebSession(site,"Test",url->null);
        BrowserTest.Watch watch=new BrowserTest.Watch();watch.limit=Integer.MAX_VALUE;
        java.io.File dir=temp.newFolder();
        BrowserFile.download(dir,site+"/player","",watch,session,true);
        assertEquals("player.mp4",watch.filename);
        byte[] b=java.nio.file.Files.readAllBytes(new java.io.File(dir,"payload").toPath());
        assertEquals("mp4",VideoFile.signature(b,b.length));
        assertEquals(512,b.length);
    }
    @Test public void verifyContentOverExtension()throws Exception{
        assertEquals("mp4",type("\0\0\0\040ftypisom"));
        assertEquals("mov",type("\0\0\0\040ftypqt  "));
        assertEquals("m3u8",type("\ufeff#EXTM3U\n#EXT-X-ENDLIST"));
        for(String s:new String[]{" \n<html>","  {\"error\":\"expired\"}","\ufeff[1]","\0\0\0\040moof","1234styp"})
            assertThrows(MediaHttp.Problem.class,()->type(s));
    }
}
