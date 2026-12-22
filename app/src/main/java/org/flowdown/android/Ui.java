// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import android.text.*;
import android.content.res.ColorStateList;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.*;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.util.*;

abstract class Ui extends AppCompatActivity {
    int d(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    int col(int res){return getColor(res);}
    static String bytes(long n){
        if(n<1024)return n+" B";
        double value=n;
        String unit="B";
        for(String s:new String[]{"KB","MB","GB","TB"}){
            value/=1024;unit=s;if(value<1024)break;
        }
        return String.format(Locale.US,value<10?"%.2f %s":"%.1f %s",value,unit);
    }
    static String eta(long seconds){
        if(seconds>3600)return seconds/3600+" 小時 "+seconds%3600/60+" 分";
        if(seconds>=60)return seconds/60+" 分 "+seconds%60+" 秒";
        return seconds+" 秒";
    }
    LinearLayout box(boolean row){
        LinearLayout v=new LinearLayout(this);
        v.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        if(row)v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }
    LinearLayout.LayoutParams flex(){return new LinearLayout.LayoutParams(0,-2,1);}
    void pad(View v,int x,int y){v.setPadding(d(x),d(y),d(x),d(y));}
    void gap(LinearLayout l,int n){l.addView(new Space(this),1,d(n));}
    GradientDrawable round(int color,int radius){
        GradientDrawable shape=new GradientDrawable();
        shape.setColor(col(color));shape.setCornerRadius(d(radius));return shape;
    }
    void ripple(View v){
        android.util.TypedValue out=new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground,out,true);
        v.setForeground(androidx.appcompat.content.res.AppCompatResources.getDrawable(this,out.resourceId));
    }
    TextView text(String value,int size,int color,boolean medium){
        TextView v=new TextView(this);
        v.setText(value);v.setTextColor(col(color));v.setTextSize(size);
        v.setTypeface(Typeface.create(medium?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
        v.setFontFeatureSettings("tnum");v.setIncludeFontPadding(false);
        return v;
    }
    ImageView icon(int id,int color,int padding){
        ImageView v=new ImageView(this);v.setImageResource(id);v.setColorFilter(col(color));
        pad(v,padding,padding);return v;
    }
    ImageView action(int id,String label,Runnable onClick){
        ImageView v=icon(id,R.color.blue,12);
        v.setContentDescription(label);v.setFocusable(true);
        ripple(v);v.setOnClickListener(b->onClick.run());
        v.setLayoutParams(new LinearLayout.LayoutParams(d(48),d(48)));
        return v;
    }
    TextInputEditText input(LinearLayout form,String label,String value,int kind){
        TextInputLayout layout=new TextInputLayout(this,null,com.google.android.material.R.attr.textInputOutlinedStyle);
        layout.setHint(label);layout.setBoxCornerRadii(d(14),d(14),d(14),d(14));
        TextInputEditText field=new TextInputEditText(layout.getContext());
        field.setSingleLine();field.setInputType(InputType.TYPE_CLASS_TEXT|kind|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setText(value);field.setTextSize(16);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        layout.addView(field,new LinearLayout.LayoutParams(-1,-2));
        gap(form,10);form.addView(layout,-1,-2);
        return field;
    }
    String val(EditText e){return e.getText().toString().trim();}
    MaterialButton button(String label,int icon,Runnable tap){
        MaterialButton b=new MaterialButton(this);b.setText(label);b.setAllCaps(false);
        if(icon!=0)b.setIconResource(icon);
        b.setOnClickListener(v->tap.run());return b;
    }
    androidx.appcompat.app.AlertDialog dialog(String title,LinearLayout content,String yes,Runnable action){
        ScrollView scroll=new ScrollView(this);
        content.setPadding(d(24),d(6),d(24),d(10));scroll.addView(content);
        var builder=new MaterialAlertDialogBuilder(this).setTitle(title).setView(scroll)
            .setNegativeButton(yes==null?"關閉":"取消",null);
        if(yes!=null)builder.setPositiveButton(yes,null);
        var dlg=builder.create();
        // The floating window needs its own inset policy while editing long forms.
        dlg.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dlg.show();
        if(yes!=null)dlg.getButton(-1).setOnClickListener(v->action.run());
        return dlg;
    }
    final class Pieces extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        int bits,percent;
        Pieces(){super(Ui.this);}
        @Override protected void onDraw(Canvas c){
            float cell=getWidth()/32f, h=getHeight();
            for(int x=0;x<32;x++){
                p.setColor(col((bits&(1<<x))!=0 ? R.color.green : R.color.line));
                c.drawRoundRect(x*cell,0,(x+1)*cell-d(2),h,d(2),d(2),p);
            }
        }
    }
    final class Trace extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        long[] samples=new long[40];
        Trace(){super(Ui.this);}
        @Override protected void onDraw(Canvas c){
            long max=1;
            for(long s:samples)max=Math.max(s,max);
            float step=getWidth()/40f;
            p.setStrokeWidth(step*.58f);p.setStrokeCap(Paint.Cap.ROUND);
            for(int i=0;i<40;i++){
                p.setColor(col(samples[i]==0?R.color.blue:R.color.deep));
                p.setAlpha(samples[i]==0?70:215);
                float h=Math.max(d(2),(getHeight()-d(6))*(float)samples[i]/max);
                c.drawLine((i+.5f)*step,getHeight()-d(3),(i+.5f)*step,getHeight()-d(3)-h,p);
            }
        }
    }
}

