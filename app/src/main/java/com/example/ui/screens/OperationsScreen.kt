package com.example.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.*
import com.example.ui.viewmodel.UiState
import com.example.ui.viewmodel.VocationalViewModel
import com.google.android.gms.location.LocationServices
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OperationsScreen(viewModel: VocationalViewModel) {
    val claims = viewModel.claims
    val schools = (viewModel.schoolsState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val vts = (viewModel.vtsState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val vtAttendance = (viewModel.vtAttendanceState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val activities = (viewModel.activitiesState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()

    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Schools", "VT HR", "VT Check-In", "Visits")

    Column(modifier = Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = selectedTab) {
            tabs.forEachIndexed { idx, title ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = { Text(title, maxLines = 1) }
                )
            }
        }
        when (selectedTab) {
            0 -> SchoolsTab(claims, schools, viewModel)
            1 -> VtHrTab(claims, schools, vts, viewModel)
            2 -> VtAttendanceTab(claims, vts, vtAttendance, viewModel)
            3 -> ActivitiesTab(claims, schools, activities, viewModel)
        }
    }
}

@Composable
private fun SchoolsTab(claims: SessionTokenClaims, schools: List<School>, viewModel: VocationalViewModel) {
    var showAddDialog by remember { mutableStateOf(false) }
    var editingLabSchool by remember { mutableStateOf<School?>(null) }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (schools.isEmpty()) {
                item { EmptyStateView("No Schools Found", "District Admin can register schools with UDISE code and 2 vocational trades.") }
            }
            items(schools, key = { it.udiseCode }) { school ->
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(school.schoolName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            StatusBadge(school.labStatus, statusToneFor(school.labStatus))
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("UDISE: ${school.udiseCode} • Block: ${school.blockName}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Text("Principal: ${school.principalName} (${school.principalMobile})", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusBadge("Trade 1: ${school.trade1Name}", BadgeTone.INFO)
                            StatusBadge("Trade 2: ${school.trade2Name}", BadgeTone.INFO)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "GPS: ${"%.4f".format(school.latitude)}, ${"%.4f".format(school.longitude)} • Seats: ${school.totalSanctionedSeats}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (claims.role == UserRole.DISTRICT_ADMIN || claims.role == UserRole.PRINCIPAL) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { editingLabSchool = school },
                                modifier = Modifier.testTag("edit_lab_${school.udiseCode}")
                            ) {
                                Icon(Icons.Rounded.EditLocationAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Update Lab Status / GPS")
                            }
                        }
                    }
                }
            }
        }

        if (claims.role == UserRole.DISTRICT_ADMIN) {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag("add_school_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add School")
            }
        }
    }

    if (showAddDialog) {
        AddSchoolDialog(
            onDismiss = { showAddDialog = false },
            onSave = { s ->
                viewModel.saveSchool(s, isCreate = true)
                showAddDialog = false
            }
        )
    }

    editingLabSchool?.let { sc ->
        var status by remember { mutableStateOf(sc.labStatus) }
        var latText by remember { mutableStateOf(sc.latitude.toString()) }
        var lngText by remember { mutableStateOf(sc.longitude.toString()) }
        AlertDialog(
            onDismissRequest = { editingLabSchool = null },
            title = { Text("Update Lab & GPS (${sc.udiseCode})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SimpleDropdownField(
                        label = "Lab Status",
                        selectedText = status,
                        options = listOf("READY" to "READY", "UNDER_SETUP" to "UNDER_SETUP", "MAINTENANCE" to "MAINTENANCE"),
                        onSelected = { status = it }
                    )
                    OutlinedTextField(value = latText, onValueChange = { latText = it }, label = { Text("Latitude") })
                    OutlinedTextField(value = lngText, onValueChange = { lngText = it }, label = { Text("Longitude") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.updateSchoolLab(sc.udiseCode, status, latText.toDoubleOrNull() ?: sc.latitude, lngText.toDoubleOrNull() ?: sc.longitude)
                    editingLabSchool = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingLabSchool = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun VtHrTab(
    claims: SessionTokenClaims,
    schools: List<School>,
    vts: List<VocationalTrainer>,
    viewModel: VocationalViewModel
) {
    var showOnboard by remember { mutableStateOf(false) }
    var editingVt by remember { mutableStateOf<VocationalTrainer?>(null) }
    var relievingVt by remember { mutableStateOf<VocationalTrainer?>(null) }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (vts.isEmpty()) {
                item { EmptyStateView("No Trainers Assigned", "District Admin can onboard Vocational Trainers for each school trade.") }
            }
            items(vts, key = { it.id }) { vt ->
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(vt.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            StatusBadge(vt.status, statusToneFor(vt.status))
                        }
                        Text("${vt.schoolName} (${vt.udiseCode}) • ${vt.tradeName}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(4.dp))
                        Text("VTP: ${vt.vtpCompany} • Mobile: ${vt.mobile}", style = MaterialTheme.typography.bodySmall)
                        Text("Qual: ${vt.qualification} • Joined: ${vt.joiningDate}", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusBadge("Salary Rs.${vt.monthlySalary} (${vt.payrollStatus})", statusToneFor(vt.payrollStatus))
                            StatusBadge("Induction: ${vt.inductionStatus}", statusToneFor(vt.inductionStatus))
                            StatusBadge("Score: ${vt.performanceScore}%", BadgeTone.INFO)
                        }
                        if (claims.role == UserRole.DISTRICT_ADMIN || (claims.role == UserRole.VT && vt.status == "ACTIVE")) {
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { editingVt = vt }) {
                                    Text(if (claims.role == UserRole.DISTRICT_ADMIN) "Payroll / Perf" else "Induction / Qual")
                                }
                                if (claims.role == UserRole.DISTRICT_ADMIN && vt.status == "ACTIVE") {
                                    OutlinedButton(onClick = { relievingVt = vt }) {
                                        Text("Relieve VT", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (claims.role == UserRole.DISTRICT_ADMIN && schools.isNotEmpty()) {
            FloatingActionButton(
                onClick = { showOnboard = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag("onboard_vt_fab")
            ) {
                Icon(Icons.Rounded.PersonAdd, contentDescription = "Onboard VT")
            }
        }
    }

    if (showOnboard) {
        OnboardVtDialog(
            schools = schools,
            onDismiss = { showOnboard = false },
            onSave = { vt ->
                viewModel.onboardVt(vt)
                showOnboard = false
            }
        )
    }

    editingVt?.let { vt ->
        if (claims.role == UserRole.DISTRICT_ADMIN) {
            var payStatus by remember { mutableStateOf(vt.payrollStatus) }
            var month by remember { mutableStateOf(vt.lastPaidMonth.ifBlank { "2026-12" }) }
            var score by remember { mutableStateOf(vt.performanceScore.toString()) }
            AlertDialog(
                onDismissRequest = { editingVt = null },
                title = { Text("Update Payroll & Performance") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SimpleDropdownField("Payroll Status", payStatus, listOf("PAID" to "PAID", "PROCESSING" to "PROCESSING", "PENDING" to "PENDING"), { payStatus = it })
                        OutlinedTextField(value = month, onValueChange = { month = it }, label = { Text("Last Paid Month (YYYY-MM)") })
                        OutlinedTextField(value = score, onValueChange = { score = it.filter(Char::isDigit) }, label = { Text("Performance Score (0-100)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        viewModel.updateVtPayroll(vt.id, payStatus, month, score.toLongOrNull() ?: vt.performanceScore)
                        editingVt = null
                    }) { Text("Save") }
                },
                dismissButton = { TextButton(onClick = { editingVt = null }) { Text("Cancel") } }
            )
        } else {
            var qual by remember { mutableStateOf(vt.qualification) }
            var indStatus by remember { mutableStateOf(vt.inductionStatus) }
            var certRef by remember { mutableStateOf(vt.inductionCertUrl) }
            AlertDialog(
                onDismissRequest = { editingVt = null },
                title = { Text("Update Qualification & Induction") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = qual, onValueChange = { qual = it }, label = { Text("Qualification") })
                        SimpleDropdownField("Induction Training", indStatus, listOf("COMPLETED" to "COMPLETED", "IN_PROGRESS" to "IN_PROGRESS", "PENDING" to "PENDING"), { indStatus = it })
                        OutlinedTextField(value = certRef, onValueChange = { certRef = it }, label = { Text("Certificate Ref / URL") })
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        viewModel.updateVtInduction(vt, qual, indStatus, certRef)
                        editingVt = null
                    }) { Text("Save") }
                },
                dismissButton = { TextButton(onClick = { editingVt = null }) { Text("Cancel") } }
            )
        }
    }

    relievingVt?.let { vt ->
        var reason by remember { mutableStateOf("") }
        var relDate by remember { mutableStateOf(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())) }
        AlertDialog(
            onDismissRequest = { relievingVt = null },
            title = { Text("Relieve ${vt.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This revokes active posting and deactivates their UDISE+Mobile login.", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = relDate, onValueChange = { relDate = it }, label = { Text("Relieving Date") })
                    OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Reason") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.relieveVt(vt, reason.ifBlank { "Resignation / Transfer" }, relDate)
                    relievingVt = null
                }) { Text("Confirm Relieve") }
            },
            dismissButton = { TextButton(onClick = { relievingVt = null }) { Text("Cancel") } }
        )
    }
}

@SuppressLint("MissingPermission")
@Composable
private fun VtAttendanceTab(
    claims: SessionTokenClaims,
    vts: List<VocationalTrainer>,
    records: List<VtAttendance>,
    viewModel: VocationalViewModel
) {
    val context = LocalContext.current
    var status by remember { mutableStateOf("PRESENT") }
    var capturedLat by remember { mutableDoubleStateOf(20.6350) }
    var capturedLng by remember { mutableDoubleStateOf(82.0610) }
    var selfieCaptured by remember { mutableStateOf(false) }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        selfieCaptured = bmp != null
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { perms ->
        val locGranted = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true || perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (locGranted) {
            runCatching {
                LocationServices.getFusedLocationProviderClient(context).lastLocation.addOnSuccessListener { loc ->
                    if (loc != null) {
                        capturedLat = loc.latitude
                        capturedLng = loc.longitude
                    }
                }
            }
        }
        if (perms[Manifest.permission.CAMERA] == true) {
            cameraLauncher.launch(null)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (claims.role == UserRole.VT) {
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Daily Geofenced + Selfie Check-In", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        SimpleDropdownField("Duty Status", status, listOf("PRESENT" to "PRESENT", "LEAVE" to "LEAVE", "OFFICIAL_DUTY" to "OFFICIAL_DUTY"), { status = it })
                        Text(
                            "GPS: ${"%.4f".format(capturedLat)}, ${"%.4f".format(capturedLng)} • Selfie: ${if (selfieCaptured) "Captured" else "Ready"}",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    val hasCam = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                                    val hasLoc = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                                    if (!hasCam || !hasLoc) {
                                        permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION))
                                    } else {
                                        LocationServices.getFusedLocationProviderClient(context).lastLocation.addOnSuccessListener { loc ->
                                            if (loc != null) {
                                                capturedLat = loc.latitude
                                                capturedLng = loc.longitude
                                            }
                                        }
                                        cameraLauncher.launch(null)
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("GPS & Selfie")
                            }
                            Button(
                                onClick = {
                                    val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                                    val month = SimpleDateFormat("yyyy-MM", Locale.US).format(Date())
                                    val time = SimpleDateFormat("HH:mm", Locale.US).format(Date())
                                    viewModel.checkInVt(vts.firstOrNull(), today, month, status, time, capturedLat, capturedLng, if (selfieCaptured) "selfie_cam_${today}" else "gps_check_${today}")
                                },
                                modifier = Modifier.weight(1f).testTag("vt_checkin_button")
                            ) {
                                Text("Check In Now")
                            }
                        }
                    }
                }
            }
        }
        if (records.isEmpty()) {
            item { EmptyStateView("No Attendance Logs Yet", "VT daily check-in logs appear here for Principal & District verification.") }
        }
        items(records, key = { it.id }) { rec ->
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("${rec.vtName} (${rec.tradeId})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        StatusBadge(rec.verificationStatus, statusToneFor(rec.verificationStatus))
                    }
                    Text("${rec.dateKey} • ${rec.status} • In: ${rec.checkInTime} ${if (rec.checkOutTime.isNotBlank()) "Out: ${rec.checkOutTime}" else ""}", style = MaterialTheme.typography.bodySmall)
                    Text("GPS: ${"%.4f".format(rec.latitude)}, ${"%.4f".format(rec.longitude)}", style = MaterialTheme.typography.labelSmall)
                    if (rec.remarks.isNotBlank()) {
                        Text("Remarks: ${rec.remarks}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (claims.role == UserRole.VT && rec.checkOutTime.isBlank()) {
                            OutlinedButton(onClick = {
                                val time = SimpleDateFormat("HH:mm", Locale.US).format(Date())
                                viewModel.checkOutVt(rec, time)
                            }) { Text("Check Out") }
                        }
                        if ((claims.role == UserRole.PRINCIPAL || claims.role == UserRole.DISTRICT_ADMIN) && rec.verificationStatus == "PENDING") {
                            Button(onClick = { viewModel.verifyVtAttendance(rec, "APPROVED", "Verified in school") }) { Text("Approve") }
                            OutlinedButton(onClick = { viewModel.verifyVtAttendance(rec, "FLAGGED", "Location/Timing mismatch") }) { Text("Flag") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivitiesTab(
    claims: SessionTokenClaims,
    schools: List<School>,
    activities: List<TradeActivity>,
    viewModel: VocationalViewModel
) {
    var showAdd by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (activities.isEmpty()) {
                item { EmptyStateView("No Visits or Guest Lectures", "Log industry visits and guest lectures with student count and geo-coordinates.") }
            }
            items(activities, key = { it.id }) { act ->
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(act.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            StatusBadge(act.approvalStatus, statusToneFor(act.approvalStatus))
                        }
                        Text("${act.activityType} • ${act.organizationOrSpeaker}", style = MaterialTheme.typography.bodySmall)
                        Text("${act.activityDate} • Students: ${act.studentCount} • Trade: ${act.tradeId}", style = MaterialTheme.typography.labelSmall)
                        if (claims.role == UserRole.PRINCIPAL && act.approvalStatus == "PENDING") {
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { viewModel.updateActivityStatus(act, "PRINCIPAL_APPROVED", "Approved by Principal") }) { Text("Approve") }
                                OutlinedButton(onClick = { viewModel.updateActivityStatus(act, "REJECTED", "Needs signed attendance") }) { Text("Reject") }
                            }
                        }
                        if (claims.role == UserRole.DISTRICT_ADMIN && (act.approvalStatus == "PRINCIPAL_APPROVED" || act.approvalStatus == "PENDING")) {
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = { viewModel.updateActivityStatus(act, "VERIFIED", "Verified for MIS") }) { Text("Verify for MIS") }
                        }
                    }
                }
            }
        }
        if (claims.role == UserRole.VT) {
            FloatingActionButton(
                onClick = { showAdd = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag("add_activity_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Log Visit/Lecture")
            }
        }
    }

    if (showAdd) {
        var type by remember { mutableStateOf("INDUSTRY_VISIT") }
        var title by remember { mutableStateOf("") }
        var org by remember { mutableStateOf("") }
        var count by remember { mutableStateOf("28") }
        var date by remember { mutableStateOf(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())) }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Log Visit / Guest Lecture") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SimpleDropdownField("Type", type, listOf("INDUSTRY_VISIT" to "Industry Visit", "GUEST_LECTURE" to "Guest Lecture"), { type = it })
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Topic / Visit Title") })
                    OutlinedTextField(value = org, onValueChange = { org = it }, label = { Text("Industry / Speaker Name") })
                    OutlinedTextField(value = date, onValueChange = { date = it }, label = { Text("Date") })
                    OutlinedTextField(value = count, onValueChange = { count = it.filter(Char::isDigit) }, label = { Text("Students Attended") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
            },
            confirmButton = {
                Button(onClick = {
                    val sc = schools.firstOrNull()
                    viewModel.logActivity(
                        TradeActivity(
                            udiseCode = claims.udiseCode ?: sc?.udiseCode ?: "",
                            schoolName = claims.schoolName ?: sc?.schoolName ?: "Govt School",
                            tradeId = claims.tradeId ?: "IT",
                            activityType = type,
                            title = title.ifBlank { "Vocational Exposure Session" },
                            organizationOrSpeaker = org.ifBlank { "Industry Partner" },
                            activityDate = date,
                            studentCount = count.toLongOrNull() ?: 25L,
                            latitude = sc?.latitude ?: 20.635,
                            longitude = sc?.longitude ?: 82.061
                        )
                    )
                    showAdd = false
                }) { Text("Submit") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun AddSchoolDialog(onDismiss: () -> Unit, onSave: (School) -> Unit) {
    var udise by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var block by remember { mutableStateOf("Gariaband") }
    var pName by remember { mutableStateOf("") }
    var pMob by remember { mutableStateOf("") }
    var t1 by remember { mutableStateOf("IT") }
    var t2 by remember { mutableStateOf("AUTOMOBILE") }
    val tradeOpts = TradeCatalog.allTrades.map { it.id to it.name }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Register School & 2 Trades") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = udise, onValueChange = { udise = it.filter(Char::isDigit).take(11) }, label = { Text("UDISE Code (11 digits)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("School Name") })
                OutlinedTextField(value = block, onValueChange = { block = it }, label = { Text("Block") })
                OutlinedTextField(value = pName, onValueChange = { pName = it }, label = { Text("Principal Name") })
                OutlinedTextField(value = pMob, onValueChange = { pMob = it.filter(Char::isDigit).take(10) }, label = { Text("Principal Mobile") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                SimpleDropdownField("Trade 1", TradeCatalog.nameFor(t1), tradeOpts, { t1 = it })
                SimpleDropdownField("Trade 2", TradeCatalog.nameFor(t2), tradeOpts, { t2 = it })
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (udise.length >= 6 && name.isNotBlank() && pMob.length >= 10) {
                        onSave(
                            School(
                                udiseCode = udise,
                                schoolName = name,
                                blockName = block,
                                districtName = "Gariaband",
                                principalName = pName.ifBlank { "Principal" },
                                principalMobile = pMob,
                                trade1Id = t1,
                                trade1Name = TradeCatalog.nameFor(t1),
                                trade2Id = t2,
                                trade2Name = TradeCatalog.nameFor(t2),
                                labStatus = "UNDER_SETUP",
                                latitude = 20.635,
                                longitude = 82.061,
                                totalSanctionedSeats = 120L
                            )
                        )
                    }
                }
            ) { Text("Register") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun OnboardVtDialog(schools: List<School>, onDismiss: () -> Unit, onSave: (VocationalTrainer) -> Unit) {
    var selectedSchool by remember { mutableStateOf(schools.first()) }
    var tradeId by remember { mutableStateOf(selectedSchool.trade1Id) }
    var name by remember { mutableStateOf("") }
    var mobile by remember { mutableStateOf("") }
    var vtp by remember { mutableStateOf("NIIT Foundation") }
    var qual by remember { mutableStateOf("B.Tech / NSQF Certified") }
    var salary by remember { mutableStateOf("22000") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Onboard Vocational Trainer") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SimpleDropdownField(
                    label = "School",
                    selectedText = selectedSchool.schoolName,
                    options = schools.map { it.udiseCode to "${it.schoolName} (${it.udiseCode})" },
                    onSelected = { ud ->
                        selectedSchool = schools.first { it.udiseCode == ud }
                        tradeId = selectedSchool.trade1Id
                    }
                )
                SimpleDropdownField(
                    label = "Trade",
                    selectedText = TradeCatalog.nameFor(tradeId),
                    options = listOf(
                        selectedSchool.trade1Id to selectedSchool.trade1Name,
                        selectedSchool.trade2Id to selectedSchool.trade2Name
                    ),
                    onSelected = { tradeId = it }
                )
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Trainer Name") })
                OutlinedTextField(value = mobile, onValueChange = { mobile = it.filter(Char::isDigit).take(10) }, label = { Text("Mobile (10 digits)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(value = vtp, onValueChange = { vtp = it }, label = { Text("VTP / Company") })
                OutlinedTextField(value = qual, onValueChange = { qual = it }, label = { Text("Qualification") })
                OutlinedTextField(value = salary, onValueChange = { salary = it.filter(Char::isDigit) }, label = { Text("Monthly Salary (INR)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
        },
        confirmButton = {
            Button(onClick = {
                if (name.isNotBlank() && mobile.length >= 10) {
                    onSave(
                        VocationalTrainer(
                            udiseCode = selectedSchool.udiseCode,
                            schoolName = selectedSchool.schoolName,
                            tradeId = tradeId,
                            tradeName = TradeCatalog.nameFor(tradeId),
                            name = name,
                            mobile = mobile,
                            vtpCompany = vtp,
                            qualification = qual,
                            joiningDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()),
                            monthlySalary = salary.toLongOrNull() ?: 22000L,
                            payrollStatus = "PAID",
                            inductionStatus = "IN_PROGRESS",
                            performanceScore = 85L,
                            status = "ACTIVE"
                        )
                    )
                }
            }) { Text("Onboard") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
