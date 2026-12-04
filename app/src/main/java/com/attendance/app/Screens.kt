package com.attendance.app

import android.app.Activity
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun F(label: String, v: String, on: (String) -> Unit) =
    OutlinedTextField(v, on, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth())

@Composable
fun PinDialog(title: String, onSubmit: (String) -> Boolean, onCancel: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var err by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onCancel, title = { Text(title) },
        text = {
            OutlinedTextField(pin, { pin = it; err = false }, singleLine = true, isError = err,
                label = { Text(if (err) "رقم خاطئ" else "الرقم السري") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
        },
        confirmButton = { TextButton({ if (!onSubmit(pin)) err = true }) { Text("تأكيد") } },
        dismissButton = { TextButton(onCancel) { Text("إلغاء") } })
}

// ---------- تسجيل الحضور/الخروج ----------
@Composable
fun PunchScreen(act: FragmentActivity, dao: AttDao, prefs: Prefs) {
    val emps by dao.employees().collectAsState(emptyList())
    val scope = rememberCoroutineScope()
    var sel by remember { mutableStateOf<Employee?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("اختر اسمك", style = MaterialTheme.typography.headlineSmall)
        if (emps.isEmpty()) Text("لا يوجد موظفون. أضفهم من تبويب الموظفون (رقم الإدارة الافتراضي 1234).")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(emps) { e ->
                ElevatedCard(Modifier.fillMaxWidth().clickable { sel = e }) {
                    Text(e.name, Modifier.padding(18.dp), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
    sel?.let { e ->
        PinDialog("الرقم السري - ${e.name}", {
            if (it == e.pin) { sel = null; scope.launch { msg = runPunch(act, dao, prefs, e) }; true } else false
        }, { sel = null })
    }
    msg?.let { AlertDialog(onDismissRequest = { msg = null }, confirmButton = { TextButton({ msg = null }) { Text("حسناً") } }, text = { Text(it) }) }
}

// ---------- لوحة اليوم ----------
@Composable
fun TodayScreen(dao: AttDao) {
    val day = remember { Logic.day(System.currentTimeMillis()) }
    val emps by dao.employees().collectAsState(emptyList())
    val ps by dao.punchesOfDay(day).collectAsState(emptyList())
    var photo by remember { mutableStateOf<String?>(null) }
    val ins = ps.filter { it.type == "IN" }
    val absent = emps.count { e -> ins.none { it.employeeId == e.id } && ps.any { it.employeeId == e.id && it.type == "ABSENT" } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("اليوم $day", style = MaterialTheme.typography.headlineSmall)
        Text("حاضر: ${ins.size}  •  متأخر: ${ins.count { it.lateMin > 0 }}  •  غائب: $absent")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(emps) { e ->
                val mine = ps.filter { it.employeeId == e.id }
                val i = mine.firstOrNull { it.type == "IN" }; val o = mine.firstOrNull { it.type == "OUT" }
                val (text, color) = when {
                    i != null -> "حضر ${Logic.hm(i.time)}" + (if (i.lateMin > 0) " • تأخير ${i.lateMin} د" else "") +
                        (o?.let { " • خرج ${Logic.hm(it.time)}" + if (it.earlyMin > 0) " (مبكر ${it.earlyMin} د)" else "" } ?: "") to
                        (if (i.lateMin > 0) Color(0xFFE65100) else Color(0xFF2E7D32))
                    mine.any { it.type == "ABSENT" } -> "غائب" to Color(0xFFC62828)
                    else -> "لم يسجل بعد" to Color.Gray
                }
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.name, fontWeight = FontWeight.Bold)
                            Text(text, color = color)
                        }
                        (i?.selfie ?: o?.selfie)?.let { path -> TextButton({ photo = path }) { Text("صورة") } }
                    }
                }
            }
        }
    }
    photo?.let { p ->
        val bmp = remember(p) { Selfie.load(p) }
        AlertDialog(onDismissRequest = { photo = null }, confirmButton = { TextButton({ photo = null }) { Text("إغلاق") } },
            text = { if (bmp != null) Image(bmp.asImageBitmap(), null) else Text("تعذّر فتح الصورة") })
    }
}

// ---------- الموظفون ----------
@Composable
fun EmployeesScreen(dao: AttDao) {
    val emps by dao.employees().collectAsState(emptyList())
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<Employee?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ adding = true }) { Text("إضافة موظف") }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(emps) { e ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.name, fontWeight = FontWeight.Bold)
                            Text("${e.phone} • ${Logic.hhmm(e.startMin)} - ${Logic.hhmm(e.endMin)}")
                        }
                        TextButton({ edit = e }) { Text("تعديل") }
                        TextButton({ scope.launch { dao.deactivate(e.id) } }) { Text("إيقاف") }
                    }
                }
            }
        }
    }
    if (adding || edit != null) EmpDialog(edit, { adding = false; edit = null }) { e ->
        scope.launch { dao.saveEmployee(e) }; adding = false; edit = null
    }
}

