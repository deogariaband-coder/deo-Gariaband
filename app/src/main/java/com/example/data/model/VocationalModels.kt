package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class UserRole(val label: String) {
    DISTRICT_ADMIN("District Coordinator"),
    PRINCIPAL("School Principal (Nodal)"),
    VT("Vocational Trainer");

    companion object {
        fun fromRaw(raw: String?): UserRole =
            entries.firstOrNull { it.name == raw } ?: VT
    }
}

data class TradeSpec(val id: String, val name: String, val sscName: String)

object TradeCatalog {
    val allTrades = listOf(
        TradeSpec("IT", "IT / ITes", "NASSCOM IT-ITeS SSC"),
        TradeSpec("BANKING", "Banking, Finance & Insurance", "BFSI Sector Skill Council"),
        TradeSpec("AUTOMOBILE", "Automobile", "Automotive Skills Dev. Council"),
        TradeSpec("AGRICULTURE", "Agriculture", "Agriculture Skill Council"),
        TradeSpec("TELECOM", "Telecommunication", "Telecom Sector Skill Council"),
        TradeSpec("RETAIL", "Retail", "Retailers Association SSC"),
        TradeSpec("ELECTRONICS", "Electronics & Hardware", "Electronics SSC"),
        TradeSpec("HEALTHCARE", "Healthcare", "Healthcare Sector Skill Council"),
        TradeSpec("BEAUTY", "Beauty & Wellness", "Beauty & Wellness SSC"),
        TradeSpec("TOURISM", "Tourism & Hospitality", "Tourism & Hospitality SSC")
    )

    fun nameFor(tradeId: String): String =
        allTrades.firstOrNull { it.id == tradeId }?.name ?: tradeId

    fun sscFor(tradeId: String): String =
        allTrades.firstOrNull { it.id == tradeId }?.sscName ?: "NSQF SSC"
}

/**
 * Decoded JWT / RBAC scope claims used across the 3-layer middleware guard
 * (verifyToken -> requireRole -> enforceScope) and displayed in the Security Inspector.
 */
data class SessionTokenClaims(
    val userId: String,
    val role: UserRole,
    val udiseCode: String?, // null for DISTRICT_ADMIN
    val tradeId: String?,   // non-null only for VT
    val mobile: String,
    val displayName: String,
    val schoolName: String?,
    val tradeName: String?,
    val tokenSnippet: String
)

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val uid: String = "",
    val email: String = "",
    val displayName: String = "",
    val mobile: String = "",
    val role: String = "VT",
    val udiseCode: String = "",
    val tradeId: String = "",
    val schoolName: String = "",
    val tradeName: String = "",
    val bindingId: String = "",
    val active: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun roleEnum(): UserRole = UserRole.fromRaw(role)

    fun toSessionClaims(tokenSnippet: String = ""): SessionTokenClaims {
        val parsedRole = roleEnum()
        return SessionTokenClaims(
            userId = uid,
            role = parsedRole,
            udiseCode = if (parsedRole == UserRole.DISTRICT_ADMIN) null else udiseCode.ifBlank { null },
            tradeId = if (parsedRole == UserRole.VT) tradeId.ifBlank { null } else null,
            mobile = mobile,
            displayName = displayName,
            schoolName = schoolName.ifBlank { null },
            tradeName = tradeName.ifBlank { null },
            tokenSnippet = tokenSnippet
        )
    }
}

