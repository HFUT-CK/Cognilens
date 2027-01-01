package cn.cj.lightcam;

import java.awt.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.io.File;

/** Synthetic swatches, passed through the actual photo lookup. */
public class Swatches {
    static final int W=1818,H=892;
    static void label(Graphics2D g,String msg,int x,int y,int size,int weight,int color){
        g.setFont(new Font("Microsoft YaHei",weight,size));g.setColor(new Color(color));g.drawString(msg,x,y);
    }
    static int blend(int a,int b,double k){
        int u=0;
        for(int shift=0;shift<=16;shift+=8)u|=(int)Math.round(((a>>shift)&255)*(1-k)+((b>>shift)&255)*k)<<shift;
        return u;
    }
    public static void main(String[] args)throws Exception{
        BufferedImage page=new BufferedImage(W,H,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=page.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0x151719));g.fillRect(0,0,W,H);
        String[] names={"原色","徕卡 · 经典","徕卡 · 生动","哈苏 · 自然","电影胶片","柔光人像","银盐黑白"};
        String[] caption={"相机输入","较深的暗部和柔和的绿色","更鲜明的对比和色彩","柔和过渡与肤色保护","冷影暖光与柔和高光","柔和肤色与暖中间调","单色影调与明暗层次"};
        int[] styles={0,1,3,2,4,5,6};
        String[] group={"灰阶","肤色","红色","绿色","蓝色","高饱和色"};
        int[][] stops={{0,0x808080,0xffffff},{0x553326,0xc68460,0xffe0bf},{0x511625,0xc2382c,0xff9a7b},{0x163629,0x53843c,0xc3d594},{0x102b46,0x3285b4,0xc1e4fa}};
        label(g,"知镜 Cognilens",56,74,31,Font.BOLD,0xf2eee8);
        label(g,"1.11    /    固定滤镜对比    /    关闭 AI 调色",346,73,23,0,0xc3c8cc);
        label(g,"相同输入    ·    sRGB",1510,74,19,0,0xa5adb5);
        int w=212,h=76;
        for(int j=0;j<6;j++)label(g,group[j],56,264+j*96,20,0,0xb7babe);
        for(int m=0;m<7;m++){
            int x=168+230*m;
            Tone tone=new Tone(styles[m]);
            label(g,names[m],x,151,26,1,0xfffcf7);
            label(g,caption[m],x,186,17,0,0xaeb5bd);
            for(int j=0;j<6;j++){
                int y=220+j*96;
                int[] band=new int[w*h];
                for(int u=0;u<w;u++){
                    double t=u/(double)(w-1);
                    int c;
                    if(j==5)c=Color.HSBtoRGB((u*9/w)/9f,.80f,.85f);
                    else{
                        int[] s=stops[j];
                        c=t<.5?blend(s[0],s[1],t*2):blend(s[1],s[2],t*2-1);
                    }
                    for(int v=0;v<h;v++)band[v*w+u]=c;
                }
                int radius=Finish.radius(styles[m],w,h);
                Finish.strip(tone,styles[m],radius==0?band:band.clone(),band,w,h,h,0,0,h,radius);
                page.setRGB(x,y,w,h,band,0,w);
            }
        }
        label(g,"合成色卡经应用内调色代码处理。实拍颜色还受镜头、曝光和白平衡影响。",56,845,19,0,0xa4a9ae);
        g.dispose();ImageIO.write(page,"png",new File("build/colors.png"));
    }
}
