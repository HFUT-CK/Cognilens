package cn.cj.lightcam;
import android.app.Dialog;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.text.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;

final class Dialogue {
    final MainActivity h;
    final ApiSettings prefs;
    final ExecutorService web=Executors.newSingleThreadExecutor();
    final ArrayList<String> history=new ArrayList<>();
    final CameraActions camera;
    private Dialog dialog;
    private Dictation speaking;
    private ModelApi request;
    int version;
    boolean waitingPerm,processing;
    private EditText compose;
    private TextView talk,send,status,log;
    private ScrollView transcript;
    private static final int FG=0xfff5f5f7,DIM=0xffc0c0c7,DARK=0xff19191b,BOX=0xff2b2b2e,GOLD=MainActivity.GOLD;
    Dialogue(MainActivity owner){
        h=owner;prefs=new ApiSettings(h);camera=new CameraActions(h);
    }
    boolean visible(){return dialog!=null&&dialog.isShowing();}
    void pause(){
        camera.cancel();
        if(dialog!=null)dialog.dismiss();
        cleanup();
    }
    void destroy(){pause();web.shutdownNow();history.clear();}
    void cleanup(){
        version++;
        if(speaking!=null){speaking.cancel=true;speaking=null;}
        if(request!=null){request.cancel();request=null;}
        processing=false;waitingPerm=false;
    }
    int dp(int x){return h.dp(x);}
    LinearLayout column(){
        LinearLayout v=new LinearLayout(h);v.setOrientation(LinearLayout.VERTICAL);return v;
    }
    LinearLayout row(LinearLayout root,int height){
        LinearLayout v=new LinearLayout(h);v.setGravity(Gravity.CENTER_VERTICAL);root.addView(v,-1,dp(height));return v;
    }
    TextView text(String s,int size,int color){
        TextView t=new TextView(h);t.setText(s);t.setTextColor(color);t.setTextSize(size);
        t.setLineSpacing(dp(2),1);return t;
    }
    TextView button(String s,boolean main){
        TextView t=text(s,14,main?Color.BLACK:FG);t.setGravity(Gravity.CENTER);
        t.setBackground(h.pill(main?GOLD:BOX,22));t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    void slot(LinearLayout row,View v){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(44),1);
        p.setMargins(dp(3),0,dp(3),0);row.addView(v,p);
    }
    TextView label(LinearLayout root,String s){
        TextView t=text(s,13,DIM);t.setPadding(dp(3),dp(11),0,dp(6));root.addView(t,-1,-2);return t;
    }
    EditText input(LinearLayout root,String title,String value,boolean password){
        label(root,title);
        EditText e=new EditText(h);e.setTextSize(14);e.setTextColor(FG);e.setHintTextColor(0xffaaaaae);
        e.setBackground(h.pill(BOX,13));e.setPadding(dp(12),dp(8),dp(12),dp(8));e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS|
            (password?InputType.TYPE_TEXT_VARIATION_PASSWORD:InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD));
        e.setSaveEnabled(false);e.setText(value);
        if(Build.VERSION.SDK_INT>=26)e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        root.addView(e,-1,dp(45));return e;
    }
    Dialog sheet(LinearLayout content,boolean secure){
        Dialog d=new Dialog(h);d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView wrap=new ScrollView(h);
        content.setPadding(dp(16),dp(18),dp(16),dp(18));content.setBackground(h.pill(DARK,24));
        wrap.addView(content);d.setContentView(wrap);
        Window win=d.getWindow();
        win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        if(secure)win.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        win.setGravity(Gravity.BOTTOM);
        win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        d.setOnDismissListener(x->{if(dialog==d){cleanup();dialog=null;}});
        dialog=d;d.show();
        win.setLayout(Math.min(h.getResources().getDisplayMetrics().widthPixels,dp(550)),-2);
        return d;
    }
    void dismiss(){
        if(dialog!=null){Dialog old=dialog;dialog=null;cleanup();old.dismiss();}
    }
    void settings(){
        if(h.busy()||!h.active)return;
        dismiss();camera.cancel();h.director.end(true);h.showTools(false);
        LinearLayout root=column();
        root.addView(text("模型 API",21,FG));
        CheckBox use=new CheckBox(h);use.setText("启用在线模型对话");use.setTextColor(FG);use.setChecked(prefs.enabled());
        root.addView(use,-1,dp(47));
        root.addView(text("默认使用 DeepSeek。支持兼容 Chat Completions 的 HTTPS 接口。关闭后仍可本机转写和执行常用指令。",13,DIM));
        EditText url=input(root,"服务地址",prefs.endpoint(),false);
        EditText model=input(root,"模型名称",prefs.model(),false);
        EditText key=input(root,"API Key", "",true);
        key.setHint(prefs.p.contains("box")?"密钥已加密保存，留空可继续使用":"请粘贴自己的密钥");
        CheckBox auto=new CheckBox(h);auto.setChecked(prefs.automatic());
        auto.setText("语音转写完成后自动发送并执行");auto.setTextColor(FG);root.addView(auto,-1,dp(50));
        root.addView(text("普通对话发送文字、最近四轮对话和相机设置。构图单独确认后才发送缩略图和风格参数。使用支持图像的模型，如 deepseek-flash。不会发送视频或录音。调用可能收费。",12,DIM));
        TextView note=label(root,"密钥仅保存在本机，修改地址须重新输入。");
        LinearLayout line=row(root,54);TextView test=button("测试连接",false),save=button("保存",true);
        slot(line,test);slot(line,save);
        TextView clear=text("清除模型设置及密钥",13,0xffff948b);clear.setGravity(Gravity.CENTER);
        root.addView(clear,-1,dp(42));
        sheet(root,true);
        clear.setOnClickListener(v->{
            new android.app.AlertDialog.Builder(h).setTitle("清除本机模型配置？")
                .setMessage("将删除本机保存的密钥和对话记录，恢复离线模式。")
                .setPositiveButton("清除",(d,i)->{prefs.clear();history.clear();dismiss();h.say("已恢复离线模式");})
                .setNegativeButton("取消",null).show();
        });
        test.setOnClickListener(v->{
            if(processing)return;
            try{
                ModelApi.Config c=prefs.resolve(url.getText().toString(),model.getText().toString(),key.getText().toString());
                note.setText("正在检查连接和指令格式…");test.setEnabled(false);
                call(c,"连接测试。请只返回 JSON 对象 {\"reply\":\"连接成功\"}，不要执行动作。","测试",
                    new ArrayList<>(),(p,err)->{test.setEnabled(true);note.setText(err==null?"连接成功，指令格式有效。点保存后生效。":err);});
            }catch(IOException e){note.setText(e.getMessage());}
        });
        save.setOnClickListener(v->{
            try{
                prefs.save(use.isChecked(),auto.isChecked(),url.getText().toString(),model.getText().toString(),key.getText().toString());
                history.clear();key.setText("");dismiss();
                h.say(prefs.enabled()?"模型已启用，点「对话」开始":"当前为离线模式");
            }catch(IOException e){note.setText(e.getMessage());}
        });
    }
    interface Result{void receive(Commands plan,String error);}
    void call(ModelApi.Config c,String message,String state,List<String> recent,Result cb){
        ModelApi api=new ModelApi();request=api;processing=true;int ticket=version;
        web.execute(()->{
            Commands plan=null;String info=null;
            try{plan=api.ask(c,state,recent,message);}catch(IOException e){info=e.getMessage();}
            final Commands result=plan;final String error=info;
            h.ui.post(()->{
                if(version!=ticket||!visible()||request!=api)return;
                request=null;processing=false;cb.receive(result,error);
            });
        });
    }
    void open(boolean immediatelyListen){
        if(!h.active||h.starting||h.taking||visible())return;
        camera.cancel();h.showTools(false);
        if(!h.recording)h.voice.pause();
        LinearLayout root=column();
        LinearLayout header=row(root,44);
        h.add(header,text("相机对话",20,FG));
        TextView erase=text("清空",13,DIM);erase.setGravity(Gravity.CENTER);header.addView(erase,dp(55),-1);
        TextView config=text("模型 API",14,GOLD);config.setGravity(Gravity.CENTER);
        header.addView(config,dp(82),-1);config.setOnClickListener(v->{if(h.recording)h.say("请先结束录像");else settings();});
        root.addView(text(prefs.enabled()?"在线 · "+prefs.model():"离线 · 常用相机指令",13,GOLD));
        transcript=new ScrollView(h);log=text("",15,FG);log.setPadding(dp(4),dp(12),dp(4),dp(12));
        transcript.addView(log);root.addView(transcript,-1,dp(132));
        render();
        status=label(root,h.recording?"录像中可输入「停止录像」或调整倍率":prefs.automatic()?
            "说完自动发送并执行，点外部可退出":"说完可以校对文字，点发送后执行");
        compose=new EditText(h);compose.setTextSize(16);compose.setTextColor(FG);compose.setHint("比如：以后拍人像，暖一点，肤色自然");
        compose.setHintTextColor(0xffa0a0a5);compose.setBackground(h.pill(BOX,14));compose.setPadding(dp(12),dp(10),dp(12),dp(10));
        compose.setSingleLine(true);compose.setSaveEnabled(false);compose.setImeOptions(EditorInfo.IME_ACTION_SEND);
        compose.setFilters(new InputFilter[]{new InputFilter.LengthFilter(400)});root.addView(compose,-1,dp(49));
        LinearLayout line=row(root,62);talk=button("说话",false);send=button("发送",true);slot(line,talk);slot(line,send);
        send.setOnClickListener(v->submit());
        compose.setOnEditorActionListener((v,i,e)->{if(i==EditorInfo.IME_ACTION_SEND){submit();return true;}return false;});
        talk.setEnabled(!h.recording);talk.setAlpha(h.recording?.45f:1);
        talk.setOnClickListener(v->{if(speaking!=null)speaking.finish=true;else listen();});
        erase.setOnClickListener(v->{if(!processing){history.clear();compose.setText("");render();}});
        sheet(root,false);
        if(immediatelyListen&&!h.recording)listen();
    }
    void render(){
        StringBuilder out=new StringBuilder();
        for(int i=0;i<history.size();i++){
            if(i>0)out.append("\n\n");
            out.append(i%2==0?"你  ·  ":"小光  ·  ").append(history.get(i));
        }
        if(out.length()==0)out.append("试试「切到后置，放大到两倍」\n「换成哈苏水印，三秒后拍照」\n「打开补光灯」");
        log.setText(out);
        transcript.post(()->transcript.fullScroll(View.FOCUS_DOWN));
    }
    void listen(){
        if(speaking!=null||processing||h.recording||!visible()||!h.active)return;
        if(!h.allowed(MainActivity.MIC)){
            waitingPerm=true;h.requestPermissions(new String[]{MainActivity.MIC},16);return;
        }
        Dictation take=new Dictation();speaking=take;
        talk.setText("说完了");send.setEnabled(false);compose.setEnabled(false);status.setText("准备麦克风…");
        h.voice.dictate(take,new Dictation.Listener(){
            public void state(String message){h.ui.post(()->{if(speaking==take)status.setText(message);});}
            public void done(String words,String err){
                h.ui.post(()->{
                    if(speaking!=take||!visible()||!h.active)return;
                    speaking=null;talk.setText("说话");send.setEnabled(true);compose.setEnabled(true);
                    if(!err.isEmpty()){status.setText(err);return;}
                    compose.setText(words);compose.setSelection(compose.length());status.setText("请检查文字后发送");
                    if(prefs.automatic()&&dialog.getWindow().getDecorView().hasWindowFocus())submit();
                });
            }
        });
    }
    void permitted(){
        if(!waitingPerm||!visible())return;
        if(!h.active)return;
        waitingPerm=false;
        if(h.allowed(MainActivity.MIC))listen();
        else status.setText("麦克风未授权，可以继续用文字对话");
    }
    void submit(){
        if(processing||speaking!=null||!h.active||!visible())return;
        final String msg=compose.getText().toString().trim();
        if(msg.isEmpty()){status.setText("请先输入或说出需求");return;}
        if(msg.matches("(?is).*(?:sk-[a-z0-9_-]{12,}|bearer\\s+\\S{12,}).*")){
            status.setText("请在模型 API 设置里填写密钥，不要发到对话中");return;
        }
        String command=Commands.tidy(msg).replaceAll("[，,。！!\\s]","");
        if(Director.handles(command)){
            dismiss();h.director.voice(command,msg);return;
        }
        if(command.matches("查看已存风格|风格管理|我的风格库|查看风格库|查看已保存的风格")){
            if(h.busy()){status.setText("拍摄结束后可以查看");return;}
            dismiss();h.tastes.manager.show();return;
        }
        if(command.matches("查看历史版本|恢复历史版本|恢复上一个版本")){
            if(h.busy()){status.setText("拍摄结束后可以查看");return;}
            dismiss();h.tastes.manager.history();return;
        }
        if(command.matches("取消临时调整|恢复已存风格|恢复已保存的风格|回到已存设置|恢复原本设置|恢复默认设置|恢复原来的设置|恢复默认风格|关闭个性化|记住|记住当前风格|以后都这样|以后就这样")){
            handle(msg,Commands.local(command,h.zoom,h.recording));return;
        }
        if(command.equals("我的风格")||command.equals("当前风格")){
            Commands show=new Commands();show.reply=h.liveRecipe().describe()+" · "+Look.NAMES[h.liveRecipe().style(h.style)];
            handle(msg,show);return;
        }
        if(command.equals("当前设置")||command.equals("当前状态")){
            handle(msg,VoiceSettings.note(camera.state()));return;
        }
        VoiceSettings spoken=new VoiceSettings(msg);
        String quality=spoken.quality();
        if(quality!=null||command.matches("打开画质设置|照片画质|画质设置|打开照片画质")){
            if(h.busy()||h.movie||!h.live){status.setText("请在照片取景就绪后调整画质");return;}
            dismiss();h.qualityMenu(quality);return;
        }
        if(!Commands.caution(command)&&spoken.text.matches(".*(?:画质|hdr|raw|多帧降噪|手持夜景|细节增强|自动增强).*")){
            status.setText("请单独说画质选项，如「切换到标准画质」或「打开画质设置」。未更改设置。");return;
        }
        Commands direct=spoken.direct(h.zoom,h.recording);
        if(direct!=null){handle(msg,direct);return;}
        if(!prefs.enabled()){
            handle(msg,Commands.local(msg,h.zoom,h.recording));return;
        }
        try{
            ModelApi.Config cfg=prefs.current();
            if(cfg.key.length()>=8&&msg.contains(cfg.key)){status.setText("消息包含密钥，请删掉后再试");return;}
            status.setText("正在等待模型，关闭对话可取消…");compose.setEnabled(false);send.setEnabled(false);talk.setEnabled(false);
            int start=h.generation;
            call(cfg,msg,camera.state(),new ArrayList<>(history),(p,error)->{
                compose.setEnabled(true);send.setEnabled(true);talk.setEnabled(!h.recording);
                if(error!=null){status.setText(error);return;}
                if(start!=h.generation||!h.active||!dialog.getWindow().getDecorView().hasWindowFocus()){
                    status.setText("相机状态已变化，未执行操作");return;
                }
                if(Commands.caution(msg)){
                    if(p.hasWork()){status.setText("可能是提问或否定句，未执行操作。请直接说明所需设置。");return;}
                    handle(msg,p);return;
                }
                handle(msg,spoken.reconcile(p,h.zoom,h.recording));
            });
        }catch(IOException e){status.setText(e.getMessage());}
    }
    void handle(String msg,Commands p){
        history.add(msg);
        history.add(p.reply.isEmpty()?"收到，准备调整相机。":p.reply);
        while(history.size()>8){history.remove(0);history.remove(0);}
        compose.setText("");render();
        if(!p.hasWork()){status.setText("可以继续对话");return;}
        if(h.director.applied&&(p.filter>=0||p.taste!=null||p.zoom>0||p.lens>=0||p.mode>=0))
            h.director.end(true);
        dismiss();camera.start(p);
    }
}
