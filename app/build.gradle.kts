import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "io.github.ns2pro.android"
    compileSdk = 36
    ndkVersion = "28.2.13676358"
    defaultConfig {
        // Give the UI tests their own target when the real controller is in use.
        applicationId = if (providers.gradleProperty("isolatedLayout").orNull == "true")
            "io.github.ns2pro.android.preview" else "io.github.ns2pro.android"
        minSdk = 30
        targetSdk = 36
        testInstrumentationRunner = "io.github.ns2pro.android.LayoutCheck"
        versionCode = 6
        versionName = "0.4.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" }
    }
    sourceSets["main"].assets.directories.add(layout.buildDirectory.dir("generated/setupAssets").get().asFile.absolutePath)
    sourceSets["main"].jniLibs.directories.add(layout.buildDirectory.dir("generated/rustJni").get().asFile.absolutePath)
    packaging { jniLibs.useLegacyPackaging = true }
    buildFeatures { compose = true; aidl = true }
}
// Locked inputs for the local, user-confirmed Shizuku installer and pairing client.
// Keep the signed upstream APK intact. Nothing is downloaded by the phone.
val jit = "https://jitpack.io/com/github/MuntashirAkon"
val central = "https://repo.maven.apache.org/maven2/org"
val setupFiles = listOf(
    "https://github.com/RikkaApps/Shizuku/releases/download/v13.6.0/shizuku-v13.6.0.r1086.2650830c-release.apk" to
        "6E273AB0E991C4E79BC8B1BBB9B9DD739CCAC1A8712A541A214078886B7B790F",
    "$jit/libadb-android/3.1.1/libadb-android-3.1.1.aar" to
        "E6FCB495A20A507CA4A125AFC9C554E838A84B3A15FBCC29F7DEAFD0F88BBB58",
    "$jit/spake2-java/spake2-android/2.2.1/spake2-android-2.2.1.aar" to
        "8798FB6C04B5D53A6307ED9481E9AFE563227ABD4E8B9E917C8514FA850071BB",
    "$central/conscrypt/conscrypt-android/2.5.3/conscrypt-android-2.5.3.aar" to
        "551AE4E301C571760D1791E647DB6ED1DCB10D34DCAE7AA12B67F220F2CE98D1",
    "$central/bouncycastle/bcprov-jdk15to18/1.81/bcprov-jdk15to18-1.81.jar" to
        "0EF9C4D9536719AAA1C92A7C694D87981FA9D4D64DD9479CC322A08AEBBC651E"
)
val setupCache = rootProject.file(".gradle/controller-setup")
val offlineBuild = gradle.startParameter.isOffline
val setupAssets = layout.buildDirectory.file("generated/setupAssets/shizuku.apk")
val prepareSetup by tasks.registering {
    inputs.property("pinnedFiles",setupFiles.toMap())
    outputs.file(setupAssets)
    outputs.files(setupFiles.map { setupCache.resolve(it.first.substringAfterLast('/')) })
    doLast {
        setupCache.mkdirs()
        fun valid(file: File, expected: String): Boolean {
            if (!file.isFile) return false
            val digest = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
            return digest.joinToString("") { "%02X".format(it) } == expected
        }
        for ((url,digest) in setupFiles) {
            val file = setupCache.resolve(url.substringAfterLast('/'))
            if (!valid(file,digest)) {
                check(!offlineBuild) { "Missing verified ${file.name}. Build once without --offline." }
                val tmp = temporaryDir.resolve(file.name)
                URI(url).toURL().openConnection().apply {
                    connectTimeout = 20000
                    readTimeout = 120000
                }.getInputStream().use { src -> tmp.outputStream().use { src.copyTo(it) } }
                check(valid(tmp,digest)) { "Unexpected checksum for ${file.name}" }
                tmp.copyTo(file,overwrite=true)
            }
            if (file.extension == "apk") file.copyTo(setupAssets.get().asFile,overwrite=true)
        }
    }
}
val setupClasspath = files(setupFiles.filterNot { it.first.endsWith(".apk") }
    .map { setupCache.resolve(it.first.substringAfterLast('/')) }).builtBy(prepareSetup)
tasks.named("preBuild") { dependsOn(prepareSetup) }

dependencies {
    implementation(setupClasspath)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation(project(":protocol"))
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.foundation:foundation:1.9.3")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}

val rustTargets = mapOf(
    "arm64-v8a" to "aarch64-linux-android", "armeabi-v7a" to "armv7-linux-androideabi",
    "x86" to "i686-linux-android", "x86_64" to "x86_64-linux-android"
)
val os = System.getProperty("os.name")
val host = when {
    os.startsWith("Windows") -> "windows-x86_64"
    os.startsWith("Mac") -> "darwin-x86_64"
    else -> "linux-x86_64"
}
val ndk = androidComponents.sdkComponents.ndkDirectory
val rustDir = layout.buildDirectory.dir("rust")
val api = android.defaultConfig.minSdk!!
val nativeSources = rootProject.fileTree("native") { exclude("**/target/**") }
val stageCore by tasks.registering(Sync::class) {
    into(layout.buildDirectory.dir("generated/rustJni"))
}
rustTargets.forEach { (abi, target) ->
    val binary = rustDir.map { it.file("$target/release/libns2protocol.so") }
    val compile = tasks.register<Exec>("buildRust" + abi.replace("-", "")) {
        dependsOn(":verifyCore")
        inputs.files(nativeSources)
        inputs.property("api", api)
        inputs.property("ndk", android.ndkVersion!!)
        outputs.file(binary)
        val clang = ndk.get().file("toolchains/llvm/prebuilt/$host/bin/clang" + if (host.startsWith("windows")) ".exe" else "")
        val flags = mutableListOf("-Clink-arg=--target=$target$api", "-Clink-arg=-Wl,-z,max-page-size=16384")
        providers.environmentVariable("NS2_RUST_SYSROOT").orNull?.let { flags.add("--sysroot=$it") }
        environment("CARGO_ENCODED_RUSTFLAGS", flags.joinToString("\u001f"))
        environment("CARGO_TARGET_" + target.uppercase().replace('-', '_') + "_LINKER", clang.asFile.absolutePath)
        workingDir(rootProject.file("native/bridge"))
        commandLine("cargo","build","--locked","--release","--target",target,"--target-dir",rustDir.get().asFile)
        if (gradle.startParameter.isOffline) args("--offline")
    }
    stageCore.configure {
        dependsOn(compile)
        from(binary) { into(abi) }
    }
}
tasks.named("preBuild") { dependsOn(stageCore) }
