package com.akshat.staffregister.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.TransformOrigin
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.akshat.staffregister.ui.attendance.AttendanceLateral
import com.akshat.staffregister.ui.billing.BillScreen
import com.akshat.staffregister.ui.billing.BillingScreen
import com.akshat.staffregister.ui.billing.ItemsScreen
import com.akshat.staffregister.ui.common.LateralPage
import com.akshat.staffregister.ui.common.LocalLateralPage
import com.akshat.staffregister.ui.common.HoldPage
import com.akshat.staffregister.ui.common.LateralSlide
import com.akshat.staffregister.ui.common.SlideEasing
import com.akshat.staffregister.ui.common.LedgerNavBar
import com.akshat.staffregister.ui.common.LedgerNavItem
import com.akshat.staffregister.ui.common.LocalTransitionOrigin
import com.akshat.staffregister.ui.common.TransitionOriginHolder
import com.akshat.staffregister.ui.common.rememberContainer
import com.akshat.staffregister.ui.ledger.AccountScreen
import com.akshat.staffregister.ui.register.PartyAccountScreen
import com.akshat.staffregister.ui.register.RegisterScreen
import com.akshat.staffregister.ui.settings.InactiveEmployeesScreen
import com.akshat.staffregister.ui.settings.NotificationPermissionPrompt
import com.akshat.staffregister.ui.settings.SettingsScreen
import com.akshat.staffregister.ui.register.ManagePartiesScreen
import com.akshat.staffregister.ui.register.CarryOverScreen

object Routes {
    const val ATTENDANCE = "attendance"
    const val REGISTER = "register"
    const val BILLING = "billing"
    const val SETTINGS = "settings"
    const val INACTIVE = "inactive"
    const val ACCOUNT = "account/{employeeId}"
    const val PARTY = "party/{partyId}"
    const val PARTIES = "parties?archived={archived}"
    fun parties(archived: Boolean = false) = "parties?archived=$archived"
    const val CARRY_OVER = "register/carry-over"
    const val ITEMS = "billing/items"
    const val BILL = "billing/bill/{billId}?edit={edit}"
    fun party(partyId: String) = "party/$partyId"
    fun bill(billId: String, edit: Boolean = false) = "billing/bill/$billId?edit=$edit"
    fun account(employeeId: String) = "account/$employeeId"
}

// Opening a screen: quick, decelerating so it lands softly. The short wait lets the new screen's
// first (slow, building) frame pass before anything moves, so the growth never skips frames.
private const val OPEN_MS = 280
private const val CLOSE_MS = 220
private const val OPEN_DELAY_MS = 40

// The page underneath an opened screen recedes this far, and comes back from it.
private const val RECEDE_SCALE = 0.94f
private const val RECEDE_ALPHA = 0.5f

// The laterals in bottom-bar order.
private val TabOrder = listOf(Routes.ATTENDANCE, Routes.REGISTER, Routes.BILLING)
private fun isTab(route: String?) = route in TabOrder
private fun tabIndex(route: String?) = TabOrder.indexOf(route).coerceAtLeast(0)

// ----- screen transitions -----
// Laterals slide (see lateralBody in ui/common/Motion.kt): the screens themselves don't move, their
// bodies slide sideways and their headers cross-fade. Every other screen (an account, a bill,
// Settings, ...) grows out of the button or row that opened it while the page behind it recedes,
// and on Back shrinks into it while that page comes back.

private fun AnimatedContentTransitionScope<NavBackStackEntry>.isSlide() =
    isTab(initialState.destination.route) && isTab(targetState.destination.route)

private fun AnimatedContentTransitionScope<NavBackStackEntry>.startSlide(slide: LateralSlide) {
    slide.forward = tabIndex(targetState.destination.route) > tabIndex(initialState.destination.route)
    slide.active = true
}

private fun grow(origin: TransformOrigin): EnterTransition =
    scaleIn(
        initialScale = 0.4f, transformOrigin = origin,
        animationSpec = tween(OPEN_MS, delayMillis = OPEN_DELAY_MS, easing = SlideEasing)
    ) + fadeIn(tween(OPEN_MS / 2, delayMillis = OPEN_DELAY_MS))

private fun shrink(origin: TransformOrigin): ExitTransition =
    scaleOut(targetScale = 0.4f, transformOrigin = origin, animationSpec = tween(CLOSE_MS, easing = FastOutLinearInEasing)) +
        fadeOut(tween(CLOSE_MS))

private val recede: ExitTransition =
    scaleOut(targetScale = RECEDE_SCALE, animationSpec = tween(OPEN_MS, delayMillis = OPEN_DELAY_MS, easing = SlideEasing)) +
        fadeOut(tween(OPEN_MS, delayMillis = OPEN_DELAY_MS), targetAlpha = RECEDE_ALPHA)

