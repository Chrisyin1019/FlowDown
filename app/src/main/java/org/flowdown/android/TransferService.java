// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import android.app.*;
import android.content.*;
import android.os.*;

public final class TransferService extends Service {
    static final String CHANNEL="active";
    private final Handler handler=new Handler(Looper.getMainLooper());
    private Flow app;
    private NotificationManager notifications;
    private int latest;
    private DownloadProgress displayed;
    private final Runnable update=new Runnable(){
        @Override public void run(){
            DownloadProgress p=DownloadProgress.of(app.snapshot);
            if(app.unavailable || (app.loaded && p.tasks()==0)){
                stopSelfResult(latest);return;
            }
            // Keep active speeds and Live Updates fresh without reposting an idle queue.
            if(p.active()>0 || !p.equals(displayed)){
                notifications.notify(1,notice(p));
                displayed=p;
            }
            handler.postDelayed(this,1600);
        }
    };
    private Notification notice(DownloadProgress p){
        PendingIntent launch=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE);
        PendingIntent pause=PendingIntent.getService(this,1,new Intent(this,TransferService.class).setAction("pause"),PendingIntent.FLAG_IMMUTABLE);
        boolean active=p.active()>0, unknown=p.percent()<0;
        String title="FlowDown",message;
        if(active){
            title="正在下載 "+p.active()+" 筆"+(unknown?"":" · "+p.percent()+"%");
            String amount=unknown?Ui.bytes(p.bytes()):p.segments()>0?p.parts()+" / "+p.segments()+" 段":
                Ui.bytes(p.bytes())+" / "+Ui.bytes(p.total());
            message=amount+" · "+Ui.bytes(p.speed())+"/s";
        }else if(p.saving()>0)message="正在儲存 "+p.saving()+" 筆檔案";
        else if(p.waiting()>0)message=p.waiting()+" 筆等待恢復";
        else message="正在準備下載";
        Notification.Builder b=new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_download)
            .setContentTitle(title).setContentText(message).setContentIntent(launch)
            .setCategory(Notification.CATEGORY_PROGRESS).setShowWhen(false)
            .setOngoing(true).setOnlyAlertOnce(true).addAction(new Notification.Action.Builder(
                null,"全部暫停",pause).build());
        if(Build.VERSION.SDK_INT>=31)b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        if(Build.VERSION.SDK_INT>=36&&active){
            Notification.ProgressStyle style=new Notification.ProgressStyle();
            if(unknown)style.setProgressIndeterminate(true);
            else style.addProgressSegment(new Notification.ProgressStyle.Segment(100)).setProgress(p.percent());
            b.setStyle(style);
            if(app.settings.optBoolean("liveUpdates",true)&&notifications.canPostPromotedNotifications()){
                // Notification.EXTRA_REQUEST_PROMOTED_ONGOING is named in the 36.1 SDK.
                Bundle request=new Bundle();
                request.putBoolean("android.requestPromotedOngoing",true);
                b.addExtras(request).setShortCriticalText(unknown?"下載中":p.percent()+"%");
            }
        }else b.setProgress(100,Math.max(p.percent(),0),unknown);
        return b.build();
    }
    @Override public void onCreate(){
        app=(Flow)getApplication();
        notifications=getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL,"傳輸進度",NotificationManager.IMPORTANCE_LOW));
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){
        latest=id;
        try{displayed=DownloadProgress.of(app.snapshot);startForeground(1,notice(displayed));}
        catch(RuntimeException e){app.toast("系統已限制背景執行，請稍後再試");stopSelf();return START_NOT_STICKY;}
        app.service=this;
        if(intent!=null && "pause".equals(intent.getAction())) app.act(null,"pause");
        handler.removeCallbacks(update);handler.postDelayed(update,700);
        return START_STICKY;
    }
    @Override public void onTimeout(int id,int type){app.timeout();stopSelf();}
    @Override public void onDestroy(){
        handler.removeCallbacks(update);
        if(app.service==this)app.service=null;
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent i){return null;}
}
