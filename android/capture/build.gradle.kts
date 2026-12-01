// Pure Kotlin: when to capture a message, the filters and the privacy rules. No Android imports,
// so the rules are covered by plain JVM tests. The rules themselves live in shared/capture-rules.json
// (also read by the Mac tracker) and are bundled as a resource.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin { jvmToolchain(17) }

sourceSets {
    main {
        resources {
            srcDir(rootProject.file("../shared"))
            include("capture-rules.json")
        }
    }
}

dependencies {
    api(project(":engine"))
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}

tasks.test {
    systemProperty("echo.dict", rootProject.file("ime/src/main/assets/dict/en_main.ecd").absolutePath)
    systemProperty("echo.fixtures", rootProject.file("../shared/capture-fixtures.json").absolutePath)
    maxHeapSize = "1g"
}
