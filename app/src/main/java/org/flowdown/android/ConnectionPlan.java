// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import org.json.JSONObject;

/** Per-file preference. Derived network limits are per attempt and never persisted. */
final class ConnectionPlan {
    static final int DEFAULT=4, MAX=16;
    final boolean automatic;
    final int limit;

    ConnectionPlan(boolean automatic,int limit){
        this.automatic=automatic;
        this.limit=Math.max(1,Math.min(MAX,limit));
    }
    static ConnectionPlan defaults(JSONObject settings){
        return preference(settings,settings.optBoolean("autoSplit",true));
    }
    static ConnectionPlan preference(JSONObject settings,boolean automatic){
        int manual=settings.optInt("split",DEFAULT);
        // Keep an old explicit low cap. Earlier releases also wrote 8 when saving unrelated queue settings.
        int value=automatic?settings.optInt("autoSplitMax",Math.min(DEFAULT,manual)):manual;
        return new ConnectionPlan(automatic,value);
    }
    void apply(Item job){
        job.limit=limit;
        job.autoSplit=automatic;
    }
    String label(){
        return (automatic?"自動 · 最多 ":"手動 · 最多 ")+limit+" 線";
    }
    ConnectionPlan network(boolean metered,int kbps,int attempts){
        if(!automatic)return this;
        int cap=metered?Math.min(limit,2):limit;
        if(kbps>0){
            if(kbps<=2000)cap=1;
            else if(kbps<=10000)cap=Math.min(cap,2);
            else if(kbps<=25000)cap=Math.min(cap,3);
        }
        // Back off on repeated transient errors. A manual resume starts a new attempt.
        if(attempts>0)cap=Math.max(1,cap>>Math.min(attempts,4));
        return new ConnectionPlan(true,cap);
    }
    int file(long remaining){
        if(!automatic)return limit;
        long mib=1024L*1024;
        if(remaining<=4*mib)return 1;
        if(remaining<=16*mib)return Math.min(limit,2);
        if(remaining<=64*mib)return Math.min(limit,3);
        return (int)Math.min(limit,4+(remaining-64*mib-1)/(64*mib));
    }
    int playlist(int remaining){
        if(!automatic)return limit;
        return Math.min(limit,1+Math.max(0,remaining-1)/4);
    }
    int unprobed(){
        return automatic?Math.min(2,limit):limit;
    }
}
