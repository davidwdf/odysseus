// The domain rules, ported from packages/core. No Android and no I/O, so this module can become a
// Kotlin Multiplatform source set for iOS without a rewrite.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(libs.kotlinx.serialization.json)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.launcher)
}

// The corpus is read in place, never copied, so this suite cannot pass against a stale one.
val specDir = rootDir.resolve("../../packages/core/spec")

tasks.test {
    useJUnitPlatform()
    inputs.dir(specDir).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("nextbus.spec", specDir.absolutePath)
}
