package io.github.ns2pro.android

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import java.io.File
import java.security.MessageDigest

// An unmodified, pinned release. Only this file can be shared with the OS installer.
object ShizukuInstaller {
    const val BUILD = "13.6.0"
    const val DIGEST = "6E273AB0E991C4E79BC8B1BBB9B9DD739CCAC1A8712A541A214078886B7B790F"
    private val signer = "268B5590E868FB08BAE7E0AC413564CD1FF88F5CCFF74AF9DBD0DC918E30DB30"
        .chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    fun trusted(ctx: Context) = ctx.packageManager.hasSigningCertificate(
        SHIZUKU_PACKAGE, signer, PackageManager.CERT_INPUT_SHA256)

    fun permission(ctx: Context) = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        "package:${ctx.packageName}".toUri())

    fun packageFile(ctx: Context): File {
        val folder = File(ctx.cacheDir,"installer").apply { mkdirs() }
        val apk = File(folder,"shizuku.apk")
        val hash = MessageDigest.getInstance("SHA-256")
        ctx.assets.open("shizuku.apk").use { input ->
            apk.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    hash.update(buffer,0,n)
                    out.write(buffer,0,n)
                }
            }
        }
        if (hash.digest().joinToString("") { "%02X".format(it) } != DIGEST) {
            apk.delete()
            error("安装包校验失败")
        }
        return apk
    }

    fun install(ctx: Context, apk: File) = Intent(Intent.ACTION_VIEW)
        .setDataAndType(FileProvider.getUriForFile(ctx,"${ctx.packageName}.installer",apk),
            "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    // Only Android's native directory for the verified manager is accepted.
    @Suppress("DEPRECATION")
    fun starter(ctx: Context): String {
        check(trusted(ctx)) { "无法核实 Shizuku 签名" }
        val dir = ctx.packageManager.getApplicationInfo(SHIZUKU_PACKAGE,0).nativeLibraryDir
        val path = File(dir,"libshizuku.so").absolutePath
        check(validStarter(path)) { "无法识别 Shizuku 启动路径" }
        return path
    }
    fun validStarter(path: String) =
        Regex("""/data/app/(?:~~[A-Za-z0-9_=-]+/)?moe\.shizuku\.privileged\.api-[A-Za-z0-9_=-]+/lib/(?:arm|arm64|x86|x86_64)/libshizuku\.so""").matches(path)
}
