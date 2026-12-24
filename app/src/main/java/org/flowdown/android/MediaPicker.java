// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.tabs.TabLayout;
import java.util.*;
import java.util.concurrent.*;

final class MediaPicker {
    private final MainActivity a;
    private final AlertDialog parent;
    private final String proxy;
    private final ConnectionPlan connections;
    private final Set<MediaPage.Entry> selected=new LinkedHashSet<>();
    private final Map<MediaPage.Entry,MaterialCheckBox> visible=new LinkedHashMap<>();
    private final ExecutorService previews=Executors.newFixedThreadPool(2);
    private AlertDialog dialog;
    private MediaPage page;
    private LinearLayout list;
    private MaterialButton selectAll;
    private boolean photos,submitted;
    private int position;
    private volatile int generation;
    private TextView status;
    private TabLayout tabs;
    private TextView feedback,cap;
    private Runnable rescan,closed;
    private PlayerCapture player;
    private MaterialCheckBox route;
    private boolean userSwitched,interacted;
    private static final int PAGE=12;
    MediaPicker(MainActivity a,AlertDialog parent,String proxy,ConnectionPlan connections){
        this.a=a;this.parent=parent;this.proxy=proxy;this.connections=connections;
    }
    void listen(PlayerCapture player,Runnable rescan,Runnable closed){
        this.player=player;this.rescan=rescan;this.closed=closed;
    }
    void close(){if(dialog!=null)dialog.dismiss();}
    void update(MediaPage next,boolean manual){
        if(dialog==null||!dialog.isShowing()||!page.origin.equals(next.origin))return;
        boolean videos=!page.videos.equals(next.videos)||!page.playing.equals(next.playing)
            ||page.paused!=next.paused||!page.dimensions.equals(next.dimensions);
        boolean images=!page.images.equals(next.images);
        boolean coverChange=page.cover!=next.cover;
        if(!manual&&!videos&&!images&&page.limited==next.limited)return;
        boolean firstVideo=page.videos.isEmpty()&&!next.videos.isEmpty();
        boolean lost=selected.removeIf(e->!next.videos.contains(e)&&!next.images.contains(e));
        page=next;
        tabs.getTabAt(0).setText("影片 "+page.videos.size());
        tabs.getTabAt(1).setText("圖片 "+page.images.size());
        cap.setVisibility(page.limited?View.VISIBLE:View.GONE);
        if(lost)feedback.setText(R.string.media_changed);
        else if(manual)feedback.setText(videos||images?R.string.media_updated:R.string.media_current);
        else if(videos||images)feedback.setText(R.string.media_live);
        if(coverChange||page.cover!=null){
            photos=false;position=0;
            if(tabs.getSelectedTabPosition()!=0)tabs.getTabAt(0).select();
            else render(true);
        }else if(firstVideo && photos && !userSwitched && !interacted){
            tabs.getTabAt(0).select();
        }else if(photos?images:videos){
            position=Math.min(position,Math.max(0,(group().size()-1)/PAGE*PAGE));
            render(true);
        }else refresh();
    }
    void start(String url){
        boolean douyin=Douyin.accepts(url);
        LinearLayout form=a.box(false);
        form.addView(a.text(java.net.URI.create(url).getHost(),15,R.color.muted,false));
        a.gap(form,18);
        LinearProgressIndicator progress=new LinearProgressIndicator(a);
        progress.setIndeterminate(true);form.addView(progress,-1,-2);
        a.gap(form,14);
        TextView info=a.text("正在尋找影片與圖片…",15,R.color.ink,false);form.addView(info);
        parent.hide();
        AlertDialog wait=a.dialog(douyin?"解析抖音作品":"解析網頁",form,null,null);
        wait.getButton(-2).setText("取消");
        Future<?> work=a.app.io.submit(()->{
            try{
                MediaPage data=douyin?Douyin.scan(url,proxy,a.app.settings.optString("douyinApi"),
                    ()->a.runOnUiThread(()->{
                        if(wait.isShowing())info.setText("正在從抖音行動端比對原作品…");
                    })):
                    MediaPage.scan(url,proxy);
                if(data.images.isEmpty()&&data.videos.isEmpty())
                    throw new MediaHttp.Problem("沒有找到可下載的影片或圖片。需要登入或播放時，請改用內建瀏覽器。");
                a.runOnUiThread(()->{
                    if(!wait.isShowing()||a.isDestroyed()||a.isFinishing())return;
                    wait.setOnDismissListener(null);
                    wait.dismiss();show(data);
                });
            }catch(Exception ex){
                a.runOnUiThread(()->{
                    if(!wait.isShowing()||a.isDestroyed()||a.isFinishing())return;
                    progress.setVisibility(View.GONE);
                    info.setText(ex instanceof MediaHttp.Problem?ex.getMessage():"無法讀取網頁，請檢查網址、網路與 Proxy。");
                    wait.getButton(-2).setText("返回");
                    if(douyin){
                        Douyin.Unavailable problem=ex instanceof Douyin.Unavailable known?known:null;
                        wait.setTitle(problem!=null?problem.title:"無法讀取抖音作品");
                        info.setLineSpacing(a.d(3),1);
                        a.gap(form,16);
                        form.addView(a.button("重新解析",R.drawable.ic_retry,()->{
                            wait.setOnDismissListener(null);wait.dismiss();start(url);
                        }),-1,-2);
                        // WebView uses the system network. Never silently leave the selected proxy.
                        if(proxy.isEmpty()&&problem!=null&&!problem.post.isEmpty()){
                            if(problem.post.contains("/video/"))
                                info.append("\n\n可開啟作品頁，按播放後點下方的「影片」。");
                            form.addView(textButton("開啟作品頁",()->{
                                wait.setOnDismissListener(null);wait.dismiss();parent.dismiss();
                                a.browsePost(problem.post,connections);
                            }),-1,-2);
                            Intent nativePost=postIntent(problem.post);
                            if(nativePost!=null){
                                form.addView(textButton("用抖音 App 開啟",()->{
                                    try{a.startActivity(nativePost);}
                                    catch(ActivityNotFoundException|SecurityException unavailable){
                                        a.app.toast("無法開啟抖音，請改用作品頁");
                                    }
                                }),-1,-2);
                            }else{
                                form.addView(textButton("複製作品連結",()->{
                                    a.getSystemService(ClipboardManager.class).setPrimaryClip(
                                        ClipData.newPlainText("抖音作品",problem.post));
                                    if(android.os.Build.VERSION.SDK_INT<33)a.app.toast("已複製作品連結");
                                }),-1,-2);
                            }
                        }
                    }
                });
            }
        });
        wait.setOnDismissListener(v->{work.cancel(true);restore();});
    }
    private Intent postIntent(String post){
        // Only hand off the verified ID to an installed Douyin client, never the original share text.
        for(String pkg:new String[]{"com.ss.android.ugc.aweme","com.ss.android.ugc.aweme.lite"}){
            for(String link:new String[]{post,Douyin.appLink(post)}){
                if(link.isEmpty())continue;
                Intent intent=new Intent(Intent.ACTION_VIEW,Uri.parse(link)).setPackage(pkg);
                if(intent.resolveActivity(a.getPackageManager())!=null)return intent;
            }
        }
        return null;
    }
    private void restore(){
        if(parent!=null && !submitted && !a.isFinishing() && !a.isDestroyed())parent.show();
    }
    private MaterialButton textButton(String label,Runnable tap){
        MaterialButton b=new MaterialButton(a,null,com.google.android.material.R.attr.borderlessButtonStyle);
        b.setTextColor(a.col(R.color.blue));b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.TRANSPARENT));
        b.setText(label);b.setAllCaps(false);b.setMinWidth(0);b.setOnClickListener(v->tap.run());return b;
    }
    void show(MediaPage data){
        page=data;
        photos=page.videos.isEmpty()&&!page.images.isEmpty();
        if(page.videos.size()==1&&(rescan!=null||page.images.isEmpty()||page.cover!=null))
            selected.add(page.videos.get(0));
        else if(photos&&page.images.size()==1&&rescan==null)selected.add(page.images.get(0));
        LinearLayout form=a.box(false);
        String site=parent==null?WebSession.origin(page.origin):"";
        route=new MaterialCheckBox(a);
        if(!site.isEmpty()){
            TextView host=a.text(site.substring(0,site.length()-1),14,R.color.muted,false);
            host.setSingleLine();host.setEllipsize(TextUtils.TruncateAt.END);
            if(rescan!=null){
                LinearLayout source=a.box(true),details=a.box(false);details.addView(host);
                feedback=a.text("即時偵測中",13,R.color.green,false);
                feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
                a.gap(details,2);details.addView(feedback);
                source.addView(details,a.flex());
                source.addView(a.action(R.drawable.ic_retry,"重新整理資源",()->{
                    feedback.setText(R.string.media_scanning);rescan.run();
                }));
                form.addView(source);
            }else form.addView(host);
            if(!a.app.settings.optString("proxy").isEmpty()){
                route.setText(R.string.browser_proxy);form.addView(route);
            }
        }
        tabs=new TabLayout(a);
        tabs.setTabMode(TabLayout.MODE_FIXED);
        tabs.setBackgroundColor(Color.TRANSPARENT);
        tabs.addTab(tabs.newTab().setText("影片 "+page.videos.size()),!photos);
        tabs.addTab(tabs.newTab().setText("圖片 "+page.images.size()),photos);
        form.addView(tabs,-1,-2);
        LinearLayout controls=a.box(true);
        status=a.text("",14,R.color.muted,false);controls.addView(status,a.flex());
        selectAll=textButton("全選",()->{
            interacted=true;
            List<MediaPage.Entry> group=group();
            if(selected.containsAll(group))selected.removeAll(group);else selected.addAll(group);
            for(var entry:visible.entrySet())entry.getValue().setChecked(selected.contains(entry.getKey()));
            refresh();
        });
        controls.addView(selectAll);form.addView(controls);
        list=a.box(false);form.addView(list,-1,-2);
        cap=a.text("每類最多顯示 "+MediaPage.MAX+" 筆。",13,R.color.muted,false);
        form.addView(cap);cap.setVisibility(page.limited?View.VISIBLE:View.GONE);
        dialog=a.dialog("選擇下載項目",form,"下載",()->{
            if(selected.isEmpty())return;
            for(MediaPage.Entry e:selected)if(e.buffered){
                if(selected.size()!=1&&!(selected.size()==2&&selected.contains(page.cover))){
                    a.app.toast("請單獨儲存播放器影片，圖片可另外下載");return;
                }
                if(route.isChecked()){a.app.toast("影片已在瀏覽器內，請取消下載 Proxy 再儲存");return;}
                savePlayer(e);return;
            }
            List<Item> batch=new ArrayList<>();
            for(MediaPage.Entry e:selected){
                Item job=page.job(e,!proxy.isEmpty()||route.isChecked(),connections.limit,site);
                if(job.video)connections.apply(job);
                batch.add(job);
            }
            submitted=true;dialog.dismiss();if(parent!=null)parent.dismiss();a.submitBatch(batch);
        });
        dialog.setOnDismissListener(v->{generation++;previews.shutdownNow();if(closed!=null)closed.run();restore();});
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener(){
            public void onTabSelected(TabLayout.Tab tab){userSwitched=true;photos=tab.getPosition()==1;position=0;render();}
            public void onTabUnselected(TabLayout.Tab tab){}
            public void onTabReselected(TabLayout.Tab tab){}
        });
        render();
    }
    private void savePlayer(MediaPage.Entry video){
        Item cover=page.cover!=null&&selected.contains(page.cover)?page.job(page.cover,false,1,""):null;
        submitted=true;dialog.dismiss();player.save(video,cover);
    }
    private List<MediaPage.Entry> group(){
        if(page.cover!=null){
            List<MediaPage.Entry> entries=new ArrayList<>(page.videos);
            entries.add(page.cover);return entries;
        }
        return photos?page.images:page.videos;
    }
    private void refresh(){
        List<MediaPage.Entry> group=group();
        selectAll.setVisibility(group.size()<2?View.GONE:View.VISIBLE);
        selectAll.setText(selected.containsAll(group)?"取消全選":page.cover!=null?"全選":"全選"+(photos?"圖片":"影片"));
        status.setText(a.getString(R.string.media_selected,selected.size()));
        dialog.getButton(-1).setEnabled(!selected.isEmpty());
        boolean buffered=selected.stream().anyMatch(e->e.buffered);
        dialog.getButton(-1).setText(buffered?(selected.size()==1?"儲存影片":"儲存"):"下載");
    }
    private void render(){render(false);}
    private void render(boolean keepScroll){
        ScrollView scroll=(ScrollView)list.getParent().getParent();
        int y=keepScroll?scroll.getScrollY():0;
        generation++;list.removeAllViews();visible.clear();
        List<MediaPage.Entry> group=group();
        tabs.setVisibility(page.cover==null?View.VISIBLE:View.GONE);
        if(page.cover!=null&&page.publicPost){
            TextView title=a.text(page.cover.title,16,R.color.ink,true);
            title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);list.addView(title);
            a.gap(list,8);
            if(page.videos.isEmpty())list.addView(a.text("分享頁只提供封面，未取得影片。",14,R.color.muted,false));
        }
        if(group.isEmpty()){
            String hint=photos?"這個網頁沒有圖片":"這個網頁沒有影片";
            if(rescan!=null)hint=photos?"捲動網頁載入圖片後，清單會自動更新。":"還沒偵測到影片。請回網頁按播放，等畫面出現再查看。";
            a.gap(list,16);list.addView(a.text(hint,16,R.color.ink,false));
            a.gap(list,24);
        }
        int end=Math.min(group.size(),position+PAGE);
        LinearLayout line=null;
        for(int i=position;i<end;i++){
            MediaPage.Entry e=group.get(i);
            if(e==page.cover){
                coverRow(e);
            }else if(!photos){
                LinearLayout row=a.box(true);a.pad(row,0,8);
                boolean paired=page.cover!=null;
                ImageView play=a.icon(R.drawable.ic_play,R.color.blue,paired?12:7);
                if(paired)play.setBackground(a.round(R.color.sky,10));
                row.addView(play,a.d(paired?48:36),a.d(paired?48:36));
                if(paired)row.addView(new Space(a),a.d(12),1);
                LinearLayout text=a.box(false);
                TextView name=a.text(paired?"影片":e.title,16,R.color.ink,true);
                name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);text.addView(name);a.gap(text,3);
                boolean playing=e.url.equals(page.playing);
                String state=playing?(page.paused?"已播放 · ":"播放中 · ")+page.dimensions+" · ":"";
                TextView meta=a.text(paired&&page.publicPost?connections.label():state+e.host(),
                    13,playing?R.color.green:R.color.muted,playing);
                meta.setMaxLines(2);meta.setEllipsize(TextUtils.TruncateAt.END);text.addView(meta);
                row.addView(text,a.flex());
                row.addView(check(e,row),a.d(48),a.d(48));list.addView(row,-1,-2);
                if(e.buffered)list.addView(a.text("直接儲存播放器中的內容。請保持網頁開啟，暫時不要拖動進度。",14,R.color.muted,false));
                else if(player!=null){
                    list.addView(a.text(a.getString(R.string.video_connections,connections.label()),14,R.color.muted,false));
                    if(player.canSave(e))list.addView(textButton("改從播放器儲存",()->{
                        if(route.isChecked()){a.app.toast("請先取消下載 Proxy");return;}
                        savePlayer(e);
                    }));
                }
            }else{
                if(i%2==0){
                    line=a.box(true);a.gap(list,6);list.addView(line,-1,-2);
                }
                LinearLayout card=a.box(false);a.pad(card,3,2);
                FrameLayout image=new FrameLayout(a);image.setBackground(a.round(R.color.sky,14));image.setClipToOutline(true);
                ImageView preview=a.icon(R.drawable.ic_image,R.color.blue,30);
                image.addView(preview,-1,-1);
                MaterialCheckBox mark=check(e,card);
                mark.setBackground(a.round(R.color.paper,24));
                image.addView(mark,new FrameLayout.LayoutParams(a.d(44),a.d(44),Gravity.END|Gravity.TOP));
                card.addView(image,-1,a.d(100));a.gap(card,5);
                TextView name=a.text(e.title,13,R.color.ink,false);name.setSingleLine();name.setEllipsize(TextUtils.TruncateAt.MIDDLE);card.addView(name);
                line.addView(card,a.flex());
                if(i%2==0 && i==end-1)line.addView(new Space(a),a.flex());
                thumbnail(e,preview,generation,null);
            }
        }
        if(group.size()>PAGE){
            LinearLayout nav=a.box(true);
            MaterialButton prev=textButton("上一頁",()->{position-=PAGE;render();});
            MaterialButton next=textButton("下一頁",()->{position+=PAGE;render();});
            prev.setEnabled(position>0);next.setEnabled(end<group.size());nav.addView(prev);
            TextView count=a.text((position/PAGE+1)+" / "+((group.size()+PAGE-1)/PAGE),13,R.color.muted,false);
            count.setGravity(Gravity.CENTER);nav.addView(count,a.flex());nav.addView(next);list.addView(nav);
        }
        scroll.post(()->scroll.scrollTo(0,y));
        refresh();
    }
    private void coverRow(MediaPage.Entry e){
        if(!page.videos.isEmpty()){
            View line=new View(a);line.setBackgroundColor(a.col(R.color.line));list.addView(line,-1,a.d(1));
        }
        LinearLayout row=a.box(true);a.pad(row,0,10);
        ImageView preview=a.icon(R.drawable.ic_image,R.color.blue,12);
        preview.setBackground(a.round(R.color.sky,10));preview.setClipToOutline(true);
        row.addView(preview,a.d(48),a.d(60));row.addView(new Space(a),a.d(12),1);
        LinearLayout text=a.box(false);
        text.addView(a.text("封面",16,R.color.ink,true));a.gap(text,3);
        TextView detail=a.text("另存為圖片",13,R.color.muted,false);
        text.addView(detail);row.addView(text,a.flex());
        row.addView(check(e,row),a.d(48),a.d(48));list.addView(row,-1,-2);
        thumbnail(e,preview,generation,detail);
    }
    private MaterialCheckBox check(MediaPage.Entry e,View row){
        MaterialCheckBox box=new MaterialCheckBox(a);
        box.setChecked(selected.contains(e));
        box.setContentDescription(page.cover==null?"選取 "+e.title:e==page.cover?"選取封面":"選取影片");
        box.setOnCheckedChangeListener((v,on)->{
            interacted=true;
            if(on)selected.add(e);else selected.remove(e);
            refresh();
        });
        row.setOnClickListener(v->box.toggle());a.ripple(row);row.setFocusable(true);
        visible.put(e,box);return box;
    }
    private void thumbnail(MediaPage.Entry entry,ImageView view,int token,TextView detail){
        String origin=page.origin;
        String via=route.isChecked()?a.app.settings.optString("proxy"):proxy;
        previews.submit(()->{
            if(token!=generation)return;
            try(MediaHttp c=MediaHttp.open(origin,entry.url,via,
                    parent==null&&detail==null?a.app.session(WebSession.origin(origin)):null,0,"")){
                if(!c.type.startsWith("image/") && !c.type.equals("application/octet-stream"))return;
                byte[] raw=c.read(2*1024*1024);
                BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;
                BitmapFactory.decodeByteArray(raw,0,raw.length,options);
                if(options.outWidth<1||options.outHeight<1||Math.max(options.outWidth,options.outHeight)>32768)return;
                String dimensions=options.outWidth+" × "+options.outHeight;
                options.inJustDecodeBounds=false;options.inSampleSize=1;
                while(Math.max(options.outWidth,options.outHeight)/options.inSampleSize>480)options.inSampleSize*=2;
                Bitmap b=BitmapFactory.decodeByteArray(raw,0,raw.length,options);
                if(b==null)return;
                a.runOnUiThread(()->{
                    if(token!=generation||!dialog.isShowing()||a.isDestroyed())return;
                    if(detail!=null)detail.setText(dimensions);
                    view.setPadding(0,0,0,0);view.clearColorFilter();view.setScaleType(ImageView.ScaleType.CENTER_CROP);view.setImageBitmap(b);
                });
            }catch(Exception ignored){/* The link remains selectable without a thumbnail. */}
        });
    }
}
