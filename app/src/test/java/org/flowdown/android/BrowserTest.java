// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import java.nio.file.Files;
import java.io.*;
import java.util.concurrent.atomic.AtomicInteger;

public class BrowserTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();

    @Test public void originAndAddresses(){
        assertEquals("https://example.org/",WebSession.origin("https://EXAMPLE.org:443/media?k=2#p"));
        assertEquals("http://localhost:8080/",WebSession.origin("http://localhost:8080/x"));
        for(String bad:new String[]{"javascript:alert(1)","file:///sdcard/movie","data:text/html,x","https://a:pass@example.org/x","intent://x","https://x/\\y"}){
            assertEquals("",WebSession.origin(bad));
            assertEquals("",Browser.normalize(bad));
        }
        assertEquals("https://example.org/",Browser.normalize("example.org/"));
        WebSession session=new WebSession("https://example.org/p","Test",url->null);
        assertFalse(session.matches("http://example.org/"));
        assertFalse(session.matches("https://example.org:8443/"));
        assertFalse(session.matches("https://example.org.other.test/"));
        assertTrue(session.matches("https://EXAMPLE.org:443/path?time=1"));
    }
    @Test public void imagesDoNotBecomeVideoCandidates(){
        MediaFinder finder=new MediaFinder("https://example.org/feed");
        finder.image("https://example.org/photo.jpeg");
        finder.image("https://example.org/thumb");
        finder.image("https://example.org/stale.m3u8");
        finder.image("https://example.org/movie.mp4");
        MediaPage before=finder.copy();
        assertTrue(before.videos.isEmpty());assertEquals(2,before.images.size());
        finder.failed("https://example.org/thumb");
        finder.image("https://example.org/thumb");
        assertEquals(1,finder.copy().images.size());
        assertEquals(2,before.images.size());
    }
    @Test public void queueNeverStoresCookies()throws Exception{
        Item job=new Item();job.url="https://example.org/file";job.pageOrigin=WebSession.origin("https://example.org/path?query=1");
        job.limit=1;
        assertFalse(job.json().toString().contains("query"));
        assertTrue(new Item(job.json()).streaming());
        job.cloud=true;assertFalse(new Item(job.json()).streaming());
        assertFalse(new Item(job.json().put("cloud",false).put("pageOrigin","")).streaming());
    }
    static final class Watch implements BrowserFile.Watch{
        int checks,limit=3;long downloaded;
        String filename;
        public void headers(String name,long size,String validator,boolean ranges){filename=name;}
        public boolean cancelled(){return ++checks>limit;}
        public void progress(int n,int total,long bytes,long rate){downloaded=bytes;}
    }
    @Test public void resumeAndRefuseChanged()throws Exception{
        String base=System.getenv("FLOW_FIXTURE");
        Assume.assumeNotNull(base);
        AtomicInteger lookups=new AtomicInteger();
        WebSession session=new WebSession(base,"Test",url->{lookups.incrementAndGet();return null;});
        String link=base+"/small-id";
        File dir=temp.newFolder();
        Watch watch=new Watch();
        assertThrows(InterruptedIOException.class,()->BrowserFile.download(dir,link,"",watch,session));
        byte[] initial=Files.readAllBytes(new File(dir,"payload").toPath());
        assertTrue(initial.length>0&&initial.length<524288);
        watch.limit=Integer.MAX_VALUE;
        assertThrows(Playlist.Changed.class,()->BrowserFile.download(dir,base+"/changed","",watch,session));
        assertThrows(Playlist.Changed.class,()->BrowserFile.download(dir,base+"/plain-named","",watch,session));
        assertArrayEquals(initial,Files.readAllBytes(new File(dir,"payload").toPath()));
        BrowserFile.download(dir,link,"",watch,session);
        assertEquals(524288,watch.downloaded);
        try(MediaHttp res=MediaHttp.open(base,link,"")){
            assertArrayEquals(res.read(524288),Files.readAllBytes(new File(dir,"payload").toPath()));
        }
        assertEquals(4,lookups.get());
    }
    @Test public void cookiesOnlyOnMatchingHlsHops()throws Exception{
        String base=System.getenv("FLOW_FIXTURE");
        Assume.assumeNotNull(base);
        AtomicInteger count=new AtomicInteger();
        WebSession session=new WebSession(base,"Test",url->{count.incrementAndGet();return null;});
        assertFalse(Playlist.download(temp.newFolder(),base+"/vod.m3u8","",new MediaTest.Stop(),session));
        assertEquals(3,count.get());
        WebSession other=new WebSession("https://example.org/","Test",url->{fail("unexpected lookup");return null;});
        assertFalse(Playlist.download(temp.newFolder(),base+"/vod.m3u8","",new MediaTest.Stop(),other));
    }
}
