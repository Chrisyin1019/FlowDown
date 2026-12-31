// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

final class NewYear {
    static final String SEEN="rustNewYear2027";
    static AlertDialog dialog(MainActivity a, BuildMoment build, boolean first){
        var config=a.getResources().getConfiguration();
        boolean narrow=config.screenWidthDp<350 || config.fontScale>1.08f;
        LinearLayout body=a.box(false);
        body.setPadding(a.d(22),a.d(22),a.d(22),a.d(4));
        ImageView skyline=new ImageView(a);
        skyline.setImageResource(R.drawable.taipei_midnight);
        skyline.setAdjustViewBounds(true);
        skyline.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        body.addView(skyline,-1,-2);
        a.gap(body,narrow?12:18);
        TextView title=a.text(build.title().replace("，","，\n"),narrow?18:22,R.color.ink,true);
        title.setContentDescription(build.title());
        title.setLineSpacing(a.d(2),1);
        title.setAccessibilityHeading(true);
        title.setGravity(Gravity.CENTER);
        body.addView(title,-1,-2);
        a.gap(body,10);
        TextView note=a.text("新年快樂！FlowDown 的 Rust 核心負責下載分段與續傳判斷。",narrow?14:15,R.color.muted,false);
        note.setLineSpacing(a.d(3),1);
        body.addView(note,-1,-2);
        a.gap(body,narrow?10:16);
        TextView caption=a.text("Rust "+build.compiler()+" · 台北時間",13,R.color.deep,true);
        body.addView(caption,-1,-2);
        a.gap(body,6);
        String times=narrow?"開始　"+build.times().replace("  →  ","\n完成　"):build.times();
        TextView clock=a.text(times,narrow?13:14,R.color.ink,false);
        clock.setLineSpacing(a.d(2),1);
        body.addView(clock,-1,-2);
        ScrollView scroll=new ScrollView(a);
        scroll.addView(body);
        return new MaterialAlertDialogBuilder(a).setView(scroll)
            .setPositiveButton(first?"開始使用":"關閉",null).create();
    }
}
