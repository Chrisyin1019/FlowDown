// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import android.annotation.SuppressLint;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.*;
import android.webkit.*;
import android.widget.*;
import androidx.activity.OnBackPressedCallback;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import java.net.URI;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/** The address and media controls stay outside the untrusted document. */
final class Browser {
    final LinearLayout container;
    private final MainActivity a;
    private PlayerCapture player;
    private final LinearLayout dock;
    private final FrameLayout stage;
    private final EditText address;
    private final ImageView site,refresh,back,forward;
    private final MaterialButton media;
    private final MaterialButton engine;
    private final ScrollView home;
    private final LinearProgressIndicator progress;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final AtomicInteger pending=new AtomicInteger();
    // WebView calls stay on main. Parse snapshots and merge request events in order off the UI thread.
    private static final java.util.concurrent.Executor capture=
        java.util.concurrent.Executors.newSingleThreadExecutor();
    private MediaPage snapshot;
    private WebView web;
    private View fullscreen;
    private WebChromeClient.CustomViewCallback custom;
    private boolean active,loading,ready,scanning,clearing;
    private String current="",cutoff="0";
    private volatile MediaFinder finder;
    private MediaPicker live;
    private boolean manual;
    private boolean shortPost;
    private String requestedPost="";
    private ConnectionPlan pagePlan;
    private ConnectionPlan connections(){
        return pagePlan!=null?pagePlan:ConnectionPlan.defaults(a.app.settings);
    }
    private final OnBackPressedCallback onBack=new OnBackPressedCallback(false){
        @Override public void handleOnBackPressed(){
            if(fullscreen!=null)exitVideo();
            else if(address.hasFocus())cancelEdit();
            else if(web!=null && web.canGoBack())web.goBack();
            else if(web!=null)closePage();
            else a.downloads();
        }
    };

