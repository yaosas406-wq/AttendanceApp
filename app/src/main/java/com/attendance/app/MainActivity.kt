package com.attendance.app

import android.Manifest
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
            .launch(arrayOf(Manifest.permission.SEND_SMS, Manifest.permission.CAMERA))
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "absent", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<AbsentWorker>(15, TimeUnit.MINUTES).build()
        )
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme { App(this) }
            }
        }
    }
}

@Composable
fun App(act: MainActivity) {
    val dao = remember { Db.get(act).dao() }
    val prefs = remember { Prefs(act) }
    var tab by remember { mutableStateOf(0) }
    var unlocked by remember { mutableStateOf(false) }
    var askPin by remember { mutableStateOf<Int?>(null) }
    val tabs = listOf("تسجيل", "اليوم", "الموظفون", "التقارير", "الإعدادات")

    Scaffold(bottomBar = {
        NavigationBar {
            tabs.forEachIndexed { i, t ->
                NavigationBarItem(
                    selected = tab == i, icon = {}, label = { Text(t) },
                    onClick = {
                        if (i == 0) { tab = 0; unlocked = false }   // العودة لشاشة التسجيل تقفل لوحة الإدارة
                        else if (unlocked) tab = i else askPin = i
                    })
            }
        }
    }) { pad ->
        Box(Modifier.padding(pad).padding(12.dp)) {
            when (tab) {
                0 -> PunchScreen(act, dao, prefs)
                1 -> TodayScreen(dao)
                2 -> EmployeesScreen(dao)
                3 -> ReportScreen(act, dao)
                else -> SettingsScreen(prefs)
            }
        }
    }
    askPin?.let { target ->
        PinDialog("رقم الإدارة السري", {
            if (it == prefs.adminPin) { unlocked = true; tab = target; askPin = null; true } else false
        }, { askPin = null })
    }
}
