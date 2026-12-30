// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import static io.github.netodia.Art.*;

abstract class Ui extends Activity {
    static final int FILL=-1, AUTO=-2;
    float scale=1f;
    int dp(float x) { return Math.round(x * scale * getResources().getDisplayMetrics().density); }
    int dim(int n) { return n>0?dp(n):n; }
    int width() { return (int)(getResources().getConfiguration().screenWidthDp/scale); }
    int height() { return (int)(getResources().getConfiguration().screenHeightDp/scale); }
    LinearLayout box(boolean vertical) {
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(vertical?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        l.setGravity(vertical?Gravity.CENTER_HORIZONTAL:Gravity.CENTER_VERTICAL); return l;
    }
    <T extends View> T put(LinearLayout l,T v,int w,int h,float weight) {
        l.addView(v,new LinearLayout.LayoutParams(dim(w),dim(h),weight));return v;
    }
    <T extends View> T put(LinearLayout l,T v,int w,int h){ return put(l,v,w,h,0); }
    void pad(View v,int x,int y) { v.setPadding(dp(x),dp(y),dp(x),dp(y)); }
    void gap(LinearLayout l,int n) {
        if(l.getOrientation()==LinearLayout.VERTICAL)put(l,new View(this),1,n);
        else put(l,new View(this),n,1);
    }
    void spacer(LinearLayout l) { put(l,new View(this),0,0,1); }
    GradientDrawable round(int col,int r) {
        // KitKat can otherwise skip repainting the corners after replacing a pressed button.
        GradientDrawable d=new GradientDrawable(){
            @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
        };
        d.setCornerRadius(dp(r));d.setColor(col);return d;
    }
    Drawable touch(int col,int r) {
        StateListDrawable s=new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed},round(col==ACCENT?blend(ACCENT,INK,20):blend(PANEL,ACCENT,24),r));
        s.addState(new int[]{android.R.attr.state_focused},round(col==ACCENT?blend(ACCENT,INK,20):blend(PANEL,ACCENT,24),r));
        s.addState(new int[]{},round(col,r));return s;
    }
    TextView text(String val,int size,int col,boolean bold) {
        TextView v=new TextView(this);v.setText(val);v.setTextSize(size*scale);v.setTextColor(col);
        if(bold)v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setGravity(Gravity.CENTER_VERTICAL);v.setSingleLine();v.setEllipsize(TextUtils.TruncateAt.END);
        return v;
    }
    TextView words(String s,int size,int color) {
        TextView v=text(s,size,color,false);v.setSingleLine(false);v.setEllipsize(null);
        v.setLineSpacing(0,1.2f); v.setGravity(Gravity.CENTER);return v;
    }
    ImageView icon(String name,int size,int color,String desc,View.OnClickListener click) {
        ImageView v=new ImageView(this);
        v.setImageDrawable(new Art(name,color));
        int margin=Math.max(0,(48-size)/2);pad(v,margin,margin);
        if(desc!=null)v.setContentDescription(desc);
        if(click!=null){v.setBackground(touch(0,24));v.setOnClickListener(click);v.setFocusable(true);}
        return v;
    }
    TextView button(String label,int bg,int fg, View.OnClickListener click) {
        TextView b=text(label,14,fg,true);b.setGravity(Gravity.CENTER);
        b.setBackground(touch(bg,24));pad(b,16,0);
        b.setOnClickListener(click);b.setFocusable(true);return b;
    }
    void symbol(TextView button,String name,int color,int size) {
        Art a=new Art(name,color); a.setBounds(0,0,dp(size),dp(size));button.setCompoundDrawables(a,null,null,null);
        button.setCompoundDrawablePadding(dp(6));
    }
    ListView list() {
        ListView v=new ListView(this);v.setDivider(null);v.setDividerHeight(0);v.setCacheColorHint(0);
        v.setSelector(round(0x2245475a,10));v.setClipToPadding(false);v.setPadding(0,0,0,dp(8));return v;
    }
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    static String clock(long ms) {
        long n=Math.max(0,ms/1000);
        return (n/60)+":"+(n%60<10?"0":"")+(n%60);
    }
    interface Choice { void choose(int index); }
    interface Answer { void answer(String value); }
    void choose(String title,String[] options,Choice action){
        new AlertDialog.Builder(this).setTitle(title).setItems(options,(d,i)->action.choose(i))
                .setNegativeButton(Lang.t("取消"),null).show();
    }
    void prompt(String title, String hint,String initial,String action,Answer callback) {
        EditText input=new EditText(this); input.setSingleLine();input.setTextSize(16);input.setHint(hint);
        input.setText(initial);input.setSelection(initial.length()); input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        LinearLayout wrap=box(true);pad(wrap,20,4);put(wrap,input,FILL,AUTO);
        AlertDialog d=new AlertDialog.Builder(this).setTitle(title).setView(wrap)
                .setNegativeButton(Lang.t("取消"),null).setPositiveButton(action,null).create();
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v-> {
            String value=input.getText().toString().trim();
            if(value.length()==0){input.setError(Lang.t("请填写内容"));return;}
            d.dismiss();callback.answer(value);
        });
        input.setOnEditorActionListener((v,id,event)->{
            if(id==EditorInfo.IME_ACTION_DONE){d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();return true;}
            return false;
        });
    }
    void confirm(String title, String message, String action,Runnable yes){
        new AlertDialog.Builder(this).setTitle(title).setMessage(message).setNegativeButton(Lang.t("取消"),null)
                .setPositiveButton(action,(d,i)->yes.run()).show();
    }
}
