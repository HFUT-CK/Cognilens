package cn.cj.lightcam;

import android.graphics.*;
import android.view.*;
import android.widget.*;

/** Transparent, non-interactive overlay. All geometry is in displayed preview coordinates. */
final class GuideLayer extends View {
    final Director d;
    final MainActivity h;
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    final LinearLayout bar;
    final TextView text,action,close;
    float x,y;
    boolean locked,aligned;
    int level=999;
    GuideLayer(Director owner){
        super(owner.h);d=owner;h=d.h;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        h.frame.addView(this,1,new FrameLayout.LayoutParams(-1,-1));
        bar=new LinearLayout(h);bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(h.pill(0xe619191c,18));bar.setPadding(h.dp(10),0,h.dp(3),0);
        FrameLayout.LayoutParams layout=new FrameLayout.LayoutParams(-1,h.dp(60),Gravity.TOP);
        layout.setMargins(h.dp(10),h.dp(40),h.dp(10),0);h.frame.addView(bar,layout);
        text=h.label("",13);text.setGravity(Gravity.CENTER_VERTICAL);text.setMaxLines(2);
        text.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(text,new LinearLayout.LayoutParams(0,-1,1));
        action=h.label("",13);action.setTextColor(Color.BLACK);action.setBackground(h.pill(MainActivity.GOLD,18));
        action.setTypeface(Typeface.DEFAULT_BOLD);bar.addView(action,h.dp(64),h.dp(36));
        close=h.label("×",23);close.setContentDescription("结束构图指导");bar.addView(close,h.dp(40),-1);
        close.setOnClickListener(v->d.end(true));action.setOnClickListener(v->d.action());
        text.setOnClickListener(v->d.details());
        hide();
    }
    void hide(){bar.setVisibility(GONE);setVisibility(GONE);locked=aligned=false;}
    void message(String title,String subtitle,String button){
        bar.setVisibility(VISIBLE);
        String msg=title+"\n"+subtitle;
        if(!msg.equals(text.getText().toString()))text.setText(msg);
        action.setText(button);action.setVisibility(button.isEmpty()?GONE:VISIBLE);
        setVisibility(d.guiding()?VISIBLE:GONE);invalidate();
    }
    void update(){
        Vision plan=d.plan;
        if(plan==null||!d.guiding())return;
        aligned=locked&&Math.hypot(x-plan.tx,y-plan.ty)<.043;
        String hint=locked?Framing.direction(x,y,plan.tx,plan.ty):"点按主体重新定位";
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)bar.getLayoutParams();
        boolean nearTop=h.surface.getY()+Math.min(locked?y:1,plan.ty)*h.surface.getHeight()<h.dp(126);
        int gravity=nearTop&&h.frame.getHeight()>h.dp(310)?Gravity.BOTTOM:Gravity.TOP;
        if(lp.gravity!=gravity){
            lp.gravity=gravity;lp.bottomMargin=gravity==Gravity.BOTTOM?h.dp(66):0;bar.setLayoutParams(lp);
        }
        text.setTextColor(aligned?0xff94f4c2:Color.WHITE);
        message((plan.online?"AI":"本机")+" · "+hint+(d.applied?"  ✓":""),
            plan.tip,d.applied?"重看":"方案");
    }
    @Override protected void onDraw(Canvas c){
        if(!d.guiding()||d.plan==null)return;
        Vision a=d.plan;
        c.save();c.translate(h.surface.getX(),h.surface.getY());
        float w=h.surface.getWidth(),height=h.surface.getHeight(),unit=getResources().getDisplayMetrics().density;
        c.clipRect(0,0,w,height);
        p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(0x58ffffff);p.setStrokeWidth(unit*.7f);
        for(int n=1;n<3;n++){
            c.drawLine(w*n/3,0,w*n/3,height,p);
            c.drawLine(0,height*n/3,w,height*n/3,p);
        }
        if(level!=999&&Math.abs(level)<35){
            c.save();c.translate(w/2,height/2);p.setStrokeWidth(2*unit);
            p.setColor(0xd0ffffff);c.drawLine(-40*unit,0,-21*unit,0,p);c.drawLine(21*unit,0,40*unit,0,p);
            c.rotate(-level);p.setColor(Math.abs(level)<=2?0xff79e7af:MainActivity.GOLD);
            c.drawLine(-16*unit,0,16*unit,0,p);c.restore();
        }
        if(locked){
            float px=x*w,py=y*height,tx=a.tx*w,ty=a.ty*height;
            int accent=aligned?0xff74efab:MainActivity.GOLD;
            for(int pass=0;pass<2;pass++){
                p.setStrokeWidth((pass==0?4:2)*unit);p.setColor(pass==0?0x77000000:accent);
                c.drawCircle(tx,ty,15*unit,p);
                if(!aligned&&Math.hypot(tx-px,ty-py)>34*unit){
                    c.save();c.translate(px,py);c.rotate((float)Math.toDegrees(Math.atan2(ty-py,tx-px)));
                    float end=(float)Math.hypot(tx-px,ty-py)-20*unit;
                    c.drawLine(10*unit,0,end,0,p);c.drawLine(end,0,end-6*unit,5*unit,p);
                    c.drawLine(end,0,end-6*unit,-5*unit,p);c.restore();
                }
                if(pass>0)p.setColor(Color.WHITE);
                c.drawCircle(px,py,6*unit,p);
            }
        }
        c.restore();
    }
}