private val comeBack: EnterTransition =
    scaleIn(initialScale = RECEDE_SCALE, animationSpec = tween(CLOSE_MS + 40, easing = SlideEasing)) +
        fadeIn(tween(CLOSE_MS), initialAlpha = RECEDE_ALPHA)

private fun AnimatedContentTransitionScope<NavBackStackEntry>.enterFor(origin: TransformOrigin, slide: LateralSlide): EnterTransition =
    when {
        isSlide() -> { startSlide(slide); EnterTransition.None }
        !isTab(targetState.destination.route) -> { slide.active = false; grow(origin) }
        else -> { slide.active = false; fadeIn(tween(200)) }
    }

private fun AnimatedContentTransitionScope<NavBackStackEntry>.exitFor(origin: TransformOrigin): ExitTransition =
    when {
        isSlide() -> HoldPage
        // From an opened screen straight to a lateral (a date tapped in an employee's account).
        isTab(targetState.destination.route) -> shrink(origin)
        else -> recede
    }

private fun AnimatedContentTransitionScope<NavBackStackEntry>.popEnterFor(slide: LateralSlide): EnterTransition =
    if (isSlide()) {
        startSlide(slide)
        EnterTransition.None
    } else {
        slide.active = false
        comeBack
    }

private fun AnimatedContentTransitionScope<NavBackStackEntry>.popExitFor(origin: TransformOrigin): ExitTransition =
    if (isSlide()) HoldPage else shrink(origin)

