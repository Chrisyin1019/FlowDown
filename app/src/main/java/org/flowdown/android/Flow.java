// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import android.app.Application;
import android.content.*;
import android.net.*;
import android.os.*;
import android.widget.Toast;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import static org.flowdown.android.Item.State.*;

public final class Flow extends Application {
    final ScheduledExecutorService loop=Executors.newSingleThreadScheduledExecutor();
    final ExecutorService io=Executors.newFixedThreadPool(5);
    final Handler main=new Handler(Looper.getMainLooper());
    private final ArrayList<Item> items=new ArrayList<>();
    volatile List<Item> snapshot=Collections.emptyList();
    volatile JSONObject settings=new JSONObject();
    volatile boolean visible, loaded, unavailable;
    volatile TransferService service;
    BuildMoment buildMoment;
    private Vault vault;
    private File roots;
    private boolean nativeOpen, peer, dirty;
    private long lastSave, lastPoll, lastUi;
    private ConnectivityManager connectivity;

    @Override public void onCreate(){
        super.onCreate();
        connectivity=getSystemService(ConnectivityManager.class);
        loop.execute(()->{
            try {
                try(InputStream in=getAssets().open("native-build.properties")){
                    buildMoment=BuildMoment.read(in);
                }catch(IOException | IllegalArgumentException ignored){/* Ordinary builds have no receipt. */}
                File[] oldCaptures=getCacheDir().listFiles(f->f.getName().matches("player-[0-9a-f]{32}"));
                if(oldCaptures!=null)for(File old:oldCaptures)Files.erase(old);
                vault=new Vault(this);
                settings=new JSONObject(vault.read("config","{}"));
                JSONArray array=new JSONArray(vault.read("queue","[]"));
                for(int n=0;n<array.length();n++)items.add(new Item(array.getJSONObject(n),ConnectionPlan.defaults(settings).limit));
                publish(); loaded=true;
            } catch(Exception e){
                unavailable=true; toast("無法解密本機資料，已停止寫入");
            }
            cycle();
        });
    }
    void toast(String msg){ main.post(()->Toast.makeText(this,msg,Toast.LENGTH_LONG).show()); }
    private boolean online(){
        Network network=connectivity.getActiveNetwork();
        NetworkCapabilities caps=connectivity.getNetworkCapabilities(network);
        return caps!=null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }
    private void publish(){
        List<Item> list=new ArrayList<>();
        for(Item item:items)list.add(item.copy());
        snapshot=list;
    }
    private boolean save(){
        if(!loaded)return false;
        try{
            JSONArray data=new JSONArray();
            for(Item item:items)data.put(item.json());
            vault.write("queue",data.toString());
            lastSave=SystemClock.elapsedRealtime(); dirty=false;
            return true;
        }catch(Exception e){toast("無法儲存任務，請檢查可用空間");return false;}
        finally {publish();}
    }
    void configure(JSONObject config){
        loop.execute(()->{
            if(!loaded)return;
            try{vault.write("config",config.toString());settings=config;toast("已儲存設定");}
            catch(Exception e){toast("設定儲存失敗");}
        });
    }
    void start(){
        try {startForegroundService(new Intent(this,TransferService.class));}
        catch(RuntimeException e){toast("請回到前景再繼續下載");}
    }
    void add(List<Item> batch){
        loop.execute(()->{
            if(!loaded)return;
            for(Item i:batch)i.looseResume=i.rangeVideo() && settings.optBoolean("looseVideoResume",false);
            items.addAll(0,batch);
            if(!save()){items.removeAll(batch);publish();return;}
            main.post(this::start);
        });
    }
    void setPlan(String id,ConnectionPlan plan){
        loop.execute(()->{
            for(Item i:items)if(i.id.equals(id)&&i.canSetPlan()){
                ConnectionPlan old=i.plan();
                plan.apply(i);
                if(save())toast("已更新這筆任務的連線設定");
                else {old.apply(i);publish();}
                return;
            }
            toast("請先暫停這筆下載");
        });
    }
    void replace(String id,String url){
        loop.execute(()->{
            for(Item i:items)if(i.id.equals(id)&&i.http()&&!i.streaming()&&!i.work()&&i.state!=DONE){
                i.url=url;
                act(id,"resume");
            }
        });
    }
    private void removeFiles(Item i){
        if(!i.canDeleteFiles()){toast("無法確認檔案，已保留紀錄");return;}
        i.busy=true;publish();
        io.execute(()->{
            List<String> failed=new ArrayList<>();
            for(String path:i.outputs)if(!Files.deleteOutput(this,path,i.expected(path)))failed.add(path);
            loop.execute(()->{
                i.busy=false;
                if(failed.isEmpty()){
                    items.remove(i);discard(i);
                    if(save())toast("已刪除檔案並移除紀錄");
                }else{
                    i.outputs=Collections.unmodifiableList(failed);i.uri=failed.get(0);
                    save();
                    toast("有 "+failed.size()+" 個檔案已變更或無法刪除，已保留紀錄");
                }
            });
        });
    }
    void act(String id,String action){
        loop.execute(()->{
            boolean run=false;
            for(Item i:new ArrayList<>(items)){
                if(id==null && i.cloud && !(action.equals("pause") && Remote.canPauseLocally(i)))continue;
                if(id!=null && !id.equals(i.id))continue;
                if(i.state==SAVING||i.stopping)continue;
                if(i.cloud && i.submitted && (action.equals("pause")||action.equals("resume")&&i.state==PAUSED)){
                    if(!i.busy)remote(i,action.equals("pause")?"pause":"unpause");
                    continue;
                }
                switch(action){
                    case "removeFiles":
                        if(id!=null)removeFiles(i);
                        return;
                    case "remove":
                    case "cancel":
                        if(id==null || !i.canRemove(action.equals("cancel"))){
                            toast("任務狀態已變更，請重新選擇");continue;
                        }
                        if(i.gids!=null || i.streaming() && i.busy){halt(i,PAUSED);i.reason="正在移除";}
                        else {items.remove(i); discard(i);}
                        break;
                    case "pause":
                        if(i.runnable() && (!i.busy || !i.cloud))halt(i,PAUSED);
                        break;
                    case "restart":
                        if(i.state!=RESTART && i.state!=ERROR)continue;
                        Files.erase(Files.dir(this,i));
                        if(Files.dir(this,i).exists()){toast("無法清除暫存檔");continue;}
                        i.submitted=false; i.remoteId=Item.key();i.clear();run=true;
                        break;
                    case "fetch":
                        if(!i.cloud || i.state!=READY)continue;
                        i.cloud=false;i.url=i.base+i.remoteId+".bin";i.clear();run=true;
                        break;
                    case "looseResume":
                    case "resume":
                        if(i.state!=PAUSED && i.state!=ERROR && i.state!=RESTART)continue;
                        if(action.equals("looseResume")){
                            if(id==null||!i.canRelax())continue;
                            i.looseResume=true;
                        }
                        i.attempts=0;i.next=0;i.set(QUEUED,"");run=true;break;
                }
            }
            save();
            if(run) main.post(this::start);
        });
    }
    private void discard(Item i){
        i.generation++;
        Files.erase(Files.dir(this,i));Files.meta(this,i).delete();
    }
    private void halt(Item i,Item.State state){
        i.generation++;
        if(i.streaming() && i.busy)i.stopping=true;
        else i.busy=false;
        if(i.gids!=null && !i.stopping){
            i.stopping=true; for(long g:i.gids)Engine.halt(g);
        }
        i.set(state,"");dirty=true;
    }
    private void fail(Item i,int error){
        if(error==8 || error==10 || error==13){
            i.set(RESTART,"無法安全續傳，請決定是否從頭下載");
        }else{
            int delay=Engine.delay(error,i.attempts++);
            if(delay>0){
                i.next=SystemClock.elapsedRealtime()+delay*1000L;
                i.set(WAITING,"連線中斷，"+delay+" 秒後重試");
            }else{
                String reason=switch(error){
                    case 2 -> "連線逾時";
                    case 3 -> "找不到檔案";
                    case 9 -> "儲存空間不足";
                    case 19 -> "找不到主機，請檢查網路";
                    case 24 -> "驗證失敗，請檢查登入資料";
                    case 32 -> "來源檔案不完整或校驗失敗";
                    default -> i.proxy?"連線失敗，請檢查 Proxy（"+error+"）":"下載失敗（aria2 "+error+"）";
                };
                i.set(ERROR,reason);
            }
        }
        dirty=true;
    }
    private ConnectionPlan networkPlan(Item i){
        ConnectionPlan plan=i.plan();
        if(!plan.automatic)return plan;
        NetworkCapabilities caps=connectivity.getNetworkCapabilities(connectivity.getActiveNetwork());
        boolean metered=caps==null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
        return plan.network(metered,caps==null?0:caps.getLinkDownstreamBandwidthKbps(),i.attempts);
    }
    private void prepare(Item i){
        if(i.staged){export(i);return;}
        String proxy=i.proxy?settings.optString("proxy"):"";
        if(i.proxy && proxy.isEmpty()){i.set(ERROR,"請先設定 Proxy");dirty=true;return;}
        if(i.streaming()){stream(i,proxy);return;}
        if(!i.http()){launch(i,networkPlan(i).unprobed(),proxy);return;}
        i.set(PROBING,"");i.busy=true;
        int token=++i.generation;
        String link=i.url,tag=i.tag;
        long known=i.total;
        io.execute(()->{
            try{
                Links.Probe p=Links.probe(link,proxy,known,tag);
                loop.execute(()->{
                    if(token!=i.generation)return;
                    i.busy=false;
                    File dir=Files.dir(this,i);
                    boolean partial=new File(dir,"payload").length()>0;
                    boolean control=new File(dir,"payload.aria2").isFile();
                    int flags=(p.ranges?1:0)|(partial?2:0)|(p.same(i.total,i.tag)?4:0)|(control?8:0);
                    long remaining=p.total<=0?0:p.total-(partial?Math.max(0,i.done):0);
                    int count=Engine.plan(networkPlan(i).file(remaining),p.total,flags);
                    if(count<0){
                        i.ranged=p.ranges; i.set(RESTART,switch(count){
                            case -1 -> "來源未接受 Range 請求";
                            case -2 -> "檔案已變更或缺少版本資訊";
                            default -> "缺少分段紀錄，無法確定缺口";
                        });dirty=true;return;
                    }
                    if(i.autoName && !partial && !p.name.isEmpty()){
                        i.name=p.name;i.autoName=false;
                    }
                    i.tag=p.validator;i.total=Math.max(0,p.total);i.ranged=p.ranges;
                    if(!save()){i.set(ERROR,"無法保存續傳資料");return;}
                    launch(i,count,proxy);
                });
            }catch(Exception e){loop.execute(()->{
                if(token!=i.generation)return;
                i.busy=false;
                if(e instanceof Links.Status s && s.code==416)i.set(RESTART,"來源拒絕續傳或回傳錯誤範圍");
                else if(e instanceof Links.Status s && s.code<500)i.set(ERROR,"來源回應 HTTP "+s.code);
                else if(e instanceof javax.net.ssl.SSLException)i.set(ERROR,"無法驗證 HTTPS 憑證");
                else fail(i,2);
                dirty=true;
            });}
        });
    }
    WebSession session(String origin){
        return origin.isEmpty()?null:new WebSession(origin,android.webkit.WebSettings.getDefaultUserAgent(this),
            target->android.webkit.CookieManager.getInstance().getCookie(target));
    }
    private void stream(Item i,String proxy){
        ConnectionPlan plan=networkPlan(i);
        int token=++i.generation;
        i.busy=true;i.set(PROBING,"");dirty=true;
        io.execute(()->{
            try{
                WebSession session=i.cover?null:session(i.pageOrigin);
                BrowserFile.Watch watch=new BrowserFile.Watch(){
                    private volatile int active=1;
                    public ConnectionPlan plan(){return plan;}
                    public void connections(int n){active=n;}
                    public void headers(String name,long total,String tag,boolean ranges){
                        loop.execute(()->{
                            if(cancelled())return;
                            if(i.autoName&&!name.isEmpty()){i.name=name;i.autoName=false;}
                            i.total=total;i.tag=tag;i.ranged=ranges;dirty=true;
                        });
                    }
                    public boolean cancelled(){return i.generation!=token;}
                    public void progress(int done,int count,long bytes,long rate){
                        int connections=active;
                        loop.execute(()->{
                            if(cancelled())return;
                            i.set(ACTIVE,"");i.segment=done;i.segments=count;i.count=connections;i.done=bytes;
                            if(rate>0)i.speed=rate;
                            long now=SystemClock.elapsedRealtime();
                            if(now-lastSave>=2000)dirty=true;
                            if(now-lastUi>=300){publish();lastUi=now;}
                        });
                    }
                };
                File dir=Files.dir(this,i);
                Playlist initial=null;
                if(!i.hls){
                    try{BrowserFile.download(dir,i.url,proxy,watch,session,i.video,i.rangeVideo()&&i.looseResume);}
                    catch(BrowserFile.Manifest found){
                        initial=found.playlist;
                        loop.submit(()->{
                            if(!watch.cancelled()){i.hls=true;i.looseResume=false;i.autoName=false;i.name=Links.name(i.url);dirty=true;}
                        }).get();
                    }
                }
                boolean mp4=i.hls && Playlist.download(dir,i.url,proxy,watch,session,initial);
                loop.execute(()->{
                    if(finishStream(i,token,true))return;
                    i.total=i.done;i.staged=true;
                    if(i.hls)i.name=Links.clean(i.name.replaceFirst("(?i)\\.(ts|mp4|m3u8)$","")+(mp4?".mp4":".ts"));
                    export(i);
                });
            }catch(Exception error){
                loop.execute(()->{
                    if(finishStream(i,token,false))return;
                    if(error instanceof Playlist.Changed){
                        i.set(RESTART,i.hls?"影片清單已變更，無法安全續傳":
                            error.getMessage()!=null?error.getMessage():i.looseResume?"影片範圍或長度不符，已保留進度":"來源已變更或不支援安全續傳");
                    }
                    else if(error instanceof MediaHttp.Problem)i.set(ERROR,error.getMessage());
                    else fail(i,2);
                });
            }
        });
    }
    private boolean finishStream(Item i,int token,boolean complete){
        if(!complete || i.generation!=token){
            File dir=Files.dir(this,i);
            if(i.hls)Playlist.restoreProgress(dir,i);
            else i.done=BrowserFile.savedBytes(dir);
        }
        i.busy=false;i.stopping=false;dirty=true;
        if(i.generation==token)return false;
        if(i.reason.equals("正在移除")){items.remove(i);discard(i);}
        return true;
    }
    private boolean requiresDht(Item i){
        return i.mode==2 || (i.mode==1 && !i.url.contains("&tr="));
    }
    private void launch(Item i,int count,String proxy){
        try{
            if(roots==null)roots=Files.roots(this);
            if(!nativeOpen){
                peer=items.stream().anyMatch(t->!t.cloud&&requiresDht(t)&&t.runnable());
                nativeOpen=Engine.open(roots.getAbsolutePath(),peer,Links.USER_AGENT);
            }
            if(!nativeOpen)throw new IOException();
            if(!peer && requiresDht(i)){i.set(QUEUED,"等待目前連線完成");return;}
            File dir=Files.dir(this,i);
            if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException();
            String source=i.mode>1?Files.meta(this,i).getAbsolutePath():i.url;
            i.gids=Engine.add(source,dir.getAbsolutePath(),count,proxy,i.tag,i.pin,i.mode,i.ranged);
            if(i.gids==null)throw new IOException();
            i.set(ACTIVE,"");
        }catch(Exception e){i.set(ERROR,"無法啟動下載，請確認來源與儲存空間");}
        dirty=true;
    }
    private void poll(Item i){
        long done=0,total=0,speed=0;
        int connections=0,error=0,map=0;
        boolean complete=true;
        ArrayList<Long> ids=new ArrayList<>();
        for(long g:i.gids){
            long[] v=Engine.read(g);
            if(v==null){error=1;continue;}
            if(v.length>7){
                for(int x=7;x<v.length;x++){ids.add(v[x]); if(i.stopping)Engine.halt(v[x]);}
                complete=false;continue;
            }
            ids.add(g);
            if(v[0]!=3)complete=false;
            if(v[0]>=4)error=(int)Math.max(1,v[5]);
            done+=v[1];total+=v[2];speed+=v[3];connections+=v[4];map=(int)v[6];
        }
        if(i.stopping){
            boolean idle=true;
            for(long g:ids){long[] v=Engine.read(g);if(v!=null && v[0]<3)idle=false;}
            if(!idle){i.gids=ids.stream().mapToLong(Long::longValue).toArray();return;}
            i.gids=null;i.stopping=false;
            if(i.reason.equals("正在移除")){items.remove(i);discard(i);}
            dirty=true;return;
        }
        if(error!=0){
            for(long g:ids)Engine.halt(g);
            i.gids=null;fail(i,error);return;
        }
        i.gids=ids.stream().mapToLong(Long::longValue).toArray();
        if(total>0 && i.http() && i.total>0 && total!=i.total){
            halt(i,RESTART);i.reason="來源大小已變更";return;
        }
        if(total>0)i.total=total;
        i.done=done;i.speed=speed;i.count=connections;i.map=ids.size()==1?map:0;
        if(complete){
            i.gids=null;
            if(i.mode==0 && i.total>0 && new File(Files.dir(this,i),"payload").length()!=i.total){
                i.set(RESTART,"檔案長度不符");dirty=true;return;
            }
            i.staged=true;export(i);
        }
    }
    private void export(Item i){
        i.set(SAVING,"");
        if(!save()){i.set(ERROR,"無法儲存進度");return;}
        io.execute(()->{
            try{
                Files.Export result=Files.export(this,i);
                loop.execute(()->{
                    i.outputs=result.outputs;i.outputInfo=result.info;i.uri=i.outputs.get(0);i.name=result.name;i.staged=false;i.set(DONE,""); i.url=i.pin=i.tag=i.base=i.rpc=i.pageOrigin="";
                    if(save())discard(i);
                });
            }catch(MediaHttp.Problem e){
                loop.execute(()->{i.staged=false;i.set(RESTART,e.getMessage());save();});
            }catch(Exception e){
                loop.execute(()->{i.set(ERROR,"無法寫入下載資料夾，請騰出空間再試");save();});
            }
        });
    }
    private void remote(Item i,String action){
        JSONObject config=settings;
        if(!i.rpc.equals(config.optString("rpc")) || !i.base.equals(config.optString("base"))){
            i.set(ERROR,"請還原這筆任務使用的代抓站設定");dirty=true;return;
        }
        i.busy=true;
        Item job=i.copy();
        io.execute(()->{
            try{
                Remote r=new Remote(job.rpc,config.optString("secret"));
                JSONObject data=r.sync(job,action);
                loop.execute(()->{
                    i.busy=false;i.submitted=true;i.attempts=0;i.next=SystemClock.elapsedRealtime()+3500;
                    i.done=data.optLong("completedLength");i.total=data.optLong("totalLength");
                    i.speed=data.optLong("downloadSpeed");i.count=data.optInt("connections");
                    switch(data.optString("status")){
                        case "complete" -> i.set(READY,"");
                        case "error","removed" -> i.set(RESTART,"代抓未完成（"+data.optInt("errorCode")+"）");
                        case "paused" -> i.set(PAUSED,"");
                        default -> i.set(REMOTE,"");
                    }
                    dirty=true;
                });
            }catch(Exception e){
                loop.execute(()->{
                    i.busy=false;i.submitted=job.submitted;
                    Remote.syncFailed(i,action,e,online(),SystemClock.elapsedRealtime());
                    dirty=true;
                });
            }
        });
    }
    void timeout(){
        loop.execute(()->{for(Item i:items)if(i.runnable()&&!i.cloud)halt(i,PAUSED);save();});
    }
    private void cycle(){
        long wait=400;
        try {
            if(!loaded)return;
            long now=SystemClock.elapsedRealtime();
            if(nativeOpen){
                if(!Engine.tick()){
                    for(Item i:items)if(i.gids!=null){i.gids=null;i.stopping=false;fail(i,2);}
                    Engine.close();nativeOpen=false;
                }
                if(now-lastPoll>=250){
                    for(Item i:new ArrayList<>(items))if(i.gids!=null)poll(i);
                    lastPoll=now;
                }
                if(items.stream().noneMatch(i->i.gids!=null)){Engine.close();nativeOpen=false;}
            }
            if(visible || service!=null){
                boolean net=online();
                int slots=settings.optInt("parallel",3);
                for(Item i:items)if(i.gids!=null||i.busy&&i.state!=DONE||i.state==SAVING)slots--;
                for(int x=items.size()-1;x>=0;x--){
                    Item i=items.get(x);
                    if(i.stopping)continue;
                    if(!net && !i.staged && i.runnable() && !i.cloud && i.state!=WAITING){halt(i,WAITING);continue;}
                    if(i.busy)continue;
                    if(i.state==REMOTE && visible && net && now>=i.next){remote(i,"");continue;}
                    if(service==null || (i.state!=QUEUED && i.state!=WAITING))continue;
                    if(!net && !i.staged){if(i.state!=WAITING){i.set(WAITING,"");dirty=true;}continue;}
                    if(slots<=0 || now<i.next)continue;
                    slots--;
                    if(i.cloud)remote(i,"");else prepare(i);
                }
            }
            if(dirty || (nativeOpen && now-lastSave>=2000))save();
            else if(nativeOpen && now-lastUi>=350){publish();lastUi=now;}
            wait=nativeOpen?1:400;
        }catch(Exception e){toast("下載引擎暫時無法使用");}
        finally {loop.schedule(this::cycle,wait,TimeUnit.MILLISECONDS);}
    }
}

