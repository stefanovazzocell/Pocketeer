package com.stefanovazzoler.pocketeer.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.core.text.util.LocalePreferences
import com.stefanovazzoler.pocketeer.protocol.ReonProtocol
import com.stefanovazzoler.pocketeer.protocol.TemperatureUnit
import java.security.SecureRandom
import java.util.Locale

data class RememberedDevice(
    val address: String,
    val name: String,
)

interface PreferencesStore {
    fun getOrCreateOwnerKey(): ByteArray
    fun getRememberedDevice(): RememberedDevice?
    fun setRememberedDevice(device: RememberedDevice?)
    fun isTagLinked(): Boolean
    fun setTagLinked(linked: Boolean)
    fun isTagSupportEnabled(): Boolean
    fun setTagSupportEnabled(enabled: Boolean)
    fun getTemperatureUnit(): TemperatureUnit
    fun setTemperatureUnit(unit: TemperatureUnit?)
}

class DevicePreferences(context: Context) : PreferencesStore {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE,
    )

    override fun getOrCreateOwnerKey(): ByteArray {
        val stored = prefs.getString(KEY_OWNER_KEY, null)
        if (stored != null && stored.length == 32 && HEX_32_REGEX.matches(stored)) {
            return ByteArray(16) { index ->
                val byteVal = stored.substring(index * 2, index * 2 + 2).toInt(16)
                (if (byteVal == 255) 254 else byteVal).toByte()
            }
        }
        val random = SecureRandom()
        val key = ByteArray(16) { random.nextInt(255).toByte() }
        val hex = key.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        prefs.edit().putString(KEY_OWNER_KEY, hex).apply()
        return key
    }

    override fun getRememberedDevice(): RememberedDevice? {
        val address = prefs.getString(KEY_DEVICE_ADDRESS, null) ?: return null
        if (!MAC_REGEX.matches(address)) return null
        val rawName = prefs.getString(KEY_DEVICE_NAME, null).orEmpty()
        val sanitizedName = ReonProtocol.sanitizeText(rawName).ifEmpty { "REON Pocket Pro" }
        return RememberedDevice(address = address.uppercase(), name = sanitizedName)
    }

    override fun setRememberedDevice(device: RememberedDevice?) {
        val editor = prefs.edit()
        if (device == null || !MAC_REGEX.matches(device.address)) {
            editor.remove(KEY_DEVICE_ADDRESS)
            editor.remove(KEY_DEVICE_NAME)
        } else {
            editor.putString(KEY_DEVICE_ADDRESS, device.address.uppercase())
            editor.putString(KEY_DEVICE_NAME, ReonProtocol.sanitizeText(device.name))
        }
        editor.apply()
    }

    override fun isTagLinked(): Boolean = prefs.getBoolean(KEY_TAG_LINKED, false)

    override fun setTagLinked(linked: Boolean) {
        prefs.edit().putBoolean(KEY_TAG_LINKED, linked).apply()
    }

    override fun isTagSupportEnabled(): Boolean = prefs.getBoolean(KEY_TAG_SUPPORT_ENABLED, false)

    override fun setTagSupportEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_TAG_SUPPORT_ENABLED, enabled).apply()
    }

    override fun getTemperatureUnit(): TemperatureUnit {
        val override = prefs.getString(KEY_TEMP_UNIT, null)
        return when (override) {
            TemperatureUnit.CELSIUS.name -> TemperatureUnit.CELSIUS
            TemperatureUnit.FAHRENHEIT.name -> TemperatureUnit.FAHRENHEIT
            else -> systemDefaultTemperatureUnit()
        }
    }

    override fun setTemperatureUnit(unit: TemperatureUnit?) {
        val editor = prefs.edit()
        if (unit == null) {
            editor.remove(KEY_TEMP_UNIT)
        } else {
            editor.putString(KEY_TEMP_UNIT, unit.name)
        }
        editor.apply()
    }

    companion object {
        private const val PREFS_NAME = "pocketeer_prefs"
        private const val KEY_OWNER_KEY = "owner_key"
        private const val KEY_DEVICE_ADDRESS = "device_address"
        private const val KEY_DEVICE_NAME = "device_name"
        private const val KEY_TAG_LINKED = "tag_linked"
        private const val KEY_TAG_SUPPORT_ENABLED = "tag_support_enabled"
        private const val KEY_TEMP_UNIT = "temp_unit"

        private val HEX_32_REGEX = Regex("^[0-9a-fA-F]{32}$")
        private val MAC_REGEX = Regex("^[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}$")
        private val FAHRENHEIT_COUNTRIES = setOf("US", "BS", "BZ", "KY", "PW", "LR")

        fun systemDefaultTemperatureUnit(): TemperatureUnit {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val unit = LocalePreferences.getTemperatureUnit()
                if (unit == LocalePreferences.TemperatureUnit.FAHRENHEIT) {
                    return TemperatureUnit.FAHRENHEIT
                }
                if (unit == LocalePreferences.TemperatureUnit.CELSIUS) {
                    return TemperatureUnit.CELSIUS
                }
            }
            val country = Locale.getDefault().country.uppercase(Locale.ROOT)
            return if (country in FAHRENHEIT_COUNTRIES) {
                TemperatureUnit.FAHRENHEIT
            } else {
                TemperatureUnit.CELSIUS
            }
        }
    }
}
