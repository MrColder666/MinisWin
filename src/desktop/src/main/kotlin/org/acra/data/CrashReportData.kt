package org.acra.data

import org.acra.ReportField

/** `org.acra.data.CrashReportData`: the collected report. Empty on the desktop. */
class CrashReportData {

    private val fields = HashMap<ReportField, String>()

    fun put(field: ReportField, value: String?) {
        if (value != null) fields[field] = value
    }

    fun getString(field: ReportField): String? = fields[field]
}
