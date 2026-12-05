package android.telephony

/**
 * `android.telephony.TelephonyManager`. A desktop has no SIM: internationalisation
 * falls back to the system locale, which is what upstream does when the network
 * country is unknown.
 */
open class TelephonyManager {

    open fun getNetworkCountryIso(): String = java.util.Locale.getDefault().country.lowercase()

    open fun getSimCountryIso(): String = getNetworkCountryIso()

    open fun getNetworkOperatorName(): String = ""

    open fun getNetworkOperator(): String = ""

    open fun getSimOperator(): String = ""

    open fun getPhoneType(): Int = PHONE_TYPE_NONE

    open fun isNetworkRoaming(): Boolean = false

    open fun getDataState(): Int = DATA_DISCONNECTED

    open fun getLine1Number(): String? = null

    companion object {
        const val PHONE_TYPE_NONE = 0
        const val PHONE_TYPE_GSM = 1
        const val PHONE_TYPE_CDMA = 2
        const val DATA_DISCONNECTED = 0
        const val DATA_CONNECTING = 1
        const val DATA_CONNECTED = 2
    }
}
