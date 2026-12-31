// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import org.json.JSONObject;
import org.json.JSONArray;
import java.util.*;

final class Item implements Cloneable {
    enum State { QUEUED, PROBING, ACTIVE, WAITING, PAUSED, RESTART, ERROR, SAVING, DONE, REMOTE, READY }
    String id=key(), url="", name="", tag="", pin="", uri="", reason="", rpc="", base="", remoteId=key();
    State state=State.QUEUED;
    List<String> outputs=Collections.emptyList();
    Map<String,OutputInfo> outputInfo=Collections.emptyMap();
    OutputInfo expected(String path){
        // Old single downloads already store the actual name and completed length.
        return mode==0 ? new OutputInfo(OutputInfo.ROOT,name,done) : outputInfo.get(path);
    }
    boolean canRemove(boolean cancel){
        if(cloud)return !cancel && !busy;
        return cancel ? state!=State.DONE && state!=State.SAVING : state==State.DONE && !busy;
    }
    boolean canDeleteFiles(){
        if(mode==0 && outputs.size()!=1)return false;
        if(mode!=0 && !outputInfo.keySet().containsAll(outputs))return false;
        if(state!=State.DONE || cloud || busy || outputs.isEmpty() || !uri.equals(outputs.get(0)))return false;
        for(String path:outputs)
            if(!path.matches("content://media/external(?:_primary)?/downloads/[1-9][0-9]*"))return false;
        return true;
    }
    boolean proxy, cloud, submitted, ranged, staged, autoName, hls, video, cover, looseResume;
    String pageOrigin="";
    boolean streaming(){return hls || !pageOrigin.isEmpty();}
    boolean rangeVideo(){return video && !hls && !cover && !cloud && mode==0 && http() && !pageOrigin.isEmpty();}
    boolean canRelax(){
        return rangeVideo() && !staged && !stopping && !looseResume &&
            (state==State.RESTART || state==State.PAUSED || state==State.ERROR);
    }
    int segment, segments;
    int limit=ConnectionPlan.DEFAULT, mode, count, map, attempts;
    boolean autoSplit;
    ConnectionPlan plan(){return new ConnectionPlan(autoSplit,limit);}
    boolean canSetPlan(){
        return !cloud && !busy && !stopping && !staged && gids==null && mode!=1 && mode!=2
            && (!streaming() || hls || video) && (state==State.PAUSED||state==State.ERROR||state==State.RESTART);
    }
    long done, total, speed, next, saved;
    transient long[] gids;
    transient boolean busy, stopping;
    transient volatile int generation;
    static String key(){ return UUID.randomUUID().toString().replace("-",""); }
    boolean http(){return url.startsWith("http:") || url.startsWith("https:");}
    boolean runnable(){return state==State.QUEUED || state==State.WAITING || state==State.PROBING || state==State.ACTIVE;}
    boolean work(){return runnable() || state==State.SAVING || gids!=null || (busy && state!=State.DONE);}
    int tab(){return state==State.DONE?2:cloud?1:0;}
    // Only fields drawn by MainActivity.Row. A new snapshot may still contain
    // newer details or action data, even if this row looks identical.
    boolean sameRow(Item other){
        return other!=null && state==other.state && done==other.done && total==other.total
            && speed==other.speed && count==other.count && busy==other.busy && stopping==other.stopping
            && segment==other.segment && segments==other.segments && hls==other.hls && video==other.video
            && mode==other.mode && proxy==other.proxy && id.equals(other.id)
            && name.equals(other.name) && Objects.equals(reason,other.reason);
    }
    Item copy(){ try{return (Item)clone();}catch(Exception e){throw new AssertionError(e);} }
    void set(State s,String message){
        state=s; reason=message;
        if(s!=State.ACTIVE && s!=State.REMOTE){speed=0;count=0;}
    }
    void clear() {
        total=done=next=speed=0;
        segment=segments=map=attempts=count=0; tag=""; ranged=staged=false;
        set(State.QUEUED,"");
    }
    JSONObject json() throws Exception {
        JSONObject exported=new JSONObject();
        for(String path:outputs)if(outputInfo.containsKey(path))exported.put(path,outputInfo.get(path).json());
        return new JSONObject().put("outputInfo",exported).put("id",id).put("url",url).put("name",name).put("tag",tag).put("pin",pin)
            .put("uri",uri).put("outputs",new JSONArray(outputs)).put("reason",reason).put("rpc",rpc).put("base",base).put("remoteId",remoteId)
            .put("state",state.name()).put("proxy",proxy).put("cloud",cloud).put("submitted",submitted)
            .put("ranged",ranged).put("staged",staged).put("autoName",autoName).put("limit",limit).put("autoSplit",autoSplit).put("mode",mode)
            .put("hls",hls).put("video",video).put("cover",cover).put("segment",segment).put("segments",segments).put("pageOrigin",pageOrigin)
            .put("videoSplit",true).put("looseResume",looseResume && rangeVideo())
            .put("done",done).put("total",total).put("map",map);
    }
    Item(){}
    Item(JSONObject o) throws Exception {this(o,1);}
    Item(JSONObject o,int defaultSplit) throws Exception {
        id=o.getString("id"); name=o.getString("name"); url=o.getString("url"); tag=o.optString("tag");
        pin=o.optString("pin"); uri=o.optString("uri"); reason=o.optString("reason");
        rpc=o.optString("rpc"); base=o.optString("base"); remoteId=o.getString("remoteId");
        state=State.valueOf(o.getString("state")); proxy=o.optBoolean("proxy"); cloud=o.optBoolean("cloud");
        submitted=o.optBoolean("submitted"); ranged=o.optBoolean("ranged"); staged=o.optBoolean("staged");
        // Older queues don't distinguish typed names from suggestions. Preserve them.
        autoName=o.optBoolean("autoName",false);
        hls=o.optBoolean("hls");segment=o.optInt("segment");segments=o.optInt("segments");
        video=o.optBoolean("video",hls);
        cover=o.optBoolean("cover")&&!video&&!hls&&!cloud;
        if(!cloud && http())pageOrigin=o.optString("pageOrigin");
        // Existing jobs retain their per-task setting until explicitly changed.
        new ConnectionPlan(o.optBoolean("autoSplit",false),o.getInt("limit")).apply(this);
        mode=o.getInt("mode"); done=o.getLong("done"); total=o.getLong("total"); map=o.optInt("map");
        JSONArray exported=o.optJSONArray("outputs");
        if(exported!=null){
            ArrayList<String> list=new ArrayList<>();
            for(int n=0;n<exported.length();n++)list.add(exported.optString(n,""));
            outputs=Collections.unmodifiableList(list);
            JSONObject info=o.optJSONObject("outputInfo");
            if(info!=null && mode!=0){
                Map<String,OutputInfo> map=new HashMap<>();
                for(String path:outputs){
                    JSONObject row=info.optJSONObject(path);
                    if(row!=null)map.put(path,new OutputInfo(row));
                }
                outputInfo=Collections.unmodifiableMap(map);
            }
        }else if(mode==0 && !uri.isEmpty()){
            // Legacy torrent and Metalink entries only saved the first URI.
            outputs=Collections.singletonList(uri);
        }
        looseResume=rangeVideo() && o.optBoolean("looseResume",false);
        // Before 1.6 these two paths always overwrote the user's split setting with one.
        if(!o.optBoolean("videoSplit")&&limit==1&&streaming()&&(hls||video)&&!staged&&state!=State.DONE)
            limit=Math.max(1,Math.min(16,defaultSplit));
        if(runnable() || state==State.SAVING) set(State.QUEUED,"等待恢復");
    }
}

