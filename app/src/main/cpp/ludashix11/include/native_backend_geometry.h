#pragma once
#include "native_magnifier.h"

namespace ludashi::x11 {
struct NativeBackendGeometry {
    float sx{}, sy{}, ox{}, oy{};
    int left{}, top{}, right{}, bottom{};
    bool operator==(const NativeBackendGeometry&) const = default;
    void Update(int outerW, int outerH, int innerW, int innerH, bool stretch, float zoom, int cursorX,
                int cursorY, NativeMagnifierPan &pan, bool integerScale = false) {
        const float fit = std::min(float(outerW) / innerW, float(outerH) / innerH);
        float baseX = stretch ? float(outerW) / innerW : fit;
        float baseY = stretch ? float(outerH) / innerH : fit;
        if (!stretch && integerScale && innerW > 0 && innerH > 0) {
            const int intFactor = std::min(outerW / innerW, outerH / innerH);
            if (intFactor >= 1) {
                baseX = float(intFactor);
                baseY = float(intFactor);
                const int drawW = innerW * intFactor;
                const int drawH = innerH * intFactor;
                left = (outerW - drawW) / 2;
                top = (outerH - drawH) / 2;
                right = left + drawW;
                bottom = top + drawH;
            } else {
                left = int((outerW - innerW * fit) * .5f);
                top = int((outerH - innerH * fit) * .5f);
                right = outerW - left;
                bottom = outerH - top;
            }
        } else {
            left = stretch ? 0 : int((outerW - innerW * fit) * .5f);
            top = stretch ? 0 : int((outerH - innerH * fit) * .5f);
            right = stretch ? outerW : outerW - left;
            bottom = stretch ? outerH : outerH - top;
        }
        pan.Update(cursorX, cursorY, innerW, innerH, zoom);
        sx = baseX * zoom;
        sy = baseY * zoom;
        ox = left - pan.x * baseX;
        oy = top - pan.y * baseY;
    }
};
} // namespace ludashi::x11
