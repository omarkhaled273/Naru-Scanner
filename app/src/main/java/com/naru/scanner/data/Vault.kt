package com.naru.scanner.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.naru.scanner.util.stripPdf
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class VaultItem(val id: String, val name: String, val size: Long, val addedAt: Long)

/**
 * الخزنة: ملفات متشفّرة AES-256 جوه الموبايل وبتتفتح برقم سري.
 * لكل ملف مفتاح لوحده، والمفتاح ده متشفّر بمفتاح جوه Android Keystore (مابيطلعش من الموبايل).
 * الملفات مش بتتنسخ لفولدر Documents ولا للنسخ الاحتياطي.
 */
object Vault {
    private const val ALIAS = "naru_vault"
    private const val CHUNK = 256 * 1024
    private const val MAGIC = 0x4E525631 // NRV1
    private const val ROUNDS = 120_000

    var unlocked by mutableStateOf(false)
        private set

    /** منع تصوير الشاشة وظهور المحتوى في التطبيقات الأخيرة (الاختبارات بس بتقفله). */
    var secureScreen = true

    private fun prefs(ctx: Context): SharedPreferences = ctx.getSharedPreferences("naru_vault", Context.MODE_PRIVATE)
    private fun dir(ctx: Context) = File(ctx.noBackupFilesDir, "vault").also { it.mkdirs() }

    /** النسخ المفتوحة للعرض (بتتمسح أول ما الخزنة تتقفل). */
    fun openDir(ctx: Context) = File(Library.viewOnlyDir(ctx), "vault")
    fun isOpened(ctx: Context, f: File) = f.absolutePath.startsWith(openDir(ctx).absolutePath + File.separator)

    // ───────────── الرقم السري ─────────────

    /** في الخزنة رقم سري؟ (لو التطبيق اتنقل لموبايل تاني الملفات نفسها مابتتنقلش) */
    fun hasPin(ctx: Context): Boolean = prefs(ctx).getString("hash", null) != null

