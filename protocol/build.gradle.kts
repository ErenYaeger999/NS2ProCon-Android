plugins { kotlin("jvm") }
kotlin { jvmToolchain(21); compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
dependencies { testImplementation("junit:junit:4.13.2") }

// Exercise the production JNI adapter from JUnit, including when the build host is not Android.
val nativeDir = layout.buildDirectory.dir("rust")
val hostLibrary = System.mapLibraryName("ns2protocol")
val buildHostCore by tasks.registering(Exec::class) {
    dependsOn(":verifyCore")
    inputs.files(rootProject.fileTree("native") { exclude("**/target/**") })
    outputs.file(nativeDir.map { it.file("debug/$hostLibrary") })
    workingDir(rootProject.file("native/bridge"))
    commandLine("cargo", "build", "--locked", "--target-dir", nativeDir.get().asFile)
    if (gradle.startParameter.isOffline) args("--offline")
}
tasks.test {
    dependsOn(buildHostCore)
    inputs.file(nativeDir.map { it.file("debug/$hostLibrary") })
    systemProperty("java.library.path", nativeDir.get().dir("debug").asFile.absolutePath)
}
