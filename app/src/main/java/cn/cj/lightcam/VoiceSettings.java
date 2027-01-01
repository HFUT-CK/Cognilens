package cn.cj.lightcam;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Resolve explicit controls before free-form dialogue. Never infer a filter from a border. */
final class VoiceSettings {
    static final String[] BORDERS={"关闭","徕卡白边","哈苏白边","电影黑边","画廊参数条"};
    private static final String BRAND="(?:哈苏|徕卡|电影|画廊)";
    private static final String OFF="(?:关闭|关掉|关了|关|去掉|取消|移除|清除)";
    private static final String LINK="(?:切换到|切换成|切到|换成|换为|改成|改为|设置成|设置为|设为|调成|换到|切换|选择|使用|采用|打开|开启|用|选|加上|加|开)";
    private static final String EDGE="(?:徕卡(?:经典|生动)?白边|哈苏(?:自然)?白边|电影黑边|画廊参数条)";
    private static final String NAMED="(?:"+EDGE+"|"+BRAND+"(?:经典|生动|自然|风格|款式|样式)?)";
    private static final String TARGET="(?:照片|相机|图片|成片)?(?:的)?水印(?:样式|风格|类型)?";
    private static final Pattern BORDER=Pattern.compile(
        OFF+"(?:"+NAMED+"的?)?"+TARGET+"|"+TARGET+"(?:给我)?"+OFF+
        "|"+TARGET+"(?:给我)?"+LINK+"?的?"+NAMED+"的?(?:水印)?"+
        "|"+NAMED+"的?"+TARGET+"|"+EDGE);
    private static final Pattern FILTER=Pattern.compile(
        OFF+"滤镜|滤镜"+OFF+"|滤镜"+LINK+"?(?:徕卡生动|徕卡经典|哈苏自然|哈苏|徕卡|电影|胶片|柔光|黑白|原色)"+
        "|(?:徕卡生动|徕卡经典|哈苏自然|生动|哈苏|徕卡|电影|电影胶片|胶片|人像|柔光人像|柔光|银盐黑白|黑白|原色)的?滤镜"+
        "|原色|电影胶片|胶片|柔光人像|柔光|银盐黑白|黑白|徕卡生动|哈苏自然|徕卡经典");
    final String text,remaining;
    int border=-1,filter=-1;
    boolean conflict;
    VoiceSettings(String input){
        String words=Commands.tidy(input).toLowerCase(Locale.ROOT).replaceAll("[，,。！!、\\s]","");
        // Only reorder a trailing switch when it ends the utterance.
        text=words.replaceFirst("("+NAMED+"的?水印)("+OFF+")$","$2$1")
            .replaceFirst("水印从"+BRAND+"(?:换成|改成|切换到)("+BRAND+")","水印换成$1");
        Matcher m=BORDER.matcher(text);
        StringBuffer rest=new StringBuffer();
        while(m.find()){
            String s=m.group();
            int next=s.matches(".*"+OFF+".*")?0:s.contains("徕卡")?1:s.contains("哈苏")?2:s.contains("电影")?3:4;
            if(border>=0&&border!=next)conflict=true;
            border=next;
            m.appendReplacement(rest," ");
        }
        m.appendTail(rest);
        remaining=rest.toString();
        m=FILTER.matcher(remaining);
        while(m.find()){
            String s=m.group();
            int next=s.contains("原色")||s.matches(".*"+OFF+".*")?0:
                s.contains("生动")?3:s.contains("徕卡")?1:s.contains("哈苏")?2:
                s.contains("胶片")||s.contains("电影")?4:s.contains("人像")||s.contains("柔光")?5:6;
            if(filter>=0&&filter!=next)conflict=true;
            filter=next;
        }
        if(border>=0&&(remaining.contains("哈苏")||remaining.contains("徕卡"))&&filter<0)conflict=true;
    }
    static Commands note(String message){
        Commands p=new Commands();p.reply=message;return p;
    }
    // Match the full utterance. Leave conversational requests to the model.
    Commands direct(float zoom,boolean recording){
        if(Commands.caution(text))return null;
        if(conflict||text.matches(".*(?:或者|还是|二选一).*")&&(border>=0||filter>=0))
            return note("请一次指定一种水印或滤镜。");
        if(text.matches(".*(?:水印|白边).*")&&border<0&&!text.matches(".*(?:介绍|推荐|哪些|什么|哪种|查看|当前).*"))
            return note("请指定水印，例如「用哈苏水印」「水印换成徕卡」或「关闭水印」。");
        String rest=FILTER.matcher(remaining).replaceAll(" ").replaceAll(" +","").replaceAll(
            "请帮我|请给我|帮我|给我|麻烦|请|把|将|然后|并且|再|并|和|同时|我要|一下|吧|"+LINK,"");
        if((border>=0||filter>=0)&&rest.matches("(?:[零一二三四五六七八九十两0-9]+秒后?)?(?:拍照|拍一张|拍张照片|拍张照|拍照片|拍视频|录视频|开始录像|开始录制)?"))
            return Commands.local(text,zoom,recording);
        if(text.matches("(?:请|请帮我|帮我|给我)?(?:切换到|切到|切换|换到|换成|打开|开启|关闭|关掉|放大到|缩小到|调到)?(?:前置|后置|前置摄像头|后置摄像头|前置镜头|后置镜头|照片模式|拍照模式|视频模式|录像模式|补光灯?|闪光灯?|手电筒|录像收音|收音|[零一二三四五六七八九两半0-9.点]+(?:倍|x|×)|(?:[零一二三四五六七八九十两0-9]+秒后?)?(?:拍照|拍一张|拍张照片|拍张照|拍照片|拍视频|录视频|开始录像|开始录制|停止录像|停止录制|结束录像|结束录制|停止拍视频|结束拍视频|停止拍摄视频))")){
            Commands p=Commands.local(text,zoom,recording);
            if(p.hasWork()||text.contains("秒"))return p;
        }
        return null;
    }

