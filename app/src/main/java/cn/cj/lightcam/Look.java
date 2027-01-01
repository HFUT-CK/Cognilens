package cn.cj.lightcam;

import android.graphics.*;
import android.os.Build;
import java.io.*;
import java.util.Locale;

final class Look {
    static final String[] NAMES={"原色","徕卡 · 经典","哈苏 · 自然","徕卡 · 生动","电影胶片","柔光人像","银盐黑白"};
    static float[] matrix(int style){
        if(style==1)return new float[]{
            .96f,.212f,.026f,0,-35,
            .067f,1.10f,.022f,0,-35,
            .071f,.21f,.895f,0,-33,
            0,0,0,1,0};
        if(style==2)return new float[]{
            1.016f,-.066f,-.022f,0,24,
            -.024f,.963f,-.011f,0,24,
            -.037f,-.051f,1.016f,0,24,
            0,0,0,1,0};
        if(style==3)return new float[]{
            1.73f,-.37f,-.063f,0,-30,
            -.13f,1.465f,-.038f,0,-30,
            -.111f,-.36f,1.768f,0,-30,
            0,0,0,1,0};
        if(style==4)return new float[]{
            .85f,.12f,.018f,0,2,
            .04f,.827f,.02f,0,12,
            .05f,.128f,.58f,0,29,
            0,0,0,1,0};
        if(style==5)return new float[]{
            .816f,.125f,.013f,0,32,
            .045f,.885f,.013f,0,24,
            .044f,.136f,.74f,0,21,
            0,0,0,1,0};
        if(style==6)return new float[]{
            .337f,.642f,.091f,0,-8,
            .337f,.642f,.091f,0,-8,
            .337f,.642f,.091f,0,-8,
            0,0,0,1,0};
        return new ColorMatrix().getArray();
    }
    static Paint color(int style,Taste recipe){
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        if(style!=0||recipe.active()){
            ColorMatrix preview=new ColorMatrix(matrix(style));
            ColorMatrix saturation=new ColorMatrix();saturation.setSaturation(1+recipe.v[2]*.0055f);
            preview.postConcat(saturation);
            float gain=1+recipe.v[3]*.003f;
            float lift=(1-gain)*126+recipe.v[0]*.29f+recipe.v[4]*.1f;
            float warmth=style==6?0:recipe.v[1]*.20f;
            preview.postConcat(new ColorMatrix(new float[]{gain,0,0,0,lift+warmth,0,gain,0,0,lift,0,0,gain,0,lift-warmth,0,0,0,1,0}));
            p.setColorFilter(new ColorMatrixColorFilter(preview));
        }
        return p;
    }
    static String time(){
        return new java.text.SimpleDateFormat("yyyy.MM.dd  HH:mm:ss",Locale.ROOT).format(new java.util.Date());
    }
    static volatile String detected="Android";
    private static volatile String override="";
    static void initialize(android.content.Context ctx,java.util.concurrent.Executor io){
        final android.content.Context app=ctx.getApplicationContext();
        override=app.getSharedPreferences("watermark",0).getString("label","");
        String brand=Build.BRAND,model=Build.MODEL;
        String cacheKey=brand+"|"+model+"|"+Build.DEVICE+"|v16";
        android.content.SharedPreferences prefs=app.getSharedPreferences("retailName",0);
        String found=prefs.getString(cacheKey,null);
        if(found!=null){detected=found;return;}
        detected=Handset.fallback(brand,model);
        io.execute(()->{
            try{
                String retail=Handset.resolve(app.getAssets().open("models.tsv"),brand,Build.MANUFACTURER,model,Build.DEVICE);
                detected=retail;
                prefs.edit().putString(cacheKey,retail).apply();
            }catch(IOException ignored){}
        });
    }
    static void rename(android.content.Context ctx,String name){
        override=name.trim().replaceAll("[\\p{Cntrl}]"," ");
        ctx.getSharedPreferences("watermark",0).edit().putString("label",override).apply();
    }
    static String model(){String value=override;return value.isEmpty()?detected:value;}
    static String settings(android.media.ExifInterface ex){
        if(ex==null)return "";
        double eq=ex.getAttributeDouble("FocalLengthIn35mmFilm",0);
        double mm=ex.getAttributeDouble("FocalLength",0),ap=ex.getAttributeDouble("FNumber",0);
        double sec=ex.getAttributeDouble("ExposureTime",0);
        int iso=ex.getAttributeInt("ISOSpeedRatings",0);
        if(iso==0)iso=ex.getAttributeInt("PhotographicSensitivity",0);
        StringBuilder t=new StringBuilder();
        if(eq>0&&eq<65535)t.append(Math.round(eq)+"mm  ");
        else if(mm>0)t.append(String.format(Locale.ROOT,"%.1fmm  ",mm));
        if(ap>0)t.append(String.format(Locale.ROOT,"f/%.1f  ",ap));
        if(sec>0)t.append(sec<.5?"1/"+Math.round(1/sec)+"s  ":String.format(Locale.ROOT,"%.2fs  ",sec));
        if(iso>0)t.append("ISO"+iso);
        return t.toString().trim();
    }
    private static Typeface face=Typeface.DEFAULT_BOLD,book=Typeface.DEFAULT;
    static void loadFonts(android.content.res.AssetManager assets){
        try{
            face=Typeface.createFromAsset(assets,"type/LightCam-Bold.ttf");
            book=Typeface.createFromAsset(assets,"type/LightCam-Book.ttf");
        }catch(RuntimeException ignored){}
    }
    static class Pen implements FrameDesign.Ink {
        final Canvas canvas;
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
        Pen(Canvas c){canvas=c;}
        public void rect(float l,float t,float r,float b,int color){
            p.setStyle(Paint.Style.FILL);p.setColor(color);canvas.drawRect(l,t,r,b,p);
        }
        public void circle(float x,float y,float r,int color){
            p.setStyle(Paint.Style.FILL);p.setColor(color);canvas.drawCircle(x,y,r,p);
        }
        public void form(float x,float y,float s,int color,float... a){
            p.setStyle(Paint.Style.FILL);p.setColor(color);
            Path line=new Path();line.setFillType(Path.FillType.EVEN_ODD);
            line.moveTo(x+s*a[0],y+s*a[1]);
            for(int i=2;i<a.length;){
                if(a[i]==FrameDesign.C){i++;
                    line.cubicTo(x+a[i++]*s,y+a[i++]*s,x+a[i++]*s,y+a[i++]*s,x+a[i++]*s,y+a[i++]*s);
                }else if(a[i]==FrameDesign.M){i++;line.close();line.moveTo(x+a[i++]*s,y+a[i++]*s);}
                else line.lineTo(x+a[i++]*s,y+a[i++]*s);
            }
            line.close();canvas.drawPath(line,p);
        }
        public void stroke(float x,float y,float s,float weight,int color,float... a){
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(s*weight);p.setColor(color);
            p.setStrokeCap(s<1?Paint.Cap.ROUND:Paint.Cap.SQUARE);p.setStrokeJoin(Paint.Join.ROUND);
            Path line=new Path();line.moveTo(x+s*a[0],y+s*a[1]);
            for(int i=2;i<a.length;){
                if(a[i]==FrameDesign.C){i++;
                    line.cubicTo(x+a[i++]*s,y+a[i++]*s,x+a[i++]*s,y+a[i++]*s,x+a[i++]*s,y+a[i++]*s);
                }else line.lineTo(x+a[i++]*s,y+a[i++]*s);
            }
            canvas.drawPath(line,p);
        }
        public void text(String text,float x,float y,float max,float size,float tracking,boolean bold,int color){
            p.setStyle(Paint.Style.FILL);p.setColor(color);
            p.setTypeface(bold?face:book);p.setTextScaleX(1f);
            p.setLetterSpacing(tracking);p.setTextSize(size);
            float width=p.measureText(text);
            if(width>max)p.setTextSize(size*max/width);
            if(width>0&&max==351&&width>.90f*max&&width<max)p.setTextScaleX(max/width);
            Rect ink=new Rect();p.getTextBounds(text,0,text.length(),ink);
            canvas.drawText(text,x-ink.left,y-ink.exactCenterY(),p);
        }
    }
    static void footer(Canvas c,int y,int h,int kind,String when,String params,String label){
        int w=c.getWidth();float u=FrameDesign.unit(w,h);
        c.save();c.translate(0,y);c.scale(u,u);
        FrameDesign.draw(new Pen(c),w/u,kind,label,when,params);
        c.restore();
    }
    static void mark(Canvas c,int kind,String when,String params){
        int h=c.getHeight();
        footer(c,h-FrameDesign.height(c.getWidth(),h,kind),h,kind,when,params,model());
    }
    static void copyExif(android.media.ExifInterface from,File file,int width,int height)throws IOException{
        if(from==null)return;
        android.media.ExifInterface ex=new android.media.ExifInterface(file.getAbsolutePath());
        for(String key:new String[]{"Make","Model","DateTime","DateTimeOriginal","DateTimeDigitized",
            "ExposureTime","FNumber","ISOSpeedRatings","FocalLength","FocalLengthIn35mmFilm",
            "PhotographicSensitivity","WhiteBalance","Flash","ExposureBiasValue","LensModel"}){
            String v=from.getAttribute(key);if(v!=null)ex.setAttribute(key,v);
        }
        ex.setAttribute("Orientation","1");
        ex.setAttribute("ImageWidth",Integer.toString(width));
        ex.setAttribute("ImageLength",Integer.toString(height));
        ex.setAttribute("Software","Tingluyo 1.13.0");
        ex.saveAttributes();
    }
    // A single output buffer plus a strip decoder. Do not shrink the source for effects.
    @SuppressWarnings("deprecation")
    static void jpeg(byte[] data,int style,int kind,int angle,String when,File file,String label,Fusion merged,Taste taste)throws IOException{
        android.media.ExifInterface ex=null;
        try{
            if(Build.VERSION.SDK_INT>=24)ex=new android.media.ExifInterface(new ByteArrayInputStream(data));
            else{
                try(FileOutputStream tmp=new FileOutputStream(file)){tmp.write(data);}
                ex=new android.media.ExifInterface(file.getAbsolutePath());
            }
        }catch(IOException|RuntimeException ignored){}
        int orientation=ex==null?0:ex.getAttributeInt("Orientation",0);
        boolean sensor=merged!=null&&merged.raw;
        if(sensor)orientation=0;
        if(label==null){
            String shot=ex==null?null:ex.getAttribute("DateTimeOriginal");
            String cam=ex==null?null:ex.getAttribute("Model");
            label=cam==null||cam.trim().isEmpty()?"Tingluyo":cam;
            when=shot==null?"":shot;
        }
        boolean mirror=orientation==2||orientation==4||orientation==5||orientation==7;
        if(orientation!=0)angle=orientation==6||orientation==5?90:orientation==8||orientation==7?270:orientation==3||orientation==4?180:0;
        BitmapRegionDecoder reader=BitmapRegionDecoder.newInstance(data,0,data.length,false);
        if(reader==null)throw new IOException();
        Bitmap dst=null;
        try{
            int sw=sensor?merged.width():reader.getWidth(),sh=sensor?merged.height():reader.getHeight();
            if(!sensor&&orientation==0&&sh>sw&&angle%180!=0)angle=0;
            int w=angle%180==0?sw:sh,h=angle%180==0?sh:sw;
            int footer=kind==0?0:FrameDesign.height(w,h,kind);
            dst=Bitmap.createBitmap(w,h+footer,Bitmap.Config.ARGB_8888);
            Canvas canvas=new Canvas(dst);canvas.drawColor(Color.WHITE);
            canvas.save();canvas.translate(w/2f,h/2f);if(mirror)canvas.scale(-1,1);canvas.rotate(angle);canvas.translate(-sw/2f,-sh/2f);
            BitmapFactory.Options opt=new BitmapFactory.Options();
            opt.inMutable=true;opt.inPreferredConfig=Bitmap.Config.ARGB_8888;
            if(Build.VERSION.SDK_INT>=26)opt.inPreferredColorSpace=ColorSpace.get(ColorSpace.Named.SRGB);
            int radius=Finish.radius(style,sw,sh),step=radius>0?128:256;
            boolean grade=style!=0||taste.active();
            int[] band=!grade&&merged==null?null:new int[step*sw];
            int[] source=radius==0?band:new int[(step+2*radius)*sw];
            Tone tone=taste.withFilter(style).blend(merged!=null&&merged.scene!=null?merged.scene:new Tone(style));
            for(int top=0;top<sh;top+=step){
                int rows=Math.min(step,sh-top),start=Math.max(0,top-radius),end=Math.min(sh,top+rows+radius);
                if(merged!=null)merged.pixels(start,end-start,sw,source);
                else{
                    Bitmap strip=reader.decodeRegion(new Rect(0,start,sw,end),opt);
                    if(strip==null)throw new IOException();
                    try{
                        if(!grade){
                            canvas.drawBitmap(strip,null,new Rect(0,top,sw,top+rows),null);
                            continue;
                        }
                        strip.getPixels(source,0,sw,0,0,sw,end-start);
                    }finally{strip.recycle();}
                }
                Finish.strip(tone,style,source,band,sw,sh,end-start,top-start,top,rows,radius);
                canvas.drawBitmap(band,0,sw,0,top,sw,rows,false,null);
            }
            canvas.restore();
            if(kind!=0)footer(canvas,h,h,kind,when,settings(ex),label);
            try(FileOutputStream out=new FileOutputStream(file)){
                if(!dst.compress(Bitmap.CompressFormat.JPEG,98,out))throw new IOException();
            }
            dst.recycle();dst=null;
            copyExif(ex,file,w,h+footer);
        }finally{reader.recycle();if(dst!=null)dst.recycle();}
    }
}
