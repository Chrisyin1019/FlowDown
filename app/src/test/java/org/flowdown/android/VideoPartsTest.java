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
        public ConnectionPlan plan(){return new ConnectionPlan(false,width);}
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
    @Test public void looseResumeRecoversOldJobWithoutValidatorsOrWithRotatingTags()throws Exception{
        for(String path:new String[]{"clip-redirect","clip-rotating"}){
            File dir=temp.newFolder();
            String url=site+"/"+path;
            assertThrows(Playlist.Changed.class,()->BrowserFile.download(dir,url,"",new Watch(),session,true));
            assertEquals(262144,new File(dir,"payload").length());
            assertThrows(Playlist.Changed.class,()->BrowserFile.download(dir,url,"",new Watch(),session,true));
            Watch again=new Watch();
            BrowserFile.download(dir,url,"",again,session,true,true);
            assertEquals(4,again.peak);
            verify(dir);
        }
    }
    @Test public void looseModeCanStartAndResumeAfterAnotherDisconnect()throws Exception{
        File dir=temp.newFolder();
        String url=site+"/clip-rotating";
        Watch stop=new Watch(){
            public void progress(int n,int count,long bytes,long rate){if(bytes>6*1024*1024)pause=true;}
        };
        assertThrows(InterruptedIOException.class,()->BrowserFile.download(dir,url,"",stop,session,true,true));
        long saved=new File(dir,"payload").length();
        assertTrue(saved>262144);
        Watch again=new Watch(){
            public void progress(int n,int count,long bytes,long rate){
                assertTrue(bytes>=saved);super.progress(n,count,bytes,rate);
            }
        };
        BrowserFile.download(dir,url,"",again,session,true,true);
        verify(dir);
    }
    @Test public void looseModeRejectsDifferentBytesLengthOrOffsetWithoutTouchingProgress()throws Exception{
        File dir=temp.newFolder();
        assertThrows(Playlist.Changed.class,()->BrowserFile.download(dir,site+"/clip-redirect","",new Watch(),session,true));
        File payload=new File(dir,"payload"),mark=new File(dir,"offset");
        byte[] saved=Files.readAllBytes(payload.toPath()),metadata=Files.readAllBytes(mark.toPath());
        for(String path:new String[]{"clip-different","clip-shorter","clip-misaligned","clip-single","clip-refuse"}){
            assertThrows(path,Playlist.Changed.class,()->BrowserFile.download(dir,site+"/"+path,"",new Watch(),session,true,true));
            assertArrayEquals(saved,Files.readAllBytes(payload.toPath()));
            assertArrayEquals(metadata,Files.readAllBytes(mark.toPath()));
        }
        assertThrows(Playlist.Changed.class,()->BrowserFile.download(dir,site+"/clip-untagged","",new Watch(),session,false,true));
        // A missing or damaged checkpoint cannot be inferred from the apparent file size.
        Files.write(mark.toPath(),new byte[3]);
        assertThrows(Playlist.Changed.class,()->BrowserFile.download(dir,site+"/clip-untagged","",new Watch(),session,true,true));
        assertArrayEquals(saved,Files.readAllBytes(payload.toPath()));
    }
    @Test public void legacyJobsOptInIndividuallyAndOnlyForDirectBrowserVideos()throws Exception{
        Item item=new Item();
        item.url=site+"/clip-redirect";item.pageOrigin=WebSession.origin(site);
        item.state=Item.State.RESTART;item.video=true;
        org.json.JSONObject old=item.json();old.remove("looseResume");
        Item restored=new Item(old);
        assertTrue(restored.canRelax());assertFalse(restored.looseResume);
        restored.looseResume=true;
        assertTrue(new Item(restored.json()).looseResume);
        assertFalse(restored.canRelax());
        for(String kind:new String[]{"cover","hls","cloud"}){
            Item other=new Item(old.put(kind,true).put("looseResume",true).put("video",!kind.equals("cover")));
            assertFalse(other.canRelax());assertFalse(other.looseResume);old.remove(kind);
        }
        item.pageOrigin="";assertFalse(item.canRelax());
        item.pageOrigin=WebSession.origin(site);item.staged=true;assertFalse(item.canRelax());
    }
    @Test public void autoVideoUsesRemainingSizeNetworkAndManualCap()throws Exception{
        ConnectionPlan auto=new ConnectionPlan(true,12);
        for(ConnectionPlan policy:new ConnectionPlan[]{auto,auto.network(true,0,0),new ConnectionPlan(true,1)}){
            File dir=temp.newFolder();
            Watch watch=new Watch(){public ConnectionPlan plan(){return policy;}};
            BrowserFile.download(dir,site+"/clip-multi","",watch,session,true);
            assertEquals(policy.file(24L*1024*1024),watch.peak);
            verify(dir);
        }
        File single=temp.newFolder();
        Watch watch=new Watch(){public ConnectionPlan plan(){return auto;}};
        BrowserFile.download(single,site+"/clip-single","",watch,session,true);
        assertEquals(1,watch.peak);verify(single);
    }
    @Test public void autoPlaylistStartsSingleAndReusesSlotsInOrder()throws Exception{
        File dir=temp.newFolder();
        Watch watch=new Watch(){
            int committed;
            public ConnectionPlan plan(){return new ConnectionPlan(true,3);}
            public void connections(int active){
                super.connections(active);
                if(committed==0)assertTrue(active<=1);
            }
            public void progress(int n,int count,long bytes,long rate){committed=n;super.progress(n,count,bytes,rate);}
        };
        assertFalse(Playlist.download(dir,site+"/many.m3u8","",watch,session));
        assertEquals(3,watch.peak);
        byte[] data=Files.readAllBytes(new File(dir,"payload").toPath());
        assertEquals(24*1350*188,data.length);
        for(int i=0;i<24*1350;i++)assertEquals(i/1350,data[i*188+1]);
        assertEquals(0,dir.listFiles(f->f.getName().startsWith("piece-")).length);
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
