// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import java.io.*;
import java.net.HttpURLConnection;
import java.nio.file.StandardCopyOption;
import java.util.regex.Matcher;

/** Session-bound transfers use manual redirect handling. Never hand a Cookie header to aria2. */
final class BrowserFile {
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
        try(MediaHttp response=MediaHttp.open(url,url,proxy,session,start,old)){
            HttpURLConnection c=response.connection;
            if(response.type.equals("text/html")||response.type.equals("application/xhtml+xml"))
                throw new MediaHttp.Problem("網站傳回網頁，請回瀏覽器登入或重新播放");
            if(c.getContentEncoding()!=null && !"identity".equalsIgnoreCase(c.getContentEncoding()))
                throw new MediaHttp.Problem("網站使用不支援的壓縮格式");
            String tag=c.getHeaderField("ETag");
            if(tag==null || !tag.startsWith("\""))tag=c.getHeaderField("Last-Modified");
            if(tag==null || tag.length()>512 || !tag.matches("[ -~]+"))tag="";
            long length=c.getContentLengthLong(),total=Math.max(0,length);
            if(start>0){
                String range=c.getHeaderField("Content-Range");
                Matcher m=Links.RANGE.matcher(range==null?"":range);
                if(!tag.equals(old)||!m.matches()||!m.group(1).equals(""+start)||
                    !m.group(2).equals(""+(known-1))||!m.group(3).equals(""+known)||
                    length>=0 && length!=known-start)throw new Playlist.Changed();
                total=known;
            }
            watch.headers(DownloadName.suggest(url,response.url,c.getHeaderField("Content-Disposition"),response.type),
                total,tag,start>0 || "bytes".equalsIgnoreCase(c.getHeaderField("Accept-Ranges")));
            try(RandomAccessFile file=new RandomAccessFile(payload,"rw");InputStream in=c.getInputStream()){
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
