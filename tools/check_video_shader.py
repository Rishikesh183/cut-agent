"""Compile the actual GLES2 editor shader in headless Edge WebGL and check pixels.

Uses an isolated temporary browser profile, no network/media/API keys. This checks
shader syntax/math on desktop SwiftShader, not Android codec or driver behavior.
Run: python tools/check_video_shader.py
"""
from pathlib import Path
import html
import json
import os
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
source = (ROOT / 'app/src/main/java/com/cutagent/editor/engine/EditorShader.kt').read_text(encoding='utf-8')
vertex = re.search(r'const val VERTEX="""(.*?)"""', source, re.S).group(1)
fragment = re.search(r'const val FRAGMENT="""(.*?)"""', source, re.S).group(1)
catalog = (ROOT / 'app/src/main/java/com/cutagent/editor/model/VideoLooks.kt').read_text(encoding='utf-8')
looks = []
for match in re.finditer(r'VideoLook\("([^"]+)","[^"]+","[^"]+"([^)]*)\)', catalog):
    values = dict(brightness=0, contrast=1, saturation=1, gamma=1, warmth=0, tint=0, fade=0, sepia=0)
    for name, value in re.findall(r'(\w+)=(-?[\d.]+)f', match[2]):
        values[name] = float(value)
    looks.append(dict(id=match[1], **values))
