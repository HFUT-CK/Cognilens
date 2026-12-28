package cn.cj.lightcam;

import java.util.*;
import org.opencv.core.*;
import org.opencv.calib3d.Calib3d;
import org.opencv.video.Video;
import org.opencv.imgproc.Imgproc;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.photo.MergeMertens;
import org.opencv.photo.Photo;
import static cn.cj.lightcam.Optics.*;

/** JPEG bursts, in sensor raster order. No orientation auto-rotation and no intermediate JPEG. */
final class Fusion implements AutoCloseable {
    static final int AUTO=-7,EXTERNAL=-8;
    static final int DETAIL=-2,STACK=-3,HDR=-4,NIGHT=-5;
    static int count(int mode){return mode==HDR?3:mode==STACK?4:mode==NIGHT?6:1;}
    static String name(int mode){
        switch(mode){
            case AUTO:return "AI 自动";
            case EXTERNAL:return "AI 调色";
            case DETAIL:return "细节增强";
            case STACK:return "多帧降噪";
            case NIGHT:return "手持夜景";
            case HDR:return "包围曝光 HDR";
            default:return "标准";
        }
    }
    private static boolean loaded;
    static synchronized void init(){
        if(loaded)return;
        if("Dalvik".equals(System.getProperty("java.vm.name"))){
            System.loadLibrary("c++_shared");
            System.loadLibrary("opencv_java4");
        }
        Core.setNumThreads(Math.min(4,Runtime.getRuntime().availableProcessors()));
        loaded=true;
    }
    private static Mat decode(byte[] data){
        MatOfByte bytes=new MatOfByte(data);
        try{
            Mat frame=Imgcodecs.imdecode(bytes,Imgcodecs.IMREAD_COLOR|Imgcodecs.IMREAD_IGNORE_ORIENTATION);
            if(frame.empty()){frame.release();throw new IllegalArgumentException("JPEG decode");}
            return frame;
        }finally{bytes.release();}
    }
    static Mat guide(Mat frame){
        double s=Math.min(1,960./Math.max(frame.cols(),frame.rows()));
        Mat small=new Mat();
        try{
            Imgproc.resize(frame,small,new Size(Math.round(frame.cols()*s),Math.round(frame.rows()*s)),0,0,Imgproc.INTER_AREA);
            if(frame.type()==CvType.CV_16UC4){
                Core.extractChannel(small,small,1);
                small.convertTo(small,CvType.CV_8U,1./74);
            }else Imgproc.cvtColor(small,small,Imgproc.COLOR_BGR2GRAY);
            Imgproc.GaussianBlur(small,small,new Size(5,5),1.1);
            Imgproc.equalizeHist(small,small);
            return small;
        }catch(RuntimeException|Error e){small.release();throw e;}
    }
    // Track the reference into each candidate, fit a rigid-like similarity with outlier rejection.
    // Never let a weak registration contaminate the whole photograph.
    static Mat align(Mat ref,Mat candidate){
        Mat other=guide(candidate),mask=new Mat();
        MatOfPoint features=new MatOfPoint();
        MatOfPoint2f start=new MatOfPoint2f(),end=new MatOfPoint2f();
        MatOfByte status=new MatOfByte();MatOfFloat err=new MatOfFloat();
        Mat affine=null;
        try{
            Imgproc.goodFeaturesToTrack(ref,features,360,.012,10);
            if(features.rows()<16)return null;
            start.fromArray(features.toArray());
            Video.calcOpticalFlowPyrLK(ref,other,start,end,status,err,new Size(21,21),3);
            ArrayList<Point> a=new ArrayList<>(),b=new ArrayList<>();
            Point[] p=start.toArray(),q=end.toArray();byte[] good=status.toArray();
            for(int i=0;i<good.length;i++){
                if(good[i]==0||Math.abs(p[i].x-q[i].x)>.1*ref.cols()||Math.abs(p[i].y-q[i].y)>.1*ref.rows())continue;
                a.add(q[i]);b.add(p[i]);
            }
            if(a.size()<14)return null;
            start.fromList(a);end.fromList(b);
            affine=Calib3d.estimateAffinePartial2D(start,end,mask,Calib3d.RANSAC,1.65);
            if(affine.empty()||Core.countNonZero(mask)<Math.max(12,a.size()*.55))return null;
            double[] t=new double[6];affine.get(0,0,t);
            if(Math.abs(t[0]-1)>.022||Math.abs(t[1])>.06||Math.abs(t[2])>.09*ref.cols()||Math.abs(t[5])>.09*ref.rows())return null;
            t[2]*=candidate.cols()/(double)ref.cols();
            t[5]*=candidate.rows()/(double)ref.rows();
            affine.put(0,0,t);
            Mat out=new Mat();
            try{
                Imgproc.warpAffine(candidate,out,affine,candidate.size(),Imgproc.INTER_LINEAR,Core.BORDER_CONSTANT);
                return out;
            }catch(RuntimeException|Error e){out.release();throw e;}
        }finally{
            for(Mat tmp:new Mat[]{other,mask,features,start,end,status,err,affine})if(tmp!=null)tmp.release();
        }
    }
    private static final int BAND=48;
    // Inspect reduced JPEGs before committing the burst. Use a different reference
    // only on a clear sharpness win, so subject motion seldom changes the timing.
    static double sharpness(byte[] data){
        MatOfByte bytes=new MatOfByte(data);Mat tiny=null;
        try{
            tiny=Imgcodecs.imdecode(bytes,Imgcodecs.IMREAD_REDUCED_GRAYSCALE_4|Imgcodecs.IMREAD_IGNORE_ORIENTATION);
            if(tiny.empty())return 0;
            Imgproc.GaussianBlur(tiny,tiny,new Size(3,3),.65);
            int w=tiny.cols();byte[] pix=new byte[w*tiny.rows()];tiny.get(0,0,pix);
            double score=0;
            for(int y=2;y<tiny.rows()-2;y+=2)for(int x=2;x<w-2;x+=2){
                int j=y*w+x;
                int d=Math.abs((pix[j-1]&255)-(pix[j+1]&255))+Math.abs((pix[j-w]&255)-(pix[j+w]&255));
                if(d>24)score+=Math.min(d*d,22500);
            }
            return score;
        }finally{bytes.release();if(tiny!=null)tiny.release();}
    }
    static int reference(List<byte[]> burst,int mode){
        if(burst.size()<2||mode==HDR)return 0;
        double first=sharpness(burst.get(0)),best=first*1.30;int pick=0;
        for(int i=1;i<burst.size();i++){
            double score=sharpness(burst.get(i));
            if(score>best){pick=i;best=score;}
        }
        return pick;
    }
    // Soft temporal gate. Preserve the reference in moving areas, including equal-luma colour changes.
    static void mix(Mat base,Mat next,int total,boolean night){
        int w=base.cols(),limit=night?40:30;
        byte[] a=new byte[w*BAND*3],b=new byte[a.length];
        for(int y=0;y<base.rows();y+=BAND){
            base.get(y,0,a);next.get(y,0,b);
            int bytes=w*3*Math.min(BAND,base.rows()-y);
            for(int i=0;i<bytes;i+=3){
                int v=luma(b,i);
                if(v==0)continue;
                int diff=Math.abs(luma(a,i)-v);
                if(i>=3*w&&i<bytes-3*w){
                    int above=luma(a,i-3*w)-luma(b,i-3*w);
                    int below=luma(a,i+3*w)-luma(b,i+3*w);
                    diff=Math.max(diff,Math.abs(above+below)/3);
                }
                for(int k=i;k<i+3;k++)diff=Math.max(diff,Math.abs((a[k]&255)-(b[k]&255))/2);
                if(diff>=limit)continue;
                int weight=Math.min(256,(limit-diff)*420/limit)/total;
                // High-contrast structure is more sensitive to fractional registration errors.
                if(i>=3&&i+6<=bytes&&i%(3*w)!=0&&(i+3)%(3*w)!=0){
                    int edge=Math.abs(luma(a,i-3)-luma(a,i+3));
                    weight=weight*(128-Math.min(96,edge))/128;
                }
                for(int k=i;k<i+3;k++){
                    int value=a[k]&255;
                    a[k]=(byte)(value+((((b[k]&255)-value)*weight+128)>>8));
                }
            }
            base.put(y,0,a,0,bytes);
        }
    }
    // Learn the actual exposure response from co-located JPEG values. Sensor exposure
    // ratios alone do not describe a phone's nonlinear ISP. Reject duplicated brackets.
    private static int[] response(Mat normal,Mat other,boolean dark){
        int[][] hist=new int[64][256];int w=normal.cols(),sampled=0,changed=0;
        byte[] a=new byte[3*w],b=new byte[3*w];
        for(int y=4;y<normal.rows()-4;y+=4){
            normal.get(y,0,a);other.get(y,0,b);
            for(int i=12;i<a.length-12;i+=12){
                int v=luma(a,i),u=luma(b,i);
                if(u==0)continue;
                hist[v>>2][u]++;
                if(v>=20&&v<=230){
                    sampled++;if((dark?v-u:u-v)>7)changed++;
                }
            }
        }
        if(sampled<128||changed<sampled*.5)return null;
        int[] table=new int[64];
        for(int i=0;i<64;i++){
            int sum=0;for(int f:hist[i])sum+=f;
            if(sum<8){table[i]=-1;continue;}
            int j=0,half=(sum+1)/2;
            while((half-=hist[i][j])>0)j++;
            table[i]=j;
        }
        return table;
    }
    // Mertens fusion at a bounded resolution for low-frequency tone. Recover
    // highlights/shadows from full-resolution bracket pixels with a motion gate.
    static boolean hdr(Mat normal,Mat dark,Mat light){
        int[] under=response(normal,dark,true),over=response(normal,light,false);
        if(under==null||over==null)return false;
        int w=normal.cols(),h=normal.rows();double s=Math.min(1,768./Math.max(w,h));
        Size size=new Size(Math.round(w*s),Math.round(h*s));
        ArrayList<Mat> small=new ArrayList<>();Mat target=new Mat(),guide=new Mat();
        MergeMertens merge=Photo.createMergeMertens(1f,.45f,1f);
        try{
            for(Mat m:new Mat[]{normal,dark,light}){
                Mat f=new Mat();small.add(f);
                Imgproc.resize(m,f,size,0,0,Imgproc.INTER_AREA);
            }
            merge.process(small,target);
            target.convertTo(target,CvType.CV_8UC3,255);
            Imgproc.cvtColor(target,target,Imgproc.COLOR_BGR2GRAY);
            Imgproc.resize(target,guide,normal.size(),0,0,Imgproc.INTER_LINEAR);
            byte[] a=new byte[3*w*BAND],b=new byte[a.length],c=new byte[a.length],lum=new byte[w*BAND];
            for(int y=0;y<h;y+=BAND){
                int n=w*Math.min(BAND,h-y);
                normal.get(y,0,a);dark.get(y,0,b);light.get(y,0,c);guide.get(y,0,lum);
                for(int i=0,j=0;i<n;i++,j+=3){
                    int v=luma(a,j),d=luma(b,j),l=luma(c,j);
                    if((d==0&&v>24)||l==0||d>v+8||l<v-8)continue;
                    int refD=under[v>>2],refL=over[v>>2];
                    if(refD<0&&v<=24)refD=0;
                    if(refD<0||refL<0)continue;
                    int error=Math.max(Math.abs(refD-d),Math.abs(refL-l));
                    float gate=Math.min(1,Math.max(0,(v<12||v>246?64:32)-error)/18f);
                    if(gate==0)continue;
                    float wd=.55f*Math.max(0,(v-170)/85f),wl=.60f*Math.max(0,(92-v)/92f);
                    float delta=Math.min(18,Math.max(-18,(lum[i]&255)-v))*.33f*(1-wd-wl);
                    for(int k=j;k<j+3;k++){
                        int x=a[k]&255;
                        a[k]=(byte)clamp(Math.round(x+gate*(delta+wd*((b[k]&255)-x)+wl*((c[k]&255)-x))));
                    }
                }
                normal.put(y,0,a,0,n*3);
            }
            return true;
        }finally{
            merge.clear();for(Mat m:small)m.release();target.release();guide.release();
        }
    }

