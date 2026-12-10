package com.akshat.staffregister.data.backup

/** The owner-facing wording of the restore dialogs. Pure, so it is unit tested. */
object BackupMessages {

    /** What the backup holds and what restoring it will do (shown below the backup's date). */
    fun confirmBody(s: BackupSnapshot): String {
        val payments = s.ledger.count { it.attendanceRecordId == null }
        val lines = buildList {
            add("• ${s.employees.size} employees")
            add("• ${s.attendance.size} attendance days")
            add("• $payments staff payments and advances")
            if (!s.isAttendanceOnly) {
                add("• ${s.parties.size} customers and suppliers")
                add("• ${s.registerEntries.size} register entries")
            }
            if (s.hasCatalogue) add("• ${s.items.size} items in the price list")
            if (s.hasBills) add("• ${s.bills.size} bills")
        }
        val effect = when {
            s.isAttendanceOnly ->
                "This is an older backup with attendance data only. Restoring replaces the attendance and staff " +
                    "ledger on this phone. The Register, the item list and the bills are not changed."
            !s.hasCatalogue ->
                "This backup was made before the item list existed. Restoring replaces the attendance, staff " +
                    "ledger and Register on this phone. The item list and the bills are not changed."
            !s.hasBills ->
                "This backup was made before bills existed. Restoring replaces the attendance, staff " +
                    "ledger, Register and item list on this phone. The bills are not changed."
            else -> "Restoring replaces ALL data currently on this phone."
        }
        return lines.joinToString("\n") + "\n\n" + effect +
            " If you are unsure, tap Cancel and use \"Back up now\" first."
    }

    /** Shown after a successful restore. */
    /** Restore stopped before anything changed: the safety copy could not be saved (Phase S2). */
    const val SAFETY_COPY_FAILED =
        "Restore stopped: a safety copy of the data on this phone could not be saved first, so nothing was changed. " +
            "Free some space on the phone and try again."

    /** Any other restore failure: the transaction rolled back. */
    const val RESTORE_FAILED = "Restore failed. Your existing data was not changed."

    fun resultText(r: RestoreSummary): String {
        val main = buildString {
            append("Restored ${r.employees} employees, ${r.attendanceDays} attendance days and ${r.entries} staff payments")
            when {
                r.attendanceOnly -> append(". The Register, the item list and the bills were left as they were.")
                r.catalogueKept -> append(
                    ", plus ${r.parties} customers and suppliers with ${r.registerEntries} register entries. " +
                        "The item list and the bills were left as they were."
                )
                r.billsKept -> append(
                    ", plus ${r.parties} customers and suppliers with ${r.registerEntries} register entries, " +
                        "and ${r.items} items. The bills were left as they were."
                )
                else -> append(
                    ", plus ${r.parties} customers and suppliers with ${r.registerEntries} register entries, " +
                        "${r.items} items and ${r.bills} bills."
                )
            }
        }
        val warning = if (r.wageLinkWarnings > 0) {
            "\n\nNote: ${r.wageLinkWarnings} days have a wage entry that doesn't match their attendance. " +
                "Open those days on the Today page to review."
        } else {
            ""
        }
        return main + warning
    }
}
