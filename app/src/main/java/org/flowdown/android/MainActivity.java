// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.*;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import java.io.*;
import java.util.*;
import static org.flowdown.android.Item.State.*;

public final class MainActivity extends Ui {
    Flow app;
    AppUpdate updater;
    private Uri installing;
    private final ActivityResultLauncher<Intent> installAccess=registerForActivityResult(
        new ActivityResultContracts.StartActivityForResult(),result->{
            Uri file=installing;installing=null;
            if(file==null)return;
            if(canInstall())openInstaller(file);
            else app.toast("未開啟安裝權限，APK 已保留在 Download/FlowDown");
        });
    private boolean canInstall(){
        try{return getPackageManager().canRequestPackageInstalls();}
        catch(SecurityException blocked){return false;}
    }
    private void openInstaller(Uri file){
        try{
            startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(file,Files.APK)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        }catch(RuntimeException e){app.toast("無法開啟安裝程式，請檢查檔案及裝置的安裝限制");}
    }
    void install(Uri file){
        if(canInstall()){openInstaller(file);return;}
        new MaterialAlertDialogBuilder(this).setTitle("允許安裝未知應用程式")
            .setMessage("請在系統設定為 FlowDown 開啟「允許來自這個來源」。返回後會開啟安裝程式，由你確認安裝。\n\n請只安裝來源可信的 APK。取消後仍會保留檔案。")
            .setNegativeButton("取消",null).setPositiveButton("前往設定",(d,w)->{
                installing=file;
                try{
                    installAccess.launch(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:"+getPackageName())));
                }catch(RuntimeException failed){
                    try{installAccess.launch(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES));}
                    catch(RuntimeException blocked){installing=null;app.toast("請到系統設定 → 特殊應用程式存取權 → 安裝未知應用程式 → FlowDown");}
                }
            }).show();
    }
    private LinearLayout header,body,rows,root,summary,empty;
    private TextView rate,totalLabel;
    private ImageView pause;
    private ExtendedFloatingActionButton fab;
    private ScrollView scroll;
    private BottomNavigationView nav;
    private Trace trace;
    private Browser browser;
    private FrameLayout content;
    private static final int WEB=4;
    private int tab;
    private final String[] tabs={"下載","離線","已完成","設定","瀏覽器"};
    private final int[] icons={R.drawable.ic_download,R.drawable.ic_cloud,R.drawable.ic_done,R.drawable.ic_settings,R.drawable.ic_globe};
    private final int[] destinations={R.id.nav_local,R.id.nav_remote,R.id.nav_files,R.id.nav_settings,R.id.nav_browser};
    private List<Item> last;
    private String search="";
    private boolean resumed,started;
    private AlertDialog welcome;
    private String savingPlayer;
    private AlertDialog detail;
    private String focus;
    private TextView info;
    private Pieces pieces;
    private final Map<String,Row> views=new LinkedHashMap<>();
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable update=new Runnable(){
        public void run(){
            if(!resumed)return;
            if(app.loaded&&!started){
                started=true;
                for(Item i:app.snapshot)if(i.work()){app.start();break;}
                showTab();
                welcomeOrHandle();
            }
            if(savingPlayer!=null){
                if(tab!=0)savingPlayer=null;
                else for(Item job:app.snapshot)if(job.id.equals(savingPlayer)&&!job.work()){
                    savingPlayer=null;
                    if(job.state==DONE)nav.setSelectedItemId(destinations[2]);
                    break;
                }
            }
            if(last!=app.snapshot && tab<3)render();
            if(tab==0&&hasWindowFocus()&&!getPreferences(0).getBoolean("batteryHint",false)&&
                    app.snapshot.stream().anyMatch(i->!i.cloud&&i.state==ACTIVE)){
                getPreferences(0).edit().putBoolean("batteryHint",true).apply();
                if(!Background.unrestricted(MainActivity.this))
                    com.google.android.material.snackbar.Snackbar.make(root,"長時間下載可能受電池最佳化限制",8000)
                        .setAnchorView(fab).setAction("查看設定",v->new Forms(MainActivity.this).background()).show();
            }
            handler.postDelayed(this,450);
        }
    };
    private ConnectionPlan documentPlan;
    void pickDocument(ConnectionPlan plan){
        documentPlan=plan;
        picker.launch(new String[]{"*/*"});
    }
    private final ActivityResultLauncher<String[]> picker=registerForActivityResult(new ActivityResultContracts.OpenDocument(),uri->{
        ConnectionPlan plan=documentPlan!=null?documentPlan:ConnectionPlan.defaults(app.settings);
        documentPlan=null;
        if(uri==null)return;
        app.io.execute(()->{
            Item i=new Item();
            try{
                String label="下載";
                try(var cursor=getContentResolver().query(uri,null,null,null,null)){
                    if(cursor!=null && cursor.moveToFirst())label=cursor.getString(cursor.getColumnIndexOrThrow(android.provider.OpenableColumns.DISPLAY_NAME));
                }
                String ext=label.toLowerCase(Locale.ROOT);
                if(!ext.endsWith(".torrent")&&!ext.endsWith(".meta4")&&!ext.endsWith(".metalink")){
                    app.toast("請選擇 .torrent、.meta4 或 .metalink");return;
                }
                i.mode=ext.endsWith(".torrent")?2:3;i.name=Links.clean(label.substring(0,label.lastIndexOf('.')));
                plan.apply(i);
                try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(Files.meta(this,i))){
                    byte[] buf=new byte[16384];int total=0;
                    for(int n;(n=in.read(buf))!=-1;){
                        if((total+=n)>8*1024*1024)throw new IOException();
                        out.write(buf,0,n);
                    }
                }
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    new MaterialAlertDialogBuilder(this).setTitle(i.name)
                      .setMessage("將下載清單內的所有檔案。連線會直接到來源或 BT 節點，對方可見你的 IP。")
                      .setPositiveButton("開始下載",(v,k)->submit(i))
                      .setNegativeButton("取消",(v,k)->Files.meta(this,i).delete())
                      .setOnCancelListener(v->Files.meta(this,i).delete()).show();
                });
            }catch(Exception e){Files.meta(this,i).delete(); app.toast("無法讀取，請選擇小於 8 MB 的有效檔案");}
        });
    });
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        app=(Flow)getApplication();
        if(state!=null&&state.containsKey("documentLimit"))
            documentPlan=new ConnectionPlan(state.getBoolean("documentAuto"),state.getInt("documentLimit"));
        if(state!=null && state.containsKey("installing"))installing=Uri.parse(state.getString("installing",""));
        WindowCompat.setDecorFitsSystemWindows(getWindow(),false);
        root=box(false);root.setBackgroundColor(col(R.color.paper));
        header=box(true);root.addView(header,-1,-2);
        content=new FrameLayout(this);
        root.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        scroll=new ScrollView(this);scroll.setFillViewport(true);
        body=box(false);scroll.addView(body);
        content.addView(scroll,-1,-1);
        fab=new ExtendedFloatingActionButton(this);
        fab.setText("新增");fab.setIconResource(R.drawable.ic_plus);fab.setTextSize(16);fab.setAllCaps(false);
        fab.setBackgroundTintList(ColorStateList.valueOf(col(R.color.blue)));
        fab.setIconTint(ColorStateList.valueOf(col(R.color.onblue)));fab.setTextColor(col(R.color.onblue));
        fab.setOnClickListener(v->new Forms(this).add("",tab==1));
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,-2,Gravity.END|Gravity.BOTTOM);
        lp.setMargins(d(16),0,d(20),d(18));content.addView(fab,lp);
        nav=new BottomNavigationView(this);
        nav.setBackgroundColor(col(R.color.nav));nav.setElevation(0);
        nav.setLabelVisibilityMode(com.google.android.material.navigation.NavigationBarView.LABEL_VISIBILITY_LABELED);nav.setItemHorizontalTranslationEnabled(false);
        int[] order={0,1,WEB,2,3};
        for(int n:order)nav.getMenu().add(0,destinations[n],Menu.NONE,tabs[n]).setIcon(icons[n]);
        nav.setOnItemSelectedListener(v->{
            for(int n:order)if(destinations[n]==v.getItemId())tab=n;
            search="";showTab();return true;
        });
        root.addView(nav,-1,-2);
        ViewCompat.setOnApplyWindowInsetsListener(nav,(v,in)->in);
        ViewCompat.setOnApplyWindowInsetsListener(root,(v,in)->{
            var b=in.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout()|WindowInsetsCompat.Type.ime());
            boolean typing=tab==WEB&&in.isVisible(WindowInsetsCompat.Type.ime());
            root.setPadding(b.left,b.top,b.right,typing?b.bottom:0);
            nav.setVisibility(typing?View.GONE:View.VISIBLE);
            nav.setPadding(0,0,0,typing?0:b.bottom);
            if(browser!=null)browser.typing(typing);
            return WindowInsetsCompat.CONSUMED;
        });
        setContentView(root);
        if(state!=null){tab=state.getInt("tab");nav.setSelectedItemId(destinations[tab]);}
        showTab();
    }
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);state.putInt("tab",tab);
        if(documentPlan!=null){
            state.putBoolean("documentAuto",documentPlan.automatic);
            state.putInt("documentLimit",documentPlan.limit);
        }
        if(installing!=null)state.putString("installing",installing.toString());
    }
    @Override protected void onResume(){
        super.onResume();app.visible=resumed=true;handler.post(update);
        if(browser!=null)browser.active(tab==WEB);
        if(started&&tab==3)showTab();
    }
    @Override protected void onPause(){app.visible=resumed=false;if(browser!=null)browser.active(false);handler.removeCallbacks(update);super.onPause();}
    @Override protected void onDestroy(){
        if(updater!=null)updater.stop();
        if(welcome!=null){welcome.setOnDismissListener(null);welcome.dismiss();welcome=null;}
        if(browser!=null)browser.destroy();super.onDestroy();
    }
    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);if(started && welcome==null)handle(i);}
    private void welcomeOrHandle(){
        SharedPreferences prefs=getPreferences(MODE_PRIVATE);
        if(app.buildMoment==null || prefs.getBoolean(NewYear.SEEN,false)){
            handle(getIntent());return;
        }
        welcome=NewYear.dialog(this,app.buildMoment,true);
        welcome.setOnDismissListener(dialog->{
            welcome=null;
            if(!isFinishing() && !isDestroyed())handle(getIntent());
        });
        welcome.show();
        prefs.edit().putBoolean(NewYear.SEEN,true).apply();
    }
    private void handle(Intent intent){
        String value=null;
        if(Intent.ACTION_SEND.equals(intent.getAction())){
            CharSequence text=intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
            if(text!=null)value=text.toString();
        }
        if(Intent.ACTION_VIEW.equals(intent.getAction()))value=intent.getDataString();
        setIntent(new Intent());
        if(value!=null)new Forms(this).add(Links.parse(value),false);
    }
    void submit(Item i){
        submitBatch(Collections.singletonList(i));
    }
    void submitBatch(List<Item> batch){
        if(batch.isEmpty())return;
        if(!app.loaded){app.toast("本機儲存尚未就緒");return;}
        for(Item i:batch)if(i.staged&&i.video)savingPlayer=i.id;
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED
                && !getPreferences(0).getBoolean("asked",false)){
            getPreferences(0).edit().putBoolean("asked",true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},7);
        }
        nav.setSelectedItemId(destinations[batch.get(0).tab()]);app.add(batch);
    }
    void settings(){nav.setSelectedItemId(R.id.nav_settings);}
    void browse(String url,ConnectionPlan plan){
        nav.setSelectedItemId(R.id.nav_browser);
        if(browser!=null&&!url.isEmpty())browser.open(url,plan);
    }
    void browsePost(String url,ConnectionPlan plan){
        nav.setSelectedItemId(R.id.nav_browser);
        if(browser!=null)browser.openPost(url,plan);
    }
    void downloads(){nav.setSelectedItemId(R.id.nav_local);}
    void fetch(Item i){app.act(i.id,"fetch");nav.setSelectedItemId(R.id.nav_local);}
    void showTab(){
        last=null;views.clear();header.removeAllViews();body.removeAllViews();
        if(tab==WEB && browser==null){
            browser=new Browser(this);
            content.addView(browser.container,-1,-1);
        }
        if(browser!=null){
            browser.container.setVisibility(tab==WEB?View.VISIBLE:View.GONE);
            browser.active(tab==WEB && resumed);
        }
        ViewCompat.requestApplyInsets(root);
        header.setVisibility(tab==WEB?View.GONE:View.VISIBLE);
        scroll.setVisibility(tab==WEB?View.GONE:View.VISIBLE);
        fab.setVisibility(tab<2?View.VISIBLE:View.GONE);
        if(tab==WEB)return;
        header.setPadding(d(22),d(10),d(10),d(10));
        TextView title=text(tab==1?"離線下載":tabs[tab],27,R.color.ink,true);
        title.setMinHeight(d(48));title.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(title,flex());
        if(tab==0){
            pause=action(R.drawable.ic_pause,"全部暫停",()->{
                boolean active=app.snapshot.stream().anyMatch(i->i.tab()==0&&i.runnable());
                for(Item i:app.snapshot)if(i.tab()==0 && (active?i.runnable():i.state==PAUSED))
                    app.act(i.id,active?"pause":"resume");
            });header.addView(pause);
        }
        if(tab!=3)header.addView(action(search.isEmpty()?R.drawable.ic_search:R.drawable.ic_back,
            search.isEmpty()?"搜尋":"清除搜尋",()->{
                if(!search.isEmpty()){search="";showTab();return;}
                LinearLayout f=box(false);EditText q=input(f,"檔名","",0);
                new MaterialAlertDialogBuilder(this).setTitle("搜尋").setView(f).setPositiveButton("搜尋",(v,w)->{
                    search=val(q).toLowerCase(Locale.ROOT);showTab();
                }).setNegativeButton("取消",null).show();
                pad(f,24,6);
            }));
        body.setPadding(d(18),d(6),d(18),d(tab<2?96:24));
        if(tab==3){new Forms(this).preferences(body);scroll.scrollTo(0,0);return;}
        if(!search.isEmpty()){body.addView(text("搜尋「"+search+"」",15,R.color.blue,true));gap(body,12);}
        summary=box(true);summary.setBackground(round(R.color.sky,24));pad(summary,18,16);
        LinearLayout left=box(false);
        totalLabel=text("",14,R.color.deep,false);left.addView(totalLabel);gap(left,3);
        rate=text("",25,R.color.deep,true);left.addView(rate);
        summary.addView(left,flex());trace=new Trace();summary.addView(trace,d(100),d(44));
        body.addView(summary,-1,-2);
        empty=box(false);empty.setGravity(Gravity.CENTER);
        ImageView illustration=new ImageView(this);illustration.setImageResource(R.drawable.empty);
        empty.addView(illustration,d(212),d(156));gap(empty,14);
        TextView heading=text(!search.isEmpty()?"找不到相符的檔案":switch(tab){
            case 1 -> "讓 VPS 幫你下載";case 2 -> "還沒有完成的下載";default -> "開始第一筆下載";
        },23,R.color.ink,true);
        heading.setGravity(Gravity.CENTER);empty.addView(heading);gap(empty,10);
        boolean setup=tab==1 && app.settings.optString("rpc").isEmpty();
        TextView hint=text(!search.isEmpty()?"換個關鍵字再試試":switch(tab){
            case 1 -> setup?"連接自己的 aria2 伺服器，手機離線時也能繼續下載。":"任務送出後可關閉 App，完成再取回手機。";
            case 2 -> "下載完成後，檔案會存到\n下載資料夾中的 FlowDown。";
            default -> "點「＋ 新增」貼上連結，或從瀏覽器\n分享網址到 FlowDown。";
        },16,R.color.muted,false);
        hint.setGravity(Gravity.CENTER);hint.setLineSpacing(d(3),1);empty.addView(hint);
        if(setup){gap(empty,16);empty.addView(button("設定代抓服務",R.drawable.ic_settings,this::settings));}
        body.addView(empty,new LinearLayout.LayoutParams(-1,-2,1));
        rows=box(false);body.addView(rows,-1,-2);render();scroll.scrollTo(0,0);
    }
    private void render(){
        last=app.snapshot;
        ArrayList<Item> list=new ArrayList<>();long speed=0;int active=0;
        for(Item i:last){
            if(i.tab()!=tab)continue;
            if(search.isEmpty() || i.name.toLowerCase(Locale.ROOT).contains(search))list.add(i);
            if(i.runnable()||i.state==REMOTE){active++;speed+=i.speed;}
        }
        empty.setVisibility(list.isEmpty()?View.VISIBLE:View.GONE);
        summary.setVisibility(list.isEmpty()||tab==2||active==0?View.GONE:View.VISIBLE);
        if(tab==0){
            pause.setVisibility(active==0&&list.stream().noneMatch(i->i.state==PAUSED)?View.GONE:View.VISIBLE);
            pause.setImageResource(active>0?R.drawable.ic_pause:R.drawable.ic_play);
            pause.setContentDescription(active>0?"全部暫停":"全部繼續");
        }
        rate.setText(getString(R.string.speed,bytes(speed)));
        totalLabel.setText(tab==0?active+" 筆進行中":"VPS 下載速度");
        System.arraycopy(trace.samples,1,trace.samples,0,39);trace.samples[39]=speed;trace.invalidate();
        if(!new ArrayList<>(views.keySet()).equals(list.stream().map(i->i.id).collect(java.util.stream.Collectors.toList()))){
            views.clear();rows.removeAllViews();gap(rows,8);
            for(Item i:list){Row r=new Row();rows.addView(r.line,-1,-2);views.put(i.id,r);}
        }
        for(Item i:list){
            views.get(i.id).bind(i);
            if(detail!=null&&detail.isShowing()&&i.id.equals(focus))updateInfo(i);
        }
    }
    String status(Item i){
        return switch(i.state){
            case QUEUED -> i.reason.isEmpty()?"等待下載":i.reason;
            case WAITING -> i.reason.isEmpty()?"等待網路":i.reason;
            case PROBING -> i.hls?"讀取影片清單":"檢查續傳支援";
            case ACTIVE,REMOTE -> (i.state==REMOTE?"VPS　":"")+bytes(i.speed)+"/s　"+i.count+" 線";
            case SAVING -> "正在存入下載資料夾";
            case DONE -> i.busy?"正在刪除檔案":"已完成";
            case PAUSED -> i.stopping?"正在暫停":"已暫停";
            case READY -> "可取回手機";
            case RESTART,ERROR -> i.reason;
        };
    }
    private String amount(Item i){
        String text=bytes(i.done);
        if(i.hls && i.segments>0 && i.state!=DONE)return text+"  ·  分段 "+i.segment+" / "+i.segments;
        if(i.total>0 && i.state!=DONE)text+=" / "+bytes(i.total);
        return text;
    }
    private final class Row {
        LinearLayout line=box(false);
        TextView name=text("",17,R.color.ink,true),state=text("",14,R.color.muted,false);
        TextView size=text("",14,R.color.muted,false);
        ImageView act=action(R.drawable.ic_play,"繼續",()->{});
        LinearProgressIndicator bar=new LinearProgressIndicator(MainActivity.this);
        Item item;
        Row(){
            line.setPadding(d(4),d(14),0,d(14));ripple(line);
            LinearLayout top=box(true),label=box(false);
            name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);label.addView(name);gap(label,5);
            label.addView(size);top.addView(label,flex());act.setBackground(round(R.color.sky,24));top.addView(act);
            line.addView(top);gap(line,10);
            bar.setTrackThickness(d(6));bar.setTrackCornerRadius(d(3));bar.setTrackColor(col(R.color.line));bar.setMax(1000);
            line.addView(bar,-1,d(6));gap(line,7);line.addView(state);
            line.setOnClickListener(v->details(item));act.setOnClickListener(v->operate(item));
        }
        void bind(Item i){
            Item previous=item;
            item=i; // Click listeners always need the latest snapshot.
            if(i.sameRow(previous))return;
            name.setText(i.name);
            String extra=i.proxy?"  ·  Proxy":"";
            if(i.total>0&&i.state!=DONE)extra="  ·  "+Math.min(100,i.done*100/i.total)+"%"+extra;
            size.setText(getString(R.string.file_size,amount(i),extra));
            state.setText(i.state==ACTIVE&&i.speed>0&&i.total>i.done?getString(R.string.remaining,status(i),eta((i.total-i.done)/i.speed)):status(i));
            boolean error=i.state==ERROR||i.state==RESTART;
            int tint=error?R.color.red:i.state==DONE||i.state==READY?R.color.green:i.state==PAUSED?R.color.muted:R.color.blue;
            state.setTextColor(col(tint));
            bar.setVisibility(i.state==DONE?View.GONE:View.VISIBLE);
            bar.setIndicatorColor(col(tint));
            bar.setProgress(i.hls && i.segments>0?i.segment*1000/i.segments:
                i.total>0?(int)Math.min(1000,i.done*1000/i.total):0);
            act.setImageResource(i.state==DONE?(video(i)?R.drawable.ic_play:R.drawable.ic_open):i.state==READY?R.drawable.ic_download:
                error?R.drawable.ic_retry:i.state==PAUSED?R.drawable.ic_play:R.drawable.ic_pause);
            act.setContentDescription(i.state==DONE?(video(i)?"播放 "+i.name:"開啟"):i.state==READY?"取回手機":error?"重試":i.state==PAUSED?"繼續":"暫停");
            line.setEnabled(i.state!=DONE || !i.busy);
            act.setEnabled(line.isEnabled() && !i.stopping && i.state!=SAVING);
            act.setAlpha(act.isEnabled()?1f:.45f);
        }
    }
    private boolean video(Item i){return i.mode==0&&(i.hls||i.video||VideoFile.named(i.name));}
    private boolean apk(Item i){return i.mode==0&&i.name.toLowerCase(Locale.ROOT).endsWith(".apk");}
    void operate(Item i){
        if(i.state==DONE){
            try{
                Uri uri=Uri.parse(i.uri);
                if(apk(i)||Files.APK.equals(getContentResolver().getType(uri))){
                    install(uri);return;
                }
                if(video(i)){
                    startActivity(new Intent(this,PlaybackActivity.class).setData(uri).putExtra("name",i.name));
                    return;
                }
                startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,getContentResolver().getType(uri))
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            }catch(Exception e){app.toast("請到「下載／FlowDown」查看檔案");}
        }else if(i.state==READY)fetch(i);
        else if(i.state==RESTART&&i.canRelax())resumeVideo(i);
        else if(i.state==RESTART)restart(i);
        else if(i.state==ERROR||i.state==PAUSED)app.act(i.id,"resume");
        else app.act(i.id,"pause");
    }
    private void resumeVideo(Item i){
        LinearLayout f=box(false);
        if(!i.reason.isEmpty()){f.addView(text(i.reason,15,R.color.ink,true));gap(f,10);}
        TextView help=text("只對這支影片略過版本標記和轉址比對，從已保存的位置接續。若來源已換片，影片可能損壞。接續位置或檔案長度不符時會停止並保留進度。",15,R.color.ink,false);
        help.setLineSpacing(d(3),1);f.addView(help);
        var choice=dialog("嘗試寬鬆續傳？",f,null,null);
        choice.getButton(-2).setText("保留進度");
        gap(f,16);
        f.addView(button("寬鬆續傳",R.drawable.ic_play,()->{
            choice.dismiss();app.act(i.id,"looseResume");
        }),-1,-2);
        if(i.state==RESTART){
            gap(f,8);
            var reset=button("從頭下載",R.drawable.ic_retry,()->{choice.dismiss();restart(i);});
            reset.setBackgroundTintList(ColorStateList.valueOf(col(R.color.sky)));
            reset.setTextColor(col(R.color.deep));reset.setIconTint(ColorStateList.valueOf(col(R.color.deep)));
            f.addView(reset,-1,-2);
        }
    }
    private void restart(Item i){
        new MaterialAlertDialogBuilder(this).setTitle("從頭下載？").setMessage(i.reason+"。"+
            (i.cloud?"將建立新的遠端任務，舊檔需到伺服器清理。":"確認後會清除這筆任務的未完成檔案。"))
            .setNegativeButton("保留進度",null).setPositiveButton("從頭下載",(v,w)->app.act(i.id,"restart")).show();
    }
    private void updateInfo(Item i){
        String kind=i.url.isEmpty() && i.mode==0?"檔案":switch(i.mode){case 1->"Magnet";case 2->"BitTorrent";case 3->"Metalink";
            default->i.url.substring(0,i.url.indexOf(':')).toUpperCase(Locale.ROOT);};
        String range=i.hls?"HLS · 依完整分段續傳":i.http()&&!i.cloud && (i.total>0||i.done>0)?(i.ranged?
            i.tag.isEmpty()?"支援分段，缺少版本資訊":"支援分段續傳":"單線下載，無法續傳"):"";
        if(i.looseResume && i.rangeVideo() && i.state!=DONE)range="寬鬆續傳已開啟";
        String policy=i.mode==1||i.mode==2?"由 BT 節點決定":i.plan().label();
        info.setText(getString(R.string.info,status(i),amount(i),kind,policy,i.proxy?"　Proxy":"",
            range.isEmpty()?"":"\n"+range,i.state==DONE?"\n下載／FlowDown":""));
        pieces.bits=i.map;pieces.invalidate();pieces.setVisibility(i.map!=0&&i.state!=DONE?View.VISIBLE:View.GONE);
    }
    private void removeCompleted(Item i){
        LinearLayout form=box(false);
        TextView name=text(i.name,16,R.color.ink,true);
        name.setMaxLines(3);name.setEllipsize(TextUtils.TruncateAt.END);
        form.addView(name);gap(form,8);
        var files=new com.google.android.material.checkbox.MaterialCheckBox(this);
        files.setChecked(false);files.setMinHeight(d(48));files.setTextSize(16);
        int count=i.outputs.size();
        files.setText(count>1?getString(R.string.delete_files,count):"同時刪除檔案");
        if(i.canDeleteFiles())form.addView(files,-1,-2);
        TextView hint=text(i.canDeleteFiles()?"只移除紀錄，手機上的檔案會保留。":
            "無法確認完整檔案清單，只會移除紀錄。",14,R.color.muted,false);
        hint.setLineSpacing(d(2),1);form.addView(hint);
        pad(form,24,8);
        ScrollView scroll=new ScrollView(this);scroll.addView(form);
        var confirm=new MaterialAlertDialogBuilder(this).setTitle("移除下載紀錄？").setView(scroll)
            .setNegativeButton("返回",null).setPositiveButton("只移除紀錄",
                (dialog,which)->app.act(i.id,files.isChecked()?"removeFiles":"remove")).show();
        var action=confirm.getButton(-1);
        ColorStateList normal=action.getTextColors();
        files.setOnCheckedChangeListener((v,on)->{
            hint.setText(on?"將永久刪除這筆下載在手機上的檔案，無法復原。":"只移除紀錄，手機上的檔案會保留。");
            hint.setTextColor(col(on?R.color.red:R.color.muted));
            action.setText(on?"刪除檔案和紀錄":"只移除紀錄");
            action.setTextColor(on?ColorStateList.valueOf(col(R.color.red)):normal);
        });
    }
    private void details(Item i){
        if(i.state==DONE&&i.busy){app.toast("正在刪除檔案");return;}
        focus=i.id;LinearLayout f=box(false);
        info=text("",16,R.color.ink,false);info.setLineSpacing(d(6),1);f.addView(info);gap(f,14);
        pieces=new Pieces();f.addView(pieces,-1,d(22));gap(f,12);
        updateInfo(i);
        if(i.state==DONE&&apk(i))f.addView(button("安裝 APK",R.drawable.ic_open,()->{detail.dismiss();operate(i);}));
        else if(i.state==DONE&&video(i))f.addView(button("播放影片",R.drawable.ic_play,()->{detail.dismiss();operate(i);}));
        if(i.http() && !i.cloud && !i.streaming() && (i.state==PAUSED || i.state==RESTART || i.state==ERROR) && !i.staged){
            f.addView(button("更新下載連結",R.drawable.ic_paste,()->{detail.dismiss();new Forms(this).replace(i);}));
        }
        if(i.canSetPlan())f.addView(button("調整連線數",R.drawable.ic_settings,()->{detail.dismiss();new Forms(this).connections(i);}));
        if(i.canRelax())f.addView(button("寬鬆續傳",R.drawable.ic_play,()->{detail.dismiss();resumeVideo(i);}));
        if(i.state==RESTART)f.addView(button("重新檢查續傳",R.drawable.ic_retry,()->{detail.dismiss();app.act(i.id,"resume");}));
        if(i.state==ERROR && !i.staged)f.addView(button("從頭下載",R.drawable.ic_retry,()->{detail.dismiss();restart(i);}));
        if(i.state!=SAVING){
            var del=button(i.state==DONE||i.cloud?"移除紀錄":"取消下載",0,()->{
                detail.dismiss();
                if(i.state==DONE&&!i.cloud){removeCompleted(i);return;}
                new MaterialAlertDialogBuilder(this).setTitle("移除這筆任務？")
                  .setMessage(i.cloud?"只移除手機紀錄，VPS 任務與檔案會保留。":i.state==DONE?"下載的檔案會保留。":"未完成的資料會一同刪除。")
                  .setNegativeButton("返回",null).setPositiveButton("移除",(v,w)->app.act(i.id,i.cloud?"remove":"cancel")).show();
            });
            del.setBackgroundTintList(ColorStateList.valueOf(col(R.color.sheet)));del.setTextColor(col(R.color.red));f.addView(del);
        }
        detail=dialog(i.name,f,null,null);
    }
}

