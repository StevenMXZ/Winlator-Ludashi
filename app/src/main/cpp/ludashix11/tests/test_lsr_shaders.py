#!/usr/bin/env python3
"""Compile and validate the production LSR stages and their shared vertex ABI.

Requires glslangValidator and spirv-val (prepare-native-tools.sh in CI).
This is a compiler/ABI check, not a GPU image-quality or performance test.
"""
import pathlib
import subprocess
import tempfile

root = pathlib.Path(__file__).resolve().parents[6]
renderer = root / 'app/src/main/cpp/winlator/renderer/vulkan'
with tempfile.TemporaryDirectory(prefix='lsr-shaders-') as directory:
    for name in ('window.vert', 'window_lsr.frag'):
        binary = pathlib.Path(directory) / (name + '.spv')
        subprocess.run(['glslangValidator', '-V', str(renderer / name), '-o', str(binary)], check=True)
        subprocess.run(['spirv-val', str(binary)], check=True)
        result = subprocess.run(['spirv-dis', str(binary)], check=True, text=True, capture_output=True).stdout
        # The fragment PC must agree with WindowPushConstantsFSR1, while the
        # vertex PC reserves the shared rotation values at bytes 48 and 52.
        offsets = ('48', '52') if name.endswith('.vert') else ('16', '20', '24', '28', '32', '36', '40')
        for offset in offsets:
            assert any(line.endswith('Offset ' + offset) for line in result.splitlines()), (name, offset)
print('PASS: LSR SPIR-V validation and push-constant ABI')
