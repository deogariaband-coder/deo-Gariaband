package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.*
import com.example.ui.auth.signOutUser
import com.example.ui.viewmodel.UiState
import com.example.ui.viewmodel.VocationalViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommsProfileScreen(viewModel: VocationalViewModel) {
    val claims = viewModel.claims
    val schools = (viewModel.schoolsState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val circulars = (viewModel.circularsState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val responses = (viewModel.circularResponsesState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val tickets = (viewModel.ticketsState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val auditLogs = (viewModel.auditLogsState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()

    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Circulars", "Tickets", "RBAC & ID")

    Column(modifier = Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = selectedTab) {
            tabs.forEachIndexed { idx, title ->
                Tab(selected = selectedTab == idx, onClick = { selectedTab = idx }, text = { Text(title, maxLines = 1) })
            }
        }
        when (selectedTab) {
            0 -> CircularsTab(claims, schools, circulars, responses, viewModel)
            1 -> TicketsTab(claims, schools, tickets, viewModel)
            2 -> RbacProfileTab(claims, auditLogs)
        }
    }
}

@Composable
private fun CircularsTab(
    claims: SessionTokenClaims,
    schools: List<School>,
    circulars: List<Circular>,
    responses: List<CircularResponse>,
    viewModel: VocationalViewModel
) {
    var showPublish by remember { mutableStateOf(false) }
    var respondingCircular by remember { mutableStateOf<Circular?>(null) }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (circulars.isEmpty()) {
                item { EmptyStateView("No Active Circulars", "District circulars & compliance tasks appear here.") }
            }
            items(circulars, key = { it.id }) { circ ->
                val myResponses = responses.filter { it.circularId == circ.id }
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(circ.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            StatusBadge(circ.status, statusToneFor(circ.status))
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(circ.description, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(4.dp))
                        Text("Target: ${circ.targetUdise} (${circ.targetTrade}) • Due: ${circ.deadline}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        if (claims.role == UserRole.DISTRICT_ADMIN) {
                            Spacer(Modifier.height(6.dp))
                            val targetCount = if (circ.targetUdise == "ALL") schools.size.coerceAtLeast(1) else 1
                            StatusBadge("Compliance Tracker: ${myResponses.size}/$targetCount Submitted", BadgeTone.INFO)
                        } else {
                            Spacer(Modifier.height(8.dp))
                            if (myResponses.isNotEmpty()) {
                                StatusBadge("Submitted: ${myResponses.first().responseText.take(32)}", BadgeTone.SUCCESS)
                            } else {
                                FilledTonalButton(onClick = { respondingCircular = circ }) {
                                    Text("Submit Compliance Reply")
                                }
                            }
                        }
                    }
                }
            }
        }
        if (claims.role == UserRole.DISTRICT_ADMIN) {
            FloatingActionButton(
                onClick = { showPublish = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag("publish_circular_fab")
            ) {
                Icon(Icons.Rounded.Campaign, contentDescription = "Publish Circular")
            }
        }
    }

    if (showPublish) {
        var title by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        var targetUdise by remember { mutableStateOf("ALL") }
        var targetTrade by remember { mutableStateOf("ALL") }
        var deadline by remember { mutableStateOf("2026-12-30") }
        var prompt by remember { mutableStateOf("Confirm compliance status") }
        AlertDialog(
            onDismissRequest = { showPublish = false },
            title = { Text("Broadcast District Circular") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Circular Title") })
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Instructions") })
                    SimpleDropdownField("Target School", targetUdise, listOf("ALL" to "All Schools") + schools.map { it.udiseCode to it.schoolName }, { targetUdise = it })
                    SimpleDropdownField("Target Trade", targetTrade, listOf("ALL" to "All Trades") + TradeCatalog.allTrades.map { it.id to it.name }, { targetTrade = it })
                    OutlinedTextField(value = deadline, onValueChange = { deadline = it }, label = { Text("Deadline (YYYY-MM-DD)") })
                    OutlinedTextField(value = prompt, onValueChange = { prompt = it }, label = { Text("Response Prompt") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (title.isNotBlank()) {
                        viewModel.publishCircular(
                            Circular(
                                title = title,
                                description = desc.ifBlank { title },
                                targetUdise = targetUdise,
                                targetTrade = targetTrade,
                                deadline = deadline,
                                responsePrompt = prompt
                            )
                        )
                        showPublish = false
                    }
                }) { Text("Broadcast") }
            },
            dismissButton = { TextButton(onClick = { showPublish = false }) { Text("Cancel") } }
        )
    }

    respondingCircular?.let { circ ->
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { respondingCircular = null },
            title = { Text("Reply: ${circ.title}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(circ.responsePrompt, style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("Compliance Details") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.respondCircular(circ, text.ifBlank { "Complied and verified" }, "")
                    respondingCircular = null
                }) { Text("Submit") }
            },
            dismissButton = { TextButton(onClick = { respondingCircular = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun TicketsTab(
    claims: SessionTokenClaims,
    schools: List<School>,
    tickets: List<SchoolTicket>,
    viewModel: VocationalViewModel
) {
    var showRaise by remember { mutableStateOf(false) }
    var activeTicket by remember { mutableStateOf<SchoolTicket?>(null) }
    val messages = (viewModel.ticketMessagesState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (tickets.isEmpty()) {
                item { EmptyStateView("No Support Tickets", "Principals and VTs can raise salary, lab, or grant queries here.") }
            }
            items(tickets, key = { it.id }) { tkt ->
                ElevatedCard(
                    onClick = {
                        activeTicket = tkt
                        viewModel.selectTicketForMessages(tkt.id)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(tkt.subject, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            StatusBadge(tkt.status, statusToneFor(tkt.status))
                        }
                        Text("${tkt.category} • ${tkt.schoolName} (${tkt.tradeId}) • By ${tkt.raisedByName}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        Text(tkt.description, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                        if (tkt.latestReply.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text("Latest: ${tkt.latestReply}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        if (claims.role == UserRole.PRINCIPAL || claims.role == UserRole.VT) {
            FloatingActionButton(
                onClick = { showRaise = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag("raise_ticket_fab")
            ) {
                Icon(Icons.Rounded.AddComment, contentDescription = "Raise Ticket")
            }
        }
    }

    if (showRaise) {
        var category by remember { mutableStateOf("LAB_ISSUE") }
        var subject by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showRaise = false },
            title = { Text("Raise School / VT Ticket") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SimpleDropdownField("Category", category, listOf("SALARY_DELAY" to "Salary Delay", "LAB_ISSUE" to "Lab Issue", "GRANT_QUERY" to "Grant Query", "PORTAL_SUPPORT" to "Portal Support"), { category = it })
                    OutlinedTextField(value = subject, onValueChange = { subject = it }, label = { Text("Subject") })
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Details") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    val udise = claims.udiseCode ?: schools.firstOrNull()?.udiseCode ?: ""
                    viewModel.raiseTicket(
                        SchoolTicket(
                            udiseCode = udise,
                            schoolName = claims.schoolName ?: "Govt School",
                            tradeId = claims.tradeId ?: "GENERAL",
                            category = category,
                            subject = subject.ifBlank { "Support Request" },
                            description = desc.ifBlank { "Please assist with this issue." }
                        )
                    )
                    showRaise = false
                }) { Text("Submit") }
            },
            dismissButton = { TextButton(onClick = { showRaise = false }) { Text("Cancel") } }
        )
    }

    activeTicket?.let { tkt ->
        var replyText by remember { mutableStateOf("") }
        var nextStatus by remember { mutableStateOf(tkt.status) }
        AlertDialog(
            onDismissRequest = {
                activeTicket = null
                viewModel.selectTicketForMessages(null)
            },
            title = { Text(tkt.subject) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${tkt.schoolName} • ${tkt.category} (${tkt.status})", style = MaterialTheme.typography.labelMedium)
                    Text(tkt.description, style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (messages.isEmpty()) {
                            Text("No replies yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            messages.takeLast(5).forEach { msg ->
                                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(8.dp)) {
                                        Text("${msg.senderName} (${msg.senderRole})", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                        Text(msg.message, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                    if (claims.role == UserRole.DISTRICT_ADMIN || claims.role == UserRole.PRINCIPAL) {
                        val allowedStatuses = if (claims.role == UserRole.DISTRICT_ADMIN) {
                            listOf("OPEN" to "OPEN", "IN_PROGRESS" to "IN_PROGRESS", "RESOLVED" to "RESOLVED", "CLOSED" to "CLOSED")
                        } else {
                            listOf("OPEN" to "OPEN", "IN_PROGRESS" to "IN_PROGRESS", "RESOLVED" to "RESOLVED")
                        }
                        SimpleDropdownField("Status", nextStatus, allowedStatuses, { nextStatus = it })
                    }
                    if (tkt.status != "CLOSED") {
                        OutlinedTextField(
                            value = replyText,
                            onValueChange = { replyText = it },
                            label = { Text("Add Reply") },
                            trailingIcon = {
                                IconButton(onClick = {
                                    if (replyText.isNotBlank() || nextStatus != tkt.status) {
                                        viewModel.replyTicket(tkt, replyText, if (nextStatus != tkt.status) nextStatus else null)
                                        replyText = ""
                                    }
                                }) {
                                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send Reply")
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (replyText.isNotBlank() || nextStatus != tkt.status) {
                        viewModel.replyTicket(tkt, replyText, if (nextStatus != tkt.status) nextStatus else null)
                    }
                    activeTicket = null
                    viewModel.selectTicketForMessages(null)
                }) { Text("Save & Close") }
            },
            dismissButton = {
                TextButton(onClick = {
                    activeTicket = null
                    viewModel.selectTicketForMessages(null)
                }) { Text("Dismiss") }
            }
        )
    }
}

@Composable
private fun RbacProfileTab(claims: SessionTokenClaims, auditLogs: List<AuditLog>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("Active JWT & RBAC Scope Claims", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Text("user_id: ${claims.userId}", style = MaterialTheme.typography.labelMedium)
                    Text("role: ${claims.role.name}", style = MaterialTheme.typography.labelMedium)
                    Text("udise_code: ${claims.udiseCode ?: "null (Unrestricted District Scope)"}", style = MaterialTheme.typography.labelMedium)
                    Text("trade_id: ${claims.tradeId ?: "null"}", style = MaterialTheme.typography.labelMedium)
                    Text("mobile: ${claims.mobile}", style = MaterialTheme.typography.labelMedium)
                    Text("jwt_signature: ${claims.tokenSnippet}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    Button(
                        onClick = { signOutUser(credentialManager, scope) },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth().testTag("profile_sign_out_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Sign Out")
                    }
                }
            }
        }

        if (claims.role != UserRole.VT) {
            item {
                Text("Immutable Server Audit Trail (${auditLogs.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            if (auditLogs.isEmpty()) {
                item { EmptyStateView("No Audit Events Yet", "Approvals, check-ins, grants, and reliefs are logged immutably.") }
            }
            items(auditLogs.take(25), key = { it.id }) { log ->
                val dateFmt = log.createdAt?.toDate()?.let { SimpleDateFormat("dd MMM HH:mm", Locale.US).format(it) } ?: "just now"
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${log.action} • ${log.endpoint}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            Text(dateFmt, style = MaterialTheme.typography.labelSmall)
                        }
                        Text(log.summary, style = MaterialTheme.typography.bodySmall)
                        Text("Actor: ${log.actorRole} (${log.actorUid.take(8)}...)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
