package org.acra

/**
 * `org.acra.ReportField` on the desktop.
 *
 * ACRA is Android's crash reporter: it hooks `Thread.setDefaultUncaughtExceptionHandler`,
 * collects a report inside a dedicated `:acra` process and hands it to the registered
 * senders. None of that machinery exists — or is wanted — in a Windows build, where the
 * desktop crash path writes its own log and the process is the whole app.
 *
 * The upstream file-reporter is still ported verbatim because it is the *format* the log
 * viewer reads, so this shim keeps its vocabulary: the same field names, the same
 * `getString(field)` reader. Reports simply come back empty.
 */
enum class ReportField {
    APP_VERSION_NAME,
    APP_VERSION_CODE,
    ANDROID_VERSION,
    BUILD,
    PHONE_MODEL,
    BRAND,
    STACK_TRACE,
    LOGCAT,
}
