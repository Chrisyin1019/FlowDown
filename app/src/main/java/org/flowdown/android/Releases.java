// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import org.json.*;
import java.io.*;
import java.net.*;
import java.security.*;
import java.util.Locale;

/** Fetch a public GitHub release. Never attach WebView cookies, account tokens or a mirror. */
final class Releases {
    static final String REPOSITORY="org.flowdown.android.UPDATE_REPOSITORY";
    static final int MAX_APK=256*1024*1024;
    static final class Invalid extends IOException {
        Invalid(String message){super(message);}
    }
    record Release(String version,String notes,String url,String digest,long size){}
    interface Progress { void update(long written)throws IOException; }
    private volatile HttpURLConnection active;
    private volatile boolean stopped;
    void stop(){
        stopped=true;
        HttpURLConnection c=active;
        if(c!=null)new Thread(c::disconnect,"update-disconnect").start();
    }
    void check()throws InterruptedIOException{
        if(stopped||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
    }
    static String api(String repo)throws Invalid{
        if(repo==null||!repo.matches("[a-zA-Z0-9-]{1,39}/[a-zA-Z0-9_-][a-zA-Z0-9._-]{0,99}"))
            throw new Invalid("未設定有效的 GitHub 儲存庫");
        return "https://api.github.com/repos/"+repo+"/releases/latest";
    }
    static int compare(String left,String right)throws Invalid{
        for(String v:new String[]{left,right})if(v==null||!v.matches("\\d{1,8}\\.\\d{1,8}\\.\\d{1,8}"))
            throw new Invalid("不支援這個版本格式");
        String[] a=left.split("\\."),b=right.split("\\.");
        for(int i=0;i<3;i++){
            int c=Integer.compare(Integer.parseInt(a[i]),Integer.parseInt(b[i]));
            if(c!=0)return c;
        }
        return 0;
    }
    static Release parse(String repo,JSONObject json)throws Invalid{
        api(repo);
        String tag=json.optString("tag_name","");
        if(json.optBoolean("draft",true)||json.optBoolean("prerelease",true)||!tag.startsWith("v"))
            throw new Invalid("找不到正式版本");
        String version=tag.substring(1);
        compare(version,version);
        String name="FlowDown-"+version+".apk";
        String url="https://github.com/"+repo+"/releases/download/"+tag+"/"+name;
        JSONArray assets=json.optJSONArray("assets");
        for(int i=0;assets!=null&&i<assets.length();i++){
            JSONObject asset=assets.optJSONObject(i);
            if(asset==null||!name.equals(asset.optString("name"))||!"uploaded".equals(asset.optString("state")))continue;
            String digest=asset.optString("digest","");
            long size=asset.optLong("size",-1);
            if(!url.equals(asset.optString("browser_download_url"))||size<1||size>MAX_APK||
                !digest.matches("sha256:[a-fA-F0-9]{64}"))throw new Invalid("GitHub 安裝檔資訊不完整，請稍後再試");
            String notes=json.optString("body","").replaceAll("(?m)^#+\\s*","").replace("**","").trim();
            if(notes.length()>600)notes=notes.substring(0,600)+"…";
            return new Release(version,notes,url,digest.substring(7),size);
        }
        throw new Invalid("正式版尚未提供可下載的 APK");
    }
    static boolean trusted(URL url){
        if(!url.getProtocol().equals("https")||url.getUserInfo()!=null||url.getPort()!=-1&&url.getPort()!=443)return false;
        return switch(url.getHost().toLowerCase(Locale.ROOT)){
            case "api.github.com","github.com","release-assets.githubusercontent.com",
                    "objects.githubusercontent.com","github-releases.githubusercontent.com" -> true;
            default -> false;
        };
    }
    private HttpURLConnection open(String url)throws IOException{
        URL target=new URL(url);
        for(int i=0;i<6;i++){
            check();
            if(!trusted(target))throw new Invalid("更新連結不是 GitHub 官方站點");
            HttpURLConnection c=(HttpURLConnection)target.openConnection();
            active=c;
            boolean keep=false;
            try{
                check();
                c.setUseCaches(false);c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(10000);c.setReadTimeout(18000);
                c.setRequestProperty("User-Agent","FlowDown-Android");
                c.setRequestProperty("Accept-Encoding","identity");
                int code=c.getResponseCode();
                if(code==200){keep=true;return c;}
                if(code==301||code==302||code==303||code==307||code==308){
                    String location=c.getHeaderField("Location");
                    if(location==null)throw new Invalid("更新連結已失效");
                    target=new URL(target,location);continue;
                }
                if(code==403||code==429)throw new Invalid("GitHub 暫時限制請求，請稍後再試");
                throw new Invalid("GitHub 回應 HTTP "+code);
            }finally{if(!keep)c.disconnect();}
        }
        throw new Invalid("更新連結轉址次數過多");
    }
    Release latest(String repo)throws IOException{
        HttpURLConnection c=open(api(repo));
        try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[16384];
            for(int n;(n=in.read(b))!=-1;){
                check();if(out.size()+n>1024*1024)throw new Invalid("更新說明過大");
                out.write(b,0,n);
            }
            check();return parse(repo,new JSONObject(out.toString("UTF-8")));
        }catch(JSONException e){throw new Invalid("無法讀取 GitHub 版本資料");}
        finally{c.disconnect();active=null;}
    }
    void download(Release release,File dest,Progress progress)throws IOException{
        HttpURLConnection c=open(release.url);
        try(InputStream in=c.getInputStream()){
            receive(release,dest,progress,in);
        }finally{c.disconnect();active=null;}
    }
    void receive(Release release,File dest,Progress progress,InputStream in)throws IOException{
        boolean success=false;
        try{
            MessageDigest md=MessageDigest.getInstance("SHA-256");
            long written=0;
            try(FileOutputStream out=new FileOutputStream(dest)){
                byte[] b=new byte[65536];
                for(int n;(n=in.read(b))!=-1;){
                    check();
                    if((written+=n)>release.size)throw new Invalid("安裝檔大小不符，已停止下載");
                    out.write(b,0,n);md.update(b,0,n);progress.update(written);
                }
                out.getFD().sync();
            }
            check();
            StringBuilder hex=new StringBuilder();
            for(byte b:md.digest())hex.append(String.format(Locale.ROOT,"%02x",b&255));
            if(written!=release.size||!release.digest.equalsIgnoreCase(hex.toString()))
                throw new Invalid("安裝檔不完整或校驗失敗，請重新下載");
            success=true;
        }catch(NoSuchAlgorithmException e){throw new AssertionError(e);}
        finally{if(!success)dest.delete();}
    }
}
