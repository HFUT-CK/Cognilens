package cn.cj.lightcam;
import org.opencv.core.*;
import java.io.*;
import java.util.*;
public class SceneCheck {
    public static void main(String[] args)throws Exception{
        nu.pattern.OpenCV.loadLocally();
        SceneColor net=SceneColor.load(name->new FileInputStream("app/src/main/assets/"+name));
        Mat x=new Mat(new int[]{1,3,256,256},CvType.CV_32F);
        float[] input=new float[3*256*256];
        for(int i=0;i<input.length;i++)input[i]=i/(input.length-1f);
        x.put(new int[4],input);
        float[] out=net.infer(x);
        System.out.println("DNN coefficients "+Arrays.toString(out));
        double[] expected={1.575449,.632949,-1.386875};
        for(int i=0;i<3;i++)if(Math.abs(expected[i]-out[i])>.002)throw new AssertionError("model mismatch");
        Arrays.fill(input,.04f);x.put(new int[4],input);
        float[] alt=net.infer(x);
        if(Arrays.equals(alt,out))throw new AssertionError("constant model");
        System.out.println("Dark scene "+Arrays.toString(alt));x.release();
        for(float[] weight:new float[][]{out,alt}){
            int[] rgb=new int[256];for(int i=0;i<256;i++)rgb[i]=0xff000000|65793*i;
            net.render(weight,0,.70f).apply(rgb,256);
            int last=-1;
            for(int c:rgb){int q=c&255;
                if(q<last||((c>>8)&255)!=q||((c>>>16)&255)!=q)throw new AssertionError("grey ramp "+last+" "+q);
                last=q;
            }
            for(int i=0;i<256;i+=32)System.out.print((rgb[i]&255)+" ");System.out.println();
        }
        for(float[] coeff:new float[][]{out,alt}){
            int[][] scenes=new int[7][4096];
            for(int i=0;i<7;i++){
                for(int j=0;j<4096;j++)scenes[i][j]=0xff000000|((j>>8)*17<<16)|((j>>4&15)*17<<8)|(j&15)*17;
                net.render(coeff,i,.54f).apply(scenes[i],4096);
                for(int prev=0;prev<i;prev++)if(Arrays.equals(scenes[i],scenes[prev]))
                    throw new AssertionError("AI lost selected filter "+i);
            }
        }
        System.out.println("model check OK: all seven looks survive automatic colour");
    }
}
