#pragma once

namespace egl_upscale {

inline constexpr const char *kSgsrFrag = R"GLSL(#version 310 es
precision mediump float;
precision highp int;

uniform mediump sampler2D uTex;
uniform highp vec2 uSrcSize;
uniform highp vec2 uOutSize;
uniform highp vec2 uUvMax;
uniform float uSharpness;
uniform int uSwapColors;

in highp vec2 vUV;
out vec4 outColor;

float fastLanczos2(float x) {
    float wA = x - 4.0;
    float wB = x * wA - wA;
    wA *= wA;
    return wB * wA;
}

vec2 weightY(float dx, float dy, float c, float std, float spatialFactor) {
    float x = (dx * dx + dy * dy) * spatialFactor + clamp(abs(c) * std, 0.0, 1.0);
    float w = fastLanczos2(x);
    return vec2(w, w * c);
}

void main() {
    highp vec2 texSize = max(vec2(textureSize(uTex, 0)), vec2(1.0));
    highp vec2 step = 1.0 / texSize;
    highp vec2 uv = clamp(vUV * uUvMax, vec2(0.0), uUvMax);

    vec4 center = textureLod(uTex, uv, 0.0);
    if (uSwapColors != 0) center.rgb = center.bgr;

    highp vec2 imgCoord = uv * texSize + vec2(-0.5, 0.5);
    highp vec2 imgCoordFloor = floor(imgCoord);
    highp vec2 baseUV = imgCoordFloor * step;
    vec2 pl = imgCoord - imgCoordFloor;

    vec4 left = textureGather(uTex, baseUV, 1);
    float centerG = center.g;
    float edgeVote = abs(left.z - left.y) + abs(centerG - left.y) + abs(centerG - left.z);

    const float EDGE_THRESHOLD = 12.0 / 255.0;
    if (edgeVote <= EDGE_THRESHOLD) {
        outColor = vec4(center.rgb, 1.0);
        return;
    }

    highp vec2 baseUV2 = baseUV + vec2(step.x, 0.0);
    vec4 right = textureGather(uTex, baseUV2 + vec2(step.x, 0.0), 1);

    vec4 upDown;
    upDown.xy = textureGather(uTex, baseUV + vec2(0.0, -step.y), 1).wz;
    upDown.zw = textureGather(uTex, baseUV + vec2(0.0,  step.y), 1).yx;

    float mean = (left.y + left.z + right.x + right.w) * 0.25;
    left   -= vec4(mean);
    right  -= vec4(mean);
    upDown -= vec4(mean);

    float sum =
        abs(left.x)   + abs(left.y)   + abs(left.z)   + abs(left.w)   +
        abs(right.x)  + abs(right.y)  + abs(right.z)  + abs(right.w)  +
        abs(upDown.x) + abs(upDown.y) + abs(upDown.z) + abs(upDown.w);
    float std = 2.181818 / max(sum, 1.0e-6);

    float userSharp = clamp(uSharpness, 0.0, 1.0);
    float spatialFactor = mix(0.40, 0.65, userSharp);

    vec2 aWY = weightY(pl.x,       pl.y + 1.0, upDown.x, std, spatialFactor);
    aWY += weightY(pl.x - 1.0, pl.y + 1.0, upDown.y, std, spatialFactor);
    aWY += weightY(pl.x - 1.0, pl.y - 2.0, upDown.z, std, spatialFactor);
    aWY += weightY(pl.x,       pl.y - 2.0, upDown.w, std, spatialFactor);
    aWY += weightY(pl.x + 1.0, pl.y - 1.0, left.x,   std, spatialFactor);
    aWY += weightY(pl.x,       pl.y - 1.0, left.y,   std, spatialFactor);
    aWY += weightY(pl.x,       pl.y,       left.z,   std, spatialFactor);
    aWY += weightY(pl.x + 1.0, pl.y,       left.w,   std, spatialFactor);
    aWY += weightY(pl.x - 1.0, pl.y - 1.0, right.x,  std, spatialFactor);
    aWY += weightY(pl.x - 2.0, pl.y - 1.0, right.y,  std, spatialFactor);
    aWY += weightY(pl.x - 2.0, pl.y,       right.z,  std, spatialFactor);
    aWY += weightY(pl.x - 1.0, pl.y,       right.w,  std, spatialFactor);

    float finalY = aWY.y / max(aWY.x, 1.0e-6);
    float maxY = max(max(left.y, left.z), max(right.x, right.w)) + mean;
    float minY = min(min(left.y, left.z), min(right.x, right.w)) + mean;

    float edgeSharpness = mix(1.0, 2.0, userSharp);
    finalY = clamp(edgeSharpness * finalY + mean, minY, maxY);

    float maxDelta = mix(16.0, 40.0, userSharp) / 255.0;
    float deltaY = clamp(finalY - centerG, -maxDelta, maxDelta);

    outColor = vec4(clamp(center.rgb + vec3(deltaY), 0.0, 1.0), 1.0);
}
)GLSL";

