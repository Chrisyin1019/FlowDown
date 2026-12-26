// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import org.json.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import static org.flowdown.android.Item.State.*;

final class Remote {
    private final URI endpoint;
    private final String secret;
    Remote(String rpc, String secret) {
        this.endpoint=Links.endpoint(rpc);
        if(secret.isEmpty()) throw new IllegalArgumentException();
        this.secret=secret;
    }
    static final class Rejected extends IOException {
        final boolean missing;
        Rejected(String message) { missing=message.contains("not found"); }
    }
    private Object call(String method,Object... args) throws Exception {
        JSONArray params=new JSONArray().put("token:"+secret);
        for(Object arg:args) params.put(arg);
        JSONObject body=new JSONObject().put("id","flow").put("jsonrpc","2.0")
                .put("method","aria2."+method).put("params",params);
        HttpURLConnection c=(HttpURLConnection)endpoint.toURL().openConnection(Proxy.NO_PROXY);
        try {
            c.setConnectTimeout(8000); c.setReadTimeout(10000);
            c.setInstanceFollowRedirects(false); c.setDoOutput(true);
            c.setRequestProperty("Content-Type","application/json");
            byte[] request=body.toString().getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(request.length);
            try(OutputStream out=c.getOutputStream()) {out.write(request);}
            int code=c.getResponseCode();
            if(code!=200 && code!=400) throw new Links.Status(code);
            try(InputStream in=code==200 ? c.getInputStream() : c.getErrorStream()) {
                if(in==null) throw new IOException();
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                byte[] buf=new byte[4096];
                for(int n;(n=in.read(buf))!=-1;) {
                    if(bytes.size()+n>65536) throw new IOException();
                    bytes.write(buf,0,n);
                }
                JSONObject res=new JSONObject(bytes.toString("UTF-8"));
                if(res.has("error")) throw new Rejected(res.getJSONObject("error").optString("message"));
                return res.get("result");
            }
        } finally {c.disconnect();}
    }
    void test() throws Exception {call("getVersion");}
    static boolean canPauseLocally(Item i){
        return !i.submitted && !i.busy && (i.state==QUEUED || i.state==WAITING);
    }
    JSONObject sync(Item job,String command) throws Exception {
        if(!job.submitted){
            // Reconcile a lost addUri response by GID before attempting a new submission.
            try{
                JSONObject current=status(job.remoteId);
                job.submitted=true;
                if(command.isEmpty())return current;
            }catch(Rejected ex){
                if(!ex.missing)throw ex;
                add(job.remoteId,job.url,job.plan().unprobed());
                job.submitted=true;
            }
        }
        if(!command.isEmpty())action(job.remoteId,command);
        return status(job.remoteId);
    }
    static void syncFailed(Item i,String command,Exception error,boolean online,long now){
        // Retry reads only. An interrupted pause/unpause must never replay on reconnect.
        boolean transport=error instanceof IOException && !(error instanceof Rejected)
                && !(error instanceof Links.Status) && !(error instanceof javax.net.ssl.SSLException);
        if(command.isEmpty() && transport && !online){
            i.speed=0;i.count=0;i.attempts=0;i.next=0;
            i.set(i.submitted?REMOTE:WAITING,"");
        }else if(command.isEmpty() && transport && i.submitted && i.attempts<3){
            // ConnectivityManager can already report the replacement network after a handover.
            i.speed=0;i.count=0;i.next=now+(3500L<<i.attempts++);
            i.set(REMOTE,"");
        }else if(error instanceof Rejected x && x.missing && i.submitted){
            i.set(ERROR,"遠端紀錄已移除，請確認取檔站");
        }else i.set(ERROR,"無法同步 VPS，請檢查網址、密鑰與網路");
    }
    void add(String id,String url,int split) throws Exception {
        if(!Links.validate(url).getScheme().matches("https?|ftp")) throw new IllegalArgumentException();
        // Deterministic GID lets us reconcile a lost response without enqueuing a duplicate.
        String gid=id.substring(0,16);
        JSONObject opts=new JSONObject().put("out",id+".bin").put("gid",gid)
            .put("split",String.valueOf(split)).put("max-connection-per-server",String.valueOf(split))
            .put("min-split-size","1M").put("continue","true").put("always-resume","true")
            .put("auto-file-renaming","false").put("allow-overwrite","false")
            .put("follow-metalink","false").put("follow-torrent","false");
        if(!gid.equals(call("addUri",new JSONArray().put(url),opts))) throw new IOException();
    }
    JSONObject status(String id) throws Exception {
        return (JSONObject)call("tellStatus",id.substring(0,16),new JSONArray()
            .put("status").put("completedLength").put("totalLength").put("downloadSpeed").put("connections").put("errorCode"));
    }
    void action(String id,String method) throws Exception {call(method,id.substring(0,16));}
}

