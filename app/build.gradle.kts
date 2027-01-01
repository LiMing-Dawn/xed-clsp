import com.google.gson.JsonParser
import java.net.URI
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.limingdawn.xed.clsp"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.limingdawn.xed.clsp"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "1.0.1"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildTypes {
        // Ordinary dependency shrinking in both packaged variants; no renaming or optimization.
        configureEach {
            isMinifyEnabled = true
            proguardFiles("proguard-rules.pro")
        }
        release {
            // Xed imports the APK from the extension archive. Use the local debug key
            // for test artifacts; do not publish a production signing key.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
}

kotlin { jvmToolchain(21) }

val sdkJar = layout.buildDirectory.file("xed-sdk/sdk.jar")
fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(65536)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

val downloadLatestJar = tasks.register("downloadLatestJar") {
    outputs.file(sdkJar)
    outputs.upToDateWhen { false }
    doLast {
        val api = URI.create("https://api.github.com/repos/Xed-Editor/Xed-Editor/releases/tags/sdk-latest")
            .toURL().openConnection()
        api.connectTimeout = 15000
        api.readTimeout = 30000
        api.setRequestProperty("Accept", "application/vnd.github+json")
        System.getenv("GITHUB_TOKEN")?.takeIf { it.isNotBlank() }?.let {
            api.setRequestProperty("Authorization", "Bearer $it")
        }
        val asset = api.getInputStream().bufferedReader().use {
            JsonParser.parseReader(it).asJsonObject.getAsJsonArray("assets")
                .map { item -> item.asJsonObject }
                .single { item -> item.get("name").asString == "sdk.jar" }
        }
        val expected = asset.get("digest")?.takeUnless { it.isJsonNull }?.asString
            ?.removePrefix("sha256:") ?: error("Official SDK SHA-256 is missing")
        check(expected.matches(Regex("[a-fA-F0-9]{64}"))) { "Invalid SDK digest" }
        val out = sdkJar.get().asFile
        if (out.isFile && sha256(out).equals(expected, ignoreCase = true)) return@doLast
        out.parentFile.mkdirs()
        val tmp = File(out.parentFile, "sdk.jar.part")
        try {
            val download = URI.create(asset.get("browser_download_url").asString).toURL().openConnection()
            download.connectTimeout = 15000
            download.readTimeout = 120000
            download.getInputStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
            check(sha256(tmp).equals(expected, ignoreCase = true)) { "SDK SHA-256 mismatch" }
            ZipFile(tmp).use { zip ->
                check(zip.getEntry("com/rk/extension/ExtensionAPI.class") != null) { "Invalid Xed SDK" }
            }
            Files.move(tmp.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally { tmp.delete() }
    }
}

dependencies {
    compileOnly(files(sdkJar).builtBy(downloadLatestJar))
    compileOnly(libs.androidx.annotation)
    compileOnly(libs.androidx.appcompat) // Host's composableDialog uses AppCompat AlertDialog.
    compileOnly(libs.lsp4j)
    compileOnly(libs.gson)
    // Xed already provides these exact runtime libraries. Never package a second copy.
    compileOnly(libs.kotlin.stdlib)
    compileOnly(libs.kotlinx.coroutines)
    compileOnly(platform(libs.androidx.compose.bom))
    compileOnly(libs.androidx.compose.runtime)
    compileOnly(libs.androidx.compose.ui)
    compileOnly(libs.androidx.compose.material3)
    implementation("org.apache.commons:commons-compress:1.28.0")
    implementation("org.tukaani:xz:1.10")
    // The host supplies Compose for the extension APK, but local JVM tests
    // have their own classpath and also run the Compose compiler plugin.
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.runtime)
    testImplementation(libs.gson)
    testImplementation(libs.kotlin.stdlib)
    testImplementation(libs.kotlinx.coroutines)
    testImplementation("junit:junit:4.13.2")
}
configurations.configureEach {
    if (name == "debugRuntimeClasspath" || name == "releaseRuntimeClasspath") {
        exclude(group = "org.jetbrains.kotlin")
        exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-coroutines-core")
        exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-coroutines-core-jvm")
        exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-coroutines-android")
    }
}
tasks.named("preBuild") { dependsOn(downloadLatestJar) }

fun registerPackageTask(variant: String) {
    val capitalized = variant.replaceFirstChar { it.uppercase() }
    val apkDir = layout.buildDirectory.dir("outputs/apk/$variant")
    tasks.register<Zip>("buildExtension$capitalized") {
        dependsOn("assemble$capitalized")
        archiveFileName.set("com.limingdawn.xed.clsp.xed")
        destinationDirectory.set(rootProject.layout.projectDirectory.dir("output/$variant"))
        from(apkDir) {
            include("*.apk")
            rename { "extension.apk" }
        }
        from(rootProject.file("manifest.json"))
        from(rootProject.file("icon.png"))
        from(rootProject.file("README.md"))
        from(rootProject.file("CHANGELOG.md"))
        includeEmptyDirs = false
        doFirst {
            check(apkDir.get().asFile.listFiles()?.count { it.extension == "apk" } == 1) {
                "Expected exactly one $variant APK"
            }
        }
    }
}
registerPackageTask("debug")
registerPackageTask("release")
