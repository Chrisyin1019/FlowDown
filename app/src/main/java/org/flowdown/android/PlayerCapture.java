// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import android.net.Uri;
import android.os.*;
import android.view.WindowManager;
import android.webkit.WebView;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.webkit.*;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import org.json.*;
import java.io.*;
import java.util.concurrent.*;

/** One playing source, one user-initiated transfer. Only the exact sending frame gets pull requests. */
final class PlayerCapture {
    private final MainActivity a;
    private final Runnable changed;
    private final Handler main=new Handler(Looper.getMainLooper());
    private static final Executor disk=Executors.newSingleThreadExecutor();
    private Source source;
    private Transfer active;
    private long seen;
    private WebView installed;
    PlayerCapture(MainActivity a,Runnable changed){this.a=a;this.changed=changed;}

    static final class Source {
        final JavaScriptReplyProxy frame;
        final String id,mode,dimensions,origin;
        final MediaPage.Entry entry;
        final double duration;
        final long area;
        boolean paused;
        Source(JavaScriptReplyProxy frame,String origin,JSONObject value)throws Exception{
            this.frame=frame;this.origin=origin;
            id=value.getString("id");mode=value.getString("mode");
            int width=value.getInt("width"),height=value.getInt("height");
            area=value.getLong("area");duration=value.optDouble("duration",0);
            paused=value.optBoolean("paused");
            if(!id.matches("[0-9]{1,12}")||!mode.matches("mse|blob|url|stream")||width<1||height<1||
                width>32768||height>32768||area<1||area>1_000_000_000L||!Double.isFinite(duration)||duration<0)
                throw new IllegalArgumentException();
            dimensions=width+"×"+height;
            boolean buffered=!mode.equals("url")&&!(mode.equals("mse")&&!value.optString("url").isEmpty());
            String link=buffered?origin:MediaHttp.resolve(origin,value.getString("url"));
            if(link.isEmpty()||(!buffered && !value.getString("url").matches("(?i)https?://.+")))throw new IllegalArgumentException();
            String title=mode.equals("stream")?"TikTok 影片":buffered?"播放器影片":Links.name(link);
            if(title.length()>62||title.equals("download"))title="網頁影片";
            entry=new MediaPage.Entry(MediaPage.Kind.VIDEO,link,title,buffered);
        }
    }
    void install(WebView web){
        installed=web;
        if(WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER))
            WebViewCompat.addWebMessageListener(web,"FlowDownPlayer",java.util.Collections.singleton("*"),this::message);
    }
    private void message(WebView view,WebMessageCompat msg,Uri from,boolean top,JavaScriptReplyProxy proxy){
        if(installed!=view)return;
        if(msg.getType()==WebMessageCompat.TYPE_ARRAY_BUFFER){
            if(active!=null&&active.waiting&&active.started&&active.picked.frame==proxy&&
                active.picked.origin.equals(WebSession.origin(from.toString()))&&
                WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_ARRAY_BUFFER))
                active.binary(msg.getArrayBuffer());
            return;
        }
        if(msg.getType()!=WebMessageCompat.TYPE_STRING)return;
        String raw=msg.getData();
        if(raw==null||raw.length()>(active==null?10000:264000))return;
        String origin=WebSession.origin(from.toString());
        if(origin.isEmpty())return;
        try{
            JSONObject value=new JSONObject(raw);
            String op=value.getString("op");
            if(op.equals("player")){
                Source next=new Source(proxy,origin,value);
                long now=SystemClock.elapsedRealtime();
                if(source!=null&&source.frame==proxy&&source.id.equals(next.id)&&source.entry.url.equals(next.entry.url)&&
                    source.mode.equals(next.mode)&&source.dimensions.equals(next.dimensions)){
                    seen=now;
                    if(source.paused!=next.paused){source.paused=next.paused;changed.run();}
                    return;
                }
                if(source!=null && source.frame!=proxy && now-seen<2300 &&
                    (next.paused||(!source.paused&&source.area>=next.area)))return;
                if(next.paused&&source==null)return;
                source=next;seen=now;changed.run();
            }else if(op.equals("gone")){
                if(source!=null&&source.frame==proxy&&source.id.equals(value.optString("id"))){
                    source=null;changed.run();
                }
            }else if(active!=null && active.picked.frame==proxy && active.picked.origin.equals(origin) &&
                     active.token.equals(value.optString("token")) && active.waiting){
                active.receive(op,value);
            }
        }catch(Exception ignored){/* Ignore non-player and malformed page messages. */}
    }
    void decorate(MediaPage page){
        if(source==null||SystemClock.elapsedRealtime()-seen>4800)return;
        page.videos.clear();
        page.videos.add(source.entry);
        page.playing=source.entry.url;page.dimensions=source.dimensions;page.paused=source.paused;
    }
    void reset(){
        source=null;
        if(active!=null)active.stop("網頁已變更，已取消儲存");
    }
    void destroy(){installed=null;reset();}
    boolean canSave(MediaPage.Entry e){
        return source!=null&&source.entry==e&&!source.mode.equals("url");
    }
    void save(MediaPage.Entry selected,Item cover){
        if(active!=null)return;
        if(!canSave(selected)||!a.app.loaded){
            a.app.toast("播放器已切換，請重新選取");return;
        }
        if(source.duration<=0||source.duration>24*3600){
            a.app.toast("請等影片長度載入。直播無法整段儲存");return;
        }
        active=new Transfer(source,cover);active.start();
    }
    private final class Transfer {
        final Source picked;
        final Item cover;
        final String token=Item.key();
        final Item job=new Item();
        final File dir=new File(a.getCacheDir(),"player-"+job.id);
        final Runnable timeout=()->stop("播放器沒有回應，請重新播放再試");
        final Runnable more=()->send("next");
        AlertDialog dialog;
        TextView progress;
        boolean waiting,started;
        int tracks;
        long bytes,total,lastProgress;
        String[] types;
        Transfer(Source source,Item cover){picked=source;this.cover=cover;}
        void start(){
            LinearLayout form=a.box(false);
            form.addView(a.text("請保持網頁開啟並讓影片繼續播放。儲存時會檢查影片是否完整。",15,R.color.ink,false));
            a.gap(form,18);
            LinearProgressIndicator bar=new LinearProgressIndicator(a);bar.setIndeterminate(true);
            form.addView(bar,-1,-2);a.gap(form,12);
            progress=a.text("正在讀取播放器…",14,R.color.muted,false);form.addView(progress);
            dialog=a.dialog("儲存播放器影片",form,null,null);
            dialog.getButton(-2).setText("取消");dialog.setCanceledOnTouchOutside(false);
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            dialog.setOnDismissListener(d->stop(""));
            lastProgress=SystemClock.elapsedRealtime();
            send("start");
        }
        void send(String command){
            if(active!=this)return;
            try{
                waiting=true;
                main.postDelayed(timeout,12000);
                if(WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)){
                    picked.frame.postMessage(new JSONObject().put("op",command).put("token",token).put("id",picked.id)
                        .put("binary",WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_ARRAY_BUFFER)).toString());
                }else throw new IOException();
            }catch(Exception e){stop("播放器已關閉");}
        }
        void receive(String op,JSONObject v){
            waiting=false;main.removeCallbacks(timeout);
            try{
                if(op.equals("begin")&&!started){
                    JSONArray list=v.getJSONArray("tracks");
                    tracks=list.length();
                    if(tracks<1||tracks>2)throw new IOException();
                    types=new String[tracks];
                    for(int i=0;i<tracks;i++){
                        types[i]=list.getString(i);
                        if(!types[i].matches("(video|audio)/(mp4|webm|blob)"))throw new IOException();
                    }
                    total=v.optLong("size",0);
                    started=true;send("next");return;
                }
                if(op.equals("unavailable")){stop("網站未提供可讀取的影片，請確認登入狀態及下載權限");return;}
                if(!started)throw new IOException();
                if(op.equals("wait")){
                    if(SystemClock.elapsedRealtime()-lastProgress>45000){stop("播放器未提供新分段，請重新載入，優先選擇背景下載");return;}
                    progress.setText(a.getString(R.string.capture_wait,Ui.bytes(bytes),Math.max(0,v.optInt("time"))));
                    main.postDelayed(more,450);return;
                }
                if(op.equals("end")&&bytes>0&&(total==0||total==bytes)){
                    progress.setText(tracks==2?"正在合併聲音和影像…":"正在檢查影片…");
                    disk.execute(this::finish);return;
                }
                if(!op.equals("data"))throw new IOException();
                int n=v.getInt("track");String text=v.getString("data");
                if(n<0||n>=tracks||text.isEmpty()||text.length()>262144)throw new IOException();
                disk.execute(()->write(n,text,null));
            }catch(Exception e){stop("播放器資料不完整，請重新載入網頁，開始播放後立即儲存");}
        }
        void binary(byte[] packet){
            // Each packet carries the same one-transfer token and track index as the JSON fallback.
            if(packet==null||packet.length<=33||packet.length>393216+33||
                !token.equals(new String(packet,0,32,java.nio.charset.StandardCharsets.US_ASCII)))return;
            int track=packet[32]&255;
            if(track>=tracks)return;
            waiting=false;main.removeCallbacks(timeout);
            disk.execute(()->write(track,null,packet));
        }
        void write(int n,String text,byte[] packet){
            try{
                byte[] raw=packet!=null?packet:android.util.Base64.decode(text,android.util.Base64.NO_WRAP);
                int offset=packet!=null?33:0,length=raw.length-offset;
                if(length<1||length>(packet!=null?393216:196608)||(!dir.isDirectory()&&!dir.mkdirs())||
                    new StatFs(dir.getPath()).getAvailableBytes()<64L*1024*1024+bytes)throw new IOException();
                try(FileOutputStream f=new FileOutputStream(new File(dir,"track"+n),true)){f.write(raw,offset,length);}
                main.post(()->{
                    if(active!=this)return;
                    bytes+=length;lastProgress=SystemClock.elapsedRealtime();
                    progress.setText(a.getString(R.string.capture_read,Ui.bytes(bytes)+(total>0?" / "+Ui.bytes(total):"")));
                    send("next");
                });
            }catch(Exception e){main.post(()->stop("無法儲存播放器資料，請確認剩餘空間"));}
        }
        void finish(){
            try{
                File out=new File(dir,"payload");
                PlayerMovie.assemble(dir,out,types,picked.duration);
                String date=new java.text.SimpleDateFormat("yyyyMMdd-HHmmss",java.util.Locale.ROOT).format(new java.util.Date());
                job.name=VideoFile.check(out,(picked.mode.equals("stream")?"TikTok-":"影片-")+date);
                File root=Files.dir(a,job);
                if(!root.mkdirs())throw new IOException();
                File payload=new File(root,"payload");
                java.nio.file.Files.move(out.toPath(),payload.toPath());
                Files.erase(dir);
                job.video=true;job.staged=true;job.total=job.done=payload.length();job.limit=1;
                main.post(()->{
                    if(active!=this)return;
                    close();
                    if(cover==null)a.submit(job);
                    else{
                        cover.name=Links.withSuffix(job.name.replaceFirst("\\.[^.]+$","")," - 封面");
                        a.submitBatch(java.util.Arrays.asList(job,cover));
                    }
                });
            }catch(Exception e){main.post(()->stop("影片缺少完整影像或音訊。請從頭播放，避免跳轉後再儲存"));}
        }
        void close(){
            active=null;waiting=false;
            main.removeCallbacks(timeout);main.removeCallbacks(more);
            try{
                if(WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER))
                    picked.frame.postMessage("{\"op\":\"stop\",\"token\":\""+token+"\"}");
            }catch(Exception ignored){}
            dialog.setOnDismissListener(null);dialog.dismiss();
        }
        void stop(String reason){
            if(active!=this)return;
            close();disk.execute(()->{Files.erase(dir);Files.erase(Files.dir(a,job));});
            if(!reason.isEmpty())a.app.toast(reason);
        }
    }
}
