// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import androidx.core.view.*;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/** Plays only the local content URI assigned by MediaStore. */
public final class PlaybackActivity extends Ui {
    private VideoView video;
    private int position;
    private boolean playing=true;
    private Uri file;
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        file=getIntent().getData();
        if(file==null||!"content".equals(file.getScheme())){finish();return;}
        WindowCompat.setDecorFitsSystemWindows(getWindow(),false);
        LinearLayout root=box(false);root.setBackgroundColor(col(R.color.paper));
        ViewCompat.setOnApplyWindowInsetsListener(root,(v,insets)->{
            var b=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            v.setPadding(b.left,b.top,b.right,b.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        LinearLayout bar=box(true);pad(bar,4,6);
        bar.addView(action(R.drawable.ic_back,"返回",this::finish));
        TextView title=text(getIntent().getStringExtra("name"),17,R.color.ink,true);
        title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.MIDDLE);bar.addView(title,flex());
        bar.addView(action(R.drawable.ic_open,"其他播放器",this::external));root.addView(bar);
        FrameLayout area=new FrameLayout(this);area.setBackgroundColor(Color.BLACK);
        video=new VideoView(this);video.setContentDescription("影片播放器");
        area.addView(video,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        ProgressBar loading=new ProgressBar(this);area.addView(loading,new FrameLayout.LayoutParams(d(40),d(40),Gravity.CENTER));
        root.addView(area,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
        MediaController controls=new MediaController(this);
        video.setMediaController(controls);
        if(state!=null){position=state.getInt("position");playing=state.getBoolean("playing");}
        video.setOnPreparedListener(mp->{
            loading.setVisibility(View.GONE);
            if(position>0)video.seekTo(position);
            if(playing&&hasWindowFocus())video.start();
            controls.show(2500);
        });
        video.setOnCompletionListener(mp->{playing=false;position=0;controls.show(0);});
        video.setOnErrorListener((mp,what,extra)->{
            loading.setVisibility(View.GONE);
            if(!isFinishing()&&!isDestroyed())new MaterialAlertDialogBuilder(this)
                .setTitle("無法播放這部影片")
                .setMessage("手機可能不支援這個格式，或檔案已移動。可改用其他播放器，或回到網頁重新播放並選取來源。")
                .setNegativeButton("返回",(v,w)->finish()).setPositiveButton("其他播放器",(v,w)->external())
                .setOnCancelListener(v->finish()).show();
            return true;
        });
        video.setVideoURI(file);
    }
    private void external(){
        try{
            String mime=getContentResolver().getType(file);
            if(mime==null||!mime.startsWith("video/"))mime="video/*";
            startActivity(Intent.createChooser(new Intent(Intent.ACTION_VIEW).setDataAndType(file,mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),"選擇播放器"));
        }catch(Exception e){Toast.makeText(this,"無法開啟檔案，請確認檔案仍在下載資料夾",Toast.LENGTH_LONG).show();}
    }
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);
        state.putInt("position",position);state.putBoolean("playing",playing);
    }
    @Override protected void onResume(){super.onResume();if(video!=null&&playing)video.start();}
    @Override protected void onPause(){
        if(video!=null){position=video.getCurrentPosition();playing=video.isPlaying();video.pause();}
        super.onPause();
    }
    @Override protected void onDestroy(){if(video!=null)video.stopPlayback();super.onDestroy();}
}
