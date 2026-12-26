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
    @Test public void completeUntaggedStreamRecoversLocallyBeforeExport()throws Exception{
        WebSession offline=new WebSession(site,"Test",url->{throw new AssertionError("Unexpected request");});
        for(String path:new String[]{"plain-video-sized","plain-video-unknown"}){
            File dir=temp.newFolder(),payload=new File(dir,"payload");
            String url=site+"/"+path;
            Watch initial=new Watch(){
                public void headers(String name,long total,String tag,boolean ranged){
                    assertEquals(path.endsWith("unknown")?0:524288,total);
                    assertEquals("",tag);assertFalse(ranged);
                }
            };
            BrowserFile.download(dir,url,"",initial,session,true);
            assertEquals(524288,BrowserFile.savedBytes(dir));
            Watch restored=new Watch();
            BrowserFile.download(dir,url,"",restored,offline,true);
            assertEquals(524288,restored.done);
            try(RandomAccessFile file=new RandomAccessFile(payload,"rw")){file.setLength(524287);}
            assertEquals(0,BrowserFile.savedBytes(dir));
            assertThrows(Playlist.Changed.class,()->BrowserFile.download(dir,url,"",restored,offline,true));
        }
    }
    @Test public void interruptedUntaggedStreamStillRequiresValidation()throws Exception{
        WebSession offline=new WebSession(site,"Test",url->{throw new AssertionError("Unexpected request");});
        for(String path:new String[]{"plain-video-sized","plain-video-unknown"}){
            File dir=temp.newFolder(),payload=new File(dir,"payload");
            String url=site+"/"+path;
            Watch stop=new Watch(){public boolean cancelled(){return payload.length()>0;}};
            assertThrows(InterruptedIOException.class,()->BrowserFile.download(dir,url,"",stop,session,true));
            long saved=payload.length();
            assertTrue(saved>0&&saved<524288);
            try(FileOutputStream extra=new FileOutputStream(payload,true)){extra.write(0);}
            assertEquals(saved,BrowserFile.savedBytes(dir));
            assertThrows(Playlist.Changed.class,()->BrowserFile.download(dir,url,"",new Watch(),offline,true));
            assertEquals(saved,BrowserFile.savedBytes(dir));
        }
    }
    @Test public void initialVideoRangeRejectionFallsBackOnceToPlainGet()throws Exception{
        for(int status:new int[]{400,405,416,501}){
            int[] requests={0};
            WebSession local=new WebSession(site,"Test",url->{requests[0]++;return null;});
            File dir=temp.newFolder();Watch watch=new Watch();
            BrowserFile.download(dir,site+"/player-status-"+status,"",watch,local,true);
            assertEquals(2,requests[0]);assertEquals(1,watch.peak);
            assertEquals(512,new File(dir,"payload").length());
        }
    }
    @Test public void noPlainGetForDeniedAccessBoundedRangesOrResume()throws Exception{
        for(int status:new int[]{401,403}){
            String url=site+"/player-status-"+status;
            assertThrows(MediaHttp.Problem.class,()->MediaHttp.open(url,url,"",session,0,"",true));
        }
        String refused=site+"/player-status-416";
        assertThrows(MediaHttp.Problem.class,()->MediaHttp.open(refused,refused,"",session,0,"",true,127));
        int[] requests={0};
        WebSession local=new WebSession(site,"Test",url->{requests[0]++;return null;});
        assertThrows(Playlist.Changed.class,()->MediaHttp.open(refused,refused,"",local,128,"",true));
        assertEquals(1,requests[0]);
    }
    @Test public void plainGetRetryCannotRegainSessionTrust()throws Exception{
        java.net.URL target=new java.net.URL(site);
        String origin=new java.net.URL(target.getProtocol(),target.getHost(),1,"/").toString();
        WebSession local=new WebSession(site,"Test",url->{throw new AssertionError("Unexpected cookie lookup");});
        try(MediaHttp result=MediaHttp.open(origin,site+"/player-status-416","",local,0,"",true)){
            assertEquals(512,result.read(512).length);
        }
    }
    @Test public void transientVideoErrorsReachTransferRetryPolicy()throws Exception{
        for(int status:new int[]{408,500,502,503,504}){
            String url=site+"/player-status-"+status;
            IOException failure=assertThrows(IOException.class,()->MediaHttp.open(url,url,"",session,0,"",true));
            assertEquals(IOException.class,failure.getClass());
            assertEquals("HTTP "+status,failure.getMessage());
        }
    }
    @Test public void transientPlaylistErrorResumesFromCommittedSegment()throws Exception{
        File dir=temp.newFolder();Watch watch=new Watch();watch.width=1;
        String url=site+"/vod.m3u8";
        WebSession busy=new WebSession(site,"Test",link->"fixture=busy");
        IOException failure=assertThrows(IOException.class,()->Playlist.download(dir,url,"",watch,busy));
        assertEquals(IOException.class,failure.getClass());
        assertEquals("HTTP 503",failure.getMessage());
        File payload=new File(dir,"payload");
        assertEquals(188,payload.length());
        assertFalse(Playlist.download(dir,url,"",watch,session));
        byte[] data=Files.readAllBytes(payload.toPath());
        assertEquals(376,data.length);assertEquals(1,data[1]);assertEquals(2,data[189]);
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
        try(FileOutputStream tail=new FileOutputStream(file,true)){tail.write(new byte[127]);}
        Item item=new Item();item.done=file.length();item.segments=24;
        Playlist.restoreProgress(dir,item);
        assertEquals(5,item.segment);assertEquals(5*1350*188,item.done);
        Watch again=new Watch();
        assertFalse(Playlist.download(dir,url,"",again,session));
        assertEquals(4,again.peak);
        byte[] result=Files.readAllBytes(file.toPath());
        assertEquals(24*1350*188,result.length);
        for(int i=0;i<24*1350;i++)assertEquals(i/1350,result[188*i+1]);
    }
}
