// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import java.util.List;
import static org.flowdown.android.Item.State.*;

/** Aggregate only simultaneous transfers with comparable units. */
record DownloadProgress(int tasks,int active,int waiting,int saving,long bytes,long total,
                        long speed,long parts,long segments,int percent){
    static DownloadProgress of(List<Item> snapshot){
        int tasks=0,active=0,waiting=0,saving=0,playlists=0;
        long bytes=0,total=0,speed=0,parts=0,segments=0;
        boolean known=true;
        for(Item item:snapshot){
            if(!item.work())continue;
            tasks++;
            if(item.state==WAITING)waiting++;
            if(item.state==SAVING)saving++;
            if(item.state!=ACTIVE||item.cloud)continue;
            active++;
            speed+=Math.max(0,item.speed);
            bytes+=Math.max(0,item.done);
            if(item.hls){
                playlists++;
                if(item.segments<=0)known=false;
                else{parts+=Math.min(item.segments,Math.max(0,item.segment));segments+=item.segments;}
            }else if(item.total<=0)known=false;
            else total+=item.total;
        }
        if(playlists>0&&playlists<active)known=false;
        long done=playlists>0?parts:bytes, size=playlists>0?segments:total;
        int percent=known&&size>0?(int)Math.min(100,Math.floor(100d*done/size)):-1;
        return new DownloadProgress(tasks,active,waiting,saving,bytes,total,speed,parts,segments,percent);
    }
}
