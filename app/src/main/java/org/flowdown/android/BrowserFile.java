// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import java.io.*;
import java.net.HttpURLConnection;
import java.nio.file.StandardCopyOption;
import java.util.regex.Matcher;

/** Session-bound transfers use manual redirect handling. Never hand a Cookie header to aria2. */
final class BrowserFile {
    static final class Manifest extends IOException {
        final Playlist playlist;
        Manifest(Playlist playlist){this.playlist=playlist;}
    }
    interface Watch extends Playlist.Watch {
        void headers(String name,long total,String tag,boolean ranges);
    }

    private static final int PIECE=1024*1024;
    private static String validator(HttpURLConnection c){
        String tag=c.getHeaderField("ETag");
        if(tag==null||!tag.startsWith("\""))tag=c.getHeaderField("Last-Modified");
        return tag==null||tag.length()>512||!tag.matches("[ -~]+")?"":tag;
    }
    private record Range(long last,long total) {}
    private static Range range(HttpURLConnection c,long start,long expected)throws IOException{
        String header=c.getHeaderField("Content-Range");
        Matcher m=Links.RANGE.matcher(header==null?"":header);
        try{
            if(!m.matches()||Long.parseLong(m.group(1))!=start)throw new Playlist.Changed();
            long last=Long.parseLong(m.group(2)),total=Long.parseLong(m.group(3)),length=c.getContentLengthLong();
            if(last<start||last>=total||expected!=0&&expected!=total||length>=0&&length!=last-start+1)
                throw new Playlist.Changed();
            return new Range(last,total);
        }catch(NumberFormatException invalid){throw new Playlist.Changed();}
    }
    private static void checkPart(MediaHttp part)throws IOException{
        String encoding=part.connection.getContentEncoding();
        if(part.connection.getResponseCode()!=206 || encoding!=null&&!"identity".equalsIgnoreCase(encoding)
                ||part.type.contains("html")||part.type.contains("json")||part.type.contains("mpegurl")
                ||part.type.startsWith("image/")||part.type.startsWith("audio/")||part.type.startsWith("text/"))
            throw new Playlist.Changed("網站未傳回影片分段，已保留進度");
    }
    // A rotating URL or validator need not mean the bytes changed. Compare the join before
    // touching the saved prefix. An overlap is a sanity check, not proof of file identity.
    private static void checkJoin(File payload,long start,long known,String url,String proxy,
                                  Watch watch,WebSession session)throws IOException{
        int size=(int)Math.min(16384,start);
        byte[] local=new byte[size],remote=new byte[size];
        try(RandomAccessFile file=new RandomAccessFile(payload,"r")){
            file.seek(start-size);file.readFully(local);
        }
        int used=0;
        for(int request=0;used<size;request++){
            if(watch.cancelled())throw new InterruptedIOException();
            if(request>=32)throw new Playlist.Changed("網站回傳的範圍過短，已保留進度");
            long first=start-size+used;
            try(MediaHttp part=MediaHttp.open(url,url,proxy,session,first,"",true,start-1)){
                checkPart(part);
                Range got=range(part.connection,first,known);
                int count=(int)Math.min(size-used,got.last-first+1);
                try(DataInputStream in=new DataInputStream(part.connection.getInputStream())){
                    in.readFully(remote,used,count);
                }
                used+=count;
            }
        }
        if(!java.util.Arrays.equals(local,remote))
            throw new Playlist.Changed("接續位置的影片內容不同，已保留進度");
    }
    private static void ranges(File dir,RandomAccessFile file,String url,String destination,String proxy,
                               Watch watch,WebSession session,String tag,long total,boolean loose)throws IOException{
        long base=file.getFilePointer();
        long count=(total-base-1)/PIECE+1;
        if(count>Integer.MAX_VALUE)throw new MediaHttp.Problem("影片分段數過多");
        VideoParts.download(dir,file,watch,0,(int)count,total,(index,out,worker)->{
            long first=base+(long)index*PIECE,stop=Math.min(total,first+PIECE);
            byte[] buffer=new byte[65536];
            // Some CDNs cap even an explicit range. Advance only by bytes actually validated.
            for(int request=0;first<stop;request++){
                worker.check();
                if(request>=64)throw new MediaHttp.Problem("網站回傳的影片範圍過短");
                try(MediaHttp part=MediaHttp.open(url,url,proxy,session,first,loose?"":tag,true,stop-1)){
                    HttpURLConnection c=part.connection;
                    checkPart(part);
                    if(!loose&&(!tag.equals(validator(c))||tag.isEmpty()&&!destination.equals(part.url)))
                        throw new Playlist.Changed("影片的版本標記或下載網址已變更");
                    Range got=range(c,first,total);
                    // A CDN may enforce its own response size. Never write beyond this slot.
                    long left=Math.min(stop,got.last+1)-first;
                    try(InputStream in=c.getInputStream()){
                        while(left>0){
                            worker.check();
                            int n=in.read(buffer,0,(int)Math.min(left,buffer.length));
                            if(n<0)throw new EOFException();
                            out.write(buffer,0,n);left-=n;worker.received(n);
                        }
                    }
                    first=got.last+1;
                }
            }
        },next->checkpoint(dir,file,total,tag));
    }
    private static void checkpoint(File dir,RandomAccessFile file,long total,String validator)throws IOException{
        file.getFD().sync();
        File next=new File(dir,"offset.new");
        try(FileOutputStream out=new FileOutputStream(next);DataOutputStream data=new DataOutputStream(out)){
            data.writeLong(file.getFilePointer());data.writeLong(total);data.writeUTF(validator);
            data.flush();out.getFD().sync();
        }
        java.nio.file.Files.move(next.toPath(),new File(dir,"offset").toPath(),
            StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
    private record Offset(long start,long total,String validator) {}
    private static Offset readOffset(File dir,File payload)throws IOException{
        File mark=new File(dir,"offset");
        long length=payload.length();
        if(!mark.isFile()){
            if(length>0)throw new Playlist.Changed();
            return new Offset(0,0,"");
        }
        try(DataInputStream in=new DataInputStream(new FileInputStream(mark))){
            long start=in.readLong(),total=in.readLong();
            String tag=in.readUTF();
            if(start<0||start>length||total<0||total>0&&start>total||start>0&&start==total&&length!=total)
                throw new Playlist.Changed("暫存長度與續傳紀錄不符");
            return new Offset(start,total,tag);
        }catch(EOFException|UTFDataFormatException damaged){throw new Playlist.Changed();}
    }
    // Use only the committed prefix. Cancellation can leave a partial piece in payload.
    static long savedBytes(File dir){
        try{return readOffset(dir,new File(dir,"payload")).start;}
        catch(IOException invalid){return 0;}
    }
    static void download(File dir,String url,String proxy,Watch watch,WebSession session)throws IOException{
        download(dir,url,proxy,watch,session,false);
    }
    static void download(File dir,String url,String proxy,Watch watch,WebSession session,boolean video)throws IOException{
        download(dir,url,proxy,watch,session,video,false);
    }
    static void download(File dir,String url,String proxy,Watch watch,WebSession session,boolean video,boolean looseResume)throws IOException{
        boolean loose=video && looseResume;
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException();
        File payload=new File(dir,"payload");
        Offset saved=readOffset(dir,payload);
        long start=saved.start,known=saved.total;
        String old=saved.validator;
        if(watch.cancelled())throw new InterruptedIOException();
        if(start>0&&start==known){
            watch.progress(0,0,start,0);return;
        }
        if(start>0&&!loose&&old.isEmpty())throw new Playlist.Changed("網站沒有提供檔案版本標記");
        if(start>0&&!loose&&known==0)throw new Playlist.Changed("網站沒有提供檔案總長度");
        if(loose&&start>0){
            checkJoin(payload,start,known,url,proxy,watch,session);
            if(watch.cancelled())throw new InterruptedIOException();
        }
        try(MediaHttp response=MediaHttp.open(url,url,proxy,session,start,loose?"":old,video)){
            HttpURLConnection c=response.connection;
            if(response.type.equals("text/html")||response.type.equals("application/xhtml+xml"))
                throw new MediaHttp.Problem("網站傳回網頁，請回瀏覽器登入或重新播放");
            if(c.getContentEncoding()!=null && !"identity".equalsIgnoreCase(c.getContentEncoding()))
                throw new MediaHttp.Problem("網站使用不支援的壓縮格式");
            String tag=validator(c);
            boolean ranged=c.getResponseCode()==206;
            if(start>0&&(!ranged||!loose&&!tag.equals(old)))throw new Playlist.Changed();
            if(start>0&&video)checkPart(response);
            Range reply=ranged?range(c,start,known):null;
            long total=ranged?reply.total:Math.max(0,c.getContentLengthLong());
            boolean split=video&&ranged&&(reply.last+1<total||watch.plan().file(total-start)>1&&total-start>PIECE);
            try(BufferedInputStream in=new BufferedInputStream(c.getInputStream());RandomAccessFile file=new RandomAccessFile(payload,"rw")){
                String ext="";
                if(video&&start==0){
                    in.mark(512);
                    byte[] head=new byte[512];int used=0;
                    while(used<head.length){
                        int n=in.read(head,used,head.length-used);
                        if(n<0)break;
                        used+=n;
                    }
                    in.reset();
                    ext=VideoFile.signature(head,used);
                    if(ext.equals("m3u8")){
                        ByteArrayOutputStream body=new ByteArrayOutputStream();
                        byte[] part=new byte[8192];
                        for(int n;(n=in.read(part))!=-1;){
                            if(watch.cancelled())throw new InterruptedIOException();
                            if(body.size()+n>MediaHttp.PAGE_LIMIT)throw new MediaHttp.Problem("影片清單太大");
                            body.write(part,0,n);
                        }
                        throw new Manifest(Playlist.parse(response.url,body.toByteArray()));
                    }
                    if(response.type.startsWith("image/")||response.type.startsWith("audio/")||
                        response.type.contains("json")||response.type.startsWith("text/")&&ext.isEmpty())
                        throw new MediaHttp.Problem("來源沒有傳回影片，請重新播放並整理資源");
                }
                String name=DownloadName.suggest(url,response.url,c.getHeaderField("Content-Disposition"),
                    ext.isEmpty()?response.type:null);
                if(!ext.isEmpty()&&!name.contains("."))name=Links.clean(name+"."+ext);
                watch.headers(name,
                    total,tag,ranged || "bytes".equalsIgnoreCase(c.getHeaderField("Accept-Ranges")));
                file.setLength(start);file.seek(start);
                long offset=start,now=System.nanoTime(),last=now,sample=start,marked=now;
                watch.progress(0,0,start,0);
                byte[] buf=new byte[65536];
                if(split){
                    long end=Math.min(reply.last+1,start+256*1024);
                    try{
                        while(offset<end){
                            if(watch.cancelled())throw new InterruptedIOException();
                            int n=in.read(buf,0,(int)Math.min(end-offset,buf.length));
                            if(n<0)throw new EOFException();
                            file.write(buf,0,n);offset+=n;
                        }
                    }finally{
                        if(offset>start)checkpoint(dir,file,total,tag);
                    }
                    in.close();response.close();
                    ranges(dir,file,url,response.url,proxy,watch,session,tag,total,loose);
                    if(file.getFilePointer()!=total)throw new EOFException();
                    watch.progress(0,0,total,0);
                    return;
                }
                try{
                    while(true){
                        if((total==0||offset!=total)&&watch.cancelled())throw new InterruptedIOException();
                        int count=in.read(buf);
                        if(count<0)break;
                        if(total>0 && count>total-offset)throw new Playlist.Changed();
                        file.write(buf,0,count);offset+=count;
                        now=System.nanoTime();
                        if(now-last>400000000L){
                            watch.progress(0,0,offset,(long)((offset-sample)*1e9/(now-last)));
                            last=now;sample=offset;
                        }
                        if(now-marked>2000000000L && offset!=total){
                            checkpoint(dir,file,total,tag);marked=now;
                        }
                    }
                    if(offset==0 || total>0 && offset!=total)throw new EOFException();
                }catch(IOException failure){
                    if(offset>start && offset!=total)checkpoint(dir,file,total,tag);
                    throw failure;
                }
                // At a clean EOF the observed size is final even without Content-Length.
                checkpoint(dir,file,offset,tag);
                watch.progress(0,0,offset,0);
            }
        }
    }
}
