package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.*
import com.example.export.ExportedFileResult
import com.example.export.ReportExporter
import com.example.ui.viewmodel.UiState
import com.example.ui.viewmodel.VocationalViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResourcesFinanceScreen(viewModel: VocationalViewModel) {
    val claims = viewModel.claims
    val schools = (viewModel.schoolsState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val equipment = (viewModel.equipmentState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val maintenance = (viewModel.maintenanceState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val grants = (viewModel.grantsState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val expenses = (viewModel.expensesState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()

    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Equipment", "Maint.", "Finance", "Exports")

    Column(modifier = Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = selectedTab) {
            tabs.forEachIndexed { idx, title ->
                Tab(selected = selectedTab == idx, onClick = { selectedTab = idx }, text = { Text(title, maxLines = 1) })
            }
        }
        when (selectedTab) {
            0 -> EquipmentTab(claims, schools, equipment, viewModel)
            1 -> MaintenanceTab(claims, equipment, maintenance, viewModel)
            2 -> FinanceTab(claims, schools, grants, expenses, viewModel)
            3 -> ReportsExportTab(viewModel)
        }
    }
}

@Composable
private fun EquipmentTab(
    claims: SessionTokenClaims,
    schools: List<School>,
    equipment: List<EquipmentItem>,
    viewModel: VocationalViewModel
) {
    var showAdd by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<EquipmentItem?>(null) }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (equipment.isEmpty()) {
                item { EmptyStateView("No Lab Equipment", "Add trade lab assets, working quantities, and valuation.") }
            }
            items(equipment, key = { it.id }) { eq ->
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(eq.itemName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            StatusBadge(eq.condition, statusToneFor(eq.condition))
                        }
                        Text("Asset: ${eq.assetCode} • Trade: ${eq.tradeId} • ${eq.schoolName}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        Text("Working: ${eq.workingCount}/${eq.quantity} • Unit Cost: Rs.${eq.unitCost} • Year: ${eq.purchaseYear}", style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(onClick = { editing = eq }) { Text("Update Working Status") }
                    }
                }
            }
        }
        FloatingActionButton(
            onClick = { showAdd = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag("add_equipment_fab")
        ) {
            Icon(Icons.Rounded.Add, contentDescription = "Add Equipment")
        }
    }

    if (showAdd) {
        var udise by remember { mutableStateOf(claims.udiseCode ?: schools.firstOrNull()?.udiseCode ?: "") }
        var tradeId by remember { mutableStateOf(claims.tradeId ?: schools.firstOrNull()?.trade1Id ?: "IT") }
        var assetCode by remember { mutableStateOf("") }
        var name by remember { mutableStateOf("") }
        var qty by remember { mutableStateOf("10") }
        var cost by remember { mutableStateOf("15000") }

        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add Lab Equipment") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (claims.role == UserRole.DISTRICT_ADMIN && schools.isNotEmpty()) {
                        SimpleDropdownField(
                            "School",
                            schools.firstOrNull { it.udiseCode == udise }?.schoolName ?: udise,
                            schools.map { it.udiseCode to it.schoolName },
                            { ud ->
                                udise = ud
                                tradeId = schools.first { it.udiseCode == ud }.trade1Id
                            }
                        )
                    }
                    if (claims.role != UserRole.VT) {
                        SimpleDropdownField("Trade", TradeCatalog.nameFor(tradeId), TradeCatalog.allTrades.map { it.id to it.name }, { tradeId = it })
                    }
                    OutlinedTextField(value = assetCode, onValueChange = { assetCode = it }, label = { Text("Asset Code (e.g. LAB-IT-01)") })
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Equipment Name") })
                    OutlinedTextField(value = qty, onValueChange = { qty = it.filter(Char::isDigit) }, label = { Text("Quantity") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(value = cost, onValueChange = { cost = it.filter(Char::isDigit) }, label = { Text("Unit Cost (INR)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
            },
            confirmButton = {
                Button(onClick = {
                    val q = (qty.toLongOrNull() ?: 1L).coerceAtLeast(1L)
                    val sName = claims.schoolName ?: schools.firstOrNull { it.udiseCode == udise }?.schoolName ?: "Govt School"
                    viewModel.saveEquipment(
                        EquipmentItem(
                            udiseCode = udise,
                            schoolName = sName,
                            tradeId = tradeId,
                            tradeName = TradeCatalog.nameFor(tradeId),
                            assetCode = assetCode.ifBlank { "EQ-${System.currentTimeMillis() % 10000}" },
                            itemName = name.ifBlank { "Vocational Training Kit" },
                            category = "Lab Hardware",
                            quantity = q,
                            workingCount = q,
                            unitCost = cost.toLongOrNull() ?: 0L,
                            condition = "GOOD",
                            purchaseYear = "2026"
                        ),
                        isCreate = true
                    )
                    showAdd = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }

    editing?.let { eq ->
        var working by remember { mutableStateOf(eq.workingCount.toString()) }
        var condition by remember { mutableStateOf(eq.condition) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Update ${eq.itemName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = working, onValueChange = { working = it.filter(Char::isDigit) }, label = { Text("Working Units (Max ${eq.quantity})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    SimpleDropdownField("Condition", condition, listOf("GOOD" to "GOOD", "NEEDS_REPAIR" to "NEEDS_REPAIR", "CONDEMNED" to "CONDEMNED"), { condition = it })
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.saveEquipment(eq.copy(workingCount = (working.toLongOrNull() ?: eq.workingCount).coerceIn(0L, eq.quantity), condition = condition), isCreate = false)
                    editing = null
                }) { Text("Update") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun MaintenanceTab(
    claims: SessionTokenClaims,
    equipment: List<EquipmentItem>,
    logs: List<MaintenanceLog>,
    viewModel: VocationalViewModel
) {
    var showAdd by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (logs.isEmpty()) {
                item { EmptyStateView("No Maintenance Logs", "Log equipment repair issues and track resolution costs.") }
            }
            items(logs, key = { it.id }) { log ->
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(log.itemName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            StatusBadge(log.status, statusToneFor(log.status))
                        }
                        Text("${log.logDate} • Trade: ${log.tradeId} • Cost: Rs.${log.costIncurred}", style = MaterialTheme.typography.labelMedium)
                        Text("Issue: ${log.issueDescription}", style = MaterialTheme.typography.bodySmall)
                        if (log.actionTaken.isNotBlank()) {
                            Text("Action: ${log.actionTaken}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (log.status != "RESOLVED") {
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(onClick = {
                                viewModel.resolveMaintenance(log, "Repaired & tested in lab", log.costIncurred, "RESOLVED")
                            }) { Text("Mark Resolved") }
                        }
                    }
                }
            }
        }
        if (equipment.isNotEmpty()) {
            FloatingActionButton(
                onClick = { showAdd = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag("add_maintenance_fab")
            ) {
                Icon(Icons.Rounded.Build, contentDescription = "Log Maintenance")
            }
        }
    }

    if (showAdd && equipment.isNotEmpty()) {
        var selectedEq by remember { mutableStateOf(equipment.first()) }
        var issue by remember { mutableStateOf("") }
        var cost by remember { mutableStateOf("0") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Log Equipment Maintenance") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SimpleDropdownField("Equipment", selectedEq.itemName, equipment.map { it.id to "${it.assetCode} • ${it.itemName}" }, { id -> selectedEq = equipment.first { it.id == id } })
                    OutlinedTextField(value = issue, onValueChange = { issue = it }, label = { Text("Issue Description") })
                    OutlinedTextField(value = cost, onValueChange = { cost = it.filter(Char::isDigit) }, label = { Text("Estimated Cost (INR)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.logMaintenance(
                        MaintenanceLog(
                            udiseCode = selectedEq.udiseCode,
                            tradeId = selectedEq.tradeId,
                            equipmentId = selectedEq.id,
                            itemName = selectedEq.itemName,
                            issueDescription = issue.ifBlank { "Calibration / Repair required" },
                            actionTaken = "Logged for service",
                            costIncurred = cost.toLongOrNull() ?: 0L,
                            logDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()),
                            status = "OPEN"
                        )
                    )
                    showAdd = false
                }) { Text("Log Issue") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun FinanceTab(
    claims: SessionTokenClaims,
    schools: List<School>,
    grants: List<GrantAllocation>,
    expenses: List<ExpenseBill>,
    viewModel: VocationalViewModel
) {
    var showGrantDialog by remember { mutableStateOf(false) }
    var showExpenseDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Sanctioned Grants (${grants.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (claims.role == UserRole.DISTRICT_ADMIN && schools.isNotEmpty()) {
                    FilledTonalButton(onClick = { showGrantDialog = true }, modifier = Modifier.testTag("allocate_grant_btn")) {
                        Text("+ Sanction Grant")
                    }
                }
            }
        }
        items(grants, key = { it.id }) { g ->
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${g.head} • ${g.schoolName}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        StatusBadge(g.financialYear, BadgeTone.INFO)
                    }
                    Text("Sanctioned: Rs.${g.sanctionedAmount}  |  Spent: Rs.${g.spentAmount}  |  Bal: Rs.${g.balance()}", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        item {
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Expenditure Bills (${expenses.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                FilledTonalButton(onClick = { showExpenseDialog = true }, modifier = Modifier.testTag("submit_bill_btn")) {
                    Text("+ Upload Bill")
                }
            }
        }
        if (expenses.isEmpty()) {
            item { EmptyStateView("No Expenditure Vouchers", "Upload bills for Raw Material, Lab, Visits, or Maintenance.") }
        }
        items(expenses, key = { it.id }) { bill ->
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("${bill.invoiceNumber} • Rs.${bill.amount}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        StatusBadge(bill.approvalStatus, statusToneFor(bill.approvalStatus))
                    }
                    Text("${bill.vendorName} • ${bill.head} (${bill.tradeId})", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    Text("${bill.billDate} • ${bill.description}", style = MaterialTheme.typography.bodySmall)
                    if (bill.attachmentRef.isNotBlank()) {
                        Text("Attachment: ${bill.attachmentRef}", style = MaterialTheme.typography.labelSmall)
                    }
                    if (claims.role == UserRole.PRINCIPAL && bill.approvalStatus == "PENDING") {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { viewModel.verifyExpense(bill, "PRINCIPAL_APPROVED", "Forwarded by Principal") }) { Text("Forward to District") }
                            OutlinedButton(onClick = { viewModel.verifyExpense(bill, "REJECTED", "Missing GST invoice") }) { Text("Reject") }
                        }
                    }
                    if (claims.role == UserRole.DISTRICT_ADMIN && (bill.approvalStatus == "PRINCIPAL_APPROVED" || bill.approvalStatus == "PENDING")) {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { viewModel.verifyExpense(bill, "VERIFIED", "Audited & verified") }) { Text("Verify Bill") }
                            OutlinedButton(onClick = { viewModel.verifyExpense(bill, "REJECTED", "Disallowed under head") }) { Text("Reject") }
                        }
                    }
                }
            }
        }
    }

    if (showGrantDialog && schools.isNotEmpty()) {
        var selectedSchool by remember { mutableStateOf(schools.first()) }
        var head by remember { mutableStateOf("RAW_MATERIAL") }
        var amount by remember { mutableStateOf("50000") }
        AlertDialog(
            onDismissRequest = { showGrantDialog = false },
            title = { Text("Sanction School Grant") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SimpleDropdownField("School", selectedSchool.schoolName, schools.map { it.udiseCode to it.schoolName }, { ud -> selectedSchool = schools.first { it.udiseCode == ud } })
                    SimpleDropdownField("Head", head, listOf("RAW_MATERIAL" to "RAW_MATERIAL", "LAB_EQUIPMENT" to "LAB_EQUIPMENT", "INDUSTRY_VISITS" to "INDUSTRY_VISITS", "HONORARIUM" to "HONORARIUM", "MAINTENANCE" to "MAINTENANCE"), { head = it })
                    OutlinedTextField(value = amount, onValueChange = { amount = it.filter(Char::isDigit) }, label = { Text("Sanctioned Amount (INR)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.allocateGrant(GrantAllocation(udiseCode = selectedSchool.udiseCode, schoolName = selectedSchool.schoolName, financialYear = "2026-27", head = head, sanctionedAmount = amount.toLongOrNull() ?: 50000L))
                    showGrantDialog = false
                }) { Text("Sanction") }
            },
            dismissButton = { TextButton(onClick = { showGrantDialog = false }) { Text("Cancel") } }
        )
    }

    if (showExpenseDialog) {
        var udise by remember { mutableStateOf(claims.udiseCode ?: schools.firstOrNull()?.udiseCode ?: "") }
        var tradeId by remember { mutableStateOf(claims.tradeId ?: schools.firstOrNull()?.trade1Id ?: "IT") }
        var head by remember { mutableStateOf("RAW_MATERIAL") }
        var invoice by remember { mutableStateOf("") }
        var vendor by remember { mutableStateOf("") }
        var amount by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        var pickedVoucher by remember { mutableStateOf("") }
        val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) pickedVoucher = uri.lastPathSegment ?: "bill_scan.jpg"
        }

        AlertDialog(
            onDismissRequest = { showExpenseDialog = false },
            title = { Text("Submit Expenditure Voucher") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (claims.role == UserRole.DISTRICT_ADMIN && schools.isNotEmpty()) {
                        SimpleDropdownField("School", schools.firstOrNull { it.udiseCode == udise }?.schoolName ?: udise, schools.map { it.udiseCode to it.schoolName }, { udise = it })
                    }
                    if (claims.role != UserRole.VT) {
                        SimpleDropdownField("Trade", TradeCatalog.nameFor(tradeId), TradeCatalog.allTrades.map { it.id to it.name }, { tradeId = it })
                    }
                    SimpleDropdownField("Head", head, listOf("RAW_MATERIAL" to "RAW_MATERIAL", "LAB_EQUIPMENT" to "LAB_EQUIPMENT", "INDUSTRY_VISITS" to "INDUSTRY_VISITS", "MAINTENANCE" to "MAINTENANCE"), { head = it })
                    OutlinedTextField(value = invoice, onValueChange = { invoice = it }, label = { Text("Invoice Number") })
                    OutlinedTextField(value = vendor, onValueChange = { vendor = it }, label = { Text("Vendor Name") })
                    OutlinedTextField(value = amount, onValueChange = { amount = it.filter(Char::isDigit) }, label = { Text("Amount (INR)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Particulars") })
                    OutlinedButton(onClick = {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) {
                        Icon(Icons.Rounded.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (pickedVoucher.isBlank()) "Attach Bill Scan (Photo Picker)" else "Attached: $pickedVoucher")
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val matchingGrant = grants.firstOrNull { it.udiseCode == udise && it.head == head }?.id ?: ""
                    val sName = claims.schoolName ?: schools.firstOrNull { it.udiseCode == udise }?.schoolName ?: "Govt School"
                    viewModel.submitExpense(
                        ExpenseBill(
                            udiseCode = udise,
                            schoolName = sName,
                            tradeId = tradeId,
                            grantId = matchingGrant,
                            head = head,
                            invoiceNumber = invoice.ifBlank { "INV-${System.currentTimeMillis() % 10000}" },
                            vendorName = vendor.ifBlank { "Local Supplier" },
                            amount = amount.toLongOrNull() ?: 1000L,
                            billDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()),
                            attachmentRef = pickedVoucher,
                            description = desc.ifBlank { "Vocational lab procurement" }
                        )
                    )
                    showExpenseDialog = false
                }) { Text("Submit Bill") }
            },
            dismissButton = { TextButton(onClick = { showExpenseDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ReportsExportTab(viewModel: VocationalViewModel) {
    val context = LocalContext.current
    val isBusy by viewModel.isActionBusy.collectAsStateWithLifecycle()
    var lastExport by remember { mutableStateOf<ExportedFileResult?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(10.dp))
                        Text("Comprehensive PDF MIS Report", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Exports a multi-page formatted PDF covering Schools, VT HR & Payroll, Student Enrollment & Attendance, SSC Assessments, Placements, Lab Equipment, Maintenance Logs, and Grant Utilization.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            viewModel.exportReport(context, "PDF") { res ->
                                lastExport = res
                                ReportExporter.launchShareIntent(context, res, "Vocational MIS PDF Report")
                            }
                        },
                        enabled = !isBusy,
                        modifier = Modifier.fillMaxWidth().testTag("export_pdf_button")
                    ) {
                        Text("Generate & Share PDF")
                    }
                }
            }
        }

        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.TableChart, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                        Spacer(Modifier.width(10.dp))
                        Text("Multi-Sheet Excel (.xlsx) Workbook", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Generates a standards-compliant .xlsx workbook with 7 dedicated sheets: Summary, Schools, VT_HR_Payroll, Students, Assessments, Equipment, and Finance.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            viewModel.exportReport(context, "XLSX") { res ->
                                lastExport = res
                                ReportExporter.launchShareIntent(context, res, "Vocational MIS Excel Workbook")
                            }
                        },
                        enabled = !isBusy,
                        modifier = Modifier.fillMaxWidth().testTag("export_excel_button")
                    ) {
                        Text("Generate & Share Excel (.xlsx)")
                    }
                }
            }
        }

        lastExport?.let { exp ->
            item {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Last Export Ready", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text("File: ${exp.file.name} (${exp.sizeBytes / 1024 + 1} KB)", style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(onClick = { ReportExporter.launchShareIntent(context, exp, exp.file.name) }) {
                            Text("Share Again")
                        }
                    }
                }
            }
        }
    }
}
