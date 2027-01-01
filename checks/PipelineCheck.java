package cn.cj.lightcam;
import java.util.*;
import org.opencv.core.*;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;

/** CPU regression fixtures independent of a phone or personal photos. */
public class PipelineCheck {
    static final int W=960,H=641;
    static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);}
    static Mat scene(){
        Mat image=new Mat(H,W,CvType.CV_8UC3);
        Random rng=new Random(17);
        for(int y=0;y<H;y+=32)for(int x=0;x<W;x+=32){
            int v=25+rng.nextInt(217);
            Imgproc.rectangle(image,new Point(x,y),new Point(x+31,y+31),Scalar.all(v),-1);
        }
        Imgproc.rectangle(image,new Point(320,190),new Point(636,450),Scalar.all(93),-1);
        Imgproc.GaussianBlur(image,image,new Size(5,5),1.0);
        return image;
    }
    static byte[] frame(Mat src,int dx,int dy,double gain,int noise,boolean move){
        Mat m=new Mat(),t=Imgproc.getRotationMatrix2D(new Point(W/2,H/2),0,1);
        MatOfByte buf=new MatOfByte();
        try{
            t.put(0,2,dx);t.put(1,2,dy);
            Imgproc.warpAffine(src,m,t,src.size(),Imgproc.INTER_LINEAR,Core.BORDER_REFLECT_101);
            m.convertTo(m,-1,gain);
            if(noise>0){
                Mat n=new Mat(m.size(),CvType.CV_16SC3);
                Core.randn(n,0,noise);Core.add(m,n,m,new Mat(),CvType.CV_8UC3);n.release();
            }
            if(move)Imgproc.rectangle(m,new Point(470,310),new Point(550,398),Scalar.all(225),-1);
            check(Imgcodecs.imencode(".jpg",m,buf),"encode");
            return buf.toArray();
        }finally{m.release();t.release();buf.release();}
    }
    static double[] stats(int[] p){
        double n=0,mu=0,sq=0;
        for(int y=230;y<416;y++)for(int x=350;x<445;x++){
            int v=p[y*W+x]&255;mu+=v;sq+=v*v;n++;
        }
        return new double[]{mu/n,Math.sqrt(sq/n-mu*mu/(n*n))};
    }
    static int[] run(List<byte[]> burst,int effect,int expected){
        int[] p=new int[W*H];
        try(Fusion f=Fusion.process(burst,effect)){
            check(f.used==expected,"accepted "+f.used+" instead of "+expected+" for "+effect);
            f.pixels(0,H,W,p);
            int[] tail=new int[W];f.pixels(H-1,1,W,tail);
            check(p[W*H-1]==tail[W-1],"last band");
        }
        return p;
    }
    static double fringe(Mat scene){
        Mat b=new Mat(),g=new Mat();Core.extractChannel(scene,b,0);Core.extractChannel(scene,g,1);
        double score=Core.norm(b,g,Core.NORM_L1)/(W*H);b.release();g.release();return score;
    }
    static void large(){
        Mat src=scene(),photo=new Mat();
        Imgproc.resize(src,photo,new Size(4000,3000));src.release();
        List<byte[]> frames=new ArrayList<>();
        for(double gain:new double[]{1,.60,1.4}){
            Mat temp=new Mat();MatOfByte buffer=new MatOfByte();
            photo.convertTo(temp,-1,gain);
            check(Imgcodecs.imencode(".jpg",temp,buffer),"large JPEG");frames.add(buffer.toArray());
            temp.release();buffer.release();
        }
        photo.release();
        try(Fusion result=Fusion.process(frames,Fusion.HDR)){
            check(result.used==3,"large HDR");
            int[] band=new int[4000*256];
            for(int y=0;y<3000;y+=256)result.pixels(y,Math.min(3000-y,256),4000,band);
            System.out.println("4000 x 3000 HDR and strip output passed");
        }
    }
    public static void main(String[] args){
        nu.pattern.OpenCV.loadLocally();
        System.out.println("Fixtures OpenCV "+Core.VERSION);Core.setRNGSeed(17);
        Mat src=scene();
        ArrayList<byte[]> stack=new ArrayList<>();
        for(int n=0;n<6;n++)stack.add(frame(src,n,-n,1,13,n!=0));
        int[] original=run(stack.subList(0,1),Fusion.STACK,1);
        int[] den=run(stack.subList(0,4),Fusion.STACK,4);
        int[] night=run(stack,Fusion.NIGHT,6);
        double[] a=stats(original),b=stats(den),c=stats(night);
        System.out.printf(Locale.ROOT,"Flat field deviation %.2f -> %.2f; night mean %.2f -> %.2f%n",a[1],b[1],a[0],c[0]);
        check(b[1]<a[1]*.85,"denoise");check(c[0]>a[0]+8,"night");
        check((den[350*W+500]&255)<140,"motion guard");
        byte[] zero=frame(src,0,0,1,0,false);
        int[] base=run(Arrays.asList(zero),Fusion.STACK,1);
        int[] single=run(Arrays.asList(zero),Fusion.DETAIL,1);
        check(!Arrays.equals(single,base),"sharpen");
        int[] same=run(Arrays.asList(zero,zero,zero),Fusion.HDR,1);
        check(Arrays.equals(base,same),"reject duplicate exposures");
        int[] hdr=run(Arrays.asList(zero,frame(src,2,-1,.59,0,false),frame(src,-1,2,1.46,0,false)),Fusion.HDR,3);
        int shadows=0,highs=0;
        for(int i=0;i<hdr.length;i++){
            int x=base[i]&255,y=hdr[i]&255;
            if(x>210&&y<x-4)highs++;
            if(x<62&&y>x+2)shadows++;
        }
        System.out.println("HDR shadow/highlight pixels adjusted "+shadows+"/"+highs);
        check(shadows>10000&&highs>10000,"HDR bracket");
        Mat blank=new Mat(src.size(),src.type(),Scalar.all(100));
        run(Arrays.asList(zero,frame(blank,0,0,1,0,false)),Fusion.STACK,1);blank.release();
        check(Optics.measure(src)[0]==0,"no CA on neutral");
        Mat channel=new Mat(),shift=new Mat(),t=Imgproc.getRotationMatrix2D(new Point(W/2,H/2),0,1.0016);
        Core.extractChannel(src,channel,0);Imgproc.warpAffine(channel,shift,t,src.size(),Imgproc.INTER_CUBIC,Core.BORDER_REPLICATE);
        Core.insertChannel(shift,src,0);
        double before=fringe(src);Optics.correct(src);double after=fringe(src);
        System.out.printf(Locale.ROOT,"Fringe residual %.3f -> %.3f%n",before,after);
        check(after<before*.65,"fringe reduction");src.release();channel.release();shift.release();t.release();
        for(int i=0;i<4;i++){
            int[] gray=new int[256];for(int v=0;v<256;v++)gray[v]=0xff000000|v*65793;
            Tone look=new Tone(i);look.apply(gray,256);
            // Classic intentionally cools shadows and warms highlights. Check the complete
            // ramp against the 1.12.2 reference instead of requiring zero chroma there.
            if(i==1){
                check(Arrays.hashCode(gray)==413724505,"classic reference ramp");
                check((gray[54]&255)>(gray[54]>>16&255)&&(gray[208]&255)<(gray[208]>>16&255),"classic crossover");
            }
            if(i!=0)check(look.rgba().remaining()==33*33*33*4,"GL look size");
            for(int v=0;v<256;v++){
                int q=gray[v]&255;
                if(i!=1)check(Math.abs(((gray[v]>>8)&255)-q)<=1&&Math.abs(((gray[v]>>16)&255)-q)<=1,"neutral");
                if(i==0)check(q==v,"original");
                if(v>0)check(q>=(gray[v-1]&255),"tone monotonicity");
            }
        }
        if(args.length>0&&"large".equals(args[0]))large();
        System.out.println("PASS");
    }
}
