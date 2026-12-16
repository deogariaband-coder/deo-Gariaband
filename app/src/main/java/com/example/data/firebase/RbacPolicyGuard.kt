package com.example.data.firebase

import com.example.data.model.SessionTokenClaims
import com.example.data.model.UserRole

/**
 * Enforces the 3-layer RBAC + Attribute-Based Scoping middleware contract
 * (verifyToken -> requireRole -> enforceScope) aligned with server-side firestore.rules.
 */
object RbacPolicyGuard {

    fun requireRole(claims: SessionTokenClaims, allowed: Set<UserRole>, endpoint: String) {
        if (claims.role !in allowed) {
            throw SecurityException("RBAC 403 on $endpoint: role ${claims.role} not in $allowed")
        }
    }

    fun enforceUdiseScope(claims: SessionTokenClaims, requestedUdise: String, endpoint: String): String {
        return when (claims.role) {
            UserRole.DISTRICT_ADMIN -> requestedUdise
            UserRole.PRINCIPAL, UserRole.VT -> {
                val own = claims.udiseCode
                    ?: throw SecurityException("Scope 403 on $endpoint: missing udise_code claim")
                if (requestedUdise.isNotBlank() && requestedUdise != own) {
                    throw SecurityException("Scope 403 on $endpoint: cross-school UDISE ($requestedUdise != $own)")
                }
                own
            }
        }
    }

    fun enforceTradeScope(
        claims: SessionTokenClaims,
        requestedUdise: String,
        requestedTradeId: String,
        endpoint: String
    ): Pair<String, String> {
        val scopedUdise = enforceUdiseScope(claims, requestedUdise, endpoint)
        return when (claims.role) {
            UserRole.DISTRICT_ADMIN, UserRole.PRINCIPAL -> scopedUdise to requestedTradeId
            UserRole.VT -> {
                val ownTrade = claims.tradeId
                    ?: throw SecurityException("Scope 403 on $endpoint: missing trade_id claim")
                if (requestedTradeId.isNotBlank() && requestedTradeId != ownTrade) {
                    throw SecurityException("Scope 403 on $endpoint: cross-trade access ($requestedTradeId != $ownTrade)")
                }
                scopedUdise to ownTrade
            }
        }
    }

    fun canCreateOrEditStudents(claims: SessionTokenClaims): Boolean =
        claims.role == UserRole.DISTRICT_ADMIN || claims.role == UserRole.VT

    fun canVerifyAttendanceOrForwardExpense(claims: SessionTokenClaims): Boolean =
        claims.role == UserRole.DISTRICT_ADMIN || claims.role == UserRole.PRINCIPAL

    fun canAllocateGrantsOrExportDistrict(claims: SessionTokenClaims): Boolean =
        claims.role == UserRole.DISTRICT_ADMIN

    fun canEditEquipment(claims: SessionTokenClaims): Boolean = true // Scoped to UDISE/Trade on write
}
