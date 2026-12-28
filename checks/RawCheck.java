package cn.cj.lightcam;

import org.opencv.core.*;
import java.nio.*;
import java.util.*;
public class RawCheck {
    static void check(boolean value,String msg){if(!value)throw new AssertionError(msg);}
    static RawDevelop.Calibration calib(int phase){
        RawDevelop.Calibration c=new RawDevelop.Calibration();
        c.cfa=phase;c.white=4095;c.width=522;c.height=398;c.left=4;c.top=2;c.energy=1;c.iso=800;
        for(int i=0;i<4;i++){c.black[i]=64+3*i;c.shot[i]=.00052;c.read[i]=.000001;}
        return c;
    }
    static Mat make(RawDevelop.Calibration c,int dx)throws Exception{
        int step=4,stride=(c.width+c.left)*step+32;
        ByteBuffer b=ByteBuffer.allocate(stride*(c.height+c.top)+4).order(ByteOrder.nativeOrder());
        b.position(4);
        for(int y=0;y<c.height;y++)for(int x=0;x<c.width;x++){
            int phase=c.cfa^((y&1)*2+(x&1));
            int group=(x+dx)/22+47*(y/20);
            float signal=((group*73+13)%29)*.008f+.03f;
            if(y<80&&x<104)signal=.18f;
            float v=signal*(phase==0?1.85f:phase==3?.47f:1f);
            int t=Math.round(c.black[phase]+v*(c.white-c.black[phase]));
            b.putShort(4+(y+c.top)*stride+step*(x+c.left),(short)t);
        }
        return RawDevelop.pack(b,stride,step,c);
    }
    public static void main(String[] args)throws Exception{
        nu.pattern.OpenCV.loadLocally();Fusion.init();
        Pmrid net=Pmrid.load(name->new java.io.FileInputStream("app/src/main/assets/"+name));
        for(int p=0;p<4;p++){
            RawDevelop.Calibration c=calib(p);Mat m=make(c,0),other=make(c,4);
            check(RawDevelop.accumulate(m,other,c,c,1),"align CFA "+p);
            RawDevelop.Calibration wrong=calib(p);wrong.energy=1.5;
            check(!RawDevelop.accumulate(m,other,c,wrong,1),"reject mismatched exposure");
            other.release();
            Pmrid.Noise noise=new Pmrid.Noise(c.iso,c.shot,c.read,2);
            check(!noise.estimated,"measured noise profile");
            Mat filtered=net.denoise(m,noise,null);
            Mat image=RawDevelop.render(filtered,c,null);
            double[] color=image.get(33,35);
            System.out.println("CFA "+p+" BGR "+Arrays.toString(color));
            check(image.cols()==522&&image.rows()==398&&color[2]>color[1]+12&&color[1]>color[0]+12,"channels/orientation");
            filtered.release();m.release();image.release();
        }
        System.out.println("Raw packing, orientation, burst alignment, PMRID and rendering passed.");
    }
}
