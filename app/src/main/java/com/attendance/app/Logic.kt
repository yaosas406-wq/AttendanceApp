package com.attendance.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import java.text.SimpleDateFormat
import java.util.*
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    var absentAt: Int
        get() = sp.getInt("absentAt", 600)            // 10:00
        set(v) = sp.edit().putInt("absentAt", v).apply()
    var weekend: Set<Int>
        get() = sp.getString("weekend", "6")!!.split(",").mapNotNull { it.toIntOrNull() }.toSet() // 6 = الجمعة
        set(v) = sp.edit().putString("weekend", v.joinToString(",")).apply()
    var selfie: Boolean
        get() = sp.getBoolean("selfie", true)
        set(v) = sp.edit().putBoolean("selfie", v).apply()
    var adminPin: String
        get() = sp.getString("adminPin", "1234")!!
        set(v) = sp.edit().putString("adminPin", v).apply()
    var inTemplate: String
        get() = sp.getString("inT", "{name}، تم تسجيل حضورك الساعة {time}. موعد دوامك {shift}.{note}")!!
        set(v) = sp.edit().putString("inT", v).apply()
    var outTemplate: String
        get() = sp.getString("outT", "{name}، تم تسجيل خروجك الساعة {time}. موعد انتهاء دوامك {shift}.{note}")!!
        set(v) = sp.edit().putString("outT", v).apply()
}

object Sms {
    /** true = سُلّمت الرسالة لنظام الإرسال (لا يعني التأكد من وصولها) */
    fun send(ctx: Context, phone: String, text: String): Boolean = try {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) false
        else {
            val sm = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java) else @Suppress("DEPRECATION") SmsManager.getDefault()
            sm.sendMultipartTextMessage(phone, null, sm.divideMessage(text), null, null)
            true
        }
    } catch (e: Exception) { false }
}

object Logic {
    fun day(t: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(t))
    fun hm(t: Long): String = SimpleDateFormat("HH:mm", Locale.US).format(Date(t))
    fun minutes(t: Long): Int { val c = Calendar.getInstance(); c.timeInMillis = t; return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE) }
    fun hhmm(m: Int): String = "%02d:%02d".format(Locale.US, m / 60, m % 60)
    fun parseHm(s: String): Int? {
        val p = s.trim().split(":"); if (p.size != 2) return null
        val h = p[0].toIntOrNull() ?: return null; val m = p[1].toIntOrNull() ?: return null
        return if (h in 0..23 && m in 0..59) h * 60 + m else null
    }
    private fun fill(t: String, name: String, time: String, shift: String, note: String) =
        t.replace("{name}", name).replace("{time}", time).replace("{shift}", shift).replace("{note}", note)

    /** يسجل حضور أو خروج الموظف ويرسل SMS. يرجع نص يُعرض على الشاشة. */
    suspend fun punch(ctx: Context, dao: AttDao, p: Prefs, e: Employee, selfie: String?): String {
        val now = System.currentTimeMillis(); val d = day(now); val m = minutes(now)
        val today = dao.punchesFor(e.id, d)
        if (today.any { it.type == "OUT" }) return "${e.name}، سبق تسجيل حضورك وخروجك اليوم."
        val sms: String
        if (today.none { it.type == "IN" }) {
            val late = if (m > e.startMin + e.graceMin) m - e.startMin else 0
            dao.addPunch(Punch(employeeId = e.id, time = now, type = "IN", lateMin = late, selfie = selfie, day = d))
            sms = fill(p.inTemplate, e.name, hm(now), hhmm(e.startMin), if (late > 0) " (تأخير $late د)" else "")
        } else {
            val early = (e.endMin - m).coerceAtLeast(0)
            dao.addPunch(Punch(employeeId = e.id, time = now, type = "OUT", earlyMin = early, selfie = selfie, day = d))
            sms = fill(p.outTemplate, e.name, hm(now), hhmm(e.endMin), if (early > 0) " (خروج مبكر $early د)" else "")
        }
        val sent = Sms.send(ctx, e.phone, sms)
        return sms + if (sent) "\n\n✓ أُرسلت رسالة SMS" else "\n\n⚠ تعذّر إرسال SMS (تحقق من الصلاحية والشريحة)"
    }

    suspend fun csv(dao: AttDao, month: String): String {
        val emps = dao.employeesNow().associateBy { it.id }
        val sb = StringBuilder("\uFEFFالموظف,التاريخ,الحالة,الحضور,الخروج,تأخير (د),خروج مبكر (د)\n")
        dao.punchesOfMonth(month).groupBy { it.employeeId to it.day }.toList()
            .sortedWith(compareBy({ it.first.second }, { emps[it.first.first]?.name ?: "" }))
            .forEach { (k, list) ->
                val e = emps[k.first] ?: return@forEach
                val i = list.firstOrNull { it.type == "IN" }; val o = list.firstOrNull { it.type == "OUT" }
                val status = when { i == null -> "غياب"; i.lateMin > 0 -> "تأخير"; else -> "حاضر" }
                sb.append("\"${e.name}\",${k.second},$status,${i?.let { hm(it.time) } ?: ""},${o?.let { hm(it.time) } ?: ""},${i?.lateMin ?: 0},${o?.earlyMin ?: 0}\n")
            }
        return sb.toString()
    }
}

/** تأكيد البصمة ثم صورة السيلفي ثم التسجيل */
suspend fun runPunch(act: FragmentActivity, dao: AttDao, prefs: Prefs, e: Employee): String {
    val ok = suspendCoroutine<Boolean> { c -> Bio.auth(act, { c.resume(true) }, { c.resume(false) }) }
    if (!ok) return "لم يتم تأكيد البصمة، لم يُسجَّل شيء."
    val camOk = ContextCompat.checkSelfPermission(act, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    val selfie = if (prefs.selfie && camOk) Selfie.capture(act) else null
    return Logic.punch(act, dao, prefs, e, selfie)
}

/** يعمل كل 15 دقيقة: بعد وقت الغياب يسجل غياب من لم يسجل ويرسل له SMS */
class AbsentWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val dao = Db.get(applicationContext).dao(); val prefs = Prefs(applicationContext)
        val now = System.currentTimeMillis()
        if (Calendar.getInstance().get(Calendar.DAY_OF_WEEK) in prefs.weekend) return Result.success()
        if (Logic.minutes(now) < prefs.absentAt) return Result.success()
        val d = Logic.day(now)
        dao.employeesNow().forEach { e ->
            if (dao.punchesFor(e.id, d).isEmpty()) {
                dao.addPunch(Punch(employeeId = e.id, time = now, type = "ABSENT", day = d))
                Sms.send(applicationContext, e.phone, "${e.name}، تم تسجيل غيابك اليوم لعدم تسجيل الحضور.")
            }
        }
        return Result.success()
    }
}
