package com.akshat.staffregister.ui.common

import androidx.compose.foundation.pager.PagerState
import android.provider.Settings
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext

/**
 * False when the phone is set to remove animations (Developer options or Accessibility). Compose's
 * own animations already jump to their end then; this is for timed steps written with delays, such
 * as the startup and the bill roll-out, which then show their last frame straight away.
 */
@Composable
fun rememberAnimationsOn(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f) > 0f
    }
}

// ----- motion: slides for places, page turns for dates -----
//
// Two kinds of movement, each kept for one meaning:
//  - Going to another place (a lateral, or a tab within one) slides: the new page comes in from the
//    side it is on while the old one leaves the other way. Tabs are a pager, so the page also
//    follows the finger; laterals slide when picked in the bottom bar.
//  - Going to another date (a day, a month) turns the page: the new page swings down onto the old
//    one, hinged on the side it comes from (the right going forward, the left going back), shaded
//    while it is still lifted, while the page underneath darkens and sinks a little.

/** One slide between places. Quick, and decelerating so it lands softly. */
const val SLIDE_MS = 280
val SlideEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/**
 * A short wait before a lateral slides in. The first frame of a lateral that was not on screen is
 * the slow one (it is being built); waiting it out means the slide itself never skips frames.
 */
private const val SLIDE_DELAY_MS = 40

const val PAGE_TURN_MS = 380

/** How far the new page is lifted before it starts to fall, in degrees. */
private const val LIFT_DEGREES = 84f

/**
 * Which way the current turn goes. Whoever starts a turn sets it; the pages read it while drawing.
 * [active] is false while the same screens animate for another reason (opening an account from a
 * lateral, say), so the lateral's pages then neither turn nor fade.
 */
class PageTurn {
    var forward: Boolean = true
    var active: Boolean = true
    /** True when the new page is drawn on top (it lands); false on Back (the old page lifts away). */
    var newOnTop: Boolean = true
}

/**
 * Keeps the old page drawn, unchanged, until the turn is over (a fade that stays fully opaque).
 * Use it as the exit of whatever a new page turns over.
 */
val HoldPage: ExitTransition = fadeOut(tween(maxOf(PAGE_TURN_MS, SLIDE_MS + SLIDE_DELAY_MS)), targetAlpha = 1f)

/** The transition a turning page needs from its container: no own enter, kept until the turn ends. */
fun pageTurnTransform(clip: Boolean = false): ContentTransform =
    ContentTransform(
        targetContentEnter = EnterTransition.None,
        initialContentExit = HoldPage,
        targetContentZIndex = 1f,
        sizeTransform = if (clip) androidx.compose.animation.SizeTransform(clip = true) else null
    )

/** An AnimatedContent transition spec that turns pages, forward when [isForward] says so. */
fun <S> turnPages(turn: PageTurn, isForward: (from: S, to: S) -> Boolean): AnimatedContentTransitionScope<S>.() -> ContentTransform = {
    turn.forward = isForward(initialState, targetState)
    turn.active = true
    turn.newOnTop = true
    pageTurnTransform()
}

/** Days turn forward when going later in time. Dates are YYYY-MM-DD, so they compare as text. */
fun <S> turnDays(turn: PageTurn, dateOf: (S) -> String): AnimatedContentTransitionScope<S>.() -> ContentTransform =
    turnPages(turn) { from, to -> dateOf(to) > dateOf(from) }

/**
 * Makes this the page that turns: opaque in [color], swinging down when it arrives and darkening
 * when the next page lands on it. [scope] is the AnimatedContent (or navigation) content scope.
 */
