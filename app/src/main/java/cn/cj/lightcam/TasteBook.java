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
    TasteBook(MainActivity h){
        this.h=h;prefs=h.getSharedPreferences("photo_recipes",0);
        int active=prefs.getInt("active",-1);
        current=active>=0&&active<Taste.NAMES.length?load(active):Taste.initial(0);
    }
    Taste load(int slot){return Taste.decode(slot,prefs.getString("preset"+slot,""));}
    Taste photo(boolean selfie,boolean night,boolean imported){
        if(once!=null||explicit||imported||!prefs.getBoolean("match",false))return get();
        if(selfie&&prefs.contains("preset1"))return load(1);
        if(night&&prefs.contains("preset4"))return load(4);
        return get();
    }
    Taste forVideo(){return current;}
    Taste get(){return once==null?current:once;}
    String name(){return (once!=null?"仅下张 · ":"")+Taste.NAMES[get().topic];}
    void consumed(Taste intended){
        if(once==intended){once=null;h.looks();}
    }
    void filter(int id){
        if(once!=null)once=once.withFilter(id);
        else{
            explicit=true;current=current.withFilter(id);h.style=id;
            if(prefs.getInt("active",-1)==current.topic)
                prefs.edit().putString("preset"+current.topic,current.encode()).apply();
        }
        h.looks();
    }
    void set(Taste t,boolean save,boolean next){
        if(next)once=t;
        else{
            current=t;once=null;explicit=!save;
            if(save)prefs.edit().putInt("active",t.topic).putString("preset"+t.topic,t.encode()).apply();
        }
        h.looks();
    }
    void off(){
        prefs.edit().remove("active").remove("match").apply();explicit=false;current=Taste.initial(0);once=null;h.style=0;h.looks();
    }
    String apply(Taste.Edit edit,int filter){
        if(edit.reset){off();return "已关闭个性化，已存方案仍可选择";}
        if(edit.previous&&last==null)return "还没有上一张照片的风格";
        Taste pick=edit.make(get(),load(edit.topic<0?0:edit.topic),last,filter);
        if(edit.save&&pick.filter<0)pick=pick.withFilter(h.style);
        set(pick,edit.save,edit.once);
        return (edit.once?"仅下一张 · ":edit.save?"已记住 · ":"本次使用 · ")+pick.describe();
    }
    void saveLast(){
        if(last==null){h.say("没有可保存的风格");return;}
        new AlertDialog.Builder(h).setTitle("将这张的调色保存到").setItems(Taste.NAMES,(d,i)->{
            set(new Taste(i,last.filter,last.v),true,false);h.say("已记住"+Taste.NAMES[i]+"风格");
        }).setNegativeButton("取消",null).show();
    }
    void show(){
        if(h.busy())return;
        LinearLayout page=new LinearLayout(h);page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(h.dp(20),h.dp(4),h.dp(20),h.dp(8));
        TextView tip=h.label("按题材保存调色。也可说“以后拍人像，暖一点，肤色自然”。",14);
        tip.setTextColor(0xffc5c5c5);tip.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);page.addView(tip);
        final Taste[] draft={get()};final boolean[] committed={false};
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
            h.surface.setLayerPaint(Look.color(t.style(h.style),t));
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
        Switch match=new Switch(h);match.setChecked(prefs.getBoolean("match",false));
        match.setText("自动匹配已存的自拍人像和夜景");match.setTextSize(14);
        page.addView(match,-1,h.dp(54));
        Button reset=new Button(h);reset.setText("恢复这类题材的初始值");
        reset.setOnClickListener(v->{draft[0]=Taste.initial(draft[0].topic).withFilter(0);update.run();});page.addView(reset);
        ScrollView scroll=new ScrollView(h);scroll.addView(page);
        AlertDialog dialog=new AlertDialog.Builder(h).setTitle("我的风格").setView(scroll)
            .setPositiveButton("记住",(d,i)->{
                prefs.edit().putBoolean("match",match.isChecked()).apply();
                Taste t=draft[0];committed[0]=true;set(t.withFilter(t.style(h.style)),true,false);h.say("已记住 · "+name());
            }).setNegativeButton("仅下张",(d,i)->{committed[0]=true;set(draft[0],false,true);h.say(name());})
            .setNeutralButton("关闭个性化",(d,i)->{committed[0]=true;off();}).create();
        dialog.setOnDismissListener(d->{if(!committed[0])h.looks();});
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
