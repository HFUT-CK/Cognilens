package cn.cj.lightcam;
import java.util.*;
import java.util.regex.*;
import org.json.*;

/** Only the fields below can change the foreground camera. Missing means unchanged. */
final class Commands {
    static final String SYSTEM="你是听光语 Tingluyo 的中文对话助手。只输出一个 JSON 对象，字段均可选。reply 是简短回答或说明，"+
        "lens 只能为 front/back，mode 为 photo/video，zoom 是当前可用范围内的绝对倍率，"+
        "filter 为 original/leica/hasselblad/leica_vivid（徕卡生动）/cinema（电影胶片、胶片）/portrait（柔光人像、柔光）/mono（黑白），watermark 为 off/leica/hasselblad/cinema/gallery，torch 为布尔补光开关，"+
        "sound 为布尔录像收音开关，action 为 photo/start/stop，delay 是拍照或开始录像前等待的整数秒数 0 到 10。"+
        "需要调色或个人风格时附加 taste 对象，subject 选 daily/portrait/landscape/food/night/street/pet，可省略。"+
        "其余键为针对当前风格的整数增量 -50 到 50，light 亮度、warmth 冷暖、saturation 饱和、contrast 对比、shadows 阴影、skin 肤色保护、highlights 高光。"+
        "例如‘拍人像要暖一点，肤色自然’给出 {\"taste\":{\"subject\":\"portrait\",\"warmth\":16,\"skin\":25}}。不要自行添加快门。"+
        "水印与滤镜相互独立，哈苏或徕卡水印只填 watermark，不填 filter 或 taste。不得输出 quality、hdr、raw 等字段，不得虚构更改画质。只给本轮明确要求改变的字段，缺省请省略，不要写 null。问答、否定、假设或意图不清时只回答，不要操作。涉及拍摄、录像时必须有明确指令。"+
        "切到视频模式不表示开始录像。拍照与开始录像时不必给 mode。录像中只能调整 zoom 或停止录像。不要根据历史重复快门操作。"+
        "你无法看到照片或取景画面，不能修改权限、密钥，不能上传、删除、分享或执行外部操作。不要假称拍摄已经成功。"+
        "例子：换到后置用两倍加哈苏水印，三秒后拍照，输出 {\"reply\":\"已收到拍摄要求\",\"lens\":\"back\",\"zoom\":2,\"watermark\":\"hasselblad\",\"delay\":3,\"action\":\"photo\"}。";
    int lens=-1,mode=-1,filter=-1,watermark=-1,torch=-1,sound=-1,delay=0;
    float zoom=-1;
    Taste.Edit taste;
    String reply="",action="";
    private static int choice(JSONObject j,String key,String... options)throws Exception{
        if(!j.has(key))return -1;
        Object v=j.get(key);
        for(int i=0;i<options.length;i++)if(options[i].equals(v))return i;
        throw new Exception(key);
    }
    private static int flag(JSONObject j,String key)throws Exception{
        if(!j.has(key))return -1;
        if(!(j.get(key) instanceof Boolean))throw new Exception(key);
        return j.getBoolean(key)?1:0;
    }
    private static double number(JSONObject j,String k,double lo,double hi)throws Exception{
        if(!(j.get(k) instanceof Number))throw new Exception(k);
        double n=j.getDouble(k);
        if(!(n>=lo&&n<=hi))throw new Exception(k);
        return n;
    }
    static Commands parse(String raw)throws Exception{
        String body=raw.trim().replaceFirst("^```(?:json)?\\s*","").replaceFirst("```$","").trim();
        if(!body.startsWith("{")||!body.endsWith("}"))throw new Exception("JSON");
        JSONTokener tok=new JSONTokener(body);
        JSONObject j=new JSONObject(tok);
        if(tok.nextClean()!=0||j.length()==0)throw new Exception("JSON");
        List<String> keys=Arrays.asList("lens","mode","filter","watermark","zoom","torch","sound","action","delay","reply","taste");
        for(Iterator<?> it=j.keys();it.hasNext();)if(!keys.contains(it.next()))throw new Exception("unknown");
        Commands p=new Commands();
        p.lens=choice(j,"lens","back","front");p.mode=choice(j,"mode","photo","video");
        p.filter=choice(j,"filter","original","leica","hasselblad","leica_vivid","cinema","portrait","mono");
        p.watermark=choice(j,"watermark","off","leica","hasselblad","cinema","gallery");
        if(j.has("taste")){
            JSONObject obj=j.getJSONObject("taste");Taste.Edit edit=new Taste.Edit();
            edit.topic=choice(obj,"subject","daily","portrait","landscape","food","night","street","pet");
            for(Iterator<?> it=obj.keys();it.hasNext();){
                String key=(String)it.next();if(key.equals("subject"))continue;
                int pos=Arrays.asList(Taste.KEYS).indexOf(key);
                if(pos<0)throw new Exception("unknown preference");
                double amount=number(obj,key,-50,50);
                if((int)amount!=amount)throw new Exception("preference level");
                edit.delta[pos]=(int)amount;
            }
            if(!edit.has())throw new Exception("empty preference");
            p.taste=edit;
        }
        p.torch=flag(j,"torch");p.sound=flag(j,"sound");
        if(j.has("zoom"))p.zoom=(float)number(j,"zoom",.1,1000);
        if(j.has("delay")){double d=number(j,"delay",0,10);if(d!=(int)d)throw new Exception("delay");p.delay=(int)d;}
        if(choice(j,"action","photo","start","stop")>=0)p.action=j.getString("action");
        if(p.delay>0&&(!p.shoots()))throw new Exception("delay");
        if(j.has("reply")){
            if(!(j.get("reply") instanceof String))throw new Exception("reply");
            p.reply=j.getString("reply").trim();
            if(p.reply.length()>500)p.reply=p.reply.substring(0,500);
        }
        if(p.action.equals("start")&&p.mode==0||p.action.equals("photo")&&p.mode==1||
            p.action.equals("stop")&&p.settings())throw new Exception("conflict");
        if(!p.hasWork()&&p.reply.isEmpty())throw new Exception("empty");
        return p;
    }
    boolean shoots(){return action.equals("start")||action.equals("photo");}
    boolean settings(){return taste!=null||lens>=0||mode>=0||filter>=0||watermark>=0||torch>=0||sound>=0||zoom>0;}
    boolean hasWork(){return settings()||!action.isEmpty();}
    static String tidy(String in){
        return in.replace("分析花面","分析画面").replace("场景怎么派","场景怎么拍")
            .replaceAll("(?<=帮我)勾图","构图").replace("重新勾图","重新构图").replace("退出勾图","退出构图")
            .replace("派然想帮我构图","拍人像帮我构图").replace("派人想帮我构图","拍人像帮我构图")
            .replace("构图难一点","构图暖一点").replaceAll("水银(?=(?:改|换|切|设|调|用|选|打开|关闭|关掉))","水印")
            .replaceAll("标准(?:化枝|画纸|画制|化质|画质)","标准画质")
            .replaceAll("(?<=画质)设制","设置").replaceAll("(?i)hasselblad","哈苏").replaceAll("(?i)leica","徕卡")
            .replace("哈苏的水印","哈苏水印").replace("哈酥","哈苏").replace("哈素","哈苏").replace("哈苏水银","哈苏水印")
            .replace("徕卡水银","徕卡水印").replace("莱卡水银","徕卡水印").replace("莱咔","徕卡").replace("徕咔","徕卡").replace("来咔","徕卡")
            .replace("水应","水印").replace("水硬","水印").replace("不要太艳","低饱和").replace("不要太黄","冷一点").replace("不要太暗","提亮").replace("不要太亮","暗一点").replace("前知摄像","前置摄像").replace("前支摄像","前置摄像").replace("后置摄象","后置摄像")
            .replace("两杯","两倍").replace("哈苏水阴","哈苏水印").replace("水映","水印").replace("水阴","水印").replace("水鹰","水印").replace("水音","水印").replace("弯雕水印","关掉水印")
            .replace("莱卡","徕卡").replace("来卡","徕卡").replace("关雕","关掉").replace("开启录象","开启录像")
            .replace("是频模式","视频模式").replace("方大到","放大到").replace("方大刀","放大到").trim();
    }
    void personalize(String input){
        if(caution(input)||action.equals("stop"))return;
        VoiceSettings controls=new VoiceSettings(input);
        if(controls.conflict)return;
        if(controls.border>=0){
            watermark=controls.border;
            if(controls.filter<0&&!controls.remaining.contains("滤镜"))filter=-1;
        }
        if(controls.filter>=0)filter=controls.filter;
        String msg=controls.remaining.trim();
        Taste.Edit local=Taste.parse(msg.replace("柔光人像","柔光").replace("人像滤镜","柔光"));
        if(local!=null&&(local.reset||local.revert)){taste=local;return;}
        if(controls.border>=0&&controls.filter<0&&local!=null&&local.copy&&!local.previous&&local.topic<0&&
            !msg.contains("风格")&&!msg.contains("滤镜")){
            local.copy=false;local.save=false;
            if(!local.has())local=null;
        }
        if(taste==null)taste=local;
        else if(local!=null){
            taste.copy=local.copy;taste.previous=local.previous;
            if(taste.topic<0)taste.topic=local.topic;
            for(int i=0;i<Taste.LABEL.length;i++)if(taste.delta[i]==0)taste.delta[i]=local.delta[i];
        }
        if(taste==null&&filter>=0)taste=new Taste.Edit();
        if(taste!=null){
            taste.once=Taste.has(msg,"这次","这一张","这张","这回","仅这一次","仅一次","下张","下一张","临时","只拍一次");
            taste.save=!taste.once&&Taste.has(msg,"记住","以后","每次","一直用","我喜欢","我偏爱","保存风格","存为","设为默认","喜欢上一张","喜欢刚才");
        }
    }
    static boolean caution(String input){
        String s=tidy(input).replaceAll("\\s","").replaceAll("取消(?:哈苏|徕卡|电影|画廊)的?水印","关闭水印").replace("取消临时调整","恢复已存风格").replace("取消水印","关闭水印").replace("取消滤镜","关闭滤镜").replaceAll("\\s","").toLowerCase(Locale.ROOT);
        return s.matches(".*(不要|先别|别用|别加|别换|别把|别改|别关|别切|别动|不加|不换|别设置|别打|别调|别停|先别|别给|暂不|暂时不|不使用|不切换|不设置|不开启|不允许|不打开|不关闭|先不|保持不变|不改变|不要动|能否|可不可以|可以不可以|有没有|会不会|哪种|有什么|告诉我|介绍一下|能不能|例如|比如|别记住|不记住|不保存|别保存|无需记住|别拍|别录|别开|不拍|不录|不想|不需要|取消|算了|不执行|不用|如何|怎么|为什么|如果|是不是|什么是|是否|吗[？?。！!]?$|[？?]|don't|do not|never).*");
    }
    static Commands local(String text,float current,boolean filming){
        Commands p=new Commands();
        VoiceSettings explicit=new VoiceSettings(text);
        String s=explicit.text;
        if(explicit.conflict)return VoiceSettings.note("请一次指定一种水印或滤镜。");
        if(caution(s)){p.reply="没有执行操作。可以直接说「切到后置，放大到两倍」。";return p;}
        if(s.matches(".*(?:停止|结束)(?:拍摄视频|拍视频|录视频|视频录制|录影|拍摄).*")||s.contains("停止拍摄视频")||s.contains("停止视频")||s.contains("停止录像")||s.contains("停止录制")||s.contains("结束录像")||s.contains("结束录制")){
            p.action="stop";return p;
        }
        if(s.contains("前置")||s.contains("前摄")||s.contains("自拍"))p.lens=1;
        else if(s.contains("后置")||s.contains("后摄"))p.lens=0;
        if(s.contains("视频模式")||s.contains("录像模式"))p.mode=1;
        else if(s.contains("拍照模式")||s.contains("照片模式"))p.mode=0;
        String digits="一二三四五六七八九";
        s=s.replace("零点","0点").replace("两倍","2倍").replace("半倍","0.5倍").replace("两秒","2秒").replace("十秒","10秒");
        for(int i=0;i<digits.length();i++)s=s.replace(digits.charAt(i),(char)('1'+i));
        s=s.replaceAll("([0-9])点([0-9])","$1.$2");
        Matcher zoom=Pattern.compile("([0-9]{1,3}(?:\\.[0-9]+)?)(倍|x|×)").matcher(s);
        if(zoom.find()){
            p.zoom=Float.parseFloat(zoom.group(1));
            if(zoom.start()>0&&Character.isDigit(s.charAt(zoom.start()-1))||p.zoom<.1f||p.zoom>1000)
                return VoiceSettings.note("请说有效的镜头倍率。");
        }
        else if(s.contains("近1点")||s.contains("再放大"))p.zoom=current+.5f;
        else if(s.contains("远1点")||s.contains("再缩小"))p.zoom=Math.max(.1f,current-.5f);
        p.watermark=explicit.border;
        p.filter=explicit.filter;
        if(s.matches(".*(关闭|关掉)(补光|闪光|手电).*"))p.torch=0;
        if(s.matches(".*(开启|打开)(补光|闪光|手电).*"))p.torch=1;
        if(s.contains("静音录像")||s.matches(".*(关闭|关掉)(录像|视频)?收音.*"))p.sound=0;
        if(s.matches(".*(开启|打开)(录像|视频)?收音.*")||s.contains("有声录像"))p.sound=1;
        if(!filming){
            if(s.matches(".*(拍视频|录视频|开始录像|开始录制|开始拍摄视频|开始录制视频|录制视频)$"))p.action="start";
            else if(s.matches(".*(拍照|拍一张|拍1张|拍张照片|拍张照|拍照片|再来1张|再拍1张)$"))p.action="photo";
        }
        Matcher delay=Pattern.compile("(\\d+)秒").matcher(s);
        if(delay.find()){
            String d=delay.group(1);
            if(d.length()>2||Integer.parseInt(d)>10||!p.shoots()){
                p=new Commands();p.reply="请说 1 到 10 秒后拍照或开始录像。";return p;
            }
            p.delay=Integer.parseInt(d);
        }
        p.personalize(text);
        if(!p.hasWork())p.reply="离线可说「打开补光灯」「切到前置」「放大到两倍」「三秒后拍照」。更自由的问答请设置模型 API。";
        return p;
    }
}
