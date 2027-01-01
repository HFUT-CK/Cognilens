package cn.cj.lightcam;

/** Geometry is specified at a portrait width of 1280. All actual output is vector drawn. */
final class FrameDesign {
    static final int BLACK=0xff070707, SUB=0xff515151, WHITE=0xffffffff;
    static final float C=-1000, M=-1001;
    interface Ink {
        void text(String text,float x,float y,float max,float size,float tracking,boolean bold,int color);
        void rect(float l,float t,float r,float b,int color);
        void circle(float x,float y,float r,int color);
        void form(float x,float y,float scale,int color,float... path);
        void stroke(float x,float y,float scale,float weight,int color,float... path);
    }
    static int band(int kind){return kind==2?213:kind==3?114:kind==4?140:166;}
    static int height(int w,int h,int kind){return Math.max(1,Math.round(unit(w,h)*band(kind)));}
    static float unit(int w,int h){return Math.min(w,Math.min(w,h)*1.17f)/1280f;}
    static void draw(Ink g,float w,int kind,String model,String time,String params){
        boolean details=params!=null&&!params.trim().isEmpty();
        if(kind==3){
            g.rect(0,0,w,band(kind),0xff131515);
            g.rect(54,39,60,75,0xfff3a34f);
            g.text(model,82,57,w-684,32,.022f,true,0xfff6f4ed);
            g.text(details?params:time,w-530,57,478,24,.027f,false,0xffe7e5dd);
            return;
        }
        if(kind==4){
            g.rect(0,0,w,band(kind),0xfffaf9f5);
            g.text(model,58,49,w-590,35,.008f,true,0xff252724);
            g.text(time,59,97,w-600,19,.04f,false,0xff676960);
            g.circle(w-484,70,8,0xffdf7824);
            g.text(details?params:"COGNILENS",w-455,70,401,24,.035f,true,0xff363934);
            return;
        }
        g.rect(0,0,w,band(kind),WHITE);
        if(kind==2){
            // The last 463 units contain the two-line signature. The dot shares the metadata baseline centre.
            g.text(model,86,107.5f,w-610,47.4f,.018f,true,BLACK);
            float x=w-463;
            hasselblad(g,x,59);
            g.circle(x+12.5f,136,12.75f,0xffff8c2d);
            g.text(details?params:time,x+48,137,351,25,.002f,true,SUB);
        }else{
            String label=model.replaceFirst("(?i)^xiaomi\\s+","XIAOMI  ");
            g.text(label,62,61,w-718,41,.008f,true,BLACK);
            g.text(time,63,113,w-720,23,.033f,false,0xff757575);
            float x=w-489;
            leica(g,x,83);
            g.rect(x+68,44,x+69.7f,122,0xffc8c8c8);
            g.text(details?params:"Leica",x+96,83,338,25.5f,0,true,0xff1c1c1c);
        }
    }

    // Broad slanted downstrokes and fine cross strokes. Each letter has its own side bearings.
    static void hasselblad(Ink g,float x,float y){
        g.form(x,y,1,BLACK,7,31,18,1,25,1,14,31,M,24,31,35,1,42,1,31,31);
        g.form(x,y,1,BLACK,4,15,34,15,33,17.4f,3.2f,17.4f);
        a(g,x+53,y);
        s(g,x+97,y); s(g,x+132,y);
        g.form(x+169,y,1,BLACK,0,31,11,1,29,1,28,3.4f,17,3.4f,12.8f,14.8f,21,14.8f,
            20.2f,17.2f,11.9f,17.2f,7.8f,28.5f,20.5f,28.5f,19.5f,31);
        g.form(x+169,y,1,BLACK,-.5f,14.8f,10,14.8f,9,17.2f,-1.5f,17.2f);
        l(g,x+208,y);
        g.form(x+243,y,1,BLACK,1,31,12,1,22,1,C,35,1,32,13,22,15.5f,C,33,18,26,31,13,31,
            M,14,14.6f,18.2f,3.1f,20.5f,3.1f,C,27,3.1f,23.5f,14.6f,16,14.6f,
            M,8.8f,28.7f,13.3f,16.9f,16.5f,16.9f,C,23,16.9f,19.8f,28.7f,12,28.7f);
        g.form(x+243,y,1,BLACK,-.4f,14.6f,10,14.6f,9.1f,16.9f,-1.2f,16.9f);
        l(g,x+289,y);a(g,x+322,y);
        g.form(x+367,y,1,BLACK,0,31,11,1,20,1,C,42,1,33,31,12,31,
            M,7.8f,28.6f,17,3.3f,19.5f,3.3f,C,30.5f,3.3f,23.3f,28.6f,11.5f,28.6f);
    }
    static void l(Ink g,float x,float y){
        g.form(x,y,1,BLACK,0,31,11,1,18.2f,1,8.2f,28.4f,19,28.4f,18,31);
    }
    static void a(Ink g,float x,float y){
        g.form(x,y,1,BLACK,0,31,20,1,24,1,29,31,21.4f,31,18.4f,8,3.4f,31);
        g.form(x,y,1,BLACK,0,18,24,18,24,20.3f,-.8f,20.3f);
    }
    static void s(Ink g,float x,float y){
        g.form(x,y,1,BLACK,21.8f,3.6f,C,15,-2,4,.3f,3.3f,8.6f,C,2.4f,16.6f,16,20,13.6f,25.5f,
            C,11.8f,30,4.8f,28.9f,.6f,24.4f,-1.3f,27.4f,C,4,34.2f,17.8f,33.5f,19.8f,24,
            C,21.7f,15,7,12.2f,9.5f,6.3f,C,11.1f,2.6f,17.1f,3.3f,20.2f,6.4f);
    }
    static void leica(Ink g,float x,float y){
        g.circle(x,y,43.5f,0xffed0012);
        float left=x-36,top=y-16;
        g.form(left,top,.795f,WHITE,4,16,C,1,6,21,-2,26,4,C,33,13,15,25,9,28,
            C,17,26,32,40,44,32,45,34,C,34,46,11,30,2,34,2,31,
            C,17,21,28,8,23,6,C,19,4,6,12,8,16,C,9,19,17,14,18,11,
            20,12,C,17,19,6,24,4,16);
        g.stroke(left,top,.795f,4.6f,WHITE,23,28,C,40,25,38,15,31,18,C,21,23,24,37,43,26,
            46,18,42,27,C,40,34,48,30,51,25);
        g.circle(left+48*.795f,top+12*.795f,2.4f,WHITE);
        g.stroke(left,top,.795f,4.6f,WHITE,63,21,C,62,13,52,20,51,26,C,50,35,62,30,67,24);
        g.stroke(left,top,.795f,4.6f,WHITE,80,21,C,77,14,70,19,67,24,C,63,34,74,33,80,21,
            81,18,77,28,C,76,33,84,30,88,26);
    }
}