inline constexpr const char *kFsrFrag = R"GLSL(#version 310 es
precision mediump float;
precision highp int;

uniform mediump sampler2D uTex;
uniform highp vec2 uSrcSize;
uniform highp vec2 uOutSize;
uniform highp vec2 uUvMax;
uniform float uSharpness;
uniform int uSwapColors;

in highp vec2 vUV;
out vec4 outColor;

float fastLanczos2(float x) {
    float wA = x - 4.0;
    float wB = x * wA - wA;
    wA *= wA;
    return wB * wA;
}

vec2 weightY(float dx, float dy, float c, float std, float spatialFactor) {
    float x = (dx * dx + dy * dy) * spatialFactor + clamp(abs(c) * std, 0.0, 1.0);
    float w = fastLanczos2(x);
    return vec2(w, w * c);
}

void main() {
    highp vec2 texSize = max(vec2(textureSize(uTex, 0)), vec2(1.0));
    highp vec2 step = 1.0 / texSize;
    highp vec2 uv = clamp(vUV * uUvMax, vec2(0.0), uUvMax);
    float userSharp = clamp(uSharpness, 0.0, 1.0);

    vec4 center = textureLod(uTex, uv, 0.0);
    if (uSwapColors != 0) center.rgb = center.bgr;

    highp vec2 imgCoord = uv * texSize + vec2(-0.5, 0.5);
    highp vec2 imgCoordFloor = floor(imgCoord);
    highp vec2 baseUV = imgCoordFloor * step;
    vec2 pl = imgCoord - imgCoordFloor;

    vec4 left = textureGather(uTex, baseUV, 1);
    float centerG = center.g;
    float edgeVote = abs(left.z - left.y) + abs(centerG - left.y) + abs(centerG - left.z);

    const float EDGE_THRESHOLD = 8.0 / 255.0;
    if (edgeVote <= EDGE_THRESHOLD) {
        outColor = vec4(center.rgb, 1.0);
        return;
    }

    highp vec2 baseUV2 = baseUV + vec2(step.x, 0.0);
    vec4 right = textureGather(uTex, baseUV2 + vec2(step.x, 0.0), 1);

    vec4 upDown;
    upDown.xy = textureGather(uTex, baseUV + vec2(0.0, -step.y), 1).wz;
    upDown.zw = textureGather(uTex, baseUV + vec2(0.0,  step.y), 1).yx;

    float mean = (left.y + left.z + right.x + right.w) * 0.25;
    left   -= vec4(mean);
    right  -= vec4(mean);
    upDown -= vec4(mean);

    float sum =
        abs(left.x)   + abs(left.y)   + abs(left.z)   + abs(left.w)   +
        abs(right.x)  + abs(right.y)  + abs(right.z)  + abs(right.w)  +
        abs(upDown.x) + abs(upDown.y) + abs(upDown.z) + abs(upDown.w);
    float std = 2.181818 / max(sum, 1.0e-6);

    float spatialFactor = mix(0.52, 0.86, userSharp);

    vec2 aWY = weightY(pl.x,       pl.y + 1.0, upDown.x, std, spatialFactor);
    aWY += weightY(pl.x - 1.0, pl.y + 1.0, upDown.y, std, spatialFactor);
    aWY += weightY(pl.x - 1.0, pl.y - 2.0, upDown.z, std, spatialFactor);
    aWY += weightY(pl.x,       pl.y - 2.0, upDown.w, std, spatialFactor);
    aWY += weightY(pl.x + 1.0, pl.y - 1.0, left.x,   std, spatialFactor);
    aWY += weightY(pl.x,       pl.y - 1.0, left.y,   std, spatialFactor);
    aWY += weightY(pl.x,       pl.y,       left.z,   std, spatialFactor);
    aWY += weightY(pl.x + 1.0, pl.y,       left.w,   std, spatialFactor);
    aWY += weightY(pl.x - 1.0, pl.y - 1.0, right.x,  std, spatialFactor);
    aWY += weightY(pl.x - 2.0, pl.y - 1.0, right.y,  std, spatialFactor);
    aWY += weightY(pl.x - 2.0, pl.y,       right.z,  std, spatialFactor);
    aWY += weightY(pl.x - 1.0, pl.y,       right.w,  std, spatialFactor);

    float finalY = aWY.y / max(aWY.x, 1.0e-6);
    float maxY = max(max(left.y, left.z), max(right.x, right.w)) + mean;
    float minY = min(min(left.y, left.z), min(right.x, right.w)) + mean;

    float edgeSharpness = mix(1.35, 2.75, userSharp);
    finalY = clamp(edgeSharpness * finalY + mean, minY, maxY);

    float maxDelta = mix(28.0, 64.0, userSharp) / 255.0;
    float deltaY = clamp(finalY - centerG, -maxDelta, maxDelta);

    outColor = vec4(clamp(center.rgb + vec3(deltaY), 0.0, 1.0), 1.0);
}
)GLSL";

