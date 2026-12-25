#!/usr/bin/env python3
"""Execute production fragment math on EGL (including software Mesa).

Optional host image check: pip install moderngl numpy pillow, then run this file.
Vulkan push constants become GL uniforms; shader arithmetic is unchanged.
Desktop float precision does not simulate Adreno RelaxedPrecision. Neither host
runtime nor PSNR on these synthetic scenes predicts game quality or mobile cost.
Set LSR_ARTIFACTS to keep reference/input/output PNGs and measured PSNR.
"""
from pathlib import Path
import moderngl, numpy as np, re, json
from PIL import Image,ImageDraw,ImageFont
ctx=moderngl.create_standalone_context(backend='egl',require=450)
r=Path(__file__).resolve().parents[2] / 'winlator/renderer/vulkan'
import tempfile, os
out=Path(os.environ.get('LSR_ARTIFACTS', tempfile.mkdtemp(prefix='lsr-comparison-')));out.mkdir(parents=True,exist_ok=True)
vert='''#version 450
layout(location=0) out vec2 fragTexCoord;
void main(){vec2 uv=vec2((gl_VertexID>>1)&1,gl_VertexID&1);fragTexCoord=uv;gl_Position=vec4(uv*2-1,0,1);}
'''
def program(src):
 src=re.sub(r'layout\(push_constant\) uniform PC \{(.*?)\} pc;',lambda m:'\n'.join('uniform '+l.strip() for l in m[1].split(';') if l.strip()).replace('\n',';\n')+';',src,flags=re.S).replace('pc.','')
 return ctx.program(vertex_shader=vert,fragment_shader=src)
def render(src,small,w,h,sharp=.5,alpha=0,float_input=False,srgb=False):
 p=program(src)
 data=(np.asarray(small.convert('RGBA'),dtype=np.float32)/255.).tobytes() if float_input else small.convert('RGBA').tobytes()
 tex=ctx.texture(small.size,4,data,dtype='f4' if float_input else 'f1',**({'internal_format':0x8C43} if srgb else {}));tex.filter=(moderngl.LINEAR,moderngl.LINEAR);tex.repeat_x=tex.repeat_y=False;tex.use(0)
 for k,v in {'texSampler':0,'srcW':small.width,'srcH':small.height,'outW':w,'outH':h,'sharpness':sharp,'useTexAlpha':alpha,'effectId':0}.items():
  if k in p:p[k].value=v
 dest=ctx.texture((w,h),4,dtype='f4');fb=ctx.framebuffer([dest]);fb.use();ctx.viewport=(0,0,w,h);ctx.vertex_array(p,[]).render(mode=moderngl.TRIANGLE_STRIP,vertices=4)
 arr=np.frombuffer(fb.read(components=4,dtype='f4'),np.float32).reshape(h,w,4);assert np.isfinite(arr).all();rgb=arr[:,:,:3].copy();fb.release();dest.release();tex.release();p.release();return rgb
