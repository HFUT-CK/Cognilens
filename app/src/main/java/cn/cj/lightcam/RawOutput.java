package cn.cj.lightcam;

import android.content.*;
import android.graphics.ImageFormat;
import android.hardware.camera2.*;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.util.Size;
import java.io.*;
import java.util.*;
import org.opencv.core.Mat;

/** Pair one full RAW_SENSOR frame with its own capture metadata and JPEG companion. */
final class RawOutput {
    static final int MODE=-6,AI=-9,STACK=-10;
    static boolean active(int mode){return mode==MODE||neural(mode);}
    static boolean neural(int mode){return mode==AI||mode==STACK;}
    static Size size(CameraCharacteristics info){
        int[] caps=info.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
        StreamConfigurationMap streams=info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        if(caps==null||streams==null)return null;
        for(int x:caps)if(x==CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW){
            Size[] list=streams.getOutputSizes(ImageFormat.RAW_SENSOR);
            Size best=null;
            if(list!=null)for(Size s:list)if(best==null||area(s)>area(best))best=s;
            return best;
        }
        return null;
    }
    private static long area(Size s){return (long)s.getWidth()*s.getHeight();}
    final ImageReader reader;
    private final MainActivity host;
    private final CameraCharacteristics info;
    private boolean closed,writing;
    final int mode;
    private final Map<Long,Image> images=new HashMap<>();
    private final TotalCaptureResult[] results=new TotalCaptureResult[3];
    private byte[] jpeg;
    private int ticket=-1,count=1;
    RawOutput(MainActivity a,Size size){
        host=a;info=a.info;mode=a.modeId;
        reader=ImageReader.newInstance(size.getWidth(),size.getHeight(),ImageFormat.RAW_SENSOR,mode==STACK?4:2);
        reader.setOnImageAvailableListener(r->{
            if(closed)return;
            try{
                Image next=r.acquireNextImage();
                if(next==null)return;
                if(!valid()||images.containsKey(next.getTimestamp())){next.close();return;}
                images.put(next.getTimestamp(),next);complete(false);
            }catch(Exception e){failed();}
        },a.ui);
    }
    private boolean valid(){return !closed&&host.raw==this&&host.taking&&ticket==host.shotId;}
    void start(int token,CaptureRequest.Builder b)throws CameraAccessException{
        ticket=token;count=mode==STACK?3:1;
        ArrayList<CaptureRequest> burst=new ArrayList<>();
        for(int i=0;i<count;i++){
            CaptureRequest.Builder shot=i==0?b:host.request(CameraDevice.TEMPLATE_STILL_CAPTURE,reader.getSurface());
            if(i==0)shot.addTarget(reader.getSurface());
            if(neural(mode))SensorData.extras(info,shot);
            if(count>1)host.control.frame(shot,Fusion.STACK,i,false);
            shot.setTag(i);burst.add(shot.build());
        }
        host.session.captureBurst(burst,new CameraCaptureSession.CaptureCallback(){
            public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest r,TotalCaptureResult value){
                if(valid()&&token==ticket){results[(Integer)r.getTag()]=value;complete(false);}
            }
            public void onCaptureFailed(CameraCaptureSession s,CaptureRequest r,CaptureFailure f){
                if(!valid()||token!=ticket)return;
                if((Integer)r.getTag()==0)failed();
                else host.ui.postDelayed(()->{if(valid()&&token==ticket)failed();},950);
            }
        },host.ui);
    }
    void jpeg(byte[] bytes){if(valid()){jpeg=bytes;complete(false);}}
    private boolean complete(boolean partial){
        if(jpeg==null||results[0]==null||!valid())return false;
        ArrayList<Image> group=new ArrayList<>();
        ArrayList<TotalCaptureResult> meta=new ArrayList<>();
        for(int i=0;i<count;i++){
            Long stamp=results[i]==null?null:results[i].get(CaptureResult.SENSOR_TIMESTAMP);
            Image img=stamp==null?null:images.get(stamp);
            if(img==null||group.contains(img)){if(!partial||i==0)return false;continue;}
            group.add(img);meta.add(results[i]);
        }
        Arrays.fill(results,null);
        for(Image img:images.values())if(!group.contains(img))img.close();
        images.clear();ticket=-1;writing=true;
        byte[] jpg=jpeg;jpeg=null;
        long id=System.currentTimeMillis();
        Job job=new Job(group,meta,jpg,host.shotAngle,id);
        if(neural(mode)){
            host.rawStatus("准备 RAW");
            host.save(jpg,null,null,null,102,id);
            host.save(jpg,null,null,null,mode,id,job);
        }else{
            host.save(jpg,null,null,null,-1,id);
            host.pending.incrementAndGet();
            host.io.execute(()->{
                try{job.original();host.ui.post(()->host.say("已另存 RAW 原片 · DNG"));}
                catch(Exception|OutOfMemoryError e){host.ui.post(()->host.say("DNG 保存失败，请检查剩余空间"));}
                finally{job.close();host.pending.decrementAndGet();}
            });
        }
        host.finishShot();
        return true;
    }
    final class Job implements AutoCloseable {
        final List<Image> group;
        final List<TotalCaptureResult> meta;
        final byte[] jpg;
        final int angle;final long id;
        boolean dng,estimated,done;int used=1;
        Job(List<Image> images,List<TotalCaptureResult> results,byte[] jpeg,int angle,long id){
            group=images;meta=results;jpg=jpeg;this.angle=angle;this.id=id;
        }
        void original()throws IOException{
            try(DngCreator creator=new DngCreator(info,meta.get(0))){
                creator.setOrientation(angle==90?6:angle==180?3:angle==270?8:1);
                write(creator,group.get(0),"IMG_"+id+".dng");dng=true;
            }
        }
        void progress(String text){host.ui.post(()->host.rawStatus(text));}
        Fusion process()throws Exception{
            try{original();}catch(Exception|OutOfMemoryError e){android.util.Log.w("LightCam","DNG output",e);}
            Fusion.init();
            Mat base=null,clean=null;
            try{
                RawDevelop.Calibration first=SensorData.read(info,meta.get(0),group.get(0));
                base=SensorData.pack(group.get(0),first);release(0);
                for(int i=1;i<group.size();i++){
                    Mat extra=null;
                    try{
                        RawDevelop.Calibration other=SensorData.read(info,meta.get(i),group.get(i));
                        extra=SensorData.pack(group.get(i),other);
                        if(RawDevelop.accumulate(base,extra,first,other,used))used++;
                    }catch(Exception e){android.util.Log.w("LightCam","Rejected RAW frame",e);}
                    finally{if(extra!=null)extra.release();release(i);}
                }
                Pmrid.Noise noise=new Pmrid.Noise(first.iso,first.shot,first.read,used);estimated=noise.estimated;
                progress("RAW 降噪 0%");
                Pmrid net=Pmrid.load(name->host.getAssets().open(name));
                clean=net.denoise(base,noise,(n,total)->{
                    int pct=n*100/total;
                    if(pct!=(n-1)*100/total&&pct%2==0)progress("RAW 降噪 "+pct+"%");
                });
                base.release();base=null;
                progress("RAW 显影");
                return Fusion.raw(RawDevelop.render(clean,first,jpg),used);
            }finally{if(base!=null)base.release();if(clean!=null)clean.release();}
        }
        void release(int i){Image image=group.set(i,null);if(image!=null)image.close();}
        public void close(){
            if(done)return;done=true;
            for(int i=0;i<group.size();i++)release(i);
            host.ui.post(()->{writing=false;if(closed)reader.close();if(neural(mode))host.rawStatus(null);});
        }
    }
    private void write(DngCreator creator,Image raw,String name)throws IOException{
        ContentResolver cr=host.getContentResolver();
        Uri dest=null;File old=null;boolean done=false;
        String type="image/x-adobe-dng";
        try{
            if(Build.VERSION.SDK_INT>=29){
                ContentValues values=new ContentValues();
                values.put("_display_name",name);values.put("mime_type",type);
                values.put("relative_path","DCIM/LightCam");values.put("is_pending",1);
                dest=cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values);
                if(dest==null)throw new IOException("No DNG URI");
            }else{
                File folder=new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),"LightCam");
                if(!folder.isDirectory()&&!folder.mkdirs())throw new IOException();
                old=new File(folder,name);
            }
            try(OutputStream out=old==null?cr.openOutputStream(dest):new FileOutputStream(old)){
                if(out==null)throw new IOException();
                creator.writeImage(out,raw);
            }
            if(old!=null)MediaScannerConnection.scanFile(host,new String[]{old.getPath()},new String[]{type},null);
            else{
                ContentValues values=new ContentValues();values.put("is_pending",0);
                if(cr.update(dest,values,null,null)<1)throw new IOException("Publish DNG");
            }
            done=true;
        }finally{
            if(!done){
                if(dest!=null)cr.delete(dest,null,null);
                if(old!=null)old.delete();
            }
        }
    }
    void failed(){
        if(closed||host.raw!=this)return;
        if(complete(true)){host.open();return;}
        boolean kept=jpeg!=null;
        if(kept)host.save(jpeg,null,null,null,102,System.currentTimeMillis());
        host.modeId=mode==STACK?AI:-1;host.finishShot();host.open();
        host.say(kept?"RAW 不可用，保留相机 JPEG":mode==STACK?"连拍不可用，切换为单帧 RAW":"RAW 不可用，已恢复标准模式");
    }
    void close(){
        closed=true;reader.setOnImageAvailableListener(null,null);
        for(Image image:images.values())image.close();
        images.clear();Arrays.fill(results,null);jpeg=null;
        if(!writing)reader.close();
    }
}