@Composable
fun StaffNavHost(showPermissionPrompt: Boolean = true) {
    val nav = rememberNavController()
    val container = rememberContainer()
    val origins = remember { TransitionOriginHolder() }
    val slide = remember { LateralSlide() }
    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination?.route

    // Any request to show an attendance date (calendar tap, reminder tap) brings the register forward.
    LaunchedEffect(Unit) {
        container.attendanceDateRequest.collect { requested ->
            if (requested != null) nav.navigateTopLevel(Routes.ATTENDANCE)
        }
    }

    // The backup reminder opens Settings, where the Backup section lives.
    LaunchedEffect(Unit) {
        container.openSettingsRequest.collect { requested ->
            if (requested) {
                origins.origin = TransformOrigin.Center
                nav.navigate(Routes.SETTINGS) { launchSingleTop = true }
                container.openSettingsRequest.value = false
            }
        }
    }

    // The carry-over reminder opens its list, with the Register behind it for Back.
    LaunchedEffect(Unit) {
        container.openCarryOverRequest.collect { requested ->
            if (requested) {
                if (nav.currentDestination?.route != Routes.CARRY_OVER) {
                    nav.navigateTopLevel(Routes.REGISTER)
                    origins.origin = TransformOrigin.Center
                    nav.navigate(Routes.CARRY_OVER) { launchSingleTop = true }
                }
                container.openCarryOverRequest.value = false
            }
        }
    }

    val bottomBar: @Composable () -> Unit = {
        LedgerNavBar(labels = listOf("Attendance", "Register", "Billing")) {
            LedgerNavItem(
                selected = current == Routes.ATTENDANCE,
                onClick = { nav.navigateTopLevel(Routes.ATTENDANCE) },
                icon = { Icon(Icons.Default.EventAvailable, contentDescription = null) },
                label = "Attendance"
            )
            LedgerNavItem(
                selected = current == Routes.REGISTER,
                onClick = { nav.navigateTopLevel(Routes.REGISTER) },
                icon = { Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null) },
                label = "Register"
            )
            LedgerNavItem(
                selected = current == Routes.BILLING,
                onClick = { nav.navigateTopLevel(Routes.BILLING) },
                icon = { Icon(Icons.AutoMirrored.Filled.ReceiptLong, contentDescription = null) },
                label = "Billing"
            )
        }
    }

    val openSettings: () -> Unit = { nav.go(Routes.SETTINGS) }

    CompositionLocalProvider(LocalTransitionOrigin provides origins) {
        NavHost(
            navController = nav,
            startDestination = Routes.ATTENDANCE,
            enterTransition = { enterFor(origins.origin, slide) },
            exitTransition = { exitFor(origins.origin) },
            popEnterTransition = { popEnterFor(slide) },
            popExitTransition = { popExitFor(origins.origin) }
        ) {
            composable(Routes.ATTENDANCE) { LateralPageOf(this, slide) {
                AttendanceLateral(
                    onOpenAccount = { nav.go(Routes.account(it)) },
                    onOpenSettings = openSettings,
                    bottomBar = bottomBar
                )
            } }
            composable(Routes.REGISTER) { LateralPageOf(this, slide) {
                RegisterScreen(
                    onOpenSettings = openSettings,
                    onOpenParty = { nav.go(Routes.party(it)) },
                    onOpenParties = { archived ->
                        origins.origin = TransformOrigin.Center
                        nav.go(Routes.parties(archived))
                    },
                    onOpenCarryOver = { nav.go(Routes.CARRY_OVER) },
                    onOpenBill = { id, edit -> nav.go(Routes.bill(id, edit)) },
                    bottomBar = bottomBar
                )
            } }
            composable(Routes.BILLING) { LateralPageOf(this, slide) {
                BillingScreen(
                    onOpenSettings = openSettings,
                    onOpenItems = { nav.go(Routes.ITEMS) },
                    onOpenBill = { nav.go(Routes.bill(it)) },
                    bottomBar = bottomBar
                )
            } }
            composable(
                route = Routes.ACCOUNT,
                arguments = listOf(navArgument("employeeId") { type = NavType.StringType })
            ) { backStackEntry ->
                val id = backStackEntry.arguments?.getString("employeeId")
                if (id != null) {
                    AccountScreen(
                        employeeId = id,
                        onOpenDate = { date -> container.attendanceDateRequest.value = date },
                        onBack = { nav.back() }
                    )
                }
            }
            composable(
                route = Routes.PARTY,
                arguments = listOf(navArgument("partyId") { type = NavType.StringType })
            ) { backStackEntry ->
                val id = backStackEntry.arguments?.getString("partyId")
                if (id != null) PartyAccountScreen(
                    partyId = id,
                    onBack = { nav.back() },
                    // The linked side replaces this account, so Back still returns to the list.
                    onOpenParty = { other -> nav.go(Routes.party(other)) { popUpTo(Routes.PARTY) { inclusive = true } } },
                    onOpenBill = { nav.go(Routes.bill(it)) }
                )
            }
            composable(
                route = Routes.PARTIES,
                arguments = listOf(navArgument("archived") { type = NavType.BoolType; defaultValue = false })
            ) { backStackEntry ->
                ManagePartiesScreen(
                    startArchived = backStackEntry.arguments?.getBoolean("archived") == true,
                    onOpenParty = { nav.go(Routes.party(it)) },
                    onBack = { nav.back() }
                )
            }
            composable(Routes.CARRY_OVER) {
                CarryOverScreen(
                    onBack = { nav.back() },
                    onOpenParty = { nav.go(Routes.party(it)) },
                    onEditBill = { nav.go(Routes.bill(it, edit = true)) }
                )
            }
            composable(Routes.ITEMS) {
                ItemsScreen(onBack = { nav.back() })
            }
            composable(
                route = Routes.BILL,
                arguments = listOf(
                    navArgument("billId") { type = NavType.StringType },
                    navArgument("edit") { type = NavType.BoolType; defaultValue = false }
                )
            ) { backStackEntry ->
                val id = backStackEntry.arguments?.getString("billId")
                if (id != null) {
                    BillScreen(
                        billId = id, onBack = { nav.back() }, onOpenItems = { nav.go(Routes.ITEMS) },
                        startEditing = backStackEntry.arguments?.getBoolean("edit") == true
                    )
                }
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onBack = { nav.back() },
                    onOpenInactive = {
                        origins.origin = TransformOrigin.Center
                        nav.go(Routes.INACTIVE)
                    }
                )
            }
            composable(Routes.INACTIVE) {
                InactiveEmployeesScreen(
                    onOpenAccount = { nav.go(Routes.account(it)) },
                    onBack = { nav.back() }
                )
            }
        }
    }

    if (showPermissionPrompt) NotificationPermissionPrompt()
}

/** Gives a lateral's body, header and bottom bar the page turn they take part in. */
@Composable
private fun LateralPageOf(scope: AnimatedVisibilityScope, slide: LateralSlide, content: @Composable () -> Unit) {
    val page = remember(scope) { LateralPage(scope, slide) }
    CompositionLocalProvider(LocalLateralPage provides page, content = content)
}

private fun androidx.navigation.NavHostController.navigateTopLevel(route: String) {
    navigate(route) {
        popUpTo(Routes.ATTENDANCE) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * Opens [route] only while the current screen is fully on screen (Phase S2). A second tap during
 * the slide or page turn is ignored, so a quick double tap never opens the same screen twice.
 */
private fun androidx.navigation.NavHostController.go(route: String, builder: androidx.navigation.NavOptionsBuilder.() -> Unit = {}) {
    if (isSettled()) navigate(route, builder)
}

/** Goes back one screen, ignoring a second tap while the first is still animating (Phase S2). */
private fun androidx.navigation.NavHostController.back() {
    if (isSettled()) popBackStack()
}

private fun androidx.navigation.NavHostController.isSettled(): Boolean =
    currentBackStackEntry?.lifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) ?: true
