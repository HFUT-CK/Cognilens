package cn.cj.lightcam;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;

/** Desktop regression test. Run with a landscape JPEG and an output directory.
 * Exports a fixed RGBA frame and the exact shader for optional device comparisons. */
public final class FilterCheck {
    static final int W=512,H=384;
    static String[] names={"原色","徕卡经典","哈苏自然","徕卡生动","电影胶片","柔光人像","银盐黑白"};
    static Path dir;
    static void check(boolean b,String reason){if(!b)throw new AssertionError(reason);}
    static int[] process(int[] src,int mode,int step,Taste recipe){
        int radius=Finish.radius(mode,W,H);
        int[] result=new int[W*H];
        Tone tone=recipe.withFilter(mode).blend(new Tone(mode));
        for(int y=0;y<H;y+=step){
            int n=Math.min(H-y,step),lo=Math.max(0,y-radius),hi=Math.min(H,y+n+radius);
            int[] region=Arrays.copyOfRange(src,lo*W,hi*W),out=radius==0?region:new int[n*W];
            Finish.strip(tone,mode,region,out,W,H,hi-lo,y-lo,y,n,radius);
            System.arraycopy(out,0,result,y*W,n*W);
        }
        return result;
    }
    static double diff(int[] a,int[] b){
        long error=0;
        for(int j=0;j<a.length;j++)for(int s=0;s<=16;s+=8)error+=Math.abs((a[j]>>s&255)-(b[j]>>s&255));
        return error/(3.*a.length);
    }
    static void dump(String name,ByteBuffer data)throws Exception{
        byte[] a=new byte[data.remaining()];data.get(a);Files.write(dir.resolve(name),a);
    }
    static void write(String name,int[] pixels)throws Exception{
        ByteBuffer data=ByteBuffer.allocate(pixels.length*4);
        for(int c:pixels)data.putInt((c<<8)|255);
        data.flip();dump(name,data);
    }
    static BufferedImage frame(int[] pixels){
        BufferedImage b=new BufferedImage(W,H,BufferedImage.TYPE_INT_RGB);
        b.setRGB(0,0,W,H,pixels,0,W);return b;
    }
    public static void main(String[] args)throws Exception{
        dir=Paths.get(args[1]);Files.createDirectories(dir);
        BufferedImage photo=ImageIO.read(new File(args[0]));
        BufferedImage input=new BufferedImage(W,H,BufferedImage.TYPE_INT_RGB);
        Graphics2D draw=input.createGraphics();
        double scale=Math.max(W/(double)photo.getWidth(),H/(double)photo.getHeight());
        int w=(int)Math.ceil(photo.getWidth()*scale),h=(int)Math.ceil(photo.getHeight()*scale);
        draw.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        draw.drawImage(photo,(W-w)/2,(H-h)/2,w,h,null);draw.dispose();
        int[] src=input.getRGB(0,0,W,H,null,0,W);
        int[] grey=new int[W*H];
        Arrays.fill(grey,0xff808080);
        int[] classic=process(grey,1,71,Taste.initial(0));
        int centre=classic[W*(H/2)+W/2]&255;
        check((classic[0]&255)<centre*.84&&classic[0]==classic[W*H-1],"classic falloff");
        int[] natural=process(grey,2,71,Taste.initial(0));
        int neutral=natural[0];
        check(neutral==natural[W*H/2+W/2]&&(neutral&255)==(neutral>>8&255)&&(neutral&255)==(neutral>>16&255)
            &&(neutral&255)>140,"natural neutral midtones");
        int[] sample={0xff867654,0xff547686};
        new Tone(3).apply(sample,sample.length);
        int warm=(sample[0]>>16&255)-(sample[0]&255);
        int cool=(sample[1]&255)-(sample[1]>>16&255);
        check(cool>65&&warm<cool&&warm>=50,"vivid chroma with skin protection");
        write("input.rgba",src);dump("noise.bin",Finish.noise());
        Files.write(dir.resolve("test.frag"),LookShader.fragment(false).getBytes("UTF-8"));
        Files.write(dir.resolve("camera.frag"),LookShader.fragment(true).getBytes("UTF-8"));
        BufferedImage page=new BufferedImage(4*W+100,2*H+190,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=page.createGraphics();
        g.setColor(new Color(0x121415));g.fillRect(0,0,page.getWidth(),page.getHeight());
        g.setColor(new Color(0xf1eee7));g.setFont(new Font("Microsoft YaHei",Font.BOLD,30));
        g.drawString("听光语 Tingluyo     /     同一场景 · 六种风格",24,50);
        g.setFont(new Font("Microsoft YaHei",Font.PLAIN,22));
        g.drawString("Tingluyo 1.13.0     ·     已关闭 AI 调色和个性化",1550,50);
        int[][] all=new int[7][];
        for(int style=0;style<=6;style++){
            int[] rgb=process(src,style,128,Taste.initial(0));all[style]=rgb;
            check(Arrays.equals(rgb,process(src,style,H,Taste.initial(0))),"strip seam "+style);
            check(Arrays.equals(rgb,process(src,style,71,Taste.initial(0))),"odd strip "+style);
            if(style==0)check(Arrays.equals(src,rgb),"identity");
            if(style==6)for(int c:rgb)check((c&255)==(c>>8&255)&&(c&255)==(c>>16&255),"mono");
            if(style==4||style==5){
                int[] plain=src.clone();new Tone(style).apply(plain,plain.length);
                check(diff(rgb,plain)>.05,"missing spatial finish");
            }
            for(int i=0;i<style;i++)check(diff(rgb,all[i])>2,"duplicate styles "+i+"/"+style);
            System.out.printf(Locale.ROOT,"style %d delta from input %.3f%n",style,diff(src,rgb));
            if(style>0)dump("tone"+style+".rgba",new Tone(style).rgba());
            write("photo"+style+".rgba",rgb);
            int pos=style==2?3:style==3?2:style;
            int x=20+(pos%4)*(W+20),y=82+(pos/4)*(H+60);
            g.drawImage(frame(rgb),x,y,null);g.drawString(names[style],x,y+H+31);
        }
        g.setColor(new Color(0xe5b975));g.drawString("成片算法对照   /   sRGB",3*(W+20)+42,H+305);
        g.setColor(new Color(0xc1c4c7));g.drawString("同一输入、曝光和裁切",3*(W+20)+42,H+352);
        g.dispose();ImageIO.write(page,"png",dir.resolve("styles.png").toFile());
        check(Commands.local("用胶片滤镜",1,false).filter==4,"film voice");
        check(Commands.local("换成柔光滤镜",1,false).filter==5,"soft voice");
        System.out.println("PASS seven looks, spatial effects, strip seams and voice aliases");
    }
}
