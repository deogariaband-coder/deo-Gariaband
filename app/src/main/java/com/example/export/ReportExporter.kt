package com.example.export

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.data.model.*
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class MisReportPayload(
    val title: String,
    val generatedBy: String,
    val roleLabel: String,
    val scopeLabel: String,
    val schools: List<School>,
    val vts: List<VocationalTrainer>,
    val vtAttendance: List<VtAttendance>,
    val students: List<Student>,
    val assessments: List<Assessment>,
    val placements: List<Placement>,
    val equipment: List<EquipmentItem>,
    val maintenanceLogs: List<MaintenanceLog>,
    val grants: List<GrantAllocation>,
    val expenses: List<ExpenseBill>
)

data class ExportedFileResult(
    val file: File,
    val uri: Uri,
    val mimeType: String,
    val sizeBytes: Long
)

object ReportExporter {

    private fun reportsDir(context: Context): File =
        File(context.cacheDir, "reports").apply { mkdirs() }

    private fun fileStamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    private fun displayTime(): String =
        SimpleDateFormat("dd MMM yyyy HH:mm", Locale.US).format(Date())

    fun exportPdf(context: Context, payload: MisReportPayload): ExportedFileResult {
        val file = File(reportsDir(context), "Vocational_MIS_Report_${fileStamp()}.pdf")
        val doc = PdfDocument()

        val pageWidth = 595
        val pageHeight = 842
        val margin = 36f
        val contentWidth = pageWidth - margin * 2

        val headerBg = Paint().apply { color = Color.rgb(15, 45, 74) }
        val accentPaint = Paint().apply { color = Color.rgb(217, 119, 6) }
        val titlePaint = Paint().apply {
            color = Color.WHITE
            textSize = 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subHeaderPaint = Paint().apply {
            color = Color.rgb(219, 234, 254)
            textSize = 9.5f
        }
        val sectionPaint = Paint().apply {
            color = Color.rgb(15, 45, 74)
            textSize = 11.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val rowBoldPaint = Paint().apply {
            color = Color.rgb(30, 41, 59)
            textSize = 8.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val rowPaint = Paint().apply {
            color = Color.rgb(51, 65, 85)
            textSize = 8.2f
        }
        val linePaint = Paint().apply {
            color = Color.rgb(203, 213, 225)
            strokeWidth = 0.8f
        }

        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var canvas = page.canvas
        var y = 0f

        fun drawBanner() {
            canvas.drawRect(0f, 0f, pageWidth.toFloat(), 74f, headerBg)
            canvas.drawRect(0f, 70f, pageWidth.toFloat(), 74f, accentPaint)
            canvas.drawText(payload.title, margin, 28f, titlePaint)
            canvas.drawText(
                "Generated: ${displayTime()} | By: ${payload.generatedBy} (${payload.roleLabel})",
                margin,
                46f,
                subHeaderPaint
            )
            canvas.drawText("Scope: ${payload.scopeLabel}", margin, 60f, subHeaderPaint)
            y = 96f
        }

        fun ensureSpace(needed: Float) {
            if (y + needed > pageHeight - 36f) {
                doc.finishPage(page)
                pageNum += 1
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                canvas = page.canvas
                drawBanner()
            }
        }

        fun drawSection(heading: String) {
            ensureSpace(34f)
            canvas.drawText(heading, margin, y, sectionPaint)
            y += 5f
            canvas.drawLine(margin, y, margin + contentWidth, y, linePaint)
            y += 14f
        }

        fun drawLine(text: String, bold: Boolean = false) {
            ensureSpace(15f)
            canvas.drawText(text.take(96), margin, y, if (bold) rowBoldPaint else rowPaint)
            y += 13.5f
        }

        drawBanner()

        // 1. KPI Summary
        val totalGrant = payload.grants.sumOf { it.sanctionedAmount }
        val totalSpent = payload.grants.sumOf { it.spentAmount }
        val passCount = payload.assessments.count { it.resultStatus == "PASS" }
        drawSection("1. EXECUTIVE SUMMARY")
        drawLine("Schools: ${payload.schools.size}  |  Active VTs: ${payload.vts.count { it.status == "ACTIVE" }}/${payload.vts.size}  |  Enrolled Students: ${payload.students.count { it.status == "ENROLLED" }}")
        drawLine("VT Attendance Records: ${payload.vtAttendance.size}  |  Assessments Passed: $passCount/${payload.assessments.size}  |  Placements: ${payload.placements.size}")
        drawLine("Equipment Units: ${payload.equipment.sumOf { it.quantity }} (Working: ${payload.equipment.sumOf { it.workingCount }})  |  Open Maintenance: ${payload.maintenanceLogs.count { it.status != "RESOLVED" }}")
        drawLine("Grants Sanctioned: Rs.$totalGrant  |  Utilized: Rs.$totalSpent  |  Verified Bills: ${payload.expenses.count { it.approvalStatus == "VERIFIED" }}/${payload.expenses.size}")
        y += 8f

        // 2. Schools & Trades
        drawSection("2. SCHOOLS & ALLOTTED TRADES (${payload.schools.size})")
        drawLine("UDISE | School Name | Trade 1 | Trade 2 | Lab Status", bold = true)
        payload.schools.forEach { s ->
            drawLine("${s.udiseCode} | ${s.schoolName.take(26)} | ${s.trade1Id} | ${s.trade2Id} | ${s.labStatus}")
        }
        y += 6f

        // 3. VT HR & Payroll
        drawSection("3. VOCATIONAL TRAINERS & PAYROLL (${payload.vts.size})")
        drawLine("Name | School/Trade | VTP | Salary | Payroll | Induction | Score", bold = true)
        payload.vts.forEach { v ->
            drawLine("${v.name.take(18)} | ${v.udiseCode.takeLast(5)}-${v.tradeId} | ${v.vtpCompany.take(14)} | Rs.${v.monthlySalary} | ${v.payrollStatus} | ${v.inductionStatus} | ${v.performanceScore}%")
        }
        y += 6f

        // 4. Students & Attendance
        drawSection("4. STUDENT ENROLLMENT & ATTENDANCE (${payload.students.size})")
        drawLine("Roll | Name | Class | Trade | Status | Attendance %", bold = true)
        payload.students.take(40).forEach { st ->
            drawLine("${st.rollNumber} | ${st.name.take(22)} | Cl-${st.studentClass} | ${st.tradeId} | ${st.status} | ${st.attendancePercent()}% (${st.daysPresent}/${st.totalWorkingDays})")
        }
        y += 6f

        // 5. Assessments & Placements
        drawSection("5. SSC ASSESSMENTS & PLACEMENTS (${payload.assessments.size})")
        drawLine("Student | Class/Trade | Theory+Practical=Total | Grade | Status | Cert", bold = true)
        payload.assessments.take(35).forEach { a ->
            drawLine("${a.studentName.take(20)} | Cl-${a.studentClass}/${a.tradeId} | ${a.theoryMarks}+${a.practicalMarks}=${a.totalMarks} | ${a.grade} | ${a.resultStatus} | ${a.certificateNo.ifBlank { "-" }}")
        }
        if (payload.placements.isNotEmpty()) {
            drawLine("Placements:", bold = true)
            payload.placements.forEach { p ->
                drawLine("  ${p.studentName} (${p.tradeId}) -> ${p.outcomeType} @ ${p.employerOrInstitute} (Rs.${p.monthlySalary}/mo)")
            }
        }
        y += 6f

        // 6. Lab Equipment & Maintenance
        drawSection("6. LAB EQUIPMENT & MAINTENANCE (${payload.equipment.size})")
        drawLine("Asset | Item | Trade | Working/Total | Condition | Unit Cost", bold = true)
        payload.equipment.forEach { eq ->
            drawLine("${eq.assetCode} | ${eq.itemName.take(24)} | ${eq.tradeId} | ${eq.workingCount}/${eq.quantity} | ${eq.condition} | Rs.${eq.unitCost}")
        }
        payload.maintenanceLogs.forEach { m ->
            drawLine("  Maint [${m.status}] ${m.itemName}: ${m.issueDescription.take(40)} (Cost Rs.${m.costIncurred})")
        }
        y += 6f

        // 7. Financial Grants & Expenses
        drawSection("7. GRANTS & EXPENDITURE VERIFICATION")
        drawLine("UDISE | FY | Head | Sanctioned | Spent | Balance", bold = true)
        payload.grants.forEach { g ->
            drawLine("${g.udiseCode} | ${g.financialYear} | ${g.head} | Rs.${g.sanctionedAmount} | Rs.${g.spentAmount} | Rs.${g.balance()}")
        }
        drawLine("Bills/Vouchers (${payload.expenses.size}):", bold = true)
        payload.expenses.forEach { e ->
            drawLine("  ${e.invoiceNumber} | ${e.vendorName.take(20)} | ${e.tradeId} | Rs.${e.amount} | ${e.approvalStatus}")
        }

        doc.finishPage(page)
        FileOutputStream(file).use { out -> doc.writeTo(out) }
        doc.close()

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return ExportedFileResult(file, uri, "application/pdf", file.length())
    }

    fun exportExcel(context: Context, payload: MisReportPayload): ExportedFileResult {
        val file = File(reportsDir(context), "Vocational_MIS_Report_${fileStamp()}.xlsx")

        val sheets = listOf(
            "Summary" to buildList {
                add(listOf("Vocational Education MIS Export", payload.title))
                add(listOf("Generated At", displayTime()))
                add(listOf("Generated By", "${payload.generatedBy} (${payload.roleLabel})"))
                add(listOf("Scope", payload.scopeLabel))
                add(listOf("Total Schools", payload.schools.size.toString()))
                add(listOf("Total VTs", payload.vts.size.toString()))
                add(listOf("Total Students", payload.students.size.toString()))
                add(listOf("Total Assessments", payload.assessments.size.toString()))
                add(listOf("Total Placements", payload.placements.size.toString()))
                add(listOf("Equipment Items", payload.equipment.size.toString()))
                add(listOf("Sanctioned Grants (INR)", payload.grants.sumOf { it.sanctionedAmount }.toString()))
                add(listOf("Spent Amount (INR)", payload.grants.sumOf { it.spentAmount }.toString()))
            },
            "Schools" to buildList {
                add(listOf("UDISE Code", "School Name", "Block", "District", "Principal", "Mobile", "Trade 1", "Trade 2", "Lab Status", "Seats"))
                payload.schools.forEach {
                    add(listOf(it.udiseCode, it.schoolName, it.blockName, it.districtName, it.principalName, it.principalMobile, it.trade1Name, it.trade2Name, it.labStatus, it.totalSanctionedSeats.toString()))
                }
            },
            "VT_HR_Payroll" to buildList {
                add(listOf("UDISE", "School", "Trade", "VT Name", "Mobile", "VTP Company", "Qualification", "Joining Date", "Monthly Salary", "Payroll Status", "Induction", "Performance %", "Status"))
                payload.vts.forEach {
                    add(listOf(it.udiseCode, it.schoolName, it.tradeName, it.name, it.mobile, it.vtpCompany, it.qualification, it.joiningDate, it.monthlySalary.toString(), it.payrollStatus, it.inductionStatus, it.performanceScore.toString(), it.status))
                }
            },
            "Students" to buildList {
                add(listOf("UDISE", "Trade", "Roll No", "Student Name", "Father Name", "Class", "Gender", "Category", "Year", "Status", "Days Present", "Working Days", "Attendance %"))
                payload.students.forEach {
                    add(listOf(it.udiseCode, it.tradeId, it.rollNumber, it.name, it.fatherName, it.studentClass, it.gender, it.category, it.academicYear, it.status, it.daysPresent.toString(), it.totalWorkingDays.toString(), "${it.attendancePercent()}%"))
                }
            },
            "Assessments" to buildList {
                add(listOf("UDISE", "Trade", "Student", "Class", "SSC", "Theory", "Practical", "Total", "Grade", "Result", "Certificate No"))
                payload.assessments.forEach {
                    add(listOf(it.udiseCode, it.tradeId, it.studentName, it.studentClass, it.sscName, it.theoryMarks.toString(), it.practicalMarks.toString(), it.totalMarks.toString(), it.grade, it.resultStatus, it.certificateNo))
                }
            },
            "Equipment" to buildList {
                add(listOf("UDISE", "Trade", "Asset Code", "Item Name", "Category", "Total Qty", "Working Qty", "Unit Cost", "Condition", "Purchase Year"))
                payload.equipment.forEach {
                    add(listOf(it.udiseCode, it.tradeId, it.assetCode, it.itemName, it.category, it.quantity.toString(), it.workingCount.toString(), it.unitCost.toString(), it.condition, it.purchaseYear))
                }
            },
            "Finance" to buildList {
                add(listOf("Type", "UDISE", "School", "Trade/FY", "Head", "Invoice/Ref", "Vendor", "Amount (INR)", "Status"))
                payload.grants.forEach {
                    add(listOf("GRANT", it.udiseCode, it.schoolName, it.financialYear, it.head, "-", "District Sanction", it.sanctionedAmount.toString(), "Spent: ${it.spentAmount}"))
                }
                payload.expenses.forEach {
                    add(listOf("EXPENSE", it.udiseCode, it.schoolName, it.tradeId, it.head, it.invoiceNumber, it.vendorName, it.amount.toString(), it.approvalStatus))
                }
            }
        )

        writeXlsxWorkbook(file, sheets)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return ExportedFileResult(
            file = file,
            uri = uri,
            mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            sizeBytes = file.length()
        )
    }

    fun launchShareIntent(context: Context, result: ExportedFileResult, title: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = result.mimeType
            putExtra(Intent.EXTRA_STREAM, result.uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share or Save $title").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // --- Pure Kotlin Standards-Compliant OOXML (.xlsx) Writer ---

    private fun writeXlsxWorkbook(file: File, sheets: List<Pair<String, List<List<String>>>>) {
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            fun addEntry(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }

            val sheetOverrides = sheets.indices.joinToString("\n") { i ->
                """  <Override PartName="/xl/worksheets/sheet${i + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>"""
            }
            addEntry(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
$sheetOverrides
</Types>"""
            )

            addEntry(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""
            )

            val sheetTags = sheets.mapIndexed { idx, (name, _) ->
                """    <sheet name="${xmlEsc(name.take(31))}" sheetId="${idx + 1}" r:id="rId${idx + 1}"/>"""
            }.joinToString("\n")

            addEntry(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
$sheetTags
  </sheets>
</workbook>"""
            )

            val sheetRels = sheets.indices.joinToString("\n") { i ->
                """  <Relationship Id="rId${i + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${i + 1}.xml"/>"""
            }
            addEntry(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
$sheetRels
  <Relationship Id="rId${sheets.size + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""
            )

            addEntry(
                "xl/styles.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <fonts count="2">
    <font><sz val="11"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
  </fonts>
  <fills count="3">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF0F2D4A"/></patternFill></fill>
  </fills>
  <borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
  <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
  <cellXfs count="2">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
    <xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/>
  </cellXfs>
</styleSheet>"""
            )

            sheets.forEachIndexed { idx, (_, rows) ->
                val rowsXml = StringBuilder()
                rows.forEachIndexed { rIdx, cols ->
                    val rowNum = rIdx + 1
                    val styleAttr = if (rIdx == 0) """ s="1"""" else ""
                    rowsXml.append("""    <row r="$rowNum">""")
                    cols.forEachIndexed { cIdx, cellVal ->
                        val ref = "${colLetter(cIdx)}$rowNum"
                        val numVal = cellVal.toLongOrNull()
                        if (rIdx > 0 && numVal != null) {
                            rowsXml.append("""<c r="$ref"><v>$numVal</v></c>""")
                        } else {
                            rowsXml.append("""<c r="$ref" t="inlineStr"$styleAttr><is><t>${xmlEsc(cellVal)}</t></is></c>""")
                        }
                    }
                    rowsXml.append("</row>\n")
                }
                addEntry(
                    "xl/worksheets/sheet${idx + 1}.xml",
                    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <sheetData>
$rowsXml  </sheetData>
</worksheet>"""
                )
            }
        }
    }

    private fun colLetter(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (n >= 0) {
            sb.insert(0, ('A' + (n % 26)))
            n = n / 26 - 1
        }
        return sb.toString()
    }

    private fun xmlEsc(raw: String): String =
        raw.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
}
