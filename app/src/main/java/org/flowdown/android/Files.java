// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import android.content.*;
import android.net.Uri;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;
import android.util.Base64;
import java.io.*;
import java.util.*;
import javax.net.ssl.*;

final class Files {
    static final String APK="application/vnd.android.package-archive";
    static File roots(Context context) throws Exception {
        TrustManagerFactory factory=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init((java.security.KeyStore)null);
        File ca=new File(context.getFilesDir(),"system.pem");
        try(PrintStream out=new PrintStream(ca,"US-ASCII")){
            for(TrustManager m:factory.getTrustManagers()) if(m instanceof X509TrustManager)
                for(java.security.cert.X509Certificate cert:((X509TrustManager)m).getAcceptedIssuers()){
                    out.println("-----BEGIN CERTIFICATE-----");
                    out.print(Base64.encodeToString(cert.getEncoded(),Base64.DEFAULT));
                    out.println("-----END CERTIFICATE-----");
                }
            if(out.checkError())throw new IOException();
        }
        return ca;
    }
    static File dir(Context c,Item i){return new File(c.getFilesDir(),"work/"+i.id);}
    static File meta(Context c,Item i){return new File(c.getFilesDir(),i.id+".meta");}
    static void erase(File f) {
        File[] children=f.listFiles();
        if(children!=null)for(File child:children) erase(child);
        f.delete();
    }
    static void collect(File dir,List<File> output){
        File[] children=dir.listFiles();
        if(children==null)return;
        for(File f:children){
            if(f.isDirectory())collect(f,output);
            else if(!f.getName().endsWith(".aria2")) output.add(f);
        }
    }
    static final class Export {
        final List<String> outputs;
        final String name;
        final Map<String,OutputInfo> info;
        Export(List<Uri> rows,String name,Map<String,OutputInfo> info){
            this.info=Collections.unmodifiableMap(info);
            List<String> paths=new ArrayList<>();
            for(Uri row:rows)paths.add(row.toString());
            outputs=Collections.unmodifiableList(paths);this.name=name;
        }
    }
    // Only remove the specific MediaStore row exported by this app. Never
    // search by file name or delete the enclosing folder.
    static boolean deleteOutput(Context c,String path,OutputInfo expected){
        if(expected==null)return false;
        ContentResolver cr=c.getContentResolver();
        Uri row=Uri.parse(path);
        String[] columns={MediaStore.MediaColumns.OWNER_PACKAGE_NAME,MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.DISPLAY_NAME,MediaStore.MediaColumns.SIZE};
        try{
            try(var cursor=cr.query(row,columns,null,null,null)){
                if(cursor==null || cursor.getCount()!=1 || !cursor.moveToFirst())return false;
                if(cursor.isNull(3)||!expected.matches(c.getPackageName(),cursor.getString(0),
                        cursor.getString(1),cursor.getString(2),cursor.getLong(3)))return false;
            }
            // Recheck metadata at deletion, including a possible rename since the query.
            return cr.delete(row,String.join("=? AND ",columns)+"=?",
                new String[]{c.getPackageName(),expected.folder,expected.name,Long.toString(expected.bytes)})==1;
        }catch(RuntimeException denied){return false;}
    }
    private static String coverName(File file,String name)throws MediaHttp.Problem{
        android.graphics.BitmapFactory.Options bounds=new android.graphics.BitmapFactory.Options();
        bounds.inJustDecodeBounds=true;
        android.graphics.BitmapFactory.decodeFile(file.getAbsolutePath(),bounds);
        if(bounds.outWidth<=0||bounds.outHeight<=0||bounds.outMimeType==null)
            throw new MediaHttp.Problem("收到的封面不是有效圖片，請重新解析作品");
        return Douyin.coverName(name.replaceFirst(" - 封面$",""),bounds.outMimeType);
    }
    static Export export(Context c,Item i) throws IOException {
        File root=dir(c,i);
        ArrayList<File> data=new ArrayList<>();
        if(i.mode==0)data.add(new File(root,"payload")); else collect(root,data);
        if(data.isEmpty())throw new IOException();
        String videoName=i.mode==0&&(i.hls||i.video)?VideoFile.check(data.get(0),i.name):null;
        String imageName=i.mode==0&&i.cover?coverName(data.get(0),i.name):null;
        ContentResolver cr=c.getContentResolver();
        ArrayList<Uri> rows=new ArrayList<>();
        Map<String,OutputInfo> info=new HashMap<>();
        String folder=OutputInfo.ROOT+(data.size()>1?i.name+"/":"");
        String saved=videoName==null?i.name:videoName;
        try {
            for(File f:data) {
                if(!f.isFile() || !f.getCanonicalPath().startsWith(root.getCanonicalPath()+"/"))throw new IOException();
                String name=videoName!=null?videoName:imageName!=null?imageName:i.mode==0?i.name:Links.clean(f.getName());
                String ext=name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
                String type=ext.equals("apk")?APK:MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                if(videoName!=null && ext.equals("ts")){
                    // Some MediaStore providers interpret .ts as text and append another suffix.
                    type="video/mp2t";
                    String suffix=MimeTypeMap.getSingleton().getExtensionFromMimeType(type);
                    if("m2ts".equals(suffix)||"mts".equals(suffix))
                        name=name.substring(0,name.length()-2)+suffix;
                }
                ContentValues values=new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
                values.put(MediaStore.MediaColumns.MIME_TYPE,type==null?"application/octet-stream":type);
                values.put(MediaStore.MediaColumns.RELATIVE_PATH,folder);
                values.put(MediaStore.MediaColumns.IS_PENDING,1);
                Uri uri=cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
                if(uri==null)throw new IOException();
                rows.add(uri);
                // Record the collision-resolved name while this row is still pending.
                try(var cursor=cr.query(uri,new String[]{MediaStore.MediaColumns.DISPLAY_NAME},null,null,null)){
                    if(cursor!=null && cursor.moveToFirst() && !cursor.isNull(0)){
                        String actual=cursor.getString(0);
                        if(i.mode==0)saved=actual;
                        else info.put(uri.toString(),new OutputInfo(folder,actual,f.length()));
                    }
                }catch(RuntimeException unavailable){/* Leave unverified multi-file exports record-only. */}
                try(InputStream in=new FileInputStream(f); OutputStream out=cr.openOutputStream(uri,"w")){
                    if(out==null)throw new IOException();
                    byte[] buffer=new byte[262144];
                    for(int n;(n=in.read(buffer))!=-1;)out.write(buffer,0,n);
                }
            }
            ContentValues done=new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING,0);
            for(Uri u:rows)if(cr.update(u,done,null,null)!=1)throw new IOException();
            return new Export(rows,saved,info);
        }catch(Exception problem){
            for(Uri u:rows)try{cr.delete(u,null,null);}catch(Exception ignored){}
            throw new IOException(problem);
        }
    }
}

