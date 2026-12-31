// Static data from SQLite, live times from the operators. Plain JVM: the app supplies the SQLite
// driver, and tests use the bundled one, so all of this runs without an emulator.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin { jvmToolchain(17) }

dependencies {
    api(project(":kernel"))
    api(libs.sqlite)
    api(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.sqlite.bundled)
    testRuntimeOnly(libs.junit.launcher)
}

// Read in place: the emitter owns the schema, and its output is the dataset the app ships.
val emitter = rootDir.resolve("../edge/scripts/build-sqlite.mts")
val dataset = rootDir.resolve("app/src/main/assets/nextbus.db")
val mapEmitter = rootDir.resolve("../edge/scripts/build-map.mts")
val map = rootDir.resolve("app/src/main/assets/map.db")

tasks.test {
    useJUnitPlatform { excludeTags("live") }
    inputs.files(emitter, mapEmitter).withPathSensitivity(PathSensitivity.NONE)
    inputs.files(dataset, map).withPathSensitivity(PathSensitivity.NONE)
    systemProperty("nextbus.emitter", emitter.path)
    systemProperty("nextbus.dataset", dataset.path)
    systemProperty("nextbus.map.emitter", mapEmitter.path)
    systemProperty("nextbus.map", map.path)
}

// Asks the real operators, so it is run by hand: ./gradlew :data:liveSmoke
tasks.register<Test>("liveSmoke") {
    useJUnitPlatform { includeTags("live") }
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    systemProperty("nextbus.dataset", dataset.path)
    testLogging { showStandardStreams = true }
    outputs.upToDateWhen { false }
}
