// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.StandardCopyOption;
import java.security.*;
import java.util.*;
import java.util.regex.*;
import static org.flowdown.android.MediaHttp.Problem;

/** Finite, muxed, clear HLS only. A checkpoint is published after the file data is durable. */
final class Playlist {
    static final class Variant {
        String url,label;
        long bandwidth;
    }
    final List<Variant> variants=new ArrayList<>();
    final List<String> parts=new ArrayList<>();
    boolean mp4;
    byte[] identity;
    private static final Pattern MAP=Pattern.compile("(?:^|,)URI=\"([^\"]+)\"");
    private static final Pattern RES=Pattern.compile("(?:^|,)RESOLUTION=(\\d+x\\d+)");
    private static final Pattern RATE=Pattern.compile("(?:^|,)BANDWIDTH=(\\d{1,12})(?:,|$)");
    private static String resolve(String base,String path)throws Problem{
        String link=MediaHttp.resolve(base,path);
        if(link.isEmpty())throw new Problem("影片分段網址無效");
        return link;
    }
    static Playlist parse(String base,byte[] raw)throws IOException {
        Playlist p=new Playlist();
        String text=new String(raw,StandardCharsets.UTF_8).replaceFirst("^\uFEFF","").trim();
        if(!text.startsWith("#EXTM3U"))throw new Problem("網站未提供有效的 HLS 清單");
        boolean end=false;
        Variant pending=null;
        for(String line:text.split("\\r?\\n")){
            line=line.trim();
            if(line.isEmpty())continue;
            if(line.startsWith("#EXT-X-KEY:") || line.startsWith("#EXT-X-SESSION-KEY:")){
                if(!line.equals("#EXT-X-KEY:METHOD=NONE"))throw new Problem("不支援加密或受保護的影片");
            }else if(line.startsWith("#EXT-X-BYTERANGE:")||line.startsWith("#EXT-X-GAP")||
                    line.startsWith("#EXT-X-I-FRAMES-ONLY")||line.equals("#EXT-X-DISCONTINUITY")){
                throw new Problem("不支援這種 HLS 分段格式");
            }else if(line.startsWith("#EXT-X-MAP:")){
                Matcher map=MAP.matcher(line.substring(11));
                if(!p.parts.isEmpty()||line.contains("BYTERANGE=")||!map.find())throw new Problem("不支援此影片的初始化分段");
                p.mp4=true;p.parts.add(resolve(base,map.group(1)));
            }else if(line.startsWith("#EXT-X-STREAM-INF:")){
                String attrs=line.substring(line.indexOf(':')+1);
                if(attrs.contains("AUDIO="))throw new Problem("暫不支援音訊與畫面分開的 HLS");
                pending=new Variant();
                Matcher rate=RATE.matcher(attrs),res=RES.matcher(attrs);
                pending.bandwidth=rate.find()?Long.parseLong(rate.group(1)):0;
                pending.label=res.find()?res.group(1):pending.bandwidth>0?pending.bandwidth/1000+" kbps":"影片 "+(p.variants.size()+1);
            }else if(line.equals("#EXT-X-ENDLIST"))end=true;
            else if(!line.startsWith("#")){
                String link=resolve(base,line);
                if(pending!=null){
                    pending.url=link;
                    pending.label=Links.name(base).replaceFirst("(?i)\\.m3u8$","")+" · "+pending.label;
                    p.variants.add(pending);pending=null;
                }else p.parts.add(link);
                if(p.parts.size()>20000||p.variants.size()>120)throw new Problem("影片分段數過多");
            }
        }
        if(!p.variants.isEmpty()){
            if(!p.parts.isEmpty())throw new Problem("不支援混合影片清單");
            p.variants.sort((a,b)->Long.compare(b.bandwidth,a.bandwidth));
            return p;
        }
        if(!end)throw new Problem("直播或尚未結束的影片無法整段下載");
        if(p.parts.size()<=(p.mp4?1:0))throw new Problem("影片清單沒有分段");
        try{
            MessageDigest md=MessageDigest.getInstance("SHA-256");
            md.update(base.getBytes(StandardCharsets.UTF_8));
            p.identity=md.digest(raw);
        }catch(NoSuchAlgorithmException e){throw new AssertionError(e);}
        return p;
    }
    interface Watch {
        default ConnectionPlan plan(){return new ConnectionPlan(false,1);}
        default void connections(int active){}
        boolean cancelled();
        void progress(int done,int count,long bytes,long speed);
    }
    static final class Changed extends IOException {
        Changed(){}
        Changed(String reason){super(reason);}
    }
    static boolean download(File dir,String url,String proxy,Watch watch)throws IOException{
        return download(dir,url,proxy,watch,null);
    }
    static boolean download(File dir,String url,String proxy,Watch watch,WebSession session)throws IOException{
        return download(dir,url,proxy,watch,session,null);
    }
    static boolean download(File dir,String url,String proxy,Watch watch,WebSession session,Playlist initial)throws IOException{
        String link=url;
        for(int level=0;level<4;level++){
            if(watch.cancelled())throw new InterruptedIOException();
            Playlist p;
            if(level==0&&initial!=null)p=initial;
            else try(MediaHttp c=MediaHttp.open(url,link,proxy,session,0,"")){
                p=parse(c.url,c.read(MediaHttp.PAGE_LIMIT));
            }
            if(p.variants.isEmpty()){
                p.append(dir,url,proxy,watch,session);
                return p.mp4;
            }
            link=p.variants.get(0).url;
        }
        throw new Problem("影片清單層數過多");
    }
    // In-flight bytes may include several uncommitted segments. Only this
    // checkpoint will be kept when append() opens the file again.
    static void restoreProgress(File dir,Item item){
        item.done=0;item.segment=0;
        try(DataInputStream in=new DataInputStream(new FileInputStream(new File(dir,"segments")))){
            in.readFully(new byte[32]); // SHA-256 of the playlist, verified again by append()
            int index=in.readInt();long offset=in.readLong();
            if(index>0 && (item.segments==0 || index<=item.segments)
                    && offset>0 && offset<=new File(dir,"payload").length()){
                item.segment=index;item.done=offset;
            }
        }catch(IOException missing){/* No durable segment yet. */}
    }
    private void append(File dir,String origin,String proxy,Watch watch,WebSession session)throws IOException{
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException();
        File checkpoint=new File(dir,"segments"),tmp=new File(dir,"segments.new");
        int index=0;long offset=0;
        try(RandomAccessFile data=new RandomAccessFile(new File(dir,"payload"),"rw")){
            if(checkpoint.isFile()){
                try(DataInputStream in=new DataInputStream(new FileInputStream(checkpoint))){
                    byte[] key=new byte[identity.length];in.readFully(key);
                    index=in.readInt();offset=in.readLong();
                    if(!Arrays.equals(key,identity)||index<1||index>parts.size()||offset<1||offset>data.length())throw new Changed();
                }catch(EOFException invalid){throw new Changed();}
            }
            data.setLength(offset);data.seek(offset);
            watch.progress(index,parts.size(),offset,0);
            VideoParts.download(dir,data,watch,index,parts.size(),0,(n,out,worker)->{
                try(MediaHttp c=MediaHttp.open(origin,parts.get(n),proxy,session,0,"");
                    BufferedInputStream in=new BufferedInputStream(c.connection.getInputStream())){
                    long size=c.connection.getContentLengthLong(),received=0;
                    in.mark(16);
                    byte[] head=new byte[8];new DataInputStream(in).readFully(head);in.reset();
                    String box=new String(head,4,4,StandardCharsets.US_ASCII);
                    if(mp4?!box.matches("ftyp|styp|sidx|moof|emsg|prft|free"):head[0]!=0x47)
                        throw new Problem("分段內容不是支援的 TS 或 MP4 影片");
                    byte[] buf=new byte[65536];
                    for(int len;(len=in.read(buf))!=-1;){
                        worker.check();
                        out.write(buf,0,len);received+=len;
                        worker.received(len);
                    }
                    if(size>=0&&received!=size)throw new EOFException();
                    if(!mp4&&received%188!=0)throw new Problem("TS 分段長度異常");
                }
            },next->{
                data.getFD().sync();
                try(FileOutputStream stream=new FileOutputStream(tmp);DataOutputStream out=new DataOutputStream(stream)){
                    out.write(identity);out.writeInt(next);out.writeLong(data.getFilePointer());
                    out.flush();stream.getFD().sync();
                }
                java.nio.file.Files.move(tmp.toPath(),checkpoint.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            });
        }
    }
}
