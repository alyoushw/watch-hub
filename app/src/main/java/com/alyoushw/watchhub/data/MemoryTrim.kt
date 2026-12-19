package com.alyoushw.watchhub.data

/**
 * Lets the big in-memory caches (full channel/film/series lists and their search indexes) be dropped
 * the moment Android warns the device is running low on memory — which happens on weak TV boxes, not
 * on phones or fast TVs. Capable devices almost never fire these warnings, so they keep everything
 * cached and stay fast; only a device that is actually short on memory gets trimmed, so it never
 * gets killed ("kicked out of the app"). The dropped lists stay on disk and reload in a blink.
 */
object MemoryTrim {
    private val hooks = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    /** A cache registers how to empty itself here (safe to call from any thread). */
    fun register(hook: () -> Unit) { hooks.add(hook) }

    /** Called on real memory pressure: every registered cache empties itself. */
    fun release() { hooks.forEach { runCatching { it() } } }
}