w,h=640,480
im=Image.new('RGB',(w,h),(40,35,78));d=ImageDraw.Draw(im)
font=ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf',54)
d.text((28,16),'LSR 619)',font=font,fill='white',stroke_width=3,stroke_fill='black')
for i in range(5): d.line((10,120+i*25,600,200+i*25),fill=(240,130+i*20,150),width=3+i)
d.ellipse((32,265,210,443),outline='white',width=3);d.rectangle((250,300,610,435),fill=(245,170,180))
for x in range(260,610,12):d.line((x,305,x,430),fill=(25,35,100),width=2)
cases={'edges_text':im,'flat':Image.new('RGB',(w,h),(140,90,200))}
# A smooth RGB ramp checks interpolation bias and colour contamination.
y,x=np.mgrid[:h,:w];cases['ramp']=Image.fromarray(np.stack((x/(w-1)*255,y/(h-1)*255,(x+y)/(w+h-2)*255),2).astype('uint8'))
results={}
for case,im in cases.items():
 ref=np.asarray(im)/255.;small=im.resize((w//2,h//2),Image.Resampling.BOX);results[case]={}
 for name in ['lsr','fsr1','lanczos']:
  rgb=render((r/f'window_{name}.frag').read_text(),small,w,h)
  mse=np.mean((rgb-ref)**2);results[case][name]={'psnr':round(float(-10*np.log10(max(mse,1e-15))),3),'min':float(rgb.min()),'max':float(rgb.max())}
  Image.fromarray(np.uint8(np.clip(rgb,0,1)*255+.5)).save(out/f'{case}_{name}.png')
 im.save(out/f'{case}_reference.png');small.save(out/f'{case}_input.png')
print(json.dumps({'renderer':ctx.info['GL_RENDERER'],'results':results},indent=2))
(out/'results.json').write_text(json.dumps(results,indent=2))

# Preserve input pixels at 1:1 and constant colours across enlarged images.
source=(r/'window_lsr.frag').read_text()
rng=np.random.default_rng(19)
original=rng.integers(0,256,size=(13,17,3),dtype=np.uint8)
small=Image.fromarray(original)
identity=render(source,small,17,13)
assert np.max(abs(identity-original/255.)) < 1e-5, 'native-size identity'
for value in (0,1,127,254,255):
 flat=Image.new('RGB',(7,9),(value,255-value,value))
 pixels=render(source,flat,21,27)
 assert np.max(abs(pixels-np.asarray(flat)[0,0]/255.)) < 1e-5, 'flat-colour preservation'
# The cross reconstruction must treat horizontal/vertical axes equally.
a=render(source,small,34,26)
b=render(source,small.transpose(Image.Transpose.TRANSPOSE),26,34)
# UNORM8 filtering rounds colour channels on Mesa; allow one 8-bit level.
assert np.max(abs(a-b.transpose(1,0,2))) < 1.0/255.0+1e-6, 'UNORM sampler symmetry'
a_float=render(source,small,34,26,float_input=True)
b_float=render(source,small.transpose(Image.Transpose.TRANSPOSE),26,34,float_input=True)
assert np.max(abs(a_float-b_float.transpose(1,0,2))) < 2e-5, 'Float32 kernel symmetry'
assert a.min()>=0 and a.max()<=1, 'bounded output'
print('PASS: actual shader native-size identity, flats, finite/bounded output and axis symmetry')

# Shared reconstruction coefficients must preserve relationships between colour
# channels, including a negative slope/offset, on an exactly representable ramp.
# This tests actual shader output, not a second implementation of its maths.
v=rng.integers(0,81,size=(17,17),dtype=np.uint8)
colours=np.stack((v,2*v+12,240-3*v),axis=2)
for float_input in (False,True):
 # UNORM8 hardware interpolation rounds each channel; Float32 input isolates
 # the kernel's colour relationships from that sampler quantization.
 tolerance=3e-5 if float_input else 4/255.
 for sharp in (0.0,0.5,1.0):
  pixels=render(source,Image.fromarray(colours),51,51,sharp=sharp,float_input=float_input)
  assert np.max(abs(pixels[:,:,1]-2*pixels[:,:,0]-12/255.)) < tolerance, 'shared RGB gain/offset'
  assert np.max(abs(pixels[:,:,2]+3*pixels[:,:,0]-240/255.)) < tolerance, 'shared RGB negative gain' 
# A uniform central cell bordered by saturated colours must stay uniform:
# this also checks the flat fast path against unwanted edge lightening.
cell=np.full((9,9,3),(60,95,145),dtype=np.uint8)
cell[:2,:,:]=(255,0,0);cell[-2:,:,:]=(0,255,0)
cell[:,:2,:]=(0,0,255);cell[:,-2:,:]=(255,255,0)
pixels=render(source,Image.fromarray(cell),27,27)
assert np.max(abs(pixels[11:16,11:16]-np.array((60,95,145))/255.)) < 1e-5, 'flat cell surrounded by colour'
print('PASS: shared RGB gains/offsets and flat-cell border regression')

# Zero strength must be a literal reference path through the normal hardware
# RGB sampler, including colour-space decoding. This separates resampling from
# colour presentation; no gather-derived RGB may bypass the reference path.
bilinear_source="""#version 450
layout(binding=0) uniform sampler2D texSampler;
layout(location=0) in highp vec2 fragTexCoord;
layout(location=0) out vec4 outColor;
void main() { outColor=vec4(textureLod(texSampler,fragTexCoord,0.0).rgb,1.0); }
"""
for float_input in (False,True):
 image=Image.fromarray(rng.integers(0,256,size=(31,37,3),dtype=np.uint8))
 for width,height in ((111,93),(74,62),(53,47)):
  reference=render(bilinear_source,image,width,height,float_input=float_input)
  zero=render(source,image,width,height,sharp=0.0,float_input=float_input)
  assert np.array_equal(reference,zero), 'zero-strength RGB must match reference sampler exactly'
  reconstructed=render(source,image,width,height,sharp=1.0,float_input=float_input)
  assert reconstructed.min()>=0 and reconstructed.max()<=1, 'positive reconstruction weights'
print('PASS: exact zero-strength reference sampler and bounded full-strength transport')

# sRGB inputs must follow hardware decode exactly too. Keep this independent
# from the Vulkan swapchain format and avoid manual gamma conversions in LSR.
image=Image.new('RGB',(17,19),(120,60,200))
reference=render(bilinear_source,image,51,57,srgb=True)
for sharp in (0.0,0.5,1.0):
 actual=render(source,image,51,57,sharp=sharp,srgb=True)
 assert np.array_equal(reference,actual), 'sRGB constant presentation must match reference sampler'
print('PASS: sRGB input presentation matches reference sampler')

# Independent ground truth: supersampled half-planes, then box-integrated input
# and output pixels. Unlike a hard pixel-art chart, this measures whether an
# upscaler recovers continuous diagonal coverage from antialiased source pixels.
import math
N=192; scale=4; supersample=8
coord=(np.arange(N*supersample,dtype=np.float32)+0.5)/(scale*supersample)-N/(2*scale)
y,x=np.meshgrid(coord,coord,indexing='ij')
errors=[]; reference_errors=[]
for angle in (10,20,30,45,60,70,80):
 theta=math.radians(angle)
 field=x*math.cos(theta)+y*math.sin(theta)+0.17
 high=np.where(field[:,:,None]>=0,np.array([245,175,185]),np.array([48,38,105])).astype('uint8')
 image=Image.fromarray(high)
 small=image.resize((N//scale,N//scale),Image.Resampling.BOX)
 target=np.asarray(image.resize((N,N),Image.Resampling.BOX))/255.
 band=abs(np.asarray(Image.fromarray(field).resize((N,N),Image.Resampling.BILINEAR)))<2.0
 actual=render(source,small,N,N,sharp=0.5)
 reference=render(bilinear_source,small,N,N)
 errors.append(float(np.mean((actual[band]-target[band])**2)))
 reference_errors.append(float(np.mean((reference[band]-target[band])**2)))
assert np.mean(errors)<0.7*np.mean(reference_errors), 'diagonal coverage regression vs reference sampler'
print('PASS: supersampled diagonal coverage band MSE',float(np.mean(errors)),
      'reference',float(np.mean(reference_errors)))

# Rejected thin-stroke geometry must retain a sharper core than bilinear,
# rather than painting it with the fitted two-colour contour model.
for transpose in (False,True):
 stroke=np.full((9,9,3),32,dtype=np.uint8); stroke[:,4,:]=224
 if transpose: stroke=stroke.transpose(1,0,2).copy()
 image=Image.fromarray(stroke)
 ref=render(bilinear_source,image,72,72)
 for sharp in (0.5,1.0):
  actual=render(source,image,72,72,sharp=sharp)
  assert actual.max()>ref.max()+0.005, 'thin stroke peak must not be softened'
  assert actual.min()>=32/255.-1e-6 and actual.max()<=224/255.+1e-6, 'thin stroke ringing'
print('PASS: horizontal/vertical thin strokes retain their core without ringing')
