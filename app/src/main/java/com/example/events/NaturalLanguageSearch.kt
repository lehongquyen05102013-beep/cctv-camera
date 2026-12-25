package com.example.events

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ParsedForensicQuery(
    val types: Set<VmsEventType> = emptySet(),
    val colors: Set<String> = emptySet(),
    val sinceMs: Long? = null,
    val keywords: List<String> = emptyList(),
)

object NaturalLanguageSearch {

    private val colorSynonyms = mapOf(
        "đỏ" to "Đỏ", "do" to "Đỏ", "red" to "Đỏ",
        "cam" to "Cam", "orange" to "Cam",
        "vàng" to "Vàng", "vang" to "Vàng", "yellow" to "Vàng",
        "xanh lá" to "Xanh lá", "xanh la" to "Xanh lá", "green" to "Xanh lá",
        "xanh dương" to "Xanh dương", "xanh duong" to "Xanh dương", "blue" to "Xanh dương",
        "đen" to "Đen", "den" to "Đen", "black" to "Đen",
        "trắng" to "Trắng", "trang" to "Trắng", "white" to "Trắng",
        "xám" to "Xám", "xam" to "Xám", "gray" to "Xám", "grey" to "Xám",
        "tím" to "Tím", "tim" to "Tím", "purple" to "Tím",
    )

    private val stopWords = setOf(
        "tim", "tìm", "cho", "tui", "tôi", "xem", "các", "cac", "những", "nhung",
        "màu", "mau", "sự", "su", "kiện", "kien", "camera", "ở", "o", "tại", "tai",
        "trong", "của", "cua", "qua", "giờ", "gio", "phút", "phut", "ngày", "ngay",
        "hôm", "hom", "nay", "tuần", "tuan", "này", "lúc", "luc", "show", "find",
        "events", "with", "in", "last", "hour", "today", "week", "color",
    )

    fun parseQuery(raw: String, nowMs: Long = System.currentTimeMillis()): ParsedForensicQuery {
        val lower = raw.trim().lowercase()
        if (lower.isBlank()) return ParsedForensicQuery()

        val matchedTypes = mutableSetOf<VmsEventType>()
        if (containsAny(lower, "chuyển động", "chuyen dong", "motion", "di chuyển")) {
            matchedTypes.add(VmsEventType.MOTION)
        }
        if (containsAny(lower, "vượt vạch", "vuot vach", "line cross", "tripwire")) {
            matchedTypes.add(VmsEventType.LINE_CROSSING)
        }
        if (containsAny(lower, "xâm nhập", "xam nhap", "intrusion", "vùng cấm")) {
            matchedTypes.add(VmsEventType.INTRUSION)
        }
        if (containsAny(lower, "lảng vảng", "lang vang", "loiter", "đứng lâu")) {
            matchedTypes.add(VmsEventType.LOITERING)
        }
        if (containsAny(lower, "che", "tamper", "ống kính", "ong kinh", "tối đen")) {
            matchedTypes.add(VmsEventType.TAMPER)
        }
        if (containsAny(lower, "mờ", "mo", "blur", "out focus")) {
            matchedTypes.add(VmsEventType.BLUR)
        }
        if (containsAny(lower, "lệch", "lech", "shift", "đổi cảnh")) {
            matchedTypes.add(VmsEventType.SCENE_SHIFT)
        }
        if (containsAny(lower, "mất kết nối", "mat ket noi", "offline", "disconnect", "ngắt")) {
            matchedTypes.add(VmsEventType.DISCONNECT)
        }
        if (containsAny(lower, "khôi phục", "khoi phuc", "heal", "reconnect")) {
            matchedTypes.add(VmsEventType.SELF_HEAL)
        }
        if (containsAny(lower, "ptz", "xoay", "preset")) {
            matchedTypes.add(VmsEventType.PTZ)
        }

        val matchedColors = mutableSetOf<String>()
        colorSynonyms.entries.sortedByDescending { it.key.length }.forEach { (k, canonical) ->
            if (lower.contains(k)) {
                matchedColors.add(canonical)
            }
        }

        val sinceMs = when {
            containsAny(lower, "15 phút", "15 phut", "15m") -> nowMs - 15 * 60_000L
            containsAny(lower, "1 giờ", "1 gio", "1h", "một giờ", "last hour") -> nowMs - 60 * 60_000L
            containsAny(lower, "6 giờ", "6 gio", "6h") -> nowMs - 6 * 60 * 60_000L
            containsAny(lower, "hôm nay", "hom nay", "24h", "today", "1 ngày") -> nowMs - 24 * 60 * 60_000L
            containsAny(lower, "tuần", "tuan", "7 ngày", "7 ngay", "week") -> nowMs - 7 * 24 * 60 * 60_000L
            else -> null
        }

        val keywords = lower.split(Regex("\\s+"))
            .filter { token ->
                token.length >= 2 &&
                    token !in stopWords &&
                    !colorSynonyms.containsKey(token) &&
                    !token.matches(Regex("\\d+[mh]?"))
            }
            .distinct()

        return ParsedForensicQuery(
            types = matchedTypes,
            colors = matchedColors,
            sinceMs = sinceMs,
            keywords = keywords,
        )
    }

