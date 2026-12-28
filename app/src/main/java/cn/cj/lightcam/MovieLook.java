package cn.cj.lightcam;

import android.graphics.*;
import android.opengl.EGL14;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.EGLConfig;
import android.opengl.EGLExt;
import android.opengl.GLES11Ext;
import android.opengl.GLUtils;
import android.os.*;
import android.view.Surface;
import java.nio.*;
import java.util.concurrent.*;
import static android.opengl.GLES20.*;
import static android.opengl.EGL14.*;

final class MovieLook {
    private final HandlerThread thread=new HandlerThread("LightCam-GL");
    private final Handler gl;
    private final int width,height;
    private final Runnable error;
    private EGLDisplay display=EGL_NO_DISPLAY;
    private EGLContext context=EGL_NO_CONTEXT;
    private EGLSurface window=EGL_NO_SURFACE;
    private SurfaceTexture input;
    private Surface source;
    private int program;
    private final FloatBuffer vertices=ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private final float[] transform=new float[16];
    private volatile boolean done;
    private static final int OES=GLES11Ext.GL_TEXTURE_EXTERNAL_OES;
    MovieLook(Surface output,int w,int h,int style,int stamp,int rotation,Taste recipe,Runnable failure)throws Exception{
        width=w;height=h;error=failure;thread.start();gl=new Handler(thread.getLooper());
        FutureTask<Void> task=new FutureTask<>(()->{init(output,style,stamp,rotation,recipe);return null;});
        gl.post(task);
        try{task.get(2500,TimeUnit.MILLISECONDS);}catch(Exception e){close();throw e;}
    }
    Surface surface(){return source;}
    private int shader(int type,String text){
        int id=glCreateShader(type);glShaderSource(id,text);glCompileShader(id);
        int[] ok=new int[1];glGetShaderiv(id,GL_COMPILE_STATUS,ok,0);
        if(ok[0]==0)throw new IllegalStateException(glGetShaderInfoLog(id));return id;
    }
    private int texture(int target){
        int[] ids=new int[1];glGenTextures(1,ids,0);glBindTexture(target,ids[0]);
        glTexParameteri(target,GL_TEXTURE_MIN_FILTER,GL_LINEAR);glTexParameteri(target,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
        glTexParameteri(target,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);glTexParameteri(target,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
        return ids[0];
    }
    private void init(Surface output,int style,int stamp,int rotation,Taste recipe){
        boolean useColor=style!=0||recipe.active();
        display=eglGetDisplay(EGL_DEFAULT_DISPLAY);
        int[] v=new int[2];if(!eglInitialize(display,v,0,v,1))throw new IllegalStateException();
        EGLConfig[] cfg=new EGLConfig[1];
        int[] attributes={EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES2_BIT,EGL_SURFACE_TYPE,EGL_WINDOW_BIT,0x3142,1,EGL_NONE};
        if(!eglChooseConfig(display,attributes,0,cfg,0,1,v,0)||v[0]==0)throw new IllegalStateException();
        context=eglCreateContext(display,cfg[0],EGL_NO_CONTEXT,new int[]{EGL_CONTEXT_CLIENT_VERSION,2,EGL_NONE},0);
        window=eglCreateWindowSurface(display,cfg[0],output,new int[]{EGL_NONE},0);
        if(!eglMakeCurrent(display,window,window,context))throw new IllegalStateException();
        String vs="attribute vec2 pos;uniform mat4 tr;varying vec2 cam;varying vec2 uv;void main(){gl_Position=vec4(pos,0.,1.);vec2 p=pos*.5+.5;cam=(tr*vec4(p,0.,1.)).xy;uv=vec2(p.x,1.-p.y);}";
        String fs="#extension GL_OES_EGL_image_external : require\n"+
            "#ifdef GL_FRAGMENT_PRECISION_HIGH\nprecision highp float;\n#else\nprecision mediump float;\n#endif\n"+
            "uniform samplerExternalOES lens;uniform sampler2D logo;varying vec2 cam;varying vec2 uv;"+
            (!useColor?"":"uniform sampler2D lut;vec3 grade(vec3 c){vec3 p=clamp(c,0.,1.)*32.;"+
            "float z=min(31.,floor(p.b));vec2 a=vec2((p.r+33.*z+.5)/1089.,(p.g+.5)/33.);"+
            "return mix(texture2D(lut,a).rgb,texture2D(lut,a+vec2(1./33.,0.)).rgb,p.b-z);}")+
            "void main(){vec3 rgb=texture2D(lens,cam).rgb;"+(!useColor?"":"rgb=grade(rgb);")+
            "vec4 wm=texture2D(logo,uv);gl_FragColor=vec4(rgb*(1.-wm.a)+wm.rgb,1.);}";
        program=glCreateProgram();glAttachShader(program,shader(GL_VERTEX_SHADER,vs));glAttachShader(program,shader(GL_FRAGMENT_SHADER,fs));
        glLinkProgram(program);glGetProgramiv(program,GL_LINK_STATUS,v,0);
        if(v[0]==0)throw new IllegalStateException(glGetProgramInfoLog(program));
        glUseProgram(program);glViewport(0,0,width,height);
        int pos=glGetAttribLocation(program,"pos");
        vertices.put(new float[]{-1,-1,1,-1,-1,1,1,1}).position(0);
        glVertexAttribPointer(pos,2,GL_FLOAT,false,0,vertices);glEnableVertexAttribArray(pos);
        if(useColor){
            glActiveTexture(GL_TEXTURE2);texture(GL_TEXTURE_2D);
            glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA,Tone.N*Tone.N,Tone.N,0,GL_RGBA,GL_UNSIGNED_BYTE,recipe.blend(new Tone(style)).rgba());
            glUniform1i(glGetUniformLocation(program,"lut"),2);
        }
        glActiveTexture(GL_TEXTURE1);texture(GL_TEXTURE_2D);
        Bitmap mark=Bitmap.createBitmap(stamp!=0?width:1,stamp!=0?height:1,Bitmap.Config.ARGB_8888);
        if(stamp!=0){
            Bitmap upright=Bitmap.createBitmap(rotation%180==0?width:height,rotation%180==0?height:width,Bitmap.Config.ARGB_8888);
            Look.mark(new Canvas(upright),stamp,Look.time(),"VIDEO   /   "+width+" × "+height);
            Canvas canvas=new Canvas(mark);canvas.translate(width/2f,height/2f);canvas.rotate(-rotation);
            canvas.drawBitmap(upright,-upright.getWidth()/2f,-upright.getHeight()/2f,null);upright.recycle();
        }
        GLUtils.texImage2D(GL_TEXTURE_2D,0,mark,0);mark.recycle();glUniform1i(glGetUniformLocation(program,"logo"),1);
        glActiveTexture(GL_TEXTURE0);int tex=texture(OES);glUniform1i(glGetUniformLocation(program,"lens"),0);
        input=new SurfaceTexture(tex);input.setDefaultBufferSize(width,height);source=new Surface(input);
        input.setOnFrameAvailableListener(t->{
            if(done)return;
            try{
                t.updateTexImage();t.getTransformMatrix(transform);
                glUniformMatrix4fv(glGetUniformLocation(program,"tr"),1,false,transform,0);
                glDrawArrays(GL_TRIANGLE_STRIP,0,4);
                EGLExt.eglPresentationTimeANDROID(display,window,t.getTimestamp());
                if(!eglSwapBuffers(display,window))throw new IllegalStateException();
            }catch(RuntimeException ex){if(!done)error.run();}
        },gl);
    }
    void close(){
        if(done)return;done=true;
        gl.post(()->{
            if(source!=null)source.release();
            if(input!=null)input.release();
            if(display!=EGL_NO_DISPLAY){
                eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
                if(window!=EGL_NO_SURFACE)eglDestroySurface(display,window);
                if(context!=EGL_NO_CONTEXT)eglDestroyContext(display,context);
                eglReleaseThread();eglTerminate(display);
            }
            thread.quitSafely();
        });
    }
}