@Composable
fun EmpDialog(e: Employee?, onClose: () -> Unit, onSave: (Employee) -> Unit) {
    var name by remember { mutableStateOf(e?.name ?: "") }
    var phone by remember { mutableStateOf(e?.phone ?: "") }
    var pin by remember { mutableStateOf(e?.pin ?: "") }
    var start by remember { mutableStateOf(Logic.hhmm(e?.startMin ?: 480)) }
    var end by remember { mutableStateOf(Logic.hhmm(e?.endMin ?: 960)) }
    var grace by remember { mutableStateOf((e?.graceMin ?: 10).toString()) }
    AlertDialog(
        onDismissRequest = onClose, title = { Text(if (e == null) "موظف جديد" else "تعديل موظف") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                F("الاسم", name) { name = it }
                F("رقم الجوال", phone) { phone = it }
                F("الرقم السري (4 أرقام أو أكثر)", pin) { pin = it }
                F("بداية الدوام HH:mm", start) { start = it }
                F("نهاية الدوام HH:mm", end) { end = it }
                F("مهلة السماح (دقائق)", grace) { grace = it }
            }
        },
        confirmButton = {
            TextButton({
                val s = Logic.parseHm(start); val en = Logic.parseHm(end)
                if (name.isNotBlank() && phone.isNotBlank() && pin.length >= 4 && s != null && en != null)
                    onSave(Employee(e?.id ?: 0, name.trim(), phone.trim(), pin, s, en, grace.toIntOrNull() ?: 0))
            }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClose) { Text("إلغاء") } })
}

// ---------- التقارير ----------
@Composable
fun ReportScreen(act: Activity, dao: AttDao) {
    var month by remember { mutableStateOf(SimpleDateFormat("yyyy-MM", Locale.US).format(Date())) }
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("التقرير الشهري", style = MaterialTheme.typography.headlineSmall)
        F("الشهر (yyyy-MM)", month) { month = it }
        Button({
            scope.launch {
                val f = File(act.cacheDir, "attendance-$month.csv").apply { writeText(Logic.csv(dao, month)) }
                val uri = FileProvider.getUriForFile(act, "${act.packageName}.files", f)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/csv"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                act.startActivity(Intent.createChooser(send, "مشاركة التقرير"))
            }
        }) { Text("تصدير ومشاركة (يفتح في Excel)") }
        Text("يُنصح بتصدير التقرير نهاية كل شهر وحفظه كنسخة احتياطية.", style = MaterialTheme.typography.bodySmall)
    }
}

// ---------- الإعدادات ----------
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(p: Prefs) {
    var absent by remember { mutableStateOf(Logic.hhmm(p.absentAt)) }
    var weekend by remember { mutableStateOf(p.weekend) }
    var selfie by remember { mutableStateOf(p.selfie) }
    var pin by remember { mutableStateOf(p.adminPin) }
    var inT by remember { mutableStateOf(p.inTemplate) }
    var outT by remember { mutableStateOf(p.outTemplate) }
    val days = listOf(1 to "الأحد", 2 to "الإثنين", 3 to "الثلاثاء", 4 to "الأربعاء", 5 to "الخميس", 6 to "الجمعة", 7 to "السبت")
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("الإعدادات", style = MaterialTheme.typography.headlineSmall)
        F("وقت اعتبار الغياب HH:mm", absent) { absent = it; Logic.parseHm(it)?.let { m -> p.absentAt = m } }
        Text("أيام العطلة")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            days.forEach { (n, d) ->
                FilterChip(selected = n in weekend, label = { Text(d) }, onClick = {
                    weekend = if (n in weekend) weekend - n else weekend + n; p.weekend = weekend
                })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("التقاط صورة سيلفي مع كل تسجيل", Modifier.weight(1f))
            Switch(selfie, { selfie = it; p.selfie = it })
        }
        F("رقم الإدارة السري (غيّره من 1234)", pin) { pin = it; if (it.length >= 4) p.adminPin = it }
        F("قالب رسالة الحضور", inT) { inT = it; p.inTemplate = it }
        F("قالب رسالة الخروج", outT) { outT = it; p.outTemplate = it }
        Text("المتغيرات: {name} {time} {shift} {note}", style = MaterialTheme.typography.bodySmall)
    }
}
