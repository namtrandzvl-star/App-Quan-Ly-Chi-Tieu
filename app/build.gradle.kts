import com.android.build.api.dsl.ManagedVirtualDevice

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.kapt")
}
android {
    namespace = "vn.namtran.chitieu"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "vn.namtran.chitieu"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "0.1.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    testOptions.managedDevices.allDevices {
        create<ManagedVirtualDevice>("pixelApi34") {
            device = "Pixel 6"
            apiLevel = 34
            systemImageSource = "google"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin {
    jvmToolchain(17)
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.room:room-runtime:2.7.1")
    implementation("androidx.room:room-ktx:2.7.1")
    kapt("androidx.room:room-compiler:2.7.1")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.05.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.6.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
kapt {
    arguments {
        arg("room.schemaLocation", "$projectDir/schemas")
    }
}
tasks.withType<Test>().configureEach {
    systemProperty("qa.fixture", rootProject.file("docs/qa/transactions-fixture.json").absolutePath)
}

tasks.register("verifyDebugUpdate") {
    group = "verification"
    description = "Verify the debug APK can upgrade the supplied previous APK."
    dependsOn("assembleDebug")
    val previousApk = providers.gradleProperty("previousApk")
    val candidate = layout.buildDirectory.file("outputs/apk/debug/app-debug.apk")
    val sdk = androidComponents.sdkComponents.sdkDirectory
    doLast {
        val previous = rootProject.file(previousApk.orNull ?: error("Set -PpreviousApk to the previous APK."))
        check(previous.isFile) { "Previous APK not found: $previous" }
        val current = candidate.get().asFile
        val tools = sdk.get().asFile.resolve("build-tools/35.0.0")
        val windows = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
        val java = file(System.getProperty("java.home")).resolve(if (windows) "bin/java.exe" else "bin/java")
        val aapt = tools.resolve(if (windows) "aapt.exe" else "aapt")

        fun run(vararg command: String): String =
            providers.exec { commandLine(*command) }.standardOutput.asText.get()

        fun certificates(apk: File): Set<String> =
            run(java.path, "-jar", tools.resolve("lib/apksigner.jar").path, "verify", "--print-certs", apk.path)
                .lineSequence()
                .filter { it.startsWith("Signer #") && it.contains(" certificate SHA-256 digest: ") }
                .map { it.substringAfterLast(": ").lowercase() }
                .toSet()
                .also { check(it.isNotEmpty()) { "No signing certificate found in " + apk.name } }

        fun identity(apk: File): Pair<String, Long> {
            val packageLine = run(aapt.path, "dump", "badging", apk.path)
                .lineSequence().first { it.startsWith("package:") }
            val name = packageLine.substringAfter("name='").substringBefore("'")
            val version = packageLine.substringAfter("versionCode='").substringBefore("'").toLong()
            return name to version
        }

        val (previousId, previousVersion) = identity(previous)
        val (currentId, currentVersion) = identity(current)
        check(currentId == previousId) { "APK application IDs differ." }
        check(currentVersion > previousVersion) { "The update versionCode must be higher than the previous APK." }
        check(certificates(current) == certificates(previous)) { "APK signing certificates differ." }
        logger.lifecycle("Verified update for $currentId ($previousVersion → $currentVersion).")
    }
}