    private fun hash(pin: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pin.toCharArray(), salt, ROUNDS, 256)).encoded

    fun setPin(ctx: Context, pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs(ctx).edit()
            .putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("hash", Base64.encodeToString(hash(pin, salt), Base64.NO_WRAP))
            .putInt("bad", 0).putLong("until", 0L).apply()
        unlocked = true
    }

    /** ثواني الانتظار الباقية بعد محاولات غلط كتير. */
    fun waitSeconds(ctx: Context): Int =
        ((prefs(ctx).getLong("until", 0L) - System.currentTimeMillis() + 999) / 1000).toInt().coerceIn(0, 3600)

    fun tryPin(ctx: Context, pin: String): Boolean {
        val p = prefs(ctx)
        if (waitSeconds(ctx) > 0) return false
        val salt = Base64.decode(p.getString("salt", "") ?: "", Base64.NO_WRAP)
        val want = Base64.decode(p.getString("hash", "") ?: "", Base64.NO_WRAP)
        val ok = want.isNotEmpty() && MessageDigest.isEqual(hash(pin, salt), want)
        if (ok) {
            p.edit().putInt("bad", 0).putLong("until", 0L).apply()
            unlocked = true
        } else {
            val bad = p.getInt("bad", 0) + 1
            // بعد 5 محاولات: 30 ثانية، وبتزيد مع كل محاولة غلط
            val wait = if (bad >= 5) 30_000L * (1L shl (bad - 5).coerceAtMost(6)) else 0L
            p.edit().putInt("bad", bad).putLong("until", if (wait > 0) System.currentTimeMillis() + wait else 0L).apply()
        }
        return ok
    }

    /** اتأكد بقفل الموبايل (بصمة/رمز) بدل الرقم السري. */
    fun unlockByDevice(ctx: Context) {
        prefs(ctx).edit().putInt("bad", 0).putLong("until", 0L).apply()
        unlocked = true
    }

    fun lock(ctx: Context) {
        if (!unlocked && !openDir(ctx).exists()) return
        unlocked = false
        runCatching { openDir(ctx).deleteRecursively() }
    }

    // ───────────── التشفير ─────────────

    private fun master(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build(),
        )
        return g.generateKey()
    }

    private fun nonce(prefix: ByteArray, n: Int, last: Boolean): ByteArray = ByteArray(12).also {
        prefix.copyInto(it, 0, 0, 7)
        it[7] = if (last) 1 else 0
        for (k in 0 until 4) it[8 + k] = (n ushr (24 - 8 * k)).toByte()
    }

    private fun gcm(mode: Int, key: SecretKey, iv: ByteArray) =
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, key, GCMParameterSpec(128, iv)) }

    private fun encrypt(src: File, out: File, meta: JSONObject) {
        val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val key = SecretKeySpec(raw, "AES")
        val wrap = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, master()) }
        val wrapped = wrap.doFinal(raw)
        val prefix = ByteArray(7).also { SecureRandom().nextBytes(it) }
        DataOutputStream(out.outputStream().buffered(1 shl 16)).use { o ->
            o.writeInt(MAGIC)
            o.writeByte(wrap.iv.size); o.write(wrap.iv)
            o.writeShort(wrapped.size); o.write(wrapped)
            o.write(prefix)
            // البيانات (الاسم والتاريخ) أول قطعة، وبعدها محتوى الملف قطعة قطعة
            var n = 0
            fun chunk(b: ByteArray, len: Int, last: Boolean) {
                val c = gcm(Cipher.ENCRYPT_MODE, key, nonce(prefix, n++, last)).doFinal(b, 0, len)
                o.writeInt(if (last) c.size or (1 shl 30) else c.size)
                o.write(c)
            }
            val m = meta.toString().toByteArray()
            chunk(m, m.size, false)
            src.inputStream().use { input ->
                var cur = ByteArray(CHUNK)
                var len = input.readFully(cur)
                while (true) {
                    val next = ByteArray(CHUNK)
                    val l2 = if (len == CHUNK) input.readFully(next) else 0
                    chunk(cur, len, l2 == 0)
                    if (l2 == 0) break
                    cur = next
                    len = l2
                }
            }
        }
    }

    private fun java.io.InputStream.readFully(b: ByteArray): Int {
        var n = 0
        while (n < b.size) {
            val r = read(b, n, b.size - n)
            if (r < 0) break
            n += r
        }
        return n
    }

    /** بيفك الملف. out = null يعني البيانات بس (الاسم والحجم). */
    private fun decrypt(src: File, out: File?): JSONObject = DataInputStream(src.inputStream().buffered(1 shl 16)).use { i ->
        if (i.readInt() != MAGIC) throw IOException("vault header")
        val iv = ByteArray(i.readUnsignedByte()).also { i.readFully(it) }
        val wrapped = ByteArray(i.readUnsignedShort()).also { i.readFully(it) }
        val raw = gcm(Cipher.DECRYPT_MODE, master(), iv).doFinal(wrapped)
        val key = SecretKeySpec(raw, "AES")
        val prefix = ByteArray(7).also { i.readFully(it) }
        var n = 0
        var last = false
        fun chunk(): ByteArray {
            val h = i.readInt()
            last = h and (1 shl 30) != 0
            val size = h and (1 shl 30).inv()
            if (size < 16 || size > CHUNK + 1024) throw IOException("vault chunk")
            val b = ByteArray(size).also { i.readFully(it) }
            return gcm(Cipher.DECRYPT_MODE, key, nonce(prefix, n++, last)).doFinal(b)
        }
        val meta = JSONObject(String(chunk()))
        if (out != null) {
            out.outputStream().buffered(1 shl 16).use { o ->
                while (!last) o.write(chunk())
            }
            if (!last) throw EOFException()
        }
        meta
    }

    // ───────────── الملفات ─────────────

    /** بينقل ملف للخزنة (الأصلي بيتمسح بعد ما نتأكد إن النسخة المتشفّرة سليمة). */
    fun add(ctx: Context, f: File): Boolean {
        val id = System.currentTimeMillis().toString(36) + "-" + Integer.toHexString(SecureRandom().nextInt())
        val tmp = File(dir(ctx), "$id.tmp")
        val check = File(ctx.cacheDir, "$id.chk")
        try {
            encrypt(f, tmp, JSONObject().put("name", f.name).put("size", f.length()).put("at", System.currentTimeMillis()))
            decrypt(tmp, check)
            if (check.length() != f.length() || !sha(check).contentEquals(sha(f))) return false
            if (!tmp.renameTo(File(dir(ctx), "$id.nrv"))) return false
            f.delete()
            FileMeta.forget(f.name)
            return true
        } finally {
            tmp.delete()
            check.delete()
        }
    }

    private fun sha(f: File): ByteArray {
        val d = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i ->
            val b = ByteArray(1 shl 16)
            while (true) { val r = i.read(b); if (r < 0) break; d.update(b, 0, r) }
        }
        return d.digest()
    }

    private fun fileOf(ctx: Context, id: String) = File(dir(ctx), "$id.nrv")

    fun count(ctx: Context): Int = dir(ctx).listFiles().orEmpty().count { it.name.endsWith(".nrv") }

    fun list(ctx: Context): List<VaultItem> {
        if (!unlocked) return emptyList()
        return dir(ctx).listFiles().orEmpty().filter { it.name.endsWith(".nrv") }.mapNotNull { f ->
            runCatching {
                val m = decrypt(f, null)
                VaultItem(f.name.removeSuffix(".nrv"), m.optString("name"), m.optLong("size"), m.optLong("at"))
            }.getOrNull()
        }.sortedByDescending { it.addedAt }
    }

    /** نسخة مؤقتة للعرض بس. */
    fun open(ctx: Context, item: VaultItem): File {
        check(unlocked)
        val d = File(openDir(ctx), item.id).also { it.mkdirs() }
        val f = File(d, item.name)
        if (!f.exists()) decrypt(fileOf(ctx, item.id), f)
        return f
    }

    /** بيرجّع الملف لملفاتك العادية. */
    fun takeOut(ctx: Context, item: VaultItem): File {
        check(unlocked)
        val out = Library.newFile(ctx, stripPdf(item.name))
        val tmp = File(out.parentFile, out.name + ".tmp")
        try {
            decrypt(fileOf(ctx, item.id), tmp)
            Library.replace(tmp, out)
        } finally {
            tmp.delete()
        }
        fileOf(ctx, item.id).delete()
        runCatching { File(openDir(ctx), item.id).deleteRecursively() }
        return out
    }

    fun delete(ctx: Context, item: VaultItem) {
        fileOf(ctx, item.id).delete()
        runCatching { File(openDir(ctx), item.id).deleteRecursively() }
    }
}
