package uz.tayanch.app.data.security

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import java.security.MessageDigest
import uz.tayanch.app.BuildConfig

/**
 * Pillar 30 — tells the server which phone a request comes from, so it can notice a
 * sign-in from a new one and several accounts on the same one.
 *
 * [id] is a hash of ANDROID_ID. Android gives every app its own value, so it cannot
 * be matched with other apps' data, and unlike a random id it survives a reinstall.
 */
class DeviceInfo(context: Context) {

    @SuppressLint("HardwareIds")
    val id: String = MessageDigest.getInstance("SHA-256")
        .digest(("tayanch:" + Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)).toByteArray())
        .joinToString("") { "%02x".format(it) }.take(32)

    /** Shown to the user in the sign-in history. Header values must be ASCII. */
    val userAgent: String =
        "Tayanch/${BuildConfig.VERSION_NAME} (${Build.MANUFACTURER} ${Build.MODEL}; Android ${Build.VERSION.RELEASE})"
            .filter { it in ' '..'~' }

    companion object {
        const val HEADER_ID = "X-Device-Id"
    }
}
