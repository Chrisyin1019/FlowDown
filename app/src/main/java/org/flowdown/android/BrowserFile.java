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
    static void download(File dir,String url,String proxy,Watch watch,WebSession session)throws IOException{
        download(dir,url,proxy,watch,session,false);
    }
    static void download(File dir,String url,String proxy,Watch watch,WebSession session,boolean video)throws IOException{
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException();
        File payload=new File(dir,"payload"),mark=new File(dir,"offset");
        long start=0,known=0;
        String old="";
        if(mark.isFile()){
            try(DataInputStream in=new DataInputStream(new FileInputStream(mark))){
                start=in.readLong();known=in.readLong();old=in.readUTF();
                if(start<0 || start>payload.length() || start>0 && (old.isEmpty() || start>=known))
                    throw new Playlist.Changed();
            }catch(EOFException damaged){throw new Playlist.Changed();}
        }else if(payload.length()>0)throw new Playlist.Changed();
        if(watch.cancelled())throw new InterruptedIOException();
        try(MediaHttp response=MediaHttp.open(url,url,proxy,session,start,old,video)){
            HttpURLConnection c=response.connection;
            if(response.type.equals("text/html")||response.type.equals("application/xhtml+xml"))
                throw new MediaHttp.Problem("網站傳回網頁，請回瀏覽器登入或重新播放");
            if(c.getContentEncoding()!=null && !"identity".equalsIgnoreCase(c.getContentEncoding()))
                throw new MediaHttp.Problem("網站使用不支援的壓縮格式");
            String tag=c.getHeaderField("ETag");
            if(tag==null || !tag.startsWith("\""))tag=c.getHeaderField("Last-Modified");
            if(tag==null || tag.length()>512 || !tag.matches("[ -~]+"))tag="";
            long length=c.getContentLengthLong(),total=Math.max(0,length);
            if(start==0&&c.getResponseCode()==206){
                String range=c.getHeaderField("Content-Range");
                Matcher m=Links.RANGE.matcher(range==null?"":range);
                if(!m.matches()||!m.group(1).equals("0")||Long.parseLong(m.group(2))!=Long.parseLong(m.group(3))-1||
                    length>=0&&length!=Long.parseLong(m.group(3)))throw new MediaHttp.Problem("網站只提供部分影片，無法儲存完整檔案");
                total=Long.parseLong(m.group(3));
            }
            if(start>0){
                String range=c.getHeaderField("Content-Range");
                Matcher m=Links.RANGE.matcher(range==null?"":range);
                if(!tag.equals(old)||!m.matches()||!m.group(1).equals(""+start)||
                    !m.group(2).equals(""+(known-1))||!m.group(3).equals(""+known)||
                    length>=0 && length!=known-start)throw new Playlist.Changed();
                total=known;
            }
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
                    total,tag,start>0 || "bytes".equalsIgnoreCase(c.getHeaderField("Accept-Ranges")));
                file.setLength(start);file.seek(start);
                long offset=start,now=System.nanoTime(),last=now,sample=start,marked=now;
                watch.progress(0,0,start,0);
                byte[] buf=new byte[65536];
                try{
                    while(true){
                        if(watch.cancelled())throw new InterruptedIOException();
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
                    file.getFD().sync();
                    watch.progress(0,0,offset,0);
                }catch(IOException failure){
                    if(offset>start && offset!=total)checkpoint(dir,file,total,tag);
                    throw failure;
                }
            }
        }
    }
}
