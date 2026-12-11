package com.example.ui.components

import java.util.Locale

fun formatDuration(seconds: Long): String {
    if (seconds <= 0L) return "Эфир"
    val hrs = seconds / 3600L
    val mins = (seconds % 3600L) / 60L
    val secs = seconds % 60L
    return if (hrs > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
    } else {
        String.format(Locale.US, "%d:%02d", mins, secs)
    }
}

fun formatViews(views: Long): String {
    if (views < 0L) return ""
    return when {
        views >= 1_000_000_000L -> String.format(Locale.getDefault(), "%.1f млрд просмотров", views / 1_000_000_000.0)
        views >= 1_000_000L -> String.format(Locale.getDefault(), "%.1f млн просмотров", views / 1_000_000.0)
        views >= 1_000L -> "${views / 1_000L} тыс. просмотров"
        else -> "$views просмотров"
    }
}

fun formatSubscribers(count: Long): String {
    if (count < 0L) return ""
    return when {
        count >= 1_000_000L -> String.format(Locale.getDefault(), "%.1f млн подписчиков", count / 1_000_000.0)
        count >= 1_000L -> "${count / 1_000L} тыс. подписчиков"
        else -> "$count подписчиков"
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 МБ"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> String.format(Locale.getDefault(), "%.2f ГБ", gb)
        mb >= 1.0 -> String.format(Locale.getDefault(), "%.1f МБ", mb)
        else -> String.format(Locale.getDefault(), "%.0f КБ", kb)
    }
}
