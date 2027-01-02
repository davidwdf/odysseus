package hk.nextbus.kernel.corpus

import hk.nextbus.kernel.AboutLabels
import hk.nextbus.kernel.ClientPolicy
import hk.nextbus.kernel.I18nText
import hk.nextbus.kernel.Locale
import hk.nextbus.kernel.SettingsAboutRowId
import hk.nextbus.kernel.SettingsInput
import hk.nextbus.kernel.SettingsLabels
import hk.nextbus.kernel.aboutView
import hk.nextbus.kernel.faqView
import hk.nextbus.kernel.isCircular
import hk.nextbus.kernel.headsign
import hk.nextbus.kernel.loopVia
import hk.nextbus.kernel.poleFlagCode
import hk.nextbus.kernel.poleNameKey
import hk.nextbus.kernel.resolveClientPolicy
import hk.nextbus.kernel.settingsView
import hk.nextbus.kernel.splitStopCode
import hk.nextbus.kernel.splitStopName
import hk.nextbus.kernel.stripCircular
import hk.nextbus.kernel.titleCaseName
import kotlinx.serialization.Serializable

@Serializable private data class PolicyArgs(val served: ClientPolicy? = null)

val policySpec = spec("policy") {
    group("resolveClientPolicy") { a: PolicyArgs -> resolveClientPolicy(a.served) }
}

@Serializable
private data class SettingsArgs(
    val locales: List<Locale>,
    val localeOverride: Locale? = null,
    val appearances: List<String>,
    val appearance: String,
)

@Serializable private data class AboutArgs(val locale: Locale, val version: String)
@Serializable private data class FaqArgs(val expanded: List<String>)

private val ENDONYMS = I18nText("English", "繁體中文", "简体中文")

/** The corpus's label fixture: real endonyms, and every other text is its own key. */
private val LABELS = SettingsLabels<String>(
    languageAuto = "Automatic",
    endonym = { ENDONYMS[it] },
    appearance = { it },
    aboutRow = { if (it == SettingsAboutRowId.FAQ) "faq" else "about-data" },
)

val settingsSpec = spec("settings") {
    group("settingsView") { a: SettingsArgs ->
        settingsView(
            SettingsInput(a.locales, a.localeOverride, a.appearances, a.appearance),
            LABELS,
        )
    }
    group("aboutView") { a: AboutArgs -> aboutView(a.locale, AboutLabels(a.version) { it }) }
    group("faqView") { a: FaqArgs -> faqView(a.expanded) { it } }
}

@Serializable private data class NameArgs(val name: String)
@Serializable private data class LoopArgs(val destination: I18nText, val locale: Locale)
@Serializable private data class LabelArgs(val label: String)
@Serializable private data class FlagArgs(val name: I18nText, val locale: Locale)

val stopNameSpec = spec("stop-name") {
    group("splitStopCode") { a: NameArgs -> splitStopCode(a.name) }
    group("splitStopName") { a: LabelArgs -> splitStopName(a.label) }
    group("titleCaseName") { a: NameArgs -> titleCaseName(a.name) }
    group("isCircular") { a: NameArgs -> isCircular(a.name) }
    group("stripCircular") { a: NameArgs -> stripCircular(a.name) }
    group("loopVia") { a: LoopArgs -> loopVia(a.destination, a.locale) }
    group("headsign") { a: LoopArgs -> headsign(a.destination, a.locale) }
    group("poleNameKey") { a: LabelArgs -> poleNameKey(a.label) }
    group("poleFlagCode") { a: FlagArgs -> poleFlagCode(a.name, a.locale) }
}
