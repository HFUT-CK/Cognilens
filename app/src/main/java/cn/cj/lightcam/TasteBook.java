package cn.cj.lightcam;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.view.*;
import android.widget.*;

final class TasteBook {
    final MainActivity h;
    final SharedPreferences prefs;
    private Taste current,once;
    Taste last;
    boolean explicit;
    StyleMemory memory;
    final StyleManager manager;
    TasteBook(MainActivity h){
        this.h=h;prefs=h.getSharedPreferences("photo_recipes",0);
        manager=new StyleManager(this);
        // Keep the 1.11 keys so upgrading preserves every existing topic.
        Taste[] saved=new Taste[Taste.NAMES.length];
        for(int i=0;i<saved.length;i++)if(prefs.contains("preset"+i))
            saved[i]=Taste.decode(i,prefs.getString("preset"+i,""));
        memory=new StyleMemory(saved,prefs.getInt("active",-1),prefs.getInt("baseFilter",h.style),prefs.getBoolean("match",false));
        h.style=memory.base;
        current=memory.selected();
    }
    Taste load(int slot){return memory.load(slot);}
    // Archive the entire previous profile set in the same edit as the new values.
    private void persist(StyleMemory next){
        if(memory.same(next))return;
        SharedPreferences.Editor e=prefs.edit();
        for(int k=StyleMemory.LIMIT-1;k>0;k--)
            e.putString("history"+k,prefs.getString("history"+(k-1),null));
        e.putString("history0",System.currentTimeMillis()+"|"+memory.encode());
        for(int i=0;i<next.saved.length;i++){
            if(next.saved[i]==null)e.remove("preset"+i);
            else e.putString("preset"+i,next.saved[i].encode());
        }
        e.putInt("active",next.active).putInt("baseFilter",next.base).putBoolean("match",next.match).apply();
        memory=next;
    }
    void replace(StyleMemory next){replace(next,false);}
    private void replace(StyleMemory next,boolean pin){
        persist(next);
        current=memory.selected();h.style=memory.base;once=null;explicit=pin;h.looks();
    }
    String revert(){
        replace(memory);
        return "已取消临时调整 · "+name();
    }
    void activate(Taste t){
        replace(memory.save(t,memory.match),true);
        h.say("已设为常用 · "+Taste.NAMES[t.topic]);
    }
    Taste photo(boolean selfie,boolean night,boolean imported){
        if(once!=null||explicit||imported||!memory.match)return get();
        if(selfie&&memory.saved[1]!=null)return load(1);
        if(night&&memory.saved[4]!=null)return load(4);
        return get();
    }
    Taste forVideo(){return current;}
    Taste get(){return once==null?current:once;}
    String name(){return (once!=null&&!h.movie?"仅下张 · ":"")+Taste.NAMES[h.liveRecipe().topic];}
    void consumed(Taste intended){
        if(once==intended){once=null;h.looks();}
    }
    void filter(int id){
        if(once!=null&&!h.movie)once=once.withFilter(id);
        else{
            // Trying a different filter must never overwrite a stored topic.
            current=h.liveRecipe().withFilter(id);explicit=true;
            if(memory.active<0&&!current.active()){
                persist(new StyleMemory(memory.saved,-1,id,memory.match));
                h.style=id;
            }
        }
        h.looks();
    }
    void set(Taste t,boolean next){
        if(next)once=t;
        else{current=t;once=null;explicit=true;}
        h.looks();
    }
    void off(){replace(memory.defaults());}
    String apply(Taste.Edit edit,int filter){
        if(edit.reset){off();return "已恢复默认风格，已存方案仍可选择";}
        if(edit.revert)return revert();
        if(edit.previous&&last==null)return "还没有上一张照片的风格";
        Taste pick=edit.make(h.liveRecipe(),load(edit.topic<0?0:edit.topic),last,filter);
        if(edit.save){
            replace(memory.save(pick,memory.match),true);
        }else set(pick,edit.once);
        return (edit.once?"仅下一张 · ":edit.save?"已记住 · ":"本次使用 · ")+pick.describe();
    }
    void saveLast(){
        if(last==null){h.say("没有可保存的风格");return;}
        new AlertDialog.Builder(h).setTitle("将这张的调色保存到").setItems(Taste.NAMES,(d,i)->{
            activate(new Taste(i,last.filter,last.v));
        }).setNegativeButton("取消",null).show();
    }
    void show(){
        if(h.busy())return;
        LinearLayout page=new LinearLayout(h);page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(h.dp(20),h.dp(4),h.dp(20),h.dp(8));
        Button manage=new Button(h);
        manage.setText("风格管理   ·   已存 "+memory.count()+" 套   /   历史与备份");
        page.addView(manage,-1,h.dp(50));
        TextView tip=h.label("说“以后都这样”可以记住当前风格。临时调整不会覆盖已存方案。",14);
        tip.setTextColor(0xffc5c5c5);tip.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);page.addView(tip);
        final Taste[] draft={h.liveRecipe()};
        Button choose=new Button(h);Button filter=new Button(h);
        LinearLayout row=new LinearLayout(h);
        row.addView(choose,new LinearLayout.LayoutParams(0,-2,1));row.addView(filter,new LinearLayout.LayoutParams(0,-2,1.4f));
        page.addView(row);
        TextView[] labels=new TextView[Taste.LABEL.length];SeekBar[] bars=new SeekBar[labels.length];
        Runnable update=()->{
            Taste t=draft[0];choose.setText(Taste.NAMES[t.topic]+"  ▾");
            filter.setText(Look.NAMES[t.style(h.style)]+"  ▾");
            for(int i=0;i<bars.length;i++){
                labels[i].setText(Taste.LABEL[i]+"   "+(t.v[i]>0?"+":"")+t.v[i]);
                bars[i].setProgress(t.v[i]+(i==5?0:100));
            }
            h.editLook(t);
        };
        for(int i=0;i<bars.length;i++){
            final int pos=i,origin=i==5?0:100;
            TextView label=labels[i]=h.label("",14);
            label.setMinHeight(h.dp(25));label.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            page.addView(label,-1,h.dp(27));
            SeekBar bar=bars[i]=new SeekBar(h);bar.setMax(100+origin);bar.setContentDescription(Taste.LABEL[i]);
            page.addView(bar,-1,h.dp(41));
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                public void onStartTrackingTouch(SeekBar b){}
                public void onStopTrackingTouch(SeekBar b){}
                public void onProgressChanged(SeekBar b,int value,boolean byUser){
                    if(!byUser)return;
                    Taste t=draft[0];int[] next=t.v.clone();next[pos]=value-origin;
                    draft[0]=new Taste(t.topic,t.filter,next);update.run();
                }
            });
        }
        choose.setOnClickListener(v->new AlertDialog.Builder(h).setTitle("选择题材").setItems(Taste.NAMES,(d,i)->{
            draft[0]=load(i);update.run();
        }).show());
        filter.setOnClickListener(v->new AlertDialog.Builder(h).setTitle("基础滤镜").setItems(Look.NAMES,(d,i)->{
            draft[0]=draft[0].withFilter(i);update.run();
        }).show());
        Switch match=new Switch(h);match.setChecked(memory.match);
        match.setText("自动匹配已存的自拍人像和夜景");match.setTextSize(14);
        page.addView(match,-1,h.dp(54));
        Button reset=new Button(h);reset.setText("恢复这类题材的初始值");
        reset.setOnClickListener(v->{draft[0]=Taste.initial(draft[0].topic).withFilter(0);update.run();});page.addView(reset);
        ScrollView scroll=new ScrollView(h);scroll.addView(page);
        AlertDialog dialog=new AlertDialog.Builder(h).setTitle("我的风格").setView(scroll)
            .setPositiveButton("记住",(d,i)->{
                replace(memory.save(draft[0],match.isChecked()));h.say("已记住 · "+Taste.NAMES[draft[0].topic]);
            }).setNegativeButton("仅下张",(d,i)->{set(draft[0],true);h.say(name());})
            .setNeutralButton("关闭个性化",(d,i)->{off();}).create();
        dialog.setOnDismissListener(d->{h.editing=null;h.looks();});
        manage.setOnClickListener(v->{dialog.dismiss();manager.show();});
        dialog.show();
        Window panel=dialog.getWindow();
        if(panel!=null){
            panel.setGravity(Gravity.BOTTOM);
            panel.setDimAmount(.12f);
            panel.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,(int)(h.getResources().getDisplayMetrics().heightPixels*.56f));
        }
        update.run();
    }
}
