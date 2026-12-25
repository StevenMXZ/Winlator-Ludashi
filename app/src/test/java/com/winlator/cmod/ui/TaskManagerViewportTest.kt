package com.winlator.cmod.ui

import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import com.winlator.cmod.R
import com.winlator.cmod.ui.theme.WinZTheme
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class TaskManagerViewportTest {
    @Test fun longNativeTaskListRemainsScrollableInsideCompose() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.AppTheme)
        controller.setup().visible()
        try {
            val activity = controller.get()
            val state = TaskManagerPanelState().apply {
                updateMetrics("12%", "1.2 / 8.0 GB")
                updateProcesses((0 until 30).map { index ->
                    ProcessRowData(
                        pid = index + 1,
                        rawName = "task$index.exe",
                        displayName = "Task $index",
                        pidLabel = "PID ${index + 1}",
                        memoryLabel = "10 MB",
                        affinityMask = 1,
                        iconBitmap = null
                    )
                })
            }
            val callbacks = object : TaskManagerCallbacks {
                override fun onNewTask() {}
                override fun onProcessorAffinity(pid: Int, rawName: String, affinityMask: Int) {}
                override fun onApplyProcessorAffinity(pid: Int, rawName: String, newMask: Int) {}
                override fun onBringToFront(pid: Int, rawName: String) {}
                override fun onEndProcess(pid: Int, rawName: String) {}
            }
            val scrollState = androidx.compose.foundation.ScrollState(0)
            val compose = ComposeView(activity).apply {
                setContent {
                    WinZTheme {
                        Column(Modifier.fillMaxSize().verticalScroll(scrollState)) {
                            ComposeTaskManagerPanel(state, callbacks)
                        }
                    }
                }
            }
            activity.setContentView(compose)
            compose.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY))
            compose.layout(0, 0, 800, 400)
            assertEquals(30, state.processes.size)
            assertTrue(scrollState.maxValue > 0)
        } finally { controller.pause().stop().destroy() }
    }
}
