package de.m01n.light.ui

import android.content.Context
import java.io.File

/** Keeps the stack trace of the last crash so the debug report can include it. */
object CrashStore {
    private fun file(ctx: Context) = File(ctx.filesDir, "last-crash.txt")

    fun save(ctx: Context, e: Throwable) = file(ctx).writeText(e.stackTraceToString())

    /** Returns the stored crash once and deletes it. */
    fun load(ctx: Context): String? {
        val f = file(ctx)
        if (!f.exists()) return null
        return f.readText().also { f.delete() }
    }
}
