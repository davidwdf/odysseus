// Questions riders ask, and whose data this is.
package hk.nextbus.app.ui

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import hk.nextbus.app.R
import hk.nextbus.kernel.ABOUT_LICENCES
import hk.nextbus.kernel.ABOUT_SOURCES
import hk.nextbus.kernel.FAQ_ENTRIES

/** By the kernel's ids. Where the app does not do what the web app does, the answer is its own. */
private val FAQ = mapOf(
    "freshness" to (R.string.faqFreshnessQ to R.string.faqAndroidFreshnessA),
    "timings" to (R.string.faqTimingsQ to R.string.faqTimingsA),
    "coverage" to (R.string.faqCoverageQ to R.string.faqCoverageA),
    "merge" to (R.string.faqMergeQ to R.string.faqMergeA),
    "offline" to (R.string.faqOfflineQ to R.string.faqAndroidOfflineA),
    "map" to (R.string.faqMapQ to R.string.faqAndroidMapA),
    "remarks" to (R.string.faqRemarksQ to R.string.faqRemarksA),
)

private val ABOUT = mapOf(
    "govhk" to (R.string.aboutGovHk to R.string.aboutGovHkBody),
    "kmb" to (R.string.aboutKmb to R.string.aboutKmbBody),
    "ctb" to (R.string.aboutCtb to R.string.aboutCtbBody),
    "gmb" to (R.string.aboutGmb to R.string.aboutGmbBody),
    "landsd" to (R.string.aboutAndroidLandsd to R.string.aboutAndroidLandsdBody),
    "hkbus" to (R.string.aboutHkbus to R.string.aboutHkbusBody),
    "govhk-terms" to (R.string.aboutTerms to R.string.aboutTermsBody),
    "csdi-terms" to (R.string.aboutCsdiTerms to R.string.aboutAndroidCsdiTermsBody),
)

private class Credit(val words: Pair<Int, Int>, val url: String)

@Composable
fun HelpScreen(onBack: () -> Unit) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
    val locale = appLocale()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = Gutter),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BackButton(onBack)
        Text(stringResource(R.string.settingsFaq), Modifier.semantics { heading() }, style = typography.titleLarge)
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(listPadding())) {
        FAQ_ENTRIES.forEachIndexed { i, entry ->
            Question(FAQ.getValue(entry.id), first = i == 0, last = i == FAQ_ENTRIES.lastIndex)
        }
        SectionTitle(stringResource(R.string.aboutData), Modifier.padding(top = 16.dp))
        Credits(
            ABOUT_SOURCES.map { Credit(ABOUT.getValue(it.id), it.url) } +
                Credit(R.string.aboutOsm to R.string.aboutOsmBody, OPENSTREETMAP),
        )
        SectionTitle(stringResource(R.string.aboutLicenceTitle), Modifier.padding(top = 16.dp))
        Credits(ABOUT_LICENCES.map { Credit(ABOUT.getValue(it.id), it.href(locale)) })
        val context = LocalContext.current
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        QuietLine("${stringResource(R.string.aboutVersion)} $version", Modifier.padding(top = 16.dp))
    }
}

@Composable
private fun Question(words: Pair<Int, Int>, first: Boolean, last: Boolean) {
    var open by rememberSaveable { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) -90f else 90f, label = "chevron")
    Column(
        Modifier
            .grouped(first, last)
            .fillMaxWidth()
            .clickable(role = Role.Button) { open = !open }
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        Arrangement.Center,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(words.first), Modifier.weight(1f), style = typography.bodyLarge)
            Glyph(R.drawable.ic_chevron, colorScheme.onSurfaceVariant, modifier = Modifier.rotate(turn))
        }
        AnimatedVisibility(open) {
            Text(
                stringResource(words.second),
                Modifier.padding(top = 8.dp),
                color = colorScheme.onSurfaceVariant,
                style = typography.bodyMedium,
            )
        }
    }
}

/** Each opens its own page in the browser. */
@Composable
private fun Credits(credits: List<Credit>) = credits.forEachIndexed { i, credit ->
    val context = LocalContext.current
    Column(
        Modifier
            .grouped(first = i == 0, last = i == credits.lastIndex)
            .fillMaxWidth()
            .clickable(role = Role.Button) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, credit.url.toUri())) }
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(stringResource(credit.words.first), style = typography.bodyLarge)
        Text(stringResource(credit.words.second), color = colorScheme.onSurfaceVariant, style = typography.bodyMedium)
    }
}
