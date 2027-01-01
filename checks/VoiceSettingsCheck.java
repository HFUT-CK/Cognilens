package cn.cj.lightcam;

public class VoiceSettingsCheck {
    static int passed;
    static void check(boolean ok,String msg){
        if(!ok)throw new AssertionError(msg);
        passed++;
    }
    static Commands direct(String s){
        Commands c=new VoiceSettings(s).direct(1,false);
        check(c!=null,"expected on-device command: "+s);
        return c;
    }
    static void border(String s,int id){
        Commands c=direct(s);
        check(c.watermark==id&&c.filter==-1&&c.taste==null&&c.mode==-1&&c.lens==-1&&c.torch==-1&&c.sound==-1&&c.zoom<0&&c.action.isEmpty(),s);
        Commands l=Commands.local(s,1,false);
        check(l.watermark==id&&l.filter==-1&&l.taste==null,s+" local");
    }
    public static void main(String[] args)throws Exception{
        for(String b:new String[]{"徕卡","莱卡","来卡","Leica","哈苏","哈酥","Hasselblad"}){
            int id=b.startsWith("哈")||b.equals("Hasselblad")?2:1;
            for(String x:new String[]{"用@水印","加上@的水印","水印用@","把水印改成@","水印切换到@","水印设为@","请打开@白边","开启@水音！","@水印"})border(x.replace("@",b),id);
        }
        border("关掉水印",0);border("关闭哈苏水印",0);border("取消徕卡的水印",0);
        border("水印关掉",0);border("电影黑边",3);border("画廊参数条",4);
        border("用徕卡经典水印",1);border("用哈苏自然水印",2);
        check(direct("用哈苏或者徕卡水印").hasWork()==false,"ambiguous");
        for(String phrase:new String[]{"徕卡滤镜，哈苏水印","水印用哈苏，滤镜用徕卡","用哈苏水印加徕卡经典"}){
            Commands c=direct(phrase);check(c.watermark==2&&c.filter==1,phrase);
        }
        Commands pair=direct("徕卡水印，哈苏滤镜，三秒后拍照");
        check(pair.watermark==1&&pair.filter==2&&pair.action.equals("photo")&&pair.delay==3,"mixed capture");
        for(String s:new String[]{"不要打开哈苏水印","别换徕卡水印","怎么关掉水印","打开水印吗","不拍照","别开始录像","不要切换到标准画质","如果切换到HDR","别改我的滤镜"}){
            VoiceSettings v=new VoiceSettings(s);
            check(v.direct(1,false)==null&&v.quality()==null&&!Commands.local(s,1,false).hasWork(),s);
        }
        check(!direct("用哈苏水印和徕卡水印").hasWork(),"conflict");
        check(!direct("用未知水印拍照").hasWork(),"unrecognized");
        check(direct("开启录像收音").sound==1&&direct("关闭收音").sound==0,"audio");
        check(direct("切到前置").lens==1&&direct("切换到后置摄像头").lens==0,"cameras");
        check(direct("打开补光灯").torch==1&&direct("关掉手电筒").torch==0,"torch");
        check(direct("切换到视频模式").mode==1&&!direct("切到拍照模式").shoots(),"switch mode");
        check(direct("放大到两倍").zoom==2&&direct("零点五倍").zoom==.5,"zoom");
        check(direct("三秒后拍照").delay==3&&!direct("二十秒后拍照").shoots(),"timer");
        check(direct("拍视频").action.equals("start")&&direct("停止录像").action.equals("stop"),"movie");
        check(VoiceAction.forState("拍照",true)==VoiceAction.NONE&&VoiceAction.forState("拍照",false)==VoiceAction.PHOTO,"photo keyword");
        check(VoiceAction.forState("拍视频",false)==VoiceAction.START&&VoiceAction.forState("停止录像",true)==VoiceAction.STOP,"video keywords");
        check(VoiceAction.forState("取消",false)==VoiceAction.NONE&&VoiceAction.forState("开始录像",true)==VoiceAction.NONE,"keyword guard");
        for(String[] p:new String[][]{{"切换到标准画质","标准"},{"把画质设为自动增强","自动增强"},{"打开HDR","HDR"},{"切换到手持夜景","手持夜景"},{"多帧降噪","多帧降噪"},{"细节增强","细节增强"},{"RAW 加 JPEG","RAW + JPEG"},{"RAW AI 降噪三帧","RAW AI 降噪 · 3 帧"},{"厂商HDR","厂商HDR"}})
            check(p[1].equals(new VoiceSettings(p[0]).quality()),p[0]);
        for(String s:new String[]{"夜景拍暖一点","想拍夜景","拍人像","打开水印","切换到HDR并拍照","用哈苏水印","拍视频","如何切换到标准画质"})
            check(new VoiceSettings(s).quality()==null,s);
        String[] menu={"自动增强 · 场景选帧与 AI 调色","标准 · Camera2 原生 JPEG","RAW AI 降噪 · 单帧"};
        check(VoiceSettings.qualityIndex(menu,"标准")==1&&VoiceSettings.qualityIndex(menu,"HDR")==-1&&VoiceSettings.qualityIndex(menu,"RAW AI 降噪 · 3 帧")==-1,"device gate");
        Commands model=Commands.parse("{\"filter\":\"leica\",\"watermark\":\"leica\"}");
        model.personalize("用哈苏水印");
        check(model.watermark==2&&model.filter<0&&model.taste==null,"incorrect model brand");
        Commands saved=Commands.local("记住哈苏水印",1,false);
        check(saved.watermark==2&&saved.taste==null,"no recipe mutation");
        border("把水银改成莱卡",1);border("水鹰换成哈素",2);
        border("徕卡水印关掉",0);border("水印从徕卡换成哈苏",2);
        check("标准".equals(new VoiceSettings("换成标准化枝").quality()),"ASR quality");
        check(Commands.local("停止拍视频",1,false).action.equals("stop"),"stop must never start");
        Commands correction=new VoiceSettings("水印用徕卡，调暖一点").reconcile(
            Commands.parse("{\"filter\":\"leica\",\"watermark\":\"hasselblad\",\"action\":\"photo\",\"taste\":{\"warmth\":15}}"),1,false);
        check(correction.filter<0&&correction.watermark==1&&correction.taste.delta[1]==15&&correction.action.isEmpty(),"compound model correction");
        if(args.length>0){
            int n=0;
            for(String row:java.nio.file.Files.readAllLines(java.nio.file.Paths.get(args[0]),java.nio.charset.StandardCharsets.UTF_8)){
                String[] x=row.split("\t",-1);
                for(int k=1;k<x.length;k++){
                    VoiceSettings spoken=new VoiceSettings(x[k]);
                    if(x[0].equals("打开画质设置"))check(spoken.text.equals("打开画质设置"),row);
                    else if(new VoiceSettings(x[0]).quality()!=null)
                        check(new VoiceSettings(x[0]).quality().equals(spoken.quality()),row);
                    else{
                        Commands ref=Commands.local(x[0],1,false);
                        Commands got=spoken.direct(1,false);
                        if(got==null)got=Commands.local(x[k],1,false);
                        check(got.watermark==ref.watermark&&got.filter==ref.filter&&got.mode==ref.mode&&got.torch==ref.torch&&
                            got.zoom==ref.zoom&&got.lens==ref.lens&&got.action.equals(ref.action)&&got.delay==ref.delay&&got.taste==null,row);
                    }
                    n++;
                }
            }
            System.out.println("PASS "+n+" local ASR transcripts");
        }
        System.out.println("PASS "+passed+" voice settings and isolation checks");
    }
}
