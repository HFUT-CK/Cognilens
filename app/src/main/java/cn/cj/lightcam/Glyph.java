package cn.cj.lightcam;
import android.graphics.*;
import android.graphics.drawable.Drawable;

final class Glyph extends Drawable {
    static final int LIGHT=Symbols.LIGHT, LENS=Symbols.LENS, FILTER=Symbols.FILTER,FRAME=Symbols.FRAME,
        MIC=Symbols.MIC,FLIP=Symbols.FLIP,ALBUM=Symbols.ALBUM,QUALITY=Symbols.QUALITY,MORE=Symbols.MORE,SOUND=Symbols.SOUND;
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    final Path shape=new Path();
    final boolean filled;
    Glyph(int icon,boolean on){
        filled=on&&icon==LIGHT;
        p.setColor(on&&icon!=MORE?MainActivity.GOLD:Color.WHITE);
        p.setStyle(filled?Paint.Style.FILL_AND_STROKE:Paint.Style.STROKE);
        p.setStrokeWidth(Symbols.weight(icon));p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
        String[] a=Symbols.path(icon,on).split(" ");
        for(int i=0;i<a.length;){
            switch(a[i++]){
                case "M":shape.moveTo(n(a[i++]),n(a[i++]));break;
                case "L":shape.lineTo(n(a[i++]),n(a[i++]));break;
                case "C":shape.cubicTo(n(a[i++]),n(a[i++]),n(a[i++]),n(a[i++]),n(a[i++]),n(a[i++]));break;
                case "Z":shape.close();break;
            }
        }
    }
    static float n(String s){return Float.parseFloat(s);}
    public void draw(Canvas c){
        Rect b=getBounds();float s=Math.min(b.width(),b.height())/24f;
        c.save();c.translate(b.exactCenterX()-12*s,b.exactCenterY()-12*s);c.scale(s,s);c.drawPath(shape,p);c.restore();
    }
    public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    public void setColorFilter(ColorFilter f){p.setColorFilter(f);invalidateSelf();}
    public void setAlpha(int a){p.setAlpha(a);invalidateSelf();}
}
