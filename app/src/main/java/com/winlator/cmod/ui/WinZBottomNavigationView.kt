package com.winlator.cmod.ui

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.animation.DecelerateInterpolator
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.util.AttributeSet
import android.view.View
import androidx.core.view.ViewCompat
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.winlator.cmod.ContainersFragment
import com.winlator.cmod.FileManagerFragment
import com.winlator.cmod.InputControlsFragment
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.SettingsFragment
import com.winlator.cmod.ShortcutsFragment

class WinZBottomNavigationView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = com.google.android.material.R.attr.bottomNavigationStyle
) : BottomNavigationView(context, attrs, defStyleAttr) {

    private val highlight = Paint(Paint.ANTI_ALIAS_FLAG)
    private val highlightBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val currentBounds = RectF()
    private val nextBounds = RectF()
    private val targetBounds = RectF()
    private val startBounds = RectF()
    private val itemBounds = Rect()
    private var indicatorAnimation: ValueAnimator? = null
    private var indicatorId = View.NO_ID
    private fun dp(value: Float) = value * resources.displayMetrics.density

    private var appliedNavigationColors: Triple<Int, Int, Int>? = null

    fun applyNavigationColors(surface: Int, primary: Int, outline: Int) {
        val colors = Triple(surface, primary, outline)
        if (colors == appliedNavigationColors) return
        appliedNavigationColors = colors
        backgroundTintList = null
        background = GradientDrawable().apply {
            setColor(surface)
            cornerRadius = dp(20f)
            setStroke(dp(1f).toInt().coerceAtLeast(1), outline)
        }
        highlight.color = primary
        highlight.alpha = 30
        highlightBorder.color = primary
        highlightBorder.alpha = 95
        highlightBorder.strokeWidth = dp(1f)
        invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        val selected = findViewById<View>(selectedItemId)
        if (selected != null && selected.width > 0 && selected.height > 0) {
            selected.getDrawingRect(itemBounds)
            offsetDescendantRectToMyCoords(selected, itemBounds)
            nextBounds.set(itemBounds)
            nextBounds.inset(dp(4f), dp(6f))
            if (nextBounds != targetBounds || indicatorId != selectedItemId) {
                val animate = indicatorId != View.NO_ID && indicatorId != selectedItemId && isShown
                indicatorAnimation?.cancel()
                startBounds.set(currentBounds)
                targetBounds.set(nextBounds)
                indicatorId = selectedItemId
                if (animate && !currentBounds.isEmpty) {
                    indicatorAnimation = ValueAnimator.ofFloat(0f, 1f).apply {
                        duration = 200L
                        interpolator = DecelerateInterpolator()
                        addUpdateListener { animator ->
                            val t = animator.animatedValue as Float
                            currentBounds.set(
                                startBounds.left + (targetBounds.left - startBounds.left) * t,
                                startBounds.top + (targetBounds.top - startBounds.top) * t,
                                startBounds.right + (targetBounds.right - startBounds.right) * t,
                                startBounds.bottom + (targetBounds.bottom - startBounds.bottom) * t)
                            invalidate()
                        }
                        start()
                    }
                } else currentBounds.set(targetBounds)
            }
            if (!currentBounds.isEmpty) {
                canvas.drawRoundRect(currentBounds, dp(14f), dp(14f), highlight)
            }
        }
        super.dispatchDraw(canvas)
    }

    override fun onDetachedFromWindow() {
        indicatorAnimation?.cancel()
        indicatorAnimation = null
        indicatorId = View.NO_ID
        currentBounds.setEmpty()
        super.onDetachedFromWindow()
    }

    init {
        itemRippleColor = null
        itemBackgroundResource = 0
        applyNavigationColors(0xFF202226.toInt(), 0xFFE3E5E9.toInt(), 0xFF34373D.toInt())
        ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
            view.setPadding(0, 0, 0, 0)
            insets
        }
        setPadding(0, 0, 0, 0)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        setPadding(0, 0, 0, 0)
        ViewCompat.requestApplyInsets(this)
        post { restoreForCurrentOrientation() }
    }

    override fun onWindowVisibilityChanged(windowVisibility: Int) {
        super.onWindowVisibilityChanged(windowVisibility)
        if (windowVisibility == View.VISIBLE) {
            post { restoreForCurrentOrientation() }
        }
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) {
            post { restoreForCurrentOrientation() }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        post {
            if (newConfig.orientation == Configuration.ORIENTATION_PORTRAIT) {
                restoreForCurrentOrientation()
            }
        }
    }

    private fun restoreForCurrentOrientation() {
        if (resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT) return
        val activity = context.findMainActivity() ?: return
        val current = activity.supportFragmentManager.findFragmentById(R.id.FLFragmentContainer)
        val topLevel = current is ShortcutsFragment ||
            current is ContainersFragment ||
            current is InputControlsFragment ||
            current is SettingsFragment ||
            current is FileManagerFragment
        if (activity.isDetailMode || !topLevel || activity.supportFragmentManager.backStackEntryCount > 0) {
            visibility = View.GONE
        } else if (visibility != View.VISIBLE) visibility = View.VISIBLE
    }
}

private tailrec fun Context.findMainActivity(): MainActivity? = when (this) {
    is MainActivity -> this
    is ContextWrapper -> baseContext.findMainActivity()
    else -> null
}
