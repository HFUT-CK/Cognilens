# Offscreen GLES2 driver for testing the production fragment code.
import os,sys,pathlib,ctypes as c
from ctypes import c_void_p as P, c_int as I,c_float as F,c_char_p as S,byref
if len(sys.argv)<3:
    raise SystemExit("Usage: python compare_gles.py ANGLE_DIRECTORY FILTERCHECK_OUTPUT [...]")
folder=pathlib.Path(sys.argv[1]).resolve(strict=True)
fixture=pathlib.Path(sys.argv[2])
gl=c.WinDLL(str(folder/'libGLESv2.dll'))
egl=c.WinDLL(str(folder/'libEGL.dll'))
for n in ('eglGetDisplay','eglCreatePbufferSurface','eglCreateContext'):getattr(egl,n).restype=P
gl.glGetString.restype=S
arr=lambda *args:(I*len(args))(*args)
d=P(egl.eglGetDisplay(0))
assert egl.eglInitialize(d,None,None),hex(egl.eglGetError())
w,h=512,384
config=P()
count=I()
assert egl.eglChooseConfig(d,arr(0x3024,8,0x3023,8,0x3022,8,0x3021,8,0x3040,4,0x3033,1,0x3038),byref(config),1,byref(count)) and count.value
surf=P(egl.eglCreatePbufferSurface(d,config,arr(0x3057,w,0x3056,h,0x3038)))
ctx=P(egl.eglCreateContext(d,config,0,arr(0x3098,2,0x3038)))
assert egl.eglMakeCurrent(d,surf,surf,ctx)
print(gl.glGetString(0x1f01),gl.glGetString(0x1f02))
def shader(kind,source):
    obj=gl.glCreateShader(kind)
    gl.glShaderSource(obj,1,byref(S(source)),None)
    gl.glCompileShader(obj)
    ok=I()
    gl.glGetShaderiv(obj,0x8B81,byref(ok))
    if not ok.value:
        err=c.create_string_buffer(4096)
        gl.glGetShaderInfoLog(obj,len(err),None,err)
        raise RuntimeError(err.value)
    return obj
vert=b'attribute vec2 pos;varying vec2 cam;varying vec2 uv;void main(){gl_Position=vec4(pos,0.,1.);cam=pos*.5+.5;uv=cam;}'
def program(f):
    prg=gl.glCreateProgram()
    gl.glAttachShader(prg,shader(0x8B31,vert))
    gl.glAttachShader(prg,shader(0x8B30,f))
    gl.glLinkProgram(prg)
    ok=I()
    gl.glGetProgramiv(prg,0x8B82,byref(ok))
    if not ok.value:
        err=c.create_string_buffer(4096)
        gl.glGetProgramInfoLog(prg,len(err),None,err)
        raise RuntimeError(err.value)
    return prg
if b'GL_OES_EGL_image_external' in gl.glGetString(0x1f03):
    program((fixture/'camera.frag').read_bytes());print("Camera OES shader linked")
prg=program((fixture/'test.frag').read_bytes())
gl.glUseProgram(prg)
attr=gl.glGetAttribLocation(prg,b'pos')
vertex=(F*8)(-1,-1,1,-1,-1,1,1,1)
gl.glEnableVertexAttribArray(attr)
gl.glVertexAttribPointer(attr,2,0x1406,0,0,vertex)
gl.glViewport(0,0,w,h)
u=lambda n:gl.glGetUniformLocation(prg,n.encode())
gl.glUniform2f(u('px'),F(1/w),F(1/h))
gl.glUniform1f(u('radius'),F(2))
tids=(I*4)()
gl.glGenTextures(4,tids)
def texture(unit,name,W,H,data):
    gl.glActiveTexture(0x84c0+unit)
    gl.glBindTexture(3553,tids[unit])
    for key in (0x2800,0x2801):gl.glTexParameteri(3553,key,0x2600 if unit==3 else 0x2601)
    for key in (0x2802,0x2803):gl.glTexParameteri(3553,key,0x2901 if unit==3 else 0x812F)
    form=0x1909 if unit==3 else 0x1908
    gl.glTexImage2D(3553,0,form,W,H,0,form,0x1401,S(data))
    gl.glUniform1i(u(name),unit)
    assert not gl.glGetError()
for scene in sys.argv[2:]:
    folder=pathlib.Path(scene)
    texture(0,'lens',w,h,(folder/'input.rgba').read_bytes())
    texture(1,'logo',1,1,bytes(4))
    texture(3,'grainMap',128,128,(folder/'noise.bin').read_bytes())
    for k in range(7):
        texture(2,'lut',1089,33,(folder/('tone%d.rgba'%max(k,1))).read_bytes())
        gl.glUniform1i(u('look'),k)
        gl.glUniform1i(u('graded'),int(k!=0))
        gl.glDrawArrays(5,0,4)
        frame=c.create_string_buffer(w*h*4)
        gl.glReadPixels(0,0,w,h,0x1908,0x1401,frame)
        assert not gl.glGetError()
        ref=(folder/('photo%d.rgba'%k)).read_bytes()
        delta=sum(abs(a-b) for a,b in zip(frame.raw,ref))/(w*h*3)
        print(scene,k,'mean error',round(delta,4))
        assert delta<1.0
print("PASS GPU vs CPU")
