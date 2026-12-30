package com.akshat.staffregister.data.backup

import com.akshat.staffregister.data.local.AttendanceEntity
import com.akshat.staffregister.data.local.AuditLogEntity
import com.akshat.staffregister.data.local.BillEntity
import com.akshat.staffregister.data.local.BillLineEntity
import com.akshat.staffregister.data.local.EmployeeEntity
import com.akshat.staffregister.data.local.ItemCategoryEntity
import com.akshat.staffregister.data.local.ItemEntity
import com.akshat.staffregister.data.local.LedgerTransactionEntity
import com.akshat.staffregister.data.local.PartyEntity
import com.akshat.staffregister.data.local.RegisterEntryEntity
import com.akshat.staffregister.data.local.WageRateEntity
import com.akshat.staffregister.domain.model.AttendanceStatus
import com.akshat.staffregister.domain.model.BillStatus
import com.akshat.staffregister.domain.model.LedgerType
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.PaymentMode
import com.akshat.staffregister.domain.model.PricingUnit
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.domain.model.RegisterEntryType
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Reads and writes the backup file: plain JSON with a format version and record counts.
 *
 * Version history:
 *  1 - attendance lateral only (employees, wage rates, attendance, staff ledger, audit log).
 *  2 - adds the register lateral (parties, register entries). Version 1 files still restore.
 *      From Phase R2 a party may carry "linkedPartyId" and an entry "pairedEntryId" (set-offs).
 *      Both are optional, so format 2 files written before R2 read exactly as before.
 *  3 - adds the item list of the Billing lateral (item categories, items). Phase B1.
 *      Older files still restore, and leave the phone's item list as it is.
 *  4 - adds bills and their lines. Phase B2. Older files still restore, and leave the
 *      phone's bills as they are.
 *  5 - a register entry made by a credit or part-paid bill carries "billId". Phase B4.
 *      The field is optional, so format 4 files read exactly as before.
 *  6 - a bill carries "editedAt", the time of its latest edit. Phase B5. The field is
 *      optional, so format 5 and older files restore their bills with no edit mark.
 *  7 - a register entry carries "carriedOver": in the register, or still waiting on the Daily
 *      Panna. In older files every entry was in the register unless settled the same day.
 *  8 - one sale for the unpaid amount. Older files have the total sale and a linked payment.
 */
object BackupCodec {
    const val FORMAT_VERSION = 8
    /** Kept from the app's first name (Staff Register) so every existing backup still restores. */
    const val APP_ID = "staff-register"

    fun encode(s: BackupSnapshot): String {
        val root = JSONObject()
        root.put("app", APP_ID)
        root.put("formatVersion", FORMAT_VERSION)
        root.put("createdAt", s.createdAt)
        root.put(
            "counts",
            JSONObject()
                .put("employees", s.employees.size)
                .put("wageRates", s.wageRates.size)
                .put("attendance", s.attendance.size)
                .put("ledger", s.ledger.size)
                .put("audit", s.audit.size)
                .put("parties", s.parties.size)
                .put("registerEntries", s.registerEntries.size)
                .put("itemCategories", s.itemCategories.size)
                .put("items", s.items.size)
                .put("bills", s.bills.size)
                .put("billLines", s.billLines.size)
        )
        root.put("employees", JSONArray().also { a -> s.employees.forEach { a.put(employeeJson(it)) } })
        root.put("wageRates", JSONArray().also { a -> s.wageRates.forEach { a.put(wageRateJson(it)) } })
        root.put("attendance", JSONArray().also { a -> s.attendance.forEach { a.put(attendanceJson(it)) } })
        root.put("ledger", JSONArray().also { a -> s.ledger.forEach { a.put(ledgerJson(it)) } })
        root.put("audit", JSONArray().also { a -> s.audit.forEach { a.put(auditJson(it)) } })
        root.put("parties", JSONArray().also { a -> s.parties.forEach { a.put(partyJson(it)) } })
        root.put("registerEntries", JSONArray().also { a -> s.registerEntries.forEach { a.put(registerEntryJson(it)) } })
        root.put("itemCategories", JSONArray().also { a -> s.itemCategories.forEach { a.put(categoryJson(it)) } })
        root.put("items", JSONArray().also { a -> s.items.forEach { a.put(itemJson(it)) } })
        root.put("bills", JSONArray().also { a -> s.bills.forEach { a.put(billJson(it)) } })
        root.put("billLines", JSONArray().also { a -> s.billLines.forEach { a.put(billLineJson(it)) } })
        return root.toString(2)
    }

