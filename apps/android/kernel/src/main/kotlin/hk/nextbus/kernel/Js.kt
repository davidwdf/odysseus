// The JavaScript semantics the shared rules are written in, where Kotlin's own differ.
package hk.nextbus.kernel

import kotlin.math.floor
import kotlin.time.Instant

/** What JavaScript's `\s` matches, for use inside a regex character class. The JVM's and Android's differ. */
internal const val JS_SPACE =
    "\\t\\n\\u000B\\f\\r \\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF"

private val JS_TRIM = Regex("^[$JS_SPACE]+|[$JS_SPACE]+\\z")

internal fun String.jsTrim(): String = replace(JS_TRIM, "")

/** `Math.round`: a half goes up, towards positive infinity. Never returns -0.0. */
internal fun jsRound(x: Double): Double {
    val whole = floor(x)
    return (if (x - whole >= 0.5) whole + 1 else whole) + 0.0
}

/** `x.toFixed(1)`, rounding the exact binary value: 1.15 is stored just below, so it gives "1.1". */
internal fun toFixed1(x: Double): String {
    if (!x.isFinite()) return x.toString()
    if (x < 0) return "-" + toFixed1(-x)
    require(x < 1e15) { "toFixed1 is exact only below 1e15" }
    val bits = x.toRawBits()
    val exponent = (bits ushr 52).toInt() and 0x7FF
    if (exponent == 0) return "0.0"
    val mantissa = (bits and 0xFFFFFFFFFFFFFL) or 0x10000000000000L
    val shift = 1075 - exponent // x == mantissa / 2^shift, and shift >= 3 below 1e15
    val tenths = if (shift > 62) 0 else (mantissa * 10 + (1L shl (shift - 1))) shr shift
    return "${tenths / 10}.${tenths % 10}"
}

private val JS_DECIMAL = Regex("[+-]?([0-9]+\\.?[0-9]*|\\.[0-9]+)([eE][+-]?[0-9]+)?")

/** `Number(s)` for decimals: blank is 0, and null stands for NaN. */
internal fun jsNumber(s: String): Double? {
    val text = s.jsTrim()
    return if (text.isEmpty()) 0.0 else text.takeIf(JS_DECIMAL::matches)?.toDouble()
}

/** `String(n)`: a whole number has no decimal point. */
internal fun jsString(n: Double): String =
    if (n == floor(n) && n > -1e15 && n < 1e15) n.toLong().toString() else n.toString()

/** `Date.parse` for the timestamps the operators send; null stands for NaN. */
internal fun epochMs(iso: String): Long? = Instant.parseOrNull(iso)?.toEpochMilliseconds()

/** `Date#toISOString`, which always writes milliseconds. */
internal fun toIsoString(epochMs: Long): String {
    val seconds = Instant.fromEpochMilliseconds(epochMs - epochMs.mod(1000L)).toString()
    return seconds.removeSuffix("Z") + "." + epochMs.mod(1000).toString().padStart(3, '0') + "Z"
}
