package com.akshat.staffregister.ui.common

import android.provider.Settings
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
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

// ----- turning pages -----
//
// Moving between laterals, between the tabs of a lateral and between days turns the page: the new
// page swings down onto the old one, hinged on the side it comes from (the right going forward, the
// left going back), shaded while it is still lifted. The page underneath darkens and sinks a little
// as it is covered. Going Back, the navigation host keeps the old screen on top, so there the same
// turn plays in reverse: the old page lifts away and the one underneath comes out of its shadow.

const val PAGE_TURN_MS = 420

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
val HoldPage: ExitTransition = fadeOut(tween(PAGE_TURN_MS), targetAlpha = 1f)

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

/** The page a lateral screen is showing, and the turn in progress, for its body, header and bottom bar. */
class LateralPage(val scope: AnimatedVisibilityScope, val turn: PageTurn)

val LocalLateralPage = compositionLocalOf<LateralPage?> { null }

/**
 * For the body of a lateral screen (between its header and the bottom bar): turns with the
 * lateral. Outside a lateral it is just the page colour.
 */
@Composable
fun Modifier.lateralBody(): Modifier {
    val page = LocalLateralPage.current ?: return this.background(MaterialTheme.colorScheme.background)
    return turningPage(page.scope, page.turn)
}

/**
 * For a lateral's header and bottom bar: while a page turns they cross-fade with the old ones
 * instead of turning, so the title, tabs and selected lateral change smoothly and stay in place.
 * [fadeIn] = false shows the new one at once (between two tabs of the same lateral, where only the
 * gold underline moves). The old one always fades out, which matters on Back, where it is on top.
 */
@Composable
fun Modifier.lateralChrome(fadeIn: Boolean = true): Modifier {
    val page = LocalLateralPage.current ?: return this
    val alpha by page.scope.transition.animateFloat(
        transitionSpec = { tween(PAGE_TURN_MS / 2) },
        label = "chrome"
    ) {
        when (it) {
            EnterExitState.PreEnter -> if (fadeIn) 0f else 1f
            EnterExitState.Visible -> 1f
            EnterExitState.PostExit -> 0f
        }
    }
    return this.graphicsLayer { if (page.turn.active) this.alpha = alpha }
}
