package com.buildledger.core.model

import kotlinx.serialization.Serializable

/** Every enum carries a user-facing [label] in sentence case, following the design system's voice rules. */
interface Labeled { val label: String }

@Serializable
enum class ProjectStatus(override val label: String) : Labeled {
    PLANNING("Planning"), IN_PROGRESS("In progress"), ON_HOLD("On hold"), COMPLETED("Completed"), ARCHIVED("Archived")
}

@Serializable
enum class PricingMethod(override val label: String, val unitHint: String) : Labeled {
    DAILY_WAGE("Daily wage", "day"),
    HOURLY("Hourly", "hour"),
    AREA("Per sq ft", "sq ft"),
    VOLUME("Per cu ft", "cu ft"),
    QUANTITY("Per unit", "unit"),
    FIXED("Fixed contract", "lump sum"),
    MILESTONE("Milestone contract", "milestone"),
}

@Serializable
enum class WorkAccountStatus(override val label: String) : Labeled {
    ACTIVE("Active"), PAUSED("Paused"), COMPLETED("Completed"), ARCHIVED("Archived")
}

@Serializable
enum class WorkerRole(override val label: String, /** Counts as labour; everybody else is a mistri or another trade. */ val isLabour: Boolean = false) : Labeled {
    MISTRI("Mistri"), LABOUR("Labour", true), HELPER("Helper", true), CARPENTER("Carpenter"), ELECTRICIAN("Electrician"),
    PLUMBER("Plumber"), PAINTER("Painter"), TILER("Tile mistri"), WELDER("Welder"), SUPERVISOR("Supervisor"), OTHER("Other")
}

@Serializable
enum class AttendanceStatus(override val label: String, val defaultFraction: String) : Labeled {
    PRESENT("Present", "1.0"), HALF_DAY("Half-day", "0.5"), ABSENT("Absent", "0"), CUSTOM("Custom", "1.0"), HOURLY("Hourly", "0")
}

@Serializable
enum class WageBasis(override val label: String) : Labeled { DAILY("Daily"), HOURLY("Hourly") }

@Serializable
enum class ContractType(override val label: String) : Labeled {
    FIXED("Fixed price"), MILESTONE("Milestone based"), ITEM_RATE("Item rate")
}

@Serializable
enum class ContractStatus(override val label: String) : Labeled {
    DRAFT("Draft"), ACTIVE("Active"), COMPLETED("Completed"), TERMINATED("Terminated")
}

@Serializable
enum class PaymentType(override val label: String) : Labeled {
    /** Ordinary payment against a work account, contract, supplier or worker. */
    PAYMENT("Payment"),
    /** Money paid before work is done; still reduces the account balance. */
    ADVANCE("Advance"),
    /** Money returned by the payee to the owner; reduces total paid. */
    REFUND("Refund"),
    /** Cancels an earlier payment while keeping the original record (e.g. bounced cheque). */
    REVERSAL("Reversal"),
}

@Serializable
enum class PaymentMode(override val label: String) : Labeled {
    CASH("Cash"), UPI("UPI"), BANK_TRANSFER("Bank transfer"), CHEQUE("Cheque"), OTHER("Other")
}

@Serializable
enum class VerificationStatus(override val label: String) : Labeled {
    VERIFIED("Verified"), UNVERIFIED("Unverified"), DISPUTED("Disputed")
}

@Serializable
enum class AdjustmentKind(override val label: String, val reducesCost: Boolean) : Labeled {
    DISCOUNT("Discount", true), DEDUCTION("Deduction", true), PENALTY("Penalty", true),
    RETENTION("Retention holdback", false), BONUS("Bonus", false)
}

@Serializable
enum class ChargeKind(override val label: String) : Labeled {
    BASE_WORK("Base work"), ADDITIONAL_WORK("Additional work"), MATERIAL("Material"), TRANSPORT("Transport"),
    EQUIPMENT("Equipment rental"), OTHER("Other")
}

@Serializable
enum class ExpenseCategory(override val label: String, val icon: String) : Labeled {
    MATERIAL("Material", "inventory_2"), TRANSPORT("Transport", "local_shipping"), EQUIPMENT_RENTAL("Equipment rental", "construction"),
    UTILITIES("Water & electricity", "bolt"), PERMITS("Permits & fees", "description"), FOOD("Tea & food", "restaurant"),
    TOOLS("Tools", "handyman"), SITE_SECURITY("Security", "lock"), MISCELLANEOUS("Miscellaneous", "receipt_long")
}

