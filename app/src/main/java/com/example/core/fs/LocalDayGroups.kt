package com.example.core.fs

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Calendar boundaries follow the local zone, including short and long DST days. */
internal fun <T> groupByLocalDay(
    files: List<T>,
    zone: ZoneId,
    newestFirst: Boolean,
    modified: (T) -> Long
): Map<LocalDate?, List<T>> {
    val chronological = compareBy<T> { modified(it) }
    val ordered = files.sortedWith(
        compareBy<T> { modified(it) <= 0L }
            .then(if (newestFirst) chronological.reversed() else chronological)
    )
    return ordered.groupBy {
        val millis = modified(it)
        if (millis <= 0L) null else Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    }
}
