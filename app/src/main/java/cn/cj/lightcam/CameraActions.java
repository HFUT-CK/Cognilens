package cn.cj.lightcam;

import android.hardware.camera2.CameraCharacteristics;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import java.util.Locale;

/** Serialize lens/mode changes and wait for a live session before issuing a shutter command. */
final class CameraActions {
    final MainActivity h;
    final TextView prompt;
    int ticket;
    boolean pending;
    CameraActions(MainActivity owner){
        h=owner;
        prompt=h.label("",14);prompt.setTextColor(MainActivity.GOLD);
        prompt.setBackground(h.pill(0xe6222223,24));prompt.setPadding(h.dp(18),0,h.dp(18),0);
        prompt.setVisibility(View.GONE);
        h.frame.addView(prompt,new FrameLayout.LayoutParams(-2,h.dp(48),Gravity.CENTER));
        prompt.setOnClickListener(v->{cancel();h.say("已取消");});
    }
    void cancel(){ticket++;pending=false;prompt.setVisibility(View.GONE);}
    private void show(String s){prompt.setText(s+"   ×");prompt.setVisibility(View.VISIBLE);}
    void reject(String s){cancel();h.say(s);}
    String state(){
        return String.format(Locale.ROOT,"镜头=%s 模式=%s 录像中=%s 当前倍率=%.2f 范围=%.2f~%.2f 滤镜=%s 水印=%s 补光=%s 录像收音=%s",
            h.front?"front":"back",h.movie?"video":"photo",h.recording,h.zoom,h.minimum,h.maximum,
            Look.NAMES[h.liveRecipe().style(h.style)],new String[]{"off","leica","hasselblad","cinema","gallery"}[h.stamp],h.torch,!h.mute)+" 风格="+h.liveRecipe().describe()+" 画质="+(h.movie?"视频":h.modeId==-1?"标准":h.modeName());
    }
    void start(Commands plan){
        cancel();
        if(!h.active||h.starting||h.taking)return;
        pending=true;int id=ticket;
        show("准备就绪后执行");
        waitForFocus(plan,id,SystemClock.elapsedRealtime()+1800);
    }
    private void waitForFocus(Commands p,int id,long deadline){
        if(id!=ticket)return;
        if(!h.active||SystemClock.elapsedRealtime()>deadline){cancel();return;}
        if(!h.hasWindowFocus()){h.ui.postDelayed(()->waitForFocus(p,id,deadline),50);return;}
        if(!h.live||!h.hasSession()||h.taking||h.starting){reject("镜头正在切换，请重试");return;}
        if(p.action.equals("stop")){
            cancel();if(h.recording)h.capture();else h.say("当前没有录像");return;
        }
        if(h.recording){
            if(p.taste!=null||p.zoom<=0||p.mode!=-1||p.lens!=-1||p.filter!=-1||p.watermark!=-1||p.torch!=-1||p.sound!=-1||p.shoots()){
                reject("录像中只可调整倍率或停止录像");return;
            }
            if(p.zoom<h.minimum||p.zoom>h.maximum){reject("倍率超出当前镜头范围");return;}
            cancel();h.aim(p.zoom);return;
        }
        boolean video=p.action.equals("start")||!p.action.equals("photo")&&(p.mode==-1?h.movie:p.mode==1);
        boolean switchLens=p.lens!=-1&&h.front!=(p.lens==1);
        MainActivity.Lens dest=h.current;
        if(switchLens){
            dest=null;
            for(MainActivity.Lens l:h.lenses){
                if(!l.physical()&&Integer.valueOf(p.lens==1?0:1).equals(l.meta.get(CameraCharacteristics.LENS_FACING))){dest=l;break;}
            }
            if(dest==null){reject("没有找到指定镜头");return;}
        }
        if(p.torch==1&&!Boolean.TRUE.equals(dest.meta.get(CameraCharacteristics.FLASH_INFO_AVAILABLE))){
            reject("指定镜头不支持补光");return;
        }
        boolean change=video!=h.movie||switchLens;
        if(change){
            if(switchLens){h.current=dest;h.zoom=h.goal=1;h.modeId=Fusion.AUTO;}
            h.movie=video;h.paint();h.open();
        }
        waitForCamera(p,id,h.generation,SystemClock.elapsedRealtime()+11000);
    }
    boolean valid(int id,int generation){
        if(id!=ticket)return false;
        if(!h.active||!h.hasWindowFocus()||h.generation!=generation||h.busy()){cancel();return false;}
        return true;
    }
    void waitForCamera(Commands p,int id,int gen,long deadline){
        if(!valid(id,gen))return;
        if(!h.live||!h.hasSession()){
            if(deadline<SystemClock.elapsedRealtime()){reject("相机未就绪，没有拍摄");return;}
            h.ui.postDelayed(()->waitForCamera(p,id,gen,deadline),80);return;
        }
        if(p.zoom>0&&(p.zoom<h.minimum||p.zoom>h.maximum)){
            reject(String.format(Locale.ROOT,"当前镜头支持 %.1f 到 %.1f 倍",h.minimum,h.maximum));return;
        }
        if(p.torch>=0&&h.torch!=(p.torch==1)){
            if(h.extension!=null){reject("请在标准模式使用补光");return;}
            h.torch=p.torch==1;
            try{h.repeat();}catch(Exception e){h.torch=!h.torch;reject("补光暂时无法设置");return;}
        }
        if(p.sound>=0)h.mute=p.sound==0;
        String styleMessage=null;
        if(p.taste!=null){
            if(p.taste.previous&&h.tastes.last==null){reject("还没有上一张成片，先拍一张再试");return;}
            styleMessage=h.tastes.apply(p.taste,p.filter);
        }else if(p.filter>=0)h.tastes.filter(p.filter);
        if(p.watermark>=0)h.stamp=p.watermark;
        if(p.filter>=0||p.watermark>=0)h.looks();
        if(p.zoom>0)h.aim(p.zoom);
        h.paint();
        if(!p.shoots()){
            cancel();
            String result=styleMessage==null?"":styleMessage;
            if(p.filter>=0)result="滤镜 · "+Look.NAMES[p.filter]+(result.isEmpty()?"":" · "+result);
            if(p.watermark>=0)result="水印 · "+VoiceSettings.BORDERS[h.stamp]+(result.isEmpty()?"":" · "+result);
            h.say(result.isEmpty()?"已应用设置":result);
            return;
        }
        ready(p,id,gen,SystemClock.elapsedRealtime()+5200);
    }
    void ready(Commands p,int id,int gen,long due){
        if(!valid(id,gen))return;
        if(!h.live||!h.hasSession()){reject("取景已停止");return;}
        if(p.zoom>0&&Math.abs(h.zoom-p.zoom)>.009f||
            h.movie&&h.voiceEnabled&&!h.voice.failed&&h.allowed(MainActivity.MIC)&&h.voice.audioRate()==0){
            if(SystemClock.elapsedRealtime()>due){reject("变焦或麦克风未就绪，请重试");return;}
            h.ui.postDelayed(()->ready(p,id,gen,due),60);return;
        }
        countdown(id,gen,p.delay);
    }
    void countdown(int id,int gen,int seconds){
        if(!valid(id,gen))return;
        if(seconds==0){cancel();h.capture();return;}
        show(seconds+(h.movie?" 秒后录像":" 秒后拍照"));
        h.ui.postDelayed(()->countdown(id,gen,seconds-1),1000);
    }
}
