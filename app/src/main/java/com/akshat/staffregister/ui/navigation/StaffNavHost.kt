package com.akshat.staffregister.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.akshat.staffregister.ui.attendance.AttendanceScreen
import com.akshat.staffregister.ui.billing.BillScreen
import com.akshat.staffregister.ui.billing.BillingScreen
import com.akshat.staffregister.ui.billing.ItemsScreen
import com.akshat.staffregister.ui.common.LateralPage
import com.akshat.staffregister.ui.common.LateralTopBar
import com.akshat.staffregister.ui.common.LocalLateralPage
import com.akshat.staffregister.ui.common.HoldPage
import com.akshat.staffregister.ui.common.PageTurn
import com.akshat.staffregister.ui.common.LedgerNavBar
import com.akshat.staffregister.ui.common.LedgerNavItem
import com.akshat.staffregister.ui.common.LocalTransitionOrigin
import com.akshat.staffregister.ui.common.TransitionOriginHolder
import com.akshat.staffregister.ui.common.horizontalSwipe
import com.akshat.staffregister.ui.common.rememberContainer
import com.akshat.staffregister.ui.ledger.AccountScreen
import com.akshat.staffregister.ui.ledger.LedgerScreen
import com.akshat.staffregister.ui.register.ArchivedPartiesScreen
import com.akshat.staffregister.ui.register.PartyAccountScreen
import com.akshat.staffregister.ui.register.RegisterScreen
import com.akshat.staffregister.ui.security.PinGate
import com.akshat.staffregister.ui.settings.InactiveEmployeesScreen
import com.akshat.staffregister.ui.settings.NotificationPermissionPrompt
import com.akshat.staffregister.ui.settings.SettingsScreen

object Routes {
    const val ATTENDANCE = "attendance"
    const val LEDGER = "ledger"
    const val REGISTER = "register"
    const val BILLING = "billing"
    const val SETTINGS = "settings"
    const val INACTIVE = "inactive"
    const val ACCOUNT = "account/{employeeId}"
    const val PARTY = "party/{partyId}"
    const val ARCHIVED_PARTIES = "parties/archived"
    const val ITEMS = "billing/items"
    const val BILL = "billing/bill/{billId}"
    fun party(partyId: String) = "party/$partyId"
    fun bill(billId: String) = "billing/bill/$billId"
    fun account(employeeId: String) = "account/$employeeId"
}

private val GrowEasing = FastOutSlowInEasing
private const val OPEN_MS = 340

// The page underneath an opened screen recedes this far, and comes back from it.
private const val RECEDE_SCALE = 0.93f
private const val RECEDE_ALPHA = 0.4f

// Top-level pages in left-to-right order. Today and Staff ledger are the two pages of the Attendance
// lateral; Register and Billing follow it in the bottom bar.
private val TabOrder = listOf(Routes.ATTENDANCE, Routes.LEDGER, Routes.REGISTER, Routes.BILLING)
private fun isTab(route: String?) = route in TabOrder
private fun tabIndex(route: String?) = TabOrder.indexOf(route).coerceAtLeast(0)

private val AttendanceTabs = listOf("Today", "Staff ledger")

// ----- screen transitions -----
// Top-level pages turn like the pages of a book (see turningPage in ui/common/Motion.kt): the
// screens themselves don't move, their bodies turn and their headers cross-fade. Every other
// screen (an account, a bill, Settings, ...) grows out of the button or row that opened it while
// the page behind it recedes into shadow, and on Back shrinks into it while that page comes back.

private fun AnimatedContentTransitionScope<NavBackStackEntry>.isTurn() =
    isTab(initialState.destination.route) && isTab(targetState.destination.route)

private fun AnimatedContentTransitionScope<NavBackStackEntry>.startTurn(turn: PageTurn, newOnTop: Boolean) {
    turn.forward = tabIndex(targetState.destination.route) > tabIndex(initialState.destination.route)
    turn.newOnTop = newOnTop
    turn.active = true
}