@Serializable
enum class StockMovementType(override val label: String, val sign: Int) : Labeled {
    IN_PURCHASE("Purchase received", +1), IN_RETURN_FROM_SITE("Returned to store", +1), ADJUSTMENT_IN("Stock adjustment (+)", +1),
    OUT_CONSUMPTION("Site consumption", -1), OUT_DAMAGED("Damaged / wastage", -1), OUT_RETURN_TO_SUPPLIER("Returned to supplier", -1),
    ADJUSTMENT_OUT("Stock adjustment (−)", -1)
}

@Serializable
enum class PurchaseStatus(override val label: String) : Labeled {
    ORDERED("Ordered"), PARTIALLY_DELIVERED("Partially delivered"), DELIVERED("Delivered"), CANCELLED("Cancelled")
}

@Serializable
enum class AttachmentKind(override val label: String) : Labeled {
    PHOTO("Site photo"), BILL("Bill"), RECEIPT("Receipt"), DRAWING("Drawing"), AGREEMENT("Agreement"), DOCUMENT("Document")
}

@Serializable
enum class OwnerType { PROJECT, WORK_ACCOUNT, WORKER, CONTRACTOR, PAYMENT, EXPENSE, PURCHASE, SUPPLIER, SITE_LOG, SITE_ISSUE, CONTRACT, MEASUREMENT, ROOM }

@Serializable
enum class ReconciliationType(override val label: String) : Labeled {
    OVERPAYMENT("Possible overpayment"), DUPLICATE_PAYMENT("Possible duplicate payment"),
    ATTENDANCE_MISMATCH("Attendance mismatch"), MEASUREMENT_MISMATCH("Measurement mismatch"),
    DELIVERY_SHORTFALL("Delivery shortfall"), OTHER("Other discrepancy")
}

@Serializable
enum class ReconciliationStatus(override val label: String) : Labeled {
    OPEN("Pending verification"), VERIFIED("Verified correct"), RESOLVED("Resolved"), DISMISSED("Dismissed")
}

@Serializable
enum class IssueSeverity(override val label: String) : Labeled { LOW("Low"), MEDIUM("Medium"), HIGH("High"), CRITICAL("Critical") }

@Serializable
enum class IssueStatus(override val label: String) : Labeled { OPEN("Open"), IN_PROGRESS("In progress"), RESOLVED("Resolved") }

@Serializable
enum class ReminderRepeat(override val label: String) : Labeled {
    NONE("Does not repeat"), DAILY("Daily"), WEEKLY("Weekly"), MONTHLY("Monthly")
}

@Serializable
enum class ImportSource(override val label: String) : Labeled { OCR("Bill OCR"), TEXT("Text / WhatsApp"), CSV("CSV file") }

@Serializable
enum class ImportStatus(override val label: String) : Labeled { COMPLETED("Completed"), PARTIAL("Partially imported"), FAILED("Failed") }

@Serializable
enum class AuditAction(override val label: String) : Labeled {
    CREATE("Created"), UPDATE("Updated"), DELETE("Deleted"), ARCHIVE("Archived"), RESTORE("Restored"), VERIFY("Verified"), IMPORT("Imported")
}

@Serializable
enum class TileSurface(override val label: String) : Labeled { FLOOR("Floor"), WALL("Wall"), SKIRTING("Skirting"), STAIRCASE("Staircase") }

@Serializable
enum class ThemePreference(override val label: String) : Labeled { SYSTEM("System default"), LIGHT("Light"), DARK("Dark") }

/** Where money for the house comes from. */
@Serializable
enum class FundingKind(override val label: String) : Labeled { SAVINGS("Own savings"), LOAN("Bank loan"), FAMILY("Family or friends"), SALE("Sale of property or gold"), OTHER("Other") }

@Serializable
enum class QuotationStatus(override val label: String) : Labeled { OPEN("Open"), ACCEPTED("Accepted"), REJECTED("Declined") }

@Serializable
enum class EstimateType(override val label: String) : Labeled { MATERIAL("Material"), LABOUR("Labour"), OTHER("Other") }

@Serializable
enum class RoomItemKind(override val label: String) : Labeled { FINISH("Finish"), ELECTRICAL("Electrical point"), PLUMBING("Water point"), FITTING("Kitchen and bath"), FURNITURE("Furniture") }

@Serializable
enum class InspectionResult(override val label: String) : Labeled { OPEN("Not checked"), PASSED("Good"), FAILED("Not good"), NOT_APPLICABLE("Not needed") }
