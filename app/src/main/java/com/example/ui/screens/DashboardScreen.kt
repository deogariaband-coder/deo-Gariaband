package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.UserRole
import com.example.export.ReportExporter
import com.example.ui.viewmodel.UiState
import com.example.ui.viewmodel.VocationalViewModel

@Composable
fun DashboardScreen(
    viewModel: VocationalViewModel,
    onNavigateTab: (Int) -> Unit
) {
    val context = LocalContext.current
    val claims = viewModel.claims
    val schools = (viewModel.schoolsState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val vts = (viewModel.vtsState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val vtAttendance = (viewModel.vtAttendanceState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val students = (viewModel.studentsState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val assessments = (viewModel.assessmentsState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val equipment = (viewModel.equipmentState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val grants = (viewModel.grantsState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val expenses = (viewModel.expensesState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val circulars = (viewModel.circularsState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val tickets = (viewModel.ticketsState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val isBusy by viewModel.isActionBusy.collectAsStateWithLifecycle()

    val totalSanctioned = grants.sumOf { it.sanctionedAmount }
    val totalSpent = grants.sumOf { it.spentAmount }
    val utilPct = if (totalSanctioned > 0L) ((totalSpent * 100L) / totalSanctioned).toInt().coerceIn(0, 100) else 0
    val activeVts = vts.count { it.status == "ACTIVE" }
    val approvedVtAttendance = vtAttendance.count { it.verificationStatus == "APPROVED" }
    val pendingApprovals = vtAttendance.count { it.verificationStatus == "PENDING" } +
        expenses.count { it.approvalStatus == "PENDING" || it.approvalStatus == "PRINCIPAL_APPROVED" }
    val workingEquip = equipment.sumOf { it.workingCount }
    val totalEquip = equipment.sumOf { it.quantity }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ScopeHeaderBanner(claims = claims)
        }

        if (claims.role == UserRole.DISTRICT_ADMIN && schools.isEmpty()) {
            item {
                ElevatedCard(
                    colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            "Initialize District Vocational Dataset",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Populate 3 Govt. Schools (IT, Automobile, Banking, Retail, Agriculture, Telecom), 6 VTs, Students, Equipment, Grants, and Circulars to Firestore.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = { viewModel.seedSampleDistrictData() },
                            enabled = !isBusy,
                            modifier = Modifier.testTag("seed_district_button")
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Provision Sample District Data")
                        }
                    }
                }
            }
        }

        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(128.dp)
                    .clip(RoundedCornerShape(18.dp))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_vocational_banner),
                    contentDescription = "Vocational Education Lab Overview",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                KpiTile(
                    title = "Schools & Trades",
                    value = "${schools.size}",
                    subtitle = "${schools.size * 2} allotted trades",
                    icon = Icons.Rounded.School,
                    accent = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                KpiTile(
                    title = "Active Trainers",
                    value = "$activeVts/${vts.size}",
                    subtitle = "$approvedVtAttendance verified check-ins",
                    icon = Icons.Rounded.Badge,
                    accent = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                KpiTile(
                    title = "Enrolled Students",
                    value = "${students.count { it.status == "ENROLLED" }}",
                    subtitle = "${assessments.count { it.resultStatus == "PASS" }} SSC passed",
                    icon = Icons.Rounded.Groups,
                    accent = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
                KpiTile(
                    title = "Lab Equipment",
                    value = "$workingEquip/$totalEquip",
                    subtitle = "Working units across labs",
                    icon = Icons.Rounded.PrecisionManufacturing,
                    accent = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Grant Utilization", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        StatusBadge("$utilPct% Utilized", tone = if (utilPct > 70) BadgeTone.SUCCESS else BadgeTone.INFO)
                    }
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { utilPct / 100f },
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Sanctioned: Rs.$totalSanctioned", style = MaterialTheme.typography.labelMedium)
                        Text("Spent: Rs.$totalSpent", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Action & Governance Summary", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssistChip(
                            onClick = { onNavigateTab(1) },
                            label = { Text("$pendingApprovals Pending Approvals") },
                            leadingIcon = { Icon(Icons.Rounded.Approval, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                        AssistChip(
                            onClick = { onNavigateTab(4) },
                            label = { Text("${circulars.count { it.status == "ACTIVE" }} Circulars • ${tickets.count { it.status != "CLOSED" }} Tickets") },
                            leadingIcon = { Icon(Icons.Rounded.Campaign, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = {
                                viewModel.exportReport(context, "PDF") { res ->
                                    ReportExporter.launchShareIntent(context, res, "Vocational MIS PDF")
                                }
                            },
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f).testTag("dash_export_pdf")
                        ) {
                            Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("PDF Report")
                        }
                        FilledTonalButton(
                            onClick = {
                                viewModel.exportReport(context, "XLSX") { res ->
                                    ReportExporter.launchShareIntent(context, res, "Vocational MIS Excel")
                                }
                            },
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f).testTag("dash_export_xlsx")
                        ) {
                            Icon(Icons.Rounded.TableChart, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Excel (.xlsx)")
                        }
                    }
                }
            }
        }
    }
}
