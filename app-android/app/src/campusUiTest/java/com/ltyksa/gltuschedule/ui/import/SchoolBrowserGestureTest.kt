package com.ltyksa.gltuschedule.ui.import

import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.viewinterop.AndroidView
import com.ltyksa.gltuschedule.ui.theme.GltuScheduleTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ui.feice.mochi.basic.*

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w411dp-h900dp")
class SchoolBrowserGestureTest {
    @get:Rule val ui = createComposeRule()

    @Test fun webContentKeepsDragUntilFingerUp() {
        val events = mutableListOf<Int>()
        var closed = false
        ui.setContent {
            GltuScheduleTheme {
                val sheet = rememberMochiSheetState(listOf(MochiSheetDetent.Large), MochiSheetDetent.Large)
                LaunchedEffect(sheet) { sheet.show() }
                MochiSheet(state = sheet, onDismiss = { closed = true }, grabber = true) {
                    // Robolectric 不渲染 Chromium，用原生 View 记录交给网页的手势序列。
                    AndroidView(
                        modifier = Modifier.fillMaxSize().testTag("page"),
                        factory = { context ->
                            object : View(context) {
                                override fun onTouchEvent(event: MotionEvent): Boolean {
                                    events.add(event.actionMasked)
                                    return true
                                }
                            }.apply { keepPageGestures() }
                        },
                    )
                }
            }
        }
        val page = ui.onNodeWithTag("page")
        for (delta in listOf(-180f, 180f)) {
            page.performTouchInput { swipe(center, center + Offset(0f, delta), 280) }
            ui.runOnIdle {
                assertEquals("delta=$delta events=$events", MotionEvent.ACTION_DOWN, events.firstOrNull())
                assertEquals("delta=$delta events=$events", MotionEvent.ACTION_UP, events.lastOrNull())
                assertFalse(events.contains(MotionEvent.ACTION_CANCEL))
                assertFalse(closed)
                events.clear()
            }
        }
    }
}
