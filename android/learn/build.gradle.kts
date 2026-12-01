// Pure Kotlin: the learning side of Echo. FSRS scheduling, the review queue, word diffs, checking
// your own fix, and the numbers behind Home and Insights. No Android or Firebase imports, so all of
// it runs in plain JVM tests. The error-tag list (shared/taxonomy.json) is bundled as a resource.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin { jvmToolchain(17) }

sourceSets {
    main {
        resources {
            srcDir(rootProject.file("../shared"))
            include("taxonomy.json")
        }
    }
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}