inline constexpr const char *kLanczosFrag = R"GLSL(#version 310 es
precision mediump float;
precision highp int;

uniform sampler2D uTex;
uniform highp vec2 uSrcSize;
uniform highp vec2 uOutSize;
uniform highp vec2 uUvMax;
uniform float uSharpness;
uniform int uSwapColors;

in highp vec2 vUV;
out vec4 outColor;

const float PI = 3.14159265358979323846;

float sinc(float x) {
    x = abs(x);
    if (x < 1e-5) return 1.0;
    float p = PI * x;
    return sin(p) / p;
}

float lanczos2(float x) {
    x = abs(x);
    if (x >= 2.0) return 0.0;
    return sinc(x) * sinc(x * 0.5);
}

vec4 loadSource(ivec2 p, ivec2 maxCoord) {
    return texelFetch(uTex, clamp(p, ivec2(0), maxCoord), 0);
}

void main() {
    highp vec2 srcSize = max(uSrcSize, vec2(1.0));
    highp vec2 srcPos = vUV * srcSize - vec2(0.5);
    ivec2 base = ivec2(floor(srcPos));
    vec2 fracPart = srcPos - floor(srcPos);
    ivec2 maxCoord = max(ivec2(srcSize) - ivec2(1), ivec2(0));

    vec4 accum = vec4(0.0);
    float totalWeight = 0.0;
    for (int y = -1; y <= 2; ++y) {
        float wy = lanczos2(float(y) - fracPart.y);
        for (int x = -1; x <= 2; ++x) {
            float wx = lanczos2(float(x) - fracPart.x);
            float w = wx * wy;
            accum += loadSource(base + ivec2(x, y), maxCoord) * w;
            totalWeight += w;
        }
    }

    vec4 color = clamp(accum / max(abs(totalWeight), 1e-6), 0.0, 1.0);
    if (uSwapColors != 0) color.rgb = color.bgr;
    outColor = vec4(color.rgb, 1.0);
}
)GLSL";

inline constexpr const char *kLsrFrag = R"GLSL(#version 310 es
// SPDX-License-Identifier: GPL-3.0-or-later
precision mediump float;
precision highp int;

