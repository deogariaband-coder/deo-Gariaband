package com.example.data.firebase

import android.util.Log
import com.example.data.model.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class VocationalRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth
) {
    private fun requireUid(): String =
        auth.currentUser?.uid ?: throw IllegalStateException("User must be signed in with Google.")

    private fun scopedQuery(collection: String, claims: SessionTokenClaims): Query {
        val base = db.collection(collection)
        return when (claims.role) {
            UserRole.DISTRICT_ADMIN -> base
            UserRole.PRINCIPAL -> base.whereEqualTo("udiseCode", claims.udiseCode ?: "")
            UserRole.VT -> base
                .whereEqualTo("udiseCode", claims.udiseCode ?: "")
                .whereEqualTo("tradeId", claims.tradeId ?: "")
        }
    }

    private inline fun <reified T> observeScoped(
        collection: String,
        claims: SessionTokenClaims
    ): Flow<List<T>> =
        scopedQuery(collection, claims)
            .snapshots()
            .map { snap -> snap.toObjects(T::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            .catch { error ->
                val fsError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == claims.userId) {
                    handleFirestoreError(fsError ?: error, OperationType.LIST, collection)
                }
                throw error
            }

    fun observeUserProfile(uid: String): Flow<UserProfile?> =
        db.collection("users").document(uid)
            .snapshots()
            .map { snap ->
                if (snap.exists()) snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                else null
            }
            .catch { error ->
                val fsError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == uid) {
                    handleFirestoreError(fsError ?: error, OperationType.GET, "users/$uid")
                }
                throw error
            }

    suspend fun getJwtSnippet(): String {
        return try {
            val token = auth.currentUser?.getIdToken(false)?.await()?.token ?: ""
            if (token.length > 28) "${token.take(16)}...${token.takeLast(10)}" else "firebase-jwt-active"
        } catch (_: Exception) {
            "firebase-jwt-active"
        }
    }

    suspend fun activateDistrictAdminProfile(mobile: String, displayName: String): Result<Unit> =
        runCatchingMutation(OperationType.CREATE, "users/${auth.currentUser?.uid ?: "anon"}") {
            val user = auth.currentUser ?: error("Not signed in")
            val payload = mapOf(
                "uid" to user.uid,
                "email" to (user.email ?: "deogariaband@gmail.com"),
                "displayName" to displayName.ifBlank { user.displayName ?: "District Coordinator" },
                "mobile" to mobile.trim(),
                "role" to UserRole.DISTRICT_ADMIN.name,
                "udiseCode" to "",
                "tradeId" to "",
                "active" to true,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("users").document(user.uid).set(payload).await()
        }

    suspend fun verifyAndBindWithUdiseMobile(udiseCode: String, mobile: String): Result<RoleBinding> =
        try {
            val user = auth.currentUser ?: error("User must sign in with Google first.")
            val cleanUdise = udiseCode.trim()
            val cleanMobile = mobile.trim()
            val bindingId = "${cleanUdise}_${cleanMobile}"
            val doc = db.collection("role_bindings").document(bindingId).get().await()
            if (!doc.exists()) {
                error("No active School/VT authorization found for UDISE $cleanUdise & Mobile $cleanMobile. Contact District Coordinator.")
            }
            val binding = doc.toObject(RoleBinding::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: error("Invalid authorization record.")
            if (!binding.active) {
                error("This posting has been deactivated or relieved.")
            }
            val payload = mapOf(
                "uid" to user.uid,
                "email" to (user.email ?: "user@school.edu.in"),
                "displayName" to (binding.assigneeName.ifBlank { user.displayName ?: "User" }),
                "mobile" to cleanMobile,
                "role" to binding.role,
                "udiseCode" to binding.udiseCode,
                "tradeId" to binding.tradeId,
                "schoolName" to binding.schoolName,
                "tradeName" to binding.tradeName,
                "bindingId" to bindingId,
                "active" to true,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            db.collection("users").document(user.uid).set(payload).await()
            Result.success(binding)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "users/${auth.currentUser?.uid}")
            Result.failure(e)
        }

    // --- SCHOOLS & TRADES ---

    fun observeSchools(claims: SessionTokenClaims): Flow<List<School>> {
        val base = db.collection("schools")
        val q = if (claims.role == UserRole.DISTRICT_ADMIN) base
        else base.whereEqualTo("udiseCode", claims.udiseCode ?: "")
        return q.snapshots()
            .map { snap -> snap.toObjects(School::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            .catch { error ->
                val fsError = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == claims.userId) handleFirestoreError(fsError ?: error, OperationType.LIST, "schools")
                throw error
            }
    }

    suspend fun createOrUpdateSchool(claims: SessionTokenClaims, school: School, isCreate: Boolean): Result<Unit> =
        runCatchingMutation(if (isCreate) OperationType.CREATE else OperationType.UPDATE, "schools/${school.udiseCode}") {
            val uid = requireUid()
            RbacPolicyGuard.requireRole(claims, setOf(UserRole.DISTRICT_ADMIN), "POST/PATCH /api/v1/schools")
            if (isCreate) {
                val payload = mapOf(
                    "udiseCode" to school.udiseCode.trim(),
                    "schoolName" to school.schoolName.trim(),
                    "blockName" to school.blockName.trim(),
                    "districtName" to school.districtName.trim(),
                    "principalName" to school.principalName.trim(),
                    "principalMobile" to school.principalMobile.trim(),
                    "trade1Id" to school.trade1Id,
                    "trade1Name" to TradeCatalog.nameFor(school.trade1Id),
                    "trade2Id" to school.trade2Id,
                    "trade2Name" to TradeCatalog.nameFor(school.trade2Id),
                    "labStatus" to school.labStatus,
                    "latitude" to school.latitude,
                    "longitude" to school.longitude,
                    "totalSanctionedSeats" to school.totalSanctionedSeats,
                    "updatedBy" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                db.collection("schools").document(school.udiseCode.trim()).set(payload).await()
                // Provision Principal UDISE+Mobile binding automatically
                val pBindingId = "${school.udiseCode.trim()}_${school.principalMobile.trim()}"
                db.collection("role_bindings").document(pBindingId).set(
                    mapOf(
                        "udiseCode" to school.udiseCode.trim(),
                        "mobile" to school.principalMobile.trim(),
                        "role" to UserRole.PRINCIPAL.name,
                        "tradeId" to "",
                        "schoolName" to school.schoolName.trim(),
                        "tradeName" to "",
                        "assigneeName" to school.principalName.trim(),
                        "active" to true,
                        "updatedBy" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                db.collection("schools").document(school.udiseCode).update(
                    mapOf(
                        "schoolName" to school.schoolName.trim(),
                        "blockName" to school.blockName.trim(),
                        "principalName" to school.principalName.trim(),
                        "principalMobile" to school.principalMobile.trim(),
                        "trade1Id" to school.trade1Id,
                        "trade1Name" to TradeCatalog.nameFor(school.trade1Id),
                        "trade2Id" to school.trade2Id,
                        "trade2Name" to TradeCatalog.nameFor(school.trade2Id),
                        "labStatus" to school.labStatus,
                        "updatedBy" to uid,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            writeAudit(claims, "/api/v1/schools", if (isCreate) "CREATE" else "UPDATE", "schools", school.udiseCode, "School ${school.schoolName} (${school.udiseCode})")
        }

    suspend fun updateSchoolLabAndGps(
        claims: SessionTokenClaims,
        udiseCode: String,
        labStatus: String,
        lat: Double,
        lng: Double
    ): Result<Unit> = runCatchingMutation(OperationType.UPDATE, "schools/$udiseCode") {
        val uid = requireUid()
        RbacPolicyGuard.requireRole(claims, setOf(UserRole.DISTRICT_ADMIN, UserRole.PRINCIPAL), "PATCH /api/v1/schools/:udise")
        val scopedUdise = RbacPolicyGuard.enforceUdiseScope(claims, udiseCode, "PATCH /api/v1/schools/:udise")
        db.collection("schools").document(scopedUdise).update(
            mapOf(
                "labStatus" to labStatus,
                "latitude" to lat,
                "longitude" to lng,
                "updatedBy" to uid,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        writeAudit(claims, "/api/v1/schools/$scopedUdise", "UPDATE_LAB", "schools", scopedUdise, "Lab=$labStatus, GPS=($lat,$lng)")
    }

    // --- VOCATIONAL TRAINERS & DAILY ATTENDANCE ---

    fun observeVts(claims: SessionTokenClaims): Flow<List<VocationalTrainer>> = observeScoped("vts", claims)
    fun observeVtAttendance(claims: SessionTokenClaims): Flow<List<VtAttendance>> = observeScoped("vt_attendance", claims)

    suspend fun onboardVt(claims: SessionTokenClaims, vt: VocationalTrainer): Result<Unit> =
        runCatchingMutation(OperationType.CREATE, "vts") {
            val uid = requireUid()
            RbacPolicyGuard.requireRole(claims, setOf(UserRole.DISTRICT_ADMIN), "POST /api/v1/vts")
            val docRef = db.collection("vts").document()
            val payload = mapOf(
                "udiseCode" to vt.udiseCode.trim(),
                "schoolName" to vt.schoolName.trim(),
                "tradeId" to vt.tradeId,
                "tradeName" to TradeCatalog.nameFor(vt.tradeId),
                "name" to vt.name.trim(),
                "mobile" to vt.mobile.trim(),
                "email" to vt.email.trim().ifBlank { null },
                "vtpCompany" to vt.vtpCompany.trim(),
                "qualification" to vt.qualification.trim(),
                "joiningDate" to vt.joiningDate.trim(),
                "monthlySalary" to vt.monthlySalary,
                "payrollStatus" to vt.payrollStatus,
                "lastPaidMonth" to vt.lastPaidMonth.trim().ifBlank { null },
                "inductionStatus" to vt.inductionStatus,
                "performanceScore" to vt.performanceScore,
                "status" to "ACTIVE",
                "updatedBy" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            val vtBindingId = "${vt.udiseCode.trim()}_${vt.mobile.trim()}"
            db.collection("role_bindings").document(vtBindingId).set(
                mapOf(
                    "udiseCode" to vt.udiseCode.trim(),
                    "mobile" to vt.mobile.trim(),
                    "role" to UserRole.VT.name,
                    "tradeId" to vt.tradeId,
                    "schoolName" to vt.schoolName.trim(),
                    "tradeName" to TradeCatalog.nameFor(vt.tradeId),
                    "assigneeName" to vt.name.trim(),
                    "active" to true,
                    "updatedBy" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            writeAudit(claims, "/api/v1/vts", "ONBOARD", "vts", docRef.id, "Onboarded VT ${vt.name} (${vt.tradeId})")
        }

    suspend fun updateVtQualificationOrInduction(
        claims: SessionTokenClaims,
        vt: VocationalTrainer,
        qualification: String,
        inductionStatus: String,
        certRef: String
    ): Result<Unit> = runCatchingMutation(OperationType.UPDATE, "vts/${vt.id}") {
        val uid = requireUid()
        RbacPolicyGuard.requireRole(claims, setOf(UserRole.DISTRICT_ADMIN, UserRole.VT), "PATCH /api/v1/vts/:vt_id")
        RbacPolicyGuard.enforceTradeScope(claims, vt.udiseCode, vt.tradeId, "PATCH /api/v1/vts/:vt_id")
        val payload = mapOf(
            "qualification" to qualification.trim(),
            "inductionStatus" to inductionStatus,
            "inductionCertUrl" to certRef.trim().ifBlank { null },
            "updatedBy" to uid,
            "updatedAt" to FieldValue.serverTimestamp()
        ).filterValues { it != null }
        db.collection("vts").document(vt.id).update(payload).await()
        writeAudit(claims, "/api/v1/vts/${vt.id}", "UPDATE_INDUCTION", "vts", vt.id, "Induction=$inductionStatus")
    }

    suspend fun updateVtPayrollOrPerformance(
        claims: SessionTokenClaims,
        vtId: String,
        payrollStatus: String,
        lastPaidMonth: String,
        performanceScore: Long
    ): Result<Unit> = runCatchingMutation(OperationType.UPDATE, "vts/$vtId") {
        val uid = requireUid()
        RbacPolicyGuard.requireRole(claims, setOf(UserRole.DISTRICT_ADMIN), "PATCH /api/v1/vts/:vt_id")
        db.collection("vts").document(vtId).update(
            mapOf(
                "payrollStatus" to payrollStatus,
                "lastPaidMonth" to lastPaidMonth,
                "performanceScore" to performanceScore.coerceIn(0L, 100L),
                "updatedBy" to uid,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        writeAudit(claims, "/api/v1/vts/$vtId", "UPDATE_PAYROLL", "vts", vtId, "Payroll=$payrollStatus, Score=$performanceScore")
    }

    suspend fun relieveVt(claims: SessionTokenClaims, vt: VocationalTrainer, reason: String, relievingDate: String): Result<Unit> =
        runCatchingMutation(OperationType.UPDATE, "vts/${vt.id}") {
            val uid = requireUid()
            RbacPolicyGuard.requireRole(claims, setOf(UserRole.DISTRICT_ADMIN), "POST /api/v1/vts/:vt_id/relieve")
            db.collection("vts").document(vt.id).update(
                mapOf(
                    "status" to "RELIEVED",
                    "relievingDate" to relievingDate,
                    "relievingReason" to reason.trim(),
                    "updatedBy" to uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            val bindingId = "${vt.udiseCode}_${vt.mobile}"
            runCatching {
                db.collection("role_bindings").document(bindingId).update(
                    mapOf("active" to false, "updatedBy" to uid, "updatedAt" to FieldValue.serverTimestamp())
                ).await()
            }
            writeAudit(claims, "/api/v1/vts/${vt.id}/relieve", "RELIEVE", "vts", vt.id, "Relieved ${vt.name}: $reason")
        }

    suspend fun checkInVtAttendance(
        claims: SessionTokenClaims,
        vt: VocationalTrainer?,
        dateKey: String,
        monthKey: String,
        status: String,
        checkInTime: String,
        lat: Double,
        lng: Double,
        selfieRef: String
    ): Result<Unit> = runCatchingMutation(OperationType.CREATE, "vt_attendance") {
        val uid = requireUid()
        RbacPolicyGuard.requireRole(claims, setOf(UserRole.VT), "POST /api/v1/attendance/check-in")
        val udise = claims.udiseCode ?: error("Missing UDISE")
        val trade = claims.tradeId ?: error("Missing Trade")
        val docRef = db.collection("vt_attendance").document()
        val payload = mapOf(
            "udiseCode" to udise,
            "tradeId" to trade,
            "vtId" to (vt?.id ?: uid),
            "vtName" to (vt?.name ?: claims.displayName),
            "dateKey" to dateKey,
            "monthKey" to monthKey,
            "status" to status,
            "checkInTime" to checkInTime,
            "latitude" to lat,
            "longitude" to lng,
            "selfieRef" to selfieRef.ifBlank { "selfie_verified_camera" },
            "verificationStatus" to "PENDING",
            "updatedBy" to uid,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        docRef.set(payload).await()
        writeAudit(claims, "/api/v1/attendance/check-in", "CHECK_IN", "vt_attendance", docRef.id, "VT check-in $dateKey ($status)")
    }

    suspend fun checkOutVtAttendance(claims: SessionTokenClaims, record: VtAttendance, checkOutTime: String): Result<Unit> =
        runCatchingMutation(OperationType.UPDATE, "vt_attendance/${record.id}") {
            val uid = requireUid()
            RbacPolicyGuard.requireRole(claims, setOf(UserRole.VT), "POST /api/v1/attendance/check-out")
            RbacPolicyGuard.enforceTradeScope(claims, record.udiseCode, record.tradeId, "POST /api/v1/attendance/check-out")
            db.collection("vt_attendance").document(record.id).update(
                mapOf(
                    "checkOutTime" to checkOutTime,
                    "updatedBy" to uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }

    suspend fun verifyVtAttendance(
        claims: SessionTokenClaims,
        record: VtAttendance,
        verificationStatus: String,
        remarks: String
    ): Result<Unit> = runCatchingMutation(OperationType.UPDATE, "vt_attendance/${record.id}") {
        val uid = requireUid()
        RbacPolicyGuard.requireRole(claims, setOf(UserRole.PRINCIPAL, UserRole.DISTRICT_ADMIN), "PATCH /api/v1/attendance/:id/verify")
        RbacPolicyGuard.enforceUdiseScope(claims, record.udiseCode, "PATCH /api/v1/attendance/:id/verify")
        val payload = mapOf(
            "verificationStatus" to verificationStatus,
            "remarks" to remarks.trim().ifBlank { null },
            "updatedBy" to uid,
            "updatedAt" to FieldValue.serverTimestamp()
        ).filterValues { it != null }
        db.collection("vt_attendance").document(record.id).update(payload).await()
        writeAudit(claims, "/api/v1/attendance/${record.id}/verify", "VERIFY_ATTENDANCE", "vt_attendance", record.id, "${record.vtName} -> $verificationStatus")
    }

    // --- STUDENTS, ATTENDANCE ROLL-CALL, ASSESSMENTS & PLACEMENTS ---

    fun observeStudents(claims: SessionTokenClaims): Flow<List<Student>> = observeScoped("students", claims)
    fun observeStudentAttendance(claims: SessionTokenClaims): Flow<List<StudentAttendanceLog>> = observeScoped("student_attendance", claims)
    fun observeAssessments(claims: SessionTokenClaims): Flow<List<Assessment>> = observeScoped("assessments", claims)
    fun observePlacements(claims: SessionTokenClaims): Flow<List<Placement>> = observeScoped("placements", claims)

    suspend fun enrollStudent(claims: SessionTokenClaims, student: Student): Result<Unit> =
        runCatchingMutation(OperationType.CREATE, "students") {
            val uid = requireUid()
            RbacPolicyGuard.requireRole(claims, setOf(UserRole.VT, UserRole.DISTRICT_ADMIN), "POST /api/v1/students")
            val (udise, trade) = RbacPolicyGuard.enforceTradeScope(claims, student.udiseCode, student.tradeId, "POST /api/v1/students")
            val docRef = db.collection("students").document()
            val payload = mapOf(
                "udiseCode" to udise,
                "schoolName" to student.schoolName.trim(),
                "tradeId" to trade,
                "tradeName" to TradeCatalog.nameFor(trade),
                "rollNumber" to student.rollNumber.trim(),
                "name" to student.name.trim(),
                "fatherName" to student.fatherName.trim(),
                "gender" to student.gender,
                "category" to student.category,
                "studentClass" to student.studentClass,
                "academicYear" to student.academicYear,
                "mobile" to student.mobile.trim().ifBlank { null },
                "status" to "ENROLLED",
                "daysPresent" to student.daysPresent,
                "totalWorkingDays" to student.totalWorkingDays,
                "updatedBy" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            writeAudit(claims, "/api/v1/students", "ENROLL", "students", docRef.id, "Enrolled ${student.name} (Class ${student.studentClass}, $trade)")
        }

    suspend fun updateStudentStatus(claims: SessionTokenClaims, student: Student, status: String): Result<Unit> =
        runCatchingMutation(OperationType.UPDATE, "students/${student.id}") {
            val uid = requireUid()
            RbacPolicyGuard.requireRole(claims, setOf(UserRole.VT, UserRole.DISTRICT_ADMIN), "PATCH /api/v1/students/:id")
            RbacPolicyGuard.enforceTradeScope(claims, student.udiseCode, student.tradeId, "PATCH /api/v1/students/:id")
            db.collection("students").document(student.id).update(
                mapOf("status" to status, "updatedBy" to uid, "updatedAt" to FieldValue.serverTimestamp())
            ).await()
        }

    suspend fun markDailyStudentAttendance(
        claims: SessionTokenClaims,
        udiseCode: String,
        tradeId: String,
        studentClass: String,
        dateKey: String,
        allClassStudents: List<Student>,
        presentIds: Set<String>
    ): Result<Unit> = runCatchingMutation(OperationType.CREATE, "student_attendance") {
        val uid = requireUid()
        RbacPolicyGuard.requireRole(claims, setOf(UserRole.VT, UserRole.DISTRICT_ADMIN), "POST /api/v1/student-attendance")
        val (udise, trade) = RbacPolicyGuard.enforceTradeScope(claims, udiseCode, tradeId, "POST /api/v1/student-attendance")
        val logId = "${udise}_${trade}_c${studentClass}_${dateKey.replace("-", "")}"
        val batch = db.batch()
        val logRef = db.collection("student_attendance").document(logId)
        batch.set(
            logRef,
            mapOf(
                "udiseCode" to udise,
                "tradeId" to trade,
                "studentClass" to studentClass,
                "dateKey" to dateKey,
                "presentCount" to presentIds.size.toLong(),
                "totalCount" to allClassStudents.size.toLong(),
                "presentStudentIds" to presentIds.toList().take(200),
                "markedByUid" to uid,
                "markedByName" to claims.displayName,
                "updatedBy" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        )
        allClassStudents.forEach { st ->
            val stRef = db.collection("students").document(st.id)
            val incPresent = if (st.id in presentIds) 1L else 0L
            batch.update(
                stRef,
                mapOf(
                    "daysPresent" to FieldValue.increment(incPresent),
                    "totalWorkingDays" to FieldValue.increment(1L),
                    "updatedBy" to uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
        }
        batch.commit().await()
        writeAudit(claims, "/api/v1/student-attendance", "MARK_ROLL", "student_attendance", logId, "Class $studentClass ($trade): ${presentIds.size}/${allClassStudents.size} present")
    }

    suspend fun submitAssessment(claims: SessionTokenClaims, assessment: Assessment): Result<Unit> =
        runCatchingMutation(OperationType.CREATE, "assessments") {
            val uid = requireUid()
            RbacPolicyGuard.requireRole(claims, setOf(UserRole.VT, UserRole.DISTRICT_ADMIN), "POST /api/v1/assessments")
            val (udise, trade) = RbacPolicyGuard.enforceTradeScope(claims, assessment.udiseCode, assessment.tradeId, "POST /api/v1/assessments")
            val docRef = db.collection("assessments").document()
            val payload = mapOf(
                "udiseCode" to udise,
                "tradeId" to trade,
                "studentId" to assessment.studentId,
                "studentName" to assessment.studentName,
                "studentClass" to assessment.studentClass,
                "sscName" to assessment.sscName.ifBlank { TradeCatalog.sscFor(trade) },
                "academicYear" to assessment.academicYear,
                "theoryMarks" to assessment.theoryMarks.coerceIn(0L, 100L),
                "practicalMarks" to assessment.practicalMarks.coerceIn(0L, 100L),
                "totalMarks" to (assessment.theoryMarks + assessment.practicalMarks).coerceIn(0L, 200L),
                "grade" to assessment.grade,
                "resultStatus" to assessment.resultStatus,
                "certificateNo" to assessment.certificateNo.trim().ifBlank { null },
                "updatedBy" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            writeAudit(claims, "/api/v1/assessments", "SUBMIT_MARKS", "assessments", docRef.id, "${assessment.studentName}: ${assessment.theoryMarks}+${assessment.practicalMarks} (${assessment.resultStatus})")
        }

    suspend fun recordPlacement(claims: SessionTokenClaims, placement: Placement): Result<Unit> =
        runCatchingMutation(OperationType.CREATE, "placements") {
            val uid = requireUid()
            RbacPolicyGuard.requireRole(claims, setOf(UserRole.VT, UserRole.DISTRICT_ADMIN), "POST /api/v1/placements")
            val (udise, trade) = RbacPolicyGuard.enforceTradeScope(claims, placement.udiseCode, placement.tradeId, "POST /api/v1/placements")
            val docRef = db.collection("placements").document()
            val payload = mapOf(
                "udiseCode" to udise,
                "tradeId" to trade,
                "studentId" to placement.studentId,
                "studentName" to placement.studentName,
                "outcomeType" to placement.outcomeType,
                "employerOrInstitute" to placement.employerOrInstitute.trim(),
                "monthlySalary" to placement.monthlySalary,
                "offerLetterRef" to placement.offerLetterRef.trim().ifBlank { null },
                "updatedBy" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            writeAudit(claims, "/api/v1/placements", "RECORD_PLACEMENT", "placements", docRef.id, "${placement.studentName} -> ${placement.outcomeType}")
        }

    internal suspend fun writeAudit(
        claims: SessionTokenClaims,
        endpoint: String,
        action: String,
        targetCollection: String,
        targetId: String,
        summary: String
    ) {
        runCatching {
            val uid = auth.currentUser?.uid ?: return
            db.collection("audit_logs").document().set(
                mapOf(
                    "actorUid" to uid,
                    "actorRole" to claims.role.name,
                    "udiseCode" to (claims.udiseCode ?: ""),
                    "tradeId" to (claims.tradeId ?: ""),
                    "endpoint" to endpoint,
                    "action" to action,
                    "targetCollection" to targetCollection,
                    "targetId" to targetId,
                    "summary" to summary.take(290),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }.onFailure { Log.w("AuditLog", "Audit log write skipped: ${it.message}") }
    }

    internal suspend inline fun runCatchingMutation(
        op: OperationType,
        path: String,
        block: suspend () -> Unit
    ): Result<Unit> =
        try {
            block()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, op, path)
            Result.failure(e)
        }
}