    @Throws(BackupFormatException::class)
    fun decode(text: String): BackupSnapshot {
        val root = try {
            JSONObject(text)
        } catch (e: JSONException) {
            throw BackupFormatException("This file is not a valid backup.")
        }
        try {
            if (root.optString("app") != APP_ID) {
                throw BackupFormatException("This file is not a Munim G backup.")
            }
            val version = root.getInt("formatVersion")
            if (version < 1) throw BackupFormatException("The backup file is damaged or incomplete.")
            if (version > FORMAT_VERSION) {
                throw BackupFormatException("This backup was made by a newer version of the app. Please update the app first.")
            }
            val employees = root.getJSONArray("employees").objects().map(::employee)
            val wageRates = root.getJSONArray("wageRates").objects().map(::wageRate)
            val attendance = root.getJSONArray("attendance").objects().map(::attendance)
            val ledger = root.getJSONArray("ledger").objects().map(::ledger)
            val audit = root.getJSONArray("audit").objects().map(::audit)
            // Version 1 files have no register data; it is left out, not treated as empty-and-replace.
            val parties = if (version >= 2) root.getJSONArray("parties").objects().map(::party) else emptyList()
            val registerEntries =
                if (version >= 2) root.getJSONArray("registerEntries").objects().map { registerEntry(it, version) } else emptyList()
            // Files before version 3 have no item list; restoring them leaves the phone's list alone.
            val itemCategories =
                if (version >= 3) root.getJSONArray("itemCategories").objects().map(::category) else emptyList()
            val items = if (version >= 3) root.getJSONArray("items").objects().map(::item) else emptyList()
            // Files before version 4 have no bills; restoring them leaves the phone's bills alone.
            val bills = if (version >= 4) root.getJSONArray("bills").objects().map(::bill) else emptyList()
            val billLines = if (version >= 4) root.getJSONArray("billLines").objects().map(::billLine) else emptyList()

            val counts = root.getJSONObject("counts")
            val countsMatch = counts.getInt("employees") == employees.size &&
                counts.getInt("wageRates") == wageRates.size &&
                counts.getInt("attendance") == attendance.size &&
                counts.getInt("ledger") == ledger.size &&
                counts.getInt("audit") == audit.size &&
                (version < 2 || (counts.getInt("parties") == parties.size &&
                    counts.getInt("registerEntries") == registerEntries.size)) &&
                (version < 3 || (counts.getInt("itemCategories") == itemCategories.size &&
                    counts.getInt("items") == items.size)) &&
                (version < 4 || (counts.getInt("bills") == bills.size &&
                    counts.getInt("billLines") == billLines.size))
            if (!countsMatch) throw BackupFormatException("The backup file is damaged or incomplete.")

            return BackupSnapshot(
                root.getLong("createdAt"), employees, wageRates, attendance, ledger, audit,
                parties = parties, registerEntries = registerEntries,
                itemCategories = itemCategories, items = items, bills = bills, billLines = billLines,
                formatVersion = version
            )
        } catch (e: JSONException) {
            throw BackupFormatException("The backup file is damaged or incomplete.")
        } catch (e: IllegalArgumentException) {
            throw BackupFormatException("The backup file contains values this app does not understand.")
        }
    }

    // ---- encoding helpers (null values are simply left out) ----
    private fun employeeJson(e: EmployeeEntity) = JSONObject()
        .put("id", e.id).put("name", e.name).put("isActive", e.isActive)
        .putOpt("notes", e.notes).put("createdAt", e.createdAt).put("updatedAt", e.updatedAt)

    private fun wageRateJson(w: WageRateEntity) = JSONObject()
        .put("id", w.id).put("employeeId", w.employeeId)
        .put("effectiveFrom", w.effectiveFrom).put("dailyWagePaise", w.dailyWagePaise)

    private fun attendanceJson(a: AttendanceEntity) = JSONObject()
        .put("id", a.id).put("employeeId", a.employeeId).put("workDate", a.workDate)
        .putOpt("firstHalf", a.firstHalf?.name).putOpt("secondHalf", a.secondHalf?.name)
        .putOpt("appliedDailyWagePaise", a.appliedDailyWagePaise)
        .put("createdAt", a.createdAt).put("updatedAt", a.updatedAt)

    private fun ledgerJson(t: LedgerTransactionEntity) = JSONObject()
        .put("id", t.id).put("employeeId", t.employeeId).put("transactionDate", t.transactionDate)
        .put("type", t.type.name).put("signedAmountPaise", t.signedAmountPaise)
        .putOpt("note", t.note).putOpt("attendanceRecordId", t.attendanceRecordId)
        .put("createdAt", t.createdAt).put("updatedAt", t.updatedAt)

