package cn.cj.lightcam;

import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;
import static cn.cj.lightcam.Optics.*;

/** Local JPEG rendering. Estimates residual noise, protects broad transitions and
 *  clean edges, and treats chroma noise separately from luminance detail. */
final class Develop {
    static int noise(Mat src){
        // Median absolute diagonal Haar response in the low-gradient patches.
        int[] hist=new int[511];int count=0;
        int w=src.cols();byte[] pair=new byte[6*w];
        for(int y=1;y<src.rows()-1;y+=Math.max(4,src.rows()/210)){
            src.get(y,0,pair);
            for(int x=3;x<w*3-3;x+=15){
                int u=x+3*w;
                int a=luma(pair,x),b=luma(pair,x+3),c=luma(pair,u),d=luma(pair,u+3);
                if(a<9||a>246||Math.abs(a-d)+Math.abs(b-c)>48)continue;
                hist[Math.abs(a-b-c+d)]++;count++;
            }
        }
        if(count<100)return 2;
        int mid=0,need=count/2;
        while((need-=hist[mid])>0)mid++;
        return Math.max(1,Math.min(12,(int)Math.round(mid*.7413)));
    }
    private static Mat surround(Mat src){
        // Self-guided filter: a=var/(var+eps), b=mean*(1-a).
        // Fit at preview scale to keep the temporary buffers bounded.
        int w=src.cols(),h=src.rows();double scale=Math.min(1.,720./Math.max(w,h));
        Mat y=new Mat(),mean=new Mat(),squares=new Mat(),a=new Mat(),b=new Mat(),den=new Mat();
        Mat output=new Mat();
        try{
            Imgproc.resize(src,y,new Size(Math.round(w*scale),Math.round(h*scale)),0,0,Imgproc.INTER_AREA);
            Imgproc.cvtColor(y,y,Imgproc.COLOR_BGR2GRAY);y.convertTo(y,CvType.CV_32F);
            Size window=new Size(31,31);
            Imgproc.blur(y,mean,window);Core.multiply(y,y,squares);Imgproc.blur(squares,squares,window);
            Core.multiply(mean,mean,den);Core.subtract(squares,den,a);
            Core.add(a,Scalar.all(324),den);Core.divide(a,den,a);
            Core.multiply(a,mean,b);Core.subtract(mean,b,b);
            Imgproc.blur(a,a,window);Imgproc.blur(b,b,window);
            Core.multiply(a,y,y);Core.add(y,b,y);y.convertTo(y,CvType.CV_8U);
            Imgproc.resize(y,output,src.size(),0,0,Imgproc.INTER_LINEAR);
            return output;
        }catch(RuntimeException|Error e){output.release();throw e;}
        finally{for(Mat m:new Mat[]{y,mean,squares,a,b,den})m.release();}
    }
    static void finish(Mat src,boolean night,int accepted,boolean dynamic){
        int n=noise(src);
        if(!night||n<6)Optics.correct(src);
        int width=src.cols(),height=src.rows(),step=64;
        Mat context=surround(src),blur=new Mat();
        try{
            int[] lift=new int[256];
            for(int y=0;y<256;y++){
                double t=y/255.;
                if(night&&accepted>=2)lift[y]=(int)Math.round(78*t*Math.pow(1-t,2)/(t+.34));
                else if(dynamic)lift[y]=(int)Math.round(28*t*(1-t)*(.52-t));
            }
            int threshold=Math.min(13,2+n+(night?2:0));
            int smooth=Math.min(185,Math.max(0,n-1)*20+(night?65:0));
            byte[] rgb=new byte[step*width*3],prior=new byte[rgb.length],low=new byte[rgb.length],wide=new byte[step*width];
            for(int y=0;y<height;y+=step){
                int rows=Math.min(height-y,step),top=Math.max(0,y-3);
                Mat tile=src.rowRange(top,Math.min(height,y+rows+3));
                try{Imgproc.GaussianBlur(tile,blur,new Size(5,5),1.08);}finally{tile.release();}
                src.get(y,0,rgb);context.get(y,0,wide);blur.get(y-top,0,low);
                for(int i=0,j=0;i<rows*width;i++,j+=3){
                    int v=luma(rgb,j),avg=luma(low,j),hp=v-avg,s=Math.abs(hp),radius=wide[i]&255;
                    // Small-scale edge gain fades out before reaching strong step edges.
                    int edge=Math.max(0,Math.min(s-threshold,38-s));
                    int detail=edge*(night?15:26)/100;
                    if(hp<0)detail=-detail;
                    if(s<=n&&n>3)detail=-hp/4;
                    int local=Math.min(5,Math.max(-5,(v-radius)/(night?18:10)));
                    int delta=lift[v]+detail+local;
                    int roll=Math.min(32,Math.min(v,255-v)*2);
                    delta=delta*roll/32;
                    int chroma=0;
                    for(int k=j;k<j+3;k++)chroma=Math.max(chroma,Math.abs((rgb[k]&255)-(low[k]&255)-hp));
                    int gate=Math.max(0,Math.min(24,32-chroma))*Math.max(0,24-s);
                    int factor=smooth*gate/(24*24);
                    for(int k=j;k<j+3;k++){
                        int x=rgb[k]&255;
                        rgb[k]=(byte)clamp(x+delta+((((low[k]&255)+hp-x)*factor+128)>>8));
                    }
                }
                if(y>0)src.put(y-step,0,prior,0,step*width*3);
                if(y+rows==height)src.put(y,0,rgb,0,rows*width*3);
                byte[] swap=prior;prior=rgb;rgb=swap;
            }
        }finally{context.release();blur.release();}
    }
}
