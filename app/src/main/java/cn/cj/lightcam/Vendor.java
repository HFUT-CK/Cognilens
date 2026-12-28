package cn.cj.lightcam;

import android.graphics.*;
import android.view.Surface;
import android.hardware.camera2.*;
import android.hardware.camera2.params.*;
import android.os.Build;
import android.util.Size;
import java.util.*;
import java.util.concurrent.Executor;

/** Loaded for devices exposing the public extension API, Android 12 and later. */
final class Vendor {
    private CameraExtensionSession session;
    final int id;
    final Size[] preview, jpeg;
    final boolean zoomEnabled;
    static String name(int id){
        switch(id){
            case CameraExtensionCharacteristics.EXTENSION_HDR:return "HDR";
            case CameraExtensionCharacteristics.EXTENSION_NIGHT:return "夜景";
            case CameraExtensionCharacteristics.EXTENSION_AUTOMATIC:return "自动增强";
            default:return "标准";
        }
    }
    static List<Integer> supported(CameraManager manager,String camera)throws Exception{
        CameraExtensionCharacteristics c=manager.getCameraExtensionCharacteristics(camera);
        List<Integer> found=new ArrayList<>();
        for(int id:c.getSupportedExtensions()){
            if(name(id).equals("标准"))continue;
            if(!c.getExtensionSupportedSizes(id,SurfaceTexture.class).isEmpty()&&
               !c.getExtensionSupportedSizes(id,ImageFormat.JPEG).isEmpty())found.add(id);
        }
        return found;
    }
    Vendor(CameraManager manager,String camera,int mode)throws Exception{
        id=mode;
        CameraExtensionCharacteristics c=manager.getCameraExtensionCharacteristics(camera);
        preview=c.getExtensionSupportedSizes(id,SurfaceTexture.class).toArray(new Size[0]);
        jpeg=c.getExtensionSupportedSizes(id,ImageFormat.JPEG).toArray(new Size[0]);
        zoomEnabled=Build.VERSION.SDK_INT>=33&&c.getAvailableCaptureRequestKeys(id).contains(CaptureRequest.CONTROL_ZOOM_RATIO);
    }
    static void safeClose(CameraExtensionSession s){if(s!=null)try{s.close();}catch(Exception ignored){}}
    void close(){safeClose(session);session=null;}
    boolean ready(){return session!=null;}
    void open(CameraDevice camera,Surface preview,Surface jpeg,Executor runner,Runnable ok,Runnable failed)throws Exception{
        List<OutputConfiguration> out=Arrays.asList(new OutputConfiguration(preview),new OutputConfiguration(jpeg));
        camera.createExtensionSession(new ExtensionSessionConfiguration(id,out,runner,new CameraExtensionSession.StateCallback(){
            public void onConfigured(CameraExtensionSession s){session=s;ok.run();}
            public void onConfigureFailed(CameraExtensionSession s){safeClose(s);failed.run();}
        }));
    }
    void repeat(CaptureRequest r,Executor runner)throws CameraAccessException{
        session.setRepeatingRequest(r,runner,new CameraExtensionSession.ExtensionCaptureCallback(){});
    }
    void capture(CaptureRequest r,Executor runner,Runnable failed)throws CameraAccessException{
        session.capture(r,runner,new CameraExtensionSession.ExtensionCaptureCallback(){
            public void onCaptureFailed(CameraExtensionSession s,CaptureRequest r){failed.run();}
            public void onCaptureSequenceAborted(CameraExtensionSession s,int id){failed.run();}
        });
    }
}
