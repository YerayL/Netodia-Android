// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.app.AlertDialog;
import android.os.Build;
import android.text.InputFilter;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.util.Arrays;
import static io.github.netodia.Art.*;
import static io.github.netodia.Ui.*;

/** Optional interactive login for users without a second device. No account details in saved state. */
final class AccountLogin {
    private final MainActivity a;
    private final Runnable success;
    private final AlertDialog dialog;
    private final EditText country, identifier, password;
    private final CheckBox remember;
    private final TextView feedback;
    private CloudSession pending;
    private boolean cancelled;
    AccountLogin(MainActivity host, Runnable onSuccess){
        a=host;success=onSuccess;
        LinearLayout box=a.box(true);a.pad(box,16,12);box.setBackgroundColor(PANEL);
        a.put(box,a.text(Lang.t("登录网易云音乐"),18,INK,true),FILL,36);
        a.put(box,a.words(Lang.t("此为第三方客户端。登录请求直连网易云，不保存密码。建议优先使用扫码登录。"),13,SUB),FILL,AUTO);
        a.gap(box,12);
        LinearLayout row=a.put(box,a.box(false),FILL,AUTO);
        country=field(Lang.t("区号"),InputType.TYPE_CLASS_PHONE,5);
        country.setText("+86");a.put(row,country,60,52);
        identifier=field(Lang.t("手机号或邮箱"),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,128);
        a.put(row,identifier,0,52,1);
        identifier.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence t,int s,int c,int e){}
            public void afterTextChanged(android.text.Editable t){}
            public void onTextChanged(CharSequence t,int start,int before,int count){
                country.setVisibility(t.toString().contains("@")?View.GONE:View.VISIBLE);
            }
        });
        password=field(Lang.t("密码"),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD,128);
        a.put(box,password,FILL,52);
        remember=new CheckBox(a);remember.setText(Lang.t("加密保存登录状态"));remember.setTextSize(13);
        if(Build.VERSION.SDK_INT>=23)a.put(box,remember,FILL,44);
        feedback=a.put(box,a.words("",13,AQUA),FILL,AUTO);
        if(Build.VERSION.SDK_INT<23)feedback.setText(Lang.t("仅在本次应用进程中登录"));
        ScrollView scroll=new ScrollView(a);scroll.addView(box);
        dialog=new AlertDialog.Builder(a).setView(scroll).setNegativeButton(Lang.t("取消"),null)
                .setPositiveButton(Lang.t("登录"),null).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.setOnDismissListener(d->cancel());
        dialog.show();dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->submit());
    }
    private EditText field(String hint,int type,int limit){
        EditText e=new EditText(a);e.setSingleLine();e.setTextSize(15);e.setHint(hint);e.setInputType(type);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});
        e.setSaveEnabled(false);
        if(Build.VERSION.SDK_INT>=26)e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        return e;
    }
    private void submit(){
        String id=identifier.getText().toString().trim();
        String code=country.getText().toString().trim().replaceFirst("^\\+","");
        boolean email=id.contains("@");
        if(id.isEmpty()||(!email&&(!code.matches("[0-9]{1,4}")||!id.matches("[0-9]{5,16}")))){
            feedback.setText(Lang.t("请检查手机号和区号，或输入邮箱"));return;
        }
        if(password.length()==0){feedback.setText(Lang.t("请输入密码"));return;}
        CloudSession s;
        try{s=new CloudSession();}catch(RuntimeException error){feedback.setText(Lang.t("设备无法建立安全会话"));return;}
        pending=s;
        char[] secret=new char[password.length()];
        password.getText().getChars(0,secret.length,secret,0);password.getText().clear();
        lock(true);feedback.setText(Lang.t("正在登录…"));
        a.io.execute(()->{
            try{
                if(Thread.currentThread().isInterrupted())return;
                CloudSession.Profile user=s.signIn(id,code,secret,email);
                a.runOnUiThread(()->{
                    if(cancelled||pending!=s||a.isFinishing()){s.logout();return;}
                    pending=null;
                    CloudMusic.activate(a,s,user,remember.isChecked());
                    dialog.dismiss();success.run();
                });
            }catch(CloudSession.LoginException error){failed(s,error.getMessage());}
            catch(javax.net.ssl.SSLException tls){failed(s,Lang.t("安全连接失败，请检查系统日期和证书"));}
            catch(Exception error){failed(s,Lang.t("登录失败，请检查网络或改用扫码登录"));}
            finally{Arrays.fill(secret,'\0');}
        });
    }
    private void failed(CloudSession s,String message){
        s.logout();
        a.runOnUiThread(()->{
            if(cancelled||pending!=s)return;
            pending=null;lock(false);feedback.setText(message);
        });
    }
    private void lock(boolean busy){
        for(View field:new View[]{password,identifier,country,remember,dialog.getButton(AlertDialog.BUTTON_POSITIVE)})
            field.setEnabled(!busy);
    }
    private void cancel(){
        cancelled=true;password.getText().clear();identifier.getText().clear();
        if(pending!=null)pending.logout();
    }
    void close(){cancel();dialog.dismiss();}
}
