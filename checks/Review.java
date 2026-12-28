package cn.cj.lightcam;
import java.awt.*;
import java.awt.geom.*;
import java.awt.font.*;
import java.awt.image.*;
import java.io.*;
import javax.imageio.ImageIO;
import java.util.*;
public class Review implements FrameDesign.Ink {
    Graphics2D g;
    static Font font(String key){
        try{return Font.createFont(Font.TRUETYPE_FONT,new File("app/src/main/assets/type/LightCam-"+key+".ttf"));}
        catch(Exception e){throw new RuntimeException(e);}
    }
    static Font face=font("Bold"),book=font("Book");
    public void text(String str,float x,float y,float max,float size,float track,boolean bold,int color){
        Font f=(bold?face:book).deriveFont(size).deriveFont(Collections.singletonMap(TextAttribute.TRACKING,track));
        double w=f.getStringBounds(str,g.getFontRenderContext()).getWidth();
        if(w>max)f=f.deriveFont(size*max/(float)w);
        if(w>0&&max==351&&w>.9*max&&w<max)f=f.deriveFont(AffineTransform.getScaleInstance(max/w,1));
        g.setFont(f);g.setColor(new Color(color,true));
        Rectangle2D ink=f.createGlyphVector(g.getFontRenderContext(),str).getVisualBounds();
        g.drawString(str,(float)(x-ink.getX()),(float)(y-ink.getCenterY()));
    }
    public void form(float x,float y,float s,int color,float... a){
        g.setColor(new Color(color,true));
        Path2D.Float line=new Path2D.Float(Path2D.WIND_EVEN_ODD);line.moveTo(x+a[0]*s,y+a[1]*s);
        for(int i=2;i<a.length;){
            if(a[i]==FrameDesign.C){i++;
                line.curveTo(x+a[i++]*s,y+a[i++]*s,x+a[i++]*s,y+a[i++]*s,x+a[i++]*s,y+a[i++]*s);
            }else if(a[i]==FrameDesign.M){i++;line.closePath();line.moveTo(x+a[i++]*s,y+a[i++]*s);}
            else line.lineTo(x+a[i++]*s,y+a[i++]*s);
        }
        line.closePath();g.fill(line);
    }
    public void rect(float l,float t,float r,float b,int color){g.setColor(new Color(color,true));g.fill(new Rectangle2D.Float(l,t,r-l,b-t));}
    public void circle(float x,float y,float r,int color){g.setColor(new Color(color,true));g.fill(new Ellipse2D.Float(x-r,y-r,r*2,r*2));}
    public void stroke(float x,float y,float s,float weight,int color,float... a){
        g.setColor(new Color(color,true));
        g.setStroke(new BasicStroke(s*weight,s<1?BasicStroke.CAP_ROUND:BasicStroke.CAP_SQUARE,BasicStroke.JOIN_ROUND));
        Path2D.Float line=new Path2D.Float();line.moveTo(x+a[0]*s,y+a[1]*s);
        for(int i=2;i<a.length;){
            if(a[i]==FrameDesign.C){i++;
                line.curveTo(x+a[i++]*s,y+a[i++]*s,x+a[i++]*s,y+a[i++]*s,x+a[i++]*s,y+a[i++]*s);
            }else line.lineTo(x+a[i++]*s,y+a[i++]*s);
        }
        g.draw(line);
    }
    void scene(int kind){
        g.setPaint(new GradientPaint(0,0,new Color(kind==1?0x718fa1:0x97a8a5),0,214,new Color(kind==1?0xffd8ad:0xffe3ba)));
        g.fillRect(0,0,1000,240);
        int x=kind==1?720:293;
        circle(x,105,40,0xfffff2c9);
        Random rand=new Random(96);
        for(int j=0;j<4;j++){
            int base=135+22*j;
            int rgb=(kind==1?new int[]{0x93989b,0x6a7e86,0x465f6b,0x163644}:new int[]{0xceb395,0xb48767,0x935b48,0x482f2d})[j];
            g.setColor(new Color(rgb));
            Path2D.Float path=new Path2D.Float();path.moveTo(0,250);float drift=0;
            for(int i=0;i<=1000;i++){
                drift=(drift+(float)rand.nextGaussian()*(kind==1?.9f:.32f))*.993f;
                double xx=(kind==1?i:1000-i)+j*85;
                double dy=(1+Math.sin(xx*.005+j*.23))*26+Math.cos(xx*.019)*6+Math.sin(xx*.042)*1.9;
                path.lineTo(i,base-dy+drift+j*3);
            }
            path.lineTo(1000,250);path.closePath();g.fill(path);
        }
        Color water=new Color(kind==1?0x63828a:0xb97d59);
        g.setPaint(new GradientPaint(0,202,new Color(kind==1?0xc5b8ac:0xf7c896),0,272,water));
        g.fillRect(0,202,1000,78);
        for(int i=0;i<1200;i++){
            int l=rand.nextInt(1000),t=202+rand.nextInt(78);
            rect(l,t,l+rand.nextInt(18),t+.7f,Math.abs(x-l)<(t-189)*.62?0x99ffe3bd:0x243b4349);
        }
        int u=kind==1?654:349;
        g.setColor(new Color(0xfff8e9));g.fillPolygon(new int[]{u-22,u,u},new int[]{235,187,235},3);
        g.setColor(new Color(0x2b373e));g.fillPolygon(new int[]{u-26,u+12,u+6,u-20},new int[]{238,238,244,244},4);
        rect(u,185,u+1,239,0xff31383f);
    }
    void draw()throws Exception{
        BufferedImage b=new BufferedImage(1280,1739,BufferedImage.TYPE_INT_RGB);
        g=b.createGraphics();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS,RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        rect(0,0,1280,1739,0xffececee);
        for(int k=4;k>=1;k--){
            int top=k==4?0:k==3?420:k==2?814:1309;
            g.setTransform(AffineTransform.getTranslateInstance(0,top));
            g.setClip(0,0,1280,260);g.scale(1.28,1.28);g.translate(0,-76);scene(k);g.setClip(null);
            g.setTransform(AffineTransform.getTranslateInstance(0,top+260));
            FrameDesign.draw(this,1280,k,Handset.resolve(new FileInputStream("app/src/main/assets/models.tsv"),"OnePlus","OnePlus","PJF110","OP5CFBL1"),"2026.12.22  17:35:20",k==1?"23mm  f/1.63  1/95s  ISO400":"85mm  f/2.8  1/29s  ISO3200");
        }
        g.dispose();ImageIO.write(b,"png",new File("build/watermarks.png"));
    }
    static void verify(){
        for(String z:new String[]{"拍视频","录视频","开始录像","开始录制"}){
            if(VoiceAction.forState(z,false)!=VoiceAction.START||VoiceAction.forState(z,true)!=VoiceAction.NONE)throw new AssertionError(z);
        }
        for(String z:new String[]{"停止录像","停止录制","结束录像","结束录制"}){
            if(VoiceAction.forState(z,true)!=VoiceAction.STOP||VoiceAction.forState(z,false)!=VoiceAction.NONE)throw new AssertionError(z);
        }
        for(String z:new String[]{"拍照","拍照片","拍张照","拍一张","笑一个","茄子"}){
            if(VoiceAction.forState(z,false)!=VoiceAction.PHOTO||VoiceAction.forState(z,true)!=VoiceAction.NONE)throw new AssertionError(z);
        }
        for(String z:new String[]{"取消","今日天气","不要拍照","不要录像",null}){
            if(VoiceAction.forState(z,true)!=VoiceAction.NONE||VoiceAction.forState(z,false)!=VoiceAction.NONE)throw new AssertionError();
        }
        if(FrameDesign.height(1280,1707,2)!=213)throw new AssertionError();
        System.out.println("38 command+state checks and reference height passed.");
    }
    void controls()throws Exception{
        BufferedImage b=new BufferedImage(1170,186,BufferedImage.TYPE_INT_RGB);
        g=b.createGraphics();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.scale(3,3);g.setColor(new Color(0x202022));
        for(int x:new int[]{14,270})g.fillRoundRect(x,9,106,44,44,44);
        g.fillOval(176,12,38,38);
        sym(Symbols.LIGHT,42,31,false,22);sym(Symbols.MIC,92,31,true,22);
        sym(Symbols.MORE,195,31,false,20);sym(Symbols.FILTER,298,31,false,22);sym(Symbols.FRAME,348,31,true,22);
        g.dispose();ImageIO.write(b,"png",new File("build/controls.png"));
    }
    void sym(int icon,int x,int y,boolean on,int size){
        AffineTransform save=g.getTransform();g.translate(x-size*.5,y-size*.5);g.scale(size/24.,size/24.);
        g.setColor(on?new Color(0xffd54a):Color.WHITE);
        g.setStroke(new BasicStroke(Symbols.weight(icon),BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
        Path2D.Float path=new Path2D.Float();
        String[] a=Symbols.path(icon,on).split(" ");
        for(int i=0;i<a.length;){
            switch(a[i++]){
                case "M":path.moveTo(n(a[i++]),n(a[i++]));break;
                case "L":path.lineTo(n(a[i++]),n(a[i++]));break;
                case "C":path.curveTo(n(a[i++]),n(a[i++]),n(a[i++]),n(a[i++]),n(a[i++]),n(a[i++]));break;
                case "Z":path.closePath();break;
                default:throw new AssertionError(icon);
            }
        }
        g.draw(path);g.setTransform(save);
    }
    float n(String x){return Float.parseFloat(x);}
    public static void main(String[] args)throws Exception{
        new Review().draw();new Review().controls();
        verify();
        for(int k=0;k<=6;k++){
            Tone t=new Tone(k);int[] rgb=new int[256];for(int i=0;i<256;i++)rgb[i]=0xff000000|i*65793;
            int[] copy=rgb.clone();t.apply(rgb,rgb.length);
            if(k==0&&!Arrays.equals(rgb,copy))throw new Error();
            for(int i=1;i<256;i++)if(((rgb[i]>>8)&255)<((rgb[i-1]>>8)&255))throw new Error();
            for(int i=0;i<256;i++)for(int j=0;j<256;j++){
                for(int l=0;l<256;l++)rgb[l]=(i<<16)|(j<<8)|l;
                t.apply(rgb,rgb.length);
            }
        }
        System.out.println("original unchanged, monotone neutral green channel, RGB sweep passed");
    }
}
