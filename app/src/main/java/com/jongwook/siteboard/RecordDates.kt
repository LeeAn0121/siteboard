package com.jongwook.siteboard

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object RecordDates {
    fun now(): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date())
    fun parse(value: String): Date? {
        for (pattern in listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy-MM-dd", "yyyy.MM.dd HH:mm")) {
            val parsed = runCatching { SimpleDateFormat(pattern, Locale.KOREAN).apply { isLenient = false }.parse(value) }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }
    fun sameDay(a: Date, b: Date): Boolean {
        val first = Calendar.getInstance().apply { time = a }; val second = Calendar.getInstance().apply { time = b }
        return first.get(Calendar.YEAR) == second.get(Calendar.YEAR) && first.get(Calendar.DAY_OF_YEAR) == second.get(Calendar.DAY_OF_YEAR)
    }
    fun yesterday(): Date = Calendar.getInstance().apply { add(Calendar.DATE,-1) }.time
    fun dayTitle(date: Date?): String = when {
        date == null -> "이전 기록"
        sameDay(date, Date()) -> "오늘"
        sameDay(date, yesterday()) -> "어제"
        else -> SimpleDateFormat("M월 d일", Locale.KOREAN).format(date)
    }
    fun fullDay(date: Date): String = SimpleDateFormat("M월 d일 EEEE", Locale.KOREAN).format(date)
    fun timeLabel(value: String): String {
        val date = parse(value) ?: return value
        return when {
            sameDay(date,Date()) -> "오늘 "
            sameDay(date,yesterday()) -> "어제 "
            else -> SimpleDateFormat("M.d ", Locale.KOREAN).format(date)
        } + SimpleDateFormat("HH:mm",Locale.KOREAN).format(date)
    }
    fun key(date: Date?): String = date?.let { SimpleDateFormat("yyyy-MM-dd",Locale.KOREAN).format(it) } ?: "unknown"
}
