package com.naicha.diary.data

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import com.naicha.diary.widget.AbstinenceWidget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Calendar

/**
 * 「不喝打卡」状态的统一读写入口。
 *
 * 记一杯保存后调用 [markDrankAt]：只要这笔记录的日期落在当前这一轮内、
 * 且不晚于今天，就自动把那一天标成「喝了」，界面与桌面小组件同步刷新。
 */
object AbstinenceState {

    const val PREFS = "abstinence_prefs"
    const val KEY_TRACKING = "is_tracking"
    const val KEY_TARGET = "target_days"
    const val KEY_START = "start_date"
    const val KEY_DRANK = "drank_days"

    /** 每次状态被改动都 +1，界面靠它重新读 SharedPreferences。 */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun readDrankDays(prefs: SharedPreferences): Set<Int> {
        val raw = prefs.getString(KEY_DRANK, "") ?: ""
        if (raw.isEmpty()) return emptySet()
        return raw.split(",").mapNotNull { it.trim().toIntOrNull() }.toSet()
    }

    /** 两个时间点按「本地自然日」相差几天（b - a）。 */
    fun dayDiffOf(from: Long, to: Long): Int {
        val a = Calendar.getInstance().apply {
            timeInMillis = from
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val b = Calendar.getInstance().apply {
            timeInMillis = to
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return ((b.timeInMillis - a.timeInMillis) / (1000L * 60 * 60 * 24)).toInt()
    }

    /** 当前这一轮走到第几天（0 = 开始当天）。 */
    fun todayDiff(startDate: Long): Int =
        if (startDate == 0L) 0 else dayDiffOf(startDate, System.currentTimeMillis())

    /**
     * 把 [timestamp] 所在的那一天标成「喝了」。
     * 未在打卡中、日期在本轮开始之前或晚于今天，都不处理。
     *
     * @return true 表示这次真的新增了标记（之前没标过）
     */
    fun markDrankAt(context: Context, timestamp: Long): Boolean {
        val prefs = prefs(context)
        if (!prefs.getBoolean(KEY_TRACKING, false)) return false
        val startDate = prefs.getLong(KEY_START, 0L)
        if (startDate == 0L) return false

        val diff = dayDiffOf(startDate, timestamp)
        if (diff < 0) return false                    // 这一轮开始之前
        if (diff > todayDiff(startDate)) return false // 未来的日期不提前标

        val drank = readDrankDays(prefs)
        if (diff in drank) return false

        writeDrankDays(context, drank + diff)
        return true
    }

    fun writeDrankDays(context: Context, days: Set<Int>) {
        prefs(context).edit().putString(KEY_DRANK, days.sorted().joinToString(",")).apply()
        notifyChanged(context)
    }

    /** 通知界面重建并刷新桌面小组件。 */
    fun notifyChanged(context: Context) {
        _version.value += 1
        refreshWidget(context)
    }

    private fun refreshWidget(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, AbstinenceWidget::class.java))
        if (ids.isEmpty()) return
        val intent = Intent(context, AbstinenceWidget::class.java).apply {
            action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
        }
        context.sendBroadcast(intent)
    }
}
