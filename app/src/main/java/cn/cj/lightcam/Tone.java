package cn.cj.lightcam;

import java.nio.ByteBuffer;

/** Original sRGB looks. 33 x 33 x 33 CLUT shared between photo CPU and video GL. */
final class Tone {
    static final int N=33;
    private static final int[] X={0,12,32,64,100,135,180,212,236,255};
    private static final int[][] Y={
        X,{2,10,26,56,94,136,186,217,238,253},
        {1,14,36,69,105,140,184,213,234,251},
        {1,9,25,56,96,141,193,223,243,255},
        {7,14,28,55,90,133,184,213,231,247},
        {6,17,38,73,110,145,188,215,232,248},
        {2,9,23,52,92,139,192,222,241,252}
    };
    private static final int[][] CACHE=new int[Y.length][];
    private final int[] table;
    int node(int j,float r,float g,float b){
        return table==null?0xff000000|(Math.round(r)<<16)|(Math.round(g)<<8)|Math.round(b):table[j];
    }
    Tone(int[] data){table=data;}
    Tone(int style){
        if(style==0){table=null;return;}
        synchronized(CACHE){
            if(CACHE[style]==null){
                int[] lut=new int[N*N*N];
                for(int g=0;g<N;g++)for(int b=0;b<N;b++)for(int r=0;r<N;r++)
                    lut[r+b*N+g*N*N]=map(style,r*255f/32,g*255f/32,b*255f/32);
                CACHE[style]=lut;
            }
            table=CACHE[style];
        }
    }
    static float smooth(float a,float b,float x){
        float k=Math.max(0,Math.min(1,(x-a)/(b-a)));
        return k*k*(3-2*k);
    }
    private static float curve(int mode,float v){
        int[] y=Y[mode];int j=1;
        while(j<X.length-1&&X[j]<v)j++;
        int i=j-1;
        float span=X[j]-X[i],t=(v-X[i])/span;
        int p=Math.max(0,i-1),q=Math.min(X.length-1,j+1);
        float a=span*(y[j]-y[p])/(X[j]-X[p]),b=span*(y[q]-y[i])/(X[q]-X[i]);
        return y[i]+t*((y[j]-y[i])*t*(3-2*t)+(1-t)*(a*(1-t)-b*t));
    }
    private static int bound(float v){return Math.max(0,Math.min(255,Math.round(v)));}
    static int map(int mode,float r,float g,float b){
        if(mode==0)return 0xff000000|(bound(r)<<16)|(bound(g)<<8)|bound(b);
        if(mode==6){
            int gray=bound(curve(6,.315f*r+.60f*g+.085f*b));
            return 0xff000000|gray*65793;
        }
        float v=.2126f*r+.7152f*g+.0722f*b;
        float range=Math.max(r,Math.max(g,b))-Math.min(r,Math.min(g,b));
        float skin=smooth(0,18,r-g)*smooth(-5,18,g-b)*(1-smooth(92,178,range))*
            smooth(10,56,v)*(1-smooth(226,255,v));
        float foliage=smooth(0,62,g-r)*smooth(0,52,g-b);
        float sky=smooth(0,65,b-r)*smooth(-6,35,b-g);
        float mid=smooth(0,49,v)*(1-smooth(194,255,v));
        float l=curve(mode,v);
        float sat,red=0,blue=0;
        if(mode==4){
            // Cyan in the toe, warm key light. Keep skin away from the split-tone axis.
            float low=1-smooth(25,137,v),high=smooth(109,217,v);
            red=(-5.6f*low+5.2f*high)*(1-.6f*skin);
            blue=(6.2f*low-6.3f*high)*(1-.6f*skin);
            sat=.905f+.055f*mid-.12f*foliage+.11f*sky;
        }else if(mode==5){
            // Soft shoulder and mild warm bias with restrained magenta on complexions.
            red=mid*(3.1f+1.5f*skin);blue=-mid*(2.8f+1.5f*foliage);
            sat=.94f+.04f*mid-.105f*foliage-.05f*skin;
        }else if(mode==1){
            // Restrained greens, deeper mid-shadows and slightly cooler blues.
            sat=1-.035f*mid-.09f*foliage+.035f*sky;
            blue=1.8f*sky*mid;
            red=.8f*skin;
        }else if(mode==2){
            // Gentle toe and shoulder, smooth complexion protection, neutral grey axis.
            sat=1+.04f*mid-.055f*foliage-.08f*skin;
            red=1.8f*skin+.8f*foliage;
            blue=-1.45f*skin+1.1f*foliage;
        }else{
            sat=1+.18f*mid+.055f*sky+.03f*foliage;
            red=1.6f*smooth(12,94,r-g)*mid;
            blue=1.6f*sky*mid;
        }
        l+=(v-l)*skin*.48f;
        sat+=(1-sat)*skin*.73f;
        float dr=(r-v)*sat+red,dg=(g-v)*sat,db=(b-v)*sat+blue;
        float hi=Math.max(dr,Math.max(dg,db)),lo=Math.min(dr,Math.min(dg,db));
        float scale=1;
        if(hi>255-l)scale=(255-l)/hi;
        if(lo< -l)scale=Math.min(scale,-l/lo);
        return 0xff000000|(bound(l+scale*dr)<<16)|(bound(l+scale*dg)<<8)|bound(l+scale*db);
    }
    // Tetrahedral interpolation preserves the neutral diagonal. Round each channel once.
    private static int channel(int a,int b,int c,int d,int u,int v,int w,int shift){
        return (((a>>>shift&255)*(256-u)+(b>>>shift&255)*(u-v)+(c>>>shift&255)*(v-w)+(d>>>shift&255)*w+128)>>>8)<<shift;
    }
    private static int axis(int x){return (x*8192+127)/255;}
    void apply(int[] pixels,int count){
        if(table==null)return;
        final int plane=N*N;
        for(int i=0;i<count;i++){
            int pixel=pixels[i],r=axis((pixel>>>16)&255),g=axis((pixel>>>8)&255),b=axis(pixel&255);
            int x=Math.min(31,r>>8),y=Math.min(31,g>>8),z=Math.min(31,b>>8);
            int j=x+y*plane+z*N;
            r-=x<<8;g-=y<<8;b-=z<<8;
            int u=1,v=plane,w=N,temp;
            if(r<g){temp=r;r=g;g=temp;temp=u;u=v;v=temp;}
            if(g<b){temp=g;g=b;b=temp;temp=v;v=w;w=temp;}
            if(r<g){temp=r;r=g;g=temp;temp=u;u=v;v=temp;}
            int a=table[j],m=table[j+u],p=table[j+u+v],d=table[j+u+v+w];
            pixels[i]=0xff000000|channel(a,m,p,d,r,g,b,16)|channel(a,m,p,d,r,g,b,8)|channel(a,m,p,d,r,g,b,0);
        }
    }
    ByteBuffer rgba(){
        ByteBuffer buf=ByteBuffer.allocateDirect(N*N*N*4);
        for(int c:table)buf.put((byte)(c>>16)).put((byte)(c>>8)).put((byte)c).put((byte)255);
        buf.flip();return buf;
    }
}
