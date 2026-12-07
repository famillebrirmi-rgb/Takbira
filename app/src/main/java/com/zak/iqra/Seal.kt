package com.zak.iqra

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.webkit.WebResourceResponse
import androidx.webkit.WebViewAssetLoader
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Scellé de l'appli (V2 15).
 * Le contenu (assets/index.html.enc) est chiffré en AES-256-GCM avec une clé dérivée du certificat
 * qui signe l'APK. Si quelqu'un modifie l'APK et le re-signe, la clé change : le contenu reste illisible.
 * Format : "IQ15" | n | n × (iv12 + clé enveloppée 32 + tag16) | iv12 | contenu chiffré | tag16
 */
object Seal {
    private val MAGIC = "IQ15".toByteArray(Charsets.US_ASCII)
    private val INFO = "iqra-seal-v1".toByteArray(Charsets.US_ASCII)

    /** true si ce build embarque un contenu scellé. */
    @Volatile var sealed = false; private set
    /** true si le contenu a été ouvert avec la signature de cet APK. */
    @Volatile var opened = false; private set

    private fun hex(s: String): ByteArray {
        val c = s.filter { it.isLetterOrDigit() }
        return ByteArray(c.length / 2) { c.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    /** Sel du build, stocké en deux moitiés dans BuildConfig. */
    private fun salt(): ByteArray {
        val a = hex(BuildConfig.S1); val b = hex(BuildConfig.S2)
        return ByteArray(minOf(a.size, b.size)) { (a[it].toInt() xor b[it].toInt()).toByte() }
    }

    /** Empreinte SHA-256 du certificat qui a signé cet APK. */
    @Suppress("DEPRECATION")
    fun certSha256(ctx: Context): ByteArray = try {
        val pm = ctx.packageManager
        val sig = if (Build.VERSION.SDK_INT >= 28) {
            val info = pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
            info?.apkContentsSigners?.firstOrNull()
        } else {
            pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNATURES).signatures?.firstOrNull()
        }
        if (sig == null) ByteArray(32) else MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
    } catch (_: Exception) { ByteArray(32) }

    fun certShort(ctx: Context): String =
        certSha256(ctx).take(6).joinToString(":") { "%02X".format(it) }

    private fun gcm(key: ByteArray, data: ByteArray, off: Int, len: Int): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, data, off, 12))
        c.updateAAD(MAGIC)
        return c.doFinal(data, off + 12, len - 12)
    }

    /** Ouvre un contenu scellé ; null si la signature de l'APK n'est pas une signature autorisée. */
    fun open(ctx: Context, raw: ByteArray): ByteArray? {
        try {
            if (raw.size < 64 || !raw.copyOfRange(0, 4).contentEquals(MAGIC)) return null
            val n = raw[4].toInt() and 0xFF
            val slot = 12 + 32 + 16
            val body = 5 + n * slot
            if (n == 0 || raw.size < body + 28) return null
            val kek = MessageDigest.getInstance("SHA-256").digest(certSha256(ctx) + salt() + INFO)
            for (i in 0 until n) {
                val k: ByteArray = (try { gcm(kek, raw, 5 + i * slot, slot) } catch (_: Exception) { null }) ?: continue
                return gcm(k, raw, body, raw.size - body)
            }
        } catch (_: Exception) { }
        return null
    }

    /** Sert /assets/ : la page scellée est déchiffrée en mémoire, jamais écrite sur le disque. */
    class Handler(private val ctx: Context) : WebViewAssetLoader.PathHandler {
        private val plain = WebViewAssetLoader.AssetsPathHandler(ctx)
        @Volatile private var page: ByteArray? = null

        init { sealed = try { ctx.assets.open("index.html.enc").close(); true } catch (_: Exception) { false } }

        override fun handle(path: String): WebResourceResponse? {
            if (path != "index.html" || !sealed) return plain.handle(path)
            val bytes = page ?: synchronized(this) {
                page ?: (try { open(ctx, ctx.assets.open("index.html.enc").use { it.readBytes() }) } catch (_: Exception) { null })?.also { page = it; opened = true }
            }
            val out = bytes ?: TAMPERED.toByteArray(Charsets.UTF_8)
            return WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(out))
        }
    }

    private const val TAMPERED = """<!doctype html><html lang="fr"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<body style="margin:0;background:#071A14;color:#EDEAE0;font:17px/1.6 sans-serif;display:flex;min-height:100vh;align-items:center;justify-content:center">
<div style="max-width:420px;padding:32px;text-align:center"><div style="font-size:56px">🛡️</div>
<h1 style="color:#DCC49A;font-size:22px">Cette copie de Takbira a été modifiée</h1>
<p>Elle n'a pas été signée par son auteur : son contenu ne peut pas être garanti. Par respect pour le Coran et la Sunna, elle ne s'ouvre pas.</p>
<p style="color:#8E8E93">Désinstalle-la et installe la version officielle.</p></div></body></html>"""
}
