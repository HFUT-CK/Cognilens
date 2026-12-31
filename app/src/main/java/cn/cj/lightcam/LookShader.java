package cn.cj.lightcam;

/** One renderer for the live finder and encoded video. The 2D input variant
 * also runs against fixed test frames in a desktop GLES context. */
final class LookShader {
    static String fragment(boolean external){
        StringBuilder taps=new StringBuilder();
        for(int i=0;i<Finish.DX.length;i++){
            taps.append("sum+=").append(i<4?"3.0":"1.0").append("*texture2D(lens,cam+px*floor(vec2(")
                .append(Finish.DX[i]).append(".0,").append(Finish.DY[i]).append(".0)*radius*.1+.5)).rgb;\n");
        }
        return (external?"#extension GL_OES_EGL_image_external : require\n":"")+
            "#ifdef GL_FRAGMENT_PRECISION_HIGH\nprecision highp float;\n#else\nprecision mediump float;\n#endif\n"+
            "uniform "+(external?"samplerExternalOES":"sampler2D")+" lens;\n"+
            "uniform sampler2D logo,lut,grainMap;\n"+
            "varying vec2 cam;varying vec2 uv;\n"+
            "uniform vec2 px;uniform float radius;uniform int look;uniform bool graded;\n"+
            // GL_LINEAR interpolates R and G inside a slice. Interpolate B explicitly.
            "vec3 grade(vec3 c){vec3 p=clamp(c,0.,1.)*32.;"+
            "float z=min(31.,floor(p.b));vec2 a=vec2((p.r+33.*z+.5)/1089.,(p.g+.5)/33.);"+
            "return mix(texture2D(lut,a).rgb,texture2D(lut,a+vec2(1./33.,0.)).rgb,p.b-z);}\n"+
            "void main(){vec3 c=texture2D(lens,cam).rgb;\n"+
            "if(look==4||look==5){vec3 sum=vec3(0.);\n"+taps+
            "vec3 avg=sum*.05;float glow=max(0.,dot(avg-c,vec3(.2126,.7152,.0722)));"+
            "if(look==5)c=mix(c,avg,.21)+glow*vec3(.22,.19,.17);"+
            "else c+=glow*smoothstep(100./255.,205./255.,avg.g)*vec3(.24,.078,.025);}\n"+
            "if(graded)c=grade(c);\n"+
            "if(look==1){vec2 pos=cam*2.-1.;c*=1.-.255*smoothstep(.07,1.,.5*dot(pos,pos));}\n"+
            "if(look==4||look==6){float noise=texture2D(grainMap,cam/(px*128.)).r*2.-1.;"+
            "c+=vec3(noise*(look==4?15.:11.)/255.*(.35+.65*(1.-abs(2.*c.g-1.))));}\n"+
            "vec4 wm=texture2D(logo,uv);gl_FragColor=vec4(c*(1.-wm.a)+wm.rgb,1.);}";
    }
}