uniform sampler2D uTex;
uniform highp vec2 uSrcSize;
uniform highp vec2 uOutSize;
uniform highp vec2 uUvMax;
uniform float uSharpness;
uniform int uSwapColors;

in highp vec2 vUV;
out vec4 outColor;

highp float coverage(highp float d, highp vec2 extent) {
    highp float a = max(extent.x, extent.y), b = min(extent.x, extent.y);
    if (b < 1e-4) return clamp(0.5 + d / max(a, 1e-4), 0.0, 1.0);
    highp float x = abs(d), shoulder = 0.5 * (a - b);
    highp float tail = max(0.5 * (a + b) - x, 0.0);
    highp float low = x <= shoulder ? 0.5 - x / a : tail * tail / (2.0 * a * b);
    return d < 0.0 ? low : 1.0 - low;
}

highp float inverseCoverage(highp float y, highp vec2 extent) {
    highp float a = max(extent.x, extent.y), b = min(extent.x, extent.y);
    highp float q = min(y, 1.0 - y);
    highp float distance = q < b / (2.0 * a) ? 0.5 * (a + b) - sqrt(max(2.0 * a * b * q, 0.0)) : a * (0.5 - q);
    return y < 0.5 ? -distance : distance;
}

struct EdgeFit {
    highp float quality, offset, darkBound, lightBound;
    highp vec2 darkPixel, lightPixel;
};

void fitSample(inout EdgeFit fit, float y, highp vec2 p, highp vec2 n) {
    highp float projected = dot(p, n);
    if (y <= 0.01 && projected > fit.darkBound) { fit.darkBound = projected; fit.darkPixel = p; }
    if (y >= 0.99 && projected < fit.lightBound) { fit.lightBound = projected; fit.lightPixel = p; }
    float quality = y * (1.0 - y);
    if (quality > fit.quality) {
        fit.quality = quality;
        fit.offset = inverseCoverage(y, abs(n)) - projected;
    }
}

highp vec2 detailUV(highp vec2 pixel, highp vec2 inv, float amount) {
    highp vec2 phase = fract(pixel);
    highp vec2 eased = phase * phase * (3.0 - 2.0 * phase);
    return (floor(pixel) + mix(phase, eased, 0.5 * amount) + 0.5) * inv;
}

void emit(vec3 c) {
    if (uSwapColors != 0) c = c.bgr;
    outColor = vec4(c, 1.0);
}

