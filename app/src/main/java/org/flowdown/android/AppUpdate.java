// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.provider.MediaStore;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import java.io.*;
import java.util.Arrays;
import java.util.concurrent.Future;

final class AppUpdate {
    private final MainActivity a;
    private final Releases releases=new Releases();
    private AlertDialog dialog;
    private Future<?> task;
    private volatile boolean stopped;
    private TextView status;
    private LinearProgressIndicator progress;
    private int shown=-1;
    AppUpdate(MainActivity activity){a=activity;}
    void stop(){
        if(stopped)return;
        stopped=true;
        releases.stop();
        if(task!=null)task.cancel(true);
        if(dialog!=null)dialog.dismiss();
        if(a.updater==this)a.updater=null;
    }
    private void ui(Runnable r){
        a.runOnUiThread(()->{
            if(!stopped&&!a.isFinishing()&&!a.isDestroyed()&&a.updater==this)r.run();
        });
    }
    private void busy(String title,String label,boolean searching){
        LinearLayout f=a.box(false);
        status=a.text(label,15,R.color.ink,false);
        f.addView(status);a.gap(f,18);
        progress=new LinearProgressIndicator(a);
        progress.setIndeterminate(searching);progress.setMax(100);
        f.addView(progress,-1,-2);a.gap(f,8);
        dialog=a.dialog(title,f,null,null);
        dialog.setOnCancelListener(d->stop());
        dialog.getButton(-2).setText("取消");
        dialog.getButton(-2).setOnClickListener(v->stop());
    }
    private void result(String title,String text,String button,Runnable next){
        dialog.dismiss();
        LinearLayout f=a.box(false);
        TextView label=a.text(text,16,R.color.ink,false);
        label.setLineSpacing(a.d(3),1);f.addView(label);
        dialog=a.dialog(title,f,button,()->{dialog.dismiss();next.run();});
    }
    private void error(Exception error){
        String reason=error instanceof Releases.Invalid?error.getMessage():"請檢查網路連線和可用空間，稍後再試。";
        ui(()->result("無法完成更新",reason,null,null));
    }
    void check(){
        if(a.updater!=null)a.updater.stop();
        a.updater=this;
        busy("檢查更新","正在查詢 GitHub 正式版本…",true);
        task=a.app.io.submit(()->{
            try{
                ApplicationInfo info=a.getPackageManager().getApplicationInfo(a.getPackageName(),PackageManager.GET_META_DATA);
                Releases.Release r=releases.latest(info.metaData==null?null:info.metaData.getString(Releases.REPOSITORY));
                int newer=Releases.compare(r.version(),BuildConfig.VERSION_NAME);
                String message="已安裝 "+BuildConfig.VERSION_NAME+"　·　正式版 "+r.version();
                if(newer<0){ui(()->result("目前版本較新",message,null,null));return;}
                String details=message+"\nAPK　"+Ui.bytes(r.size())+(r.notes().isEmpty()?"":"\n\n"+r.notes());
                ui(()->result(newer==0?"已是最新版本":"發現新版本",details,
                    newer==0?"重新下載":"下載更新",()->download(r)));
            }catch(Exception e){error(e);}
        });
    }
    private void download(Releases.Release r){
        busy("下載 FlowDown "+r.version(),"正在連線…",false);
        task=a.app.io.submit(()->{
            File temp=null;
            try{
                temp=File.createTempFile("flow-update-",".apk",a.getCacheDir());
                releases.download(r,temp,bytes->{
                    int pct=(int)(bytes*100/r.size());
                    if(pct==shown)return;
                    shown=pct;
                    ui(()->{
                        progress.setProgressCompat(pct,true);
                        status.setText(pct==100?"正在核對簽章與版本…":pct+"%　"+Ui.bytes(bytes)+" / "+Ui.bytes(r.size()));
                    });
                });
                verify(r,temp);
                releases.check();
                Uri uri=publish(r,temp);
                ui(()->result("下載完成","FlowDown "+r.version()+" 已通過檔案與簽章驗證。\n\n儲存位置　Download/FlowDown",
                    "安裝",()->a.install(uri)));
            }catch(Exception e){error(e);}
            finally{if(temp!=null)temp.delete();}
        });
    }
    private void verify(Releases.Release release,File file)throws Exception{
        PackageManager pm=a.getPackageManager();
        PackageInfo current=pm.getPackageInfo(a.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);
        PackageInfo apk=pm.getPackageArchiveInfo(file.getAbsolutePath(),PackageManager.GET_SIGNING_CERTIFICATES);
        if(apk==null||!a.getPackageName().equals(apk.packageName)||apk.signingInfo==null||current.signingInfo==null||
                !Arrays.equals(apk.signingInfo.getApkContentsSigners(),current.signingInfo.getApkContentsSigners()))
            throw new Releases.Invalid("安裝檔與目前的應用程式簽章或套件名稱不符");
        if(!release.version().equals(apk.versionName)||apk.getLongVersionCode()<current.getLongVersionCode()||
                !apk.versionName.equals(current.versionName)&&apk.getLongVersionCode()==current.getLongVersionCode())
            throw new Releases.Invalid("安裝檔版本不符，已停止更新");
    }
    private Uri publish(Releases.Release release,File file)throws IOException{
        ContentResolver resolver=a.getContentResolver();
        ContentValues row=new ContentValues();
        row.put(MediaStore.MediaColumns.DISPLAY_NAME,"FlowDown-"+release.version()+".apk");
        row.put(MediaStore.MediaColumns.RELATIVE_PATH,"Download/FlowDown/");
        row.put(MediaStore.MediaColumns.MIME_TYPE,Files.APK);
        row.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri uri=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,row);
        if(uri==null)throw new IOException();
        boolean success=false;
        try{
            try(InputStream in=new FileInputStream(file);OutputStream out=resolver.openOutputStream(uri,"w")){
                if(out==null)throw new IOException();
                byte[] b=new byte[65536];
                for(int n;(n=in.read(b))!=-1;){releases.check();out.write(b,0,n);}
            }
            releases.check();
            row.clear();row.put(MediaStore.MediaColumns.IS_PENDING,0);
            if(resolver.update(uri,row,null,null)!=1)throw new IOException();
            success=true;return uri;
        }finally{if(!success)resolver.delete(uri,null,null);}
    }
}
