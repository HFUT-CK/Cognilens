package cn.cj.lightcam;

/** Small luminance pyramid input, independent of the camera stream and the rendered photo. */
final class Framing {
    final int w,h;
    final int[] gray;
    int mean,bright,dark,detail;
    Framing(int w,int h,int[] argb){
        this.w=w;this.h=h;gray=new int[w*h];
        for(int i=0;i<w*h;i++){
            int l=gray[i]=AutoShot.gray(argb[i]);mean+=l;
            if(l>=247)bright++;
            if(l<25)dark++;
            if(i>=w&&i%w>0)detail+=Math.abs(l-gray[i-w])+Math.abs(l-gray[i-1]);
        }
        mean/=w*h;detail/=w*h;
    }
    String lighting(){
        if(bright>w*h*.08)return "高光面积偏大，避开直射光或降低曝光";
        if(mean<62||dark>w*h*.48)return "暗部较多，靠近光源并保持稳定";
        return "亮度适中，留意主体和背景的明暗分离";
    }
    Vision local(float zoom,float fx,float fy,String request){
        Vision v=new Vision();v.zoom=zoom;v.light=lighting();
        v.hdr=bright>w*h*.025&&dark>w*h*.16;
        v.ev=bright>w*h*.08?-.67f:mean<65?.33f:0;
        v.tone[6]=bright>w*h*.03?-12:0;v.tone[4]=dark>w*h*.2?10:0;
        Taste.Edit edit=Taste.parse(request);
        if(edit!=null){
            if(edit.topic>=0)v.topic=edit.topic;
            for(int i=0;i<7;i++)if(edit.delta[i]!=0)v.tone[i]=edit.delta[i];
        }
        // A detected face or a user tap takes precedence over a texture peak.
        if(fx>=0){v.tracked=true;v.x=fx;v.y=fy;v.topic=1;v.reason="以人脸双眼中点为参考，给视线方向留空间";}
        else{
            long best=0;
            for(int y=9;y<h-9;y+=4)for(int x=9;x<w-9;x+=4){
                int sum=0;
                for(int j=y-7;j<=y+7;j++)for(int i=x-7;i<=x+7;i++){
                    int k=j*w+i;
                    sum+=Math.abs(gray[k-1]-gray[k+1])+Math.abs(gray[k-w]-gray[k+w]);
                }
                long score=Math.round(sum*(1-.55*(Math.abs(x/(float)w-.5)+Math.abs(y/(float)h-.5))));
                if(score>best){best=score;v.x=x/(float)w;v.y=y/(float)h;}
            }
            v.tracked=best>2700;
            v.reason=v.tracked?"以局部纹理丰富的区域为参考，点按取景画面可改选主体":"主体纹理不明显，请点选主体的清晰边缘";
        }
        v.tx=v.x<.44f?1/3f:v.x>.56f?2/3f:.5f;
        v.ty=fx>=0?1/3f:v.y<.42f?1/3f:v.y>.58f?2/3f:.5f;
        if(Taste.has(request,"左边","左侧","靠左"))v.tx=1/3f;
        if(Taste.has(request,"右边","右侧","靠右"))v.tx=2/3f;
        if(Taste.has(request,"居中","正中","对称"))v.tx=.5f;
        v.tip=v.tracked?"让白色标记靠近金色目标":"点选主体，选择清晰的细节";
        v.background="检查四周是否有被截断的物体，避开杂乱背景";
        return v;
    }
    static String direction(float x,float y,float tx,float ty){
        float dx=tx-x,dy=ty-y;
        if(Math.hypot(dx,dy)<.043)return "主体已对齐";
        return "让主体向"+(Math.abs(dx)>.027?(dx<0?"左":"右"):"")+(Math.abs(dy)>.027?(dy<0?"上":"下"):"")+"移";
    }

    /** Match a fixed reference patch with zero-mean normalized correlation to avoid drift.
     * Reject flat patches, occlusion and repeated patterns instead of inventing motion. */
    static final class Tracker {
        final Framing ref;
        final int x0,y0;
        final float zoom;
        float x,y;
        boolean found;
        int misses;
        Tracker(Framing f,float x,float y,float zoom){
            ref=f;this.x=x;this.y=y;this.zoom=zoom;
            x0=Math.round(x*(f.w-1));y0=Math.round(y*(f.h-1));
        }
        double score(Framing frame,int cx,int cy,float scale){
            int n=0,sa=0,sb=0,aa=0,bb=0,ab=0;
            for(int j=-10;j<=10;j+=2){
                int r=y0+j,t=cy+Math.round(j*scale);
                if(r<0||r>=ref.h||t<0||t>=frame.h)continue;
                for(int i=-10;i<=10;i+=2){
                    int u=x0+i,v=cx+Math.round(i*scale);
                    if(u<0||u>=ref.w||v<0||v>=frame.w)continue;
                    int a=ref.gray[r*ref.w+u],b=frame.gray[t*frame.w+v];
                    sa+=a;sb+=b;aa+=a*a;bb+=b*b;ab+=a*b;n++;
                }
            }
            double va=aa*(double)n-sa*(double)sa,vb=bb*(double)n-sb*(double)sb;
            if(n<42||va<36*n*n||vb<36*n*n)return -1;
            return (ab*(double)n-sa*(double)sb)/Math.sqrt(va*vb);
        }
        boolean update(Framing f,float current){
            float scale=current/zoom;
            if(scale<.42f||scale>3.2f||ref.w!=f.w||ref.h!=f.h)return found=false;
            int cx=Math.round(x*(f.w-1)),cy=Math.round(y*(f.h-1)),bx=cx,by=cy;
            int radius=misses>0||!found?34:14;
            double best=-1,second=-1;
            for(int j=Math.max(0,cy-radius);j<=Math.min(f.h-1,cy+radius);j++){
                for(int i=Math.max(0,cx-radius);i<=Math.min(f.w-1,cx+radius);i++){
                    double s=score(f,i,j,scale);
                    if(s>best){
                        if(Math.abs(i-bx)+Math.abs(j-by)>9)second=best;
                        best=s;bx=i;by=j;
                    }else if(Math.abs(i-bx)+Math.abs(j-by)>9)second=Math.max(second,s);
                }
            }
            found=best>.64&&best-second>.035;
            if(found){x=bx/(float)(f.w-1);y=by/(float)(f.h-1);misses=0;}else misses++;
            return found;
        }
    }
}