effects = re.findall(r'VideoEffectPreset\("([^"]+)"', catalog)
assert len(looks) == 25 and len(effects) == 23
script = r'''
const canvas=document.querySelector('canvas'),gl=canvas.getContext('webgl',{preserveDrawingBuffer:true});
function assert(ok,msg){if(!ok)throw new Error(msg);}
assert(gl,'WebGL unavailable');
function shader(type,text){const s=gl.createShader(type);gl.shaderSource(s,text);gl.compileShader(s);assert(gl.getShaderParameter(s,gl.COMPILE_STATUS),gl.getShaderInfoLog(s));return s;}
const p=gl.createProgram();gl.attachShader(p,shader(gl.VERTEX_SHADER,VERTEX));gl.attachShader(p,shader(gl.FRAGMENT_SHADER,FRAGMENT));gl.linkProgram(p);assert(gl.getProgramParameter(p,gl.LINK_STATUS),gl.getProgramInfoLog(p));gl.useProgram(p);
const uniforms={};for(let i=0;i<gl.getProgramParameter(p,gl.ACTIVE_UNIFORMS);i++){const u=gl.getActiveUniform(p,i);uniforms[u.name]={type:u.type,loc:gl.getUniformLocation(p,u.name)};}
function set(name,value){const u=uniforms[name];assert(u,'Missing active uniform '+name);const f=Array.isArray(value)?value:[value];if(u.type===gl.INT || u.type===gl.SAMPLER_2D)gl.uniform1i(u.loc,f[0]);else if(f.length===1)gl.uniform1f(u.loc,f[0]);else gl['uniform'+f.length+'fv'](u.loc,f);}
const defaults={uTexture:0,uSize:[64,64],uFit:[1,1],uStretch:[1,1],uCrop:[0,0,1,1],uBackground:[0,0,0],uGrade:[0,1,1,1],uLookGrade:[0,1,1,1],uLookTone:[0,0,0,0],uLookAmount:0,uTone:[0,0,0],uFxType:0,uFx:[.6,.37],uPose:[1,0,0,0],uFlip:[1,1],uAlpha:1,uTransition:[0,0],uTransitionFx:[0,0,0],uReveal:0,uRevealProgress:0,uTransparent:0,uOpacity:1,uGhost:[0,1],uKeyBlur:0,uPointFlash:0,uFrame:[0,0,0,16],uFrameColor:[1,1,1],uShadowColor:[0,0,0],uShadowOffset:[0,8],uFrameSize:[64,64],uBackgroundFit:[1,1],uBlurFill:[0,.6,.15],uSceneType:0,uSceneStart:[0,0,0],uSceneEnd:[0,0,0],uSceneDirection:[1,0],uVignette:0,uMirror:0,uShape:0,uMask:[.5,.5,.5,0],uMaskSize:[64,64],uMaskLocal:0,uAngle:0,uInvert:0};
Object.entries(defaults).forEach(([n,v])=>set(n,v));assert(Object.keys(uniforms).every(n=>n in defaults),'Uninitialized uniform');
const buffer=gl.createBuffer();gl.bindBuffer(gl.ARRAY_BUFFER,buffer);gl.bufferData(gl.ARRAY_BUFFER,new Float32Array([-1,-1,1,-1,-1,1,1,1]),gl.STATIC_DRAW);const pos=gl.getAttribLocation(p,'aPosition');gl.vertexAttribPointer(pos,2,gl.FLOAT,false,0,0);gl.enableVertexAttribArray(pos);
const tex=gl.createTexture();gl.activeTexture(gl.TEXTURE0);gl.bindTexture(gl.TEXTURE_2D,tex);gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.NEAREST);gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MAG_FILTER,gl.NEAREST);gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_S,gl.CLAMP_TO_EDGE);gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_T,gl.CLAMP_TO_EDGE);
function texture(data){gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA,data.length/4,1,0,gl.RGBA,gl.UNSIGNED_BYTE,new Uint8Array(data));}
texture([200,100,50,255]);
function draw(){gl.drawArrays(gl.TRIANGLE_STRIP,0,4);gl.finish();assert(gl.getError()===gl.NO_ERROR,'GL error');const data=new Uint8Array(64*64*4);gl.readPixels(0,0,64,64,gl.RGBA,gl.UNSIGNED_BYTE,data);return data;}
function pixel(data,x=32,y=32){return Array.from(data.slice((y*64+x)*4,(y*64+x)*4+4));}
function near(a,b,t=2){return a.every((v,i)=>Math.abs(v-b[i])<=t);}
const normal=pixel(draw());assert(near(normal,[200,100,50,255]),'Neutral output '+normal);
for(const look of LOOKS){set('uLookGrade',[look.brightness,look.contrast,look.saturation,look.gamma]);set('uLookTone',[look.warmth,look.tint,look.fade,look.sepia]);set('uLookAmount',look.id==='none'?0:1);const actual=pixel(draw());if(look.id==='mono')assert(Math.max(...actual.slice(0,3))-Math.min(...actual.slice(0,3))<=1,'Mono is not grayscale');set('uLookAmount',0);assert(near(pixel(draw()),normal),'Zero filter strength must be neutral: '+look.id);}
set('uOpacity',.25);assert(near(pixel(draw()),[50,25,13,255]),'Main opacity does not reveal black canvas');set('uTransparent',1);assert(near(pixel(draw()),[200,100,50,64]),'Overlay opacity must preserve alpha');set('uOpacity',1);
set('uShape',1);const circle=draw();assert(pixel(circle,0,0)[3]===0 && pixel(circle)[3]===255,'Mask alpha');set('uInvert',1);const inverse=draw();assert(pixel(inverse,0,0)[3]===255 && pixel(inverse)[3]===0,'Invert mask');set('uShape',0);set('uInvert',0);
texture([255,0,0,255,0,0,255,255]);let data=draw();assert(near(pixel(data,8),[255,0,0,255]) && near(pixel(data,55),[0,0,255,255]),'Texture fixture');set('uMirror',1);data=draw();assert(near(pixel(data,8),pixel(data,55)),'Left mirror must reflect left half');set('uMirror',0);set('uFlip',[-1,1]);assert(near(pixel(draw(),8),[0,0,255,255]),'Horizontal flip');set('uFlip',[1,1]);
for(let id=0;id<EFFECTS.length;id++){set('uFxType',id);const a=draw(),b=draw();assert(a.every((v,i)=>v===b[i]),'Effect must be deterministic: '+EFFECTS[id]);}

set('uFxType',0);texture([200,100,50,255]);
set('uPointFlash',1);assert(near(pixel(draw()),[255,255,255,255]),'Point flash endpoint');set('uPointFlash',0);
set('uGhost',[1,.5]);assert(pixel(draw())[3]>=127 && pixel(draw())[3]<=128,'Photo crossfade alpha');set('uGhost',[0,1]);
set('uFit',[.5,.5]);set('uFrameSize',[32,32]);set('uFrame',[4,8,.5,8]);set('uTransparent',1);
let frame=draw();assert(near(pixel(frame,14,32).slice(0,3),[255,255,255]),'White border outside photo');assert(pixel(frame,10,27)[3]>0,'Drop shadow outside border');
set('uFrame',[0,0,0,16]);set('uTransparent',0);set('uBlurFill',[1,.8,.15]);set('uBackgroundFit',[1,2]);
assert(pixel(draw(),0,0)[0]>100,'Blur fill must replace bars with source colors');
set('uBlurFill',[0,.6,.15]);set('uFit',[1,1]);set('uFrameSize',[64,64]);
texture([255,0,0,255,0,0,255,255]);set('uKeyBlur',1);let blurred=pixel(draw(),31,32);assert(blurred[0]>0 && blurred[2]>0,'Key blur must blend source samples');set('uKeyBlur',0);
set('uTransparent',0);

for(let reveal=1;reveal<=7;reveal++){set('uReveal',reveal);set('uRevealProgress',1);assert(near(pixel(draw()),[0,0,0,255]),'Reveal endpoint '+reveal);}
document.querySelector('#result').textContent=JSON.stringify({ok:true,filters:LOOKS.length-1,effects:EFFECTS.length-1,checks:['compile/link','neutral','grayscale','zero strength','main/overlay opacity','mask/invert alpha','mirror/flip','deterministic effects','transition endpoints','point flash','photo crossfade alpha','polaroid border/shadow','blurred fill','keyframe blur'],maxFragmentUniformVectors:gl.getParameter(gl.MAX_FRAGMENT_UNIFORM_VECTORS)});
'''
script = ('const VERTEX='+json.dumps(vertex)+';const FRAGMENT='+json.dumps(fragment)+';const LOOKS='+json.dumps(looks)+';const EFFECTS='+json.dumps(effects)+';\n'+script)
page = '<!doctype html><canvas width="64" height="64"></canvas><pre id="result">pending</pre><script>try {'+script+'}catch(e){document.querySelector("#result").textContent=JSON.stringify({ok:false,error:String(e)});}</script>'
edge = next((p for p in [Path(os.environ.get('PROGRAMFILES(X86)',''))/'Microsoft/Edge/Application/msedge.exe',Path(os.environ.get('PROGRAMFILES',''))/'Microsoft/Edge/Application/msedge.exe'] if p.is_file()),None)
assert edge, 'Microsoft Edge executable not found'
folder = ROOT / '.build-tmp'
folder.mkdir(exist_ok=True)
with tempfile.TemporaryDirectory(prefix='shader-check-',dir=folder,ignore_cleanup_errors=True) as work:
    path=Path(work).resolve()
    assert path.is_relative_to(folder.resolve())
    document=path/'check.html';document.write_text(page,encoding='utf-8')
    result=subprocess.run([str(edge),'--headless=new','--no-first-run','--no-default-browser-check','--disable-background-networking','--disable-extensions','--use-angle=swiftshader','--enable-unsafe-swiftshader',f'--user-data-dir={path / "profile"}','--dump-dom',document.as_uri()],capture_output=True,timeout=90,creationflags=getattr(subprocess,'CREATE_NO_WINDOW',0))
    dom=result.stdout.decode('utf-8',errors='replace')
    found=re.search(r'<pre id="result">(.*?)</pre>',dom,re.S)
    assert found, 'Headless browser did not return a result'
    outcome=json.loads(html.unescape(found[1]));print(json.dumps(outcome))
    assert outcome.get('ok'), outcome
