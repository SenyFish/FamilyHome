package cn.home.family;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputFilter;
import android.text.InputType;
import android.util.Base64;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import static cn.home.family.Ui.*;

final class Gate {
    static final ExecutorService IO=Executors.newSingleThreadExecutor();

    static boolean hasPin(Context c) {
        return House.of(c).prefs().contains("pin_v1");
    }
    private static byte[] derive(char[] code,byte[] salt) throws GeneralSecurityException {
        PBEKeySpec spec=new PBEKeySpec(code,salt,120000,256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } finally { spec.clearPassword(); }
    }
    static boolean verify(Context c,char[] code) throws GeneralSecurityException {
        String data=House.of(c).prefs().getString("pin_v1","");
        String[] parts=data.split("\\.",-1);
        if(parts.length!=2) throw new GeneralSecurityException("家属密码记录无效");
        byte[] saved=Base64.decode(parts[1],Base64.NO_WRAP);
        return MessageDigest.isEqual(saved,derive(code,Base64.decode(parts[0],Base64.NO_WRAP)));
    }
    static void save(Context c,char[] code) throws GeneralSecurityException {
        if(code.length!=6) throw new IllegalArgumentException("密码需要六位数字");
        for(char n:code) if(n<'0' || n>'9') throw new IllegalArgumentException("密码需要六位数字");
        byte[] salt=new byte[16];
        new SecureRandom().nextBytes(salt);
        String value=Base64.encodeToString(salt,Base64.NO_WRAP)+"."+Base64.encodeToString(derive(code,salt),Base64.NO_WRAP);
        SharedPreferences pref=House.of(c).prefs();
        if(!pref.edit().putString("pin_v1",value).commit()) throw new GeneralSecurityException("密码保存失败");
    }
    private static EditText input(Activity a,String hint) {
        EditText t=new EditText(a);
        t.setSingleLine();
        t.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        t.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());
        t.setHint(hint);
        t.setTextSize(20);
        t.setMinHeight(px(a,56));
        t.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        t.setSaveEnabled(false);
        t.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        return t;
    }
    static AlertDialog prompt(Activity a,boolean change,Runnable ok,Runnable cancel) {
        boolean create=change || !hasPin(a);
        LinearLayout box=column(a);
        pad(box,22,8);
        EditText first=input(a,create ? "设置六位数字密码" : "六位数字密码");
        box.addView(first);
        EditText second=create ? input(a,"再输入一遍") : null;
        if(create) box.addView(second);
        EditText last=create ? second : first;
        last.setImeOptions(EditorInfo.IME_ACTION_DONE);
        TextView error=text(a,"",15,ERROR,false);
        error.setVisibility(View.GONE);
        box.addView(error);
        ScrollView contents=new ScrollView(a);
        contents.addView(box);
        AlertDialog dlg=new AlertDialog.Builder(a)
                .setTitle(create ? "设置家属密码" : "家属管理")
                .setView(contents)
                .setPositiveButton(create ? "保存" : "进入",null)
                .setNegativeButton("取消",(dialog,which)->cancel.run())
                .setOnCancelListener(dialog->cancel.run()).create();
        dlg.show();
        dlg.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        Button yes=dlg.getButton(AlertDialog.BUTTON_POSITIVE);
        Button no=dlg.getButton(AlertDialog.BUTTON_NEGATIVE);
        last.setOnEditorActionListener((v,action,event)->action==EditorInfo.IME_ACTION_DONE && yes.isEnabled() && yes.performClick());
        yes.setOnClickListener(v->{
            if (first.length()!=6 || (create && !android.text.TextUtils.equals(first.getText(),second.getText()))) {
                error.setText(first.length()!=6 ? "请输入六位数字" : "两次输入的密码不同");
                error.setVisibility(View.VISIBLE);
                return;
            }
            char[] code=new char[6];
            first.getText().getChars(0,6,code,0);
            yes.setEnabled(false);
            no.setEnabled(false);
            dlg.setCancelable(false);
            first.setEnabled(false);
            if(second!=null) second.setEnabled(false);
            IO.execute(()->{
                String failure="";
                try {
                    if (create) save(a.getApplicationContext(),code);
                    else if(!verify(a.getApplicationContext(),code)) failure="密码不对，请重新输入";
                } catch (GeneralSecurityException | IllegalArgumentException ex) {
                    failure="无法处理家属密码，请检查手机存储和系统";
                } finally { Arrays.fill(code,'\0'); }
                String result=failure;
                a.runOnUiThread(()->{
                    if (a.isFinishing() || a.isDestroyed() || !dlg.isShowing()) return;
                    if (result.isEmpty()) {
                        dlg.dismiss();
                        ok.run();
                    } else {
                        error.setText(result);
                        error.setVisibility(View.VISIBLE);
                        yes.setEnabled(true);
                        no.setEnabled(true);
                        dlg.setCancelable(true);
                        first.setEnabled(true);
                        first.getText().clear();
                        if(second!=null) { second.setEnabled(true); second.getText().clear(); }
                        first.requestFocus();
                    }
                });
            });
        });
        first.requestFocus();
        dlg.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        return dlg;
    }
}
