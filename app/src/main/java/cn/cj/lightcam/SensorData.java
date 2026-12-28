package cn.cj.lightcam;

import android.graphics.Rect;
import android.hardware.camera2.*;
import android.hardware.camera2.params.*;
import android.media.Image;
import android.os.Build;
import android.util.Pair;
import android.util.Rational;
import android.util.Size;
import java.io.*;
import java.util.*;
import org.opencv.core.Mat;
import static android.hardware.camera2.CameraCharacteristics.*;

final class SensorData {
    static boolean supported(CameraCharacteristics info,Size size){
        Integer phase=info.get(SENSOR_INFO_COLOR_FILTER_ARRANGEMENT);
        return size!=null&&phase!=null&&phase>=0&&phase<=3&&info.get(SENSOR_BLACK_LEVEL_PATTERN)!=null&&
            info.get(SENSOR_INFO_WHITE_LEVEL)!=null;
    }
    static void extras(CameraCharacteristics c,CaptureRequest.Builder b){
        try{
            List<CaptureRequest.Key<?>> keys=c.getAvailableCaptureRequestKeys();
            if(keys.contains(CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE)){
                int[] modes=c.get(STATISTICS_INFO_AVAILABLE_LENS_SHADING_MAP_MODES);
                if(modes!=null)for(int mode:modes)if(mode==CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE_ON)
                    b.set(CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE,mode);
            }
            if(keys.contains(CaptureRequest.STATISTICS_HOT_PIXEL_MAP_MODE)){
                boolean[] modes=c.get(STATISTICS_INFO_AVAILABLE_HOT_PIXEL_MAP_MODES);
                if(modes!=null)for(boolean mode:modes)if(mode)b.set(CaptureRequest.STATISTICS_HOT_PIXEL_MAP_MODE,true);
            }
        }catch(IllegalArgumentException ignored){}
    }
    static RawDevelop.Calibration read(CameraCharacteristics c,TotalCaptureResult r,Image image)throws IOException{
        if(!supported(c,new Size(image.getWidth(),image.getHeight())))throw new IOException("No Bayer calibration");
        RawDevelop.Calibration v=new RawDevelop.Calibration();
        Rect bounds=Build.VERSION.SDK_INT>=23?c.get(SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE):null;
        if(bounds==null)bounds=c.get(SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        if(bounds==null||bounds.left<0||bounds.top<0||bounds.right>image.getWidth()||bounds.bottom>image.getHeight())
            bounds=new Rect(0,0,image.getWidth(),image.getHeight());
        v.left=(bounds.left+1)&~1;v.top=(bounds.top+1)&~1;
        v.width=(bounds.right-v.left)&~1;v.height=(bounds.bottom-v.top)&~1;
        v.cfa=c.get(SENSOR_INFO_COLOR_FILTER_ARRANGEMENT);
        Integer iso=r.get(CaptureResult.SENSOR_SENSITIVITY);
        Long ns=r.get(CaptureResult.SENSOR_EXPOSURE_TIME);
        v.iso=iso==null?400:iso;v.energy=ns==null||iso==null?0:ns*(double)iso;
        Integer white=Build.VERSION.SDK_INT>=24?r.get(CaptureResult.SENSOR_DYNAMIC_WHITE_LEVEL):null;
        v.white=white!=null&&white>0?white:c.get(SENSOR_INFO_WHITE_LEVEL);
        float[] black=Build.VERSION.SDK_INT>=24?r.get(CaptureResult.SENSOR_DYNAMIC_BLACK_LEVEL):null;
        BlackLevelPattern fixed=c.get(SENSOR_BLACK_LEVEL_PATTERN);
        Pair<Double,Double>[] profile=r.get(CaptureResult.SENSOR_NOISE_PROFILE);
        RggbChannelVector wb=r.get(CaptureResult.COLOR_CORRECTION_GAINS);
        Rational[] neutral=r.get(CaptureResult.SENSOR_NEUTRAL_COLOR_POINT);
        LensShadingMap shade=r.get(CaptureResult.STATISTICS_LENS_SHADING_CORRECTION_MAP);
        if(Boolean.TRUE.equals(c.get(SENSOR_INFO_LENS_SHADING_APPLIED)))shade=null;
        if(shade!=null){
            v.gridW=shade.getColumnCount();v.gridH=shade.getRowCount();
            v.shading=new float[v.gridW*v.gridH*4];
        }
        for(int k=0;k<4;k++){
            int p=v.source(k),channel=k==0||k==3?k:1+(p>>1);
            v.black[k]=black!=null&&black.length==4?black[p]:fixed.getOffsetForIndex(p&1,p>>1);
            if(profile!=null&&profile.length==4&&profile[p]!=null){
                v.shot[k]=profile[p].first;v.read[k]=profile[p].second;
            }
            if(wb!=null)v.gain[k]=wb.getComponent(channel);
            else if(neutral!=null&&neutral.length>=3)v.gain[k]=1f/neutral[k==0?0:k==3?2:1].floatValue();
            else v.autoBalance=true;
            if(!(v.gain[k]>.02&&v.gain[k]<20))v.autoBalance=true;
            if(shade!=null)for(int y=0;y<v.gridH;y++)for(int x=0;x<v.gridW;x++){
                float f=shade.getGainFactor(channel,x,y);
                v.shading[4*(y*v.gridW+x)+k]=f>=1&&f<=8?f:1;
            }
        }
        if(v.autoBalance)Arrays.fill(v.gain,1);
        float green=(v.gain[1]+v.gain[2])*.5f;
        for(int i=0;i<4;i++)v.gain[i]=Math.min(6,v.gain[i]/green);
        ColorSpaceTransform matrix=r.get(CaptureResult.COLOR_CORRECTION_TRANSFORM);
        if(matrix!=null){
            float[] m=new float[9];boolean valid=true;
            for(int row=0;row<3;row++){
                float sum=0;
                for(int col=0;col<3;col++){
                    float z=matrix.getElement(col,row).floatValue();sum+=z;
                    if(!(Math.abs(z)<6))valid=false;
                    m[3*row+col]=z;
                }
                if(!(sum>.45&&sum<1.6))valid=false;
            }
            if(valid)System.arraycopy(m,0,v.matrix,0,9);
        }
        android.graphics.Point[] hot=r.get(CaptureResult.STATISTICS_HOT_PIXEL_MAP);
        if(hot!=null){
            v.bad=new int[Math.min(hot.length,8192)];
            for(int i=0;i<v.bad.length;i++){
                int x=hot[i].x-v.left,y=hot[i].y-v.top;
                v.bad[i]=x>=0&&x<v.width&&y>=0&&y<v.height?y*v.width+x:-1;
            }
        }
        return v;
    }
    static Mat pack(Image image,RawDevelop.Calibration c)throws IOException{
        Image.Plane plane=image.getPlanes()[0];
        return RawDevelop.pack(plane.getBuffer(),plane.getRowStride(),plane.getPixelStride(),c);
    }
}
