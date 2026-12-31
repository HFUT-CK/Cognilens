package cn.cj.lightcam;

import java.nio.ByteBuffer;

/** Original sRGB looks. 33 x 33 x 33 CLUT shared between photo CPU and video GL. */
final class Tone {
    static final int N=33;
    private static final int[] X={0,12,32,64,100,135,180,212,236,255};
    private static final int[][] Y={
        X,{1,5,16,39,76,122,182,218,239,252},
        {1,13,39,81,123,157,196,222,239,254},
        {0,6,19,48,93,153,214,236,247,255},
        {18,23,35,57,87,127,177,208,226,239},
        {13,24,48,91,132,164,200,221,236,249},
        {0,4,14,39,84,144,209,235,248,255}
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
        // Split tones taper at white. Saturated pixels are compressed to fit
        // the output gamut by a single factor, so clipping doesn't shift hue.
        float low=1-smooth(22,142,v),high=smooth(98,208,v)*(1-smooth(218,255,v));
        float sat,red=0,green=0,blue=0;
        switch(mode){
            case 1: // Classic: dense shadows, muted olive greens, cool deep blues.
                // Restrained chroma and a slight cool/warm crossover. Preserve red accents.
                float crimson=smooth(22,105,r-g)*(1-skin);
                sat=.72f-.20f*foliage+.16f*sky+.15f*skin+.21f*crimson;
                red=mid*(4*skin+8*foliage-6*sky+3*crimson-3*low)+3*high;
                green=-mid*(4*foliage+4*sky+2*crimson);
                blue=mid*(6*sky-10*foliage+4*low)-6*high;
                break;
            case 2: // Natural: brighter midtones, warm skin, greens leaning away from yellow.
                // Keep the grey axis neutral and roll off colour near specular whites.
                sat=1+mid*(.125f-.17f*skin-.16f*foliage-.06f*sky);
                red=mid*(5*skin-8*foliage-5*sky);
                green=mid*(2*skin+6*sky+2*foliage);
                blue=mid*(11*foliage-4*skin+2*sky);
                break;
            case 3: // Vivid: high local colour contrast, avoid overdriving already pure colours.
                // Focus vibrance on moderately coloured surfaces. Don't amplify grey noise.
                float colour=smooth(3,25,range)*(1-.82f*smooth(90,225,range));
                sat=1+(.67f+.09f*sky+.035f*foliage)*mid*colour;
                red=mid*(8*smooth(20,100,r-g)-4*sky+4*foliage);
                green=mid*(2*foliage-3*sky);
                blue=mid*(9*sky-5*foliage);
                break;
            case 4: // Film print: raised cyan toe, amber shoulder, restrained green channel.
                sat=.80f+.06f*mid-.16f*foliage+.13f*sky;
                red=(-13*low+13*high-6*sky*mid)*(1-.55f*skin);
                green=4*low+2*high-4*foliage*mid;
                blue=(14*low-17*high+5*sky*mid)*(1-.4f*skin);
                break;
            case 5: // Diffusion portrait: luminous mids, gentle rose tint, soft whites.
                sat=.79f+.07f*mid-.18f*foliage;
                red=mid*(9+2*skin);
                green=-mid*(2+2*foliage);
                blue=mid*(-3-4*skin)+3*low;
                break;
            default:throw new IllegalArgumentException("Unknown look");
        }
        l+=(v-l)*skin*(mode==5?.21f:mode==2?.25f:.38f);
        sat+=(1-sat)*skin*(mode==3?.80f:.68f);
        float dr=(r-v)*sat+red,dg=(g-v)*sat+green,db=(b-v)*sat+blue;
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
