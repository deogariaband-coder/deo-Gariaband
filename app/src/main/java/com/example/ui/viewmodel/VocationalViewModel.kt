package com.example.ui.viewmodel

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.firebase.VocationalOpsRepository
import com.example.data.firebase.VocationalRepository
import com.example.data.model.*
import com.example.export.ExportedFileResult
import com.example.export.MisReportPayload
import com.example.export.ReportExporter
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

class SessionGateViewModel(
    private val repo: VocationalRepository,
    private val currentUserId: String
) : ViewModel() {

    val userProfileState: StateFlow<UiState<UserProfile?>> = repo.observeUserProfile(currentUserId)
        .map<UserProfile?, UiState<UserProfile?>> { UiState.Success(it) }
        .catch { error ->
            val fsError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsError == null && error is CancellationException) throw error
            val root = fsError ?: error
            Log.w("SessionGateVM", "Error observing user profile", root)
            emit(UiState.Error(root.message ?: "Failed to load user profile"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    private val _jwtSnippet = MutableStateFlow("verifying-jwt...")
    val jwtSnippet: StateFlow<String> = _jwtSnippet.asStateFlow()

    init {
        viewModelScope.launch {
            _jwtSnippet.value = repo.getJwtSnippet()
        }
    }

    fun activateDistrictAdmin(mobile: String, displayName: String, onDone: (Result<Unit>) -> Unit) {
        viewModelScope.launch {
            onDone(repo.activateDistrictAdminProfile(mobile, displayName))
        }
    }

    fun verifyUdiseAndMobile(udiseCode: String, mobile: String, onDone: (Result<String>) -> Unit) {
        viewModelScope.launch {
            val res = repo.verifyAndBindWithUdiseMobile(udiseCode, mobile)
            onDone(res.map { "${it.role} bound to ${it.schoolName}" })
        }
    }
}

class VocationalViewModel(
    private val repo: VocationalRepository,
    private val opsRepo: VocationalOpsRepository,
    val claims: SessionTokenClaims
) : ViewModel() {

    private fun <T> Flow<T>.toUiState(label: String): StateFlow<UiState<T>> =
        this.map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val fsError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                val root = fsError ?: error
                Log.w("VocationalVM", "Error observing $label", root)
                emit(UiState.Error(root.message ?: "Failed to observe $label"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = UiState.Loading
            )

    val schoolsState = repo.observeSchools(claims).toUiState("schools")
    val vtsState = repo.observeVts(claims).toUiState("vts")
    val vtAttendanceState = repo.observeVtAttendance(claims).toUiState("vt_attendance")
    val studentsState = repo.observeStudents(claims).toUiState("students")
    val studentAttendanceState = repo.observeStudentAttendance(claims).toUiState("student_attendance")
    val assessmentsState = repo.observeAssessments(claims).toUiState("assessments")
    val placementsState = repo.observePlacements(claims).toUiState("placements")
    val activitiesState = opsRepo.observeActivities(claims).toUiState("activities")
    val equipmentState = opsRepo.observeEquipment(claims).toUiState("equipment")
    val maintenanceState = opsRepo.observeMaintenanceLogs(claims).toUiState("maintenance_logs")
    val grantsState = opsRepo.observeGrants(claims).toUiState("grants")
    val expensesState = opsRepo.observeExpenses(claims).toUiState("expenses")
    val circularsState = opsRepo.observeCirculars(claims).toUiState("circulars")
    val circularResponsesState = opsRepo.observeCircularResponses(claims).toUiState("circular_responses")
    val ticketsState = opsRepo.observeTickets(claims).toUiState("tickets")
    val auditLogsState = opsRepo.observeAuditLogs(claims).toUiState("audit_logs")

    private val _selectedTicketId = MutableStateFlow<String?>(null)
    val ticketMessagesState: StateFlow<UiState<List<TicketMessage>>> = _selectedTicketId
        .flatMapLatest { ticketId ->
            if (ticketId == null) flowOf(emptyList())
            else opsRepo.observeTicketMessages(claims, ticketId)
        }
        .toUiState("ticket_messages")

    private val _actionMessage = MutableStateFlow<String?>(null)
    val actionMessage: StateFlow<String?> = _actionMessage.asStateFlow()

    private val _isActionBusy = MutableStateFlow(false)
    val isActionBusy: StateFlow<Boolean> = _isActionBusy.asStateFlow()

    fun clearMessage() {
        _actionMessage.value = null
    }

    fun selectTicketForMessages(ticketId: String?) {
        _selectedTicketId.value = ticketId
    }

    private fun launchMutation(successMsg: String, block: suspend () -> Result<Unit>) {
        viewModelScope.launch {
            _isActionBusy.value = true
            val result = block()
            _isActionBusy.value = false
            result.onSuccess { _actionMessage.value = successMsg }
                .onFailure { _actionMessage.value = "Error: ${it.localizedMessage ?: "Operation rejected"}" }
        }
    }

    fun saveSchool(school: School, isCreate: Boolean) =
        launchMutation(if (isCreate) "School ${school.schoolName} registered & Principal binding created." else "School updated.") {
            repo.createOrUpdateSchool(claims, school, isCreate)
        }

    fun updateSchoolLab(udiseCode: String, labStatus: String, lat: Double, lng: Double) =
        launchMutation("Lab status updated to $labStatus.") {
            repo.updateSchoolLabAndGps(claims, udiseCode, labStatus, lat, lng)
        }

    fun onboardVt(vt: VocationalTrainer) =
        launchMutation("VT ${vt.name} onboarded & UDISE+Mobile login authorized.") {
            repo.onboardVt(claims, vt)
        }

    fun updateVtInduction(vt: VocationalTrainer, qualification: String, inductionStatus: String, certRef: String) =
        launchMutation("VT qualification & induction updated.") {
            repo.updateVtQualificationOrInduction(claims, vt, qualification, inductionStatus, certRef)
        }

    fun updateVtPayroll(vtId: String, payrollStatus: String, month: String, performanceScore: Long) =
        launchMutation("VT payroll & performance updated.") {
            repo.updateVtPayrollOrPerformance(claims, vtId, payrollStatus, month, performanceScore)
        }

    fun relieveVt(vt: VocationalTrainer, reason: String, relievingDate: String) =
        launchMutation("${vt.name} relieved and posting revoked.") {
            repo.relieveVt(claims, vt, reason, relievingDate)
        }

    fun checkInVt(
        vt: VocationalTrainer?,
        dateKey: String,
        monthKey: String,
        status: String,
        time: String,
        lat: Double,
        lng: Double,
        selfieRef: String
    ) = launchMutation("Daily VT check-in logged ($status).") {
        repo.checkInVtAttendance(claims, vt, dateKey, monthKey, status, time, lat, lng, selfieRef)
    }

    fun checkOutVt(record: VtAttendance, time: String) =
        launchMutation("Departure logged at $time.") {
            repo.checkOutVtAttendance(claims, record, time)
        }

    fun verifyVtAttendance(record: VtAttendance, status: String, remarks: String) =
        launchMutation("Attendance marked $status.") {
            repo.verifyVtAttendance(claims, record, status, remarks)
        }

    fun enrollStudent(student: Student) =
        launchMutation("Student ${student.name} enrolled in ${student.tradeId}.") {
            repo.enrollStudent(claims, student)
        }

    fun updateStudentStatus(student: Student, status: String) =
        launchMutation("${student.name} status set to $status.") {
            repo.updateStudentStatus(claims, student, status)
        }

    fun markStudentRoll(
        udiseCode: String,
        tradeId: String,
        studentClass: String,
        dateKey: String,
        allClassStudents: List<Student>,
        presentIds: Set<String>
    ) = launchMutation("Class $studentClass roll saved (${presentIds.size}/${allClassStudents.size} present).") {
        repo.markDailyStudentAttendance(claims, udiseCode, tradeId, studentClass, dateKey, allClassStudents, presentIds)
    }

    fun submitAssessment(assessment: Assessment) =
        launchMutation("Assessment saved for ${assessment.studentName}.") {
            repo.submitAssessment(claims, assessment)
        }

    fun recordPlacement(placement: Placement) =
        launchMutation("Placement recorded for ${placement.studentName}.") {
            repo.recordPlacement(claims, placement)
        }

    fun logActivity(activity: TradeActivity) =
        launchMutation("Activity logged and submitted for Principal approval.") {
            opsRepo.logTradeActivity(claims, activity)
        }

    fun updateActivityStatus(activity: TradeActivity, status: String, remarks: String) =
        launchMutation("Activity marked $status.") {
            opsRepo.updateActivityStatus(claims, activity, status, remarks)
        }

    fun saveEquipment(item: EquipmentItem, isCreate: Boolean) =
        launchMutation(if (isCreate) "Equipment ${item.itemName} added." else "Equipment updated.") {
            opsRepo.addOrUpdateEquipment(claims, item, isCreate)
        }

    fun logMaintenance(log: MaintenanceLog) =
        launchMutation("Maintenance log submitted.") {
            opsRepo.logMaintenance(claims, log)
        }

    fun resolveMaintenance(log: MaintenanceLog, actionTaken: String, cost: Long, status: String) =
        launchMutation("Maintenance marked $status.") {
            opsRepo.resolveMaintenance(claims, log, actionTaken, cost, status)
        }

    fun allocateGrant(grant: GrantAllocation) =
        launchMutation("Grant Rs.${grant.sanctionedAmount} sanctioned for ${grant.schoolName}.") {
            opsRepo.allocateGrant(claims, grant)
        }

    fun submitExpense(bill: ExpenseBill) =
        launchMutation("Voucher ${bill.invoiceNumber} submitted.") {
            opsRepo.submitExpenseBill(claims, bill)
        }

    fun verifyExpense(bill: ExpenseBill, targetStatus: String, remarks: String) =
        launchMutation("Bill ${bill.invoiceNumber} -> $targetStatus.") {
            opsRepo.verifyExpenseBill(claims, bill, targetStatus, remarks)
        }

    fun publishCircular(circular: Circular) =
        launchMutation("Circular published to ${circular.targetUdise}.") {
            opsRepo.publishCircular(claims, circular)
        }

    fun respondCircular(circular: Circular, text: String, attachmentRef: String) =
        launchMutation("Response submitted for circular.") {
            opsRepo.respondToCircular(claims, circular, text, attachmentRef)
        }

    fun raiseTicket(ticket: SchoolTicket) =
        launchMutation("Ticket raised: ${ticket.subject}") {
            opsRepo.raiseTicket(claims, ticket)
        }

    fun replyTicket(ticket: SchoolTicket, message: String, newStatus: String? = null) =
        launchMutation("Ticket updated.") {
            opsRepo.postTicketMessageAndStatus(claims, ticket, message, newStatus)
        }

    fun seedSampleDistrictData() =
        launchMutation("District sample dataset provisioned across 3 schools & 6 trades.") {
            opsRepo.seedDistrictSampleData(claims)
        }

    fun exportReport(context: Context, format: String, onReady: (ExportedFileResult) -> Unit) {
        viewModelScope.launch {
            _isActionBusy.value = true
            try {
                val payload = MisReportPayload(
                    title = "Vocational Education MIS Comprehensive Report",
                    generatedBy = claims.displayName,
                    roleLabel = claims.role.label,
                    scopeLabel = when (claims.role) {
                        UserRole.DISTRICT_ADMIN -> "District-Wide (All UDISE & Trades)"
                        UserRole.PRINCIPAL -> "School UDISE ${claims.udiseCode} (All Trades)"
                        UserRole.VT -> "School ${claims.udiseCode} • Trade ${claims.tradeId}"
                    },
                    schools = (schoolsState.value as? UiState.Success)?.data.orEmpty(),
                    vts = (vtsState.value as? UiState.Success)?.data.orEmpty(),
                    vtAttendance = (vtAttendanceState.value as? UiState.Success)?.data.orEmpty(),
                    students = (studentsState.value as? UiState.Success)?.data.orEmpty(),
                    assessments = (assessmentsState.value as? UiState.Success)?.data.orEmpty(),
                    placements = (placementsState.value as? UiState.Success)?.data.orEmpty(),
                    equipment = (equipmentState.value as? UiState.Success)?.data.orEmpty(),
                    maintenanceLogs = (maintenanceState.value as? UiState.Success)?.data.orEmpty(),
                    grants = (grantsState.value as? UiState.Success)?.data.orEmpty(),
                    expenses = (expensesState.value as? UiState.Success)?.data.orEmpty()
                )
                val result = withContext(Dispatchers.IO) {
                    if (format == "PDF") ReportExporter.exportPdf(context, payload)
                    else ReportExporter.exportExcel(context, payload)
                }
                _actionMessage.value = "$format generated (${result.sizeBytes / 1024 + 1} KB): ${result.file.name}"
                onReady(result)
            } catch (e: Exception) {
                _actionMessage.value = "Export failed: ${e.localizedMessage}"
            } finally {
                _isActionBusy.value = false
            }
        }
    }
}
