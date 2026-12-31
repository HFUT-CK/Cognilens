package cn.cj.lightcam;

import java.nio.ByteBuffer;
import java.util.Random;

/** Spatial effects in source coordinates. The decoder supplies a halo around
 * each strip so that every sample sees its real neighbours across strip edges. */
final class Finish {
    static final int[] DX={3,-3,0,0, 7,-7,7,-7, 10,-10,0,0};
    static final int[] DY={0,0,3,-3, 7,7,-7,-7, 0,0,10,-10};
    static final int TILE=128;
    private static final byte[] NOISE=new byte[TILE*TILE];
    static {
        Random r=new Random(972817L);
        for(int i=0;i<NOISE.length;i++)NOISE[i]=(byte)((r.nextInt(256)+r.nextInt(256)+1)/2);
    }
    static ByteBuffer noise(){
        ByteBuffer b=ByteBuffer.allocateDirect(NOISE.length);
        b.put(NOISE);b.flip();return b;
    }
    static int radius(int style,int w,int h){
        return style==4||style==5?Math.max(2,Math.min(32,Math.round(.006f*Math.min(w,h)))):0;
    }
    private static int clip(int x,int high){return x<0?0:Math.min(high,x);}
    private static int rgb(float r,float g,float b){
        return 0xff000000 | Taste.clip(r)<<16 | Taste.clip(g)<<8 | Taste.clip(b);
    }
    static void strip(Tone tone,int style,int[] src,int[] out,int w,int height,int inputRows,int offset,int top,int rows,int radius){
        if(radius!=0){
            int[] dx=new int[DX.length],dy=new int[DY.length];
            for(int k=0;k<dx.length;k++){
                dx[k]=Math.round(DX[k]*radius/10f);
                dy[k]=Math.round(DY[k]*radius/10f);
            }
            int[] line=new int[dy.length];
            for(int y=0;y<rows;y++){
                for(int k=0;k<dy.length;k++)line[k]=w*clip(y+offset+dy[k],inputRows-1);
                for(int x=0;x<w;x++){
                    int c=src[(y+offset)*w+x],r=c>>16&255,g=c>>8&255,b=c&255;
                    int sr=0,sg=0,sb=0;
                    for(int k=0;k<line.length;k++){
                        int n=src[line[k]+clip(x+dx[k],w-1)];
                        int weight=k<4?3:1;
                        sr+=(n>>16&255)*weight;sg+=(n>>8&255)*weight;sb+=(n&255)*weight;
                    }
                    float ar=sr*.05f,ag=sg*.05f,ab=sb*.05f;
                    float glow=Math.max(0,(ar-r)*.2126f+(ag-g)*.7152f+(ab-b)*.0722f);
                    if(style==5){
                        // Diffuse bright areas into their surroundings, retain a sharp core.
                        out[y*w+x]=rgb(r+.21f*(ar-r)+.22f*glow,g+.21f*(ag-g)+.19f*glow,b+.21f*(ab-b)+.17f*glow);
                    }else{
                        float halo=glow*Tone.smooth(100,205,ag);
                        out[y*w+x]=rgb(r+.24f*halo,g+.078f*halo,b+.025f*halo);
                    }
                }
            }
        }
        tone.apply(out,rows*w);
        // Optical falloff in full-frame coordinates. Never reset the centre at a strip boundary.
        if(style==1){
            float[] dx2=new float[w];
            for(int x=0;x<w;x++){
                float u=(2*x+1f)/w-1;
                dx2[x]=u*u;
            }
            for(int y=0;y<rows;y++){
                float v=(2*(top+y)+1f)/height-1;
                for(int x=0;x<w;x++){
                    float r2=.5f*(dx2[x]+v*v);
                    if(r2<=.07f)continue;
                    int i=y*w+x,c=out[i];
                    float gain=1-.255f*Tone.smooth(.07f,1f,r2);
                    out[i]=rgb((c>>16&255)*gain,(c>>8&255)*gain,(c&255)*gain);
                }
            }
        }
        if(style==4||style==6){
            for(int y=0;y<rows;y++)for(int x=0;x<w;x++){
                int i=y*w+x,c=out[i],g=c>>8&255;
                int seed=NOISE[((y+top)&127)*TILE+(x&127)]&255;
                float strength=(style==4?15:11)*(.35f+.65f*(1-Math.abs(g/127.5f-1)));
                float grain=(seed/127.5f-1)*strength;
                out[i]=rgb((c>>16&255)+grain,g+grain,(c&255)+grain);
            }
        }
    }
}
