// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import android.media.MediaExtractor;
import android.media.MediaFormat;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

final class VideoFile {
    static boolean named(String name){
        return name.toLowerCase(Locale.ROOT).matches(".*\\.(mp4|webm|m4v|mov|mkv|avi|3gp|ogv|flv|mpeg|mpg|ts|m2ts|mts)$");
    }
    static String signature(byte[] data,int n)throws MediaHttp.Problem{
        String head=new String(data,0,Math.min(n,256),StandardCharsets.ISO_8859_1);
        String text=head.replaceFirst("^\\u00ef\\u00bb\\u00bf","").trim().toLowerCase(Locale.ROOT);
        if(text.startsWith("#extm3u"))return "m3u8";
        if(text.startsWith("<")||text.startsWith("{")||text.startsWith("["))
            throw new MediaHttp.Problem("網站傳回網頁或錯誤資料。請在瀏覽器重新播放並整理資源");
        if(n>=8 && head.substring(4,8).matches("moof|styp|sidx|mdat"))
            throw new MediaHttp.Problem("這是單一影片分段，請改選完整影片或 HLS 清單");
        if(n>=12 && head.startsWith("ftyp",4)){
            if(head.startsWith("qt  ",8))return "mov";
            if(head.startsWith("3g",8))return "3gp";
            return "mp4";
        }
        if(n>=4 && data[0]==0x1a && data[1]==0x45 && (data[2]&255)==0xdf && (data[3]&255)==0xa3)
            return head.toLowerCase(Locale.ROOT).contains("webm")?"webm":"mkv";
        if(n>376&&data[0]==0x47&&data[188]==0x47&&data[376]==0x47)return "ts";
        if(head.startsWith("RIFF")&&head.startsWith("AVI ",8))return "avi";
        if(head.startsWith("FLV"))return "flv";
        if(head.startsWith("OggS"))return "ogv";
        return "";
    }
    static String check(File file,String name)throws IOException{
        byte[] prefix=new byte[512];
        int length=(int)Math.min(prefix.length,file.length());
        try(DataInputStream in=new DataInputStream(new FileInputStream(file))){
            in.readFully(prefix,0,length);
        }
        String ext=signature(prefix,length);
        if(ext.equals("m3u8"))throw new MediaHttp.Problem("這是播放清單，請在瀏覽器選擇 HLS 來源");
        if(length<16)throw new MediaHttp.Problem("影片內容不完整，請重新播放後選取來源");
        // Verify actual video samples, not only the declared type or a plausible filename.
        boolean video=false;
        MediaExtractor extractor=new MediaExtractor();
        try{
            extractor.setDataSource(file.getAbsolutePath());
            for(int i=0;i<extractor.getTrackCount();i++){
                String mime=extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                if(mime==null||!mime.startsWith("video/"))continue;
                extractor.selectTrack(i);
                video=extractor.getSampleTrackIndex()==i && extractor.getSampleSize()>0;
                if(video)break;
                extractor.unselectTrack(i);
            }
        }catch(IOException|RuntimeException ignored){
            // Some Android builds lack extractors for these legacy containers.
        }finally{extractor.release();}
        if(!video&&!ext.matches("flv|avi|ogv"))throw new MediaHttp.Problem(
                "找不到可播放的影像軌。請回到網頁播放影片，再選「播放中」或完整的 HLS 清單");
        if(ext.isEmpty())return name;
        String lower=name.toLowerCase(Locale.ROOT);
        if(lower.endsWith("."+ext))return name;
        return Links.clean(name.replaceFirst("(?i)\\.(mp4|webm|m4v|mov|mkv|avi|3gp|ogv|flv|mpeg|mpg|ts|bin|php|html?|m3u8)$","")+"."+ext);
    }
}
