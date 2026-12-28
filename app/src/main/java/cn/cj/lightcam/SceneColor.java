package cn.cj.lightcam;

import java.io.*;
import java.nio.*;
import org.opencv.core.*;
import org.opencv.dnn.*;

/** Inference for the paired sRGB model from Image-Adaptive-3DLUT (Hui Zeng et al.).
 *  Weights stay in-app. Only the scene estimator is run on a small image.
 *  The resulting RGB transform is evaluated at the photograph's native size. */
final class SceneColor {
    interface Assets { InputStream open(String name)throws IOException; }
    private static final int SIDE=33,LENGTH=SIDE*SIDE*SIDE;
    private final Net net;
    private final float[] basis=new float[9*LENGTH];
    private static SceneColor instance;
    static synchronized SceneColor load(Assets assets)throws IOException{
        if(instance==null)instance=new SceneColor(assets);
        return instance;
    }
    private static byte[] read(Assets a,String name)throws IOException{
        try(InputStream src=a.open("imaging/"+name);ByteArrayOutputStream dst=new ByteArrayOutputStream()){
            byte[] buffer=new byte[32768];int n;
            while((n=src.read(buffer))!=-1)dst.write(buffer,0,n);
            return dst.toByteArray();
        }
    }
    private SceneColor(Assets a)throws IOException{
        byte[] file=read(a,"basis.bin");
        if(file.length!=basis.length*4)throw new IOException("LUT size");
        ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(basis);
        MatOfByte model=new MatOfByte(read(a,"scene.onnx"));
        try{net=Dnn.readNetFromONNX(model);}finally{model.release();}
        if(net.empty())throw new IOException("No scene model");
        net.setPreferableBackend(Dnn.DNN_BACKEND_OPENCV);
        net.setPreferableTarget(Dnn.DNN_TARGET_CPU);
    }
    synchronized float[] infer(Mat blob){
        net.setInput(blob);
        Mat prediction=net.forward();
        try{
            if(prediction.total()!=3)throw new IllegalStateException("Output shape");
            float[] w=new float[3];prediction.get(new int[prediction.dims()],w);
            for(float f:w)if(!(Math.abs(f)<64))throw new IllegalStateException("Invalid output");
            return w;
        }finally{prediction.release();}
    }
    Tone develop(Mat photo,int style,float strength){
        Mat x=Dnn.blobFromImage(photo,1./255,new Size(256,256),Scalar.all(0),true,false,CvType.CV_32F);
        try{return render(infer(x),style,strength);}finally{x.release();}
    }
    private float predict(int i,float[] k){
        return 255f*(basis[i]*k[0]+basis[i+3*LENGTH]*k[1]+basis[i+6*LENGTH]*k[2]);
    }
    private static float limit(float x,float v){
        return (float)Math.tanh(x/v)*v;
    }
    // Limit the neural residual, not the underlying scene. Preserve neutral greys,
    // deep shadows, specular highlights and skin; compose both transforms once.
    Tone render(float[] k,int style,float strength){
        int[] out=new int[LENGTH];
        float previous=-1;
        for(int b=0;b<SIDE;b++)for(int g=0;g<SIDE;g++)for(int r=0;r<SIDE;r++){
            int i=(b*SIDE+g)*SIDE+r;
            float x=r*255f/32,y=g*255f/32,z=b*255f/32;
            float dr=predict(i,k)-x,dg=predict(i+LENGTH,k)-y,db=predict(i+2*LENGTH,k)-z;
            float lum=.2126f*x+.7152f*y+.0722f*z,mean=.2126f*dr+.7152f*dg+.0722f*db;
            float sat=Math.max(x,Math.max(y,z))-Math.min(x,Math.min(y,z));
            float skin=Tone.smooth(0,20,x-y)*Tone.smooth(-4,16,y-z)*(1-Tone.smooth(80,160,sat));
            float chroma=Tone.smooth(0,36,sat)*(1-skin*.55f);
            float t=strength*Tone.smooth(0,50,lum)*(1-Tone.smooth(216,255,lum))*(1-.32f*skin);
            float l=limit(mean,mean<0?Math.min(18,3+.13f*lum):Math.min(26,6+.25f*lum));
            float a=x+t*(l+limit(dr-mean,16)*chroma);
            float d=y+t*(l+limit(dg-mean,16)*chroma);
            float e=z+t*(l+limit(db-mean,16)*chroma);
            if(r==g&&g==b){
                previous=Math.max(previous+1,Math.min(255-(32-r),clip(a)));
                a=d=e=previous;
            }
            out[r+b*SIDE+g*SIDE*SIDE]=Tone.map(style,clip(a),clip(d),clip(e));
        }
        return new Tone(out);
    }
    private static float clip(float x){return Math.max(0,Math.min(255,x));}
}
