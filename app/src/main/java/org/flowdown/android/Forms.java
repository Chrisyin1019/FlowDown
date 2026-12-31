// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import android.content.*;
import android.content.ClipboardManager;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.slider.Slider;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.*;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.net.URI;
import java.util.*;
import org.json.*;

final class Forms {
    final MainActivity a;
    final Flow app;
    final JSONObject config;
    AlertDialog dlg;
    Forms(MainActivity activity){a=activity;app=a.app;config=app.settings;}
    private static final int URL=InputType.TYPE_TEXT_VARIATION_URI;
    private Slider slider(LinearLayout f,String title,int value,int max){
        a.gap(f,16);TextView label=a.text("",15,R.color.ink,true);f.addView(label);
        Slider s=new Slider(a);s.setValueFrom(1);s.setValueTo(max);s.setStepSize(1);
        s.setContentDescription(title);
        s.addOnChangeListener((v,n,t)->label.setText(a.getString(R.string.slider_count,title,(int)n)));
        s.setValue(value);label.setText(a.getString(R.string.slider_count,title,value));f.addView(s,-1,-2);return s;
    }
    private final class ConnectionControls {
        final LinearLayout box=a.box(false);
        final MaterialSwitch auto=new MaterialSwitch(a);
        final Slider slider=new Slider(a);
        final TextView title=a.text("",15,R.color.ink,true);
        final TextView hint=a.text("",14,R.color.muted,false);
        int autoMax=ConnectionPlan.preference(config,true).limit;
        int manual=ConnectionPlan.preference(config,false).limit;
        boolean remote,other;
        ConnectionControls(ConnectionPlan initial){
            if(initial.automatic)autoMax=initial.limit;else manual=initial.limit;
            auto.setText("自動偵測連線數");auto.setTextSize(16);auto.setTextColor(a.col(R.color.ink));
            auto.setSwitchPadding(a.d(8));auto.setMinHeight(a.d(48));auto.setChecked(initial.automatic);
            a.gap(box,8);box.addView(auto,-1,-2);
            box.addView(title,-1,-2);
            slider.setValueFrom(1);slider.setValueTo(ConnectionPlan.MAX);slider.setStepSize(1);
            slider.setValue(initial.limit);slider.setLabelFormatter(n->(int)n+" 線");
            box.addView(slider,-1,-2);
            hint.setLineSpacing(a.d(2),1);box.addView(hint,-1,-2);
            auto.setOnCheckedChangeListener((button,enabled)->{
                slider.setValue(enabled?autoMax:manual);refresh();
            });
            slider.addOnChangeListener((v,n,user)->{
                if(auto.isChecked())autoMax=(int)n;else manual=(int)n;
                refresh();
            });
            refresh();
        }
        ConnectionPlan plan(){return new ConnectionPlan(auto.isChecked(),(int)slider.getValue());}
        void refresh(){
            ConnectionPlan plan=plan();
            String label=plan.automatic?"每檔連線上限":"手動連線數";
            slider.setContentDescription(label);
            title.setText(a.getString(R.string.connection_count,label,plan.limit));
            hint.setText(plan.limit==1?"每個檔案只用一條連線。":
                !plan.automatic?"依指定線數下載，來源不支援分段時使用單線。":
                remote?"代抓最多 2 線，取回手機時依網路和檔案大小決定。":
                other?"自動模式最多 2 線。":
                "小檔用單線，大檔依網路和分段調整。計量網路最多 2 線。");
        }
    }
    void connections(Item job){
        LinearLayout form=a.box(false);
        ConnectionControls controls=new ConnectionControls(job.plan());
        controls.other=!job.http();controls.refresh();
        form.addView(controls.box,-1,-2);
        a.gap(form,12);form.addView(a.text("只影響這筆任務，續傳時生效。",14,R.color.muted,false));
        dlg=a.dialog("調整連線數",form,"儲存",()->{
            app.setPlan(job.id,controls.plan());dlg.dismiss();
        });
    }
    private MaterialCheckBox check(LinearLayout f,String label,boolean checked){
        MaterialCheckBox v=new MaterialCheckBox(a);v.setChecked(checked);v.setText(label);v.setTextSize(16);
        v.setMinHeight(a.d(48));f.addView(v,-1,-2);return v;
    }
    private String read(EditText field){return a.val(field);}
    private TextInputLayout wrap(EditText e){return (TextInputLayout)e.getParent().getParent();}
    private void paste(EditText field){
        TextInputLayout p=wrap(field);
        p.setEndIconMode(TextInputLayout.END_ICON_CUSTOM);p.setEndIconDrawable(R.drawable.ic_paste);
        p.setEndIconContentDescription("貼上連結");
        p.setEndIconOnClickListener(v->{
            ClipboardManager manager=a.getSystemService(ClipboardManager.class);
            ClipData data=manager.getPrimaryClip();
            if(data==null||data.getItemCount()==0){app.toast("剪貼簿沒有連結");return;}
            String url=Links.parse(data.getItemAt(0).coerceToText(a).toString());
            field.setText(url);field.setSelection(url.length());
        });
    }
    private void bad(EditText e,String message){e.setError(message);e.requestFocus();}
    void add(String link,boolean remoteTab){
        LinearLayout f=a.box(false);
        EditText url=a.input(f,"下載連結",link,URL);paste(url);
        ConnectionControls connections=new ConnectionControls(ConnectionPlan.defaults(config));
        var parse=a.button("解析媒體",R.drawable.ic_image,()->{});
        parse.setBackgroundTintList(ColorStateList.valueOf(a.col(R.color.sky)));
        parse.setTextColor(a.col(R.color.deep));parse.setIconTint(ColorStateList.valueOf(a.col(R.color.deep)));
        var browser=a.button("瀏覽器",R.drawable.ic_globe,()->{
            String value=Links.parse(read(url));
            dlg.dismiss();a.browse(value,connections.plan());
        });
        LinearLayout media=a.box(true);
        for(var b:new com.google.android.material.button.MaterialButton[]{parse,browser}){
            b.setMinWidth(0);b.setPadding(a.d(6),0,a.d(6),0);b.setIconPadding(a.d(4));b.setIconSize(a.d(18));
        }
        media.addView(parse,a.flex());media.addView(new Space(a),a.d(6),1);media.addView(browser,a.flex());
        a.gap(f,4);f.addView(media,-1,-2);
        EditText name=a.input(f,"檔名（留空自動命名）","",0);
        EditText pin=a.input(f,"主機指紋（SHA-256）","",0);
        f.addView(connections.box,-1,-2);
        MaterialCheckBox proxy=check(f,"使用 Proxy",false);
        MaterialCheckBox cloud=check(f,"交給 VPS 離線下載",remoteTab);
        parse.setOnClickListener(v->{
            String value=Links.parse(read(url));
            try{
                URI u=Links.validate(value);
                if(!u.getScheme().matches("(?i)https?"))throw new IllegalArgumentException();
                String route=proxy.isChecked()?config.optString("proxy"):"";
                if(proxy.isChecked() && route.isEmpty()){app.toast("請先到設定填寫 Proxy");return;}
                String normalized=u.getScheme().toLowerCase(Locale.ROOT)+u.toASCIIString().substring(u.getScheme().length());
                if(Links.tiktok(normalized)&&!proxy.isChecked()){
                    dlg.dismiss();a.browse(Links.tiktokPlayer(normalized),connections.plan());app.toast("在 TikTok 按播放，等畫面出現後點下方的影片");return;
                }
                new MediaPicker(a,dlg,route,connections.plan()).start(normalized);
            }catch(IllegalArgumentException invalid){bad(url,"請貼上 HTTP 或 HTTPS 網址");}
        });
        TextView hint=a.text("",14,R.color.muted,false);hint.setLineSpacing(a.d(2),1);f.addView(hint);
        var choose=a.button("開啟種子或 Metalink",R.drawable.ic_folder,()->{
            dlg.dismiss();a.pickDocument(connections.plan());
        });
        choose.setBackgroundTintList(ColorStateList.valueOf(a.col(R.color.sky)));
        choose.setTextColor(a.col(R.color.deep));choose.setIconTint(ColorStateList.valueOf(a.col(R.color.deep)));
        a.gap(f,8);f.addView(choose);
        Runnable refresh=()->{
            String value=read(url).toLowerCase(Locale.ROOT);
            boolean sftp=value.startsWith("sftp:"),bt=value.startsWith("magnet:");
            String shared=Links.parse(read(url));
            boolean post=Links.tiktok(shared)&&!cloud.isChecked()&&!proxy.isChecked();
            boolean douyin=Douyin.accepts(shared)&&!cloud.isChecked();
            parse.setText(post?"開啟播放器":douyin?"解析抖音":"解析媒體");
            if(dlg!=null)dlg.getButton(-1).setText(post?"前往播放":douyin?"解析作品":"開始下載");
            media.setVisibility(bt||sftp||value.startsWith("ftp:")||cloud.isChecked()?View.GONE:View.VISIBLE);
            browser.setVisibility(proxy.isChecked()?View.GONE:View.VISIBLE);
            if(dlg!=null && (sftp || value.startsWith("ftp:")))
                dlg.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            wrap(pin).setVisibility(sftp?View.VISIBLE:View.GONE);
            connections.box.setVisibility(bt?View.GONE:View.VISIBLE);
            connections.remote=cloud.isChecked();
            connections.other=sftp||value.startsWith("ftp:");
            connections.refresh();
            cloud.setEnabled(!bt&&!sftp);
            if(bt||sftp)cloud.setChecked(false);
            boolean canProxy=(!bt&&!sftp&&!value.startsWith("ftp:"))||cloud.isChecked();
            proxy.setEnabled(canProxy);
            if(!canProxy)proxy.setChecked(false);
            proxy.setText(cloud.isChecked()?"取回手機時使用 Proxy":"使用 Proxy");
            hint.setText(douyin?(config.optString("douyinApi").isEmpty()?"抖音分享連結 · 先解析這一篇，再選擇下載。":"抖音分享連結 · 解析時會傳給你設定的服務。"):
                bt?"BT 會直連節點，下載完成即停止做種。":sftp?"請使用含帳密的 SFTP 網址，並核對主機指紋。":
                cloud.isChecked()?"來源連結會傳給你設定的 VPS，完成後再取回。":
                value.startsWith("ftp:")?"FTP 直接連線，帳密與內容未加密。":"HTTP、HTTPS、FTP、SFTP、磁力連結");
        };
        cloud.setOnCheckedChangeListener((v,k)->refresh.run());
        proxy.setOnCheckedChangeListener((v,k)->refresh.run());
        url.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable e){refresh.run();}
        });refresh.run();
        dlg=a.dialog("新增下載",f,"開始下載",()->{
            String input=read(url);
            if(!cloud.isChecked()&&Douyin.accepts(Links.parse(input))){parse.performClick();return;}
            if(!cloud.isChecked()&&!proxy.isChecked()&&Links.tiktok(Links.parse(input))){
                dlg.dismiss();a.browse(Links.tiktokPlayer(Links.parse(input)),connections.plan());app.toast("請播放這部影片，再點下方的影片");return;
            }
            Item i=new Item();
            try{
                URI u=Links.validate(input);
                String scheme=u.getScheme().toLowerCase(Locale.ROOT);
                i.url=scheme+u.toASCIIString().substring(scheme.length());
                i.mode="magnet".equals(scheme)?1:0;
                if(scheme.equals("sftp")){
                    if(u.getUserInfo()==null||!u.getUserInfo().contains(":")){bad(url,"請填入含帳號與密碼的網址");return;}
                    i.pin=read(pin).replaceFirst("(?i)^SHA256:","").trim();
                    if(!i.pin.matches("[A-Fa-f0-9]{64}")){
                        try{byte[] hash=android.util.Base64.decode(i.pin,0);
                            if(hash.length!=32)throw new IllegalArgumentException();
                            StringBuilder hex=new StringBuilder();
                            for(byte b:hash)hex.append(String.format(Locale.ROOT,"%02x",b&255));
                            i.pin=hex.toString();
                        }catch(Exception ex){bad(pin,"請填寫 64 位十六進位或 SHA256 指紋");return;}
                    }
                    i.pin=i.pin.toLowerCase(Locale.ROOT);
                }
            }catch(Exception e){bad(url,"請填寫有效的下載連結");return;}
            String typed=read(name);
            i.name=typed.isEmpty()?Links.name(i.url):Links.clean(typed);
            i.proxy=proxy.isChecked();connections.plan().apply(i);i.cloud=cloud.isChecked();
            i.autoName=typed.isEmpty() && i.http() && !i.cloud;
            if(i.http() && !i.cloud && MediaPage.kind(i.url,"")==MediaPage.Kind.HLS){
                i.hls=true;i.autoName=false;
                i.name=Links.clean(i.name.replaceFirst("(?i)\\.(m3u8|mp4|ts)$","")+".ts");
            }
            if(i.proxy && config.optString("proxy").isEmpty()){app.toast("請先到設定填寫 Proxy");return;}
            if(i.cloud){
                i.rpc=config.optString("rpc");i.base=config.optString("base");
                if(i.rpc.isEmpty()){app.toast("請先到設定連接代抓服務");return;}
            }
            dlg.dismiss();a.submit(i);
        });
        refresh.run();
    }
    void replace(Item i){
        if(i.state!=Item.State.PAUSED&&i.state!=Item.State.RESTART&&i.state!=Item.State.ERROR){
            app.toast("請先暫停這筆下載");return;
        }
        LinearLayout f=a.box(false);EditText url=a.input(f,"新連結","",URL);paste(url);
        a.gap(f,14);f.addView(a.text("將比對檔案長度與版本，確認一致後再續傳。",14,R.color.muted,false));
        dlg=a.dialog("更新下載連結",f,"檢查並續傳",()->{
            try{
                URI source=Links.validate(read(url));
                if(!i.http() || !source.getScheme().matches("https?"))throw new IllegalArgumentException();
                app.replace(i.id,source.toASCIIString());dlg.dismiss();
            }catch(Exception e){bad(url,"只支援 HTTP 或 HTTPS 連結");}
        });
    }
    private ComponentName browserComponent(){
        return new ComponentName(a,a.getPackageName()+".BrowserDownload");
    }
    private boolean browserEnabled(){
        int state=a.getPackageManager().getComponentEnabledSetting(browserComponent());
        return state==PackageManager.COMPONENT_ENABLED_STATE_DEFAULT ||
            state==PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
    }
    private void browser(){
        LinearLayout f=a.box(false);
        MaterialSwitch toggle=new MaterialSwitch(a);
        toggle.setText("接收瀏覽器下載");
        toggle.setTextSize(16);toggle.setTextColor(a.col(R.color.deep));
        toggle.setMinHeight(a.d(56));toggle.setSwitchPadding(a.d(12));
        toggle.setBackground(a.round(R.color.sky,18));a.pad(toggle,14,8);
        toggle.setChecked(browserEnabled());
        f.addView(toggle,-1,-2);
        guide(f,"Firefox","在 Firefox 選單開啟「設定」，找到「進階」下的「下載設定」，開啟「使用其他應用程式管理下載」。再點下載連結，選擇 FlowDown。");
        guide(f,"沒有出現選單？","長按檔案連結，點「分享」並選擇 FlowDown。即使關閉上方開關，仍可分享連結。");
        a.gap(f,16);
        TextView hint=a.text("需要登入的檔案可能只能在原瀏覽器下載。",14,R.color.muted,false);
        hint.setLineSpacing(a.d(3),1);f.addView(hint);
        dlg=a.dialog("瀏覽器整合",f,"儲存",()->{
            try{
                if(toggle.isChecked()!=browserEnabled()){
                    int state=toggle.isChecked()?PackageManager.COMPONENT_ENABLED_STATE_ENABLED:
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
                    a.getPackageManager().setComponentEnabledSetting(browserComponent(),state,PackageManager.DONT_KILL_APP);
                }
                dlg.dismiss();a.showTab();
            }catch(IllegalArgumentException|SecurityException e){app.toast("無法變更瀏覽器整合，請再試一次");}
        });
    }
    private void guide(LinearLayout f,String title,String instructions){
        a.gap(f,20);f.addView(a.text(title,16,R.color.ink,true));
        a.gap(f,6);TextView text=a.text(instructions,15,R.color.muted,false);
        text.setLineSpacing(a.d(4),1);f.addView(text);
    }
    void searchEngine(){
        LinearLayout f=a.box(false);
        RadioGroup group=new RadioGroup(a);
        int selected=Search.index(config.optInt("search"));
        for(int i=0;i<Search.NAMES.length;i++){
            var option=new com.google.android.material.radiobutton.MaterialRadioButton(a);
            option.setId(View.generateViewId());option.setText(Search.NAMES[i]);
            option.setMinHeight(a.d(48));option.setTextSize(16);option.setTextColor(a.col(R.color.ink));
            option.setPadding(a.d(12),0,0,0);group.addView(option,-1,-2);
        }
        f.addView(group,-1,-2);
        LinearLayout detail=a.box(false);f.addView(detail,-1,-2);
        EditText field=a.input(detail,"搜尋網址",config.optString("searchUrl"),URL);
        detail.addView(a.text("使用 HTTPS，以 {query} 代表關鍵字。例如 https://example.org/search?q={query}",14,R.color.muted,false));
        group.setOnCheckedChangeListener((g,id)->detail.setVisibility(g.indexOfChild(g.findViewById(id))==Search.ENGINES.length?View.VISIBLE:View.GONE));
        group.check(group.getChildAt(selected).getId());
        dlg=a.dialog("搜尋引擎",f,"儲存",()->{
            int i=group.indexOfChild(group.findViewById(group.getCheckedRadioButtonId()));
            if(i==Search.ENGINES.length&&!Search.valid(read(field))){bad(field,"請輸入含一個 {query} 的 HTTPS 網址");return;}
            save("search",i,"searchUrl",i==Search.ENGINES.length?read(field):config.optString("searchUrl"));
        });
    }
    private void douyin(){
        LinearLayout f=a.box(false);
        f.addView(a.text("預設先讀取抖音公開分享頁。若缺少影片，會用作品 ID 查詢抖音行動端。填入自架的 Hybrid API 後，只使用該服務。",16,R.color.ink,false));
        EditText field=a.input(f,"解析服務網址（選填）",config.optString("douyinApi"),URL);
        a.gap(f,8);f.addView(a.text("填入完整 HTTPS 路徑，例如 https://example.org/api/hybrid/video_data。只會傳送作品連結，不含分享文案和瀏覽器 Cookie。留空即恢復本機解析。",14,R.color.muted,false));
        dlg=a.dialog("抖音分享解析",f,"儲存",()->{
            String endpoint=read(field);
            if(!endpoint.isEmpty()&&!Douyin.validEndpoint(endpoint)){bad(field,"請填寫無參數的 HTTPS 網址");return;}
            save("douyinApi",endpoint);
        });
    }
    private void systemButton(LinearLayout f,String name,String action){
        var button=new com.google.android.material.button.MaterialButton(a,null,com.google.android.material.R.attr.materialButtonOutlinedStyle);
        button.setText(name);button.setAllCaps(false);button.setMinHeight(a.d(48));
        button.setOnClickListener(v->{dlg.dismiss();Background.settings(a,action);});
        a.gap(f,6);f.addView(button);
    }
    void background(){
        LinearLayout f=a.box(false);
        boolean unrestricted=Background.unrestricted(a),notices=Background.notifications(a);
        f.addView(a.text(unrestricted?"已停用電池最佳化":"電池最佳化已開啟",17,R.color.ink,true));
        a.gap(f,6);
        f.addView(a.text(unrestricted?"長時間下載仍可能受系統或廠商的背景限制。":
            "若鎖定螢幕後下載中斷，請在「所有應用程式」選擇 FlowDown，設為「不要最佳化」。部分手機請改到應用程式的電池用量選「不受限制」。這可能增加耗電。",15,R.color.muted,false));
        systemButton(f,"電池最佳化設定",Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
        guide(f,"下載通知"+(notices?"已開啟":"已關閉"),notices?"通知會顯示進度和速度，也能直接暫停下載。":"請允許通知，並開啟「傳輸進度」類別。");
        systemButton(f,"通知設定",Settings.ACTION_APP_NOTIFICATION_SETTINGS);
        if(android.os.Build.VERSION.SDK_INT>=36){
            a.gap(f,16);
            MaterialSwitch live=new MaterialSwitch(a);
            live.setText("即時更新");live.setTextSize(16);live.setTextColor(a.col(R.color.ink));live.setMinHeight(a.d(48));
            live.setChecked(config.optBoolean("liveUpdates",true));f.addView(live,-1,-2);
            f.addView(a.text(Background.live(a)?"下載時在狀態列顯示進度。實際顯示方式由系統決定。":
                "系統尚未允許即時更新。開啟通知後，可在系統設定中允許顯示。",15,R.color.muted,false));
            systemButton(f,"系統即時更新設定",Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS);
            dlg=a.dialog("背景下載與通知",f,"儲存",()->save("liveUpdates",live.isChecked()));
        }else{
            a.gap(f,12);f.addView(a.text("Android 16 以上另支援即時更新。",14,R.color.muted,false));
            dlg=a.dialog("背景下載與通知",f,null,null);
        }
    }
    void preferences(LinearLayout f){
        setting(f,"下載佇列","同時 "+config.optInt("parallel",3)+" 筆 · "+ConnectionPlan.defaults(config).label(),R.drawable.ic_download,()->{
            LinearLayout form=a.box(false);
            Slider parallel=slider(form,"同時下載",config.optInt("parallel",3),5);
            ConnectionControls connections=new ConnectionControls(ConnectionPlan.defaults(config));
            form.addView(connections.box,-1,-2);
            a.gap(form,12);
            MaterialCheckBox loose=check(form,"影片寬鬆續傳",config.optBoolean("looseVideoResume",false));
            TextView hint=a.text("新影片的版本或轉址改變時仍嘗試續傳，可能損壞。需支援分段，HLS 除外。",14,R.color.muted,false);
            hint.setLineSpacing(a.d(2),1);form.addView(hint);
            dlg=a.dialog("下載佇列",form,"儲存",()->save("parallel",(int)parallel.getValue(),"split",connections.manual,
                "autoSplit",connections.auto.isChecked(),"autoSplitMax",connections.autoMax,
                "looseVideoResume",loose.isChecked()));
        });
        setting(f,"背景下載與通知",(Background.unrestricted(a)?"已停用最佳化":"電池最佳化開啟中")+" · "+
            (!Background.notifications(a)?"未開啟通知":config.optBoolean("liveUpdates",true)&&Background.live(a)?"即時更新":"進度通知"),
            R.drawable.ic_battery,this::background);
        setting(f,"瀏覽器整合",browserEnabled()?"已開啟 · 查看 Firefox 設定方式":"已關閉 · 仍可分享連結",R.drawable.ic_browser,this::browser);
        setting(f,"搜尋引擎",Search.name(config.optInt("search"),config.optString("searchUrl")),R.drawable.ic_search,this::searchEngine);
        setting(f,"抖音分享解析",config.optString("douyinApi").isEmpty()?"本機解析公開作品":"使用自訂解析服務",R.drawable.ic_play,this::douyin);
        setting(f,"Proxy",config.optString("proxy").isEmpty()?"尚未設定":"已設定，新增時可勾選",R.drawable.ic_settings,()->{
            LinearLayout form=a.box(false);
            EditText field=a.input(form,"HTTP Proxy",config.optString("proxy"),URL);
            a.gap(form,12);form.addView(a.text("格式為 http://主機:連接埠。適用於 HTTP、HTTPS 與取回代抓檔，留空可清除。",15,R.color.muted,false));
            dlg=a.dialog("Proxy",form,"儲存",()->{
                try{Links.proxy(read(field));save("proxy",read(field));}
                catch(Exception e){bad(field,"請輸入含通訊埠的 HTTP Proxy");}
            });
        });
        setting(f,"VPS 代抓",config.optString("rpc").isEmpty()?"連接自訂 aria2 RPC":"已設定遠端服務",R.drawable.ic_cloud,this::server);
        setting(f,"儲存位置","Download/FlowDown",R.drawable.ic_folder,()->{
            try{a.startActivity(new Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS));}
            catch(Exception e){app.toast("請在檔案管理器開啟下載資料夾");}
        });
        setting(f,"檢查更新","目前版本 "+BuildConfig.VERSION_NAME+" · GitHub Releases",R.drawable.ic_retry,()->new AppUpdate(a).check());
        setting(f,"關於 FlowDown",BuildConfig.VERSION_NAME+"　GPL-3.0",R.drawable.ic_done,()->{
            LinearLayout form=a.box(false);
            form.addView(a.text("FlowDown "+BuildConfig.VERSION_NAME+"\nGPL-3.0-only\n\n下載核心採用 aria2 1.37.0 與 Rust。\n\n下載中的檔案暫存在本機。若網站不支援續傳，請確認後再從頭下載。VPS 任務和檔案需在遠端自行清理。",16,R.color.ink,false));
            if(app.buildMoment!=null)form.addView(a.button("跨年編譯紀錄",R.drawable.ic_done,
                ()->NewYear.dialog(a,app.buildMoment,false).show()));
            form.addView(a.button("開源授權",0,()->{
                try(var in=a.getAssets().open("licenses.txt")){
                    java.io.BufferedReader reader=new java.io.BufferedReader(new java.io.InputStreamReader(in));
                    StringBuilder s=new StringBuilder(); String line;
                    while((line=reader.readLine())!=null)s.append(line).append('\n');
                    LinearLayout p=a.box(false);p.addView(a.text(s.toString(),13,R.color.ink,false));a.dialog("開源授權",p,null,null);
                }catch(Exception e){app.toast("無法讀取授權文件");}
            }));a.dialog("關於",form,null,null);
        });
    }
    void server(){
        LinearLayout f=a.box(false);
        EditText rpc=a.input(f,"HTTPS RPC 網址",config.optString("rpc"),URL);
        EditText key=a.input(f,"RPC 密鑰",config.optString("secret"),InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText base=a.input(f,"HTTPS 取檔根網址",config.optString("base"),URL);
        a.gap(f,14);f.addView(a.text("RPC 通常以 /jsonrpc 結尾。取檔網址應對應遠端下載目錄。三欄留空可移除設定。",14,R.color.muted,false));
        var test=a.button("測試 RPC 連線",0,()->{
            try{
                Remote r=new Remote(read(rpc),read(key));
                app.io.execute(()->{try{r.test();app.toast("已連線至 aria2");}catch(Exception e){app.toast("連線失敗，請檢查網址與密鑰");}});
            }catch(Exception e){bad(rpc,"請輸入 HTTPS 網址和密鑰");}
        });
        f.addView(test);
        dlg=a.dialog("VPS 代抓",f,"儲存",()->{
            String x=read(rpc),y=read(key),z=read(base);
            if(!(x+y+z).isEmpty()){
                try{Links.endpoint(x);}catch(Exception e){bad(rpc,"請使用完整 HTTPS 網址");return;}
                if(y.isEmpty()){bad(key,"請填寫 RPC 密鑰");return;}
                try{Links.endpoint(z);}catch(Exception e){bad(base,"請使用完整 HTTPS 網址");return;}
                if(!z.endsWith("/"))z+="/";
            }
            save("rpc",x,"secret",y,"base",z);
        });
        dlg.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }
    private void setting(LinearLayout list,String title,String detail,int icon,Runnable tap){
        LinearLayout row=a.box(true);a.pad(row,2,16);a.ripple(row);
        row.addView(a.icon(icon,R.color.blue,10),a.d(46),a.d(46));
        LinearLayout labels=a.box(false);labels.setPadding(a.d(10),0,0,0);
        labels.addView(a.text(title,18,R.color.ink,true));a.gap(labels,5);
        labels.addView(a.text(detail,15,R.color.muted,false));row.addView(labels,a.flex());
        row.setOnClickListener(v->tap.run());row.setFocusable(true);list.addView(row);
    }
    private void save(Object... keys){
        try{
            JSONObject copy=new JSONObject(config.toString());
            for(int x=0;x<keys.length;x+=2)copy.put((String)keys[x],keys[x+1]);
            app.configure(copy);dlg.dismiss();
            app.loop.execute(()->a.runOnUiThread(a::showTab));
        }catch(Exception e){app.toast("設定儲存失敗");}
    }
}

