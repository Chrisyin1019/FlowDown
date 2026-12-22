// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import java.io.*;
import java.nio.file.Files;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class VideoPartsTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private final String site=System.getenv("FLOW_FIXTURE");
    private WebSession session;
    @Before public void setup(){
        Assume.assumeNotNull(site);session=new WebSession(site,"Test",url->null);
    }
    private static class Watch implements BrowserFile.Watch {
        int peak=1,width=4;
        long done;
        volatile boolean pause;
        public void headers(String name,long total,String tag,boolean ranged){}
        public int limit(){return width;}
        public void connections(int active){peak=Math.max(peak,active);}
        public boolean cancelled(){return pause;}
        public void progress(int n,int count,long bytes,long rate){done=bytes;}
    }
    private void verify(File dir)throws Exception{
        byte[] actual=Files.readAllBytes(new File(dir,"payload").toPath());
        assertEquals(24*1024*1024,actual.length);
        try(MediaHttp r=MediaHttp.open(site,site+"/clip-single","")){
            assertArrayEquals(r.read(actual.length),actual);
        }
        assertEquals(0,dir.listFiles(f->f.getName().startsWith("piece-")).length);
    }
    @Test public void cappedRepliesAndResume()throws Exception{
        File dir=temp.newFolder();
        Watch stop=new Watch(){
            public void progress(int n,int count,long bytes,long rate){
                super.progress(n,count,bytes,rate);if(bytes>5*1024*1024)pause=true;
            }
        };
        String url=site+"/clip-multi";
        assertThrows(InterruptedIOException.class,()->BrowserFile.download(dir,url,"",stop,session,true));
        assertTrue(stop.peak>1&&stop.peak<=4);
        assertTrue(new File(dir,"offset").isFile());
        Watch again=new Watch();BrowserFile.download(dir,url,"",again,session,true);
        assertEquals(4,again.peak);assertEquals(24*1024*1024,again.done);
        verify(dir);
    }
    @Test public void siteIgnoringRangeUsesOneStream()throws Exception{
        File dir=temp.newFolder();Watch watch=new Watch();
        BrowserFile.download(dir,site+"/clip-single","",watch,session,true);
        assertEquals(1,watch.peak);verify(dir);
    }
    @Test public void hostChoosesItsOwnRangeEnd()throws Exception{
        File dir=temp.newFolder();Watch watch=new Watch();
        BrowserFile.download(dir,site+"/clip-fixed","",watch,session,true);
        assertEquals(4,watch.peak);verify(dir);
    }
    @Test public void rejectWrongOffsetOrChangedEntity()throws Exception{
        for(String name:new String[]{"clip-wrong","clip-replaced"}){
            File dir=temp.newFolder();
            assertThrows(Playlist.Changed.class,()->BrowserFile.download(dir,site+"/"+name,"",new Watch(),session,true));
            assertEquals(256*1024,new File(dir,"payload").length());
        }
    }
    @Test public void playlistCommitsOnlyConsecutiveSegments()throws Exception{
        File dir=temp.newFolder();
        Watch stop=new Watch(){
            public void progress(int n,int count,long bytes,long rate){
                if(n==5)pause=true;
            }
        };
        String url=site+"/many.m3u8";
        assertThrows(InterruptedIOException.class,()->Playlist.download(dir,url,"",stop,session));
        File file=new File(dir,"payload");
        assertEquals(5*1350*188,file.length());
        Watch again=new Watch();
        assertFalse(Playlist.download(dir,url,"",again,session));
        assertEquals(4,again.peak);
        byte[] result=Files.readAllBytes(file.toPath());
        assertEquals(24*1350*188,result.length);
        for(int i=0;i<24*1350;i++)assertEquals(i/1350,result[188*i+1]);
    }
}
