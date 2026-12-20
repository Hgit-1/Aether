package com.zhousl.aether.ui

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout

/** Only completed, short, stationary, single-pointer touches count as a picker tap. */
internal class ProjectWebTapTracker(private val touchSlop: Float, private val timeoutMs: Long) {
    private var tracking = false
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L

    fun down(x: Float, y: Float, at: Long) {
        tracking = x.isFinite() && y.isFinite()
        downX = x
        downY = y
        downAt = at
    }

    fun move(x: Float, y: Float) {
        if (!tracking) return
        val dx = x - downX
        val dy = y - downY
        if (!dx.isFinite() || !dy.isFinite() || dx * dx + dy * dy > touchSlop * touchSlop) cancel()
    }

    fun cancel() { tracking = false }

    fun up(x: Float, y: Float, at: Long): Boolean {
        move(x, y)
        val tap = tracking && at >= downAt && at - downAt in 0 until timeoutMs
        cancel()
        return tap
    }
}

/**
 * While inspecting, WebView still owns scroll, zoom and long-press. Suppress only a short
 * tap's final event so the page cannot activate a link or form control being selected.
 */
internal class ProjectWebPickerHost(context: Context) : FrameLayout(context) {
    var pickTap: ((Float, Float) -> Unit)? = null
        set(value) {
            if ((field == null) != (value == null)) tap.cancel()
            field = value
        }

    private val tap = ProjectWebTapTracker(
        ViewConfiguration.get(context).scaledTouchSlop.toFloat(),
        ViewConfiguration.getLongPressTimeout().toLong(),
    )
    private var deliveredDown = false

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val picker = pickTap
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (picker != null) tap.down(event.x, event.y, event.eventTime) else tap.cancel()
                return super.dispatchTouchEvent(event).also { deliveredDown = it }
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> tap.cancel()
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount != 1) tap.cancel()
                else {
                    for (index in 0 until event.historySize) tap.move(event.getHistoricalX(index), event.getHistoricalY(index))
                    tap.move(event.x, event.y)
                }
            }
            MotionEvent.ACTION_UP -> {
                val shortTap = tap.up(event.x, event.y, event.eventTime)
                if (picker != null && deliveredDown && shortTap && width > 0 && height > 0 &&
                    event.x in 0f..width.toFloat() && event.y in 0f..height.toFloat()
                ) {
                    val cancelled = MotionEvent.obtain(event)
                    cancelled.action = MotionEvent.ACTION_CANCEL
                    try {
                        super.dispatchTouchEvent(cancelled)
                    } finally {
                        cancelled.recycle()
                    }
                    picker(event.x / width, event.y / height)
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(event)
    }
}