    private fun auditJson(a: AuditLogEntity) = JSONObject()
        .put("id", a.id).put("entityType", a.entityType).put("entityId", a.entityId)
        .put("action", a.action).putOpt("beforeValue", a.beforeValue).putOpt("afterValue", a.afterValue)
        .put("changedAt", a.changedAt)

    private fun partyJson(p: PartyEntity) = JSONObject()
        .put("id", p.id).put("name", p.name).put("type", p.type.name).put("book", p.book.name)
        .putOpt("phone", p.phone).putOpt("note", p.note).put("isArchived", p.isArchived)
        .put("createdAt", p.createdAt).put("updatedAt", p.updatedAt).putOpt("linkedPartyId", p.linkedPartyId)

    private fun registerEntryJson(e: RegisterEntryEntity) = JSONObject()
        .put("id", e.id).putOpt("partyId", e.partyId).putOpt("oneOffName", e.oneOffName)
        .put("entryDate", e.entryDate).put("type", e.type.name).put("signedAmountPaise", e.signedAmountPaise)
        .put("settledToday", e.settledToday).putOpt("note", e.note)
        .put("createdAt", e.createdAt).put("updatedAt", e.updatedAt).putOpt("pairedEntryId", e.pairedEntryId)
        .putOpt("billId", e.billId).put("carriedOver", e.carriedOver)

    private fun categoryJson(c: ItemCategoryEntity) = JSONObject()
        .put("id", c.id).put("name", c.name).put("sortOrder", c.sortOrder)

    private fun itemJson(i: ItemEntity) = JSONObject()
        .put("id", i.id).put("name", i.name).putOpt("categoryId", i.categoryId)
        .put("pricingUnit", i.pricingUnit.name).putOpt("packLabel", i.packLabel).put("pricePaise", i.pricePaise)
        .put("isArchived", i.isArchived).put("createdAt", i.createdAt).put("updatedAt", i.updatedAt)

    private fun billJson(b: BillEntity) = JSONObject()
        .put("id", b.id).put("billNumber", b.billNumber).put("billDate", b.billDate)
        .put("createdAt", b.createdAt).put("updatedAt", b.updatedAt)
        .putOpt("partyId", b.partyId).putOpt("customerName", b.customerName)
        .put("subtotalPaise", b.subtotalPaise).put("discountPaise", b.discountPaise)
        .put("roundOffPaise", b.roundOffPaise).put("totalPaise", b.totalPaise).put("paidPaise", b.paidPaise)
        .putOpt("paidMode", b.paidMode?.name).put("creditPaise", b.creditPaise).putOpt("creditBook", b.creditBook?.name)
        .put("status", b.status.name).putOpt("imagePath", b.imagePath).putOpt("editedAt", b.editedAt)

    private fun billLineJson(l: BillLineEntity) = JSONObject()
        .put("id", l.id).put("billId", l.billId).put("lineNo", l.lineNo).putOpt("itemId", l.itemId)
        .put("itemName", l.itemName).put("pricingUnit", l.pricingUnit.name).putOpt("packLabel", l.packLabel)
        .put("quantityMilli", l.quantityMilli).put("ratePaise", l.ratePaise).put("amountPaise", l.amountPaise)

    // ---- decoding helpers ----
    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
    private fun JSONObject.stringOrNull(key: String): String? = if (isNull(key)) null else getString(key)
    private fun JSONObject.longOrNull(key: String): Long? = if (isNull(key)) null else getLong(key)

    private fun employee(o: JSONObject) = EmployeeEntity(
        id = o.getString("id"), name = o.getString("name"), isActive = o.getBoolean("isActive"),
        notes = o.stringOrNull("notes"), createdAt = o.getLong("createdAt"), updatedAt = o.getLong("updatedAt")
    )

    private fun wageRate(o: JSONObject) = WageRateEntity(
        id = o.getString("id"), employeeId = o.getString("employeeId"),
        effectiveFrom = o.getString("effectiveFrom"), dailyWagePaise = o.getLong("dailyWagePaise")
    )

    private fun attendance(o: JSONObject) = AttendanceEntity(
        id = o.getString("id"), employeeId = o.getString("employeeId"), workDate = o.getString("workDate"),
        firstHalf = o.stringOrNull("firstHalf")?.let { AttendanceStatus.valueOf(it) },
        secondHalf = o.stringOrNull("secondHalf")?.let { AttendanceStatus.valueOf(it) },
        appliedDailyWagePaise = o.longOrNull("appliedDailyWagePaise"),
        createdAt = o.getLong("createdAt"), updatedAt = o.getLong("updatedAt")
    )

