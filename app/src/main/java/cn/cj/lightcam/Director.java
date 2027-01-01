package cn.cj.lightcam;

import android.app.AlertDialog;
import android.content.*;
import android.graphics.*;
import android.media.FaceDetector;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** One foreground photo at a time. Only explicitly approved frames can leave the device. */
final class Director {
    final MainActivity h;
    final GuideLayer layer;
    final SharedPreferences memory;
    final ExecutorService tracking=Executors.newSingleThreadExecutor();
    final ExecutorService network=Executors.newSingleThreadExecutor();
    volatile int ticket;
    ModelApi request;
    Vision plan;
    Taste grade;
    boolean applied,onlineReview,running,reviewing,personal;
    float previousZoom,plannedZoom;
    String intent="",note="";
    Framing.Tracker tracker;
    int stable,orientation;
    long lastStable;
    final OrientationEventListener level;
    static final int W=96,H=128;
    Review review;
    static final class Review {
        int id; Vision guide; Taste recipe; boolean send,located,aligned;
        String intent;float x,y;
        String[] advice;
    }
    Director(MainActivity host){
        h=host;memory=h.getSharedPreferences("composition",0);layer=new GuideLayer(this);
        level=new OrientationEventListener(h){
            public void onOrientationChanged(int angle){
                layer.level=angle==ORIENTATION_UNKNOWN?999:(angle+45)%90-45;
                if(guiding())layer.invalidate();
            }
        };
    }
    boolean ready(){return h.active&&h.live&&!h.movie&&!h.busy()&&h.hasSession()&&h.surface.isAvailable();}
    boolean guiding(){return running&&plan!=null&&!reviewing;}
    boolean valid(int id){return id==ticket&&running&&h.active&&!h.isDestroyed();}
    void destroy(){end(false);tracking.shutdownNow();network.shutdownNow();}
    void end(boolean restore){
        ticket++;running=false;level.disable();h.ui.removeCallbacks(tick);
        if(request!=null)request.cancel();
        request=null;onlineReview=false;reviewing=false;review=null;plan=null;tracker=null;
        layer.hide();undo(restore);intent="";note="";
    }
    void undo(boolean restore){
        boolean changed=applied;
        applied=false;grade=null;
        if(changed&&restore&&ready()){
            if(Math.abs(h.goal-plannedZoom)<.02f)h.aim(previousZoom);
            try{h.repeat();}catch(Exception e){h.say("正在恢复原相机设置");h.open();return;}
            h.looks();
        }
    }
    static boolean handles(String s){
        return Vision.requested(s)||s.matches("(退出|关闭|结束|取消|停止)(AI|智能)?构图(指导)?|记住这个构图|喜欢这张构图|记住这张构图|我喜欢这个构图|记住上张构图|采用方案|应用构图方案|用这个构图方案|再看一下构图|重新构图|重新分析画面");
    }
    boolean voice(String s,String msg){
        if(s.matches("(退出|关闭|结束|取消|停止)(AI|智能)?构图(指导)?")){end(true);h.say("已退出构图");return true;}
        if(s.matches("记住这个构图|喜欢这张构图|记住这张构图|我喜欢这个构图|记住上张构图")){
            if(review!=null&&review.advice!=null)remember(false);else h.say("请先完成一次构图拍摄和评片");
            return true;
        }
        if(s.matches("采用方案|应用构图方案|用这个构图方案")){
            if(guiding()&&!applied)apply();else h.say("请先获取构图方案");return true;
        }
        if(s.matches("再看一下构图|重新构图|重新分析画面")&&running){start(intent);return true;}
        if(!Vision.requested(s))return false;
        start(msg);return true;
    }
    void start(String message){
        if(!ready()){h.say("请在照片取景就绪后使用构图指导");return;}
        if(applied)previousZoom=h.zoom;
        end(true);h.showTools(false);
        boolean online=h.assistant.prefs.enabled();
        String address=online?h.assistant.prefs.endpoint():"";
        String model=online?h.assistant.prefs.model():"";
        String info=online?"本次发送一张取景缩略图、拍摄要求和当前设置。勾选偏好后还会发送已存风格和构图位置。只在本机持续跟踪，不上传视频和录音。接口可能收费。":
            "本机可定位人脸或纹理区域、检测亮度并引导对齐。要获取视觉模型的场景建议，可在「模型 API」启用支持图片的模型。";
        LinearLayout page=new LinearLayout(h);page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(h.dp(22),h.dp(8),h.dp(22),0);
        TextView desc=new TextView(h);desc.setText(info+(online?"\n\n"+model+"\n"+address:""));page.addView(desc);
        EditText goal=new EditText(h);goal.setHint("想怎么拍？例如 人像，右边留白");goal.setText(message);
        goal.setMaxLines(3);goal.setSaveEnabled(false);
        goal.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(400)});page.addView(goal);
        CheckBox useStyle=new CheckBox(h);useStyle.setText("参考已存风格和构图位置");useStyle.setChecked(true);page.addView(useStyle);
        CheckBox after=new CheckBox(h);after.setText("同时授权发送本次下一张成片的缩略图进行 AI 评片");if(online)page.addView(after);
        ScrollView scroll=new ScrollView(h);scroll.addView(page);
        int id=ticket;
        AlertDialog.Builder dialog=new AlertDialog.Builder(h).setTitle("构图指导 · 单次拍摄").setView(scroll)
            .setNegativeButton("取消",null);
        DialogInterface.OnClickListener local=(a,b)->{if(ticket==id)begin(goal.getText().toString(),null,false,useStyle.isChecked());};
        if(online)dialog.setNeutralButton("仅本机",local).setPositiveButton("发送并分析",(a,b)->{
            if(ticket!=id)return;
            try{
                ModelApi.Config cfg=h.assistant.prefs.current();
                String text=goal.getText().toString();
                if(!cfg.endpoint.equals(address)||!cfg.model.equals(model)||text.matches("(?is).*(sk-[a-z0-9_-]{10,}|bearer\\s+\\S+).*")||
                    cfg.key.length()>=8&&text.contains(cfg.key)){h.say("请检查服务配置，勿在描述里填写密钥");return;}
                begin(text,cfg,after.isChecked(),useStyle.isChecked());
            }catch(IOException e){h.say(e.getMessage());}
        });
        else dialog.setPositiveButton("本机构图",local).setNeutralButton("模型设置",(a,b)->h.assistant.settings());
        dialog.show();
    }
    String pref(String axis,int i){return axis+(orientation%180==0?"V":"H")+i;}
    String preferenceSummary(){
        StringBuilder out=new StringBuilder(Vision.preferences(h.tastes.memory,h.liveRecipe(),h.style));
        for(int i=0;i<7;i++)if(memory.contains(pref("x",i)))out.append("\n偏好位置 ").append(Taste.NAMES[i]).append(" ")
            .append(memory.getFloat(pref("x",i),.5f)).append(",").append(memory.getFloat(pref("y",i),.5f));
        return out.toString();
    }
    Bitmap snapshot(int width){
        try{
            int w=h.surface.getWidth(),height=h.surface.getHeight();
            if(w<=0||height<=0)return null;
            return h.surface.getBitmap(width,Math.max(2,Math.min(832,Math.round(height*(float)width/w))));
        }catch(RuntimeException|OutOfMemoryError unavailable){return null;}
    }
    static Framing small(Bitmap frame){
        Bitmap b=Bitmap.createScaledBitmap(frame,W,H,true);
        int[] pixels=new int[W*H];b.getPixels(pixels,0,W,0,0,W,H);
        if(b!=frame)b.recycle();
        return new Framing(W,H,pixels);
    }
    static String image(Bitmap b)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        if(!b.compress(Bitmap.CompressFormat.JPEG,82,out))throw new IOException("缩略图编码失败");
        return android.util.Base64.encodeToString(out.toByteArray(),android.util.Base64.NO_WRAP);
    }
    static Vision local(Bitmap frame,Framing ref,float z,String msg){
        float x=-1,y=-1;
        try{
            Bitmap resized=Bitmap.createScaledBitmap(frame,256,256*frame.getHeight()/frame.getWidth(),true);
            Bitmap rgb=resized.copy(Bitmap.Config.RGB_565,false);
            if(resized!=frame)resized.recycle();
            try{
                FaceDetector.Face[] faces=new FaceDetector.Face[5];
                int count=new FaceDetector(rgb.getWidth(),rgb.getHeight(),faces.length).findFaces(rgb,faces);
                float size=0;
                for(int i=0;i<count;i++){
                    if(faces[i].confidence()<.45||faces[i].eyesDistance()<=size)continue;
                    PointF center=new PointF();faces[i].getMidPoint(center);size=faces[i].eyesDistance();
                    x=center.x/rgb.getWidth();y=center.y/rgb.getHeight();
                }
            }finally{rgb.recycle();}
        }catch(RuntimeException|LinkageError ignored){}
        return ref.local(z,x,y,msg);
    }
    void begin(String msg,ModelApi.Config cfg,boolean reviewConsent,boolean useStyle){
        personal=useStyle;
        if(!ready())return;
        Bitmap input=snapshot(576);
        if(input==null){h.say("暂时无法读取取景，请重试");return;}
        int id=++ticket;running=true;intent=msg;float z=h.zoom;
        int angle=orientation=h.angle;
        String context="用户要求 "+msg+"\n"+h.assistant.camera.state()+"\n"+(personal?preferenceSummary():"仅用当前设置")+
            "\n"+h.control.summary()+"\n可用倍率参考 "+h.stops+" 画面长边方向 "+(angle%180==0?"竖向":"横向")+
            "；滤镜编号依次 "+Arrays.toString(Look.NAMES);
        layer.text.setTextColor(Color.WHITE);
        layer.message(cfg==null?"本机分析中":"视觉模型分析中","保持机位 · × 取消","");
        ModelApi client=request=new ModelApi();
        network.execute(()->{
            Bitmap upright=input;
            try{
                Framing ref=small(input);
                if(angle!=0){
                    Matrix turn=new Matrix();turn.postRotate(angle);
                    upright=Bitmap.createBitmap(input,0,0,input.getWidth(),input.getHeight(),turn,true);
                }
                Vision result=null;String error="";
                if(cfg!=null&&id==ticket)try{
                    result=Vision.parse(client.vision(cfg,Vision.GUIDE,context,image(upright)));
                }catch(Exception e){error=e instanceof IOException?e.getMessage():"视觉模型返回格式不可用";}
                if(id!=ticket)return;
                if(result==null)result=local(upright,angle==0?ref:small(upright),z,msg);
                if(useStyle&&memory.contains(pref("x",result.topic))&&!Taste.has(msg,"左","右","居中","对称","三分","留白")){
                    float weight=result.online?.28f:1f;
                    result.tx+=weight*(memory.getFloat(pref("x",result.topic),result.tx)-result.tx);
                    result.ty+=weight*(memory.getFloat(pref("y",result.topic),result.ty)-result.ty);
                }
                result.toScreen(angle);
                Vision chosen=result;String warning=error;
                h.ui.post(()->{
                    if(!valid(id))return;
                    if(!ready()||h.angle!=angle){end(false);h.say("机位方向已改变，请重新分析");return;}
                    if(!warning.isEmpty())h.say(warning+"，已切换本机分析");
                    request=null;onlineReview=chosen.online&&reviewConsent;plan=chosen;
                    tracker=plan.tracked?new Framing.Tracker(ref,plan.x,plan.y,z):null;
                    stable=0;layer.locked=false;level.enable();layer.update();tick.run();
                });
            }catch(RuntimeException|OutOfMemoryError e){h.ui.post(()->{if(valid(id)){end(true);h.say("取景分析失败，请重试");}});}
            finally{if(upright!=input)upright.recycle();input.recycle();}
        });
    }
    final Runnable tick=new Runnable(){
        public void run(){
            if(!guiding())return;
            if(ready()&&h.angle!=orientation&&h.hasWindowFocus()){end(true);h.say("横竖方向改变，请重新构图");return;}
            if(!ready()||!h.hasWindowFocus()||tracker==null){h.ui.postDelayed(this,300);return;}
            Bitmap frame;
            try{frame=h.surface.getBitmap(W,H);}catch(RuntimeException|OutOfMemoryError e){frame=null;}
            if(frame==null){h.ui.postDelayed(this,400);return;}
            final Bitmap bitmap=frame;
            Framing.Tracker match=tracker;int id=ticket;float z=h.zoom;
            tracking.execute(()->{
                boolean found=false;
                try{found=match.update(small(bitmap),z);}catch(RuntimeException|OutOfMemoryError ignored){}
                finally{bitmap.recycle();}
                boolean ok=found;float x=match.x,y=match.y;
                h.ui.post(()->{
                    if(!valid(id)||!guiding())return;
                    if(tracker==match){
                        stable=ok&&Math.hypot(x-layer.x,y-layer.y)<.025?Math.min(stable+1,5):0;
                        if(stable>=2)lastStable=SystemClock.elapsedRealtime();
                        layer.locked=ok;layer.x=x;layer.y=y;layer.update();
                    }
                    h.ui.postDelayed(this,ok?210:420);
                });
            });
        }
    };
    void pin(float px,float py){
        if(!guiding()||!ready())return;
        Bitmap frame=snapshot(W);
        if(frame==null)return;
        float x=px/h.surface.getWidth(),y=py/h.surface.getHeight();
        tracker=new Framing.Tracker(small(frame),x,y,h.zoom);frame.recycle();
        layer.locked=false;stable=0;
        plan.x=x;plan.y=y;if(!plan.tracked){plan.tx=x<.5f?1/3f:2/3f;plan.ty=1/3f;}
        plan.tracked=true;plan.tip="已改选主体 · 跟随箭头对齐";layer.update();
    }
    float targetZoom(){return plan.feasible(applied?previousZoom:h.zoom,h.minimum,h.maximum);}
    boolean controls(){return h.extension==null&&!h.control.custom()&&!h.current.physical()&&!RawOutput.active(h.modeId);}
    boolean hdrAllowed(){return controls()&&h.modeId==Fusion.AUTO&&h.control.hdr();}
    boolean useHDR(){return applied&&plan!=null&&plan.hdr&&hdrAllowed()&&stable>=2&&SystemClock.elapsedRealtime()-lastStable<850;}
    void action(){if(reviewing)feedback();else if(guiding()){if(applied)start(intent);else details();}}
    void details(){
        if(reviewing){feedback();return;}
        if(!guiding()||!ready())return;
        Vision v=plan;
        float zoom=targetZoom();
        String focal=zoom<.95f?"广角":zoom<1.6f?"标准视角":zoom<2.7f?"中焦视角":"长焦视角";
        String settings=String.format(Locale.ROOT,"%s %.2f×",focal,zoom);
        if(controls()){
            settings+="   "+String.format(Locale.ROOT,"EV %+.2f",h.control.actualEV(v.ev))+"   白平衡 "+
                (h.control.acceptsWB(Vision.WB_ID[v.wb])?Vision.WHITE[v.wb]:"自动");
            if(v.hdr)settings+=hdrAllowed()?"\n主体稳定时优先 HDR":"\n保留当前画质模式";
        }else settings+="\n保留手动、独立镜头或专用画质参数";
        Taste next=applied?grade:recipe();
        AlertDialog.Builder box=new AlertDialog.Builder(h).setTitle((v.online?"AI":"本机")+" 构图 · "+Taste.NAMES[v.topic])
            .setMessage(v.tip+"\n"+v.reason+"\n\n光线  "+v.light+"\n背景  "+v.background+
                "\n\n"+settings+"\n"+next.describe()+"\n\n白点为主体，金圈为目标。移动手机让两者重合。轻点画面可以重新选点。采用只影响下一张，由你按快门。")
            .setNegativeButton("只看指导",null).setNeutralButton("重新分析",(a,b)->start(intent));
        if(!applied)box.setPositiveButton("采用方案",(a,b)->apply());
        else box.setPositiveButton("撤回调整",(a,b)->{undo(true);layer.update();});
        box.show();
    }
    Taste recipe(){
        Taste base=h.liveRecipe();
        if(personal&&!h.tastes.explicit&&h.tastes.memory.saved[plan.topic]!=null&&base==h.tastes.forVideo())
            base=h.tastes.load(plan.topic);
        return plan.develop(base,h.style);
    }
    void apply(){
        if(!ready()||!guiding()||applied)return;
        if(h.angle!=orientation){end(true);h.say("横竖方向改变，请重新构图");return;}
        if(plan.tracked&&!layer.locked){h.say("主体已移动，请点按主体重新定位或重新分析");return;}
        grade=recipe();previousZoom=h.zoom;plannedZoom=targetZoom();
        applied=true;
        try{h.repeat();h.aim(plannedZoom);h.looks();layer.update();h.say("已应用到下一张 · 由你按快门");}
        catch(Exception e){undo(true);h.say("该镜头拒绝部分参数，已撤回方案");}
    }

    // Called synchronously when the finished photo is queued, before the next shutter can run.
    Review take(Taste recipe){
        if(!guiding()||!h.taking||!h.active)return null;
        if(h.angle!=orientation)onlineReview=false;
        Review r=new Review();r.id=ticket;r.guide=plan;r.intent=intent;r.send=onlineReview;
        r.recipe=recipe;float[] center=Vision.rotate(layer.x,layer.y,orientation);
        r.x=center[0];r.y=center[1];r.located=layer.locked;r.aligned=layer.aligned;
        onlineReview=false;reviewing=true;review=r;level.disable();h.ui.removeCallbacks(tick);
        layer.message("正在生成成片","保存成功后评片","");
        return r;
    }
    void finish(){
        if(reviewing){undo(true);plan=null;tracker=null;}
        else if(running)end(true);
    }
    void failed(Review r){
        if(r!=null)h.ui.post(()->{if(valid(r.id))end(false);});
    }
    static Bitmap decode(File file,byte[] bytes,int rotation)throws IOException{
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
        if(file!=null)BitmapFactory.decodeFile(file.getPath(),o);else BitmapFactory.decodeByteArray(bytes,0,bytes.length,o);
        if(o.outWidth<=0||o.outHeight<=0)throw new IOException();
        if(file!=null)rotation=0;
        else{
            if(o.outHeight>o.outWidth&&rotation%180!=0)rotation=0;
            if(Build.VERSION.SDK_INT>=24)try{
                int flag=new android.media.ExifInterface(new ByteArrayInputStream(bytes)).getAttributeInt("Orientation",0);
                if(flag>0)rotation=flag==6?90:flag==8?270:flag==3?180:0;
            }catch(IOException ignored){}
        }
        o.inJustDecodeBounds=false;o.inSampleSize=1;
        while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>1152)o.inSampleSize*=2;
        Bitmap src=file==null?BitmapFactory.decodeByteArray(bytes,0,bytes.length,o):BitmapFactory.decodeFile(file.getPath(),o);
        if(src==null)throw new IOException();
        Matrix m=new Matrix();m.postRotate(rotation);
        float scale=Math.min(1,768f/Math.max(src.getWidth(),src.getHeight()));m.postScale(scale,scale);
        Bitmap frame=Bitmap.createBitmap(src,0,0,src.getWidth(),src.getHeight(),m,true);
        if(frame!=src)src.recycle();
        return frame;
    }
    void saved(Review r,File file,byte[] bytes,int angle,Taste actual){
        if(r==null||ticket!=r.id)return;
        try{
            Bitmap b=decode(file,bytes,angle);
            h.ui.post(()->{
                if(!valid(r.id)||review!=r){b.recycle();return;}
                r.recipe=actual;
                ModelApi.Config cfg=null;
                if(r.send)try{cfg=h.assistant.prefs.current();}catch(IOException ignored){}
                final ModelApi.Config model=cfg;ModelApi client=request=new ModelApi();
                layer.message("成片已保存",model!=null?"AI 正在评片":"本机正在评片","");
                network.execute(()->{
                    try{
                        Framing scene=small(b);
                        String[] points=null;
                        if(model!=null&&ticket==r.id)try{
                            String context="要求 "+r.intent+"\n构图目标 "+r.guide.tip+" "+r.guide.reason+"\n实际调色 "+actual.describe();
                            points=Vision.review(client.vision(model,Vision.REVIEW,context,image(b)));
                        }catch(Exception ignored){}
                        boolean cloud=points!=null;
                        if(!cloud)points=new String[]{scene.lighting(),scene.detail<9?"局部细节较少，可尝试点按对焦或补光":
                            r.located&&r.aligned?"按快门前主体已对齐，检查画面边缘是否干净":"拍摄前可将主体移向目标圈"};
                        final String[] result=points;
                        h.ui.post(()->{
                            if(!valid(r.id)||review!=r)return;
                            request=null;r.advice=result;
                            note=cloud?"AI 评片":r.send?"网络评片不可用 · 本机评片":"本机评片";
                            layer.message(note,result[1],"查看");
                        });
                    }catch(RuntimeException|OutOfMemoryError e){failed(r);}
                    finally{b.recycle();}
                });
            });
        }catch(Exception|OutOfMemoryError e){failed(r);}
    }
    void remember(boolean color){
        Review r=review;
        if(r==null||r.advice==null)return;
        int i=r.guide.topic;
        if(r.located){
            String k=pref("x",i),l=pref("y",i);
            memory.edit().putFloat(k,Vision.learn(memory.getFloat(k,-1),r.x))
                .putFloat(l,Vision.learn(memory.getFloat(l,-1),r.y)).apply();
        }
        if(color){
            Taste t=new Taste(i,r.recipe.filter,r.recipe.v);
            h.tastes.replace(h.tastes.memory.save(t,h.tastes.memory.match));
        }
        h.say((r.located?"已记住构图位置":"未定位到主体，未保存位置")+(color?" · 已存风格":""));end(false);
    }
    void feedback(){
        Review r=review;if(r==null||r.advice==null||h.busy())return;
        new AlertDialog.Builder(h).setTitle(note).setMessage(r.advice[0]+"\n\n下一张  "+r.advice[1]+
            "\n\n只在你确认后保存偏好。记住风格会更新"+Taste.NAMES[r.guide.topic]+"方案，可在风格历史中恢复。")
            .setPositiveButton("喜欢并记住风格",(a,b)->remember(true))
            .setNeutralButton("调整偏好",(a,b)->adjust(r))
            .setNegativeButton("不记住",(a,b)->end(false)).show();
    }
    void adjust(Review r){
        new AlertDialog.Builder(h).setTitle("下次拍"+Taste.NAMES[r.guide.topic]).setItems(
            new String[]{"只记住构图","更亮一点","更暗一点","再暖一点","再冷一点","降低饱和度","忘记该题材的构图位置"},(a,i)->{
                if(r!=review)return;
                if(i==6){memory.edit().remove(pref("x",r.guide.topic)).remove(pref("y",r.guide.topic)).apply();end(false);return;}
                if(i>0){
                    int[] v=r.recipe.v.clone();v[(i-1)/2]+=i==1||i==3?8:-8;
                    r.recipe=new Taste(r.guide.topic,r.recipe.filter,v);
                }
                remember(i!=0);
            }).show();
    }
}
