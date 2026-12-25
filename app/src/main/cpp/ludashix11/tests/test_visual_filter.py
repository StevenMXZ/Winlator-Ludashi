#!/usr/bin/env python3
"""Execute production option validation: LSR 6 must never become Color Boost 5."""
from pathlib import Path
import subprocess
import tempfile
root=Path(__file__).resolve().parents[1]
source=(root/'src/native_screen.cpp').read_text()
start=source.index('u64 NativeScreen::SetVisualOptions(')
end=source.index('\nstd::array<u64, 3> NativeScreen::VisualState',start)
header=(root/'include/native_screen.h').read_text()
options=header[header.index('struct NativeVisualOptions {'):header.index('struct NativeVisualState {')]
unit=r'''
#include <algorithm>
#include <atomic>
#include <cassert>
#include <cmath>
#include <condition_variable>
#include <cstdint>
#include <mutex>
#include <string>
#include <utility>
using u64=uint64_t;
''' + options + r'''
struct NativeScreen {
 std::mutex state;
 std::condition_variable cv;
 NativeVisualOptions visualOptions;
 std::atomic<bool> frameGenRequested{};
 u64 visualRevision{};
 bool visualDirty{},dirty{};
 u64 SetVisualOptions(NativeVisualOptions);
};
''' + source[start:end] + r'''
int main() {
 NativeScreen s;
 NativeVisualOptions o;
 for(int id=0;id<=6;++id) {
  o.filter=id;
  const auto revision=s.SetVisualOptions(o);
  assert(s.visualOptions.filter==id);
  assert(s.SetVisualOptions(o)==revision);
 }
 o.filter=5; s.SetVisualOptions(o); assert(s.visualOptions.filter==5);
 o.filter=6; s.SetVisualOptions(o); assert(s.visualOptions.filter==6);
 o.filter=-1; s.SetVisualOptions(o); assert(s.visualOptions.filter==0);
 o.filter=99; s.SetVisualOptions(o); assert(s.visualOptions.filter==6);
}
'''
with tempfile.TemporaryDirectory(prefix='native-filter-') as d:
 p=Path(d)/'test.cpp';p.write_text(unit)
 subprocess.run(['c++','-std=c++20','-O2','-pthread',str(p),'-o',str(Path(d)/'test')],check=True)
 subprocess.run([str(Path(d)/'test')],check=True)
print('PASS: production visual validation preserves filters 0..6; LSR and Color Boost remain distinct')