    private fun ledger(o: JSONObject) = LedgerTransactionEntity(
        id = o.getString("id"), employeeId = o.getString("employeeId"),
        transactionDate = o.getString("transactionDate"), type = LedgerType.valueOf(o.getString("type")),
        signedAmountPaise = o.getLong("signedAmountPaise"), note = o.stringOrNull("note"),
        attendanceRecordId = o.stringOrNull("attendanceRecordId"),
        createdAt = o.getLong("createdAt"), updatedAt = o.getLong("updatedAt")
    )

    private fun party(o: JSONObject) = PartyEntity(
        id = o.getString("id"), name = o.getString("name"),
        type = PartyType.valueOf(o.getString("type")), book = RegisterBook.valueOf(o.getString("book")),
        phone = o.stringOrNull("phone"), note = o.stringOrNull("note"), isArchived = o.getBoolean("isArchived"),
        createdAt = o.getLong("createdAt"), updatedAt = o.getLong("updatedAt"),
        linkedPartyId = o.stringOrNull("linkedPartyId")
    )

    private fun registerEntry(o: JSONObject, version: Int) = RegisterEntryEntity(
        id = o.getString("id"), partyId = o.stringOrNull("partyId"), oneOffName = o.stringOrNull("oneOffName"),
        entryDate = o.getString("entryDate"), type = RegisterEntryType.valueOf(o.getString("type")),
        signedAmountPaise = o.getLong("signedAmountPaise"), settledToday = o.getBoolean("settledToday"),
        note = o.stringOrNull("note"), createdAt = o.getLong("createdAt"), updatedAt = o.getLong("updatedAt"),
        pairedEntryId = o.stringOrNull("pairedEntryId"),
        billId = o.stringOrNull("billId"),
        carriedOver = if (version >= 7) o.getBoolean("carriedOver") else !o.getBoolean("settledToday")
    )

    private fun category(o: JSONObject) = ItemCategoryEntity(
        id = o.getString("id"), name = o.getString("name"), sortOrder = o.getInt("sortOrder")
    )

    private fun item(o: JSONObject) = ItemEntity(
        id = o.getString("id"), name = o.getString("name"), categoryId = o.stringOrNull("categoryId"),
        pricingUnit = PricingUnit.valueOf(o.getString("pricingUnit")), packLabel = o.stringOrNull("packLabel"),
        pricePaise = o.getLong("pricePaise"), isArchived = o.getBoolean("isArchived"),
        createdAt = o.getLong("createdAt"), updatedAt = o.getLong("updatedAt")
    )

    private fun bill(o: JSONObject) = BillEntity(
        id = o.getString("id"), billNumber = o.getInt("billNumber"), billDate = o.getString("billDate"),
        createdAt = o.getLong("createdAt"), updatedAt = o.getLong("updatedAt"),
        partyId = o.stringOrNull("partyId"), customerName = o.stringOrNull("customerName"),
        subtotalPaise = o.getLong("subtotalPaise"), discountPaise = o.getLong("discountPaise"),
        roundOffPaise = o.getLong("roundOffPaise"), totalPaise = o.getLong("totalPaise"), paidPaise = o.getLong("paidPaise"),
        paidMode = o.stringOrNull("paidMode")?.let { PaymentMode.valueOf(it) },
        creditPaise = o.getLong("creditPaise"), creditBook = o.stringOrNull("creditBook")?.let { RegisterBook.valueOf(it) },
        status = BillStatus.valueOf(o.getString("status")), imagePath = o.stringOrNull("imagePath"),
        editedAt = o.longOrNull("editedAt")
    )

    private fun billLine(o: JSONObject) = BillLineEntity(
        id = o.getString("id"), billId = o.getString("billId"), lineNo = o.getInt("lineNo"),
        itemId = o.stringOrNull("itemId"), itemName = o.getString("itemName"),
        pricingUnit = PricingUnit.valueOf(o.getString("pricingUnit")), packLabel = o.stringOrNull("packLabel"),
        quantityMilli = o.getLong("quantityMilli"), ratePaise = o.getLong("ratePaise"), amountPaise = o.getLong("amountPaise")
    )

    private fun audit(o: JSONObject) = AuditLogEntity(
        id = o.getLong("id"), entityType = o.getString("entityType"), entityId = o.getString("entityId"),
        action = o.getString("action"), beforeValue = o.stringOrNull("beforeValue"),
        afterValue = o.stringOrNull("afterValue"), changedAt = o.getLong("changedAt")
    )
}