private fun grow(origin: TransformOrigin): EnterTransition =
    scaleIn(initialScale = 0.3f, transformOrigin = origin, animationSpec = tween(OPEN_MS, easing = GrowEasing)) +
        fadeIn(tween(200))

private fun shrink(origin: TransformOrigin): ExitTransition =
    scaleOut(targetScale = 0.3f, transformOrigin = origin, animationSpec = tween(280, easing = GrowEasing)) +
        fadeOut(tween(220))

private val recede: ExitTransition =
    scaleOut(targetScale = RECEDE_SCALE, animationSpec = tween(OPEN_MS, easing = GrowEasing)) +
        fadeOut(tween(OPEN_MS), targetAlpha = RECEDE_ALPHA)

private val comeBack: EnterTransition =
    scaleIn(initialScale = RECEDE_SCALE, animationSpec = tween(300, easing = GrowEasing)) +
        fadeIn(tween(300), initialAlpha = RECEDE_ALPHA)

private fun AnimatedContentTransitionScope<NavBackStackEntry>.enterFor(origin: TransformOrigin, turn: PageTurn): EnterTransition =
    when {
        isTurn() -> { startTurn(turn, newOnTop = true); EnterTransition.None }
        !isTab(targetState.destination.route) -> { turn.active = false; grow(origin) }
        else -> { turn.active = false; fadeIn(tween(220)) }
    }

private fun AnimatedContentTransitionScope<NavBackStackEntry>.exitFor(origin: TransformOrigin): ExitTransition =
    when {
        isTurn() -> HoldPage
        // From an opened screen straight to a lateral (a date tapped in an employee's account).
        isTab(targetState.destination.route) -> shrink(origin)
        else -> recede
    }

private fun AnimatedContentTransitionScope<NavBackStackEntry>.popEnterFor(turn: PageTurn): EnterTransition =
    if (isTurn()) {
        startTurn(turn, newOnTop = false)
        EnterTransition.None
    } else {
        turn.active = false
        comeBack
    }

private fun AnimatedContentTransitionScope<NavBackStackEntry>.popExitFor(origin: TransformOrigin): ExitTransition =
    if (isTurn()) HoldPage else shrink(origin)

