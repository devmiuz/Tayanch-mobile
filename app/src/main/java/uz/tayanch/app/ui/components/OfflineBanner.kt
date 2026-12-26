package uz.tayanch.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.koin.compose.koinInject
import uz.tayanch.app.R
import uz.tayanch.app.data.OfflineCache
import uz.tayanch.app.ui.theme.TayanchAmber

/** Puts a strip above [content] while any of the data shown comes from the cache. */
@Composable
fun OfflineAware(cache: OfflineCache = koinInject(), content: @Composable () -> Unit) {
    val stale by cache.stale.collectAsStateWithLifecycle()
    val savedAt = stale.values.minOrNull()
    var lastSavedAt by remember { mutableLongStateOf(0L) }   // keeps the text while the strip slides away
    if (savedAt != null) lastSavedAt = savedAt
    Column {
        AnimatedVisibility(savedAt != null) { OfflineBanner(lastSavedAt, cache::requestRefresh) }
        Box(if (savedAt != null) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier) { content() }
    }
}

@Composable
private fun OfflineBanner(savedAt: Long, onRefresh: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Surface(color = TayanchAmber.copy(alpha = 0.18f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 4.dp),
            ) {
                Icon(Icons.Filled.CloudOff, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    stringResource(R.string.offline_cached, SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.ROOT).format(Date(savedAt))),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                )
                TextButton(onClick = onRefresh) { Text(stringResource(R.string.offline_refresh)) }
            }
        }
    }
}