    // A recognized setting in a compound request overrides a contradictory model field.
    Commands reconcile(Commands model,float zoom,boolean recording){
        if(Commands.caution(text))return note("可能是提问或否定句，未执行操作。");
        if(border>=0||filter>=0){
            Commands local=Commands.local(text,zoom,recording);
            if(!local.hasWork())return local;
            if(!text.contains("滤镜")&&filter<0)model.filter=-1;
            if(border<0&&!text.contains("水印"))model.watermark=-1;
            if(!text.matches(".*(拍|录像|录制|录视频|快门|录影).*")){
                model.action="";model.delay=0;
            }
            if(local.shoots()){
                model.action=local.action;model.delay=local.delay;
                model.mode=local.mode;
            }
            if(model.action.equals("stop"))return note("请单独说停止录像。");
            if(local.watermark>=0)model.watermark=local.watermark;
            if(local.filter>=0)model.filter=local.filter;
        }
        model.personalize(text);
        return model;
    }

    // The returned title must also exist in the active lens's manual quality menu.
    String quality(){
        if(Commands.caution(text))return null;
        String q=text.replaceFirst("^(?:请帮我|请|帮我|给我)?(?:把|将)?(?:照片画质|画质|照片质量)?"+LINK+"?(?:照片画质|画质)?","")
            .replaceFirst("(?:模式|画质)$","").replace("三帧","3帧").replace("一帧","单帧");
        if(q.equals("夜景")&&(text.contains("画质")||text.contains("模式")))q="手持夜景";
        if(q.equals("自动")&&text.contains("画质"))q="自动增强";
        switch(q){
            case "标准":case "自动增强":case "细节增强":case "多帧降噪":case "手持夜景":case "厂商夜景":case "厂商自动增强":return q;
            case "hdr":return "HDR";
            case "厂商hdr":return "厂商HDR";
            case "raw":case "raw+jpeg":case "raw加jpeg":return "RAW + JPEG";
            case "rawai":case "rawai降噪":case "rawai降噪单帧":case "单帧rawai降噪":return "RAW AI 降噪 · 单帧";
            case "rawai降噪3帧":case "3帧rawai降噪":return "RAW AI 降噪 · 3 帧";
            default:return null;
        }
    }
    static int qualityIndex(String[] titles,String request){
        if(request!=null)for(int i=0;i<titles.length;i++)
            if(titles[i].equals(request)||titles[i].startsWith(request+" · "))return i;
        return -1;
    }
}
