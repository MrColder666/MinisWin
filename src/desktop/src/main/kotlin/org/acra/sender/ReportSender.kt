package org.acra.sender

import android.content.Context
import org.acra.config.CoreConfiguration
import org.acra.data.CrashReportData

/**
 * `org.acra.sender.ReportSender` — the desktop keeps the interface so the upstream
 * file reporter compiles; nothing ever calls it because no crash handler registers it.
 */
interface ReportSender {
    fun send(context: Context, errorContent: CrashReportData)
}

/** `org.acra.sender.ReportSenderFactory`, discovered by ACRA through a service loader. */
interface ReportSenderFactory {
    fun create(context: Context, config: CoreConfiguration): ReportSender

    fun enabled(config: CoreConfiguration): Boolean = true
}
