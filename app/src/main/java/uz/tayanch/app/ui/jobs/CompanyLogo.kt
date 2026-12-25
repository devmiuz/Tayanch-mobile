package uz.tayanch.app.ui.jobs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import coil3.compose.SubcomposeAsyncImage
import java.util.Locale
import uz.tayanch.app.BuildConfig

/** The logo, loaded and cached by Coil; the company's first letter until then or when there is none. */
@Composable
fun CompanyLogo(company: String, logoUrl: String?, size: Dp, modifier: Modifier = Modifier) {
    val box = modifier.size(size).clip(RoundedCornerShape(8.dp))
    val letter = @Composable {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.secondaryContainer), Alignment.Center) {
            Text(
                company.take(1).uppercase(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
    if (logoUrl == null) {
        Box(box) { letter() }
    } else {
        SubcomposeAsyncImage(
            model = BuildConfig.API_BASE_URL.trimEnd('/') + logoUrl,
            contentDescription = null,          // the name is written next to it
            modifier = box.background(Color.White),
            contentScale = ContentScale.Fit,
            loading = { letter() },
            error = { letter() },
        )
    }
}

/** 8000000 -> "8 000 000 UZS" */
fun formatSalary(amount: Int): String = "%,d UZS".format(Locale.US, amount).replace(',', ' ')
