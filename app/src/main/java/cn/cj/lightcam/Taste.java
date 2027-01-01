package cn.cj.lightcam;

import java.util.*;

/** A recipe stores numerical edits only. Order: light, temperature, chroma, contrast, shadows, skin protection, highlights. */
final class Taste {
    static final String[] NAMES={"日常","人像","风光","美食","夜景","街拍","宠物"};
    static final String[] LABEL={"亮度","冷暖","饱和度","对比度","阴影","肤色保护","高光"};
    static final String[] KEYS={"light","warmth","saturation","contrast","shadows","skin","highlights"};
    private static final int[][] START={{0,0,0,0,0,0},{10,8,-6,-12,9,66},{0,-4,20,18,9,8},
        {8,16,24,8,6,12},{-4,-6,5,5,26,16},{-6,3,-10,24,-10,32},{9,6,11,5,14,20}};
    final int topic,filter;
    final int[] v;
    Taste(int topic,int filter,int[] values){
        this.topic=topic;this.filter=filter;v=Arrays.copyOf(values,LABEL.length);
        for(int i=0;i<v.length;i++)v[i]=Math.max(i==5?0:-100,Math.min(100,v[i]));
    }
    static Taste initial(int topic){return new Taste(topic,-1,START[topic]);}
    boolean active(){for(int x:v)if(x!=0)return true;return false;}
    int style(int base){return filter<0?base:filter;}
    Taste withFilter(int f){return new Taste(topic,f,v);}
    String encode(){
        StringBuilder b=new StringBuilder().append(filter);
        for(int x:v)b.append(',').append(x);return b.toString();
    }
    static Taste decode(int topic,String s){
        try{
            String[] items=s.split(",");int f=Integer.parseInt(items[0]);
            if(f>=-1&&f<=6&&items.length==1+LABEL.length){
                int[] v=new int[LABEL.length];for(int i=0;i<LABEL.length;i++)v[i]=Integer.parseInt(items[i+1]);
                return new Taste(topic,f,v);
            }
        }catch(RuntimeException ignored){}
        return initial(topic);
    }
    static class Edit {
        int topic=-1;int[] delta=new int[LABEL.length];
        boolean save,once,reset,revert,copy,previous;
        boolean has(){
            if(topic>=0||save||reset||revert||copy||previous)return true;
            for(int d:delta)if(d!=0)return true;
            return false;
        }
        Taste make(Taste current,Taste preset,Taste last,int explicit){
            if(reset)return initial(0);
            Taste base=previous&&last!=null?last:copy||topic<0||topic==current.topic?current:preset;
            int[] edits=base.v.clone();for(int i=0;i<LABEL.length;i++)edits[i]+=delta[i];
            return new Taste(topic<0?base.topic:topic,explicit>=0?explicit:base.filter,edits);
        }
    }
    static boolean has(String s,String... terms){for(String key:terms)if(s.contains(key))return true;return false;}
    static Edit parse(String s){
        Edit e=new Edit();
        if(has(s,"取消临时调整","恢复已存风格","恢复已保存的风格","回到已存设置")){e.revert=true;return e;}
        if(has(s,"恢复默认设置","恢复原本设置","恢复原来的设置","恢复出厂风格","关闭个性化","关闭我的风格","恢复默认风格","还原个人风格")){e.reset=true;return e;}
        if(has(s,"人像","拍人","自拍风格","拍小孩","拍孩子","拍娃"))e.topic=1;
        else if(has(s,"风光","风景","山水","日落","夕阳","旅行风格"))e.topic=2;
        else if(has(s,"美食","拍菜","食物","甜品"))e.topic=3;
        else if(has(s,"夜景","夜色","夜拍","夜晚"))e.topic=4;
        else if(has(s,"街拍","街头","扫街"))e.topic=5;
        else if(has(s,"宠物","猫咪","拍猫","拍狗","小狗"))e.topic=6;
        else if(has(s,"日常风格","日常模式","随手拍风格"))e.topic=0;
        int n=has(s,"明显","很多","大幅","再多","更强烈")?36:16;
        if(has(s,"亮一点","亮一些","亮点儿","更亮","提亮","明亮","通透","太暗","偏亮"))e.delta[0]=n;
        if(has(s,"暗一点","暗一些","暗点儿","压暗","更暗","太亮","偏暗","低调一点"))e.delta[0]=-n;
        if(has(s,"调暖","暖一点","暖一些","暖点","偏暖","更暖","暖色","太冷","暖调","暖洋洋"))e.delta[1]=n;
        if(has(s,"调冷","冷一点","冷一些","冷点","偏冷","更冷","冷色","太黄","太暖","冷调"))e.delta[1]=-n;
        if(has(s,"鲜艳","浓郁","浓一点","更艳","更饱和","高饱和","提高饱和","太淡","色彩丰富"))e.delta[2]=n;
        if(has(s,"淡一点","淡一些","清淡","低饱和","降低饱和","淡雅","素一点","太艳","色彩自然","饱和度低","清新"))e.delta[2]=-n;
        if(has(s,"对比强","反差大","高对比","立体感","增加对比","对比度高","更有层次"))e.delta[3]=n;
        if(has(s,"柔和","柔一点","低对比","降低对比","低反差","柔美","反差小","对比度低"))e.delta[3]=-n;
        if(has(s,"阴影","暗部","暗处")){
            e.delta[4]=has(s,"深一点","压暗","更深","阴影暗","暗部暗")?-n:n;
            if(!has(s,"整体","画面"))e.delta[0]=0;
        }
        if(has(s,"高光","亮部","过曝")){
            e.delta[6]=has(s,"高光提亮","高光亮一点","亮部提亮")?n:-n;
            if(!has(s,"整体","画面"))e.delta[0]=0;
        }
        if(has(s,"肤色自然","自然肤色","保护肤色","真实肤色","人像自然","皮肤自然"))e.delta[5]=42;
        if(has(s,"奶油感","奶油色","日系","小清新")){e.delta[0]=n;e.delta[1]=n/2;e.delta[2]=-n;e.delta[3]=-n;e.delta[4]=n;}
        if(has(s,"胶片感","复古","电影感")){e.delta[2]=-n;e.delta[3]=n;e.delta[4]=-n;}
        e.once=has(s,"这次","这一张","这张","这回","仅这一次","仅一次","下张","下一张","临时","只拍一次");
        e.previous=has(s,"上一张的风格","喜欢刚才","喜欢上一张","沿用上一张","上一张太","刚才那张","上一张的效果","和上次一样","上一张有点");
        e.copy=(e.topic<0&&has(s,"记住","以后都这样","以后就这样","保存风格","设为默认"))||has(s,"这个风格","这种风格","当前风格","这样的风格","照这个","沿用现在");
        e.save=!e.once&&(has(s,"记住","以后","每次","一直用","我喜欢","我偏爱","保存风格","存为","设为默认","喜欢上一张","喜欢刚才")&&
            (e.has()||has(s,"我的风格","滤镜","风格","记住当前","记住设置")));
        return e.has()?e:null;
    }
    String describe(){
        StringBuilder s=new StringBuilder(NAMES[topic]);
        for(int i=0;i<LABEL.length;i++)if(v[i]!=0)s.append(" ").append(LABEL[i]).append(v[i]>0?"+":"").append(v[i]);
        return s.toString();
    }
    // Compose preference, filter and learned mapping on the LUT grid, not per pixel.
    Tone blend(Tone base){
        if(!active())return base;
        int[] lut=new int[Tone.N*Tone.N*Tone.N];
        for(int g=0;g<Tone.N;g++)for(int b=0;b<Tone.N;b++)for(int r=0;r<Tone.N;r++){
            int j=r+Tone.N*(b+Tone.N*g);
            float ir=r*255f/32,ig=g*255f/32,ib=b*255f/32;
            int c=base.node(j,ir,ig,ib);
            float R=(c>>>16)&255,G=(c>>>8)&255,B=c&255;
            float protect=v[5]*.01f*Tone.smooth(0,17,ir-ig)*Tone.smooth(-5,16,ig-ib)*
                (1-Tone.smooth(96,180,ir-ib))*Tone.smooth(18,70,ig);
            if(Math.max(R,Math.max(G,B))-Math.min(R,Math.min(G,B))>3){
                R+=(ir-R)*protect*.6f;G+=(ig-G)*protect*.6f;B+=(ib-B)*protect*.6f;
            }
            float y=.2126f*R+.7152f*G+.0722f*B,t=y/255f;
            float mid=4*t*(1-t),power=1-.68f*protect;
            float light=y+mid*(v[0]*.40f+v[3]*.004f*(y-126)*power+v[4]*.58f*(1-Tone.smooth(36,152,y)));
            light+=v[6]*.55f*Tone.smooth(126,223,y)*(1-Tone.smooth(211,255,y));
            float temperature=(filter==6?0:v[1])*.27f*mid*power,sat=1+v[2]*.006f*power;
            lut[j]=0xff000000|(clip(light+(R-y)*sat+temperature)<<16)|
                (clip(light+(G-y)*sat+temperature*.09f)<<8)|clip(light+(B-y)*sat-temperature);
        }
        return new Tone(lut);
    }
    static int clip(float v){return Math.min(255,Math.max(0,Math.round(v)));}
}
