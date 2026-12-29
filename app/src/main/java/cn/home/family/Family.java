package cn.home.family;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.util.*;

final class Family {
    record Person(String shortcut, String title, String name, String picture) {
        Person {
            if (shortcut==null || shortcut.trim().isEmpty() || !CallFlow.validTitle(title)
                    || name==null || name.trim().isEmpty()) throw new IllegalArgumentException("请填写微信单聊标题和桌面备注");
            UUID.fromString(picture);
        }
    }

    static List<Person> all(Context c) {
        ArrayList<Person> people=new ArrayList<>();
        try {
            JSONArray data=new JSONArray(House.of(c).prefs().getString("contacts","[]"));
            for (int i=0;i<data.length();i++) {
                JSONObject o=data.getJSONObject(i);
                people.add(new Person(o.getString("shortcut"),o.getString("title"),o.getString("name"),o.getString("picture")));
            }
        } catch (JSONException | IllegalArgumentException ex) {
            throw new IllegalStateException("家人资料无法读取，未覆盖已有资料",ex);
        }
        return people;
    }
    private static void store(Context c,List<Person> people) {
        JSONArray array=new JSONArray();
        try {
            for(Person p:people) {
                array.put(new JSONObject().put("shortcut",p.shortcut()).put("title",p.title())
                        .put("name",p.name()).put("picture",p.picture()));
            }
        } catch (JSONException ex) { throw new IllegalStateException("家人资料保存失败",ex); }
        House.of(c).prefs().edit().putString("contacts",array.toString()).apply();
    }

    static Person find(Context c,String id) {
        for (Person p:all(c)) if (p.shortcut().equals(id)) return p;
        return null;
    }
    static void check(Context c,Person person) {
        for (Person p:all(c)) {
            if (p.title().equals(person.title()) && !p.shortcut().equals(person.shortcut())) {
                throw new IllegalArgumentException("微信备注重复，请先给两位家人设置不同的备注");
            }
        }
    }

    static void put(Context c, Person person) {
        check(c,person);
        List<Person> a=all(c);
        for(int i=0;i<a.size();i++) {
            if(a.get(i).shortcut().equals(person.shortcut())) {
                if(!a.get(i).name().equals(person.name()))Voice.stopName();
                a.set(i,person);
                store(c,a);
                return;
            }
        }
        a.add(person);
        store(c,a);
    }

    static void remove(Context c,Person person) throws IOException {
        List<Person> a=all(c);
        if(!a.contains(person))throw new IOException("家人已变化，请重新打开");
        Voice.stopName();
        File file=photo(c,person);
        if (file.exists() && !file.delete()) throw new IOException("照片删除失败，请检查手机存储");
        if(!a.remove(person))throw new IOException("家人已变化，请重新打开");
        store(c,a);
        NameAudio.remove(c,person);
    }

    static void move(Context c,List<Person> shown,int from,int to) {
        List<Person> people=all(c);
        if(!people.equals(shown))throw new IllegalStateException("家人列表已变化，请重新排序");
        if(from==to)return;
        people.add(to,people.remove(from));
        store(c,people);
    }

    static void first(Context c,Person p) {
        List<Person> a=all(c);
        if (!a.remove(p)) throw new IllegalStateException("家人列表已变化，请重新打开");
        a.add(0,p);
        store(c,a);
    }

    static File photo(Context c, Person p) { return new File(c.getFilesDir(),p.picture()+".png"); }
    static Bitmap picture(Context c, Person p) {
        File file=photo(c,p);
        if (!file.isFile()) return null;
        return BitmapFactory.decodeFile(file.getPath());
    }
    static Bitmap asBitmap(Drawable d) {
        int side=384;
        Bitmap bitmap=Bitmap.createBitmap(side,side,Bitmap.Config.ARGB_8888);
        Rect old=d.copyBounds();
        d.setBounds(0,0,side,side);
        d.draw(new Canvas(bitmap));
        d.setBounds(old);
        return bitmap;
    }
    static void savePhoto(Context c,Person p,Bitmap source) throws IOException {
        if (source==null) throw new IOException("无法读取照片");
        int side=Math.min(source.getWidth(),source.getHeight());
        Bitmap crop=Bitmap.createBitmap(source,(source.getWidth()-side)/2,(source.getHeight()-side)/2,side,side);
        Bitmap square=Bitmap.createScaledBitmap(crop,384,384,true);
        AtomicFile target=new AtomicFile(photo(c,p));
        FileOutputStream out=target.startWrite();
        try {
            if (!square.compress(Bitmap.CompressFormat.PNG,100,out)) throw new IOException("照片保存失败");
            target.finishWrite(out);
        } catch (IOException | RuntimeException e) {
            target.failWrite(out);
            throw e;
        }
    }

    static Bitmap loadImage(Context c, Uri uri) throws IOException {
        if(!"content".equals(uri.getScheme())) throw new IOException("请从系统相册选取照片");
        if (Build.VERSION.SDK_INT>=28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.getContentResolver(),uri),
                    (decoder,info,source)->{
                        decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                        int max=Math.max(info.getSize().getWidth(),info.getSize().getHeight());
                        if(max>1152) decoder.setTargetSampleSize((max+1151)/1152);
                    });
        }
        BitmapFactory.Options opts=new BitmapFactory.Options();
        opts.inJustDecodeBounds=true;
        try(InputStream in=c.getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in,null,opts); }
        opts.inJustDecodeBounds=false;
        opts.inSampleSize=1;
        while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>1152) opts.inSampleSize*=2;
        try(InputStream in=c.getContentResolver().openInputStream(uri)) { return BitmapFactory.decodeStream(in,null,opts); }
    }
}