    Browser(MainActivity a){
        this.a=a;
        player=new PlayerCapture(a,this::scanNow);
        container=a.box(false);
        container.setFocusableInTouchMode(true);
        a.getOnBackPressedDispatcher().addCallback(a,onBack);
        LinearLayout top=a.box(true);
        top.setPadding(a.d(12),a.d(8),a.d(4),a.d(7));
        LinearLayout bar=a.box(true);bar.setBackground(a.round(R.color.nav,26));
        site=a.icon(R.drawable.ic_globe,R.color.muted,10);
        bar.addView(site,a.d(40),a.d(40));
        address=new EditText(a);
        address.setSingleLine();address.setBackground(null);a.pad(address,0,0);
        address.setHint("搜尋或輸入網址");address.setContentDescription("搜尋或輸入網址");
        address.setTextColor(a.col(R.color.ink));address.setHintTextColor(a.col(R.color.muted));
        address.setTextSize(16);address.setSelectAllOnFocus(true);address.setSaveEnabled(false);
        address.setTextDirection(View.TEXT_DIRECTION_LTR);
        address.setInputType(InputType.TYPE_CLASS_TEXT);
        address.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        address.setImeOptions(EditorInfo.IME_ACTION_GO|EditorInfo.IME_FLAG_NO_EXTRACT_UI|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        address.setOnEditorActionListener((v,id,event)->{
            if(id!=EditorInfo.IME_ACTION_GO && id!=EditorInfo.IME_ACTION_SEARCH && (event==null||event.getKeyCode()!=KeyEvent.KEYCODE_ENTER))return false;
            if(event==null||event.getAction()==KeyEvent.ACTION_DOWN)submit(a.val(address));return true;
        });
        bar.addView(address,a.flex());
        refresh=a.action(R.drawable.ic_paste,"貼上並開啟",()->{
            if(address.hasFocus()){submit(a.val(address));return;}
            if(web==null){paste();return;}
            if(loading){web.stopLoading();loading=false;showControls();}
            else web.reload();
        });
        bar.addView(refresh);
        address.setOnFocusChangeListener((v,edit)->{
            if(edit){address.setText(current);address.selectAll();}
            showControls();
        });
        site.setOnClickListener(v->{
            if(web==null||address.hasFocus()){address.requestFocus();a.getSystemService(InputMethodManager.class).showSoftInput(address,0);}
            else siteInfo();
        });
        top.addView(bar,a.flex());top.addView(a.action(R.drawable.ic_more,"瀏覽器選單",this::menu));
        container.addView(top,-1,-2);
        progress=new LinearProgressIndicator(a);progress.setTrackThickness(a.d(2));
        progress.setIndicatorColor(a.col(R.color.blue));progress.setTrackColor(a.col(R.color.line));
        container.addView(progress,-1,a.d(2));
        stage=new FrameLayout(a);container.addView(stage,new LinearLayout.LayoutParams(-1,0,1));
        home=new ScrollView(a);home.setFillViewport(true);
        LinearLayout welcome=a.box(false);welcome.setGravity(Gravity.CENTER);a.pad(welcome,22,18);
        ImageView art=new ImageView(a);art.setImageResource(R.drawable.browser_art);
        welcome.addView(art,a.d(226),a.d(160));a.gap(welcome,14);
        TextView heading=a.text("搜尋網頁，找出媒體",23,R.color.ink,true);
        heading.setGravity(Gravity.CENTER);welcome.addView(heading);a.gap(welcome,10);
        TextView hint=a.text("登入網站後播放影片或捲動頁面，\n再點下方的媒體數量選擇下載。",16,R.color.muted,false);
        hint.setGravity(Gravity.CENTER);hint.setLineSpacing(a.d(4),1);welcome.addView(hint);
        a.gap(welcome,20);
        var paste=a.button("貼上並開啟",R.drawable.ic_paste,this::paste);
        paste.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);paste.setTextSize(16);
        paste.setMinHeight(a.d(58));welcome.addView(paste,-2,-2);
        engine=new MaterialButton(a,null,com.google.android.material.R.attr.borderlessButtonStyle);
        engine.setAllCaps(false);engine.setTextColor(a.col(R.color.deep));engine.setMinHeight(a.d(48));
        engine.setIconResource(R.drawable.ic_search);engine.setIconSize(a.d(20));
        engine.setIconTint(android.content.res.ColorStateList.valueOf(a.col(R.color.deep)));
        engine.setOnClickListener(v->new Forms(a).searchEngine());a.gap(welcome,6);welcome.addView(engine,-2,-2);
        home.addView(welcome);stage.addView(home,-1,-1);
        dock=a.box(true);a.pad(dock,12,6);
        back=a.action(R.drawable.ic_back,"上一頁",()->{if(web!=null&&web.canGoBack())web.goBack();});
        forward=a.action(R.drawable.ic_back,"下一頁",()->{if(web!=null&&web.canGoForward())web.goForward();});
        forward.setRotation(180);
        dock.addView(back);dock.addView(forward);dock.addView(new Space(a),a.d(12),1);
        media=a.button("",R.drawable.ic_download,this::pick);
        media.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        media.setIconSize(a.d(22));media.setTextSize(15);media.setInsetTop(0);media.setInsetBottom(0);
        media.setMinHeight(a.d(48));a.pad(media,8,4);
        dock.addView(media,a.flex());container.addView(dock,-1,-2);
        showControls();counts();
    }
    void typing(boolean visible){dock.setVisibility(visible?View.GONE:View.VISIBLE);}
    private void paste(){
        ClipboardManager clipboard=a.getSystemService(ClipboardManager.class);
        ClipData data=clipboard.getPrimaryClip();
        CharSequence text=data==null||data.getItemCount()==0?null:data.getItemAt(0).getText();
        if(text==null){a.app.toast("剪貼簿沒有文字");return;}
        submit(Links.parse(text.toString()));
    }
    private void submit(String text){
        String link=Search.resolve(text,a.app.settings.optInt("search"),a.app.settings.optString("searchUrl"));
        if(link.isEmpty()){
            if(!address.hasFocus()){address.requestFocus();address.setText(text);}
            address.setError("請輸入關鍵字或有效的 HTTP、HTTPS 網址");return;
        }
        open(link,null);
    }
    private void cancelEdit(){
        container.requestFocus();
        a.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(address.getWindowToken(),0);
    }
    static String normalize(String text){
        String link=text.trim();
        if(link.isEmpty()||link.contains("\\")||link.matches("(?s).*\\p{Cf}.*"))return "";
        if(!link.contains("://"))link="https://"+link;
        try{
            URI u=Links.validate(link);
            if(!u.getScheme().matches("(?i)https?"))return "";
            return u.getScheme().toLowerCase(Locale.ROOT)+u.toASCIIString().substring(u.getScheme().length());
        }catch(Exception e){return "";}
    }
    void open(String value,ConnectionPlan plan){
        navigate(value,"",plan);
    }
    void openPost(String value,ConnectionPlan plan){
        String post=Douyin.postUrl(value);
        if(!post.isEmpty())navigate(post,post,plan);
    }
    private void navigate(String value,String post,ConnectionPlan plan){
        String url=normalize(value);
        shortPost=Links.tiktok(url)&&url.equals(Links.tiktokPlayer(url));
        if(url.isEmpty()){address.requestFocus();address.setText(value);address.setError("請輸入有效的 HTTP 或 HTTPS 網址");return;}
        if(clearing){a.app.toast("正在清除網站資料，請稍候");return;}
        cancelEdit();
        if(web==null){
            try{initWeb();}catch(RuntimeException e){closePage();a.app.toast("無法啟動瀏覽器，請更新 Android System WebView");return;}
        }
        ConnectionPlan defaults=ConnectionPlan.defaults(a.app.settings);
        pagePlan=plan!=null && (plan.limit!=defaults.limit||plan.automatic!=defaults.automatic)?plan:null;
        requestedPost=post;
        reset(url);
        home.setVisibility(View.GONE);web.requestFocus();web.loadUrl(url);
    }
    private void showControls(){
        boolean editing=address.hasFocus();
        if(!editing){
            String label=current;
            try{if(!current.isEmpty())label=URI.create(current).getRawAuthority();}catch(Exception ignored){}
            address.setText(label);address.setSelection(0);
        }
        boolean secure=current.startsWith("https:");
        engine.setText(a.getString(R.string.search_engine,Search.name(a.app.settings.optInt("search"),a.app.settings.optString("searchUrl"))));
        site.setImageResource(editing||current.isEmpty()?R.drawable.ic_search:secure?R.drawable.ic_lock:R.drawable.ic_warning);
        site.setColorFilter(a.col(!editing&&!secure&&!current.isEmpty()?R.color.red:R.color.muted));
        site.setContentDescription(editing||current.isEmpty()?"搜尋或輸入網址":secure?"HTTPS 網站資訊":"未加密的 HTTP 連線");
        refresh.setImageResource(editing?R.drawable.ic_back:web==null?R.drawable.ic_paste:loading?R.drawable.ic_close:R.drawable.ic_retry);
        refresh.setRotation(editing?180:0);
        refresh.setContentDescription(editing?"前往":web==null?"貼上網址":loading?"停止載入":"重新整理");
        back.setEnabled(web!=null&&web.canGoBack());forward.setEnabled(web!=null&&web.canGoForward());
        back.setAlpha(back.isEnabled()?1:.36f);forward.setAlpha(forward.isEnabled()?1:.36f);
        progress.setVisibility(loading?View.VISIBLE:View.INVISIBLE);
    }
    private void siteInfo(){
        String origin=WebSession.origin(current);
        new MaterialAlertDialogBuilder(a).setTitle("網站資訊").setMessage(origin+
            (origin.startsWith("https:")?"\n\n連線使用 HTTPS。":"\n\n連線未加密，請勿輸入帳號或密碼。")+
            "\n瀏覽器使用系統網路，下載同一網站的媒體時會沿用登入狀態。").setPositiveButton("關閉",null).show();
    }
    private void menu(){
        new MaterialAlertDialogBuilder(a).setTitle("瀏覽器").setItems(
            new String[]{"偵測說明","關閉網頁","清除網站資料","清除舊資源並重新偵測","搜尋引擎"},(dialog,which)->{
                if(which==4)new Forms(a).searchEngine();
                if(which==0)help();
                if(which==1)closePage();
                if(which==2)clear();
                if(which==3 && web!=null && finder!=null){
                    String url=current;
                    reset(url);
                    observeFromNow();
                }
            }).setNegativeButton("取消",null).show();
    }
    private void help(){
        new MaterialAlertDialogBuilder(a).setTitle("自動偵測媒體")
            .setMessage("在網址列開啟網頁。需要登入時，請先核對網站和 HTTPS 連線。\n\n先按播放，等畫面出現後再點下方的媒體數量。只顯示目前的播放器，切換影片時會替換舊項目。若顯示「儲存影片」，請留在網頁直到完成。支援一般影片、圖片與未加密的 HLS 點播。只有暫存網址、直播或受保護的影片可能無法下載。\n\n瀏覽使用系統網路，下載時可另選 Proxy。只下載你有權儲存的內容。")
            .setPositiveButton("知道了",null).show();
    }
    private void clear(){
        new MaterialAlertDialogBuilder(a).setTitle("清除網站資料？")
            .setMessage("將關閉網頁並清除內建瀏覽器的 Cookie、網站儲存空間與快取。需要登入的下載可能中斷，已下載的檔案會保留。")
            .setNegativeButton("取消",null).setPositiveButton("清除",(d,w)->{
                if(WebView.getCurrentWebViewPackage()==null){a.app.toast("找不到 Android System WebView");return;}
                clearing=true;
                if(web==null)initWeb();
                web.clearCache(true);web.clearFormData();closePage();
                WebStorage.getInstance().deleteAllData();
                CookieManager.getInstance().removeAllCookies(ok->{
                    clearing=false;a.app.toast("已清除網站資料");
                });
            }).show();
    }
    private void counts(){
        int videos=snapshot==null?0:snapshot.videos.size(),images=snapshot==null?0:snapshot.images.size();
        boolean outside=!requestedPost.isEmpty()&&finder==null;
        String label=outside?"已離開原作品":("影片 "+videos+"   圖片 "+images);
        if(label.contentEquals(media.getText()))return;
        boolean found=videos+images>0;
        int color=a.col(found?R.color.onblue:R.color.deep);
        media.setText(label);media.setContentDescription(outside?label:"選擇下載，影片 "+videos+"，圖片 "+images);
        media.setBackgroundTintList(android.content.res.ColorStateList.valueOf(a.col(found?R.color.blue:R.color.sky)));
        media.setTextColor(color);media.setIconTint(android.content.res.ColorStateList.valueOf(color));
        if(videos+images==1 && media.isShown())media.announceForAccessibility("已找到媒體，點下方數量選擇下載");
    }
    private void pick(){
        if(!requestedPost.isEmpty()&&(web==null||!requestedPost.equals(Douyin.postUrl(web.getUrl())))){
            a.app.toast("網頁已離開原作品，已停止偵測。可按上一頁，或在網址列開啟新網頁。");return;
        }
        if(finder==null||snapshot==null){help();return;}
        if(live!=null)return;
        MediaPicker picker=new MediaPicker(a,null,"",connections());
        live=picker;
        picker.listen(player,()->{manual=true;scanNow();},()->{
            if(live==picker){live=null;manual=false;}
        });
        picker.show(snapshot);
        scanNow();
    }