    private Mat image;
    boolean raw;
    int width(){return image.cols();}
    int height(){return image.rows();}
    static Fusion raw(Mat bgr,int count){
        Fusion result=new Fusion();result.image=bgr;result.raw=true;result.used=count;return result;
    }
    Tone scene;
    void learn(SceneColor.Assets files,int style,float strength)throws java.io.IOException{
        scene=SceneColor.load(files).develop(image,style,strength);
    }
    int used=1,index=0;
    static Fusion process(List<byte[]> burst,int mode){
        init();
        Fusion result=new Fusion();
        result.index=reference(burst,mode);
        result.image=decode(burst.get(result.index));
        Mat ref=null,dark=null;
        try{
            if(burst.size()>1)ref=guide(result.image);
            for(int i=0;i<burst.size();i++){
                if(i==result.index)continue;
                Mat src=decode(burst.get(i)),aligned=null;
                try{
                    if(src.size().equals(result.image.size()))aligned=align(ref,src);
                }finally{src.release();}
                if(aligned==null)continue;
                if(mode==HDR&&i==1){dark=aligned;continue;}
                try{
                    if(mode==HDR){
                        if(dark!=null&&hdr(result.image,dark,aligned))result.used=3;
                    }else mix(result.image,aligned,++result.used,mode==NIGHT);
                }finally{aligned.release();}
            }
            if(dark!=null){dark.release();dark=null;}
            if(mode==DETAIL||result.used>1)Develop.finish(result.image,mode==NIGHT,result.used,mode==HDR||mode==DETAIL);
            return result;
        }catch(RuntimeException|Error e){result.close();throw e;}
        finally{if(ref!=null)ref.release();if(dark!=null)dark.release();}
    }
    private byte[] buffer;
    void pixels(int top,int rows,int width,int[] pixels){
        if(width!=image.cols()||top+rows>image.rows())throw new IllegalArgumentException("raster size");
        int n=width*rows;
        if(buffer==null||buffer.length<n*3)buffer=new byte[n*3];
        image.get(top,0,buffer);
        for(int i=0,j=0;i<n;i++,j+=3)
            pixels[i]=0xff000000|((buffer[j+2]&255)<<16)|((buffer[j+1]&255)<<8)|(buffer[j]&255);
    }
    @Override public void close(){image.release();buffer=null;}
}
