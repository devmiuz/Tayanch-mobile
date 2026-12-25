package uz.tayanch.app.core

import android.content.Context
import androidx.annotation.StringRes
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import uz.tayanch.app.R

/**
 * Resolves localized strings for classes that have no Compose context — namely
 * the ViewModels. Backed by the (Uzbek-wrapped) Application context, so error
 * fallbacks come out in the app's primary language. Provided as a Koin single.
 */
class ResourceProvider(private val context: Context) {
    fun string(@StringRes resId: Int, vararg args: Any): String =
        context.getString(resId, *args)

    /**
     * User-facing text for a failed request. Connection failures get a localized
     * message, so the raw exception (with the server address) never reaches the UI.
     */
    fun error(e: Throwable, @StringRes fallback: Int): String = when (e) {
        is ConnectException, is UnknownHostException, is SocketTimeoutException ->
            string(R.string.offline_title) + ". " + string(R.string.offline_body)
        else -> e.message ?: string(fallback)
    }
}
