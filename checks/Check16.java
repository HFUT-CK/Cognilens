package cn.cj.lightcam;
import java.io.*;
import java.util.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import org.json.*;

public class Check16 {
    static int count;
    static void ok(boolean test,String what){
        if(!test)throw new AssertionError(what);
        count++;
    }
    static String resolve(String brand,String model,String id)throws Exception{
        return Handset.resolve(new FileInputStream("app/src/main/assets/models.tsv"),brand,brand,model,id);
    }
    static void bad(String msg){
        boolean blocked=false;
        try{Commands.parse(msg);}catch(Exception e){blocked=true;}
        ok(blocked,"Rejected "+msg);
    }
    public static void main(String[] args)throws Exception{
        String one=resolve("OnePlus","PJF110","OP5CFBL1");
        String oppo=resolve("OPPO","PKT110","OP5DCBL1");
        System.out.println("PJF110 = "+one+" / PKT110 = "+oppo);
        ok("OnePlus Ace 3V".equals(one),"PJF110");
        ok("OPPO Find X8s".equals(oppo),"PKT110");
        ok("OnePlus Ace 3V".equals(resolve("ONEPLUS","pjf110","missing")),"brand match");
        ok("OnePlus 13".equals(resolve("OnePlus","PJZ110","OP5D0DL1")),"PJZ110");
        ok("OnePlus Ace 3V".equals(resolve("OnePlus","OnePlus PJF110","OP5CFBL1")),"brand prefix");
        ok("Samsung Galaxy S24 Ultra".equals(resolve("samsung","SM-S9280","e3q")),"Samsung");
        ok("Xiaomi 14 Ultra".equals(resolve("Xiaomi","24031PN0DC","aurora")),"Xiaomi");
        ok("iQOO 12 Pro".equals(resolve("vivo","V2329A","pd2329")),"vivo sub-brand");
        ok("OnePlus 12".equals(resolve("OnePlus","CPH2581","OP595DL1")),"OnePlus regional");
        ok("OnePlus".equals(resolve("OnePlus","PJF000","other")),"unknown code hidden");
        ok("OPPO".equals(resolve("OPPO","PJF110","different")),"do not guess across brands");
        ok("Samsung Galaxy S24".equals(Handset.fallback("samsung","Galaxy S24")),"retail label");
        String ambiguous="t123\toneplus\tdev1\tOnePlus A\nt123\toneplus\tdev2\tOnePlus B\n";
        ok(Handset.resolve(new ByteArrayInputStream(ambiguous.getBytes("UTF-8")),"oneplus","oneplus","T123","dev2").equals("OnePlus B"),"disambiguate");
        ok(Handset.resolve(new ByteArrayInputStream(ambiguous.getBytes("UTF-8")),"oneplus","oneplus","T123","dev3").equals("OnePlus"),"no ambiguous model");
        ok(Commands.local("切换徕卡生动",1,false).filter==3,"vivid look");
        ok(Commands.local("徕卡经典",1,false).filter==1,"classic look");
        ok(Commands.local("换成哈苏自然",1,false).filter==2,"natural look");
        ok(Commands.parse("{\"filter\":\"leica_vivid\"}").filter==3,"vivid via model");
        ok(Commands.local("换成电影胶片，加画廊参数条",1,false).filter==4,"film");
        ok(Commands.local("加画廊参数条",1,false).watermark==4,"gallery");
        ok(Commands.local("我要电影黑边",1,false).watermark==3,"cinema edge");
        ok(Commands.local("使用黑白滤镜",1,false).filter==6,"B&W");
        ok(Commands.local("切换到柔光人像",1,false).filter==5,"portrait");
        ok(Commands.parse("{\"filter\":\"mono\",\"watermark\":\"gallery\"}").filter==6,"mono via model");
        Commands look=Commands.local("我喜欢拍人像，暖一点，肤色自然，以后都这样",1,false);
        ok(look.taste!=null&&look.taste.topic==1&&look.taste.save&&!look.shoots(),"portrait memory");
        Taste saved=look.taste.make(Taste.initial(0),Taste.initial(1),null,-1);
        ok(saved.v[1]>8&&saved.v[5]>=66,"warmer protected skin");
        ok(Taste.decode(1,saved.encode()).encode().equals(saved.encode()),"profile round trip");
        look=Commands.local("这次阴影亮一点，颜色淡一点，拍一张",1,false);
        ok(look.taste.once&&!look.taste.save&&look.taste.delta[4]>0&&look.taste.delta[2]<0&&look.shoots(),"temporary shadow edits with shutter");
        Taste tmp=look.taste.make(saved,saved,null,-1);
        ok(tmp.v[4]>saved.v[4]&&saved.v[4]==9,"temporary edits independent");
        look=Commands.local("以后拍人像都用这个风格",1,false);
        ok(look.taste.copy&&look.taste.save&&look.taste.topic==1,"remember current");
        look=Commands.local("我喜欢上一张的风格",1,false);
        ok(look.taste.previous&&look.taste.save,"like last");
        ok(Commands.local("关闭个性化",1,false).taste.reset,"disable");
        ok(!Commands.local("不要拍照，也不要调暖一点",1,false).hasWork(),"no negated shutter");
        ok(Commands.local("这次用徕卡经典，拍照",1,false).taste.once,"one photo preset");
        look=Commands.parse("{\"taste\":{\"subject\":\"food\",\"saturation\":22}}");
        look.personalize("以后拍美食用浓一点的颜色");
        ok(look.taste.topic==3&&look.taste.save&&look.taste.delta[2]==22,"bounded online style");
        for(String bad:new String[]{"{\"taste\":{\"warmth\":51}}","{\"taste\":{\"save\":true}}","{\"taste\":{\"light\":1.1}}"}){
            boolean reject=false;try{Commands.parse(bad);}catch(Exception e){reject=true;}ok(reject,"bad style");
        }
        int[] swatch={0xff898989,0xffcd7753,0xffd3e7ff};
        int[] graded=swatch.clone();saved.blend(new Tone(0)).apply(graded,graded.length);
        ok((graded[0]>>>16&255)>(graded[0]&255),"warmth in applied LUT");
        Tone original=new Tone(0);
        int[] neutral=swatch.clone();Taste.initial(0).blend(original).apply(neutral,neutral.length);
        ok(Arrays.equals(neutral,swatch),"neutral unchanged");
        Commands p=Commands.local("换成哈苏水印，切到后置，放大到两倍，三秒后拍照",1,false);
        ok(p.lens==0&&p.watermark==2&&p.delay==3&&p.zoom==2&&p.action.equals("photo"),"combined photo");
        p=Commands.local("前置，徕卡滤镜，打开补光灯，开始录像",1,false);
        ok(p.lens==1&&p.filter==1&&p.torch==1&&p.action.equals("start"),"combined video");
        ok(Commands.local("停止录像",1,true).action.equals("stop"),"stop");
        ok(!Commands.local("不要拍照",1,false).hasWork(),"negation");
        ok(!Commands.local("怎么拍照",1,false).hasWork(),"question");
        ok(!Commands.local("三十秒后拍照",1,false).hasWork(),"out of range");
        ok(Commands.local("再近一点",2,false).zoom==2.5f,"context");
        ok(Commands.local("切换到视频模式",1,false).mode==1,"mode");
        ok(Commands.local("帮我拍张照片",1,false).action.equals("photo"),"photo");
        ok(Commands.local("关闭水印",1,false).watermark==0,"disable");
        ok(Commands.local("换成哈苏水鹰",1,false).watermark==2,"dictation");
        ok(Commands.local("方大刀两杯",1,false).zoom==2,"spoken zoom");
        ok(Commands.local("关掉水音",1,false).watermark==0,"spoken watermark");
        String payload="{\"lens\":\"back\",\"filter\":\"leica\",\"watermark\":\"off\",\"zoom\":2.5,\"sound\":true,\"torch\":false,\"action\":\"start\",\"delay\":3,\"reply\":\"好的\"}";
        String response=new JSONObject().put("choices",new JSONArray().put(new JSONObject().put("message",ModelApi.line("assistant",payload)))).toString();
        p=ModelApi.read(response);
        ok(p.filter==1&&p.lens==0&&p.watermark==0&&p.sound==1&&p.torch==0&&p.shoots()&&p.delay==3&&p.zoom==2.5f,"model response");
        ok(!Commands.parse("{\"reply\":\"逆光时可以打开补光\"}").hasWork(),"answer only");
        for(String s:new String[]{"{}","noop","{\"zoom\":\"3\"}","{\"zoom\":-5}","{\"torch\":0}","{\"command\":\"send\"}","{\"mode\":\"photo\",\"action\":\"start\"}","{\"action\":\"photo\",\"delay\":30}","{\"action\":\"photo\"} {}","{\"action\":\"delete\"}"})bad(s);
        ModelApi.Config conf=new ModelApi.Config("https://api.deepseek.com/","deepseek-flash","local-test-only");
        ok(conf.endpoint.equals("https://api.deepseek.com/chat/completions"),"DeepSeek path");
        ok(ModelApi.endpoint("https://example.org/v1/chat/completions/").equals("https://example.org/v1/chat/completions"),"full path");
        for(String s:new String[]{"http://example.org","https://user@example.org/v1","file:///data","https://example.org/?key=test"}){
            boolean blocked=false;try{ModelApi.endpoint(s);}catch(IOException e){blocked=true;}
            ok(blocked,"reject URL");
        }
        JSONObject req=ModelApi.body(conf,"视频",Arrays.asList("1","2","3","4","5","6","7","8","9","10"),"开补光");
        ok(!req.toString().contains(conf.key)&&req.getJSONArray("messages").length()==10,"bounded request");
        ok(req.getJSONArray("messages").getJSONObject(1).getString("content").equals("3"),"last four turns");
        String host=new String(Files.readAllBytes(Paths.get("app/src/main/java/cn/cj/lightcam/MainActivity.java")),StandardCharsets.UTF_8);
        ok(!host.contains("markView")&&!host.contains("Look.mark(")&&!host.contains("FrameDesign.height("),"no viewfinder mark");
        ok(host.contains("Look.jpeg(metadata,filter,marked")&&host.contains("clipTaste.style(style),stamp,recordAngle"),"photo and movie effects remain");
        System.out.println("PASS "+count+" tests");
    }
}
