package cn.cj.lightcam;

import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;

/** Residual lateral CA and thresholded luminance detail. All planes in JPEG pixel space. */
final class Optics {
    private static final int STEP=64;
    static int clamp(int v){return Math.max(0,Math.min(255,v));}
    static int luma(byte[] p,int i){
        return (29*(p[i]&255)+150*(p[i+1]&255)+77*(p[i+2]&255)+128)>>8;
    }
    // Fit a radial displacement to red/blue residuals on near-neutral outer edges.
    // Opposite quadrants must agree. Colourful edges and already corrected lenses stay untouched.
    static double[] measure(Mat src){
        int w=src.cols(),h=src.rows();
        double[][] num=new double[2][4],den=new double[2][4];
        int[][] samples=new int[2][4];
        byte[] rows=new byte[w*9];
        for(int y=1;y<h-1;y+=Math.max(2,h/600)){
            src.get(y-1,0,rows);
            double ry=2.*y/h-1;
            for(int x=1;x<w-1;x+=Math.max(1,w/1200)){
                double rx=2.*x/w-1;
                if(rx*rx+ry*ry<.34)continue;
                int p=3*(w+x),g=rows[p+1]&255;
                if(g<15||g>240)continue;
                double dx=((rows[p+4]&255)-(rows[p-2]&255))*.5;
                double dy=((rows[p+1+w*3]&255)-(rows[p+1-w*3]&255))*.5;
                double grad=dx*rx+dy*ry*h/w;
                if(Math.abs(grad)<10)continue;
                int quad=(x<w/2?0:1)+(y<h/2?0:2);
                for(int k=0;k<2;k++){
                    int i=p+2*k;
                    int diff=(rows[i]&255)-g;
                    if(Math.abs(diff)>Math.min(58,5+1.6*Math.abs(grad)))continue;
                    double local=((rows[i+3]&255)-(rows[i-3]&255))*rx*.5+
                        ((rows[i+w*3]&255)-(rows[i-w*3]&255))*ry*h/(2.*w);
                    if(local/grad<.32||local/grad>2.1)continue;
                    double a=(grad+local)*.5;
                    num[k][quad]+=a*diff;den[k][quad]+=a*a;samples[k][quad]++;
                }
            }
        }
        double[] offset=new double[2];
        for(int k=0;k<2;k++){
            double sum=0,sq=0;int n=0;
            for(int q=0;q<4;q++)if(samples[k][q]>=32){
                double v=num[k][q]/den[k][q];sum+=v;sq+=v*v;n++;
            }
            if(n<3)continue;
            double mean=sum/n;
            if(Math.abs(mean)>.11&&sq/n-mean*mean<.18*mean*mean)
                offset[k]=Math.max(-1.3,Math.min(1.3,mean))*.85;
        }
        return offset;
    }
    static void correct(Mat src){
        double[] offsets=measure(src);
        for(int k=0;k<2;k++){
            if(offsets[k]==0)continue;
            Mat plane=new Mat(),fixed=new Mat();
            Mat transform=Imgproc.getRotationMatrix2D(new Point((src.cols()-1)*.5,(src.rows()-1)*.5),0,1+2*offsets[k]/src.cols());
            try{
                Core.extractChannel(src,plane,k*2);
                Imgproc.warpAffine(plane,fixed,transform,src.size(),Imgproc.INTER_CUBIC,Core.BORDER_REPLICATE);
                Core.insertChannel(fixed,src,k*2);
            }finally{plane.release();fixed.release();transform.release();}
        }
    }
}
