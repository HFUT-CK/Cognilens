package cn.cj.lightcam;

import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.*;

public final class StyleMemoryCheck {
    static int passed;
    static void check(boolean ok,String message){
        if(!ok)throw new AssertionError(message);
        passed++;
    }
    static StyleMemory read(String data)throws Exception{
        return StyleMemory.read(new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8)));
    }
    static void reject(String data)throws Exception{
        try{read(data);throw new AssertionError("unexpected valid backup");}
        catch(IOException|JSONException expected){passed++;}
    }
    public static void main(String[] args)throws Exception{
        Taste[] items=new Taste[7];
        items[1]=Taste.decode(1,"2,6,22,-8,10,9,70,-4");
        StyleMemory old=new StyleMemory(items,1,3,true);
        check(old.selected().v[1]==22&&old.selected().filter==2,"legacy");
        StyleMemory all=old;
        for(int i=0;i<7;i++)if(i!=1)all=all.save(Taste.initial(i).withFilter(i%7),true);
        check(all.count()==7&&old.count()==1,"independent states");
        String backup=all.encode();
        check(read(backup).same(all),"all profiles and selection");
        StyleMemory updated=all.save(Taste.initial(1).withFilter(4),false);
        check(all.load(1).filter==2&&updated.load(1).filter==4,"independent filter");
        check(updated.selected().topic==1&&!updated.match,"active profile");
        StyleMemory off=updated.defaults();
        check(off.active==-1&&!off.match&&off.base==0&&!off.selected().active(),"default");
        check(off.count()==7&&read(off.encode()).same(off),"default retains saved styles");
        check(!read(backup).same(updated)&&read(backup).same(all),"restore old state");
        check(!backup.contains("key")&&!backup.contains("voice")&&!backup.contains("message"),"allowlist");
        reject("[]");reject(backup+"oops");reject(backup.substring(0,backup.length()-5));
        reject(new JSONObject(backup).put("lightcamStyles",2).toString());
        reject(new JSONObject(backup).put("autoMatch","true").toString());
        reject(new JSONObject(backup).put("active",77).toString());
        reject(new JSONObject(backup).put("key","bad").toString());
        reject(new JSONObject(old.encode()).put("active",0).toString());
        reject(new String(new char[16385]));
        for(String k:new String[]{"topic","filter","warmth","skin","highlights"}){
            JSONObject bad=new JSONObject(backup);
            bad.getJSONArray("profiles").getJSONObject(0).put(k,k.equals("skin")?-1:101);
            reject(bad.toString());
        }
        JSONObject dup=new JSONObject(backup);
        dup.getJSONArray("profiles").getJSONObject(1).put("topic",0);reject(dup.toString());
        check(Commands.local("记住",1,false).taste.save,"short voice save");
        check(Commands.local("以后都这样",1,false).taste.save,"follow-up save");
        check(Commands.local("这次用胶片滤镜，以后都这样",1,false).taste.once,"single wins");
        check(!Commands.local("这次用胶片滤镜，以后都这样",1,false).taste.save,"temporary");
        check(!Commands.local("换成胶片滤镜",1,false).taste.save,"temporary filter");
        check(!Commands.local("别记住，暖一点",1,false).hasWork(),"negative");
        check(Commands.local("恢复原本设置",1,false).taste.reset,"reset");
        check(Commands.local("取消临时调整",1,false).taste.revert,"revert");
        check(!Commands.local("不要恢复默认风格",1,false).hasWork(),"negative reset");
        System.out.println("PASS "+passed+" style memory, backup validation and speech intent checks");
    }
}
