package com.example.data.firebase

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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class VocationalOpsRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val coreRepo: VocationalRepository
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

    // --- ACTIVITIES, EQUIPMENT, MAINTENANCE, GRANTS, EXPENSES ---

    fun observeActivities(claims: SessionTokenClaims): Flow<List<TradeActivity>> = observeScoped("activities", claims)
    fun observeEquipment(claims: SessionTokenClaims): Flow<List<EquipmentItem>> = observeScoped("equipment", claims)
    fun observeMaintenanceLogs(claims: SessionTokenClaims): Flow<List<MaintenanceLog>> = observeScoped("maintenance_logs", claims)
    fun observeExpenses(claims: SessionTokenClaims): Flow<List<ExpenseBill>> = observeScoped("expenses", claims)
    fun observeCircularResponses(claims: SessionTokenClaims): Flow<List<CircularResponse>> = observeScoped("circular_responses", claims)
    fun observeTickets(claims: SessionTokenClaims): Flow<List<SchoolTicket>> = observeScoped("tickets", claims)

    fun observeGrants(claims: SessionTokenClaims): Flow<List<GrantAllocation>> {
        val q = if (claims.role == UserRole.DISTRICT_ADMIN) db.collection("grants")
        else db.collection("grants").whereEqualTo("udiseCode", claims.udiseCode ?: "")
        return q.snapshots()
            .map { snap -> snap.toObjects(GrantAllocation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            .catch { error ->
                val fsError = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == claims.userId) handleFirestoreError(fsError ?: error, OperationType.LIST, "grants")
                throw error
            }
    }

    fun observeCirculars(claims: SessionTokenClaims): Flow<List<Circular>> {
        val q = if (claims.role == UserRole.DISTRICT_ADMIN) db.collection("circulars")
        else db.collection("circulars").whereIn("targetUdise", listOf("ALL", claims.udiseCode ?: ""))
        return q.snapshots()
            .map { snap ->
                val list = snap.toObjects(Circular::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                if (claims.role == UserRole.VT) {
                    list.filter { it.targetTrade == "ALL" || it.targetTrade == claims.tradeId }
                } else list
            }
            .catch { error ->
                val fsError = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == claims.userId) handleFirestoreError(fsError ?: error, OperationType.LIST, "circulars")
                throw error
            }
    }

    fun observeTicketMessages(claims: SessionTokenClaims, ticketId: String): Flow<List<TicketMessage>> {
        val base = db.collection("tickets").document(ticketId).collection("messages")
        val q = when (claims.role) {
            UserRole.DISTRICT_ADMIN -> base
            UserRole.PRINCIPAL -> base.whereEqualTo("udiseCode", claims.udiseCode ?: "")
            UserRole.VT -> base.whereEqualTo("udiseCode", claims.udiseCode ?: "").whereEqualTo("tradeId", claims.tradeId ?: "")
        }
        return q.snapshots()
            .map { snap -> snap.toObjects(TicketMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            .catch { error ->
                val fsError = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == claims.userId) handleFirestoreError(fsError ?: error, OperationType.LIST, "tickets/$ticketId/messages")
                throw error
            }
    }

    fun observeAuditLogs(claims: SessionTokenClaims): Flow<List<AuditLog>> {
        val q = when (claims.role) {
            UserRole.DISTRICT_ADMIN -> db.collection("audit_logs")
            UserRole.PRINCIPAL -> db.collection("audit_logs").whereEqualTo("udiseCode", claims.udiseCode ?: "")
            UserRole.VT -> return flowOf(emptyList())
        }
        return q.snapshots()
            .map { snap -> snap.toObjects(AuditLog::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            .catch { error ->
                val fsError = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == claims.userId) handleFirestoreError(fsError ?: error, OperationType.LIST, "audit_logs")
                throw error
            }
    }

    // --- MUTATIONS ---

    suspend fun logTradeActivity(claims: SessionTokenClaims, activity: TradeActivity): Result<Unit> =
        coreRepo.runCatchingMutation(OperationType.CREATE, "activities") {
            val uid = requireUid()
            RbacPolicyGuard.requireRole(claims, setOf(UserRole.VT, UserRole.DISTRICT_ADMIN), "POST /api/v1/activities")
            val (udise, trade) = RbacPolicyGuard.enforceTradeScope(claims, activity.udiseCode, activity.tradeId, "POST /api/v1/activities")
            val docRef = db.collection("activities").document()
            val payload = mapOf(
                "udiseCode" to udise,
                "schoolName" to activity.schoolName.trim(),
                "tradeId" to trade,
                "activityType" to activity.activityType,
                "title" to activity.title.trim(),
                "organizationOrSpeaker" to activity.organizationOrSpeaker.trim(),
                "activityDate" to activity.activityDate.trim(),
                "studentCount" to activity.studentCount.coerceAtLeast(1L),
                "latitude" to activity.latitude,
                "longitude" to activity.longitude,
                "photoRef" to activity.photoRef.trim().ifBlank { null },
                "reportRef" to activity.reportRef.trim().ifBlank { null },
                "approvalStatus" to "PENDING",
                "updatedBy" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            coreRepo.writeAudit(claims, "/api/v1/activities", "LOG_ACTIVITY", "activities", docRef.id, "${activity.activityType}: ${activity.title}")
        }

    suspend fun updateActivityStatus(
        claims: SessionTokenClaims,
        activity: TradeActivity,
        newStatus: String,
        remarks: String
    ): Result<Unit> = coreRepo.runCatchingMutation(OperationType.UPDATE, "activities/${activity.id}") {
        val uid = requireUid()
        RbacPolicyGuard.requireRole(claims, setOf(UserRole.PRINCIPAL, UserRole.DISTRICT_ADMIN), "PATCH /api/v1/activities/:id/status")
        RbacPolicyGuard.enforceUdiseScope(claims, activity.udiseCode, "PATCH /api/v1/activities/:id/status")
        val payload = mapOf(
            "approvalStatus" to newStatus,
            "remarks" to remarks.trim().ifBlank { null },
            "updatedBy" to uid,
            "updatedAt" to FieldValue.serverTimestamp()
        ).filterValues { it != null }
        db.collection("activities").document(activity.id).update(payload).await()
        coreRepo.writeAudit(claims, "/api/v1/activities/${activity.id}/status", "VERIFY_ACTIVITY", "activities", activity.id, "${activity.title} -> $newStatus")
    }

    suspend fun addOrUpdateEquipment(claims: SessionTokenClaims, item: EquipmentItem, isCreate: Boolean): Result<Unit> =
        coreRepo.runCatchingMutation(if (isCreate) OperationType.CREATE else OperationType.UPDATE, "equipment") {
            val uid = requireUid()
            val (udise, trade) = RbacPolicyGuard.enforceTradeScope(claims, item.udiseCode, item.tradeId, "POST /api/v1/equipment")
            if (isCreate) {
                val docRef = db.collection("equipment").document()
                docRef.set(
                    mapOf(
                        "udiseCode" to udise,
                        "schoolName" to item.schoolName.trim(),
                        "tradeId" to trade,
                        "tradeName" to TradeCatalog.nameFor(trade),
                        "assetCode" to item.assetCode.trim(),
                        "itemName" to item.itemName.trim(),
                        "category" to item.category.trim(),
                        "quantity" to item.quantity.coerceAtLeast(1L),
                        "workingCount" to item.workingCount.coerceIn(0L, item.quantity.coerceAtLeast(1L)),
                        "unitCost" to item.unitCost.coerceAtLeast(0L),
                        "condition" to item.condition,
                        "purchaseYear" to item.purchaseYear.trim(),
                        "updatedBy" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                coreRepo.writeAudit(claims, "/api/v1/equipment", "ADD_EQUIPMENT", "equipment", docRef.id, "${item.itemName} (${item.assetCode})")
            } else {
                db.collection("equipment").document(item.id).update(
                    mapOf(
                        "workingCount" to item.workingCount.coerceIn(0L, item.quantity),
                        "condition" to item.condition,
                        "updatedBy" to uid,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        }

    suspend fun logMaintenance(claims: SessionTokenClaims, log: MaintenanceLog): Result<Unit> =
        coreRepo.runCatchingMutation(OperationType.CREATE, "maintenance_logs") {
            val uid = requireUid()
            val (udise, trade) = RbacPolicyGuard.enforceTradeScope(claims, log.udiseCode, log.tradeId, "POST /api/v1/maintenance")
            val docRef = db.collection("maintenance_logs").document()
            docRef.set(
                mapOf(
                    "udiseCode" to udise,
                    "tradeId" to trade,
                    "equipmentId" to log.equipmentId,
                    "itemName" to log.itemName.trim(),
                    "issueDescription" to log.issueDescription.trim(),
                    "actionTaken" to log.actionTaken.trim(),
                    "costIncurred" to log.costIncurred.coerceAtLeast(0L),
                    "logDate" to log.logDate.trim(),
                    "status" to log.status,
                    "updatedBy" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            coreRepo.writeAudit(claims, "/api/v1/maintenance", "LOG_MAINTENANCE", "maintenance_logs", docRef.id, "${log.itemName}: ${log.status}")
        }

    suspend fun resolveMaintenance(claims: SessionTokenClaims, log: MaintenanceLog, actionTaken: String, cost: Long, status: String): Result<Unit> =
        coreRepo.runCatchingMutation(OperationType.UPDATE, "maintenance_logs/${log.id}") {
            val uid = requireUid()
            RbacPolicyGuard.enforceTradeScope(claims, log.udiseCode, log.tradeId, "PATCH /api/v1/maintenance")
            db.collection("maintenance_logs").document(log.id).update(
                mapOf(
                    "actionTaken" to actionTaken.trim(),
                    "costIncurred" to cost.coerceAtLeast(0L),
                    "status" to status,
                    "updatedBy" to uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }

    suspend fun allocateGrant(claims: SessionTokenClaims, grant: GrantAllocation): Result<Unit> =
        coreRepo.runCatchingMutation(OperationType.CREATE, "grants") {
            val uid = requireUid()
            RbacPolicyGuard.requireRole(claims, setOf(UserRole.DISTRICT_ADMIN), "POST /api/v1/grants/allocate")
            val docRef = db.collection("grants").document()
            docRef.set(
                mapOf(
                    "udiseCode" to grant.udiseCode.trim(),
                    "schoolName" to grant.schoolName.trim(),
                    "financialYear" to grant.financialYear.trim(),
                    "head" to grant.head,
                    "sanctionedAmount" to grant.sanctionedAmount.coerceAtLeast(0L),
                    "spentAmount" to 0L,
                    "updatedBy" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            coreRepo.writeAudit(claims, "/api/v1/grants/allocate", "ALLOCATE_GRANT", "grants", docRef.id, "Rs.${grant.sanctionedAmount} (${grant.head}) -> ${grant.udiseCode}")
        }

    suspend fun submitExpenseBill(claims: SessionTokenClaims, bill: ExpenseBill): Result<Unit> =
        coreRepo.runCatchingMutation(OperationType.CREATE, "expenses") {
            val uid = requireUid()
            RbacPolicyGuard.requireRole(claims, setOf(UserRole.VT, UserRole.PRINCIPAL, UserRole.DISTRICT_ADMIN), "POST /api/v1/expenses")
            val (udise, trade) = RbacPolicyGuard.enforceTradeScope(claims, bill.udiseCode, bill.tradeId, "POST /api/v1/expenses")
            val initialStatus = if (claims.role == UserRole.PRINCIPAL || claims.role == UserRole.DISTRICT_ADMIN) "PRINCIPAL_APPROVED" else "PENDING"
            val docRef = db.collection("expenses").document()
            val payload = mapOf(
                "udiseCode" to udise,
                "schoolName" to bill.schoolName.trim(),
                "tradeId" to trade,
                "grantId" to bill.grantId.ifBlank { "GENERAL_GRANT" },
                "head" to bill.head,
                "invoiceNumber" to bill.invoiceNumber.trim(),
                "vendorName" to bill.vendorName.trim(),
                "amount" to bill.amount.coerceAtLeast(1L),
                "billDate" to bill.billDate.trim(),
                "attachmentRef" to bill.attachmentRef.trim().ifBlank { null },
                "description" to bill.description.trim(),
                "approvalStatus" to initialStatus,
                "updatedBy" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            coreRepo.writeAudit(claims, "/api/v1/expenses", "SUBMIT_BILL", "expenses", docRef.id, "Inv ${bill.invoiceNumber} Rs.${bill.amount}")
        }

    suspend fun verifyExpenseBill(
        claims: SessionTokenClaims,
        bill: ExpenseBill,
        targetStatus: String,
        remarks: String
    ): Result<Unit> = coreRepo.runCatchingMutation(OperationType.UPDATE, "expenses/${bill.id}") {
        val uid = requireUid()
        RbacPolicyGuard.requireRole(claims, setOf(UserRole.PRINCIPAL, UserRole.DISTRICT_ADMIN), "PATCH /api/v1/expenses/:id/verify")
        RbacPolicyGuard.enforceUdiseScope(claims, bill.udiseCode, "PATCH /api/v1/expenses/:id/verify")
        val payload = mapOf(
            "approvalStatus" to targetStatus,
            "remarks" to remarks.trim().ifBlank { null },
            "updatedBy" to uid,
            "updatedAt" to FieldValue.serverTimestamp()
        ).filterValues { it != null }
        db.collection("expenses").document(bill.id).update(payload).await()
        if (targetStatus == "VERIFIED" && bill.grantId.isNotBlank() && bill.grantId != "GENERAL_GRANT") {
            runCatching {
                db.collection("grants").document(bill.grantId).update(
                    mapOf("spentAmount" to FieldValue.increment(bill.amount), "updatedBy" to uid, "updatedAt" to FieldValue.serverTimestamp())
                ).await()
            }
        }
        coreRepo.writeAudit(claims, "/api/v1/expenses/${bill.id}/verify", "VERIFY_EXPENSE", "expenses", bill.id, "Bill ${bill.invoiceNumber} -> $targetStatus")
    }

    suspend fun publishCircular(claims: SessionTokenClaims, circular: Circular): Result<Unit> =
        coreRepo.runCatchingMutation(OperationType.CREATE, "circulars") {
            val uid = requireUid()
            RbacPolicyGuard.requireRole(claims, setOf(UserRole.DISTRICT_ADMIN), "POST /api/v1/circulars")
            val docRef = db.collection("circulars").document()
            docRef.set(
                mapOf(
                    "title" to circular.title.trim(),
                    "description" to circular.description.trim(),
                    "targetUdise" to circular.targetUdise.ifBlank { "ALL" },
                    "targetTrade" to circular.targetTrade.ifBlank { "ALL" },
                    "deadline" to circular.deadline.trim(),
                    "responsePrompt" to circular.responsePrompt.trim(),
                    "status" to "ACTIVE",
                    "publishedBy" to uid,
                    "updatedBy" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            coreRepo.writeAudit(claims, "/api/v1/circulars", "PUBLISH_CIRCULAR", "circulars", docRef.id, circular.title)
        }

    suspend fun respondToCircular(claims: SessionTokenClaims, circular: Circular, responseText: String, attachmentRef: String): Result<Unit> =
        coreRepo.runCatchingMutation(OperationType.CREATE, "circular_responses") {
            val uid = requireUid()
            RbacPolicyGuard.requireRole(claims, setOf(UserRole.PRINCIPAL, UserRole.VT), "POST /api/v1/circulars/:id/respond")
            val udise = claims.udiseCode ?: error("Missing UDISE")
            val trade = claims.tradeId ?: "ALL"
            val docRef = db.collection("circular_responses").document()
            val payload = mapOf(
                "circularId" to circular.id,
                "udiseCode" to udise,
                "schoolName" to (claims.schoolName ?: udise),
                "tradeId" to trade,
                "respondentUid" to uid,
                "respondentRole" to claims.role.name,
                "responseText" to responseText.trim(),
                "attachmentRef" to attachmentRef.trim().ifBlank { null },
                "status" to "SUBMITTED",
                "updatedBy" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            coreRepo.writeAudit(claims, "/api/v1/circulars/${circular.id}/respond", "RESPOND_CIRCULAR", "circular_responses", docRef.id, "Reply to ${circular.title}")
        }

    suspend fun raiseTicket(claims: SessionTokenClaims, ticket: SchoolTicket): Result<Unit> =
        coreRepo.runCatchingMutation(OperationType.CREATE, "tickets") {
            val uid = requireUid()
            RbacPolicyGuard.requireRole(claims, setOf(UserRole.PRINCIPAL, UserRole.VT, UserRole.DISTRICT_ADMIN), "POST /api/v1/tickets")
            val (udise, trade) = if (claims.role == UserRole.VT) {
                RbacPolicyGuard.enforceTradeScope(claims, ticket.udiseCode, ticket.tradeId, "POST /api/v1/tickets")
            } else {
                RbacPolicyGuard.enforceUdiseScope(claims, ticket.udiseCode, "POST /api/v1/tickets") to ticket.tradeId.ifBlank { "GENERAL" }
            }
            val docRef = db.collection("tickets").document()
            docRef.set(
                mapOf(
                    "udiseCode" to udise,
                    "schoolName" to (claims.schoolName ?: ticket.schoolName.ifBlank { udise }),
                    "tradeId" to trade,
                    "raisedByUid" to uid,
                    "raisedByName" to claims.displayName,
                    "raisedByRole" to claims.role.name,
                    "category" to ticket.category,
                    "subject" to ticket.subject.trim(),
                    "description" to ticket.description.trim(),
                    "status" to "OPEN",
                    "messageCount" to 0L,
                    "updatedBy" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            coreRepo.writeAudit(claims, "/api/v1/tickets", "RAISE_TICKET", "tickets", docRef.id, ticket.subject)
        }

    suspend fun postTicketMessageAndStatus(
        claims: SessionTokenClaims,
        ticket: SchoolTicket,
        message: String,
        newStatus: String? = null
    ): Result<Unit> = coreRepo.runCatchingMutation(OperationType.UPDATE, "tickets/${ticket.id}") {
        val uid = requireUid()
        if (claims.role == UserRole.VT) {
            RbacPolicyGuard.enforceTradeScope(claims, ticket.udiseCode, ticket.tradeId, "POST /api/v1/tickets/:id/messages")
        } else if (claims.role == UserRole.PRINCIPAL) {
            RbacPolicyGuard.enforceUdiseScope(claims, ticket.udiseCode, "POST /api/v1/tickets/:id/messages")
        }
        val batch = db.batch()
        if (message.isNotBlank()) {
            val msgRef = db.collection("tickets").document(ticket.id).collection("messages").document()
            batch.set(
                msgRef,
                mapOf(
                    "ticketId" to ticket.id,
                    "udiseCode" to ticket.udiseCode,
                    "tradeId" to ticket.tradeId,
                    "senderUid" to uid,
                    "senderName" to claims.displayName,
                    "senderRole" to claims.role.name,
                    "message" to message.trim(),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
        }
        val updates = mutableMapOf<String, Any>(
            "updatedBy" to uid,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (message.isNotBlank()) {
            updates["latestReply"] = message.trim().take(480)
            updates["messageCount"] = FieldValue.increment(1L)
        }
        if (newStatus != null && (claims.role == UserRole.DISTRICT_ADMIN || claims.role == UserRole.PRINCIPAL)) {
            updates["status"] = newStatus
        }
        batch.update(db.collection("tickets").document(ticket.id), updates)
        batch.commit().await()
    }

    // --- DISTRICT ADMIN SAMPLE SEEDING (REAL FIRESTORE RECORDS) ---

    suspend fun seedDistrictSampleData(claims: SessionTokenClaims): Result<Unit> =
        coreRepo.runCatchingMutation(OperationType.WRITE, "schools") {
            val uid = requireUid()
            RbacPolicyGuard.requireRole(claims, setOf(UserRole.DISTRICT_ADMIN), "POST /api/v1/admin/seed")
            val batch = db.batch()
            val ts = FieldValue.serverTimestamp()

            val schools = listOf(
                Triple("22010100101", "Govt. Model HSS Gariaband", Pair("IT", "AUTOMOBILE")) to Pair("Dr. R.K. Sharma", "9111111111"),
                Triple("22010100202", "Govt. Boys HSS Rajim", Pair("BANKING", "RETAIL")) to Pair("Smt. Meena Verma", "9222222221"),
                Triple("22010100303", "Govt. Girls HSS Chhura", Pair("AGRICULTURE", "TELECOM")) to Pair("Shri P.K. Sahu", "9333333331")
            )

            schools.forEachIndexed { idx, (schoolMeta, principal) ->
                val (udise, sName, trades) = schoolMeta
                val (t1, t2) = trades
                val (pName, pMob) = principal
                batch.set(
                    db.collection("schools").document(udise),
                    mapOf(
                        "udiseCode" to udise,
                        "schoolName" to sName,
                        "blockName" to listOf("Gariaband", "Fingeshwar", "Chhura")[idx],
                        "districtName" to "Gariaband",
                        "principalName" to pName,
                        "principalMobile" to pMob,
                        "trade1Id" to t1,
                        "trade1Name" to TradeCatalog.nameFor(t1),
                        "trade2Id" to t2,
                        "trade2Name" to TradeCatalog.nameFor(t2),
                        "labStatus" to if (idx < 2) "READY" else "UNDER_SETUP",
                        "latitude" to (20.635 + idx * 0.08),
                        "longitude" to (82.061 + idx * 0.05),
                        "totalSanctionedSeats" to 120L,
                        "updatedBy" to uid,
                        "createdAt" to ts,
                        "updatedAt" to ts
                    )
                )
                batch.set(
                    db.collection("role_bindings").document("${udise}_${pMob}"),
                    mapOf(
                        "udiseCode" to udise, "mobile" to pMob, "role" to "PRINCIPAL", "tradeId" to "",
                        "schoolName" to sName, "tradeName" to "", "assigneeName" to pName,
                        "active" to true, "updatedBy" to uid, "createdAt" to ts, "updatedAt" to ts
                    )
                )

                listOf(t1, t2).forEachIndexed { tIdx, tradeId ->
                    val vtMob = "98000${idx}${tIdx}001"
                    val vtName = listOf("Ankit Tiwari", "Priya Patel", "Rahul Sinha", "Neha Sahu", "Vikram Netam", "Kavita Yadav")[idx * 2 + tIdx]
                    val vtDocId = "vt_${udise}_${tradeId}"
                    batch.set(
                        db.collection("vts").document(vtDocId),
                        mapOf(
                            "udiseCode" to udise, "schoolName" to sName, "tradeId" to tradeId,
                            "tradeName" to TradeCatalog.nameFor(tradeId), "name" to vtName, "mobile" to vtMob,
                            "vtpCompany" to listOf("NIIT Foundation", "Centum WorkSkills", "Tata Strive")[idx],
                            "qualification" to "B.Tech / NSQF Level-6 Certified",
                            "joiningDate" to "2024-07-01", "monthlySalary" to 22000L,
                            "payrollStatus" to if (tIdx == 0) "PAID" else "PROCESSING",
                            "lastPaidMonth" to "2026-11", "inductionStatus" to "COMPLETED",
                            "performanceScore" to (84L + idx * 3L + tIdx), "status" to "ACTIVE",
                            "updatedBy" to uid, "createdAt" to ts, "updatedAt" to ts
                        )
                    )
                    batch.set(
                        db.collection("role_bindings").document("${udise}_${vtMob}"),
                        mapOf(
                            "udiseCode" to udise, "mobile" to vtMob, "role" to "VT", "tradeId" to tradeId,
                            "schoolName" to sName, "tradeName" to TradeCatalog.nameFor(tradeId),
                            "assigneeName" to vtName, "active" to true, "updatedBy" to uid,
                            "createdAt" to ts, "updatedAt" to ts
                        )
                    )

                    // 2 students per trade
                    for (sIdx in 1..2) {
                        val stId = "stu_${udise}_${tradeId}_$sIdx"
                        val stName = "${listOf("Aarav", "Diya", "Rohan", "Sneha", "Karan", "Pooja")[(idx * 2 + sIdx) % 6]} ${listOf("Verma", "Sahu", "Markam", "Yadav")[sIdx]}"
                        batch.set(
                            db.collection("students").document(stId),
                            mapOf(
                                "udiseCode" to udise, "schoolName" to sName, "tradeId" to tradeId,
                                "tradeName" to TradeCatalog.nameFor(tradeId),
                                "rollNumber" to "${tradeId.take(2)}-${10 + sIdx}",
                                "name" to stName, "fatherName" to "Shri M.L. Sahu",
                                "gender" to if (sIdx % 2 == 0) "FEMALE" else "MALE",
                                "category" to "OBC", "studentClass" to if (sIdx == 1) "10" else "12",
                                "academicYear" to "2026-27", "status" to "ENROLLED",
                                "daysPresent" to (38L + sIdx * 2), "totalWorkingDays" to 45L,
                                "updatedBy" to uid, "createdAt" to ts, "updatedAt" to ts
                            )
                        )
                        batch.set(
                            db.collection("assessments").document("asmt_$stId"),
                            mapOf(
                                "udiseCode" to udise, "tradeId" to tradeId, "studentId" to stId,
                                "studentName" to stName, "studentClass" to if (sIdx == 1) "10" else "12",
                                "sscName" to TradeCatalog.sscFor(tradeId), "academicYear" to "2026-27",
                                "theoryMarks" to (68L + idx * 4), "practicalMarks" to (78L + sIdx * 5),
                                "totalMarks" to (146L + idx * 4 + sIdx * 5), "grade" to "A",
                                "resultStatus" to "PASS", "certificateNo" to "NSQF-26-${udise.takeLast(3)}$sIdx",
                                "updatedBy" to uid, "createdAt" to ts, "updatedAt" to ts
                            )
                        )
                    }

                    // Lab equipment
                    batch.set(
                        db.collection("equipment").document("eq_${udise}_$tradeId"),
                        mapOf(
                            "udiseCode" to udise, "schoolName" to sName, "tradeId" to tradeId,
                            "tradeName" to TradeCatalog.nameFor(tradeId),
                            "assetCode" to "LAB-${udise.takeLast(3)}-${tradeId.take(3)}",
                            "itemName" to "${TradeCatalog.nameFor(tradeId)} Trainer Workstation Kit",
                            "category" to "Core Lab Equipment", "quantity" to 15L, "workingCount" to 14L,
                            "unitCost" to 18500L, "condition" to "GOOD", "purchaseYear" to "2025",
                            "updatedBy" to uid, "createdAt" to ts, "updatedAt" to ts
                        )
                    )
                }

                // Grant & Expense
                val grantId = "grant_${udise}_raw"
                batch.set(
                    db.collection("grants").document(grantId),
                    mapOf(
                        "udiseCode" to udise, "schoolName" to sName, "financialYear" to "2026-27",
                        "head" to "RAW_MATERIAL", "sanctionedAmount" to 60000L, "spentAmount" to 12500L,
                        "updatedBy" to uid, "createdAt" to ts, "updatedAt" to ts
                    )
                )
                batch.set(
                    db.collection("expenses").document("exp_${udise}_01"),
                    mapOf(
                        "udiseCode" to udise, "schoolName" to sName, "tradeId" to t1, "grantId" to grantId,
                        "head" to "RAW_MATERIAL", "invoiceNumber" to "INV-26-${idx + 1}04",
                        "vendorName" to "Chhattisgarh Skill Equipments", "amount" to 8500L,
                        "billDate" to "2026-12-08", "description" to "Practical consumables & tool kit refills",
                        "approvalStatus" to if (idx == 0) "PRINCIPAL_APPROVED" else "PENDING",
                        "updatedBy" to uid, "createdAt" to ts, "updatedAt" to ts
                    )
                )
            }

            batch.set(
                db.collection("circulars").document("circ_q3_audit"),
                mapOf(
                    "title" to "Q3 Lab Readiness & SSC Assessment Verification",
                    "description" to "All Vocational Trainers and Principals must verify lab equipment working count and submit batch readiness before Dec 25.",
                    "targetUdise" to "ALL", "targetTrade" to "ALL", "deadline" to "2026-12-25",
                    "responsePrompt" to "Enter working equipment count & confirm batch readiness",
                    "status" to "ACTIVE", "publishedBy" to uid, "updatedBy" to uid,
                    "createdAt" to ts, "updatedAt" to ts
                )
            )
            batch.commit().await()
        }
}
