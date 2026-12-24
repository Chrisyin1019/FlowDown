// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** A bounded window of requests. Only the coordinator publishes a contiguous prefix. */
final class VideoParts {
    interface Fetch { void get(int index,OutputStream target,VideoParts parts)throws IOException; }
    interface Commit { void sync(int next)throws IOException; }
    private final Playlist.Watch watch;
    private final int segments;
    private int active,completed;
    private long bytes,sample,last=System.nanoTime();
    private volatile boolean closed;
    private VideoParts(Playlist.Watch watch,int segments,int start,long offset){
        this.watch=watch;this.segments=segments;completed=start;bytes=sample=offset;
    }
    void check()throws InterruptedIOException{
        if(closed||Thread.currentThread().isInterrupted()||watch.cancelled())throw new InterruptedIOException();
    }
    private synchronized void report(boolean force){
        long now=System.nanoTime();
        if(!force&&now-last<350000000L)return;
        long speed=now-last>150000000L?(long)((bytes-sample)*1e9/(now-last)):0;
        if(now-last>150000000L){sample=bytes;last=now;}
        watch.connections(active);
        watch.progress(segments==0?0:completed,segments,bytes,speed);
    }
    private synchronized void connection(int delta){
        active+=delta;
        if(!closed)report(true);
    }
    synchronized void received(int n)throws InterruptedIOException{
        check();bytes+=n;report(false);
    }
    private synchronized void committed(int n){completed=n;report(true);}
    private Future<File> request(ExecutorService pool,File file,int n,Fetch fetch){
        return pool.submit(()->{
            check();connection(1);
            try(OutputStream out=new BufferedOutputStream(new FileOutputStream(file),65536)){
                fetch.get(n,out,this);check();return file;
            }finally{connection(-1);}
        });
    }
    // Direct videos have a known total. HLS has only a count of segments.
    static void download(File dir,RandomAccessFile data,Playlist.Watch watch,int start,int end,
                         long total,Fetch fetch,Commit commit)throws IOException{
        if(start>=end)return;
        ConnectionPlan plan=watch.plan();
        int target=total==0?plan.playlist(end-start):plan.file(total-data.getFilePointer());
        int width=Math.min(end-start,target);
        VideoParts parts=new VideoParts(watch,total==0?end:0,start,data.getFilePointer());
        ExecutorService pool=Executors.newFixedThreadPool(width);
        Deque<Future<File>> pending=new ArrayDeque<>();
        File[] slots=new File[width];
        for(int i=0;i<width;i++)slots[i]=new File(dir,"piece-"+i);
        try{
            int next=start;
            byte[] buf=new byte[65536];
            for(int i=start;i<end;i++){
                parts.check();
                // Grow by at most one worker per committed piece. On the tail let
                // in-flight requests drain without cancelling or reusing their files.
                int wanted=width;
                if(plan.automatic){
                    int remaining=total==0?plan.playlist(end-i):plan.file(total-data.getFilePointer());
                    wanted=Math.min(width,Math.min(remaining,1+i-start));
                }
                while(next<end && pending.size()<wanted){
                    File slot=slots[(next-start)%width];
                    pending.add(parts.request(pool,slot,next++,fetch));
                }
                File part=pending.remove().get();
                parts.check();
                try(InputStream in=new FileInputStream(part)){
                    for(int n;(n=in.read(buf))!=-1;){
                        parts.check();data.write(buf,0,n);
                    }
                }
                if(!part.delete())throw new IOException();
                commit.sync(i+1);
                parts.committed(i+1);
            }
        }catch(ExecutionException ex){
            if(ex.getCause() instanceof IOException failure)throw failure;
            throw new IOException(ex.getCause());
        }catch(InterruptedException ex){
            Thread.currentThread().interrupt();throw new InterruptedIOException();
        }finally{
            parts.closed=true;
            pool.shutdownNow();
            // Do not reuse a slot on resume until all writers have closed it.
            boolean interrupted=Thread.interrupted();
            while(!pool.isTerminated()){
                try{pool.awaitTermination(1,TimeUnit.SECONDS);}
                catch(InterruptedException ex){interrupted=true;}
            }
            for(File slot:slots)if(slot.exists())slot.delete();
            if(interrupted)Thread.currentThread().interrupt();
        }
    }
}