    private void reset(String url){
        player.reset();
        if(live!=null){live.close();live=null;}
        manual=false;scanning=false;
        main.removeCallbacks(scan);
        current=url;cutoff="0";ready=false;
        // The site may autoplay a recommendation after redirecting away from a missing post.
        boolean outside=!requestedPost.isEmpty()&&!requestedPost.equals(Douyin.postUrl(url));
        finder=outside||WebSession.origin(url).isEmpty()?null:new MediaFinder(url);
        snapshot=finder==null?null:new MediaPage(url);
        counts();showControls();
    }
    private void schedule(){
        main.removeCallbacks(scan);
        if(active&&ready&&web!=null&&finder!=null)main.postDelayed(scan,live!=null?500:900);
    }
    private void scanNow(){
        main.removeCallbacks(scan);
        if(!scanning)main.post(scan);
    }
    private void observeFromNow(){
        MediaFinder target=finder;
        web.evaluateJavascript("performance.now()",value->{
            if(finder!=target)return;
            if(value!=null&&value.matches("[0-9]{1,14}(\\.[0-9]{1,22})?"))cutoff=value;
            ready=true;scanNow();
        });
    }
    private final Runnable scan=()->{
        MediaFinder target=finder;
        if(!active||!ready||web==null||target==null||scanning)return;
        scanning=true;
        web.evaluateJavascript(MediaFinder.SNAPSHOT.replace("MIN_TIME",cutoff),value->{
            if(finder!=target)return;
            if(!active||web==null||!current.equals(web.getUrl())){
                scanning=false;schedule();return;
            }
            capture.execute(()->{
                if(finder!=target)return;
                target.collect(value);
                MediaPage next=target.copy();
                main.post(()->{
                    if(finder!=target)return;
                    scanning=false;
                    if(active&&web!=null&&current.equals(web.getUrl())){
                        player.decorate(next);
                        next.matchPoster(requestedPost.contains("/video/"));
                        snapshot=next;counts();
                        if(live!=null)live.update(next,manual);
                        manual=false;
                    }
                    schedule();
                });
            });
        });
    };
    @SuppressLint("SetJavaScriptEnabled")
    private void initWeb(){
        web=new WebView(a);
        web.setSaveEnabled(false);web.setBackgroundColor(Color.WHITE);
        WebSettings settings=web.getSettings();
        settings.setAllowContentAccess(false);settings.setAllowFileAccess(false);
        settings.setJavaScriptEnabled(true);settings.setDomStorageEnabled(true);
        settings.setSafeBrowsingEnabled(true);settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setBuiltInZoomControls(true);settings.setDisplayZoomControls(false);
        settings.setUseWideViewPort(true);settings.setLoadWithOverviewMode(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        player.install(web);
        final boolean early;
        if(WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)){
            WebViewCompat.addDocumentStartJavaScript(web,PlayerObserver.INSTALL,java.util.Collections.singleton("*"));
            early=true;
        }else early=false;
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){
                String link=request.getUrl().toString();
                if(request.isForMainFrame()&&request.hasGesture()&&!request.isRedirect())pagePlan=null;
                if(shortPost&&request.isForMainFrame()){
                    String playerUrl=Links.tiktokPlayer(link);
                    if(!playerUrl.equals(link)){
                        shortPost=false;view.loadUrl(playerUrl);return true;
                    }
                }
                if(!WebSession.origin(link).isEmpty())return false;
                if(request.isForMainFrame())a.app.toast("僅支援 HTTP 與 HTTPS 網頁");
                return true;
            }
            @Override public void onPageStarted(WebView view,String url,Bitmap favicon){
                if(view!=web)return;
                loading=true;reset(url);
            }
            @Override public void onPageCommitVisible(WebView view,String url){
                if(view==web&&url.equals(current)){
                    if(!early)view.evaluateJavascript(PlayerObserver.INSTALL,null);
                    ready=true;scanNow();
                }
            }
            @Override public void doUpdateVisitedHistory(WebView view,String url,boolean reload){
                if(view!=web)return;
                if(!url.equals(current) && !WebSession.origin(url).isEmpty()){
                    boolean sameDocument=ready && WebSession.origin(url).equals(WebSession.origin(current));
                    reset(url);
                    if(sameDocument)observeFromNow();
                }
                showControls();
            }
            @Override public void onPageFinished(WebView view,String url){
                if(view!=web || !url.equals(view.getUrl()))return;
                if(shortPost){
                    String playerUrl=Links.tiktokPlayer(url);
                    shortPost=false;
                    if(!playerUrl.equals(url)){view.loadUrl(playerUrl);return;}
                }
                if(!current.equals(url))reset(url);
                if(!early)view.evaluateJavascript(PlayerObserver.INSTALL,null);
                loading=false;ready=true;showControls();schedule();
            }
            @Override public void onReceivedError(WebView view,WebResourceRequest request,WebResourceError error){
                if(view!=web||!request.isForMainFrame())return;
                loading=false;showControls();
                a.app.toast(error.getErrorCode()==ERROR_FAILED_SSL_HANDSHAKE?"無法驗證網站的 HTTPS 連線":"無法載入網頁，請檢查網路或網址");
            }
            @Override public void onReceivedHttpError(WebView view,WebResourceRequest request,WebResourceResponse response){
                MediaFinder target=finder;
                if(view!=web||target==null||request.isForMainFrame()||!"GET".equals(request.getMethod()))return;
                String url=request.getUrl().toString();
                if(url.length()>8192)return;
                capture.execute(()->{if(finder==target)target.failed(url);});
            }
            @Override public boolean onRenderProcessGone(WebView view,RenderProcessGoneDetail detail){
                if(view==web){closePage();a.app.toast("網頁已停止回應，請重新開啟");}
                return true;
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request){
                MediaFinder target=finder;
                if(target==null||request.isForMainFrame()||!"GET".equals(request.getMethod()))return null;
                String url=request.getUrl().toString();
                if(url.length()>8192||!url.startsWith("http"))return null;
                String dest=request.getRequestHeaders().get("Sec-Fetch-Dest");
                String accept=request.getRequestHeaders().get("Accept");
                if(accept==null||accept.length()>256)accept="";
                accept=accept.toLowerCase(Locale.ROOT);
                if(!"image".equals(dest)&&!accept.startsWith("image/"))return null;
                if(pending.incrementAndGet()>128){pending.decrementAndGet();return null;}
                capture.execute(()->{
                    try{if(finder==target)target.image(url);}
                    finally{pending.decrementAndGet();}
                });
                return null;
            }
        });
        web.setWebChromeClient(new WebChromeClient(){
            @Override public void onProgressChanged(WebView view,int percent){
                if(view==web)progress.setProgress(percent);
            }
            @Override public boolean onConsoleMessage(ConsoleMessage message){return true;}
            @Override public void onShowCustomView(View view,CustomViewCallback callback){
                if(!active||fullscreen!=null){callback.onCustomViewHidden();return;}
                fullscreen=view;custom=callback;view.setBackgroundColor(Color.BLACK);
                a.addContentView(view,new ViewGroup.LayoutParams(-1,-1));
            }
            @Override public void onHideCustomView(){exitVideo();}
        });
        web.setDownloadListener((url,agent,disposition,mime,size)->{
            if(!active)return;
            if(!requestedPost.isEmpty()&&(web==null||!requestedPost.equals(Douyin.postUrl(web.getUrl()))))return;
            String origin=WebSession.origin(current);
            if(origin.isEmpty())origin=WebSession.origin(url);
            String link=MediaHttp.resolve(origin,url);
            if(link.isEmpty()){a.app.toast("此連結無法直接下載");return;}
            final Item job=new Item();job.url=link;job.pageOrigin=origin;
            job.hls=MediaPage.kind(link,mime==null?"":mime)==MediaPage.Kind.HLS;
            job.video=job.hls||MediaPage.kind(link,mime==null?"":mime)==MediaPage.Kind.VIDEO;
            if(job.video)connections().apply(job);
            else job.limit=1;
            job.autoName=!job.hls;
            job.name=job.hls?Links.clean(Links.name(link).replaceFirst("(?i)\\.m3u8$","")+".ts"):
                    DownloadName.suggest(link,link,disposition,mime);
            com.google.android.material.checkbox.MaterialCheckBox route=new com.google.android.material.checkbox.MaterialCheckBox(a);
            route.setText(R.string.browser_proxy);
            LinearLayout options=a.box(false);a.pad(options,24,0);
            if(!a.app.settings.optString("proxy").isEmpty())options.addView(route);
            new MaterialAlertDialogBuilder(a).setTitle("下載檔案？")
                .setMessage(job.name+"\n"+WebSession.origin(link)+(size>0?"\n"+Ui.bytes(size):""))
                .setView(options).setNegativeButton("取消",null)
                .setPositiveButton("下載",(d,w)->{job.proxy=route.isChecked();a.submit(job);}).show();
        });
        stage.addView(web,-1,-1);
    }
    private void exitVideo(){
        if(fullscreen==null)return;
        if(fullscreen.getParent() instanceof ViewGroup parent)parent.removeView(fullscreen);
        fullscreen=null;
        var callback=custom;custom=null;callback.onCustomViewHidden();
    }
    void active(boolean on){
        onBack.setEnabled(on);
        if(on==active){if(on)showControls();return;}
        active=on;
        if(on){showControls();if(web!=null)web.onResume();schedule();}
        else{
            exitVideo();main.removeCallbacks(scan);
            if(address.hasFocus())cancelEdit();
            if(web!=null){
                web.evaluateJavascript("document.querySelectorAll('video,audio').forEach(m=>m.pause())",null);
                web.onPause();
            }
        }
    }
    private void closePage(){
        cancelEdit();destroy();home.setVisibility(View.VISIBLE);loading=false;requestedPost="";pagePlan=null;reset("");
    }
    void destroy(){
        player.destroy();
        if(live!=null){live.close();live=null;}
        exitVideo();main.removeCallbacks(scan);finder=null;snapshot=null;ready=false;
        if(web!=null){
            WebView old=web;web=null;stage.removeView(old);old.destroy();
        }
    }
}
