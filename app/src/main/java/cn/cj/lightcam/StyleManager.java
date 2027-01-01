package cn.cj.lightcam;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

/** Style management stays local. Only a user-chosen document may be written or read. */
final class StyleManager {
    static final int EXPORT=221,IMPORT=222;
    final TasteBook book;
    final MainActivity h;
    StyleManager(TasteBook owner){book=owner;h=owner.h;}
    private String details(Taste t,int base){
        StringBuilder s=new StringBuilder(Taste.NAMES[t.topic]).append(" · ").append(Look.NAMES[t.style(base)]);
        for(int i=0;i<t.v.length;i++){
            s.append(i%2==0?"\n":"     ").append(Taste.LABEL[i]).append(" ");
            if(t.v[i]>0)s.append("+");
            s.append(t.v[i]);
        }
        return s.toString();
    }
    private String summary(StyleMemory data){
        StringBuilder s=new StringBuilder("启动风格 · ").append(data.active<0?Look.NAMES[data.base]:Taste.NAMES[data.active]);
        s.append("\n自动匹配 · ").append(data.match?"开启":"关闭");
        for(Taste t:data.saved)if(t!=null)s.append("\n\n").append(details(t,data.base));
        return s.toString();
    }
    void show(){
        if(h.busy()){h.say("请在拍摄结束后管理风格");return;}
        StyleMemory data=book.memory;
        ArrayList<String> rows=new ArrayList<>();
        ArrayList<Runnable> actions=new ArrayList<>();
        for(Taste t:data.saved)if(t!=null){
            rows.add(Taste.NAMES[t.topic]+"  ·  "+Look.NAMES[t.style(data.base)]+(t.topic==data.active?"    ✓":""));
            actions.add(()->new AlertDialog.Builder(h).setTitle("已记住的参数")
                .setMessage(details(t,data.base)+"\n\n设为常用后，下次打开相机也会使用这套风格。")
                .setPositiveButton("设为常用",(d,i)->book.activate(t))
                .setNegativeButton("返回",(d,i)->show()).show());
        }
        rows.add("取消临时调整，回到已存设置");actions.add(()->h.say(book.revert()));
        rows.add("历史版本 · 最多保留 "+StyleMemory.LIMIT+" 次");actions.add(this::history);
        rows.add("恢复默认风格 · 保留已存方案");actions.add(()->new AlertDialog.Builder(h)
            .setTitle("恢复默认风格？").setMessage("切回原色，关闭个性化和自动匹配。已存方案仍可使用，不改变其他相机设置。")
            .setPositiveButton("恢复默认",(d,i)->{book.off();h.say("已恢复默认风格");})
            .setNegativeButton("返回",(d,i)->show()).show());
        rows.add("导出风格备份");actions.add(()->{
            if(data.count()==0){h.say("请先记住一套风格");return;}
            new AlertDialog.Builder(h).setTitle("导出 "+data.count()+" 套风格")
                .setMessage("备份是可读的 JSON 文件，包含已存的题材、滤镜、调色参数和启用设置。请保存在可信位置。历史版本、照片、录音、对话与密钥不导出。")
                .setPositiveButton("选择位置",(d,i)->pick(true)).setNegativeButton("取消",null).show();
        });
        rows.add("从备份导入");actions.add(()->pick(false));
        new AlertDialog.Builder(h).setTitle("风格管理 · 已存 "+data.count()+" 套")
            .setItems(rows.toArray(new String[0]),(d,i)->actions.get(i).run())
            .setNegativeButton("完成",null).show();
    }
    void history(){
        ArrayList<StyleMemory> values=new ArrayList<>();
        ArrayList<String> rows=new ArrayList<>();
        SimpleDateFormat fmt=new SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.ROOT);
        for(int i=0;i<StyleMemory.LIMIT;i++){
            String raw=book.prefs.getString("history"+i,null);
            if(raw==null)continue;
            try{
                int cut=raw.indexOf('|');
                Date date=new Date(Long.parseLong(raw.substring(0,cut)));
                StyleMemory m=StyleMemory.parse(raw.substring(cut+1));
                values.add(m);
                rows.add(fmt.format(date)+"\n"+(m.active<0?Look.NAMES[m.base]:Taste.NAMES[m.active])+"  ·  "+m.count()+" 套方案");
            }catch(Exception ignored){}
        }
        if(rows.isEmpty()){h.say("还没有修改记录");return;}
        new AlertDialog.Builder(h).setTitle("选择要恢复的版本")
            .setItems(rows.toArray(new String[0]),(d,i)->confirm(values.get(i),false))
            .setNegativeButton("返回",(d,i)->show()).show();
    }
    private void confirm(StyleMemory data,boolean imported){
        new AlertDialog.Builder(h).setTitle(imported?"导入风格备份？":"恢复此版本？")
            .setMessage("将替换全部已存风格与匹配设置。当前已存版本会保留在历史中。\n\n"+summary(data))
            .setPositiveButton(imported?"确认导入":"确认恢复",(d,i)->{
                if(h.busy()){h.say("拍摄中，未修改设置");return;}
                book.replace(data);h.say(imported?"已导入风格":"已恢复历史版本");
            }).setNegativeButton("取消",null).show();
    }
    private void pick(boolean write){
        Intent request=new Intent(write?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType(write?"application/json":"*/*");
        if(write)request.putExtra(Intent.EXTRA_TITLE,"Tingluyo-styles-"+System.currentTimeMillis()+".json");
        try{h.startActivityForResult(request,write?EXPORT:IMPORT);}
        catch(RuntimeException e){h.say("找不到系统文件选择器");}
    }
    boolean result(int code,int result,Intent data){
        if(code!=EXPORT&&code!=IMPORT)return false;
        if(result!=Activity.RESULT_OK||data==null||data.getData()==null)return true;
        Uri uri=data.getData();
        if(!"content".equals(uri.getScheme())){h.say("请选择系统文件");return true;}
        StyleMemory current=book.memory;
        h.io.execute(()->{
            try{
                if(code==EXPORT){
                    try(OutputStream out=h.getContentResolver().openOutputStream(uri,"wt")){
                        if(out==null)throw new IOException();
                        out.write(current.encode().getBytes(StandardCharsets.UTF_8));
                    }
                    h.ui.post(()->{if(!h.isDestroyed())h.say("风格备份已导出");});
                }else{
                    StyleMemory parsed;
                    try(InputStream in=h.getContentResolver().openInputStream(uri)){parsed=StyleMemory.read(in);}
                    h.ui.post(()->{if(!h.isDestroyed()&&!h.isFinishing())confirm(parsed,true);});
                }
            }catch(Exception e){
                h.ui.post(()->{if(!h.isDestroyed())h.say(code==EXPORT?"导出失败，请检查存储位置":"无法读取风格备份，已保留原设置");});
            }
        });
        return true;
    }
}
