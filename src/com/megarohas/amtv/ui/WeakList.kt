package com.megarohas.amtv.ui

import java.lang.ref.WeakReference

/**
 * Views held weakly, read as a plain list. A set over a WeakHashMap threw NoSuchElementException when the
 * collector cleared an entry in the middle of a loop over it (the crash at "La app se cerró la última vez").
 */
class WeakList<T : Any> {
    private val refs = ArrayList<WeakReference<T>>()

    fun add(v: T) {
        // a repeat only matters in short lists (the floating surfaces); a long one is scanned no more on every add
        if (refs.size < 64) for (r in refs) if (r.get() === v) return
        refs.add(WeakReference(v))
        if (refs.size % 64 == 0) refs.removeAll { it.get() == null }
    }

    val size: Int get() = refs.size

    /** Each live entry, with no list made (called every frame). */
    inline fun each(f: (T) -> Unit) {
        var i = 0
        while (i < refsSize()) { val v = refAt(i); if (v != null) f(v); i++ }
    }
    @PublishedApi internal fun refsSize() = refs.size
    @PublishedApi internal fun refAt(i: Int): T? = refs[i].get()

    /** What is still alive, as a new list (safe to loop over while the original changes). */
    fun all(): List<T> {
        val out = ArrayList<T>(refs.size)
        val it = refs.iterator()
        while (it.hasNext()) { val v = it.next().get(); if (v == null) it.remove() else out.add(v) }
        return out
    }
}
