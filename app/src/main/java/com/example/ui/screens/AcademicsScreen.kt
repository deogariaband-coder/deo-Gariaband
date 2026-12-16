package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.firebase.RbacPolicyGuard
import com.example.data.model.*
import com.example.ui.viewmodel.UiState
import com.example.ui.viewmodel.VocationalViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AcademicsScreen(viewModel: VocationalViewModel) {
    val claims = viewModel.claims
    val schools = (viewModel.schoolsState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val students = (viewModel.studentsState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val attLogs = (viewModel.studentAttendanceState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val assessments = (viewModel.assessmentsState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()
    val placements = (viewModel.placementsState.collectAsStateWithLifecycle().value as? UiState.Success)?.data.orEmpty()

    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Enrollment", "Roll-Call", "Grades", "Placements")

    Column(modifier = Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = selectedTab) {
            tabs.forEachIndexed { idx, title ->
                Tab(selected = selectedTab == idx, onClick = { selectedTab = idx }, text = { Text(title, maxLines = 1) })
            }
        }
        when (selectedTab) {
            0 -> EnrollmentTab(claims, schools, students, viewModel)
            1 -> StudentRollTab(claims, schools, students, attLogs, viewModel)
            2 -> AssessmentsTab(claims, students, assessments, viewModel)
            3 -> PlacementsTab(claims, students, placements, viewModel)
        }
    }
}

@Composable
private fun EnrollmentTab(
    claims: SessionTokenClaims,
    schools: List<School>,
    students: List<Student>,
    viewModel: VocationalViewModel
) {
    var classFilter by remember { mutableStateOf("ALL") }
    var showEnrollDialog by remember { mutableStateOf(false) }

    val filtered = remember(students, classFilter) {
        if (classFilter == "ALL") students else students.filter { it.studentClass == classFilter }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("ALL", "9", "10", "11", "12").forEach { cls ->
                        FilterChip(
                            selected = classFilter == cls,
                            onClick = { classFilter = cls },
                            label = { Text(if (cls == "ALL") "All" else "Cl $cls") }
                        )
                    }
                }
            }
            if (filtered.isEmpty()) {
                item { EmptyStateView("No Students Enrolled", "Trade-wise enrolled students appear here.") }
            }
            items(filtered, key = { it.id }) { st ->
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("${st.rollNumber} • ${st.name}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            StatusBadge(st.status, statusToneFor(st.status))
                        }
                        Text("Class ${st.studentClass} • ${st.tradeName} • ${st.schoolName}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        Text("S/o D/o ${st.fatherName} • ${st.gender} / ${st.category} • Att: ${st.attendancePercent()}% (${st.daysPresent}/${st.totalWorkingDays})", style = MaterialTheme.typography.bodySmall)
                        if (RbacPolicyGuard.canCreateOrEditStudents(claims) && st.status == "ENROLLED") {
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { viewModel.updateStudentStatus(st, "PASSED") }) { Text("Mark Passed") }
                                OutlinedButton(onClick = { viewModel.updateStudentStatus(st, "DROPPED_OUT") }) { Text("Dropout") }
                            }
                        }
                    }
                }
            }
        }
        if (RbacPolicyGuard.canCreateOrEditStudents(claims) && (schools.isNotEmpty() || claims.udiseCode != null)) {
            FloatingActionButton(
                onClick = { showEnrollDialog = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag("enroll_student_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Enroll Student")
            }
        }
    }

    if (showEnrollDialog) {
        EnrollStudentDialog(
            claims = claims,
            schools = schools,
            onDismiss = { showEnrollDialog = false },
            onSave = { st ->
                viewModel.enrollStudent(st)
                showEnrollDialog = false
            }
        )
    }
}

@Composable
private fun StudentRollTab(
    claims: SessionTokenClaims,
    schools: List<School>,
    students: List<Student>,
    logs: List<StudentAttendanceLog>,
    viewModel: VocationalViewModel
) {
    var selectedClass by remember { mutableStateOf("10") }
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val activeStudents = remember(students, selectedClass) {
        students.filter { it.studentClass == selectedClass && it.status == "ENROLLED" }
    }
    var presentIds by remember(activeStudents) { mutableStateOf(activeStudents.map { it.id }.toSet()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("9", "10", "11", "12").forEach { cls ->
                    FilterChip(selected = selectedClass == cls, onClick = { selectedClass = cls }, label = { Text("Class $cls") })
                }
            }
        }
        if (RbacPolicyGuard.canCreateOrEditStudents(claims) && activeStudents.isNotEmpty()) {
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Daily Roll-Call ($today • Class $selectedClass)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        activeStudents.forEach { st ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("${st.rollNumber} • ${st.name}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                Checkbox(
                                    checked = st.id in presentIds,
                                    onCheckedChange = { checked ->
                                        presentIds = if (checked) presentIds + st.id else presentIds - st.id
                                    }
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = {
                                val udise = claims.udiseCode ?: activeStudents.first().udiseCode
                                val trade = claims.tradeId ?: activeStudents.first().tradeId
                                viewModel.markStudentRoll(udise, trade, selectedClass, today, activeStudents, presentIds)
                            },
                            modifier = Modifier.fillMaxWidth().testTag("submit_roll_button")
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Submit Roll (${presentIds.size}/${activeStudents.size} Present)")
                        }
                    }
                }
            }
        }
        item {
            Text("Recent Attendance Registers (${logs.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }
        items(logs, key = { it.id }) { log ->
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(12.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("${log.dateKey} • Class ${log.studentClass} (${log.tradeId})", style = MaterialTheme.typography.titleSmall)
                        Text("Marked by ${log.markedByName}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    StatusBadge("${log.presentCount}/${log.totalCount} Present", BadgeTone.SUCCESS)
                }
            }
        }
    }
}

