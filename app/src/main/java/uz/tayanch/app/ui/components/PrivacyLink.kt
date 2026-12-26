package uz.tayanch.app.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.core.net.toUri
import uz.tayanch.app.BuildConfig
import uz.tayanch.app.R

/** Google Play wants the privacy policy inside the app too. It opens in the browser, in the language of the app. */
@Composable
fun PrivacyLink(text: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val url = BuildConfig.WEB_BASE_URL + stringResource(R.string.privacy_path)
    TextButton(onClick = { context.openInBrowser(url) }, modifier = modifier) {
        Text(text, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
    }
}

private fun Context.openInBrowser(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, url, Toast.LENGTH_LONG).show()      // no browser: at least show the address
    }
}
