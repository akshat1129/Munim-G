package com.akshat.staffregister

import android.content.Context
import com.akshat.staffregister.data.backup.BackupRepository
import com.akshat.staffregister.data.backup.BackupSettings
import com.akshat.staffregister.data.backup.DriveBackupManager
import com.akshat.staffregister.data.backup.DriveSettings
import com.akshat.staffregister.data.local.StaffDatabase
import com.akshat.staffregister.data.repository.AttendanceRepository
import com.akshat.staffregister.data.billing.BillingSettings
import com.akshat.staffregister.data.billing.CartStore
import com.akshat.staffregister.data.repository.BillRepository
import com.akshat.staffregister.data.repository.CatalogueRepository
import com.akshat.staffregister.data.repository.EmployeeRepository
import com.akshat.staffregister.data.repository.LedgerRepository
import com.akshat.staffregister.data.repository.RegisterRepository
import com.akshat.staffregister.notifications.ReminderSettings
import com.akshat.staffregister.print.BillGallery
import com.akshat.staffregister.print.BillOutput
import com.akshat.staffregister.print.BluetoothPrinter
import com.akshat.staffregister.security.PinLock
import com.akshat.staffregister.security.PrefsPinStore
import com.akshat.staffregister.ui.register.RegisterSettings
import com.akshat.staffregister.ui.splash.GreetingSettings
import com.akshat.staffregister.ui.theme.ThemeSettings
import com.akshat.staffregister.data.backup.RestoreRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import com.akshat.staffregister.core.TodayClock

/** Simple manual dependency container, created once in [StaffApp]. */
class AppContainer(context: Context) {
    val database: StaffDatabase = StaffDatabase.build(context)
    val attendanceRepository = AttendanceRepository(database)
    val employeeRepository = EmployeeRepository(database, attendanceRepository)
    val ledgerRepository = LedgerRepository(database)
    val registerRepository = RegisterRepository(database)
    val catalogueRepository = CatalogueRepository(database)
    val billRepository = BillRepository(database)
    val cartStore = CartStore(context)
    val billingSettings = BillingSettings(context)
    val billOutput = BillOutput(context.applicationContext, billRepository, billingSettings, BluetoothPrinter(context.applicationContext), BillGallery(context.applicationContext))
    val reminderSettings = ReminderSettings(context)
    val backupSettings = BackupSettings(context)
    val backupRepository = BackupRepository(database, backupSettings, File(context.filesDir, "backups"))
    val themeSettings = ThemeSettings(context)
    val greetingSettings = GreetingSettings(context)
    val registerSettings = RegisterSettings(context)
    val pinLock = PinLock(PrefsPinStore(context))
    val driveSettings = DriveSettings(context)
    val driveBackup = DriveBackupManager({ backupRepository.createSnapshot() }, driveSettings)

    /** Work that must outlive any screen (Phase S2). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Today's date, moving on at midnight (Phase S2). */
    val todayClock = TodayClock(appScope)

    /** Restores run here, not in the Settings screen, so leaving Settings never cancels one (Phase S2). */
    val restoreRunner = RestoreRunner({ backupRepository.restore(it) }, appScope)

    /** Asks the Attendance register to show a date (from the employee calendar or a notification). */
    val attendanceDateRequest = MutableStateFlow<String?>(null)

    /** Asks the app to open Settings (from the backup reminder notification). */
    val openSettingsRequest = MutableStateFlow(false)

    /** Asks the app to open the carry-over list (from its reminder notification). */
    val openCarryOverRequest = MutableStateFlow(false)
}
