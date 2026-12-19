import groovy.json.JsonSlurper
import java.security.MessageDigest

plugins {
    id("com.android.application") version "9.1.1" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10" apply false
    kotlin("jvm") version "2.2.10" apply false
}

val core = file("native/NS2ProCore")
val lock = file("native/NS2ProCore.lock.json")
tasks.register("verifyCore") {
    inputs.file(lock)
    inputs.files(fileTree(core) { exclude("target/**") })
    doLast {
        val expected = (JsonSlurper().parse(lock) as Map<*, *>)["files"] as List<*>
        val actual = core.walkTopDown().onEnter { it.name != "target" }.filter { it.isFile }.map { file ->
            val hash = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
            hash.joinToString("") { "%02X".format(it) } + "  " + file.relativeTo(core).invariantSeparatorsPath
        }.toSet()
        check(actual == expected.toSet()) { "NS2ProCore differs from the pinned snapshot. Sync the source and lock together." }
    }
}
