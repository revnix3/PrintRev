package com.printpro.core

/**
 * Diagnostic log shared by every module. The app points [sink] at a small file the user can share from
 * Settings, so problems with a real printer or scanner can be traced without a USB cable.
 */
object Diag {
    @Volatile var sink: ((String) -> Unit)? = null

    fun log(tag: String, message: String) {
        try { sink?.invoke("[$tag] $message") } catch (_: Throwable) {}
    }

    fun error(tag: String, message: String, e: Throwable) {
        val trace = e.stackTrace.take(6).joinToString("\n    at ")
        log(tag, "$message: ${e.javaClass.simpleName}: ${e.message}\n    at $trace" + (e.cause?.let { "\n  caused by ${it.javaClass.simpleName}: ${it.message}" } ?: ""))
    }
}
