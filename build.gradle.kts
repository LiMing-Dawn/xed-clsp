plugins {
    alias(libs.plugins.android.application) apply false
}

buildscript {
    dependencies {
        // AGP 9 defaults to Kotlin 2.2 unless a newer KGP is on the build classpath.
        // Xed SDK uses Kotlin 2.4 metadata.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:${libs.versions.kotlin.get()}")
        classpath(libs.gson)
    }
}