@Keep
@IgnoreExtraProperties
data class RoleBinding(
    @DocumentId val id: String = "",
    val udiseCode: String = "",
    val mobile: String = "",
    val role: String = "VT",
    val tradeId: String = "",
    val schoolName: String = "",
    val tradeName: String = "",
    val assigneeName: String = "",
    val active: Boolean = true,
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class School(
    @DocumentId val id: String = "",
    val udiseCode: String = "",
    val schoolName: String = "",
    val blockName: String = "",
    val districtName: String = "",
    val principalName: String = "",
    val principalMobile: String = "",
    val trade1Id: String = "",
    val trade1Name: String = "",
    val trade2Id: String = "",
    val trade2Name: String = "",
    val labStatus: String = "UNDER_SETUP",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val totalSanctionedSeats: Long = 120L,
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class VocationalTrainer(
    @DocumentId val id: String = "",
    val udiseCode: String = "",
    val schoolName: String = "",
    val tradeId: String = "",
    val tradeName: String = "",
    val name: String = "",
    val mobile: String = "",
    val email: String = "",
    val vtpCompany: String = "",
    val qualification: String = "",
    val joiningDate: String = "",
    val monthlySalary: Long = 20000L,
    val payrollStatus: String = "PAID",
    val lastPaidMonth: String = "",
    val inductionStatus: String = "PENDING",
    val inductionCertUrl: String = "",
    val performanceScore: Long = 85L,
    val status: String = "ACTIVE",
    val relievingDate: String = "",
    val relievingReason: String = "",
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class VtAttendance(
    @DocumentId val id: String = "",
    val udiseCode: String = "",
    val tradeId: String = "",
    val vtId: String = "",
    val vtName: String = "",
    val dateKey: String = "",
    val monthKey: String = "",
    val status: String = "PRESENT",
    val checkInTime: String = "",
    val checkOutTime: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val selfieRef: String = "",
    val verificationStatus: String = "PENDING",
    val remarks: String = "",
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Student(
    @DocumentId val id: String = "",
    val udiseCode: String = "",
    val schoolName: String = "",
    val tradeId: String = "",
    val tradeName: String = "",
    val rollNumber: String = "",
    val name: String = "",
    val fatherName: String = "",
    val gender: String = "MALE",
    val category: String = "OBC",
    val studentClass: String = "10",
    val academicYear: String = "2026-27",
    val mobile: String = "",
    val status: String = "ENROLLED",
    val daysPresent: Long = 0L,
    val totalWorkingDays: Long = 0L,
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun attendancePercent(): Int =
        if (totalWorkingDays <= 0L) 0 else ((daysPresent * 100L) / totalWorkingDays).toInt().coerceIn(0, 100)
}

@Keep
@IgnoreExtraProperties
data class StudentAttendanceLog(
    @DocumentId val id: String = "",
    val udiseCode: String = "",
    val tradeId: String = "",
    val studentClass: String = "10",
    val dateKey: String = "",
    val presentCount: Long = 0L,
    val totalCount: Long = 0L,
    val presentStudentIds: List<String> = emptyList(),
    val markedByUid: String = "",
    val markedByName: String = "",
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Assessment(
    @DocumentId val id: String = "",
    val udiseCode: String = "",
    val tradeId: String = "",
    val studentId: String = "",
    val studentName: String = "",
    val studentClass: String = "10",
    val sscName: String = "",
    val academicYear: String = "2026-27",
    val theoryMarks: Long = 0L,
    val practicalMarks: Long = 0L,
    val totalMarks: Long = 0L,
    val grade: String = "A",
    val resultStatus: String = "PASS",
    val certificateNo: String = "",
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Placement(
    @DocumentId val id: String = "",
    val udiseCode: String = "",
    val tradeId: String = "",
    val studentId: String = "",
    val studentName: String = "",
    val outcomeType: String = "WAGE_EMPLOYED",
    val employerOrInstitute: String = "",
    val monthlySalary: Long = 0L,
    val offerLetterRef: String = "",
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class TradeActivity(
    @DocumentId val id: String = "",
    val udiseCode: String = "",
    val schoolName: String = "",
    val tradeId: String = "",
    val activityType: String = "INDUSTRY_VISIT",
    val title: String = "",
    val organizationOrSpeaker: String = "",
    val activityDate: String = "",
    val studentCount: Long = 20L,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val photoRef: String = "",
    val reportRef: String = "",
    val approvalStatus: String = "PENDING",
    val remarks: String = "",
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class EquipmentItem(
    @DocumentId val id: String = "",
    val udiseCode: String = "",
    val schoolName: String = "",
    val tradeId: String = "",
    val tradeName: String = "",
    val assetCode: String = "",
    val itemName: String = "",
    val category: String = "Lab Hardware",
    val quantity: Long = 1L,
    val workingCount: Long = 1L,
    val unitCost: Long = 0L,
    val condition: String = "GOOD",
    val purchaseYear: String = "2025",
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MaintenanceLog(
    @DocumentId val id: String = "",
    val udiseCode: String = "",
    val tradeId: String = "",
    val equipmentId: String = "",
    val itemName: String = "",
    val issueDescription: String = "",
    val actionTaken: String = "",
    val costIncurred: Long = 0L,
    val logDate: String = "",
    val status: String = "OPEN",
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class GrantAllocation(
    @DocumentId val id: String = "",
    val udiseCode: String = "",
    val schoolName: String = "",
    val financialYear: String = "2026-27",
    val head: String = "RAW_MATERIAL",
    val sanctionedAmount: Long = 0L,
    val spentAmount: Long = 0L,
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun balance(): Long = (sanctionedAmount - spentAmount).coerceAtLeast(0L)
}

@Keep
@IgnoreExtraProperties
data class ExpenseBill(
    @DocumentId val id: String = "",
    val udiseCode: String = "",
    val schoolName: String = "",
    val tradeId: String = "",
    val grantId: String = "",
    val head: String = "RAW_MATERIAL",
    val invoiceNumber: String = "",
    val vendorName: String = "",
    val amount: Long = 0L,
    val billDate: String = "",
    val attachmentRef: String = "",
    val description: String = "",
    val approvalStatus: String = "PENDING",
    val remarks: String = "",
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Circular(
    @DocumentId val id: String = "",
    val title: String = "",
    val description: String = "",
    val targetUdise: String = "ALL",
    val targetTrade: String = "ALL",
    val deadline: String = "",
    val responsePrompt: String = "",
    val status: String = "ACTIVE",
    val publishedBy: String = "",
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CircularResponse(
    @DocumentId val id: String = "",
    val circularId: String = "",
    val udiseCode: String = "",
    val schoolName: String = "",
    val tradeId: String = "",
    val respondentUid: String = "",
    val respondentRole: String = "VT",
    val responseText: String = "",
    val attachmentRef: String = "",
    val status: String = "SUBMITTED",
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SchoolTicket(
    @DocumentId val id: String = "",
    val udiseCode: String = "",
    val schoolName: String = "",
    val tradeId: String = "",
    val raisedByUid: String = "",
    val raisedByName: String = "",
    val raisedByRole: String = "VT",
    val category: String = "LAB_ISSUE",
    val subject: String = "",
    val description: String = "",
    val status: String = "OPEN",
    val latestReply: String = "",
    val messageCount: Long = 0L,
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class TicketMessage(
    @DocumentId val id: String = "",
    val ticketId: String = "",
    val udiseCode: String = "",
    val tradeId: String = "",
    val senderUid: String = "",
    val senderName: String = "",
    val senderRole: String = "VT",
    val message: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AuditLog(
    @DocumentId val id: String = "",
    val actorUid: String = "",
    val actorRole: String = "",
    val udiseCode: String = "",
    val tradeId: String = "",
    val endpoint: String = "",
    val action: String = "",
    val targetCollection: String = "",
    val targetId: String = "",
    val summary: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)
