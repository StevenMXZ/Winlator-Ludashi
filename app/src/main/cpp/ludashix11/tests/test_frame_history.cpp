#include "frame_history.h"
#include <cassert>
int main() {
    FrameHistory history;
    int64_t data[FrameHistory::capacity + 1]{};
    history.Add(42); history.Read(data); assert(data[0] == 0);
    history.Enable(true);
    for (int i = 0; i < 600; i++) history.Add(i);
    history.Read(data);
    assert(data[0] == -512 && data[1] == 88 && data[512] == 599);
    history.Read(data); assert(data[0] == 0);
    history.Add(-850); history.Read(data); assert(data[0] == 1 && data[1] == -850);
    history.Add(90); history.Enable(false); history.Read(data); assert(data[0] == 0);
    history.Enable(true); history.Add(100); history.Read(data);
    assert(data[0] == 1 && data[1] == 100);
}
