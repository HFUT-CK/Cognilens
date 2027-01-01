package cn.cj.lightcam;

import android.app.AlertDialog;
import android.hardware.camera2.*;
import android.util.Range;
import android.util.Rational;
import java.util.*;

/** Per-logical-camera controls. Physical routing alone doesn't guarantee physical request keys. */
final class PhotoControl {
    private final CameraCharacteristics info;
    private final boolean logical;
    private final Range<Integer> isoRange,evRange;
    private final Range<Long> times;
    private final Float nearest;
    private final Rational step;
    private final boolean manual,focus;
    private int iso,wb=CaptureRequest.CONTROL_AWB_MODE_AUTO;
    private long exposure;
    private float diopters=-1;
    TotalCaptureResult last;
    private static boolean has(int[] list,int value){
        if(list!=null)for(int x:list)if(x==value)return true;
        return false;
    }
    private boolean key(CaptureRequest.Key<?> k){return info.getAvailableCaptureRequestKeys().contains(k);}
    PhotoControl(CameraCharacteristics c,boolean logical){
        info=c;this.logical=logical;
        isoRange=c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
        times=c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
        evRange=c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
        step=c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP);
        nearest=c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
        manual=logical&&isoRange!=null&&times!=null&&key(CaptureRequest.SENSOR_SENSITIVITY)
            &&key(CaptureRequest.SENSOR_EXPOSURE_TIME)&&has(c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES),
            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
            &&has(c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES),CaptureRequest.CONTROL_AE_MODE_OFF);
        focus=logical&&nearest!=null&&nearest>0&&key(CaptureRequest.LENS_FOCUS_DISTANCE)
            &&has(c.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES),CaptureRequest.CONTROL_AF_MODE_OFF);
    }
    boolean fixed(){return diopters>=0;}
    boolean custom(){return fixed()||iso!=0||wb!=1;}
    void reset(){diopters=-1;iso=0;exposure=0;wb=1;}
    boolean compensation(){
        return logical&&evRange!=null&&evRange.getLower()<0&&evRange.getUpper()>0&&step!=null
            &&step.floatValue()>0&&key(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION);
    }
    boolean hdr(){return manual||compensation();}
    int offset(int index){return evRange.clamp(Math.round((index==1?-1.7f:1.35f)/step.floatValue()));}
    private void setExposure(CaptureRequest.Builder b,int gain,long nanos){
        b.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_OFF);
        b.set(CaptureRequest.SENSOR_SENSITIVITY,gain);
        b.set(CaptureRequest.SENSOR_EXPOSURE_TIME,nanos);
        Long max=info.get(CameraCharacteristics.SENSOR_INFO_MAX_FRAME_DURATION);
        if(max!=null&&key(CaptureRequest.SENSOR_FRAME_DURATION))
            b.set(CaptureRequest.SENSOR_FRAME_DURATION,Math.min(max,Math.max(33333333L,nanos)));
    }
    boolean acceptsWB(int id){
        return logical&&key(CaptureRequest.CONTROL_AWB_MODE)&&has(info.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES),id);
    }
    int steps(float ev){return compensation()?evRange.clamp(Math.round(ev/step.floatValue())):0;}
    float actualEV(float ev){return compensation()?steps(ev)*step.floatValue():0;}
    void guided(CaptureRequest.Builder b,Vision plan){
        if(!logical||custom())return;
        if(compensation())b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,steps(plan.ev));
        int id=Vision.WB_ID[plan.wb];
        if(id!=1&&acceptsWB(id))b.set(CaptureRequest.CONTROL_AWB_MODE,id);
    }
    void apply(CaptureRequest.Builder b){
        if(!logical)return;
        if(fixed()){
            b.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_OFF);
            b.set(CaptureRequest.LENS_FOCUS_DISTANCE,diopters);
        }
        if(iso>0)setExposure(b,iso,exposure);
        if(wb!=1)b.set(CaptureRequest.CONTROL_AWB_MODE,wb);
    }
    boolean manualExposure(){return iso!=0;}
    int gain(){
        Integer value=last==null?null:last.get(CaptureResult.SENSOR_SENSITIVITY);
        return iso>0?iso:value==null?0:value;
    }
    long nanos(){
        Long value=last==null?null:last.get(CaptureResult.SENSOR_EXPOSURE_TIME);
        return iso>0?exposure:value==null?0:value;
    }
    boolean bracket(){return manual&&gain()>0&&nanos()>0;}
    void frame(CaptureRequest.Builder b,int mode,int index,boolean autoBracket){
        if(!logical)return;
        if(wb==1&&Boolean.TRUE.equals(info.get(CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE)))
            b.set(CaptureRequest.CONTROL_AWB_LOCK,true);
        if(mode==Fusion.HDR){
            if(autoBracket){
                if(index>0)b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,offset(index));
                return;
            }
            double energy=gain()*(double)nanos()*(index==1?.31:index==2?2.55:1.);
            long duration=times.clamp(Math.round(Math.min(Math.max(100000000L,nanos()),energy/gain())));
            int sensitivity=isoRange.clamp((int)Math.round(energy/duration));
            setExposure(b,sensitivity,duration);
        }else if(iso==0&&Boolean.TRUE.equals(info.get(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE)))
            b.set(CaptureRequest.CONTROL_AE_LOCK,true);
    }
    private static final String[] WB={"手动","自动","白炽灯","荧光灯","暖荧光灯","日光","阴天","黄昏","阴影"};
    private static String shutter(long ns){
        return ns>=1000000000L?String.format(Locale.ROOT,"%.1f s",ns/1e9):"1/"+Math.round(1e9/ns)+" s";
    }
    String summary(){
        boolean raw=logical&&RawOutput.size(info)!=null;
        return "ISO / 快门  "+(manual?"可调":"自动")+"     对焦  "+(focus?"可调":"自动或固定")+
            "\nRAW  "+(raw?"支持另存 DNG":"当前入口未开放")+"     当前输出 JPEG"+
            "\n本地 HDR  "+(manual?"手动包围曝光":compensation()?"自动曝光补偿":"此镜头不可用");
    }
    void show(MainActivity a){
        if(a.busy()||!a.live||a.movie||a.control!=this)return;
        if(!logical||a.extension!=null){a.say("请先选择组合或默认镜头，并退出厂商模式");return;}
        String[] items={"ISO     "+(manual?(iso==0?"自动":iso):"未开放"),
            "快门     "+(manual?(iso==0?"自动":shutter(exposure)):"未开放"),
            "对焦     "+(focus?(fixed()?diopters==0?"无穷远":String.format(Locale.ROOT,"%.1f D",diopters):"自动"):"不可调"),
            "白平衡     "+WB[wb]};
        new AlertDialog.Builder(a).setTitle("手动控制").setItems(items,(dialog,i)->pick(a,i))
            .setNeutralButton("全部自动",(d,i)->{reset();refresh(a);})
            .setNegativeButton("完成",null).show();
    }
    private void refresh(MainActivity a){
        if(a.control!=this||!a.live||a.session==null||a.busy())return;
        try{a.repeat();a.paint();}
        catch(Exception e){reset();a.say("该镜头拒绝此参数，恢复自动");a.open();}
    }
    private void pick(MainActivity a,int i){
        if((i<2&&!manual)||(i==2&&!focus)){
            a.say("当前镜头未开放这一项");show(a);return;
        }
        ArrayList<String> labels=new ArrayList<>();
        ArrayList<Long> values=new ArrayList<>();
        labels.add("自动");values.add(-1L);
        long active=-1;
        if(i==0){
            for(int n:new int[]{25,50,64,80,100,125,160,200,320,400,640,800,1250,1600,2500,3200,6400,12800}){
                if(isoRange.contains(n)){values.add((long)n);labels.add("ISO "+n);}
            }
            if(iso>0)active=iso;
        }else if(i==1){
            for(int n:new int[]{8000,4000,2000,1000,500,250,125,100,60,50,30,25,15,10,8,4,2,1}){
                long ns=1000000000L/n;
                if(times.contains(ns)){values.add(ns);labels.add(shutter(ns));}
            }
            if(iso>0)active=exposure;
        }else if(i==2){
            for(int x=0;x<=10;x++){
                values.add((long)x);
                labels.add(x==0?"无穷远":String.format(Locale.ROOT,"%.2f D%s",nearest*x/10,x==10?"   最近":""));
            }
            if(fixed())active=Math.round(diopters*10/nearest);
        }else{
            int[] enabled=info.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES);
            for(int x=2;x<WB.length;x++)if(has(enabled,x)&&key(CaptureRequest.CONTROL_AWB_MODE)){
                labels.add(WB[x]);values.add((long)x);
            }
            if(wb!=1)active=wb;
        }
        if(values.size()==1){a.say("此镜头仅开放自动模式");show(a);return;}
        String title=i<2?"ISO 与快门联动锁定":i==2?"对焦距离":"白平衡";
        new AlertDialog.Builder(a).setTitle(title).setSingleChoiceItems(labels.toArray(new String[0]),values.indexOf(active),(d,j)->{
            d.dismiss();if(a.control!=this||a.busy())return;
            long v=values.get(j);
            if(i<2){
                if(v<0){iso=0;exposure=0;}
                else{
                    int g=gain();long t=nanos();
                    iso=i==0?(int)v:isoRange.clamp(g>0?g:100);
                    exposure=i==1?v:times.clamp(t>0?Math.min(t,1000000000L):16666667L);
                }
            }else if(i==2){diopters=v<0?-1:nearest*v/10f;a.tap=null;}
            else wb=v<0?1:(int)v;
            refresh(a);show(a);
        }).setNegativeButton("返回",(d,j)->show(a)).show();
    }
}
