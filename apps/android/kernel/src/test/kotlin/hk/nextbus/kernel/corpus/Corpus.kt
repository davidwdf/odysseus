// Runs packages/core/spec/*.spec.json against the Kotlin port.
//
// To add a module: write `val fooSpec = spec("foo") { group("bar") { a: BarArgs -> bar(a.x) } }`,
// add it to `SPECS` in CorpusTest.kt, and delete its lines from `PENDING` there.
//
// The rule's result is encoded to JSON and compared with `expect` as a tree, so a field either side
// lacks is a failure. Anything the rule returns must be @Serializable, or be projected to a map.
package hk.nextbus.kernel.corpus

import java.io.File
import kotlin.math.abs
import kotlin.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.encodeToJsonElement
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.fail

/** Strict on purpose: an argument the Kotlin args class does not declare must not be ignored. */
val SpecJson = Json {
    encodeDefaults = true
    classDiscriminator = "kind"
    allowSpecialFloatingPointValues = true // the corpus spells non-finite numbers "NaN" and "Infinity"
}

@Serializable
data class SpecFile(
    @SerialName("\$schema") val schema: String? = null,
    val module: String,
    val source: String,
    val version: Int,
    val doc: String,
    val groups: Map<String, SpecGroup>,
)

@Serializable
data class SpecGroup(val doc: String, val cases: List<SpecCase>)

@Serializable
data class SpecCase(
    val name: String,
    val why: String? = null,
    /** Behaviour agreed to be wrong everywhere until fixed everywhere. It still asserts. */
    val knownDefect: Boolean = false,
    val args: JsonElement,
    val expect: JsonElement,
)

object Corpus {
    private val dir = File(checkNotNull(System.getProperty("nextbus.spec")) { "nextbus.spec is not set" })

    val files: Map<String, SpecFile> by lazy {
        dir.listFiles { file -> file.name.endsWith(".spec.json") }.orEmpty()
            .sortedBy { it.name }
            .associate { file ->
                val spec = SpecJson.decodeFromString<SpecFile>(file.readText())
                check(file.name == "${spec.module}.spec.json") { "${file.name} says it is ${spec.module}" }
                spec.module to spec
            }
            .also { check(it.isNotEmpty()) { "no *.spec.json in $dir" } }
    }

    fun cases(module: String, group: String): List<SpecCase> {
        val file = checkNotNull(files[module]) { "no $module.spec.json" }
        val found = checkNotNull(file.groups[group]) { "$module.spec.json has no group \"$group\"" }
        check(found.cases.isNotEmpty()) { "$module#$group has no cases" }
        return found.cases
    }
}

/** A corpus clock reading, in epoch milliseconds. Never read the real clock in a rule or a test. */
fun at(nowIso: String): Long = Instant.parse(nowIso).toEpochMilliseconds()

/**
 * How a group's rows compare where `expect` alone cannot say.
 *
 * A row's own `tolerance` already covers the doubles beside it. Integers always compare exactly.
 */
class Matching(
    /** Tolerances by field name; these win over the row's. */
    val tolerances: Map<String, Double> = emptyMap(),
    /** Fields that rows may leave out of `expect`. */
    val mayOmit: Set<String> = emptySet(),
)

class ModuleSpec(val module: String) {
    val rules = LinkedHashMap<String, (SpecCase) -> List<String>>()

    inline fun <reified A, reified R> group(
        name: String,
        matching: Matching = Matching(),
        crossinline rule: (A) -> R,
    ) {
        val previous = rules.put(name) { case ->
            val actual = SpecJson.encodeToJsonElement(rule(SpecJson.decodeFromJsonElement<A>(case.args)))
            differences(case.expect, actual, matching)
        }
        check(previous == null) { "$module#$name is declared twice" }
    }

    val groupIds: List<String> get() = rules.keys.map { "$module#$it" }

    fun tests(): List<DynamicTest> = rules.flatMap { (group, run) ->
        val id = "$module#$group"
        val cases = runCatching { Corpus.cases(module, group) }
            .getOrElse { problem -> return@flatMap listOf(dynamicTest(id) { throw problem }) }
        cases.map { case ->
            dynamicTest("$id · ${case.name}") {
                val problems = run(case)
                if (problems.isNotEmpty()) {
                    fail("$id · ${case.name}\n${problems.joinToString("\n")}\nwhy: ${case.why}")
                }
            }
        }
    }
}

fun spec(module: String, declare: ModuleSpec.() -> Unit): ModuleSpec =
    ModuleSpec(module).apply(declare)

/** Every way [actual] departs from [expect]. In an object, null and absent are the same thing. */
fun differences(
    expect: JsonElement,
    actual: JsonElement,
    matching: Matching = Matching(),
    path: String = "result",
    tolerance: Double = 0.0,
): List<String> {
    val mismatch = listOf("$path: expected $expect, got $actual")
    return when (expect) {
        is JsonObject -> {
            if (actual !is JsonObject) return mismatch
            val rowTolerance = expect["tolerance"].takeIf { "tolerance" !in actual }
            val inherited = (rowTolerance as? JsonPrimitive)?.doubleOrNull ?: tolerance
            val expected = if (rowTolerance == null) expect else expect - "tolerance"
            (expected.keys + actual.keys).flatMap { key ->
                val want = expected[key] ?: JsonNull
                val got = actual[key] ?: JsonNull
                if (key !in expected && key in matching.mayOmit) emptyList()
                else differences(
                    want, got, matching, "$path.$key", matching.tolerances[key] ?: inherited,
                )
            }
        }
        is JsonArray -> {
            if (actual !is JsonArray || actual.size != expect.size) return mismatch
            expect.indices.flatMap { i ->
                differences(expect[i], actual[i], matching, "$path[$i]", tolerance)
            }
        }
        is JsonPrimitive ->
            if (actual is JsonPrimitive && samePrimitive(expect, actual, tolerance)) emptyList()
            else mismatch
    }
}

private fun samePrimitive(expect: JsonPrimitive, actual: JsonPrimitive, tolerance: Double): Boolean {
    if (expect == actual) return true
    if (expect.isString || actual.isString) return false
    val want = expect.doubleOrNull ?: return false
    val got = actual.doubleOrNull ?: return false
    val isInteger = actual.content.toLongOrNull() != null // Kotlin always writes a Double with a point
    return abs(want - got) <= if (isInteger) 0.0 else tolerance
}
