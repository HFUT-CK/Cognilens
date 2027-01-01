package cn.cj.lightcam;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.*;
import android.hardware.camera2.params.*;
import android.util.Size;
import android.app.AlertDialog;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

@SuppressWarnings("deprecation")
public class MainActivity extends Activity implements TextureView.SurfaceTextureListener {
    static final int GOLD=0xffffd54a, WHITE=0xfffafafa, RED=0xffff594f, GRAY=0xffa5b1b5;
    static final String CAM=Manifest.permission.CAMERA, MIC=Manifest.permission.RECORD_AUDIO,
        DISK=Manifest.permission.WRITE_EXTERNAL_STORAGE;
    final Handler ui=new Handler(Looper.getMainLooper());
    final ExecutorService io=Executors.newSingleThreadExecutor();
    CameraManager manager;
    CameraDevice camera;
    CameraCaptureSession session;
    ImageReader reader;
    Surface preview, encoder, finderWindow;
    MovieLook finder;
    boolean basicPreview,dimScene;
    Taste shotRecipe,editing;
    int shotFilter;
    Taste liveRecipe(){
        if(director!=null&&director.applied&&!movie)return director.grade;
        return movie?tastes.forVideo():tastes.photo(front,modeId==Fusion.NIGHT||dimScene,false);
    }
    void displayLook(Taste t){
        int selected=t.style(style);
        if(finder!=null){
            surface.setLayerPaint(null);
            finder.update(selected,t);
        }else surface.setLayerPaint(Look.color(selected,t));
    }
    void editLook(Taste t){editing=t;displayLook(t);paint();}
    void connectFinder(SurfaceTexture texture,Size size,int serial,boolean filming){
        Taste t=editing!=null?editing:liveRecipe();
        int w=size.getWidth(),h=size.getHeight();
        if(!basicPreview){
            // Camera buffers carry the sensor transform in their SurfaceTexture.
            boolean swapped=sensorAngle%180!=0;
            texture.setDefaultBufferSize(swapped?h:w,swapped?w:h);
            finderWindow=new Surface(texture);
            try{
                finder=new MovieLook(finderWindow,w,h,t.style(style),0,0,t,()->ui.post(()->{
                    if(stream!=serial)return;
                    basicPreview=true;
                    if(recording)stop();else retry(filming);
                    say("实时滤镜受限，预览使用近似色彩，照片保留完整效果");
                }),true);
                preview=finder.surface();
                surface.setLayerPaint(null);
                return;
            }catch(Exception|LinkageError e){
                android.util.Log.w("LightCam","Preview GPU unavailable",e);
                finderWindow.release();finderWindow=null;basicPreview=true;
                say("预览使用近似色彩，照片保留完整效果");
            }
        }
        texture.setDefaultBufferSize(w,h);
        preview=new Surface(texture);
        surface.setLayerPaint(Look.color(t.style(style),t));
    }
    CameraCharacteristics info;
    int generation, stream, attempt;
    boolean live, opening, starting;
    ImageButton selector, light, toggle, audio, styles, frames, quality;
    ImageView recent;
    Comparison comparison;
    TextView voiceLabel;
    View level;
    int renderLevel;
    void voiceLevel(int n){
        renderLevel=n;
        if(level!=null)level.invalidate();
    }
    final java.util.concurrent.atomic.AtomicInteger pending=new java.util.concurrent.atomic.AtomicInteger();
    double viewport;
    int displayAngle;
    void fitPreview(){
        if(viewport<=0||frame.getHeight()==0||frame.getWidth()==0)return;
        int w=Math.min(frame.getWidth(),(int)Math.round(frame.getHeight()*viewport));
        if(w<1)return;
        int h=(int)Math.round(w/viewport);
        surface.setLayoutParams(new FrameLayout.LayoutParams(w,h,Gravity.CENTER));
        Matrix m=new Matrix();
        if(displayAngle%180!=0)m.setScale(h/(float)w,w/(float)h,w/2f,h/2f);
        m.postRotate(-displayAngle,w/2f,h/2f);surface.setTransform(m);
        surface.post(this::positionZoom);
    }
    final Voice voice=new Voice(this);
    boolean voiceEnabled;
    Dialogue assistant;
    Director director;
    void voiceText(String s){
        if(audio==null)return;
        audio.setImageDrawable(new Glyph(Glyph.MIC,voiceEnabled&&allowed(MIC)&&!voice.failed));
        audio.setContentDescription("语音控制，"+s);
        voiceLabel.setText(s);
        if(level!=null)level.setVisibility(!voiceEnabled||!allowed(MIC)||voice.failed?View.GONE:View.VISIBLE);
        voiceLabel.setVisibility(!voiceEnabled?View.GONE:View.VISIBLE);
    }
    void micPermission(){
        new AlertDialog.Builder(this).setTitle("没有麦克风权限")
            .setMessage("要使用语音快门，请在应用权限中允许使用麦克风，并确认系统的麦克风访问开关已打开。")
            .setPositiveButton("打开应用设置",(d,i)->appSettings())
            .setNeutralButton("关闭语音",(d,i)->enableVoice(false)).setNegativeButton("稍后",null).show();
    }
    void appSettings(){
        try{startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));}
        catch(Exception e){say("请长按应用图标，打开应用信息，进入权限管理");}
    }
    void enableVoice(boolean enable){
        voiceEnabled=enable;voice.failed=false;
        getPreferences(0).edit().putBoolean("voice",enable).putBoolean("voice14",true).apply();
        voice.pause();
        if(!enable)return;
        if(!allowed(MIC)){requestPermissions(new String[]{MIC},4);return;}
        voice.resume();
    }
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if(audio==null)return;
        voice.commandsAllowed=focus;
        if(!focus){if(!recording&&!starting)voice.pause();return;}
        autoVoice();
    }
    void autoVoice(){
        if(!active||!live||!hasWindowFocus()||!allowed(CAM)||starting||assistant!=null&&assistant.visible())return;
        if(recording){if(sharedMic)voice.hint();return;}
        if(!getPreferences(0).getBoolean("voice14",false)){
            getPreferences(0).edit().putBoolean("voice14",true).apply();
            new AlertDialog.Builder(this).setTitle("开启离线语音控制？")
                .setMessage("说「拍照」「拍视频」或「停止录像」。说「小光助手」可以打开对话，再说需求。口令和转写在本机完成。仅启用在线模型并发送对话时会传输文字和相机设置。有声录像会保留停止口令。")
                .setPositiveButton("开启",(d,i)->enableVoice(true))
                .setNegativeButton("暂不开启",(d,i)->enableVoice(false))
                .setOnCancelListener(d->enableVoice(false)).show();
        }else if(voiceEnabled){
            if(allowed(MIC))voice.resume();else voiceText("麦克风未授权 · 点击开启");
        }
    }
    String shotTime;
    TasteBook tastes;
    int style, shotAngle, recordAngle, stamp;
    boolean ratioMode;
    MovieLook processor;
    Surface recorderInput;
    View focusBox;
    final List<Float> stops=new ArrayList<>();
    float minimum=1,maximum=1,goal=1;
    Rect sensorRect;
    long lastStep;
    GradientDrawable pill(int color,int radius){
        GradientDrawable bg=new GradientDrawable();bg.setColor(color);bg.setCornerRadius(dp(radius));return bg;
    }
    ImageButton icon(int type,String desc){
        ImageButton v=new ImageButton(this);v.setBackground(null);v.setContentDescription(desc);
        v.setImageDrawable(new Glyph(type,false));v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setPadding(dp(10),dp(11),dp(10),dp(11));return v;
    }
    LinearLayout tray;
    ImageButton expand,sound;
    TextView soundCaption;
    void buttonFace(ImageButton v,boolean compact){
        int p=dp(compact?12:11);
        v.setPadding(p,p,p,p);
        v.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x33ffffff),null,pill(Color.WHITE,24)));
    }
    LinearLayout capsule(LinearLayout top,int align){
        FrameLayout side=new FrameLayout(this);add(top,side);
        LinearLayout group=new LinearLayout(this);group.setGravity(Gravity.CENTER);
        group.setBackground(pill(0xff202022,24));
        side.addView(group,new FrameLayout.LayoutParams(dp(106),dp(44),Gravity.CENTER_VERTICAL|align));
        return group;
    }
    ImageButton quick(LinearLayout group,int id,String desc){
        ImageButton v=icon(id,desc);buttonFace(v,false);group.addView(v,dp(50),dp(44));return v;
    }
    TextView setting(ImageButton b,String text){
        LinearLayout item=new LinearLayout(this);item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);add(tray,item);item.addView(b,dp(44),dp(44));
        TextView name=label(text,12);name.setMinHeight(0);item.addView(name,-1,dp(20));
        name.setOnClickListener(v->b.performClick());buttonFace(b,false);return name;
    }
    void showTools(boolean visible){
        tray.setVisibility(visible?View.VISIBLE:View.GONE);
        expand.setImageDrawable(new Glyph(Glyph.MORE,visible));
        expand.setContentDescription(visible?"收起拍摄设置":"展开相机与模型设置");
    }
    void toolbar(LinearLayout root){
        LinearLayout top=bar(root,62);top.setPadding(dp(14),0,dp(14),0);
        LinearLayout left=capsule(top,Gravity.START);
        light=quick(left,Glyph.LIGHT,"持续补光");
        audio=quick(left,Glyph.MIC,"语音控制");
        expand=icon(Glyph.MORE,"拍摄设置");expand.setPadding(dp(9),dp(9),dp(9),dp(9));
        expand.setBackground(pill(0xff202022,22));top.addView(expand,dp(38),dp(38));
        LinearLayout right=capsule(top,Gravity.END);
        styles=quick(right,Glyph.FILTER,"滤镜");frames=quick(right,Glyph.FRAME,"水印");
        tray=bar(root,76);tray.setPadding(dp(3),0,dp(3),dp(7));
        setting(selector=icon(Glyph.LENS,"镜头列表"),"选择镜头");
        setting(quality=icon(Glyph.QUALITY,"照片画质"),"照片画质");
        soundCaption=setting(sound=icon(Glyph.SOUND,"视频声音"),"录像收音");
        ImageButton guide=icon(Symbols.GUIDE,"构图指导");
        setting(guide,"构图");guide.setOnClickListener(v->director.start(""));
        ImageButton chat=icon(Symbols.CHAT,"相机对话");
        setting(chat,"对话");chat.setOnClickListener(v->assistant.open(false));
        ImageButton api=icon(Symbols.AI,"模型 API");
        setting(api,"模型 API");api.setOnClickListener(v->assistant.settings());
        sound.setOnClickListener(v->{
            if(busy())return;
            mute=!mute;paint();
            say(mute?"视频将静音，语音控制可单独开启":"录像收音已开启");
        });
        expand.setOnClickListener(v->{if(!busy())showTools(tray.getVisibility()!=View.VISIBLE);});
        showTools(false);
    }
    void looks(){
        Taste custom=liveRecipe();
        int effective=custom.style(style);
        displayLook(editing==null?custom:editing);
        styles.setImageDrawable(new Glyph(Glyph.FILTER,effective>0||custom.active()));
        styles.setContentDescription("滤镜 · "+Look.NAMES[effective]+" · "+tastes.name());
        frames.setImageDrawable(new Glyph(Glyph.FRAME,stamp>0));
        frames.setContentDescription("水印 · "+VoiceSettings.BORDERS[stamp]);
        if(status!=null)paint();
        getPreferences(0).edit().putInt("look",style).putInt("border",stamp).apply();

    }
    void styleMenu(){
        if(busy())return;
        if(director.applied)director.end(true);
        new AlertDialog.Builder(this).setTitle("滤镜 · "+tastes.name()).setSingleChoiceItems(Look.NAMES,liveRecipe().style(style),
            (d,i)->{tastes.filter(i);d.dismiss();say(Look.NAMES[i]+(basicPreview?" · 简化预览":""));})
            .setNeutralButton("我的风格",(d,i)->tastes.show())
            .setPositiveButton("记住上张",(d,i)->tastes.saveLast())
            .setNegativeButton("关闭",null).show();
    }
    void frameMenu(){
        if(busy())return;
        String[] titles=VoiceSettings.BORDERS;
        new AlertDialog.Builder(this).setTitle("水印 · 仅成片显示")
            .setSingleChoiceItems(titles,stamp,(d,i)->{stamp=i;looks();d.dismiss();})
            .setNeutralButton("机型名称",(d,i)->modelName())
            .setNegativeButton("完成",null).show();
    }
    void modelName(){
        EditText name=new EditText(this);name.setSingleLine(true);name.setText(Look.model());
        name.setSelectAllOnFocus(true);
        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(42)});
        new AlertDialog.Builder(this).setTitle("水印机型名称")
            .setMessage("自动识别为 "+Look.detected+"。如果名称不准确，可以在此修改，仅保存在本机。")
            .setView(name).setNeutralButton("恢复自动",(d,i)->Look.rename(this,""))
            .setPositiveButton("保存",(d,i)->Look.rename(this,name.getText().toString()))
            .setNegativeButton("取消",null).show();
    }
    void controls(){
        focusBox=new View(this);GradientDrawable box=pill(0,6);box.setStroke(dp(1),GOLD);focusBox.setBackground(box);
        frame.addView(focusBox,dp(68),dp(68));focusBox.setVisibility(View.INVISIBLE);
        zoomBar=new LinearLayout(this);zoomBar.setGravity(Gravity.CENTER);
        zoomBar.setPadding(dp(4),dp(3),dp(4),dp(3));zoomBar.setBackground(pill(0x88000000,30));
        frame.addView(zoomBar,new FrameLayout.LayoutParams(-2,dp(46),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL));
        zoomBar.setVisibility(View.GONE);
        style=getPreferences(0).getInt("look",0);stamp=getPreferences(0).getInt("border",0);
        tastes=new TasteBook(this);
        styles.setOnLongClickListener(v->{tastes.show();return true;});
        styles.setOnClickListener(v->styleMenu());frames.setOnClickListener(v->frameMenu());
        looks();
        ScaleGestureDetector detector=new ScaleGestureDetector(this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            public boolean onScale(ScaleGestureDetector d){aim(goal*d.getScaleFactor());return true;}
        });
        surface.setOnTouchListener(new View.OnTouchListener(){
            boolean multi;float startX,startY;
            public boolean onTouch(View view,MotionEvent e){
                if(e.getActionMasked()==MotionEvent.ACTION_DOWN){multi=false;startX=e.getX();startY=e.getY();}
                if(e.getPointerCount()>1)multi=true;
                detector.onTouchEvent(e);
                if(!multi&&e.getActionMasked()==MotionEvent.ACTION_UP){
                    float dx=e.getX()-startX,dy=e.getY()-startY;
                    if(Math.abs(dx)>dp(54)&&Math.abs(dx)>Math.abs(dy)*1.5f)mode(dx>0);
                    else if(Math.abs(dx)+Math.abs(dy)<dp(18)){
                        director.pin(e.getX(),e.getY());focusAt(e.getX(),e.getY());
                    }
                }
                return true;
            }
        });
    }
    void positionZoom(){
        FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)zoomBar.getLayoutParams();
        int gap=Math.max(0,Math.round(frame.getHeight()-surface.getY()-surface.getHeight()));
        p.bottomMargin=gap+dp(12);
        zoomBar.setLayoutParams(p);
    }
    void zoomSetup(){
        zoomBar.removeAllViews();zoomBar.setVisibility(View.GONE);stops.clear();
        minimum=maximum=1;ratioMode=false;
        if(Build.VERSION.SDK_INT>=30&&!current.physical()){
            android.util.Range<Float> range=info.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
            if(range!=null){minimum=range.getLower();maximum=range.getUpper();ratioMode=true;}
        }
        sensorRect=info.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        if(!ratioMode&&!current.physical()&&sensorRect!=null){
            Float max=info.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
            if(max!=null)maximum=max;
        }
        if(extension!=null&&!extension.zoomEnabled||!movie&&RawOutput.neural(modeId))minimum=maximum=1;
        zoom=goal=Math.max(minimum,Math.min(maximum,zoom));
        if(maximum<=minimum)return;
        zoomBar.setVisibility(View.VISIBLE);
        if(minimum<.99f)stops.add(minimum);
        for(float n:new float[]{1,2,3,5})if(n>=minimum&&n<=maximum)stops.add(n);
        if(stops.size()<2)stops.add(maximum);
        for(float n:stops){
            TextView button=label("",13);button.setSingleLine(true);button.setMinHeight(0);button.setTypeface(Typeface.DEFAULT_BOLD);
            button.setOnClickListener(v->aim(n));zoomBar.addView(button,dp(42),dp(40));
            button.setOnTouchListener(new View.OnTouchListener(){
                float x,initial;boolean drag;
                public boolean onTouch(View v,MotionEvent e){
                    if(e.getActionMasked()==MotionEvent.ACTION_DOWN){x=e.getRawX();initial=zoom;drag=false;}
                    if(e.getActionMasked()==MotionEvent.ACTION_MOVE&&Math.abs(e.getRawX()-x)>dp(7))drag=true;
                    if(drag){aim(initial*(float)Math.exp((e.getRawX()-x)/dp(95)));v.setPressed(false);}
                    return drag;
                }
            });
        }
        showZoom();
    }
    void showZoom(){
        if(stops.isEmpty())return;
        int best=0;
        for(int i=1;i<stops.size();i++)if(Math.abs(zoom-stops.get(i))<Math.abs(zoom-stops.get(best)))best=i;
        for(int i=0;i<stops.size();i++){
            TextView button=(TextView)zoomBar.getChildAt(i);boolean selected=i==best;
            float value=selected?zoom:stops.get(i);
            String title=String.format(Locale.ROOT,"%.1f",value).replaceAll("[.]0$","")+(selected?"×":"");
            button.setTextColor(selected?GOLD:WHITE);button.setText(title);
            button.setTextSize(title.length()>4?11:14);
            button.setBackground(selected?pill(0x99505050,22):null);
        }
    }
    void aim(float x){
        if(!live||!hasSession()||starting||taking||maximum<=minimum)return;
        goal=Math.max(minimum,Math.min(maximum,x));
        ui.removeCallbacks(tickZoom);
        ui.postDelayed(tickZoom,Math.max(0,30-(SystemClock.elapsedRealtime()-lastStep)));
    }
    final Runnable tickZoom=new Runnable(){
        public void run(){
            if(!live||!hasSession()||starting||taking)return;
            float old=zoom;
            double diff=Math.log(goal/zoom);
            zoom=Math.abs(diff)<.005?goal:(float)(zoom*Math.exp(Math.max(-.10,Math.min(.10,diff*.32))));
            try{repeat();lastStep=SystemClock.elapsedRealtime();}
            catch(Exception e){goal=zoom=old;say("此镜头限制了变焦");}
            showZoom();if(zoom!=goal)ui.postDelayed(this,30);
        }
    };
    void applyZoom(CaptureRequest.Builder b){
        if(zoom==1)return;
        if(Build.VERSION.SDK_INT>=30&&ratioMode)b.set(CaptureRequest.CONTROL_ZOOM_RATIO,zoom);
        else if(sensorRect!=null){
            int dx=(int)(sensorRect.width()*(1-1/zoom)/2),dy=(int)(sensorRect.height()*(1-1/zoom)/2);
            Rect crop=new Rect(sensorRect);crop.inset(dx,dy);b.set(CaptureRequest.SCALER_CROP_REGION,crop);
        }
    }
    float zoom=1;
    LinearLayout zoomBar;
    Lens current;
    final ArrayList<Lens> lenses=new ArrayList<>();
    final Map<String,String> states=new HashMap<>();
    static class Lens {
        String host,id,title;
        CameraCharacteristics meta;
        Lens(String h,String i,String t,CameraCharacteristics c){host=h;id=i;title=t;meta=c;}
        boolean physical(){return !host.equals(id);}
    }
    MediaRecorder recorder;
    TextureView surface;
    FrameLayout frame;
    TextView status, photo, video, hint;
    View shutter;
    OrientationEventListener sensor;
    boolean active, ready, movie, taking, mute, asked, torch, recording;
    int angle, sensorAngle, rotation;
    boolean front;
    long start;
    File clip;
    Uri last;
    String lastType;
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    boolean allowed(String name){return checkSelfPermission(name)==PackageManager.PERMISSION_GRANTED;}
    void say(String msg){Toast.makeText(this,msg,Toast.LENGTH_SHORT).show();}
    TextView label(String s,int size){
        TextView t=new TextView(this);t.setText(s);t.setTextColor(WHITE);t.setTextSize(size);
        t.setGravity(Gravity.CENTER);t.setMinHeight(dp(48));return t;
    }
    LinearLayout bar(LinearLayout root,int height){
        LinearLayout b=new LinearLayout(this);b.setGravity(Gravity.CENTER);
        root.addView(b,-1,dp(height));return b;
    }
    void add(LinearLayout b,View t){b.addView(t,new LinearLayout.LayoutParams(0,-1,1));}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);Look.loadFonts(getAssets());
        strength=getPreferences(0).getInt("neural",54);keepPair=getPreferences(0).getBoolean("pair",false);
        Look.initialize(this,io);
        voiceEnabled=getPreferences(0).getBoolean("voice",false)&&getPreferences(0).getBoolean("voice14",false);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(Color.BLACK);
        getWindow().setStatusBarColor(Color.BLACK);getWindow().setNavigationBarColor(Color.BLACK);
        if(Build.VERSION.SDK_INT>=30){
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v,i)->{
                Insets a=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(a.left,a.top,a.right,a.bottom);return i;
            });
        }
        setContentView(root);
        toolbar(root);
        frame=new FrameLayout(this);frame.setBackgroundColor(Color.BLACK);
        root.addView(frame,new LinearLayout.LayoutParams(-1,0,1));
        manager=(CameraManager)getSystemService(CAMERA_SERVICE);
        surface=new TextureView(this);frame.addView(surface);surface.setSurfaceTextureListener(this);
        surface.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(zoomBar!=null)positionZoom();});
        controls();
        assistant=new Dialogue(this);
        director=new Director(this);
        frame.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if((r-l!=or-ol)||(b-t!=ob-ot))fitPreview();});
        LinearLayout head=new LinearLayout(this);head.setGravity(Gravity.CENTER);head.setPadding(0,dp(8),0,0);
        frame.addView(head,new FrameLayout.LayoutParams(-1,dp(38),Gravity.TOP));
        head.addView(status=label("",13),-2,-1);
        level=new View(this){
            final Paint lines=new Paint(Paint.ANTI_ALIAS_FLAG);
            protected void onDraw(Canvas c){
                lines.setColor(renderLevel>0?0xff59df96:GRAY);
                lines.setStrokeWidth(dp(2));lines.setStrokeCap(Paint.Cap.ROUND);
                for(int i=0;i<3;i++){
                    float half=dp(1)+dp(i==1?7:4)*renderLevel/100f;
                    c.drawLine(dp(9+5*i),getHeight()/2f-half,dp(9+5*i),getHeight()/2f+half,lines);
                }
            }
        };
        level.setBackground(pill(0x99000000,16));head.addView(level,dp(28),dp(28));
        head.addView(voiceLabel=label("",12),-2,-1);
        for(TextView t:new TextView[]{status,voiceLabel}){
            t.setPadding(dp(10),0,dp(10),0);t.setBackground(pill(0x99000000,16));t.setMinHeight(0);
        }
        voiceLabel.setOnClickListener(v->{if(!busy())enableVoice(!allowed(MIC)||voice.failed);});
        hint=label("正在打开相机…",15);hint.setBackgroundColor(0xaa111111);
        frame.addView(hint,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER));
        LinearLayout modes=bar(root,47);
        modes.addView(video=label("视频",15),dp(80),-1);modes.addView(photo=label("照片",15),dp(80),-1);
        LinearLayout buttons=bar(root,111);buttons.setPadding(0,0,0,dp(14));
        FrameLayout left=new FrameLayout(this),right=new FrameLayout(this);
        add(buttons,left);
        recent=icon(Glyph.ALBUM,"查看最近拍摄");recent.setBackground(pill(0xff252525,11));recent.setClipToOutline(true);
        left.addView(recent,new FrameLayout.LayoutParams(dp(51),dp(51),Gravity.CENTER));
        FrameLayout ring=new FrameLayout(this);
        GradientDrawable outline=new GradientDrawable();outline.setShape(GradientDrawable.OVAL);
        outline.setStroke(dp(3),WHITE);ring.setBackground(outline);
        shutter=new View(this);ring.addView(shutter,new FrameLayout.LayoutParams(dp(65),dp(65),Gravity.CENTER));
        buttons.addView(ring,dp(79),dp(79));add(buttons,right);
        toggle=icon(Glyph.FLIP,"切换前后镜头，长按查看所有镜头");toggle.setBackground(pill(0xff252525,28));
        right.addView(toggle,new FrameLayout.LayoutParams(dp(53),dp(53),Gravity.CENTER));
        ring.setOnClickListener(v->{if(assistant.camera.pending){assistant.camera.cancel();say("已取消");}else capture();});ring.setContentDescription("拍摄或停止录像");
        photo.setOnClickListener(v->mode(false));video.setOnClickListener(v->mode(true));
        audio.setOnClickListener(v->{
            if(busy())return;
            enableVoice(!voiceEnabled||voice.failed||!allowed(MIC));
        });
        audio.setOnLongClickListener(v->{if(!starting&&!taking)assistant.open(!recording);return true;});
        toggle.setOnClickListener(v->flip());
        toggle.setOnLongClickListener(v->{choose();return true;});
        selector.setOnClickListener(v->choose());quality.setOnClickListener(v->qualityMenu());quality.setOnLongClickListener(v->{aiPanel();return true;});
        light.setOnClickListener(v->{
            if(!live||busy())return;
            if(extension!=null){say("请在画质中选择标准模式后补光");return;}
            if(!Boolean.TRUE.equals(info.get(CameraCharacteristics.FLASH_INFO_AVAILABLE))){say("当前镜头不支持补光");return;}
            torch=!torch;
            try{repeat();}catch(Exception e){torch=false;say("补光不可用");}
            paint();
        });
        hint.setOnClickListener(v->{
            if(!allowed(CAM)&&asked&&!shouldShowRequestPermissionRationale(CAM))appSettings();
            else if(allowed(CAM))open();else ensure();
        });
        recent.setOnLongClickListener(v->{
            if(!busy()){
                if(comparison!=null)comparison.show(this);
                else say("长按照片画质，开启对照原片再拍摄，或处理原厂照片");
            }
            return true;
        });
        recent.setOnClickListener(v->{
            if(last==null){say("拍摄后可在这里查看");return;}
            try{startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(last,lastType).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}
            catch(Exception e){say("请在系统相册中查看");}
        });
        sensor=new OrientationEventListener(this){
            public void onOrientationChanged(int a){if(a>=0)angle=((a+45)/90*90)%360;}
        };
        paint();
    }
    void flip(){
        if(busy())return;
        for(Lens lens:lenses){
            if(!lens.physical()&&Integer.valueOf(front?1:0).equals(lens.meta.get(CameraCharacteristics.LENS_FACING))){
                current=lens;zoom=goal=1;modeId=Fusion.AUTO;open();return;
            }
        }
        choose();
    }
    boolean busy(){return recording||taking||starting;}
    void mode(boolean m){if(!busy()&&movie!=m){showTools(false);movie=m;looks();paint();open();}}
    String rawProgress;
    void rawStatus(String message){
        rawProgress=message;
        if(active&&!isDestroyed())paint();
    }
    void paint(){
        video.setTranslationX(dp(movie?40:-40));photo.setTranslationX(dp(movie?40:-40));
        photo.setTextColor(movie?WHITE:GOLD);video.setTextColor(movie?GOLD:WHITE);
        light.setImageDrawable(new Glyph(Glyph.LIGHT,torch));
        quality.setImageDrawable(new Glyph(Glyph.QUALITY,!movie&&(modeId!=-1||control!=null&&control.custom())));
        sound.setImageDrawable(new Glyph(Glyph.SOUND,!mute));
        soundCaption.setText(mute?"录像静音":"录像收音");
        sound.setContentDescription(mute?"录像静音":"录像收音");
        if((recording||starting)&&tray.getVisibility()==View.VISIBLE)showTools(false);
        if(starting)voiceText("准备录像…");
        else if(recording&&sharedMic)voice.hint();
        else if(recording&&voiceEnabled)voiceText("手动停止录像");
        else if(!live)voiceText(voiceEnabled?"语音待命":"语音关闭");
        else if(voiceEnabled)voice.hint();
        toggle.setEnabled(!busy());recent.setEnabled(!busy());
        status.setTextColor(recording?WHITE:GOLD);
        String modeText=movie?(mute?"静音":""):modeName();
        int shown=(editing!=null?editing:liveRecipe()).style(style);
        if(shown!=0)modeText+=(modeText.isEmpty()?"":" · ")+Look.NAMES[shown]+(basicPreview?" (简)":"");
        if(!recording)status.setText(taking?(expected>1&&framesInFlight!=null?"请持稳  "+framesInFlight.size()+"/"+expected:"拍摄中"):rawProgress!=null&&!movie?rawProgress:modeText);
        status.setVisibility(recording||taking||movie&&mute||rawProgress!=null&&!movie||!modeText.isEmpty()?View.VISIBLE:View.GONE);
        status.setBackground(pill(recording?0xffe53832:0x99000000,15));
        GradientDrawable d=pill(movie?RED:WHITE,recording?8:40);shutter.setBackground(d);
        shutter.setAlpha(taking?.48f:1f);
        shutter.setScaleX(recording?.54f:1);shutter.setScaleY(recording?.54f:1);
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        if(event.getActionMasked()==MotionEvent.ACTION_DOWN&&assistant!=null&&assistant.camera.pending){
            assistant.camera.cancel();say("已取消");return true;
        }
        return super.dispatchTouchEvent(event);
    }
    @Override protected void onResume(){super.onResume();active=true;voice.failed=false;sensor.enable();ensure();if(assistant!=null&&assistant.waitingPerm&&allowed(MIC))assistant.permitted();}
    @Override protected void onPause(){
        active=false;if(assistant!=null&&!assistant.waitingPerm)assistant.pause();requestedPhoto=-1;sensor.disable();if(recording)stop();close();super.onPause();
    }
    @Override protected void onDestroy(){if(director!=null)director.destroy();if(assistant!=null)assistant.destroy();voice.close();io.shutdown();super.onDestroy();}
    public void onSurfaceTextureAvailable(SurfaceTexture t,int w,int h){ready=true;if(allowed(CAM))open();}
    public void onSurfaceTextureSizeChanged(SurfaceTexture t,int w,int h){}
    public boolean onSurfaceTextureDestroyed(SurfaceTexture t){ready=false;if(recording)stop();close();return true;}
    public void onSurfaceTextureUpdated(SurfaceTexture t){
        if(!live&&hasSession()&&current!=null){
            live=true;paint();states.put(current.id,"已取景");hint.setVisibility(View.GONE);autoVoice();
            if(requestedPhoto==generation){
                requestedPhoto=-1;
                if(!movie&&hasWindowFocus()&&active)capture();
            }
        }
    }
    void ensure(){
        if(!allowed(CAM)){
            fail("需要相机权限 · 点击授权");
            if(!asked||shouldShowRequestPermissionRationale(CAM)){asked=true;requestPermissions(new String[]{CAM},1);}
        }else if(camera==null&&!opening)open();
    }
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] result){
        super.onRequestPermissionsResult(code,names,result);
        if(code==16&&assistant!=null){if(!allowed(MIC))assistant.waitingPerm=false;else assistant.permitted();if(!allowed(MIC))say("请允许麦克风权限，或使用文字输入");}
        if(code==4){if(allowed(MIC))enableVoice(true);else{voice.pause();micPermission();}}
        if(code==2&&!allowed(MIC)){mute=true;say("未授权麦克风，可点击录制无声视频");paint();}
        if(code==3&&!allowed(DISK))say("请在应用设置中允许存储权限，才能保存到相册");
        if(allowed(CAM)&&camera==null&&!opening)open();
    }
    String title(CameraCharacteristics c,String id,String kind){
        Integer f=c.get(CameraCharacteristics.LENS_FACING);
        String side=f==null?"相机":f==0?"前置":f==1?"后置":"外接";
        float[] focal=c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        String mm=focal==null||focal.length==0?"":String.format(Locale.ROOT," · %.1f mm",focal[0]);
        return side+kind+" #"+id+mm;
    }
    void scan() throws CameraAccessException {
        String[] ids=manager.getCameraIdList();
        Set<String> seen=new HashSet<>(Arrays.asList(ids));
        ArrayList<Lens> list=new ArrayList<>();
        for(String id:ids){
            try{
                CameraCharacteristics c=manager.getCameraCharacteristics(id);
                Set<String> subs=Build.VERSION.SDK_INT>=28?c.getPhysicalCameraIds():Collections.emptySet();
                list.add(new Lens(id,id,title(c,id,subs.isEmpty()?"镜头":"组合"),c));
                for(String sub:new TreeSet<>(subs)){
                    if(!seen.add(sub))continue;
                    CameraCharacteristics physical=c;
                    try{physical=manager.getCameraCharacteristics(sub);}catch(Exception ignored){}
                    list.add(new Lens(id,sub,physical==c?"物理镜头 #"+sub+" · 组合 #"+id:title(physical,sub,"物理"),physical));
                }
            }catch(Exception ignored){}
        }
        lenses.clear();lenses.addAll(list);
    }
    void choose(){
        if(busy())return;
        if(!allowed(CAM)){ensure();return;}
        try{scan();}catch(Exception e){say("无法读取镜头列表");return;}
        if(lenses.isEmpty()){say("未发现相机");return;}
        String[] names=new String[lenses.size()];int checked=-1,extra=0;
        for(int i=0;i<names.length;i++){
            Lens l=lenses.get(i);if(l.physical())extra++;
            if(current!=null&&l.id.equals(current.id))checked=i;
            names[i]=l.title+"\n"+(states.containsKey(l.id)?states.get(l.id):"未尝试")+(l.physical()?" · 经组合 #"+l.host:"");
        }
        new AlertDialog.Builder(this).setTitle("系统相机 "+(names.length-extra)+" · 附属物理镜头 "+extra)
            .setSingleChoiceItems(names,checked,(dialog,i)->{dialog.dismiss();current=lenses.get(i);modeId=Fusion.AUTO;zoom=goal=1;open();})
            .setNegativeButton("关闭",null).show();
    }
    void fail(String msg){hint.setText(msg);hint.setVisibility(View.VISIBLE);}
    void error(String msg){
        if(current!=null)states.put(current.id,msg);
        close();fail(msg+"\n点击重试，或选择其他镜头");
    }
    void endSession(){
        if(!starting||!sharedMic)voice.pause();
        stream++;shotId++;waiting=false;tap=null;
        framesInFlight=null;autoBracket=false;expected=1;
        if(control!=null)control.last=null;
        ui.removeCallbacks(clearTap);focusBox.setVisibility(View.INVISIBLE);
        if(extension!=null){extension.close();extension=null;}
        live=false;ui.removeCallbacks(tickZoom);
        if(session!=null){session.close();session=null;}
        if(reader!=null){reader.close();reader=null;}
        if(raw!=null){raw.close();raw=null;}
        if(finder!=null){finder.close();finder=null;preview=null;}
        if(finderWindow!=null){finderWindow.release();finderWindow=null;}
        if(preview!=null){preview.release();preview=null;}
        dimScene=false;
        if(processor!=null){processor.close();processor=null;}
        if(recorderInput!=null){recorderInput.release();recorderInput=null;}
        encoder=null;
    }
    void close(){
        if(director!=null)director.end(false);
        generation++;opening=false;starting=false;taking=false;torch=false;sharedMic=false;
        if(sharedSound!=null){voice.sound=null;sharedSound.close();sharedSound=null;}
        endSession();
        if(camera!=null){camera.close();camera=null;}
        releaseRecorder();
        if(clip!=null){clip.delete();clip=null;}
        paint();
    }

    void open(){
        if(!active||!ready||!allowed(CAM)||busy())return;
        close();fail("正在打开镜头…");attempt=0;
        final int ticket=generation;
        try{
            if(current==null){
                scan();
                for(Lens l:lenses)if(!l.physical()&&Integer.valueOf(1).equals(l.meta.get(CameraCharacteristics.LENS_FACING))){current=l;break;}
                if(current==null&&!lenses.isEmpty())current=lenses.get(0);
            }
            if(current==null){fail("未检测到相机，点击重试");return;}
            selector.setContentDescription(current.title+"，选择镜头");
            if(controlLens!=current||control==null){
                control=new PhotoControl(current.meta,!current.physical());controlLens=current;
            }
            info=current.meta;
            front=Integer.valueOf(0).equals(info.get(CameraCharacteristics.LENS_FACING));
            Integer a=info.get(CameraCharacteristics.SENSOR_ORIENTATION);sensorAngle=a==null?0:a;
            opening=true;
            manager.openCamera(current.host,new CameraDevice.StateCallback(){
                public void onOpened(CameraDevice device){
                    if(ticket!=generation){device.close();return;}
                    opening=false;camera=device;configure(false);
                }
                void lost(CameraDevice d){
                    if(ticket!=generation){d.close();return;}
                    if(recording)stop();else error("镜头忙或不可用");
                    d.close();
                }
                public void onDisconnected(CameraDevice d){lost(d);}
                public void onError(CameraDevice d,int e){lost(d);}
            },ui);
            ui.postDelayed(()->{if(generation==ticket&&opening)error("打开超时");},7000);
        }catch(Exception e){error("无法打开镜头");}
    }
    Size best(Size[] sizes,double ratio,int pixels) throws IOException{
        if(sizes==null||sizes.length==0)throw new IOException();
        Size pick=sizes[0];double min=Double.MAX_VALUE;
        for(Size s:sizes){
            double score=Math.abs(s.getWidth()/(double)s.getHeight()-ratio)*6+
                Math.abs(Math.log(s.getWidth()*(double)s.getHeight()/pixels));
            if(score<min){pick=s;min=score;}
        }
        return pick;
    }
    boolean supports(int mode){
        int[] modes=info.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
        if(modes!=null)for(int n:modes)if(n==mode)return true;
        return false;
    }
    int outputAngle(){return (sensorAngle+(front?-angle:angle)+360)%360;}
    Vendor extension;
    int selectedEffect=-1;
    int[] initialPreview;
    long meterStart;
    boolean keepPair;
    int strength;
    int[] samplePreview(){
        try{
            Bitmap bitmap=surface.getBitmap(AutoShot.WIDTH,AutoShot.HEIGHT);
            if(bitmap==null)return null;
            int[] rgb=new int[AutoShot.WIDTH*AutoShot.HEIGHT];
            try{bitmap.getPixels(rgb,0,AutoShot.WIDTH,0,0,AutoShot.WIDTH,AutoShot.HEIGHT);}
            finally{bitmap.recycle();}
            return rgb;
        }catch(RuntimeException e){return null;}
    }
    void aiPanel(){
        if(!live||busy()||movie)return;
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(24),dp(10),dp(24),dp(4));
        TextView title=label("",16);panel.addView(title);
        SeekBar slider=new SeekBar(this);slider.setMax(100);slider.setProgress(strength);
        title.setText("智能调色强度   "+strength+"%");
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int v,boolean user){title.setText("智能调色强度   "+v+"%");}
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){}
        });
        panel.addView(slider,-1,dp(54));
        Switch pair=new Switch(this);pair.setChecked(keepPair);pair.setText("同时保存对照原片");pair.setTextSize(16);
        panel.addView(pair,-1,dp(50));
        TextView hint=label("AI 自动根据明暗、运动和测光选择拍法，再在手机上计算颜色。强度 0 只做画质处理。\n\n对照原片保留相机 JPEG，不加滤镜或水印。与成片按同一编号保存，开启后会多占空间。长按左下角缩略图可对比最近一组。",14);
        hint.setTextColor(0xffbdbdbd);hint.setPadding(0,dp(8),0,dp(14));hint.setLineSpacing(dp(2),1.14f);
        panel.addView(hint);
        ScrollView scroll=new ScrollView(this);scroll.addView(panel);
        Runnable commit=()->{
            keepPair=pair.isChecked();strength=slider.getProgress();
            getPreferences(0).edit().putInt("neural",strength).putBoolean("pair",keepPair).apply();
        };
        new AlertDialog.Builder(this).setTitle("智能成像").setView(scroll)
            .setPositiveButton("启用自动",(d,i)->{commit.run();if(!busy()&&modeId!=Fusion.AUTO){modeId=Fusion.AUTO;open();}else paint();})
            .setNeutralButton("处理原厂照片",(d,i)->{
                commit.run();
                if(strength==0&&tastes.get().style(style)==0&&!tastes.get().active()&&stamp==0){say("请先设置调色强度或选择滤镜");return;}
                if(Build.VERSION.SDK_INT<29&&!allowed(DISK)){requestPermissions(new String[]{DISK},3);return;}
                Intent picker=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/jpeg");
                try{startActivityForResult(picker,181);}catch(ActivityNotFoundException e){say("找不到相册选择器");}
            })
            .setNegativeButton("取消",null).show();
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(tastes.manager.result(code,result,data))return;
        if(code!=181||result!=RESULT_OK||data==null||data.getData()==null)return;
        final Uri picked=data.getData();
        if(!"content".equals(picked.getScheme())){say("请选择相册中的 JPEG");return;}
        pending.incrementAndGet();
        say("处理所选照片，原文件保持不变");
        io.execute(()->{
            try(InputStream in=getContentResolver().openInputStream(picked);
                ByteArrayOutputStream out=new ByteArrayOutputStream()){
                if(in==null)throw new IOException();
                byte[] chunk=new byte[65536];int n;
                while((n=in.read(chunk))!=-1){
                    if(out.size()+n>28*1024*1024)throw new IOException();
                    out.write(chunk,0,n);
                }
                byte[] bytes=out.toByteArray();
                BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
                BitmapFactory.decodeByteArray(bytes,0,bytes.length,o);
                long max=Runtime.getRuntime().maxMemory()>=320L*1024*1024?26000000L:13000000L;
                if(!"image/jpeg".equals(o.outMimeType)||o.outWidth<2||o.outHeight<2||(long)o.outWidth*o.outHeight>max)
                    throw new IOException();
                ui.post(()->{
                    pending.decrementAndGet();
                    if(isDestroyed()||isFinishing())return;
                    ArrayList<byte[]> group=new ArrayList<>();group.add(bytes);
                    save(bytes,null,null,group,Fusion.EXTERNAL);
                });
            }catch(Exception|OutOfMemoryError e){
                pending.decrementAndGet();ui.post(()->say("请选常规分辨率的 JPEG 原图，建议 1200 万像素以内"));
            }
        });
    }
    int modeId=Fusion.AUTO;
    Size actualPhoto;

    MeteringRectangle[] tap;
    int shotId;
    boolean waiting;
    RawOutput raw;
    PhotoControl control;
    Lens controlLens;
    ArrayList<byte[]> framesInFlight;
    int expected=1;
    boolean autoBracket;
    String modeName(){
        if(movie||control==null)return "";
        if(extension!=null)return Vendor.name(modeId);
        if(modeId==Fusion.AUTO)return (control.custom()?"M  ":"")+(strength==0?"自动":"AI 自动");
        if(modeId==RawOutput.MODE)return "RAW + JPEG";
        if(RawOutput.neural(modeId))return modeId==RawOutput.AI?"RAW AI":"RAW AI · 3 帧";
        return (control.custom()?"M  ":"")+(modeId<-1?Fusion.name(modeId):"");
    }
    void selectQuality(int id){
        if(busy()||modeId==id)return;
        modeId=id;
        if(modeId>=0){control.reset();zoom=goal=1;}
        if(RawOutput.neural(modeId))say("固定 1× · 请等 RAW 显影进度结束后再退出");
        open();
    }
    void qualityMenu(){qualityMenu(null);}
    void qualityMenu(String requested){
        if(busy()||!live)return;
        if(movie){say("切回照片模式后可以调整照片画质");return;}
        ArrayList<Integer> ids=new ArrayList<>();
        ids.add(Fusion.AUTO);ids.add(-1);ids.add(Fusion.DETAIL);ids.add(Fusion.STACK);
        if(control.hdr())ids.add(Fusion.HDR);
        ids.add(Fusion.NIGHT);
        Size rawSize=current.physical()?null:RawOutput.size(info);
        String rawDescription="当前入口未开放 RAW。请尝试主后摄或默认镜头。";
        if(rawSize!=null){
            ids.add(RawOutput.MODE);
            long pixelsRaw=(long)rawSize.getWidth()*rawSize.getHeight();
            android.app.ActivityManager managerMemory=(android.app.ActivityManager)getSystemService(ACTIVITY_SERVICE);
            int heap=managerMemory.getMemoryClass();
            boolean canDevelop=SensorData.supported(info,rawSize)&&pixelsRaw<=(heap>=384?21000000:heap>=256?14000000:6500000);
            rawDescription="RAW "+rawSize.getWidth()+" × "+rawSize.getHeight();
            if(canDevelop){
                ids.add(RawOutput.AI);
                boolean stack=pixelsRaw<=14000000&&heap>=256&&!managerMemory.isLowRamDevice();
                if(stack)ids.add(RawOutput.STACK);
                rawDescription+="\nPMRID 在本机处理，固定 1×，保留 DNG、对照 JPEG 和成片。"+(stack?"建议先试单帧。":"当前内存或分辨率仅启用单帧。");
            }else rawDescription+="\n当前排列、校准信息或内存条件仅支持导出 DNG。";
        }
        final String rawNote=rawDescription;
        if(Build.VERSION.SDK_INT>=31&&!current.physical()){
            try{ids.addAll(Vendor.supported(manager,current.host));}catch(Exception|LinkageError ignored){}
        }
        String[] names=new String[ids.size()];
        names[0]="自动增强 · 场景选帧与 AI 调色";
        names[1]="标准 · Camera2 原生 JPEG";
        for(int n=2;n<ids.size();n++){
            int id=ids.get(n);
            names[n]=id==RawOutput.AI?"RAW AI 降噪 · 单帧":id==RawOutput.STACK?"RAW AI 降噪 · 3 帧":id==RawOutput.MODE?"RAW + JPEG · 另存 DNG":id>=0?"厂商"+Vendor.name(id):Fusion.name(id)+" · "+Fusion.count(id)+" 帧";
        }
        String pixels=actualPhoto==null?"":actualPhoto.getWidth()+" × "+actualPhoto.getHeight();
        if(requested!=null){
            int index=VoiceSettings.qualityIndex(names,requested);
            if(index<0){say("当前镜头不支持"+requested+"，画质保持不变");return;}
            if(modeId==ids.get(index)){say("当前画质 · "+requested);return;}
            selectQuality(ids.get(index));return;
        }
        new AlertDialog.Builder(this).setTitle("照片画质  "+pixels).setSingleChoiceItems(names,ids.indexOf(modeId),(d,i)->{
            d.dismiss();selectQuality(ids.get(i));
        }).setPositiveButton("手动控制",(d,i)->control.show(this))
        .setNeutralButton("镜头能力",(d,i)->new AlertDialog.Builder(this).setTitle("当前配置")
            .setMessage(Look.model()+"\n"+current.title+"\nJPEG  "+pixels+"\n"+control.summary()+"\n"+rawNote+(modeId==RawOutput.MODE?"\n另存未加滤镜和水印的 DNG 原片":"")+
            "\n\n自动增强会在本机运行 AI 调色。标准原色关闭水印时直接保存相机 JPEG。细节增强、多帧降噪、HDR 和手持夜景在本机处理，拍摄时请保持稳定。厂商模式使用系统扩展。")
            .setPositiveButton("知道了",null).show()).setNegativeButton("AI 设置",(d,i)->aiPanel()).show();
    }
    void standard(){
        modeId=-1;taking=false;waiting=false;
        say("该厂商模式不可用，已恢复标准模式");open();
    }
    Size photoSize(Size[] sizes)throws IOException{
        if(sizes==null||sizes.length==0)throw new IOException();
        if(modeId<-1&&!RawOutput.active(modeId)){
            // Bound native and Java peak memory on small devices, including active voice models.
            android.app.ActivityManager am=(android.app.ActivityManager)getSystemService(ACTIVITY_SERVICE);
            int heap=am.getMemoryClass();
            long budget=am.isLowRamDevice()||heap<=128?3200000L:heap<=192?6500000L:heap<=256?9200000L:12600000L;
            ArrayList<Size> candidates=new ArrayList<>();
            for(Size size:sizes)if(size.getWidth()*(long)size.getHeight()<=budget)candidates.add(size);
            if(!candidates.isEmpty())return best(candidates.toArray(new Size[0]),4./3,(int)budget);
            modeId=-1;say("没有适合本地处理的照片尺寸，已切回标准");
        }
        // Prefer the native 4:3 stream. Lower preview size independently on retry.
        Size largest=null;
        for(Size s:sizes){
            if(Math.abs(s.getWidth()/(double)s.getHeight()-4.0/3)>.035)continue;
            if(largest==null||s.getWidth()>largest.getWidth())largest=s;
        }
        Size nativeSize=sizes[0];
        for(Size s:sizes)if(s.getWidth()*(long)s.getHeight()>nativeSize.getWidth()*(long)nativeSize.getHeight())nativeSize=s;
        if(largest==null||largest.getWidth()*(long)largest.getHeight()<.8*nativeSize.getWidth()*nativeSize.getHeight())largest=nativeSize;
        if(attempt>=2&&largest.getWidth()*(long)largest.getHeight()>13500000){
            Size fallback=best(sizes,4.0/3,12500000);
            if(fallback.getWidth()*(long)fallback.getHeight()>=8000000)return fallback;
        }
        return largest;
    }
    boolean hasSession(){return session!=null||extension!=null&&extension.ready();}
    final Runnable clearTap=()->{
        tap=null;focusBox.setVisibility(View.INVISIBLE);
        if(live&&session!=null&&!busy())try{repeat();}catch(Exception ignored){}
    };
    void focusAt(float px,float py){
        if(!live||busy()||sensorRect==null)return;
        if(extension!=null){say("厂商模式使用自动对焦");return;}
        if(!movie&&control.fixed()){say("正在使用手动对焦，请先恢复自动");return;}
        float sx=px/surface.getWidth(),sy=py/surface.getHeight();
        if(front)sx=1-sx;
        float x=sx,y=sy;
        if(rotation==90){x=sy;y=1-sx;}else if(rotation==270){x=1-sy;y=sx;}
        else if(rotation==180){x=1-sx;y=1-sy;}
        Rect visible=new Rect(sensorRect);
        if(!ratioMode&&zoom>1)visible.inset((int)(visible.width()*(1-1/zoom)/2),(int)(visible.height()*(1-1/zoom)/2));
        float aspect=rotation%180==0?surface.getWidth()/(float)surface.getHeight():surface.getHeight()/(float)surface.getWidth();
        if(aspect>visible.width()/(float)visible.height())visible.inset(0,(int)((visible.height()-visible.width()/aspect)/2));
        else visible.inset((int)((visible.width()-visible.height()*aspect)/2),0);
        int side=Math.max(1,Math.min(visible.width(),visible.height())/7);
        int left=visible.left+Math.round((visible.width()-side)*x),top=visible.top+Math.round((visible.height()-side)*y);
        tap=new MeteringRectangle[]{new MeteringRectangle(left,top,side,side,950)};
        focusBox.setX(Math.min(frame.getWidth()-dp(68),Math.max(0,surface.getX()+px-dp(34))));
        focusBox.setY(Math.min(frame.getHeight()-dp(68),Math.max(0,surface.getY()+py-dp(34))));
        focusBox.setVisibility(View.VISIBLE);focusBox.setAlpha(1);
        focusBox.animate().alpha(0).setDuration(800).setStartDelay(850).start();
        try{
            repeat();
            if(supports(CaptureRequest.CONTROL_AF_MODE_AUTO)){
                CaptureRequest.Builder b=request(CameraDevice.TEMPLATE_PREVIEW,preview);
                b.set(CaptureRequest.CONTROL_AF_TRIGGER,CaptureRequest.CONTROL_AF_TRIGGER_START);
                session.capture(b.build(),null,ui);
            }
            ui.removeCallbacks(clearTap);ui.postDelayed(clearTap,3500);
        }catch(Exception e){clearTap.run();}
    }
    void prefer(CaptureRequest.Builder b,CameraCharacteristics.Key<int[]> list,CaptureRequest.Key<Integer> key,int value){
        try{
            int[] modes=info.get(list);
            if(modes!=null&&info.getAvailableCaptureRequestKeys().contains(key))
                for(int n:modes)if(n==value){b.set(key,value);return;}
        }catch(IllegalArgumentException ignored){}
    }
    void highQuality(CaptureRequest.Builder b){
        prefer(b,CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES,CaptureRequest.NOISE_REDUCTION_MODE,CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY);
        prefer(b,CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES,CaptureRequest.EDGE_MODE,CaptureRequest.EDGE_MODE_HIGH_QUALITY);
        prefer(b,CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES,CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE,CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY);
        prefer(b,CameraCharacteristics.HOT_PIXEL_AVAILABLE_HOT_PIXEL_MODES,CaptureRequest.HOT_PIXEL_MODE,CaptureRequest.HOT_PIXEL_MODE_HIGH_QUALITY);
        prefer(b,CameraCharacteristics.SHADING_AVAILABLE_MODES,CaptureRequest.SHADING_MODE,CaptureRequest.SHADING_MODE_HIGH_QUALITY);
    }
    CaptureRequest.Builder request(int template,Surface target)throws CameraAccessException{
        CaptureRequest.Builder b=camera.createCaptureRequest(template);
        b.addTarget(target);applyZoom(b);
        if(extension!=null)return b;
        int mode=movie?CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO:CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE;
        if(tap!=null){
            Integer af=info.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF),ae=info.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE);
            if(af!=null&&af>0)b.set(CaptureRequest.CONTROL_AF_REGIONS,tap);
            if(ae!=null&&ae>0)b.set(CaptureRequest.CONTROL_AE_REGIONS,tap);
            if(supports(CaptureRequest.CONTROL_AF_MODE_AUTO))mode=CaptureRequest.CONTROL_AF_MODE_AUTO;
        }
        if(!supports(mode)&&supports(CaptureRequest.CONTROL_AF_MODE_AUTO))mode=CaptureRequest.CONTROL_AF_MODE_AUTO;
        if(supports(mode))b.set(CaptureRequest.CONTROL_AF_MODE,mode);
        if(!movie){
            control.apply(b);
            if(director.applied&&director.controls())control.guided(b,director.plan);
        }
        if(torch)b.set(CaptureRequest.FLASH_MODE,CaptureRequest.FLASH_MODE_TORCH);
        return b;
    }
    final CameraCaptureSession.CaptureCallback meter=new CameraCaptureSession.CaptureCallback(){

        public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest r,TotalCaptureResult result){
            if(s!=session||movie)return;
            control.last=result;
            if(!taking&&editing==null){
                boolean dim=control.gain()>=(dimScene?850:1000);
                if(dim!=dimScene){
                    Taste before=liveRecipe();dimScene=dim;
                    if(before!=liveRecipe())looks();
                }
            }
            if(!waiting||modeId==Fusion.AUTO&&SystemClock.elapsedRealtime()-meterStart<72)return;
            Integer af=result.get(CaptureResult.CONTROL_AF_STATE),ae=result.get(CaptureResult.CONTROL_AE_STATE);
            boolean moving=af!=null&&(af==CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN||af==CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN);
            boolean searching=ae!=null&&(ae==CaptureResult.CONTROL_AE_STATE_SEARCHING||ae==CaptureResult.CONTROL_AE_STATE_PRECAPTURE);
            if(!moving&&!searching)shoot(shotId,true);
        }
    };
    void repeat()throws CameraAccessException{
        CaptureRequest.Builder b=request(encoder==null?CameraDevice.TEMPLATE_PREVIEW:CameraDevice.TEMPLATE_RECORD,preview);
        if(encoder!=null)b.addTarget(encoder);
        if(extension!=null)extension.repeat(b.build(),ui::post);else session.setRepeatingRequest(b.build(),meter,ui);
    }
    void retry(boolean filming){
        if(recording){stop();return;}
        if(finder!=null&&!live&&attempt>=1)basicPreview=true;
        if(attempt++<2){
            endSession();releaseRecorder();if(clip!=null){clip.delete();clip=null;}
            configure(filming);
        }else if(filming){
            starting=false;open();say("此配置无法录像，请尝试原色、关闭水印或切换镜头");
        }else if(!movie&&(modeId<-1||control.custom())){
            modeId=-1;control.reset();open();say("该镜头不支持此设置，已恢复标准模式");
        }else error("镜头不支持当前模式");
    }
    void configure(boolean filming){
        endSession();final int serial=stream;
        try{
            StreamConfigurationMap map=info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if(map==null)throw new IOException();
            int desired=attempt==0?2073600:attempt==1?921600:307200;
            if(!movie&&modeId>=0&&Build.VERSION.SDK_INT>=31&&!current.physical()){
                try{extension=new Vendor(manager,current.host,modeId);}catch(Exception|LinkageError e){standard();return;}
            }
            zoomSetup();
            Size pic=movie?null:photoSize(extension==null?map.getOutputSizes(ImageFormat.JPEG):extension.jpeg);
            actualPhoto=pic;
            Size videoSize=filming?best(map.getOutputSizes(MediaRecorder.class),attempt<2?16.0/9:4.0/3,desired):null;
            Size match=movie?videoSize:pic;
            Size prev=best(extension==null?map.getOutputSizes(SurfaceTexture.class):extension.preview,match==null?16.0/9:match.getWidth()/(double)match.getHeight(),desired);
            SurfaceTexture texture=surface.getSurfaceTexture();
            texture.setDefaultBufferSize(prev.getWidth(),prev.getHeight());
            int display=getWindowManager().getDefaultDisplay().getRotation()*90;
            rotation=(sensorAngle+(front?display:-display)+360)%360;
            double ratio=rotation%180==0?prev.getWidth()/(double)prev.getHeight():prev.getHeight()/(double)prev.getWidth();
            viewport=ratio;displayAngle=display;fitPreview();
            connectFinder(texture,prev,serial,filming);
            List<Surface> targets=new ArrayList<>();targets.add(preview);
            if(!movie){
                reader=ImageReader.newInstance(pic.getWidth(),pic.getHeight(),ImageFormat.JPEG,2);
                reader.setOnImageAvailableListener(r->{if(serial==stream)photoArrived(r);},ui);
                targets.add(reader.getSurface());
                if(RawOutput.active(modeId)){
                    raw=new RawOutput(this,RawOutput.size(info));
                    targets.add(raw.reader.getSurface());
                }
            }
            if(filming){prepare(videoSize);targets.add(encoder);}
            if(extension!=null){
                Vendor currentVendor=extension;
                Runnable failure=()->{if(serial==stream)standard();};
                currentVendor.open(camera,preview,reader.getSurface(),ui::post,()->{
                    if(serial!=stream){currentVendor.close();return;}
                    try{repeat();}catch(Exception e){standard();}
                },failure);
                ui.postDelayed(()->{if(serial==stream&&!live)standard();},7500);
                return;
            }
            CameraCaptureSession.StateCallback callback=new CameraCaptureSession.StateCallback(){
                public void onConfigured(CameraCaptureSession s){
                    if(serial!=stream){s.close();return;}
                    session=s;
                    try{
                        repeat();
                        if(filming){
                            startVideoStream();
                        }
                    }catch(Exception e){retry(filming);}
                }
                public void onConfigureFailed(CameraCaptureSession s){s.close();if(serial==stream)retry(filming);}

            };
            if(current.physical()&&Build.VERSION.SDK_INT>=28){
                List<OutputConfiguration> configs=new ArrayList<>();
                for(Surface target:targets){
                    OutputConfiguration config=new OutputConfiguration(target);
                    config.setPhysicalCameraId(current.id);configs.add(config);
                }
                camera.createCaptureSession(new SessionConfiguration(SessionConfiguration.SESSION_REGULAR,configs,ui::post,callback));
            }else camera.createCaptureSession(targets,callback,ui);
            ui.postDelayed(()->{if(serial==stream&&!live&&!recording)retry(filming);},5000);
        }catch(Exception e){if(extension!=null)standard();else retry(filming);}
    }
    MovieSound sharedSound;
    boolean sharedMic;
    int requestedPhoto=-1;
    long lastPhotoCommand=-2500;
    void voiceAction(String phrase){
        if(assistant!=null&&assistant.camera.pending)return;
        if("小光助手".equals(phrase)){
            if(active&&hasWindowFocus()&&voiceEnabled&&!busy()&&live)assistant.open(true);
            return;
        }
        if(!active||!hasWindowFocus()||!voiceEnabled||starting||taking)return;
        switch(VoiceAction.forState(phrase,recording)){
            case STOP:
                if(SystemClock.elapsedRealtime()-start>=800)stop();
                else{int ticket=stream;ui.postDelayed(()->{if(ticket==stream&&recording)stop();},850);}
                return;
            case START:
                if(!live||!hasSession())return;
                if(Build.VERSION.SDK_INT<29&&!allowed(DISK)){requestPermissions(new String[]{DISK},3);return;}
                movie=true;paint();capture();return;
            case PHOTO:
                if(!live||SystemClock.elapsedRealtime()-lastPhotoCommand<1750)return;
                lastPhotoCommand=SystemClock.elapsedRealtime();
                if(movie){
                    mode(false);requestedPhoto=generation;
                }else capture();
                return;
            default:return;
        }
    }
    void beginMovie(){
        director.end(false);
        starting=true;attempt=0;sharedMic=voiceEnabled&&voice.audioRate()>0;
        paint();
        if(sharedMic){configure(true);return;}
        voice.pause();
        final int ticket=generation;
        voice.afterMicReleased(()->{
            if(active&&starting&&generation==ticket)configure(true);
        });
    }
    void startVideoStream()throws Exception{
        MovieSound next=null;
        if(sharedMic){
            if(voice.audioRate()==0)throw new IOException("Microphone no longer available");
            if(!mute)next=new MovieSound(getCacheDir(),voice.audioRate());
        }
        try{recorder.start();}catch(Exception e){if(next!=null)next.close();throw e;}
        if(next!=null){next.begin();sharedSound=next;voice.sound=next;}
        recording=true;starting=false;start=SystemClock.elapsedRealtime();
        surface.setKeepScreenOn(true);paint();clock.run();
    }
    void capture(){
        if(recording){if(SystemClock.elapsedRealtime()-start>=800)stop();else say("请至少录制 1 秒");return;}
        if(busy()||!live||!hasSession())return;
        if(Build.VERSION.SDK_INT<29&&!allowed(DISK)){requestPermissions(new String[]{DISK},3);return;}
        if(movie){
            if(!mute&&!allowed(MIC)){requestPermissions(new String[]{MIC},2);return;}
            if(voiceEnabled&&!voice.failed&&allowed(MIC)&&voice.audioRate()==0){
                voice.resume();say("麦克风准备中，请稍后再试");return;
            }
            beginMovie();return;
        }
        if(rawProgress!=null||pending.get()>=(modeId<-1?1:2)){say("正在处理上一张照片，请稍等");return;}
        if(director.reviewing||director.running&&(!director.guiding()||director.orientation!=angle))director.end(true);
        if(director.applied&&Math.abs(goal-zoom)>.01f){say("正在调整倍率，请稍后拍照");return;}
        taking=true;submitted=false;ui.removeCallbacks(tickZoom);goal=zoom;paint();
        shotTime=Look.time();shotAngle=outputAngle();
        shotRecipe=liveRecipe();shotFilter=shotRecipe.style(style);
        selectedEffect=modeId;
        initialPreview=modeId==Fusion.AUTO?samplePreview():null;
        meterStart=SystemClock.elapsedRealtime();
        final int token=++shotId;
        ui.postDelayed(()->{
            if(token==shotId&&taking){
                interruptedShot("拍摄超时");
            }
        },extension!=null?30000:modeId<-1?18000:8500);
        waiting=true;
        if(extension!=null){shoot(token,true);return;}
        if(!control.fixed()&&tap==null&&!supports(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)&&supports(CaptureRequest.CONTROL_AF_MODE_AUTO)){
            try{
                CaptureRequest.Builder b=request(CameraDevice.TEMPLATE_PREVIEW,preview);
                b.set(CaptureRequest.CONTROL_AF_TRIGGER,CaptureRequest.CONTROL_AF_TRIGGER_START);
                waiting=false;
                session.capture(b.build(),new CameraCaptureSession.CaptureCallback(){
                    public void onCaptureCompleted(CameraCaptureSession session,CaptureRequest r,TotalCaptureResult v){
                        if(shotId==token&&taking)waiting=true;
                    }
                },ui);
            }catch(Exception ignored){waiting=true;}
        }
        ui.postDelayed(()->{if(token==shotId&&taking&&!submitted)shoot(token,true);},850);
    }
    boolean submitted;
    void shotFailed(int token,boolean enhanced){
        if(token!=shotId||!taking)return;
        if(extension!=null){standard();return;}
        if(enhanced){shoot(token,false);return;}
        taking=false;director.end(true);paint();say("此镜头拍照失败");
    }
    // Only touch capture state on the camera UI handler. Never use acquireLatestImage for bursts.
    void photoArrived(ImageReader source){
        byte[] jpeg;
        try(Image image=source.acquireNextImage()){
            if(image==null||!taking||!submitted)return;
            java.nio.ByteBuffer buf=image.getPlanes()[0].getBuffer();
            jpeg=new byte[buf.remaining()];buf.get(jpeg);
        }catch(Exception|OutOfMemoryError e){
            interruptedShot("照片读取失败");return;
        }
        if(raw!=null){raw.jpeg(jpeg);return;}
        if(framesInFlight==null){save(jpeg,null,null);finishShot();return;}
        framesInFlight.add(jpeg);
        if(framesInFlight.size()>=expected){
            boolean resume=true;
            if(autoBracket)try{repeat();}catch(Exception e){resume=false;}
            save(framesInFlight.get(0),null,null,framesInFlight,selectedEffect);
            finishShot();if(!resume)open();
        }else{
            paint();
            if(autoBracket)settle(shotId,framesInFlight.size());
        }
    }
    void finishShot(){
        framesInFlight=null;expected=1;autoBracket=false;taking=false;waiting=false;director.finish();paint();
    }
    void interruptedShot(String reason){
        if(raw!=null){raw.failed();return;}
        boolean kept=framesInFlight!=null&&!framesInFlight.isEmpty();
        if(kept)save(framesInFlight.get(0),null,null);
        finishShot();
        if(extension!=null){standard();return;}
        open();say(kept?reason+"，保留首帧":reason);
    }
    CaptureRequest.Builder still(boolean quality)throws CameraAccessException{
        CaptureRequest.Builder b=request(CameraDevice.TEMPLATE_STILL_CAPTURE,reader.getSurface());
        b.set(CaptureRequest.JPEG_ORIENTATION,shotAngle);
        b.set(CaptureRequest.JPEG_QUALITY,(byte)100);
        if(quality&&extension==null)highQuality(b);
        return b;
    }
    // For AE-only devices, wait for the requested compensation to reach the preview
    // before scheduling the corresponding still. Fusion also checks actual brightness.
    void settle(int token,int index){
        try{
            int target=control.offset(index);
            CaptureRequest.Builder b=request(CameraDevice.TEMPLATE_PREVIEW,preview);
            b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,target);
            session.setRepeatingRequest(b.build(),new CameraCaptureSession.CaptureCallback(){
                int seen;boolean fired;
                public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest r,TotalCaptureResult result){
                    if(fired||s!=session||token!=shotId||!taking||framesInFlight==null||framesInFlight.size()!=index)return;
                    Integer actual=result.get(CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION);
                    Integer ae=result.get(CaptureResult.CONTROL_AE_STATE);
                    if(++seen<4||seen<14&&(actual!=null&&actual!=target||ae!=null&&ae==CaptureResult.CONTROL_AE_STATE_SEARCHING))return;
                    fired=true;
                    try{
                        CaptureRequest.Builder photo=still(false);
                        control.frame(photo,Fusion.HDR,index,true);
                        session.capture(photo.build(),failure(token,false),ui);
                    }catch(Exception e){interruptedShot("包围曝光失败");}
                }
            },ui);
        }catch(Exception e){interruptedShot("不支持自动包围曝光");}
    }
    CameraCaptureSession.CaptureCallback failure(int token,boolean enhanced){
        return new CameraCaptureSession.CaptureCallback(){
            public void onCaptureFailed(CameraCaptureSession s,CaptureRequest r,CaptureFailure f){
                if(s!=session||token!=shotId||!taking)return;
                if(framesInFlight!=null)interruptedShot("连拍中断");
                else shotFailed(token,enhanced);
            }
        };
    }
    void shoot(int token,boolean enhanced){
        if(!taking||token!=shotId)return;
        submitted=true;waiting=false;
        try{
            if(raw!=null){raw.start(token,still(false));return;}
            if(modeId<-1&&enhanced){
                if(modeId==Fusion.AUTO){
                    selectedEffect=AutoShot.choose(initialPreview,samplePreview(),control.gain(),control.nanos(),control.bracket(),control.manualExposure());
                    if(director.useHDR()&&control.nanos()<45000000L&&(control.bracket()||control.compensation()))
                        selectedEffect=Fusion.HDR;
                    initialPreview=null;
                }
                expected=Fusion.count(selectedEffect);
                autoBracket=selectedEffect==Fusion.HDR&&!control.bracket();
                if(autoBracket&&!control.compensation())throw new IllegalStateException("No metering");
                framesInFlight=new ArrayList<>(expected);
                ArrayList<CaptureRequest> requests=new ArrayList<>();
                for(int index=0;index<(autoBracket?1:expected);index++){
                    CaptureRequest.Builder b=still(expected==1);
                    if(expected>1)control.frame(b,selectedEffect,index,autoBracket);
                    requests.add(b.build());
                }
                session.captureBurst(requests,failure(token,false),ui);
                paint();return;
            }
            CaptureRequest.Builder b=still(enhanced);
            if(extension!=null){
                extension.capture(b.build(),ui::post,()->shotFailed(token,false));return;
            }
            session.capture(b.build(),failure(token,enhanced),ui);
        }catch(Exception e){
            if(raw!=null){raw.failed();return;}
            if(framesInFlight!=null||modeId<-1){
                framesInFlight=null;autoBracket=false;expected=1;
                if(enhanced)say("连拍不可用，改拍单张");
            }
            shotFailed(token,enhanced);
        }
    }
    void prepare(Size size)throws Exception{
        clip=File.createTempFile("clip",".mp4",getCacheDir());
        recorder=new MediaRecorder();
        if(!mute&&!sharedMic)recorder.setAudioSource(MediaRecorder.AudioSource.CAMCORDER);
        recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        recorder.setVideoSize(size.getWidth(),size.getHeight());
        recorder.setVideoFrameRate(30);
        recorder.setVideoEncodingBitRate(Math.max(3000000,size.getWidth()*size.getHeight()*9));
        recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
        if(!mute&&!sharedMic){recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);recorder.setAudioEncodingBitRate(128000);}
        recordAngle=outputAngle();recorder.setOrientationHint(recordAngle);recorder.setOutputFile(clip.getAbsolutePath());
        recorder.setOnErrorListener((r,a,b)->{if(r==recorder&&recording)stop();});
        recorder.setOnInfoListener((r,a,b)->{if(r==recorder&&recording&&(a==800||a==801))stop();});
        recorder.prepare();recorderInput=recorder.getSurface();encoder=recorderInput;
        Taste clipTaste=tastes.forVideo();
        if(clipTaste.style(style)!=0||clipTaste.active()||stamp!=0){
            int token=stream;
            processor=new MovieLook(recorderInput,size.getWidth(),size.getHeight(),clipTaste.style(style),stamp,recordAngle,clipTaste,
                ()->ui.post(()->{if(stream==token&&recording){stop();say("视频处理异常，已停止录像");}}));
            encoder=processor.surface();
        }
    }
    void releaseRecorder(){
        if(recorder!=null){try{recorder.release();}catch(Exception ignored){}recorder=null;}
    }
    final Runnable clock=new Runnable(){
        public void run(){
            if(!recording)return;
            long s=(SystemClock.elapsedRealtime()-start)/1000;
            status.setText(String.format(Locale.ROOT,"● %02d:%02d",s/60,s%60));
            ui.postDelayed(this,250);
        }
    };
    void stop(){
        MovieSound sound=sharedSound;sharedSound=null;voice.sound=null;
        if(sound!=null)sound.finish();
        recording=false;ui.removeCallbacks(clock);surface.setKeepScreenOn(false);
        try{session.stopRepeating();}catch(Exception ignored){}
        if(processor!=null)processor.close();
        File done=clip;clip=null;boolean ok=false;
        try{recorder.stop();ok=done.length()>0;}catch(Exception ignored){}
        releaseRecorder();
        if(ok)save(null,done,sound);else{if(sound!=null)sound.close();done.delete();say("视频过短或录制中断，未能保存");}
        close();open();
    }
    void save(byte[] jpeg,File videoFile,MovieSound sound){
        save(jpeg,videoFile,sound,null,-1);
    }
    void save(byte[] jpeg,File videoFile,MovieSound sound,ArrayList<byte[]> burst,int effect){
        save(jpeg,videoFile,sound,burst,effect,System.currentTimeMillis());
    }
    void save(byte[] jpeg,File videoFile,MovieSound sound,ArrayList<byte[]> burst,int effect,long fileId){
        save(jpeg,videoFile,sound,burst,effect,fileId,null);
    }
    void save(byte[] jpeg,File videoFile,MovieSound sound,ArrayList<byte[]> burst,int effect,long fileId,RawOutput.Job job){
        final int angleOfVideo=recordAngle;
        boolean external=effect==Fusion.EXTERNAL;
        boolean original=effect==101||effect==102;

        final Taste recipe=original||videoFile!=null?Taste.initial(0):external?tastes.get():shotRecipe;
        final int filter=original||videoFile!=null?0:external?recipe.style(style):shotFilter,rotationAtShot=external?0:shotAngle;
        final int marked=original?0:stamp;
        final String when=external?"":shotTime,photoModel=external?null:Look.model();
        final float ai=(external||job!=null||modeId==Fusion.AUTO)?strength*.01f:0;
        final boolean compare=job!=null||external||keepPair&&!original&&videoFile==null&&(burst!=null||recipe.active()||filter!=0);
        if(compare&&!external&&job==null)save(jpeg,null,null,null,101,fileId);
        final Director.Review guided=original||external||videoFile!=null?null:director.take(recipe);
        if(!original&&videoFile==null)tastes.consumed(guided!=null&&director.applied?tastes.get():recipe);
        if(videoFile==null)pending.incrementAndGet();
        io.execute(()->{
            boolean film=videoFile!=null;
            String notice="已保存到相册";
            String type=film?"video/mp4":"image/jpeg";
            String filename=(film?"VID_":original?"BASE_":job!=null?"RAW_AI_":"IMG_")+fileId+(film?".mp4":".jpg");
            ContentResolver cr=getContentResolver();
            Uri dest=null;File legacy=null,processed=null;
            try{
                Uri collection=film?MediaStore.Video.Media.EXTERNAL_CONTENT_URI:MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
                if(Build.VERSION.SDK_INT>=29){
                    ContentValues meta=new ContentValues();
                    meta.put("_display_name",filename);meta.put("mime_type",type);
                    meta.put("relative_path","DCIM/LightCam");meta.put("is_pending",1);
                    dest=cr.insert(collection,meta);
                    if(dest==null)throw new IOException();
                }else{
                    File folder=new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),"LightCam");
                    if(!folder.isDirectory()&&!folder.mkdirs())throw new IOException();
                    legacy=new File(folder,filename);
                }
                File media=videoFile;
                if(film&&sound!=null){
                    try{
                        processed=File.createTempFile("movie",".mp4",getCacheDir());
                        sound.combine(videoFile,processed,angleOfVideo);
                        media=processed;
                    }catch(Exception|OutOfMemoryError e){
                        android.util.Log.e("LightCam","Audio mux failed",e);
                        ui.post(()->say("收音合成失败，已改为保存无声视频"));
                    }
                }
                if(!film&&(filter!=0||marked!=0||burst!=null||recipe.active()||job!=null)){
                    byte[] metadata=jpeg;
                    Fusion merged=null;
                    try{
                        if(job!=null){
                            merged=job.process();
                            if(ai>0)try{merged.learn(name->getAssets().open(name),filter,ai);}
                                catch(Exception|LinkageError|OutOfMemoryError optional){android.util.Log.w("LightCam","RAW colour fallback",optional);}
                            notice="PMRID · "+job.used+" 帧"+(job.estimated?" · 估算噪声":" · 传感器噪声参数")+
                                (job.dng?"":" · DNG 保存失败");
                        }else if(burst!=null){
                            try{
                                merged=Fusion.process(burst,effect);
                                String mode=merged.used==1&&burst.size()>1?"合成未通过 · 保留单帧":Fusion.name(effect)+" · "+merged.used+" 帧";
                                if(ai>0){
                                    try{
                                        merged.learn(name->getAssets().open(name),filter,ai);
                                        mode="AI 调色 · "+(external?"已另存":mode);
                                    }catch(Exception|LinkageError|OutOfMemoryError fail){
                                        android.util.Log.w("LightCam","Scene inference failed",fail);
                                        mode="AI 未运行 · "+(external?"仅使用已选滤镜和水印":mode);
                                    }
                                }else if(external)mode="已另存照片";
                                if(merged.index!=0)metadata=burst.get(merged.index);
                                if(merged.used==1&&burst.size()>1&&merged.scene==null){merged.close();merged=null;}
                                notice=mode;
                            }catch(Exception|LinkageError|OutOfMemoryError e){
                                android.util.Log.w("LightCam","Local imaging unavailable",e);
                                notice="本地处理不可用，已保存基准照片";
                            }finally{burst.clear();}
                        }
                        if(merged!=null||filter!=0||marked!=0||recipe.active()){
                            processed=File.createTempFile("style",".jpg",getCacheDir());
                            Look.jpeg(metadata,filter,marked,rotationAtShot,when,processed,photoModel,merged,recipe);
                            media=processed;
                        }
                    }catch(Exception|LinkageError|OutOfMemoryError failure){
                        if(job!=null)throw new IOException("RAW rendering failed",failure);
                        android.util.Log.w("LightCam","Photo effect failed",failure);
                        // Retry on the base JPEG if the merged frame exhausted memory.
                        if(merged!=null){merged.close();merged=null;}
                        if(filter!=0||recipe.active()){
                            try{
                                if(processed==null)processed=File.createTempFile("style",".jpg",getCacheDir());
                                Look.jpeg(jpeg,filter,marked,rotationAtShot,when,processed,photoModel,null,recipe);
                                media=processed;notice="已在基准照片上应用滤镜";
                            }catch(Exception|LinkageError|OutOfMemoryError second){
                                android.util.Log.w("LightCam","Base filter failed",second);
                                notice="滤镜处理失败，仅保存未调色原片";
                            }
                        }else notice="处理失败，已保存相机原始 JPEG";
                    }finally{if(merged!=null)merged.close();}
                }
                if(external&&media==null)throw new IOException("No rendered photo");
                try(OutputStream out=legacy!=null?new FileOutputStream(legacy):cr.openOutputStream(dest)){
                    if(out==null)throw new IOException();
                    if(media==null)out.write(jpeg);
                    else try(InputStream in=new FileInputStream(media)){
                        byte[] buf=new byte[131072];int n;
                        while((n=in.read(buf))!=-1)out.write(buf,0,n);
                    }
                }
                Comparison resultPair=null;
                if(compare&&processed!=null&&media!=null){
                    try{resultPair=Comparison.prepare(jpeg,processed,rotationAtShot);}
                    catch(Exception|OutOfMemoryError e){android.util.Log.w("LightCam","Comparison preview unavailable",e);}
                }
                final Comparison pair=resultPair;
                final String resultMessage=(filter>0&&media!=null?Look.NAMES[filter]+" · ":"")+(recipe.active()?Taste.NAMES[recipe.topic]+" · ":"")+notice+(pair==null?"":" · 长按缩略图对比");
                if(legacy!=null)MediaScannerConnection.scanFile(this,new String[]{legacy.getPath()},new String[]{type},(path,uri)->{if(!original||effect==102)saved(uri,type,resultMessage,pair);});
                else{
                    ContentValues ready=new ContentValues();ready.put("is_pending",0);
                    if(cr.update(dest,ready,null,null)<1)throw new IOException();
                    if(!original||effect==102)saved(dest,type,resultMessage,pair);
                }
                if(!original&&!film){
                    boolean applied=media!=null;
                    Taste actual=applied?recipe.withFilter(filter):Taste.initial(0).withFilter(0);
                    ui.post(()->tastes.last=actual);
                    director.saved(guided,media,jpeg,rotationAtShot,actual);
                }
            }catch(Exception|OutOfMemoryError e){
                director.failed(guided);
                if(dest!=null)try{cr.delete(dest,null,null);}catch(Exception ignored){}
                if(legacy!=null)legacy.delete();
                if(job!=null)android.util.Log.w("LightCam","RAW output failed",e);
                ui.post(()->say(job!=null?(job.dng?"RAW 显影失败，请查看 DNG 和相机原片":"RAW 处理失败，请查看相机 JPEG"):external?"未能处理所选照片，原图已保留":filter>0?"滤镜输出失败，请检查存储空间和内存":original?"对照原片保存失败":"保存失败，请检查存储空间和权限"));
            }finally{if(job!=null)job.close();if(sound!=null)sound.close();if(film)videoFile.delete();else pending.decrementAndGet();if(processed!=null)processed.delete();}
        });
    }
    void saved(Uri uri,String type,String message,Comparison pair){
        ui.post(()->{last=uri;lastType=type;comparison=pair;say(message);});
        if(Build.VERSION.SDK_INT>=29&&uri!=null){
            try{
                Bitmap thumbnail=getContentResolver().loadThumbnail(uri,new Size(170,170),null);
                ui.post(()->{
                    if(!uri.equals(last)||isDestroyed())return;
                    recent.setPadding(0,0,0,0);recent.setScaleType(ImageView.ScaleType.CENTER_CROP);recent.setImageBitmap(thumbnail);
                });
            }catch(Exception ignored){}
        }
    }
}
