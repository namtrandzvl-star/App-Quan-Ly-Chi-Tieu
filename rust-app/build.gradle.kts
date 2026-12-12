plugins {
    id("com.android.application")
}

data class RustAndroidTarget(val abi: String, val rust: String)

val supportedTargets = listOf(
    RustAndroidTarget("x86_64", "x86_64-linux-android"),
    RustAndroidTarget("arm64-v8a", "aarch64-linux-android")
)
val requestedAbis = providers.gradleProperty("rustAbis").orNull
    ?.split(',')
    ?.map(String::trim)
    ?.toSet() ?: supportedTargets.map { it.abi }.toSet()
val androidTargets = supportedTargets.filter { it.abi in requestedAbis }
require(androidTargets.isNotEmpty() && androidTargets.size == requestedAbis.size) {
    "Set -PrustAbis to a comma-separated list of supported ABIs: " +
        supportedTargets.joinToString { it.abi }
}

val preview = providers.gradleProperty("rustPreview").map(String::toBoolean).getOrElse(false)

android {
    namespace = "vn.namtran.chitieu"
    compileSdk = 35
    buildToolsVersion = "35.0.0"
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = "vn.namtran.chitieu"
        minSdk = 26
        targetSdk = 35
        versionCode = 26
        versionName = "0.2.20"
        testInstrumentationRunner = "vn.namtran.chitieu.RustSmokeInstrumentation"
        ndk.abiFilters.addAll(androidTargets.map { it.abi })
    }

    if (preview) {
        buildTypes.configureEach {
            applicationIdSuffix = ".preview"
            resValue("string", "app_name", "Quản lý chi tiêu (Preview)")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

val nativeProject = layout.projectDirectory.dir("native")
val statementCore = rootProject.layout.projectDirectory.dir("statement-core")
val generatedLibraries = layout.buildDirectory.dir("generated/expenseRust/jni")
val cargoTargetDirectory = layout.buildDirectory.dir("cargo/android")
val sdkDirectory = androidComponents.sdkComponents.sdkDirectory
val ndkVersion = requireNotNull(android.ndkVersion)
val minimumSdk = requireNotNull(android.defaultConfig.minSdk)
val hostOs = providers.systemProperty("os.name").get()
val windowsHost = hostOs.startsWith("Windows", ignoreCase = true)
val ndkHost = when {
    windowsHost -> "windows-x86_64"
    hostOs.startsWith("Mac", ignoreCase = true) -> "darwin-x86_64"
    else -> "linux-x86_64"
}
val executableSuffix = if (windowsHost) ".exe" else ""
val cargoExecutable = providers.environmentVariable("CARGO_HOME")
    .orElse(providers.systemProperty("user.home").map { "$it/.cargo" })
    .map { home ->
        val executable = "cargo$executableSuffix"
        file("$home/bin/$executable").takeIf { it.isFile }?.path ?: executable
    }

val androidRustTasks = androidTargets.map { target ->
    val packagedLibrary = generatedLibraries.map { it.file("${target.abi}/libexpense_rust.so") }
    tasks.register<Exec>("buildRust_" + target.abi.replace('-', '_')) {
        workingDir(nativeProject)
        inputs.files(nativeProject.asFileTree.matching {
            include("Cargo.toml", "Cargo.lock", "build.rs", ".cargo/**", "src/**", "ui/**", "assets/**")
        })
        inputs.files(statementCore.asFileTree.matching { include("Cargo.toml", "src/**") })
        inputs.property("ndkVersion", ndkVersion)
        inputs.property("minSdk", minimumSdk)
        outputs.file(packagedLibrary)

        doFirst {
            val ndk = sdkDirectory.get().asFile.resolve("ndk/$ndkVersion")
            val bin = ndk.resolve("toolchains/llvm/prebuilt/$ndkHost/bin")
            val clang = bin.resolve("clang$executableSuffix")
            check(clang.isFile) { "Install Android NDK $ndkVersion in the configured Android SDK." }
            val compilerTarget = "--target=${target.rust}$minimumSdk"
            val targetSuffix = target.rust.replace('-', '_')
            val cargoVariable = "CARGO_TARGET_" + targetSuffix.uppercase()
            environment("ANDROID_NDK", ndk.absolutePath)
            environment("${cargoVariable}_LINKER", clang.absolutePath)
            environment("${cargoVariable}_RUSTFLAGS", "-C link-arg=$compilerTarget")
            environment("CC_$targetSuffix", clang.absolutePath)
            environment("CFLAGS_$targetSuffix", compilerTarget)
            environment("CXX_$targetSuffix", bin.resolve("clang++$executableSuffix").absolutePath)
            environment("CXXFLAGS_$targetSuffix", compilerTarget)
            environment("AR_$targetSuffix", bin.resolve("llvm-ar$executableSuffix").absolutePath)
            commandLine(cargoExecutable.get(), "rustc", "--locked", "--release", "--lib",
                "--target", target.rust, "--target-dir", cargoTargetDirectory.get().asFile.absolutePath,
                "--", "-C", "link-arg=-Wl,-z,defs")
        }

        doLast {
            cargoTargetDirectory.get().file("${target.rust}/release/libexpense_rust.so").asFile
                .copyTo(packagedLibrary.get().asFile, overwrite = true)
        }
    }
}

abstract class StageExpenseJni : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val libraries: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val destination: DirectoryProperty

    @get:javax.inject.Inject
    abstract val fileSystem: org.gradle.api.file.FileSystemOperations

    @TaskAction
    fun stage() {
        fileSystem.sync {
            from(libraries.asFileTree)
            into(destination)
        }
    }
}

androidComponents.onVariants { variant ->
    val stageRust = tasks.register<StageExpenseJni>("stageExpenseJni_" + variant.name) {
        libraries.from(generatedLibraries.map { directory ->
            directory.asFileTree.matching {
                include(androidTargets.map { "${it.abi}/libexpense_rust.so" })
            }
        })
        dependsOn(androidRustTasks)
    }
    variant.sources.jniLibs?.addGeneratedSourceDirectory(stageRust, StageExpenseJni::destination)
}
