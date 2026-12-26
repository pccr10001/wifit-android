package li.power.app.wifitandroid.dot11.wsc

import li.power.app.wifitandroid.dot11.deviceTypeLabel
import li.power.app.wifitandroid.dot11.wpsText
import li.power.app.wifitandroid.model.ApIdentity
import li.power.app.wifitandroid.model.IdSource

/** wifit3 apply_wsc_identity / wps_text behavior for WSC identity attributes. */
object WscIdentity {
    fun apply(identity: ApIdentity, attrs: Map<Int, ByteArray>, source: IdSource = IdSource.WSC_BEACON): Boolean {
        fun text(key: Int): String? = attrs[key]?.let { wpsText(it) }?.takeIf { it.isNotEmpty() }
        val manufacturer = text(WscMessages.ATTR_MANUFACTURER)
        val modelName = text(WscMessages.ATTR_MODEL_NAME)
        val modelNumber = text(WscMessages.ATTR_MODEL_NUMBER)
        val deviceName = text(WscMessages.ATTR_DEV_NAME)
        if (manufacturer == null && modelName == null && modelNumber == null && deviceName == null) return false
        val deviceType = attrs[WscMessages.ATTR_PRIMARY_DEV_TYPE]?.let { deviceTypeLabel(it) }
        identity.update(source, manufacturer, modelName, modelNumber, deviceName, deviceType = deviceType)
        return true
    }
}
