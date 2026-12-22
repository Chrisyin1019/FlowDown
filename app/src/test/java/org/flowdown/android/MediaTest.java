// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import org.jsoup.Jsoup;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

public class MediaTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    String base="https://example.org/page/index.html";
    private Playlist playlist(String body)throws IOException{
        return Playlist.parse(base,("#EXTM3U\n"+body).getBytes(StandardCharsets.UTF_8));
    }
    @Test public void html()throws Exception{
        MediaPage p=new MediaPage(base);
        p.parse(Jsoup.parse("<base href='../media/'><video poster='a.png'><source src='v.mp4?token=1&amp;b=4'></video>"+
                "<img data-src='a.png'><picture><source srcset='data:image/png;base64,AAA 0.5x, one.jpg 1x, two.jpg 2x'></picture>"+
                "<link rel='icon' href='favicon.png'>"+
                "<meta property='og:video' content='/stream.m3u8'><a href='/stream.m3u8#id'>link</a>"+
                "<img src='data:image/png,abc'><style>.a{background:url(../cover.jpg)}</style>"+
                "<script>let v=\"https:\\/\\/example.org\\/clip.webm\"</script>",base));
        assertEquals(4,p.images.size());assertEquals(1,p.videos.size());
        assertEquals("https://example.org/media/v.mp4?token=1&b=4",p.videos.get(0).url);
        assertEquals(MediaPage.Kind.VIDEO,p.videos.get(0).kind);
    }
    @Test public void limits()throws Exception{
        MediaPage p=new MediaPage(base);
        StringBuilder html=new StringBuilder();
        for(int i=0;i<500;i++)html.append("<img src='/"+i+".jpg'>");
        p.parse(Jsoup.parse(html.toString(),base));
        assertEquals(MediaPage.MAX,p.images.size());assertTrue(p.limited);
        for(String ref:new String[]{"file:///sdcard/a.jpg","javascript:alert(1)","http://example.org/img.png","https://user:pass@example.org/file","blob:https://example.org/test"})
            assertEquals("",MediaHttp.resolve(base,ref));
    }
    @Test public void variants()throws Exception{
        Playlist p=playlist("#EXT-X-STREAM-INF:BANDWIDTH=100000\nlo.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=900000,RESOLUTION=1280x720\nhi.m3u8");
        assertEquals(2,p.variants.size());assertTrue(p.variants.get(0).label.contains("1280x720"));
        assertEquals("https://example.org/page/hi.m3u8",p.variants.get(0).url);
        p=playlist("#EXT-X-MAP:URI=\"init.mp4\"\n#EXTINF:10,\na.m4s\n#EXT-X-ENDLIST");
        assertTrue(p.mp4);assertEquals(2,p.parts.size());
    }
    @Test public void unsupported(){
        for(String s:new String[]{"#EXT-X-KEY:METHOD=AES-128\ns.ts\n#EXT-X-ENDLIST","s.ts\n","#EXT-X-BYTERANGE:8\ns.ts\n#EXT-X-ENDLIST",
                "#EXT-X-STREAM-INF:BANDWIDTH=10,AUDIO=\"other\"\na.m3u8","file:///private.ts\n#EXT-X-ENDLIST"})
            assertThrows(MediaHttp.Problem.class,()->playlist(s));
    }
    @Test public void hlsRestore()throws Exception{
        MediaPage.Entry entry=new MediaPage.Entry(MediaPage.Kind.HLS,base,"test");
        Item i=entry.job(true,1);i.segments=5;i.segment=2;i.state=Item.State.ACTIVE;
        Item restored=new Item(i.json());
        assertTrue(restored.hls);assertTrue(restored.proxy);assertEquals(2,restored.segment);
        assertEquals(Item.State.QUEUED,restored.state);assertEquals("test.ts",restored.name);
        assertEquals(1,new Item(i.json(),8).limit);
        var legacy=i.json();legacy.remove("videoSplit");
        assertEquals(8,new Item(legacy,8).limit);
        assertEquals(1,new Item(legacy,1).limit);
    }
    static final class Stop implements Playlist.Watch{
        int count;boolean stop;
        public boolean cancelled(){return stop && count==1;}
        public void progress(int n,int total,long done,long speed){count=n;}
    }
    @Test public void streamRecovery()throws Exception{
        String root=System.getenv("FLOW_FIXTURE");
        Assume.assumeNotNull(root);
        MediaPage p=MediaPage.scan(root+"/gallery","");
        assertEquals(1,p.images.size());assertEquals(1,p.videos.size());
        String link=p.videos.get(0).url;
        File dir=temp.newFolder();
        Stop watch=new Stop();watch.stop=true;
        assertThrows(InterruptedIOException.class,()->Playlist.download(dir,link,"",watch));
        File data=new File(dir,"payload");assertEquals(188,data.length());
        try(FileOutputStream out=new FileOutputStream(data,true)){out.write(new byte[21]);}
        watch.stop=false;
        assertThrows(Playlist.Changed.class,()->Playlist.download(dir,link+"?v=2","",watch));
        assertFalse(Playlist.download(dir,link,"",watch));
        assertEquals(2,watch.count);
        byte[] result=Files.readAllBytes(data.toPath());
        assertEquals(376,result.length);assertEquals(1,result[1]);assertEquals(2,result[189]);
    }
}