@Composable
fun StaffNavHost(showPermissionPrompt: Boolean = true) {
    val nav = rememberNavController()
    val container = rememberContainer()
    val origins = remember { TransitionOriginHolder() }
    val turn = remember { PageTurn() }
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

    val bottomBar: @Composable () -> Unit = {
        LedgerNavBar {
            LedgerNavItem(
                selected = current == Routes.ATTENDANCE || current == Routes.LEDGER,
                onClick = { if (current != Routes.ATTENDANCE && current != Routes.LEDGER) nav.navigateTopLevel(Routes.ATTENDANCE) },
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

    val openSettings: () -> Unit = { nav.navigate(Routes.SETTINGS) }
    val attendanceTopBar: @Composable (Int) -> Unit = { selected ->
        LateralTopBar(
            title = "Attendance",
            onOpenSettings = openSettings,
            tabs = AttendanceTabs,
            selectedTab = selected,
            onSelectTab = { nav.navigateTopLevel(if (it == 0) Routes.ATTENDANCE else Routes.LEDGER) }
        )
    }

    CompositionLocalProvider(LocalTransitionOrigin provides origins) {
        NavHost(
            navController = nav,
            startDestination = Routes.ATTENDANCE,
            enterTransition = { enterFor(origins.origin, turn) },
            exitTransition = { exitFor(origins.origin) },
            popEnterTransition = { popEnterFor(turn) },
            popExitTransition = { popExitFor(origins.origin) }
        ) {
            composable(Routes.ATTENDANCE) { LateralPageOf(this, turn) {
                // A swipe to the left moves to the Staff ledger page.
                Box(Modifier.fillMaxSize().horizontalSwipe(onSwipeLeft = { nav.navigateTopLevel(Routes.LEDGER) })) {
                    AttendanceScreen(
                        onOpenAccount = { nav.navigate(Routes.account(it)) },
                        topBar = { attendanceTopBar(0) },
                        bottomBar = bottomBar
                    )
                }
            } }
            composable(Routes.LEDGER) { LateralPageOf(this, turn) {
                // A swipe to the right moves back to the Today page.
                Box(Modifier.fillMaxSize().horizontalSwipe(onSwipeRight = { nav.navigateTopLevel(Routes.ATTENDANCE) })) {
                    LedgerScreen(
                        onOpenAccount = { nav.navigate(Routes.account(it)) },
                        topBar = { attendanceTopBar(1) },
                        bottomBar = bottomBar
                    )
                }
            } }
            composable(Routes.REGISTER) { LateralPageOf(this, turn) {
                PinGate("Register", bottomBar) {
                    RegisterScreen(
                        onOpenSettings = openSettings,
                        onOpenParty = { nav.navigate(Routes.party(it)) },
                        onOpenArchived = {
                            origins.origin = TransformOrigin.Center
                            nav.navigate(Routes.ARCHIVED_PARTIES)
                        },
                        onOpenBill = { nav.navigate(Routes.bill(it)) },
                        bottomBar = bottomBar
                    )
                }
            } }
            composable(Routes.BILLING) { LateralPageOf(this, turn) {
                PinGate("Billing", bottomBar) {
                    BillingScreen(
                        onOpenSettings = openSettings,
                        onOpenItems = { nav.navigate(Routes.ITEMS) },
                        onOpenBill = { nav.navigate(Routes.bill(it)) },
                        bottomBar = bottomBar
                    )
                }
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
                        onBack = { nav.popBackStack() }
                    )
                }
            }
            composable(
                route = Routes.PARTY,
                arguments = listOf(navArgument("partyId") { type = NavType.StringType })
            ) { backStackEntry ->
                val id = backStackEntry.arguments?.getString("partyId")
                if (id != null) PinGate("Register") {
                    PartyAccountScreen(
                        partyId = id,
                        onBack = { nav.popBackStack() },
                        // The linked side replaces this account, so Back still returns to the list.
                        onOpenParty = { other -> nav.navigate(Routes.party(other)) { popUpTo(Routes.PARTY) { inclusive = true } } },
                        onOpenBill = { nav.navigate(Routes.bill(it)) }
                    )
                }
            }
            composable(Routes.ARCHIVED_PARTIES) {
                PinGate("Register") {
                    ArchivedPartiesScreen(onOpenParty = { nav.navigate(Routes.party(it)) }, onBack = { nav.popBackStack() })
                }
            }
            composable(Routes.ITEMS) {
                PinGate("Billing") { ItemsScreen(onBack = { nav.popBackStack() }) }
            }
            composable(
                route = Routes.BILL,
                arguments = listOf(navArgument("billId") { type = NavType.StringType })
            ) { backStackEntry ->
                val id = backStackEntry.arguments?.getString("billId")
                if (id != null) PinGate("Billing") {
                    BillScreen(billId = id, onBack = { nav.popBackStack() }, onOpenItems = { nav.navigate(Routes.ITEMS) })
                }
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onBack = { nav.popBackStack() },
                    onOpenInactive = {
                        origins.origin = TransformOrigin.Center
                        nav.navigate(Routes.INACTIVE)
                    }
                )
            }
            composable(Routes.INACTIVE) {
                InactiveEmployeesScreen(
                    onOpenAccount = { nav.navigate(Routes.account(it)) },
                    onBack = { nav.popBackStack() }
                )
            }
        }
    }

    if (showPermissionPrompt) NotificationPermissionPrompt()
}

/** Gives a lateral's body, header and bottom bar the page turn they take part in. */
@Composable
private fun LateralPageOf(scope: AnimatedVisibilityScope, turn: PageTurn, content: @Composable () -> Unit) {
    val page = remember(scope) { LateralPage(scope, turn) }
    CompositionLocalProvider(LocalLateralPage provides page, content = content)
}

private fun androidx.navigation.NavHostController.navigateTopLevel(route: String) {
    navigate(route) {
        popUpTo(Routes.ATTENDANCE) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