    fun filterEvents(
        events: List<VmsEvent>,
        queryText: String,
        selectedType: VmsEventType? = null,
        selectedCameraId: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): List<VmsEvent> {
        val parsed = parseQuery(queryText, nowMs)
        return events.filter { ev ->
            val typeOk = when {
                selectedType != null -> ev.type == selectedType
                parsed.types.isNotEmpty() -> ev.type in parsed.types
                else -> true
            }
            val camOk = selectedCameraId == null || ev.cameraId == selectedCameraId
            val timeOk = parsed.sinceMs == null || ev.timestampMs >= parsed.sinceMs
            val colorOk = parsed.colors.isEmpty() ||
                ev.dominantColor in parsed.colors ||
                parsed.colors.any { c -> ev.detail.contains(c, ignoreCase = true) }
            val kwOk = parsed.keywords.isEmpty() || parsed.types.isNotEmpty() || parsed.colors.isNotEmpty() || run {
                val haystack = "${ev.cameraName} ${ev.brandShort} ${ev.type.label} ${ev.detail} ${ev.dominantColor} ${ev.zoneLabel}".lowercase()
                parsed.keywords.any { kw -> haystack.contains(kw) }
            }
            typeOk && camOk && timeOk && colorOk && kwOk
        }
    }

    /**
     * Groups events from multiple cameras occurring within [windowMs] into unified
     * Cross-Camera Incident Chains.
     */
    fun correlateIncidents(
        events: List<VmsEvent>,
        windowMs: Long = 60_000L,
    ): List<IncidentChain> {
        val relevant = events
            .filter { it.type != VmsEventType.PTZ }
            .sortedBy { it.timestampMs }
        if (relevant.isEmpty()) return emptyList()

        val chains = mutableListOf<IncidentChain>()
        var currentGroup = mutableListOf(relevant.first())

        for (i in 1 until relevant.size) {
            val ev = relevant[i]
            val last = currentGroup.last()
            if (ev.timestampMs - last.timestampMs <= windowMs) {
                currentGroup.add(ev)
            } else {
                buildChainIfInteresting(currentGroup)?.let { chains.add(it) }
                currentGroup = mutableListOf(ev)
            }
        }
        buildChainIfInteresting(currentGroup)?.let { chains.add(it) }
        return chains.sortedByDescending { it.endMs }
    }

    fun exportCsvReport(events: List<VmsEvent>): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val sb = StringBuilder()
        sb.appendLine("timestamp,camera,brand,type,severity,dominant_color,zone,predictive,detail")
        events.forEach { ev ->
            val ts = fmt.format(Date(ev.timestampMs))
            sb.appendLine(
                listOf(
                    ts,
                    csvEscape(ev.cameraName),
                    csvEscape(ev.brandShort),
                    csvEscape(ev.type.name),
                    csvEscape(ev.severity.name),
                    csvEscape(ev.dominantColor),
                    csvEscape(ev.zoneLabel),
                    ev.isPredictive.toString(),
                    csvEscape(ev.detail),
                ).joinToString(","),
            )
        }
        return sb.toString()
    }

    private fun buildChainIfInteresting(group: List<VmsEvent>): IncidentChain? {
        val cams = group.map { it.cameraName }.distinct()
        if (cams.size < 2 && group.size < 3) return null
        val start = group.first().timestampMs
        val end = group.last().timestampMs
        val typesSummary = group.map { it.type.label }.distinct().joinToString(" → ")
        val summary = if (cams.size >= 2) {
            "Liên camera (${cams.size} cam): $typesSummary"
        } else {
            "Chuỗi ${group.size} sự kiện liên tiếp: $typesSummary"
        }
        return IncidentChain(
            id = "${start}_${cams.size}",
            startMs = start,
            endMs = end,
            cameraNames = cams,
            events = group,
            summary = summary,
        )
    }

    private fun containsAny(text: String, vararg terms: String): Boolean =
        terms.any { text.contains(it) }

    private fun csvEscape(raw: String): String {
        val cleaned = raw.replace("\"", "\"\"")
        return "\"$cleaned\""
    }
}
