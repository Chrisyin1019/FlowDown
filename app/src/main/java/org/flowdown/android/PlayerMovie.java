// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import android.media.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;

/** Remux player output without decoding or re-encoding. Never export data without video samples. */
final class PlayerMovie {
    static void assemble(File dir,File out,String[] types,double seconds)throws IOException{
        MediaExtractor[] in=new MediaExtractor[types.length];
        MediaMuxer mux=null;
        try{
            boolean webm=types[0].endsWith("/webm");
            if(types.length==2)mux=new MediaMuxer(out.getPath(),webm?
                MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM:MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int[] ids=new int[types.length];
            boolean video=false,audio=false;
            for(int i=0;i<types.length;i++){
                File part=new File(dir,"track"+i);
                MediaExtractor ex=in[i]=new MediaExtractor();
                ex.setDataSource(part.getPath());
                boolean found=false;
                for(int k=0;k<ex.getTrackCount();k++){
                    MediaFormat format=ex.getTrackFormat(k);
                    String mime=format.getString(MediaFormat.KEY_MIME);
                    if(mime==null||!mime.startsWith("video/")&&!mime.startsWith("audio/"))continue;
                    if(types.length==2&&(!mime.startsWith(types[i].split("/")[0]+"/")||found||
                        types[i].endsWith("/webm")!=webm))throw new IOException();
                    video|=mime.startsWith("video/");audio|=mime.startsWith("audio/");
                    if(!found||mime.startsWith("video/")){
                        if(mux!=null)ids[i]=mux.addTrack(format);
                        ex.selectTrack(k);found=true;
                        if(mime.startsWith("video/")&&types.length==1)break;
                    }
                }
                if(!found||ex.getSampleSize()<=0)throw new IOException();
            }
            if(!video||types.length==2&&!audio)throw new IOException();
            if(mux!=null)mux.start();
            long[] first=new long[in.length],last=new long[in.length],reorder=new long[in.length];
            Arrays.fill(first,Long.MIN_VALUE);
            ByteBuffer data=ByteBuffer.allocateDirect(1024*1024);
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            for(;;){
                int i=-1;
                for(int j=0;j<in.length;j++)
                    if(in[j].getSampleTrackIndex()>=0&&(i<0||in[j].getSampleTime()<in[i].getSampleTime()))i=j;
                if(i<0)break;
                MediaExtractor ex=in[i];
                long time=ex.getSampleTime(),size=ex.getSampleSize();
                if(size<=0||size>32*1024*1024||(ex.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_ENCRYPTED)!=0)
                    throw new IOException();
                if(first[i]==Long.MIN_VALUE)first[i]=last[i]=time;
                if(time-last[i]>3_000_000L||last[i]-time>2_000_000L)throw new IOException();
                reorder[i]=Math.max(reorder[i],last[i]-time);
                last[i]=Math.max(last[i],time);
                if(mux!=null){
                    if(data.capacity()<size)data=ByteBuffer.allocateDirect((int)size);
                    data.clear();int count=ex.readSampleData(data,0);
                    if(count!=size)throw new IOException();
                    info.set(0,count,Math.max(0,time),(ex.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_SYNC)!=0?
                            MediaCodec.BUFFER_FLAG_KEY_FRAME:0);
                    mux.writeSampleData(ids[i],data,info);
                }
                ex.advance();
            }
            for(int i=0;i<in.length;i++){
                long span=last[i]-first[i];
                if(span<Math.max(0,seconds*1_000_000-650_000)||span>seconds*1_000_000+2_000_000)
                    throw new IOException();
                // The MP4 edit list can consume the presentation delay of B frames.
                // Measure it from the stream, leaving tracks without reordering unchanged.
                if(mux!=null&&!webm){
                    long end=Math.max(last[i]+1,first[i]+Math.round(seconds*1_000_000))+reorder[i];
                    info.set(0,0,end,MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                    mux.writeSampleData(ids[i],data,info);
                }
            }
            if(mux!=null)mux.stop();
            else java.nio.file.Files.move(new File(dir,"track0").toPath(),out.toPath());
        }finally{
            for(MediaExtractor ex:in)if(ex!=null)ex.release();
            if(mux!=null)mux.release();
        }
    }
}