void main() {
    highp vec2 texSize = max(vec2(textureSize(uTex, 0)), vec2(1.0));
    highp vec2 srcSize = max(uSrcSize, vec2(1.0));
    highp vec2 uv = clamp(vUV * uUvMax, vec2(0.0), uUvMax);
    float strength = clamp(uSharpness, 0.0, 1.0);
    if (strength == 0.0 || (uOutSize.x <= srcSize.x && uOutSize.y <= srcSize.y)) {
        emit(textureLod(uTex, uv, 0.0).rgb);
        return;
    }

    highp vec2 pixel = uv * texSize - 0.5;
    highp vec2 center = floor(pixel + 0.5), f = pixel - center, inv = 1.0 / texSize;
    vec4 nw = textureGather(uTex, center * inv, 1);
    vec4 se = textureGather(uTex, (center + 1.0) * inv, 1);
    float lo = min(min(min(nw.x, nw.y), min(nw.z, nw.w)), min(min(se.x, se.y), min(se.z, se.w)));
    float hi = max(max(max(nw.x, nw.y), max(nw.z, nw.w)), max(max(se.x, se.y), max(se.z, se.w)));
    float contrast = hi - lo;
    if (contrast < 8.0 / 255.0) {
        emit(textureLod(uTex, uv, 0.0).rgb);
        return;
    }

    vec4 ne = textureGather(uTex, (center + vec2(1.0, 0.0)) * inv, 1);
    vec4 sw = textureGather(uTex, (center + vec2(0.0, 1.0)) * inv, 1);
    lo = min(lo, min(ne.z, sw.x));
    hi = max(hi, max(ne.z, sw.x));
    contrast = hi - lo;

    highp vec2 g = vec2(2.0 * (se.z - nw.x) + ne.z + se.y - nw.w - sw.x,
                        2.0 * (se.x - nw.z) + sw.x + se.y - nw.w - ne.z);
    highp float magnitude = abs(g.x) + abs(g.y);
    if (magnitude < contrast) {
        emit(textureLod(uTex, detailUV(pixel, inv, strength), 0.0).rgb);
        return;
    }

    highp vec2 n = g / magnitude;
    vec4 a = clamp((nw - lo) / contrast, 0.0, 1.0);
    vec4 b = clamp((se - lo) / contrast, 0.0, 1.0);
    float ur = clamp((ne.z - lo) / contrast, 0.0, 1.0);
    float dl = clamp((sw.x - lo) / contrast, 0.0, 1.0);
    EdgeFit fit = EdgeFit(0.0, 0.0, -4.0, 4.0, vec2(0.0), vec2(0.0));
    fitSample(fit, a.w, vec2(-1, -1), n); fitSample(fit, a.z, vec2(0, -1), n);
    fitSample(fit, a.x, vec2(-1,  0), n); fitSample(fit, a.y, vec2(0,  0), n);
    fitSample(fit, b.z, vec2( 1,  0), n); fitSample(fit, b.x, vec2(0,  1), n);
    fitSample(fit, b.y, vec2( 1,  1), n); fitSample(fit, ur,  vec2(1, -1), n);
    fitSample(fit, dl,  vec2(-1,  1), n);
    if (fit.quality == 0.0) fit.offset = -0.5 * (fit.darkBound + fit.lightBound);
    if (fit.darkBound > fit.lightBound || fit.darkBound <= -4.0 || fit.lightBound >= 4.0) {
        emit(textureLod(uTex, detailUV(pixel, inv, strength), 0.0).rgb);
        return;
    }

    highp float error = abs(coverage(fit.offset, abs(n)) - a.y);
    error += abs(coverage(fit.offset - n.x, abs(n)) - a.x);
    error += abs(coverage(fit.offset + n.x, abs(n)) - b.z);
    error += abs(coverage(fit.offset - n.y, abs(n)) - a.z);
    error += abs(coverage(fit.offset + n.y, abs(n)) - b.x);
    float trust = (1.0 - smoothstep(0.15, 0.60, error)) * smoothstep(8.0 / 255.0, 32.0 / 255.0, contrast);
    if (trust == 0.0) {
        emit(textureLod(uTex, detailUV(pixel, inv, strength), 0.0).rgb);
        return;
    }

    highp vec2 outputFootprint = srcSize / max(uOutSize, srcSize);
    float alpha = coverage(fit.offset + dot(n, f), abs(n) * outputFootprint);
    vec4 dark = textureLod(uTex, (center + fit.darkPixel + 0.5) * inv, 0.0);
    vec4 light = textureLod(uTex, (center + fit.lightPixel + 0.5) * inv, 0.0);
    vec4 reference = textureLod(uTex, uv, 0.0);
    float inputAlpha = clamp((reference.g - dark.g) / max(light.g - dark.g, 1.0 / 255.0), 0.0, 1.0);
    vec3 residual = abs(reference.rgb - mix(dark.rgb, light.rgb, inputAlpha));
    float detail = max(residual.r, max(residual.g, residual.b));
    float colourTrust = 1.0 - smoothstep(2.0 / 255.0, 16.0 / 255.0, detail);
    float amount = trust * colourTrust;
    if (amount < 0.95) reference = textureLod(uTex, detailUV(pixel, inv, strength * (1.0 - amount)), 0.0);
    float contourStrength = 1.0 - (1.0 - strength) * (1.0 - strength);
    emit(mix(reference.rgb, mix(dark.rgb, light.rgb, alpha), contourStrength * amount));
}
)GLSL";

} // namespace egl_upscale