@Composable
fun Modifier.turningPage(
    scope: AnimatedVisibilityScope,
    turn: PageTurn,
    color: Color = MaterialTheme.colorScheme.background
): Modifier {
    val progress by scope.transition.animateFloat(
        transitionSpec = { tween(PAGE_TURN_MS, easing = FastOutSlowInEasing) },
        label = "pageTurn"
    ) { state ->
        when (state) {
            EnterExitState.PreEnter -> -1f // lifted, about to fall
            EnterExitState.Visible -> 0f
            EnterExitState.PostExit -> 1f  // fully covered
        }
    }
    return this
        .graphicsLayer {
            val p = progress
            if (!turn.active || p == 0f) return@graphicsLayer
            val lift = when {
                turn.newOnTop && p < 0f -> -p  // the new page falling into place
                !turn.newOnTop && p > 0f -> p  // the old page lifting away
                else -> 0f
            }
            if (lift > 0f) {
                // Landing forward hinges on the right; lifting away going back is that same turn
                // reversed, so it hinges on the right too. The other way round, the left.
                val hingeRight = turn.forward == turn.newOnTop
                transformOrigin = TransformOrigin(if (hingeRight) 1f else 0f, 0.5f)
                rotationY = (if (hingeRight) LIFT_DEGREES else -LIFT_DEGREES) * lift
                cameraDistance = 36f * density
                // Edge-on it is a sliver; it shows as soon as it starts to fall.
                alpha = ((1f - lift) / 0.15f).coerceIn(0f, 1f)
            } else {
                // The page underneath: sunk a little while covered.
                val covered = if (p > 0f) p else -p
                val s = 1f - 0.035f * covered
                scaleX = s
                scaleY = s
            }
        }
        .drawWithContent {
            drawContent()
            val p = progress
            if (!turn.active || p == 0f) return@drawWithContent
            val lifting = (turn.newOnTop && p < 0f) || (!turn.newOnTop && p > 0f)
            if (lifting) {
                // Light falls off towards the lifted edge.
                val lift = if (p < 0f) -p else p
                val edge = Color.Black.copy(alpha = 0.34f * lift)
                val hinge = Color.Black.copy(alpha = 0.04f * lift)
                val hingeRight = turn.forward == turn.newOnTop
                drawRect(Brush.horizontalGradient(if (hingeRight) listOf(edge, hinge) else listOf(hinge, edge)))
            } else {
                val covered = if (p > 0f) p else -p
                drawRect(Color.Black.copy(alpha = 0.24f * covered))
            }
        }
        .background(color)
}

/**
 * Which way the lateral slide in progress goes. The navigation host sets it; the laterals read it
 * while drawing. [active] is false while a lateral animates for another reason (an account opening
 * over it, say), so it then does not slide.
 */
class LateralSlide {
    var forward: Boolean = true
    var active: Boolean = true
}

/** The navigation scope a lateral screen is shown in, and the slide in progress. */
class LateralPage(val scope: AnimatedVisibilityScope, val slide: LateralSlide)

val LocalLateralPage = compositionLocalOf<LateralPage?> { null }

/**
 * For the body of a lateral screen (between its header and the bottom bar): slides in from the
 * side the lateral is on and out the other way. Outside a lateral it is just the page colour.
 */
@Composable
fun Modifier.lateralBody(): Modifier {
    val bg = MaterialTheme.colorScheme.background
    val page = LocalLateralPage.current ?: return this.background(bg)
    val offset by page.scope.transition.animateFloat(
        transitionSpec = { tween(SLIDE_MS, delayMillis = SLIDE_DELAY_MS, easing = SlideEasing) },
        label = "lateralSlide"
    ) { state ->
        when (state) {
            EnterExitState.PreEnter -> 1f   // waiting at the side
            EnterExitState.Visible -> 0f
            EnterExitState.PostExit -> -1f  // gone to the other side
        }
    }
    return this
        .graphicsLayer {
            if (page.slide.active) translationX = offset * size.width * (if (page.slide.forward) 1f else -1f)
        }
        .background(bg)
}

/** Slides a lateral's pager to [page], as a tap on its tab does. */
suspend fun PagerState.slideToTab(page: Int) =
    animateScrollToPage(page, animationSpec = tween(SLIDE_MS, easing = SlideEasing))

/** True for the page of a pager that is showing; false for its neighbours kept ready off screen. */
val LocalPageShowing = compositionLocalOf { true }

/**
 * For a lateral's header and bottom bar: while the body slides they cross-fade with the old ones
 * instead of sliding, so the title, tabs and chosen lateral change smoothly and stay in place.
 * [fadeIn] = false shows the new one at once. The old one always fades out, which matters on Back,
 * where it is drawn on top.
 */
@Composable
fun Modifier.lateralChrome(fadeIn: Boolean = true): Modifier {
    val page = LocalLateralPage.current ?: return this
    val alpha by page.scope.transition.animateFloat(
        transitionSpec = { tween(SLIDE_MS * 3 / 4, delayMillis = SLIDE_DELAY_MS) },
        label = "chrome"
    ) {
        when (it) {
            EnterExitState.PreEnter -> if (fadeIn) 0f else 1f
            EnterExitState.Visible -> 1f
            EnterExitState.PostExit -> 0f
        }
    }
    return this.graphicsLayer { if (page.slide.active) this.alpha = alpha }
}
