package com.example.data

import com.example.core.fs.AudioTrackMeta
import com.example.core.fs.FileItem

/**
 * Bounded, thread-safe, pure-JVM LRU cache for extracted audio metadata keyed by
 * path, byte size, and last-modified timestamp.
 *
 * Placed in the data layer so ViewModel, Application, and UI share a single cache
 * without inverted layer dependencies. Trimmed automatically on onTrimMemory and
 * invalidated on tag/artwork edits.
 */
object AudioMetadataCache {
    const val DEFAULT_MAX_ENTRIES = 5000

    @Volatile
    private var maxEntries: Int = DEFAULT_MAX_ENTRIES

    private val lock = Any()
    private val map = object : LinkedHashMap<String, AudioTrackMeta>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AudioTrackMeta>?): Boolean =
            size > maxEntries
    }

    fun keyFor(item: FileItem): String = "${item.path}|${item.size}|${item.lastModified}"

    fun get(item: FileItem): AudioTrackMeta? = synchronized(lock) {
        map[keyFor(item)]
    }

    fun put(item: FileItem, meta: AudioTrackMeta) = synchronized(lock) {
        map[keyFor(item)] = meta
    }

    fun size(): Int = synchronized(lock) { map.size }

    fun invalidatePath(path: String) = synchronized(lock) {
        val prefix = "$path|"
        val iter = map.entries.iterator()
        while (iter.hasNext()) {
            if (iter.next().key.startsWith(prefix)) {
                iter.remove()
            }
        }
    }

    fun trimToHalf() = synchronized(lock) {
        val target = (maxEntries / 2).coerceAtLeast(100)
        trimToSizeLocked(target)
    }

    fun trimToSize(targetSize: Int) = synchronized(lock) {
        trimToSizeLocked(targetSize.coerceAtLeast(0))
    }

    fun clear() = synchronized(lock) {
        map.clear()
    }

    /** Internal test hook to verify LRU eviction bounds without allocating thousands of items. */
    internal fun setMaxEntriesForTest(limit: Int) = synchronized(lock) {
        maxEntries = limit.coerceAtLeast(1)
        trimToSizeLocked(maxEntries)
    }

    internal fun resetMaxEntriesForTest() = synchronized(lock) {
        maxEntries = DEFAULT_MAX_ENTRIES
        map.clear()
    }

    private fun trimToSizeLocked(targetSize: Int) {
        val iter = map.entries.iterator()
        while (map.size > targetSize && iter.hasNext()) {
            iter.next()
            iter.remove()
        }
    }
}
