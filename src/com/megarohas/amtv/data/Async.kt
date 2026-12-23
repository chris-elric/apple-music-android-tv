package com.megarohas.amtv.data

import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicInteger

/**
 * A small promise: work runs on a background pool, callbacks on the main thread. (The JS interface leaned on
 * promises everywhere; this keeps its shape without pulling in a coroutines library.)
 */
class Task<T> private constructor() {
    private var done = false
    private var value: T? = null
    private var error: Throwable? = null
    private val ok = ArrayList<(T) -> Unit>()
    private val fail = ArrayList<(Throwable) -> Unit>()

    val isDone: Boolean get() = synchronized(this) { done }

    fun resolve(v: T) = finish(v, null)
    fun reject(e: Throwable) = finish(null, e)

    private fun finish(v: T?, e: Throwable?) {
        val (o, f) = synchronized(this) {
            if (done) return
            done = true; value = v; error = e
            Pair(ok.toList(), fail.toList()).also { ok.clear(); fail.clear() }
        }
        Async.main {
            if (e == null) {
                @Suppress("UNCHECKED_CAST")
                for (cb in o) cb(v as T)
            } else for (cb in f) cb(e)
        }
    }

    /** On the main thread when it succeeds. */
    fun then(cb: (T) -> Unit): Task<T> {
        val now = synchronized(this) { if (!done) { ok.add(cb); return this }; error == null }
        @Suppress("UNCHECKED_CAST")
        if (now) Async.main { cb(value as T) }
        return this
    }

    /** On the main thread when it fails. */
    fun catch(cb: (Throwable) -> Unit): Task<T> {
        val now = synchronized(this) { if (!done) { fail.add(cb); return this }; error != null }
        if (now) Async.main { cb(error!!) }
        return this
    }

    /** Either way, on the main thread. */
    fun always(cb: () -> Unit): Task<T> = then { cb() }.catch { cb() }

    /** A new task from this one's value, computed in the background. */
    fun <R> map(fn: (T) -> R): Task<R> {
        val t = Task<R>()
        then { v -> Async.io { try { t.resolve(fn(v)) } catch (e: Throwable) { t.reject(e) } } }
        catch { t.reject(it) }
        return t
    }

    /** Blocking wait (background threads only). */
    fun await(): T {
        val lock = Object()
        synchronized(lock) {
            var got = false
            val unblock = { synchronized(lock) { got = true; lock.notifyAll() } }
            synchronized(this) { if (!done) { ok.add { unblock() }; fail.add { unblock() } } else got = true }
            while (!got) lock.wait()
        }
        // callbacks fire on the main thread; the state is set before them
        synchronized(this) {
            error?.let { throw it }
            @Suppress("UNCHECKED_CAST")
            return value as T
        }
    }

    companion object {
        fun <T> of(v: T): Task<T> = Task<T>().apply { resolve(v) }
        fun <T> failed(e: Throwable): Task<T> = Task<T>().apply { reject(e) }
        fun <T> run(fn: () -> T): Task<T> {
            val t = Task<T>()
            Async.io { try { t.resolve(fn()) } catch (e: Throwable) { t.reject(e) } }
            return t
        }
        fun <T> pending(): Task<T> = Task()
    }
}

object Async {
    private val mainH = Handler(Looper.getMainLooper())
    private val n = AtomicInteger()
    // Not a fixed pool: background work waits on other background work (a screen's fetch awaits its API calls), and
    // a fixed number of threads could all end up waiting on tasks queued behind them. Idle threads are reused.
    private val pool = Executors.newCachedThreadPool(lowFactory("amtv-io", 0))

    /**
     * Threads at or a little below normal priority. Never 10 (THREAD_PRIORITY_BACKGROUND): Android then moves the
     * thread into its background group, which gets almost no CPU while music plays — artist logos, animated covers
     * and pictures stopped arriving after a while.
     */
    fun lowFactory(name: String, nice: Int): ThreadFactory {
        val k = AtomicInteger()
        return ThreadFactory { r -> Thread({ try { android.os.Process.setThreadPriority(nice) } catch (e: Exception) {}; r.run() }, name + "-" + k.incrementAndGet()).apply { isDaemon = true } }
    }

    fun io(fn: () -> Unit) { pool.execute(fn) }
    fun main(fn: () -> Unit) { if (Looper.myLooper() == Looper.getMainLooper()) fn() else mainH.post(fn) }
    fun later(ms: Long, fn: () -> Unit): Runnable = Runnable(fn).also { mainH.postDelayed(it, ms) }
    fun cancel(r: Runnable?) { if (r != null) mainH.removeCallbacks(r) }
}

/** The thrown error of an API call: its HTTP status and Apple's message. */
class ApiError(val status: Int, message: String) : Exception(message) {
    /** What the interface prints: the status code, like the JS's e.errorCode. */
    override fun toString() = if (status > 0) status.toString() else (message ?: "error")
}
