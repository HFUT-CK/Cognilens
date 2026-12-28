package cn.cj.lightcam;

import android.app.Dialog;
import android.graphics.*;
import android.media.ExifInterface;
import android.os.Build;
import android.view.*;
import android.widget.*;
import java.io.*;

/** Temporary, screen-sized preview of the latest pair. Originals stay in the gallery. */
final class Comparison {
    private final Bitmap before,after;
    private Comparison(Bitmap a,Bitmap b){before=a;after=b;}
    static Comparison prepare(byte[] base,File saved,int rotation)throws IOException{
        int orientation=0;
        if(Build.VERSION.SDK_INT>=24){
            try{orientation=new ExifInterface(new ByteArrayInputStream(base)).getAttributeInt("Orientation",0);}
            catch(Exception ignored){}
        }
        BitmapFactory.Options opt=new BitmapFactory.Options();
        opt.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(base,0,base.length,opt);
        if(orientation==0&&opt.outHeight>opt.outWidth&&rotation%180!=0)rotation=0;
        if(orientation!=0)rotation=orientation==6||orientation==5?90:orientation==8||orientation==7?270:orientation==3||orientation==4?180:0;
        int max=Math.max(opt.outWidth,opt.outHeight);
        if(max<=0)throw new IOException();
        opt.inJustDecodeBounds=false;opt.inSampleSize=1;
        while(max/opt.inSampleSize>1920)opt.inSampleSize*=2;
        Bitmap a=BitmapFactory.decodeByteArray(base,0,base.length,opt);
        if(a==null)throw new IOException();
        Matrix m=new Matrix();m.postRotate(rotation);
        if(orientation==2||orientation==4||orientation==5||orientation==7)m.postScale(-1,1);
        Bitmap upright=Bitmap.createBitmap(a,0,0,a.getWidth(),a.getHeight(),m,true);
        if(upright!=a)a.recycle();
        Bitmap b=BitmapFactory.decodeFile(saved.getAbsolutePath(),opt);
        if(b==null)throw new IOException();
        // Exclude the added footer so the two pictures have the same field of view.
        if(b.getHeight()>upright.getHeight()&&b.getWidth()==upright.getWidth()){
            Bitmap cropped=Bitmap.createBitmap(b,0,0,b.getWidth(),upright.getHeight());
            if(b!=cropped)b.recycle();
            b=cropped;
        }
        return new Comparison(upright,b);
    }
    void show(MainActivity host){
        Dialog dialog=new Dialog(host,android.R.style.Theme_Material_NoActionBar_Fullscreen);
        LinearLayout column=new LinearLayout(host);column.setOrientation(LinearLayout.VERTICAL);
        column.setBackgroundColor(0xff090909);
        TextView title=host.label("成片",17);column.addView(title,-1,host.dp(60));
        ImageView view=new ImageView(host);view.setImageBitmap(after);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        column.addView(view,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout bar=new LinearLayout(host);
        TextView close=host.label("关闭",15),hold=host.label("按住看原片",14),zoom=host.label("放大",15),like=host.label("记住风格",14);
        for(TextView item:new TextView[]{zoom,hold,like,close})bar.addView(item,new LinearLayout.LayoutParams(0,-1,1));
        column.addView(bar,-1,host.dp(76));hold.setTextColor(MainActivity.GOLD);
        like.setOnClickListener(v->host.tastes.saveLast());
        close.setOnClickListener(v->dialog.dismiss());
        zoom.setOnClickListener(v->{
            float f=view.getScaleX()>1?1:2;
            view.setScaleX(f);view.setScaleY(f);zoom.setText(f==1?"放大":"还原");
        });
        // Clip the zoomed photo to its own area, leaving the controls unobstructed.
        FrameLayout window=new FrameLayout(host);column.removeView(view);
        window.addView(view,-1,-1);column.addView(window,1,new LinearLayout.LayoutParams(-1,0,1));
        hold.setOnTouchListener((v,event)->{
            int action=event.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){title.setText("对照原片");view.setImageBitmap(before);}
            else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
                title.setText("成片");view.setImageBitmap(after);
            }
            return true;
        });
        dialog.setContentView(column);
        dialog.setOnShowListener(x->{if(host.voiceEnabled)host.voice.pause();});
        dialog.setOnDismissListener(x->{if(host.active&&host.live&&host.voiceEnabled)host.voice.resume();});
        dialog.show();
    }
}
