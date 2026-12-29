package hk.nextbus.kernel

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ChoiceOption<V>(val value: V, val label: String, val selected: Boolean)

@Serializable
enum class SettingsAboutRowId {
    @SerialName("about-data") ABOUT_DATA,
    @SerialName("faq") FAQ,
}

val SETTINGS_ABOUT_ROWS = listOf(SettingsAboutRowId.ABOUT_DATA, SettingsAboutRowId.FAQ)

class SettingsLabels<A>(
    val languageAuto: String,
    val endonym: (Locale) -> String,
    val appearance: (A) -> String,
    val aboutRow: (SettingsAboutRowId) -> String,
)

/** A null [localeOverride] follows the device. */
data class SettingsInput<A>(
    val locales: List<Locale>,
    val localeOverride: Locale?,
    val appearances: List<A>,
    val appearance: A,
)

@Serializable
data class SettingsAboutRow(val id: SettingsAboutRowId, val label: String)

@Serializable
data class SettingsView<A>(
    val languages: List<ChoiceOption<Locale?>>,
    val appearances: List<ChoiceOption<A>>,
    val about: List<SettingsAboutRow>,
)

fun <A> settingsView(input: SettingsInput<A>, labels: SettingsLabels<A>): SettingsView<A> =
    SettingsView(
        languages = (listOf(null) + input.locales).map { locale ->
            ChoiceOption(
                value = locale,
                label = if (locale == null) labels.languageAuto else labels.endonym(locale),
                selected = input.localeOverride == locale,
            )
        },
        appearances = input.appearances.map {
            ChoiceOption(value = it, label = labels.appearance(it), selected = input.appearance == it)
        },
        about = SETTINGS_ABOUT_ROWS.map { SettingsAboutRow(it, labels.aboutRow(it)) },
    )

data class AboutSource(val id: String, val titleKey: String, val bodyKey: String, val url: String)

val ABOUT_SOURCES = listOf(
    AboutSource("govhk", "aboutGovHk", "aboutGovHkBody", "https://data.gov.hk"),
    AboutSource("kmb", "aboutKmb", "aboutKmbBody", "https://data.etabus.gov.hk"),
    AboutSource("ctb", "aboutCtb", "aboutCtbBody", "https://rt.data.gov.hk/v2/transport/citybus"),
    AboutSource("gmb", "aboutGmb", "aboutGmbBody", "https://data.etagmb.gov.hk"),
    AboutSource("landsd", "aboutLandsd", "aboutLandsdBody", "https://portal.csdi.gov.hk"),
    AboutSource("hkbus", "aboutHkbus", "aboutHkbusBody", "https://data.hkbus.app"),
)

class AboutLicence(
    val id: String,
    val titleKey: String,
    val bodyKey: String,
    val href: (Locale) -> String,
)

/** How both government portals spell a language in a URL. */
private val PORTAL_SLUG = I18nText("en", "tc", "sc")

val ABOUT_LICENCES = listOf(
    AboutLicence("govhk-terms", "aboutTerms", "aboutTermsBody") {
        "https://data.gov.hk/${PORTAL_SLUG[it]}/terms-and-conditions"
    },
    AboutLicence("csdi-terms", "aboutCsdiTerms", "aboutCsdiTermsBody") {
        "https://portal.csdi.gov.hk/csdi-webpage/${PORTAL_SLUG[it]}/terms"
    },
)

class AboutLabels(val version: String, val text: (key: String) -> String)

@Serializable
data class AboutRow(val id: String, val title: String, val body: String, val url: String)

@Serializable
data class AboutVersion(val label: String, val value: String)

@Serializable
data class AboutView(
    val intro: String,
    val sources: List<AboutRow>,
    val licences: List<AboutRow>,
    val version: AboutVersion,
)

fun aboutView(locale: Locale, labels: AboutLabels): AboutView = AboutView(
    intro = labels.text("aboutIntro"),
    sources = ABOUT_SOURCES.map {
        AboutRow(it.id, labels.text(it.titleKey), labels.text(it.bodyKey), it.url)
    },
    licences = ABOUT_LICENCES.map {
        AboutRow(it.id, labels.text(it.titleKey), labels.text(it.bodyKey), it.href(locale))
    },
    version = AboutVersion(labels.text("aboutVersion"), labels.version),
)

data class FaqEntry(val id: String, val questionKey: String, val answerKey: String)

val FAQ_ENTRIES = listOf(
    FaqEntry("freshness", "faqFreshnessQ", "faqFreshnessA"),
    FaqEntry("timings", "faqTimingsQ", "faqTimingsA"),
    FaqEntry("coverage", "faqCoverageQ", "faqCoverageA"),
    FaqEntry("merge", "faqMergeQ", "faqMergeA"),
    FaqEntry("offline", "faqOfflineQ", "faqOfflineA"),
    FaqEntry("map", "faqMapQ", "faqMapA"),
    FaqEntry("remarks", "faqRemarksQ", "faqRemarksA"),
)

/** [answer] is absent while collapsed, not merely hidden. */
@Serializable
data class FaqItem(
    val id: String,
    val question: String,
    val answer: String? = null,
    val expanded: Boolean,
)

@Serializable
data class FaqView(val items: List<FaqItem>)

fun faqView(expanded: Collection<String>, text: (key: String) -> String): FaqView = FaqView(
    FAQ_ENTRIES.map { entry ->
        val isOpen = entry.id in expanded
        FaqItem(
            id = entry.id,
            question = text(entry.questionKey),
            answer = if (isOpen) text(entry.answerKey) else null,
            expanded = isOpen,
        )
    },
)
