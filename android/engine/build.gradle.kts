// Pure Kotlin: dictionary, n-grams, prediction, autocorrect, gesture decoder. No Android imports,
// so everything here runs in plain JVM unit tests.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin { jvmToolchain(17) }

dependencies {
    testImplementation(libs.junit)
}

// The bundled dictionary lives in the ime module's assets; tests read it from there.
tasks.test {
    systemProperty("echo.dict", rootProject.file("ime/src/main/assets/dict/en_main.ecd").absolutePath)
    maxHeapSize = "1g"
}
