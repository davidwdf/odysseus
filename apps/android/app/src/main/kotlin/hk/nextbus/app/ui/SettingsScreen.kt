package hk.nextbus.app.ui

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.MaterialTheme.typography
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hk.nextbus.app.Appearance
import hk.nextbus.app.LocationAccess
import hk.nextbus.app.LocationSource
import hk.nextbus.app.Look
import hk.nextbus.app.LookStore
import hk.nextbus.app.R
import hk.nextbus.app.Tint
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(store: LookStore, location: LocationSource, onClear: () -> Unit, onHelp: () -> Unit, onBack: () -> Unit) {
    val saved by store.look.collectAsStateWithLifecycle()
    val look = saved ?: Look()
    val scope = rememberCoroutineScope()
    val activity = LocalActivity.current
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = Gutter),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackButton(onBack)
            Text(stringResource(R.string.tabSettings), Modifier.semantics { heading() }, style = typography.titleLarge)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(listPadding())) {
            Heading(stringResource(R.string.settingsAppearance))
            Switch(
                listOf(R.string.appearanceAuto, R.string.appearanceLight, R.string.appearanceDark).map { stringResource(it) },
                look.appearance.ordinal,
                { scope.launch { store.set(Appearance.entries[it]) } },
                Modifier.fillMaxWidth().padding(horizontal = Gutter),
            )
            Heading(stringResource(R.string.settingsColor), stringResource(look.tint.label))
            Tints(look) { scope.launch { store.set(it) } }
            Heading(stringResource(R.string.settingsLocation))
            Location(location, activity)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Heading(stringResource(R.string.settingsLanguage))
                val language = Locale.forLanguageTag(appLocale().tag).run { getDisplayName(this) }
                Line(language, stringResource(R.string.openSettings)) { activity?.open(Settings.ACTION_APP_LOCALE_SETTINGS) }
            }
            Heading(stringResource(R.string.settingsData))
            ClearData(onClear)
            Heading(stringResource(R.string.settingsAbout))
            Line(stringResource(R.string.settingsFaq), stringResource(R.string.aboutData), onClick = onHelp)
        }
    }
}

private fun Activity.open(page: String) =
    startActivity(Intent(page, Uri.fromParts("package", packageName, null)))

@Composable
private fun Heading(text: String, value: String? = null) = Row(
    Modifier
        .fillMaxWidth()
        .semantics(mergeDescendants = true) { heading() }
        .padding(horizontal = Gutter)
        .padding(top = 24.dp, bottom = 8.dp),
    Arrangement.SpaceBetween,
) {
    Text(text, color = colorScheme.onSurfaceVariant, style = typography.labelLarge)
    if (value != null) Text(value, color = colorScheme.onSurfaceVariant, style = typography.bodyMedium)
}

@Composable
private fun Line(title: String, body: String? = null, ink: Color = colorScheme.onSurface, onClick: () -> Unit) = Column(
    Modifier
        .fillMaxWidth()
        .grouped(first = true, last = true)
        .clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = 56.dp)
        .padding(horizontal = 16.dp, vertical = 12.dp),
    Arrangement.Center,
) {
    Text(title, color = ink, style = typography.bodyLarge)
    if (body != null) {
        Text(
            body,
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = colorScheme.onSurfaceVariant,
            style = typography.bodyMedium,
        )
    }
}

private val Tint.label
    get() = when (this) {
        Tint.WALLPAPER -> R.string.colorWallpaper
        Tint.VIOLET -> R.string.colorViolet
        Tint.BLUE -> R.string.colorBlue
        Tint.TEAL -> R.string.colorTeal
        Tint.GREEN -> R.string.colorGreen
        Tint.PINK -> R.string.colorPink
    }

/** Each choice as the colours it would give, the way Android's own wallpaper settings show them. */
@Composable
private fun Tints(look: Look, onSelect: (Tint) -> Unit) = Row(
    Modifier.fillMaxWidth().padding(horizontal = Gutter).selectableGroup(),
    Arrangement.SpaceBetween,
) {
    val dark = look.appearance.isDark()
    Tint.offered.forEach { tint ->
        val scheme = tint.scheme(dark)
        val name = stringResource(tint.label)
        val on = tint == look.tint
        Box(
            Modifier
                .size(52.dp)
                .clip(CircleShape)
                .selectable(on, role = Role.RadioButton) { onSelect(tint) }
                .then(if (on) Modifier.border(3.dp, colorScheme.primary, CircleShape) else Modifier)
                .padding(6.dp)
                .clip(CircleShape)
                .drawBehind {
                    val (half, whole) = size.width / 2 to size.width
                    drawRect(scheme.primary, size = Size(whole, half))
                    drawRect(scheme.primaryContainer, Offset(0f, half), Size(half, half))
                    drawRect(scheme.secondary, Offset(half, half), Size(half, half))
                }
                .semantics { contentDescription = name },
        )
    }
}

/** What the app may know of where the rider is. Android's own dialog, or its settings page, changes it. */
@Composable
private fun Location(source: LocationSource, activity: Activity?) {
    var access by remember { mutableStateOf(source.access()) }
    val on by source.switchedOn.collectAsStateWithLifecycle(true)
    LifecycleResumeEffect(source) {
        access = source.access()
        onPauseOrDispose {}
    }
    var askedAt by remember { mutableLongStateOf(0) }
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
        val before = access
        access = source.access()
        // Android stops showing its dialog after a second refusal, and answers at once: only the settings are left.
        val unseen = SystemClock.elapsedRealtime() - askedAt < 400
        if (access == before && unseen) activity?.open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
    }
    Line(
        when {
            !on -> stringResource(R.string.locationOff)
            access == LocationAccess.PRECISE -> stringResource(R.string.locationPrecise)
            access == LocationAccess.APPROXIMATE -> stringResource(R.string.locationApproximate)
            else -> stringResource(R.string.locationNotAllowed)
        },
        when {
            !on || access == LocationAccess.PRECISE -> stringResource(R.string.openSettings)
            access == LocationAccess.APPROXIMATE -> stringResource(R.string.usePreciseLocation)
            else -> stringResource(R.string.enableLocation)
        },
    ) {
        when {
            !on -> activity?.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            access == LocationAccess.PRECISE -> activity?.open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            else -> {
                askedAt = SystemClock.elapsedRealtime()
                ask.launch(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION))
            }
        }
    }
}

@Composable
private fun ClearData(onClear: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    var done by rememberSaveable { mutableStateOf(false) }
    Line(
        stringResource(R.string.clearData),
        stringResource(if (done) R.string.clearDataDone else R.string.clearDataWhat),
        ink = colorScheme.error,
    ) { asking = true }
    if (!asking) return
    AlertDialog(
        { asking = false },
        confirmButton = {
            TextButton({
                onClear()
                asking = false
                done = true
            }) { Text(stringResource(R.string.clearDataConfirm), color = colorScheme.error) }
        },
        dismissButton = { TextButton({ asking = false }) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.clearData)) },
        text = { Text(stringResource(R.string.clearDataAsk)) },
    )
}
