package com.muthukumar.echo.designsystem

import android.provider.Settings
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

/**
 * Margin motion. Values mirror `design/tokens.css` (--dur-*, --ease). Every animation in the app
 * goes through here: never write a raw `tween(…)`, duration or easing in a screen.
 *
 * - Enter on [EASE] (fast out, long settle), exit on [EASE_EXIT] and ~30% shorter.
 * - Things move a short distance ([NUDGE]) and fade; nothing slides a full screen, bounces or loops.
 * - Springs only for things that track a finger or a value (progress, press scale), critically damped.
 * - With "Remove animations" on, [reduced] is true: movement is dropped and only fades remain
 *   (the system then also scales those to 0).
 */
object Motion {
    const val PRESS = 60       // press-down: near-instant so a tap never feels late
    const val FAST = 120      // --dur-preview: small state changes (colour, press, icons)
    const val BASE = 200      // --dur-base: content and screen enters
    const val EXIT = 140      // --dur-exit: exits, ~30% faster than enters
    const val SLOW = 280      // bigger surfaces: sheets, expanding sections

    /** --ease: cubic-bezier(0.22, 1, 0.36, 1). Decelerates hard, so motion feels immediate. */
    val EASE = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    /** Exits accelerate away and get out of the way. */
    val EASE_EXIT = CubicBezierEasing(0.4f, 0f, 1f, 1f)

    /** How far content travels on enter, as a fraction of its own size (screens) or in px (items). */
    const val NUDGE = 0.08f

    fun <T> enter(ms: Int = BASE, delay: Int = 0): FiniteAnimationSpec<T> = tween(ms, delay, EASE)
    fun <T> exit(ms: Int = EXIT): FiniteAnimationSpec<T> = tween(ms, 0, EASE_EXIT)
    fun <T> fast(): FiniteAnimationSpec<T> = tween(FAST, 0, EASE)
    /** For values that follow input (progress bars, press scale): no overshoot. */
    fun <T> spring(): FiniteAnimationSpec<T> = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
    private val intOffsetSpring = spring<IntOffset>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)

    // ---- navigation ----
    // Screens are opaque cards stacked on each other; nothing cross-fades, so two screens' text never
    // shows through each other. Push: the new screen slides in over the old one from the right edge
    // while the old one drifts a quarter width left underneath. Pop: exactly the reverse; the closing
    // screen slides off to the right on top and reveals the one below. Tabs: fade through (siblings).
    // NavHost draws the closing screen above the one it returns to, which this relies on.

    const val STACK = 300      // full-width travel needs a little longer than a nudge to read as one motion
    /** How far the screen underneath drifts, as a fraction of the width. */
    const val PARALLAX = 0.25f

    private fun <T> stack(): FiniteAnimationSpec<T> = tween(STACK, 0, EASE)

    fun push(reduced: Boolean): EnterTransition =
        if (reduced) fadeIn(enter()) else slideInHorizontally(stack()) { it }
    fun pushExit(reduced: Boolean): ExitTransition =
        if (reduced) fadeOut(exit()) else slideOutHorizontally(stack()) { -(it * PARALLAX).toInt() }
    fun pop(reduced: Boolean): EnterTransition =
        if (reduced) fadeIn(enter()) else slideInHorizontally(stack()) { -(it * PARALLAX).toInt() }
    fun popExit(reduced: Boolean): ExitTransition =
        if (reduced) fadeOut(exit()) else slideOutHorizontally(stack()) { it }
    /** Fade through: the old tab is gone before the new one finishes coming in. */
    val tabEnter: EnterTransition = fadeIn(enter(BASE, delay = EXIT / 2))
    val tabExit: ExitTransition = fadeOut(exit(EXIT / 2 + 10))

    // ---- content inside a screen ----

    /** Something appearing in place (a row, a hint, a button). */
    fun appear(reduced: Boolean = false): EnterTransition =
        if (reduced) fadeIn(enter()) else fadeIn(enter()) + expandVertically(enter(), expandFrom = androidx.compose.ui.Alignment.Top)
    fun disappear(reduced: Boolean = false): ExitTransition =
        if (reduced) fadeOut(exit()) else fadeOut(exit()) + shrinkVertically(exit(), shrinkTowards = androidx.compose.ui.Alignment.Top)
    /** Small glyphs (a clear button, a badge): fade and grow from 85%. */
    val glyphIn: EnterTransition = fadeIn(fast()) + scaleIn(fast(), initialScale = 0.85f)
    val glyphOut: ExitTransition = fadeOut(exit(FAST))

    /** Swap one piece of content for the next in a sequence (review cards, steps). */
    fun <S> AnimatedContentTransitionScope<S>.advance(reduced: Boolean): ContentTransform =
        if (reduced) fadeIn(enter()) togetherWith fadeOut(exit())
        else (slideInVertically(enter()) { (it * NUDGE / 2).toInt() } + fadeIn(enter(delay = EXIT / 3))) togetherWith
            (fadeOut(exit()) + slideOutVertically(exit()) { -(it * NUDGE / 4).toInt() }) using SizeTransform(clip = false) { _, _ -> enter<IntSize>() }

    /** Swap between states of the same thing (loading → empty → list): crossfade only. */
    fun <S> AnimatedContentTransitionScope<S>.swap(): ContentTransform =
        fadeIn(enter(delay = EXIT / 3)) togetherWith fadeOut(exit()) using SizeTransform(clip = false) { _, _ -> enter<IntSize>() }

    /** Spec for `Modifier.animateItem()` in lazy lists. */
    fun <T> item(): FiniteAnimationSpec<T> = tween(BASE, 0, EASE)
    val itemPlacement: FiniteAnimationSpec<IntOffset> get() = intOffsetSpring
}

/** True when the user turned on "Remove animations" (animator duration scale 0). */
@Composable
fun reducedMotion(): Boolean {
    val ctx = LocalContext.current
    return remember(ctx) { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/** Colour that eases to its new value instead of snapping (selected tabs, chips, toggles). */
@Composable
fun animatedColor(target: Color, label: String = "color"): State<Color> = animateColorAsState(target, Motion.fast(), label = label)

/**
 * Press feedback for custom buttons and rows: scales to 97% while held (0 ms in, so it feels
 * immediate) and settles back with a no-bounce spring. Pass the same [interaction] to `clickable`.
 */
fun Modifier.pressScale(interaction: MutableInteractionSource, scale: Float = 0.97f): Modifier = composed {
    val pressed = interaction.collectIsPressedAsState().value
    val s = animateFloatAsState(if (pressed) scale else 1f, if (pressed) tween(Motion.PRESS) else Motion.spring(), label = "press").value
    graphicsLayer { scaleX = s; scaleY = s }
}
