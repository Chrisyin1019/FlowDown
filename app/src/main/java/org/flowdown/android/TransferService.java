// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import android.app.*;
import android.content.*;
import android.os.*;

public final class TransferService extends Service {
    private static final String CHANNEL="active";
    private final Handler handler=new Handler(Looper.getMainLooper());
    private Flow app;
    private NotificationManager notifications;
    private int latest;
    private final Runnable update=new Runnable(){
        @Override public void run(){
            int n=0;
            long sum=0;
            for(Item i:app.snapshot) if(i.work()){n++;sum+=i.speed;}
            if(app.unavailable || (app.loaded && n==0)){
                stopSelfResult(latest);return;
            }
            notifications.notify(1,notice(n+" 筆任務　"+Ui.bytes(sum)+"/s"));
            handler.postDelayed(this,1600);
        }
    };
    private Notification notice(String message){
        PendingIntent launch=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE);
        PendingIntent pause=PendingIntent.getService(this,1,new Intent(this,TransferService.class).setAction("pause"),PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_download)
            .setContentTitle("FlowDown").setContentText(message).setContentIntent(launch)
            .setOngoing(true).setOnlyAlertOnce(true).addAction(new Notification.Action.Builder(
                null,"全部暫停",pause).build()).build();
    }
    @Override public void onCreate(){
        app=(Flow)getApplication();
        notifications=getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL,"傳輸進度",NotificationManager.IMPORTANCE_LOW));
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){
        latest=id;
        try{startForeground(1,notice("正在準備下載"));}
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

