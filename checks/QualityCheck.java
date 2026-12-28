package cn.cj.lightcam;

import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;
import org.opencv.imgcodecs.Imgcodecs;
import java.util.*;
import java.nio.file.*;
import java.io.*;

/** Reproducible quantitative tests. Source JPEGs remain outside distributed files. */
public class QualityCheck {
    static void check(boolean yes,String detail){if(!yes)throw new AssertionError(detail);}
    static byte[] encode(Mat sample){
        MatOfByte buf=new MatOfByte();
        try{check(Imgcodecs.imencode(".jpg",sample,buf),"JPEG");return buf.toArray();}
        finally{buf.release();}
    }
    static double psnr(Mat reference, Fusion result){
        int w=reference.cols(),h=reference.rows();
        byte[] row=new byte[w*3];int[] rgb=new int[w];
        double error=0,channels=0;
        for(int y=8;y<h-8;y++){
            reference.get(y,0,row);result.pixels(y,1,w,rgb);
            for(int x=8;x<w-8;x++)for(int k=0;k<3;k++){
                double d=(row[x*3+k]&255)-((rgb[x]>>>(k*8))&255);
                error+=d*d;channels++;
            }
        }
        return 10*Math.log10(65025*channels/error);
    }
    static void sample(String name)throws Exception{
        Mat reference=Imgcodecs.imread(name,Imgcodecs.IMREAD_COLOR|Imgcodecs.IMREAD_IGNORE_ORIENTATION);
        check(!reference.empty(),"photo");
        if(reference.cols()>1600)Imgproc.resize(reference,reference,new Size(1440,Math.round(1440.*reference.rows()/reference.cols())),0,0,Imgproc.INTER_AREA);
        List<byte[]> frames=new ArrayList<>();
        for(int i=0;i<4;i++){
            Mat noisy=new Mat(),shifted=new Mat(),noise=new Mat(reference.size(),CvType.CV_16SC3);
            Mat t=Imgproc.getRotationMatrix2D(new Point(reference.cols()*.5,reference.rows()*.5),i*.025,1);
            t.put(0,2,i*1.21);t.put(1,2,-i*.65);
            Imgproc.warpAffine(reference,shifted,t,reference.size(),Imgproc.INTER_LINEAR,Core.BORDER_REFLECT_101);
            Core.randn(noise,0,12);Core.add(shifted,noise,noisy,new Mat(),CvType.CV_8UC3);
            frames.add(encode(noisy));
            t.release();noisy.release();shifted.release();noise.release();
        }
        try(Fusion base=Fusion.process(frames.subList(0,1),Fusion.STACK);Fusion result=Fusion.process(frames,Fusion.STACK)){
            double before=psnr(reference,base),after=psnr(reference,result);
            System.out.printf(Locale.ROOT,"%s %s, %d accepted, PSNR dB %.2f -> %.2f%n",name,reference.size(),result.used,before,after);
            check(result.used>=3&&after>before,"temporal denoise");
        }
        try(Fusion result=Fusion.process(Collections.singletonList(encode(reference)),Fusion.DETAIL)){
            result.learn(key->new FileInputStream("app/src/main/assets/"+key),0,.54f);
            double dr=0,dg=0,db=0;int n=0,newClip=0;int[] row=new int[reference.cols()];
            for(int y=0;y<reference.rows();y+=2){
                result.pixels(y,1,reference.cols(),row);
                int[] prior=row.clone();result.scene.apply(row,row.length);
                for(int x=0;x<row.length;x+=2){
                    int c=row[x],p=prior[x];n++;
                    dr+=Math.abs((c>>16&255)-(p>>16&255));dg+=Math.abs((c>>8&255)-(p>>8&255));db+=Math.abs((c&255)-(p&255));
                    if(AutoShot.gray(c)>=254&&AutoShot.gray(p)<254)newClip++;
                }
            }
            System.out.printf(Locale.ROOT,"mean |RGB change| %.2f %.2f %.2f; new near-white %.3f%%%n",dr/n,dg/n,db/n,newClip*100./n);
            check((dr+dg+db)>n&&newClip<n*.01,"bounded adaptive rendering");
        }
        reference.release();
    }
    public static void main(String[] args)throws Exception{
        nu.pattern.OpenCV.loadLocally();Core.setRNGSeed(713);
        int[] a=new int[100],b=new int[100];Arrays.fill(a,0xff727272);Arrays.fill(b,0xff727272);
        check(AutoShot.choose(a,b,80,3000000,true,false)==Fusion.DETAIL,"day");
        check(AutoShot.choose(a,b,320,20000000,true,false)==Fusion.STACK,"indoor");
        check(AutoShot.choose(a,b,1000,50000000,true,false)==Fusion.NIGHT,"night");
        Arrays.fill(b,0,30,0xff000000);Arrays.fill(b,30,50,0xffffffff);
        check(AutoShot.choose(b,b,80,4000000,true,false)==Fusion.HDR,"backlight");
        check(AutoShot.choose(b,b,80,4000000,false,false)!=Fusion.HDR,"no bracket");
        check(AutoShot.choose(a,b,80,4000000,true,false)==Fusion.DETAIL,"motion");
        check(AutoShot.choose(b,b,800,100000000,true,true)==Fusion.DETAIL,"manual override");
        for(String path:args)sample(path);
        System.out.println("quality tests passed");
    }
}
