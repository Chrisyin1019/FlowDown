// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import org.junit.*;
import static org.junit.Assert.*;
import org.json.JSONObject;
import java.net.*;

public class LinksTest {
    @Test public void filename(){
        assertEquals("測試.zip", Links.name("https://example.org/x/%E6%B8%AC%E8%A9%A6.zip?id=9"));
        assertEquals("_file",Links.clean("../file"));
        assertEquals("download",Links.clean("..."));
    }
    @Test public void policies(){
        assertThrows(IllegalArgumentException.class,()->Links.endpoint("http://example.org/jsonrpc"));
        assertThrows(IllegalArgumentException.class,()->Links.endpoint("https://example.org/?secret=1"));
        assertThrows(IllegalArgumentException.class,()->Links.validate("file:///tmp/sample"));
        assertThrows(IllegalArgumentException.class,()->Links.validate("https://example.org/%0afoo"));
        assertThrows(IllegalArgumentException.class,()->Links.proxy("https://example.org:9000"));
        assertEquals(Proxy.Type.HTTP,Links.proxy("http://example.org:1234").type());
        assertEquals("magnet",Links.validate("magnet:?xt=urn:btih:"+"a".repeat(40)).getScheme());
        assertEquals("sftp",Links.validate("sftp://example.org/a").getScheme());
    }
    @Test public void disposition(){
        assertEquals("FlowDown-test.zip",DownloadName.disposition("attachment; filename=\"FlowDown-test.zip\""));
        assertEquals("測試+1.zip",DownloadName.disposition(
            "attachment; filename=old.zip; FILENAME* = UTF-8'zh-TW'%E6%B8%AC%E8%A9%A6+1.zip"));
        assertEquals("café.pdf",DownloadName.disposition("inline; filename*=ISO-8859-1''caf%E9.pdf; filename=old"));
        assertEquals("a;b_.pdf",DownloadName.disposition("attachment; foo=\"a;b\"; filename=\"a;b\\\".pdf\""));
        assertEquals("backup.zip",DownloadName.disposition("attachment; filename* = utf-8''%ff; filename=backup.zip"));
        assertEquals("backup.zip",DownloadName.disposition("attachment; filename*=utf-8''%0; filename=backup.zip"));
        assertEquals("",DownloadName.disposition("attachment; bad; filename=\"unterminated"));
        assertEquals("",DownloadName.disposition(null));
    }
    @Test public void safeName(){
        assertEquals("ok.zip",DownloadName.disposition("attachment; filename=\"C:\\Test\\ok.zip\""));
        assertEquals("ok.zip",DownloadName.disposition("attachment; filename*=utf-8''..%2f..%2fok.zip"));
        assertEquals("safe_zip.pdf",DownloadName.disposition("attachment; filename*=utf-8''safe%E2%80%AEzip.pdf"));
        assertEquals("",DownloadName.disposition("attachment; filename=../.."));
        String big=Links.clean("測試😀".repeat(1000)+".zip");
        assertTrue(big.getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=180);
        assertTrue(big.endsWith(".zip"));
        assertFalse(Character.isHighSurrogate(big.charAt(big.length()-5)));
    }
    @Test public void fallback(){
        String u="https://example.org/id?f=1";
        assertEquals("id.zip",DownloadName.suggest(u,u,null,"application/zip; test=1"));
        assertEquals("id",DownloadName.suggest(u,u,null,"application/octet-stream"));
        assertEquals("data.pdf",DownloadName.suggest(u,"https://example.org/data.pdf",null,null));
        assertEquals("data.pdf",DownloadName.suggest("https://example.org/data.pdf",u,null,null));
        assertEquals("demo.zip",DownloadName.suggest(u,u,"attachment; filename=demo","application/zip"));
        assertEquals("app.apk",DownloadName.suggest(u,u,"attachment; filename=app.apk","application/zip"));
    }
    @Test public void oldQueue() throws Exception {
        Item i=new Item();i.name="manual";i.url="https://example.org/id";
        i.autoName=true;
        JSONObject json=i.json();
        assertTrue(new Item(json).autoName);
        json.remove("autoName");
        Item old=new Item(json);
        assertFalse(old.autoName);assertEquals("manual",old.name);
    }
    @Test public void namedProbe() throws Exception {
        String url=System.getenv("FLOW_FIXTURE");
        Assume.assumeNotNull(url);
        Links.Probe p=Links.probe(url+"/small-id?f=1","",0,"");
        assertTrue(p.ranges);assertEquals("測試+1.zip",p.name);
        p=Links.probe(url+"/move","",0,"");
        assertFalse(p.ranges);assertEquals("測試+1.zip",p.name);
        assertEquals("small-mime.zip",Links.probe(url+"/small-mime","",0,"").name);
    }
    @Test public void interrupted(){
        for(Item.State state:Item.State.values()){
            Item i=new Item();i.url="https://example.org/a";i.state=state;i.done=7000;i.tag="version1";i.total=20000;
            try{
                Item j=new Item(i.json());
                assertEquals(i.id,j.id);assertEquals(7000,j.done);assertEquals(i.tag,j.tag);
                assertEquals(i.runnable()||state==Item.State.SAVING?Item.State.QUEUED:state,j.state);
            }catch(Exception ex){throw new AssertionError(ex);}
        }
    }
    @Test public void range() throws Exception {
        String url=System.getenv("FLOW_FIXTURE");
        Assume.assumeNotNull(url);
        Links.Probe p=Links.probe(url+"/file","",0,"");
        assertTrue(p.ranges);assertEquals(25165824,p.total);
        assertTrue(Links.probe(url+"/file","",p.total,p.validator).same(p.total,p.validator));
        assertFalse(Links.probe(url+"/changed","",p.total,p.validator).same(p.total,p.validator));
        assertFalse(Links.probe(url+"/plain","",p.total,p.validator).ranges);
        assertTrue(Links.probe("http://example.invalid/file",url,p.total,p.validator).ranges);
    }
    @Test public void remote() throws Exception {
        String url=System.getenv("FLOW_FIXTURE");
        String rpc=System.getenv("FLOW_RPC");
        String secret=System.getenv("FLOW_SECRET");
        Assume.assumeNotNull(url,rpc,secret);
        Remote remote=new Remote(rpc,secret);
        remote.test();
        String id=Item.key();
        try {remote.status(id);fail("unexpected GID");}
        catch(Remote.Rejected ex){assertTrue(ex.missing);}
        remote.add(id,url+"/file",4);
        JSONObject status=null;
        for(int x=0;x<50;x++){
            Thread.sleep(200);
            status=remote.status(id);
            if("complete".equals(status.getString("status")))break;
        }
        assertEquals("complete",status.getString("status"));
        assertEquals(25165824,status.getLong("completedLength"));
        assertEquals(25165824,Links.probe(url+"/"+id+".bin","",0,"").total);
    }
}

