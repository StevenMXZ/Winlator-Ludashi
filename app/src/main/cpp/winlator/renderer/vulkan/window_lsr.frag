#version 450
// SPDX-License-Identifier: GPL-3.0-or-later
// LSR analytic contour coverage. Fit a local line to input pixel coverage,
// then integrate it over the OUTPUT pixel. Ambiguous geometry uses cardinal
// sampling to retain thin detail. RGB uses positive weights and native sampling only.
// No negative colour weights, channel clamps, LUT, history or intermediate.
precision mediump float;
precision highp int;
layout(push_constant) uniform PC {
 float ndcX0,ndcY0,ndcX1,ndcY1;
 int useTexAlpha;
 highp float srcW,srcH,outW,outH;
 int effectId;
 float sharpness;
} pc;
layout(binding=0) uniform sampler2D texSampler;
layout(location=0) in highp vec2 fragTexCoord;
layout(location=0) out vec4 outColor;

// Exact coverage of a line across a rectangular pixel, in source-pixel units.
// Nonnegative area weights preserve source colour and avoid sharpening halos.
highp float coverage(highp float d,highp vec2 extent) {
 highp float a=max(extent.x,extent.y), b=min(extent.x,extent.y);
 if(b<1e-4) return clamp(0.5+d/max(a,1e-4),0.0,1.0);
 highp float x=abs(d), shoulder=0.5*(a-b);
 highp float tail=max(0.5*(a+b)-x,0.0);
 highp float low=x<=shoulder ? 0.5-x/a : tail*tail/(2.0*a*b);
 return d<0.0 ? low : 1.0-low;
}
highp float inverseCoverage(highp float y,highp vec2 extent) {
 highp float a=max(extent.x,extent.y), b=min(extent.x,extent.y);
 highp float q=min(y,1.0-y);
 highp float distance=q<b/(2.0*a) ? 0.5*(a+b)-sqrt(max(2.0*a*b*q,0.0)) : a*(0.5-q);
 return y<0.5 ? -distance : distance;
}
struct EdgeFit {
 highp float quality, offset, darkBound, lightBound;
 highp vec2 darkPixel, lightPixel;
};
void fitSample(inout EdgeFit fit,float y,highp vec2 p,highp vec2 n) {
 highp float projected=dot(p,n);
 if(y<=0.01 && projected>fit.darkBound) { fit.darkBound=projected; fit.darkPixel=p; }
 if(y>=0.99 && projected<fit.lightBound) { fit.lightBound=projected; fit.lightPixel=p; }
 float quality=y*(1.0-y);
 if(quality>fit.quality) {
  fit.quality=quality;
  fit.offset=inverseCoverage(y,abs(n))-projected;
 }
}
// Positive, cardinal interpolation for model-rejected fine detail. Bending the
// subpixel phase sharpens existing samples without negative RGB lobes. Applied
// only in high-contrast regions; accepted contours retain analytic coverage.
highp vec2 detailUV(highp vec2 pixel,highp vec2 inv,float amount) {
 highp vec2 phase=fract(pixel);
 highp vec2 eased=phase*phase*(3.0-2.0*phase);
 return (floor(pixel)+mix(phase,eased,0.5*amount)+0.5)*inv;
}
void emit(vec4 c) { outColor=vec4(c.rgb,pc.useTexAlpha!=0 ? c.a : 1.0); }
void main() {
 highp vec2 size=max(vec2(pc.srcW,pc.srcH),vec2(1.0));
 float strength=clamp(pc.sharpness,0.0,1.0);
 if(strength==0.0 || (pc.outW<=pc.srcW && pc.outH<=pc.srcH)) {
  emit(textureLod(texSampler,fragTexCoord,0.0)); return;
 }
 highp vec2 pixel=fragTexCoord*size-0.5;
 highp vec2 center=floor(pixel+0.5), f=pixel-center, inv=1.0/size;
 vec4 nw=textureGather(texSampler,center*inv,1);
 vec4 se=textureGather(texSampler,(center+1.0)*inv,1);
 float lo=min(min(min(nw.x,nw.y),min(nw.z,nw.w)),min(min(se.x,se.y),min(se.z,se.w)));
 float hi=max(max(max(nw.x,nw.y),max(nw.z,nw.w)),max(max(se.x,se.y),max(se.z,se.w)));
 float contrast=hi-lo;
 if(contrast<8.0/255.0) { emit(textureLod(texSampler,fragTexCoord,0.0)); return; }
 vec4 ne=textureGather(texSampler,(center+vec2(1.0,0.0))*inv,1);
 vec4 sw=textureGather(texSampler,(center+vec2(0.0,1.0))*inv,1);
 lo=min(lo,min(ne.z,sw.x)); hi=max(hi,max(ne.z,sw.x)); contrast=hi-lo;
 // A Sobel estimate averages both sides of the contour instead of following
 // the curvature of a single nearest input texel.
 highp vec2 g=vec2(2.0*(se.z-nw.x)+ne.z+se.y-nw.w-sw.x,
                  2.0*(se.x-nw.z)+sw.x+se.y-nw.w-ne.z);
 highp float magnitude=abs(g.x)+abs(g.y);
 if(magnitude<contrast) { emit(textureLod(texSampler,detailUV(pixel,inv,strength),0.0)); return; }
 highp vec2 n=g/magnitude;
 // Fit ONE straight boundary to the available coverage samples. Thin strokes,
 // corners and texture that do not support this model use the reference sample.
 vec4 a=clamp((nw-lo)/contrast,0.0,1.0), b=clamp((se-lo)/contrast,0.0,1.0);
 float ur=clamp((ne.z-lo)/contrast,0.0,1.0), dl=clamp((sw.x-lo)/contrast,0.0,1.0);
 EdgeFit fit=EdgeFit(0.0,0.0,-4.0,4.0,vec2(0.0),vec2(0.0));
 fitSample(fit,a.w,vec2(-1,-1),n); fitSample(fit,a.z,vec2(0,-1),n);
 fitSample(fit,a.x,vec2(-1,0),n); fitSample(fit,a.y,vec2(0,0),n);
 fitSample(fit,b.z,vec2(1,0),n); fitSample(fit,b.x,vec2(0,1),n);
 fitSample(fit,b.y,vec2(1,1),n); fitSample(fit,ur,vec2(1,-1),n);
 fitSample(fit,dl,vec2(-1,1),n);
 if(fit.quality==0.0) fit.offset=-0.5*(fit.darkBound+fit.lightBound);
 if(fit.darkBound>fit.lightBound || fit.darkBound<=-4.0 || fit.lightBound>=4.0) {
  emit(textureLod(texSampler,detailUV(pixel,inv,strength),0.0)); return;
 }
 highp float error=abs(coverage(fit.offset,abs(n))-a.y);
 error+=abs(coverage(fit.offset-n.x,abs(n))-a.x);
 error+=abs(coverage(fit.offset+n.x,abs(n))-b.z);
 error+=abs(coverage(fit.offset-n.y,abs(n))-a.z);
 error+=abs(coverage(fit.offset+n.y,abs(n))-b.x);
 float trust=(1.0-smoothstep(0.15,0.60,error))*smoothstep(8.0/255.0,32.0/255.0,contrast);
 if(trust==0.0) { emit(textureLod(texSampler,detailUV(pixel,inv,strength),0.0)); return; }
 highp vec2 outputFootprint=size/max(vec2(pc.outW,pc.outH),size);
 float alpha=coverage(fit.offset+dot(n,f),abs(n)*outputFootprint);
 vec4 dark=textureLod(texSampler,(center+fit.darkPixel+0.5)*inv,0.0);
 vec4 light=textureLod(texSampler,(center+fit.lightPixel+0.5)*inv,0.0);
 vec4 reference=textureLod(texSampler,fragTexCoord,0.0);
 // Validate the two-colour assumption in RGB as well as green coverage.
 // An iso-green coloured texture can otherwise look like a perfect line to
 // the geometric fit and lose eyelashes, iris shading or coloured strands.
 float inputAlpha=clamp((reference.g-dark.g)/max(light.g-dark.g,1.0/255.0),0.0,1.0);
 vec3 residual=abs(reference.rgb-mix(dark.rgb,light.rgb,inputAlpha));
 float detail=max(residual.r,max(residual.g,residual.b));
 float colourTrust=1.0-smoothstep(2.0/255.0,16.0/255.0,detail);
 float amount=trust*colourTrust;
 // Where the plane does not explain the original RGB detail, restore cardinal
 // sampling at the source (one replacement read, only in those fragments).
 if(amount<0.95) reference=textureLod(texSampler,detailUV(pixel,inv,strength*(1.0-amount)),0.0);
 float contourStrength=1.0-(1.0-strength)*(1.0-strength);
 emit(mix(reference,mix(dark,light,alpha),contourStrength*amount));
}
