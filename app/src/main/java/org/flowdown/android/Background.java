// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;

final class Background {
    static boolean unrestricted(Context c){
        return c.getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(c.getPackageName());
    }
    static boolean notifications(Context c){
        NotificationManager manager=c.getSystemService(NotificationManager.class);
        NotificationChannel channel=manager.getNotificationChannel(TransferService.CHANNEL);
        return manager.areNotificationsEnabled()&&(channel==null||channel.getImportance()!=NotificationManager.IMPORTANCE_NONE);
    }
    static boolean live(Context c){
        return Build.VERSION.SDK_INT>=36&&notifications(c)&&
            c.getSystemService(NotificationManager.class).canPostPromotedNotifications();
    }
    static void settings(MainActivity a,String action){
        Intent target=new Intent(action).putExtra(Settings.EXTRA_APP_PACKAGE,a.getPackageName());
        try{a.startActivity(target);return;}catch(RuntimeException unavailable){}
        if(Build.VERSION.SDK_INT>=36&&Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS.equals(action)){
            try{a.startActivity(target.setAction(Settings.ACTION_APP_NOTIFICATION_SETTINGS));return;}
            catch(RuntimeException unavailable){}
        }
        try{a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+a.getPackageName())));}
        catch(RuntimeException unavailable){a.app.toast("請在系統設定的應用程式清單中選擇 FlowDown");}
    }
}