@Composable
private fun AssessmentsTab(
    claims: SessionTokenClaims,
    students: List<Student>,
    assessments: List<Assessment>,
    viewModel: VocationalViewModel
) {
    var showAdd by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (assessments.isEmpty()) {
                item { EmptyStateView("No Assessments Recorded", "Submit SSC theory & practical marks and grades.") }
            }
            items(assessments, key = { it.id }) { asmt ->
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("${asmt.studentName} (Cl ${asmt.studentClass})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            StatusBadge("${asmt.resultStatus} • Grade ${asmt.grade}", statusToneFor(asmt.resultStatus))
                        }
                        Text("${asmt.sscName} • ${asmt.tradeId}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        Text("Theory: ${asmt.theoryMarks}/100  |  Practical: ${asmt.practicalMarks}/100  |  Total: ${asmt.totalMarks}/200", style = MaterialTheme.typography.labelMedium)
                        if (asmt.certificateNo.isNotBlank()) {
                            Text("Cert No: ${asmt.certificateNo}", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
        if (RbacPolicyGuard.canCreateOrEditStudents(claims) && students.isNotEmpty()) {
            FloatingActionButton(
                onClick = { showAdd = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag("add_assessment_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add Assessment")
            }
        }
    }

    if (showAdd && students.isNotEmpty()) {
        var selectedStudent by remember { mutableStateOf(students.first()) }
        var theory by remember { mutableStateOf("72") }
        var practical by remember { mutableStateOf("84") }
        var certNo by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Submit SSC Marks & Grade") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SimpleDropdownField(
                        label = "Student",
                        selectedText = "${selectedStudent.name} (${selectedStudent.tradeId})",
                        options = students.map { it.id to "${it.rollNumber} • ${it.name}" },
                        onSelected = { id -> selectedStudent = students.first { it.id == id } }
                    )
                    OutlinedTextField(value = theory, onValueChange = { theory = it.filter(Char::isDigit) }, label = { Text("Theory Marks (0-100)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(value = practical, onValueChange = { practical = it.filter(Char::isDigit) }, label = { Text("Practical Marks (0-100)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(value = certNo, onValueChange = { certNo = it }, label = { Text("Certificate Number (Optional)") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    val th = (theory.toLongOrNull() ?: 0L).coerceIn(0L, 100L)
                    val pr = (practical.toLongOrNull() ?: 0L).coerceIn(0L, 100L)
                    val tot = th + pr
                    val grade = when {
                        tot >= 160 -> "A+"
                        tot >= 130 -> "A"
                        tot >= 100 -> "B"
                        tot >= 70 -> "C"
                        else -> "FAIL"
                    }
                    val status = if (tot >= 70) "PASS" else "FAIL"
                    viewModel.submitAssessment(
                        Assessment(
                            udiseCode = selectedStudent.udiseCode,
                            tradeId = selectedStudent.tradeId,
                            studentId = selectedStudent.id,
                            studentName = selectedStudent.name,
                            studentClass = selectedStudent.studentClass,
                            sscName = TradeCatalog.sscFor(selectedStudent.tradeId),
                            academicYear = selectedStudent.academicYear,
                            theoryMarks = th,
                            practicalMarks = pr,
                            totalMarks = tot,
                            grade = grade,
                            resultStatus = status,
                            certificateNo = certNo
                        )
                    )
                    showAdd = false
                }) { Text("Save Marks") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun PlacementsTab(
    claims: SessionTokenClaims,
    students: List<Student>,
    placements: List<Placement>,
    viewModel: VocationalViewModel
) {
    var showAdd by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (placements.isEmpty()) {
                item { EmptyStateView("No Placements Logged", "Record Class 12 Wage/Self-Employed, Apprentice, or Higher Ed outcomes.") }
            }
            items(placements, key = { it.id }) { pl ->
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(pl.studentName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            StatusBadge(pl.outcomeType, BadgeTone.SUCCESS)
                        }
                        Text("${pl.employerOrInstitute} • Trade: ${pl.tradeId}", style = MaterialTheme.typography.bodySmall)
                        Text("Monthly Stipend/Salary: Rs.${pl.monthlySalary}", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        if (RbacPolicyGuard.canCreateOrEditStudents(claims) && students.isNotEmpty()) {
            FloatingActionButton(
                onClick = { showAdd = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag("add_placement_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Record Placement")
            }
        }
    }

    if (showAdd && students.isNotEmpty()) {
        var selectedStudent by remember { mutableStateOf(students.first()) }
        var outcome by remember { mutableStateOf("WAGE_EMPLOYED") }
        var employer by remember { mutableStateOf("") }
        var salary by remember { mutableStateOf("14000") }

        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Record Post-School Placement") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SimpleDropdownField(
                        label = "Student",
                        selectedText = selectedStudent.name,
                        options = students.map { it.id to "${it.rollNumber} • ${it.name}" },
                        onSelected = { id -> selectedStudent = students.first { it.id == id } }
                    )
                    SimpleDropdownField(
                        label = "Outcome",
                        selectedText = outcome,
                        options = listOf("WAGE_EMPLOYED" to "Wage Employed", "SELF_EMPLOYED" to "Self Employed", "APPRENTICE" to "Apprenticeship", "HIGHER_ED" to "Higher Education"),
                        onSelected = { outcome = it }
                    )
                    OutlinedTextField(value = employer, onValueChange = { employer = it }, label = { Text("Employer / Institute") })
                    OutlinedTextField(value = salary, onValueChange = { salary = it.filter(Char::isDigit) }, label = { Text("Monthly Salary (INR)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.recordPlacement(
                        Placement(
                            udiseCode = selectedStudent.udiseCode,
                            tradeId = selectedStudent.tradeId,
                            studentId = selectedStudent.id,
                            studentName = selectedStudent.name,
                            outcomeType = outcome,
                            employerOrInstitute = employer.ifBlank { "Regional Employer" },
                            monthlySalary = salary.toLongOrNull() ?: 0L
                        )
                    )
                    showAdd = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun EnrollStudentDialog(
    claims: SessionTokenClaims,
    schools: List<School>,
    onDismiss: () -> Unit,
    onSave: (Student) -> Unit
) {
    val defaultUdise = claims.udiseCode ?: schools.firstOrNull()?.udiseCode ?: ""
    val defaultSchool = claims.schoolName ?: schools.firstOrNull { it.udiseCode == defaultUdise }?.schoolName ?: "Govt School"
    var selectedUdise by remember { mutableStateOf(defaultUdise) }
    var selectedTrade by remember { mutableStateOf(claims.tradeId ?: schools.firstOrNull()?.trade1Id ?: "IT") }
    var roll by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var father by remember { mutableStateOf("") }
    var cls by remember { mutableStateOf("10") }
    var gender by remember { mutableStateOf("MALE") }
    var category by remember { mutableStateOf("OBC") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enroll Vocational Student") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (claims.role == UserRole.DISTRICT_ADMIN && schools.isNotEmpty()) {
                    SimpleDropdownField(
                        label = "School",
                        selectedText = schools.firstOrNull { it.udiseCode == selectedUdise }?.schoolName ?: selectedUdise,
                        options = schools.map { it.udiseCode to it.schoolName },
                        onSelected = { ud ->
                            selectedUdise = ud
                            selectedTrade = schools.first { it.udiseCode == ud }.trade1Id
                        }
                    )
                    val sc = schools.firstOrNull { it.udiseCode == selectedUdise }
                    if (sc != null) {
                        SimpleDropdownField(
                            label = "Trade",
                            selectedText = TradeCatalog.nameFor(selectedTrade),
                            options = listOf(sc.trade1Id to sc.trade1Name, sc.trade2Id to sc.trade2Name),
                            onSelected = { selectedTrade = it }
                        )
                    }
                }
                OutlinedTextField(value = roll, onValueChange = { roll = it }, label = { Text("Roll Number") })
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Student Name") })
                OutlinedTextField(value = father, onValueChange = { father = it }, label = { Text("Father's Name") })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SimpleDropdownField("Class", cls, listOf("9" to "9", "10" to "10", "11" to "11", "12" to "12"), { cls = it }, modifier = Modifier.weight(1f))
                    SimpleDropdownField("Gender", gender, listOf("MALE" to "Male", "FEMALE" to "Female", "OTHER" to "Other"), { gender = it }, modifier = Modifier.weight(1f))
                }
                SimpleDropdownField("Category", category, listOf("GEN" to "GEN", "OBC" to "OBC", "SC" to "SC", "ST" to "ST"), { category = it })
            }
        },
        confirmButton = {
            Button(onClick = {
                if (name.isNotBlank() && roll.isNotBlank()) {
                    val sName = schools.firstOrNull { it.udiseCode == selectedUdise }?.schoolName ?: defaultSchool
                    onSave(
                        Student(
                            udiseCode = selectedUdise,
                            schoolName = sName,
                            tradeId = selectedTrade,
                            tradeName = TradeCatalog.nameFor(selectedTrade),
                            rollNumber = roll,
                            name = name,
                            fatherName = father.ifBlank { "Parent" },
                            gender = gender,
                            category = category,
                            studentClass = cls,
                            academicYear = "2026-27",
                            status = "ENROLLED"
                        )
                    )
                }
            }) { Text("Enroll") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
