package cn.cj.lightcam;

import java.io.*;
import java.net.*;
import java.util.*;
import org.json.*;

public class VisionCheck {
    static int passed;
    static void ok(boolean x,String why){if(!x)throw new AssertionError(why);passed++;}
    static void reject(String payload)throws Exception{
        try{Vision.parse(payload);throw new AssertionError("unsafe response");}
        catch(JSONException good){passed++;}
    }
    static Framing example(int x,int y,int offset){
        int[] pixels=new int[96*128];
        Arrays.fill(pixels,0x202020);
        Random r=new Random(47);
        for(int j=-10;j<=10;j++)for(int i=-10;i<=10;i++){
            int l=20+r.nextInt(180)+offset;
            pixels[(y+j)*96+x+i]=l*0x010101;
        }
        return new Framing(96,128,pixels);
    }
    static String response(String value)throws Exception{
        return new JSONObject().put("choices",new JSONArray().put(new JSONObject().put("message",ModelApi.line("assistant",value)))).toString();
    }
    public static void main(String[] args)throws Exception{
        for(int angle:new int[]{0,90,180,270}){
            float[] rotated=Vision.rotate(.28f,.56f,angle);
            float[] xy=Vision.rotate(rotated[0],rotated[1],-angle);
            ok(Math.abs(xy[0]-.28)<.001&&Math.abs(xy[1]-.56)<.001,"orientation");
        }
        Vision zoom=new Vision();zoom.tracked=true;zoom.x=.91f;zoom.zoom=4;
        ok(zoom.feasible(1,.6f,5)<1.1f,"avoid cutting off subject");
        zoom.x=.5f;ok(zoom.feasible(1,1,2)==2,"device zoom limit");
        String schema=Vision.GUIDE.substring(Vision.GUIDE.indexOf('{'));
        Vision p=Vision.parse(schema);
        ok(p.online&&p.topic==1&&p.tracked&&p.tx<p.x&&p.wb==0,"plan");
        for(String k:new String[]{"x","y","tx","ty","hdr","wb","reason","ev","topic","light","tone","zoom"}){
            JSONObject j=new JSONObject(schema);j.remove(k);reject(j.toString());
            reject(new JSONObject(schema).put(k,JSONObject.NULL).toString());
        }
        for(String key:new String[]{"x","y","tx","ty","ev","zoom","hdr","wb","action","url","taste","filter"})
            reject(new JSONObject(schema).put(key,99).toString());
        reject(schema+" commentary");
        reject(new JSONObject(schema).put("tone",new JSONArray("[0,0,0,0,0,0,31]")).toString());
        reject(new JSONObject(schema).put("tone",new JSONArray("[0,0,0.1,0,0,0,0]")).toString());
        p.tone[1]=14;p.tone[2]=-6;
        Taste base=Taste.initial(1).withFilter(3),next=p.develop(base,0);
        ok(next.filter==3&&next.v[1]-base.v[1]==14&&next.v[2]-base.v[2]==-6,"independent recipe");
        ok(Vision.learn(-1,.65f)==.65f&&Math.abs(Vision.learn(.5f,.7f)-.56f)<.001,"preference update");
        for(String yes:new String[]{"帮我构图","看看画面","这个场景怎么拍","人像构图，偏暖","帮我分析当前场景"})
            ok(Vision.requested(yes),yes);
        for(String no:new String[]{"不要构图","退出构图","关闭构图指导","切换到标准画质","拍照","我喜欢这张照片","徕卡水印"})
            ok(!Vision.requested(no),no);
        if(args.length>0){
            int count=0;
            for(String row:java.nio.file.Files.readAllLines(java.nio.file.Paths.get(args[0]),java.nio.charset.StandardCharsets.UTF_8)){
                String[] words=row.split("\t",-1);
                for(int k=1;k<words.length;k++){
                    ok(Commands.tidy(words[k]).equals(words[0]),row);
                    count++;
                }
            }
            System.out.println("PASS "+count+" spoken guidance requests");
        }
        Framing ref=example(43,60,0);
        Vision local=ref.local(1,-1,-1,"帮我构图，靠右");
        ok(local.tracked&&local.tx>.6&&Math.abs(local.x-.45)<.13,"texture location");
        Vision face=ref.local(1,.42f,.42f,"人物居中");
        ok(face.topic==1&&face.tx==.5&&face.ty<.34,"face");
        Framing.Tracker t=new Framing.Tracker(ref,43f/95,60f/127,1);
        ok(t.update(ref,1),"initial lock");
        for(int d=-10;d<=10;d+=2){
            ok(t.update(example(43+d,60-d,16),1),"track translation");
            ok(Math.abs(t.x-(43+d)/95f)<.02&&Math.abs(t.y-(60-d)/127f)<.02,"tracked point");
        }
        Framing empty=new Framing(96,128,new int[96*128]);
        ok(!t.update(empty,1)&&!empty.local(1,-1,-1,"").tracked,"occlusion");
        ok(t.update(ref,1)&&!t.update(ref,5),"reacquisition and scale limit");
        ok(Framing.direction(.5f,.5f,.33f,.4f).contains("左上"),"arrow");
        ok(Framing.direction(.5f,.5f,.52f,.49f).contains("已对齐"),"aligned");
        URL.setURLStreamHandlerFactory(p1->"https".equals(p1)?new URLStreamHandler(){
            protected URLConnection openConnection(URL u){return new TestTransport.Fake(u);}
        }:null);
        ModelApi.Config cfg=new ModelApi.Config("https://api.deepseek.com","deepseek-flash","fake-credential");
        TestTransport.status=200;TestTransport.response=response(schema);
        ModelApi client=new ModelApi();
        ok(Vision.parse(client.vision(cfg,Vision.GUIDE,"构图","/9j/")).online,"model extraction");
        JSONObject req=new JSONObject(TestTransport.last.buffer.toString("UTF-8"));
        JSONArray arr=req.getJSONArray("messages");
        ok(arr.length()==2&&!req.toString().contains(cfg.key)&&!TestTransport.last.getInstanceFollowRedirects(),"privacy");
        ok(arr.getJSONObject(1).getJSONArray("content").getJSONObject(1).getJSONObject("image_url")
            .getString("url").equals("data:image/jpeg;base64,/9j/"),"inline jpeg");
        TestTransport.response=response("{\"good\":\"亮度好\",\"fix\":\"背景太杂\"}");
        ok(Vision.review(client.vision(cfg,Vision.REVIEW,"意图","/9j/"))[1].equals("背景太杂"),"review");
        ok(!ModelApi.body(cfg,"",Collections.emptyList(),"构图").toString().contains("image_url"),"ordinary chat text");
        client.cancel();
        try{client.vision(cfg,Vision.GUIDE,"","/9j/");throw new AssertionError("cancellation ignored");}
        catch(IOException expected){passed++;}
        System.out.println("PASS "+passed+" composition, tracking, vision transport and feedback checks");
    }
}
