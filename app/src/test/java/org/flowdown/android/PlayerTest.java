// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import org.junit.Test;
import static org.junit.Assert.*;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;

public class PlayerTest {
    private static final String SITE="https://example.org/";
    private static String snapshot(String url,String status){
        JSONArray row=new JSONArray().put(url).put(status);
        return new JSONArray().put("").put(new JSONArray()).put(new JSONArray().put(row)).toString();
    }
    @Test public void onlyOnPlayback()throws Exception{
        MediaFinder f=new MediaFinder(SITE);
        f.collect("[\"\",[],[],\"\"]");
        assertTrue(f.copy().videos.isEmpty());
        f.collect("""
            ["https://example.org/watch", [["https://example.org/expired.mp4","v"]],
             [["https://example.org/expired.mp4","x"],["https://example.org/stream","h"],
              ["https://example.org/frame","i"]],"1280×720"]
            """);
        f.observe(SITE+"expired.mp4",null);
        MediaPage p=f.copy();
        assertEquals(2,p.videos.size());assertEquals(1,p.images.size());
        assertEquals(SITE+"watch",p.videos.get(0).url);
        assertEquals("1280×720",p.dimensions);
        assertEquals(MediaPage.Kind.HLS,p.videos.get(1).kind);
        assertTrue(p.loaded.contains(SITE+"stream"));
        assertTrue(new Item(p.videos.get(0).job(false,1).json()).video);
        assertFalse(p.images.get(0).job(false,1).video);
        f.collect(snapshot(SITE+"expired.mp4","v"));
        assertEquals(3,f.copy().videos.size());
        assertEquals(2,p.videos.size());
    }
    @Test public void replaceExpiringLinkKeepQualityAndSelectionIdentity(){
        MediaFinder f=new MediaFinder(SITE);
        String old=SITE+"get?id=a&expires=100&token=old",next=SITE+"get?id=a&expires=200&token=new";
        f.collect(snapshot(old,"v"));
        f.collect(snapshot(SITE+"get?id=b&expires=100&token=old","v"));
        MediaPage p=f.copy();
        f.collect(snapshot(next,"v"));f.observe(old,MediaPage.Kind.VIDEO);
        assertEquals(2,f.copy().videos.size());
        assertFalse(f.copy().videos.contains(p.videos.get(0)));
        assertTrue(f.copy().videos.contains(p.videos.get(1)));
        assertEquals(next,f.copy().videos.get(1).url);
        assertNotEquals(MediaFinder.key(SITE+"watch?token=a"),MediaFinder.key(SITE+"watch?token=b"));
    }
    @Test public void ignorePiecesAndPreferPlayingAtLimit(){
        MediaFinder f=new MediaFinder(SITE);
        for(int n=0;n<MediaPage.MAX;n++)f.observe(SITE+n+".mp4",null);
        for(String file:new String[]{"init.mp4","chunk-01.mp4","segment001.mp4","part003.m4s","a.ts","a.mpd"})
            f.collect(snapshot(SITE+file,"v"));
        assertEquals(MediaPage.MAX,f.copy().videos.size());
        f.observe(SITE+"real.mp4",null);
        f.collect("[\""+SITE+"real.mp4\",[],[]]");
        assertEquals(MediaPage.MAX,f.copy().videos.size());
        assertEquals(SITE+"real.mp4",f.copy().videos.get(0).url);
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
    @Test public void failedRequestDropsCandidateUntilSuccessfulResponse(){
        MediaFinder f=new MediaFinder(SITE);
        String video=SITE+"stale.mp4";
        f.observe(video,null);
        f.failed(video);
        f.observe(video,null);
        assertTrue(f.copy().videos.isEmpty());
        f.collect(snapshot(video,"v"));
        assertTrue(f.copy().loaded.contains(video));
    }
    @Test public void verifyContentOverExtension()throws Exception{
        assertEquals("mp4",type("\0\0\0\040ftypisom"));
        assertEquals("mov",type("\0\0\0\040ftypqt  "));
        assertEquals("m3u8",type("\ufeff#EXTM3U\n#EXT-X-ENDLIST"));
        for(String s:new String[]{" \n<html>","  {\"error\":\"expired\"}","\ufeff[1]","\0\0\0\040moof","1234styp"})
            assertThrows(MediaHttp.Problem.class,()->type(s));
    }
}
