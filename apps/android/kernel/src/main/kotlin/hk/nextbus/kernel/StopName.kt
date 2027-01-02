package hk.nextbus.kernel

import kotlinx.serialization.Serializable

private val KEEP_UPPER =
    setOf("MTR", "KMB", "CTB", "LWB", "NLB", "GMB", "BBI", "HK", "PTI", "LRT", "EKCC") +
        setOf("GTC", "HZMB", "HKU", "HKUST", "HKCEC", "HKFYG", "WKCD", "EMSD", "DHC", "JPC", "CCC", "IVE", "RTHK") +
        setOf("HSBC", "CLP", "CNT", "IFC", "YMCA", "HQ", "TKO", "DB", "UC", "WM", "LOHAS", "MOKO", "YOHO") +
        setOf("II", "III", "IV", "VI", "VII", "VIII", "IX")
private val SMALL_WORDS = setOf("of", "the", "and", "to", "at", "in", "for", "by")

// Spelled out rather than IGNORE_CASE, \s, \d or $: those differ between JavaScript, the JVM and Android.
private const val CIRCULAR_WORD = "[Cc][Ii][Rr][Cc][Uu][Ll][Aa][Rr]|[Cc][Ii][Rr]\\.|循環|循环"
private val CIRCULAR = Regex(CIRCULAR_WORD)
private val CIRCULAR_SUFFIX =
    Regex("[$JS_SPACE]*[（(][^（()]*(?:$CIRCULAR_WORD)[^）)]*[)）]")
private val TRAILING_CODE =
    Regex("([^\\n\\r\\u2028\\u2029]*[^$JS_SPACE])[$JS_SPACE]*\\(([^()]+)\\)[$JS_SPACE]*")
private val FIRST_COMMA =
    Regex("([^,，]*[^,，$JS_SPACE])[$JS_SPACE]*[,，][$JS_SPACE]*([^$JS_SPACE][\\s\\S]*)")
private val INVISIBLE_IN_A_NAME = Regex("[$JS_SPACE,，、.。'’\\-‐–—/／()（）]")
private val FLAG_CODE = Regex("[A-Za-z]{2,4}[0-9]{2,5}[A-Za-z]?")
private val WORD = Regex("[A-Za-z][A-Za-z'’.]*")
/** "H.K.", and not "Gdn.". */
private val INITIALS = Regex("[A-Za-z](?:\\.[A-Za-z])+\\.?")
private val LOCALE_ORDER = listOf(Locale.EN, Locale.ZH_HANT, Locale.ZH_HANS)

@Serializable
data class StopCodeSplit(val label: String, val code: String? = null)

fun isCircular(name: String): Boolean = CIRCULAR.containsMatchIn(name)

fun stripCircular(name: String): String = CIRCULAR_SUFFIX.replaceFirst(name, "").jsTrim()

/** Where a loop turns back, or null for a route with two ends. Any language may be the one that says it is a loop. */
fun loopVia(destination: I18nText, locale: Locale): String? {
    val name = destination[locale]
    if (name.isEmpty() || LOCALE_ORDER.none { isCircular(destination[it]) }) return null
    return titleCaseName(stripCircular(name))
}

/** Where a loop goes, in words: [loopVia]'s place as "via Tai Kok Tsui". */
fun viaPlace(place: String, locale: Locale): String = when (locale) {
    Locale.ZH_HANT -> "經$place"
    Locale.ZH_HANS -> "经$place"
    else -> "via $place"
}

/**
 * Where a route goes, as every screen says it: "Tuen Mun (North)", or "via Tai Kok Tsui" for a loop. Empty when
 * the operator left it blank. The only reader of a route's destination (`scripts/check-wording.mjs`).
 */
fun headsign(destination: I18nText?, locale: Locale): String {
    val name = destination?.get(locale)?.jsTrim()?.ifEmpty { null } ?: return ""
    return loopVia(destination, locale)?.let { viaPlace(it, locale) } ?: titleCaseName(name)
}

/** Takes a trailing `(ST311)` off a name. */
fun splitStopCode(name: String): StopCodeSplit {
    val (label, code) = TRAILING_CODE.matchEntire(name)?.destructured ?: return StopCodeSplit(name)
    return StopCodeSplit(label, code)
}

@Serializable
data class StopNameSplit(val title: String, val detail: String? = null)

/** "Belair Garden, Tai Chung Kiu Road" as a title and the quieter words after its first comma. */
fun splitStopName(label: String): StopNameSplit {
    val (title, detail) = FIRST_COMMA.matchEntire(label)?.destructured ?: return StopNameSplit(label)
    return StopNameSplit(title, detail)
}

/** Equal keys mean two spellings of one name. */
fun poleNameKey(label: String): String = label.lowercase().replace(INVISIBLE_IN_A_NAME, "")

/** Whether this is a code, and not a name that was in brackets. */
fun isFlagCode(text: String): Boolean = FLAG_CODE.matches(text)

/** The code on the pole's flag, borrowed from another language when this one omits it. */
fun poleFlagCode(name: I18nText, locale: Locale): String? =
    splitStopCode(name[locale]).code
        ?: LOCALE_ORDER.filter { it != locale }
            .firstNotNullOfOrNull { other ->
                splitStopCode(name[other]).code?.takeIf(::isFlagCode)
            }

/** Softens an ALL-CAPS name; one with any lower case is already someone's choice. */
fun titleCaseName(name: String): String {
    if (name.none { it in 'A'..'Z' } || name.any { it in 'a'..'z' }) return name
    var first = true
    return WORD.replace(name) { match ->
        val wasFirst = first
        first = false
        val lower = match.value.lowercase()
        when {
            match.value.uppercase() in KEEP_UPPER || INITIALS.matches(match.value) -> match.value.uppercase()
            !wasFirst && lower in SMALL_WORDS -> lower
            else -> lower.replaceFirstChar { it.uppercaseChar() }
        }
    }
}
