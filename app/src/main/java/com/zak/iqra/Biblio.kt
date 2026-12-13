package com.zak.iqra

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.LruCache
import android.util.Xml
import android.webkit.WebResourceResponse
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.charset.Charset
import java.security.MessageDigest
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * V2 27 : Bibliothèque PDF / DOC / DOCX et liseuse.
 *
 * - Les fichiers choisis avec le sélecteur Android sont copiés dans l'espace privé de l'appli
 *   (files/biblio/<id>.<ext>). L'identifiant vient du contenu (empreinte SHA-256) : réimporter
 *   le même fichier, par exemple après une restauration, retrouve sa progression et ses signets.
 * - Les PDF sont dessinés par PdfRenderer sur UN fil dédié (PdfRenderer n'accepte pas deux pages
 *   ouvertes à la fois), jamais sur le fil principal. Les pages sont gardées en mémoire (LRU) et
 *   sur disque (cache/biblio), puis servies à la page web sous /biblio/<id>/<page>?w=<largeur>.
 * - Les DOCX sont convertis en texte (titres, paragraphes, listes, tableaux simplifiés) ;
 *   les DOC (ancien format Word) n'en ressortent qu'en partie, et la page le dit.
 */
class Biblio(private val ctx: Context, private val emit: (String) -> Unit) {

    private val dir = File(ctx.filesDir, "biblio").apply { mkdirs() }
    private val cacheDir = File(ctx.cacheDir, "biblio").apply { mkdirs() }

    /** Copie et conversion : en arrière-plan, l'une après l'autre. */
    private val io: ExecutorService = Executors.newSingleThreadExecutor()
    /** Rendu PDF : un seul fil, propriétaire du PdfRenderer ouvert. */
    private val render: ExecutorService = Executors.newSingleThreadExecutor()

    private var openId: String? = null
    private var pfd: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null

    private val mem = object : LruCache<String, ByteArray>((Runtime.getRuntime().maxMemory() / 16).toInt().coerceIn(4 shl 20, 48 shl 20)) {
        override fun sizeOf(key: String, value: ByteArray) = value.size
    }

    companion object {
        private val ID = Regex("^[a-f0-9]{16}$")
        private const val MAX_BYTES = 200L shl 20          // 200 Mo par fichier
        private const val DISK_CACHE = 80L shl 20          // 80 Mo de pages en cache
        private const val MAX_PIXELS = 2600 * 3600
        private const val MAX_TEXT = 3_000_000              // caractères gardés d'un document Word
    }

    private fun send(o: JSONObject) = emit(o.toString())
    private fun fileOf(id: String): File? = if (!ID.matches(id)) null else dir.listFiles()?.firstOrNull { it.name.startsWith("$id.") && !it.name.endsWith(".json") }
    private fun textOf(id: String) = File(dir, "$id.json")

    // ------------------------------------------------------------------ import

    fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) { send(JSONObject().put("ev", "cancel")); return }
        send(JSONObject().put("ev", "busy").put("n", uris.size))
        io.execute { uris.forEach { u -> send(importOne(u)) }; send(JSONObject().put("ev", "done")) }
    }

    private fun importOne(uri: Uri): JSONObject {
        val res = JSONObject().put("ev", "item")
        var name = "Document"
        var mime = ""
        try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { name = it }
            }
            mime = ctx.contentResolver.getType(uri) ?: ""
        } catch (_: Exception) { }
        res.put("name", name)
        val tmp = File(dir, "import.tmp")
        try {
            val md = MessageDigest.getInstance("SHA-256")
            var size = 0L
            val head = ByteArray(8)
            var headLen = 0
            ctx.contentResolver.openInputStream(uri).use { inp ->
                if (inp == null) return res.put("err", "Fichier illisible.")
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = inp.read(buf); if (n < 0) break
                        if (headLen < 8) { val k = minOf(8 - headLen, n); System.arraycopy(buf, 0, head, headLen, k); headLen += k }
                        size += n
                        if (size > MAX_BYTES) { tmp.delete(); return res.put("err", "Fichier trop gros (plus de 200 Mo).") }
                        md.update(buf, 0, n); out.write(buf, 0, n)
                    }
                }
            }
            if (size == 0L) { tmp.delete(); return res.put("err", "Fichier vide.") }
            val fmt = formatOf(name, mime, head, headLen)
            if (fmt == null) { tmp.delete(); return res.put("err", "Format non pris en charge : seuls les PDF, DOC et DOCX sont acceptés.") }
            val id = md.digest().joinToString("") { "%02x".format(it) }.take(16)
            val dest = File(dir, "$id.$fmt")
            fileOf(id)?.takeIf { it != dest }?.delete()
            if (!tmp.renameTo(dest)) { tmp.copyTo(dest, true); tmp.delete() }
            res.put("id", id).put("fmt", fmt).put("size", size)
            when (fmt) {
                "pdf" -> {
                    try {
                        ParcelFileDescriptor.open(dest, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                            PdfRenderer(fd).use { r ->
                                res.put("pages", r.pageCount)
                                if (r.pageCount > 0) r.openPage(0).use { p -> res.put("ratio", p.height.toDouble() / p.width.coerceAtLeast(1)) }
                            }
                        }
                    } catch (e: SecurityException) {
                        dest.delete(); res.remove("id"); return res.put("err", "PDF protégé par un mot de passe : il ne peut pas être ouvert.")
                    } catch (e: Exception) {
                        dest.delete(); res.remove("id"); return res.put("err", "PDF abîmé ou illisible.")
                    }
                }
                else -> {
                    val doc = try { if (fmt == "docx") docx(dest) else doc(dest) } catch (e: Exception) { null }
                    if (doc == null || (doc.optJSONArray("p")?.length() ?: 0) == 0) {
                        dest.delete(); textOf(id).delete()
                        res.remove("id")
                        return res.put("err", if (fmt == "doc") "Ce fichier .doc n'a pas pu être converti. Ouvre-le dans Word ou Google Docs et enregistre-le en PDF ou en DOCX." else "Ce fichier .docx n'a pas pu être lu.")
                    }
                    textOf(id).writeText(doc.toString())
                    res.put("partial", doc.optBoolean("partial")).put("notes", doc.optJSONArray("notes") ?: JSONArray())
                    res.put("chars", doc.optInt("chars"))
                }
            }
            return res
        } catch (e: Exception) {
            tmp.delete()
            return res.put("err", "Import impossible : " + (e.message ?: "erreur inconnue"))
        }
    }

    private fun formatOf(name: String, mime: String, h: ByteArray, n: Int): String? {
        val low = name.lowercase()
        if (n >= 4 && h[0] == '%'.code.toByte() && h[1] == 'P'.code.toByte() && h[2] == 'D'.code.toByte() && h[3] == 'F'.code.toByte()) return "pdf"
        val zip = n >= 2 && h[0] == 'P'.code.toByte() && h[1] == 'K'.code.toByte()
        val ole = n >= 8 && (h[0].toInt() and 0xFF) == 0xD0 && (h[1].toInt() and 0xFF) == 0xCF && (h[2].toInt() and 0xFF) == 0x11 && (h[3].toInt() and 0xFF) == 0xE0
        if (zip && (low.endsWith(".docx") || mime.contains("wordprocessingml"))) return "docx"
        if (zip) return if (low.endsWith(".pdf") || low.endsWith(".doc")) null else "docx"
        if (ole) return "doc"
        if (low.endsWith(".pdf") || mime == "application/pdf") return null   // extension PDF mais contenu faux
        return null
    }

    // ------------------------------------------------------------------ DOCX

    private fun docx(f: File): JSONObject {
        var xml: ByteArray? = null
        var styles: ByteArray? = null
        ZipInputStream(f.inputStream().buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                when (e.name) {
                    "word/document.xml" -> xml = z.readBytesCapped(60 shl 20)
                    "word/styles.xml" -> styles = z.readBytesCapped(8 shl 20)
                }
            }
        }
        val body = xml ?: throw IllegalStateException("pas de word/document.xml")
        val headingStyles = headingStyleIds(styles)
        val p = JSONArray()
        var chars = 0
        var images = 0; var tables = 0; var fields = 0
        val par = Xml.newPullParser().apply { setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false); setInput(ByteArrayInputStream(body), "UTF-8") }
        val sb = StringBuilder()
        var level = 0; var list = false
        var tblDepth = 0
        val cells = ArrayList<String>()
        var inText = false
        var ev = par.eventType
        while (ev != XmlPullParser.END_DOCUMENT && chars < MAX_TEXT) {
            val tag = par.name
            when (ev) {
                XmlPullParser.START_TAG -> when (tag) {
                    "w:p" -> { sb.setLength(0); level = 0; list = false }
                    "w:pStyle" -> { val v = par.getAttributeValue(null, "w:val") ?: ""; level = headingLevel(v, headingStyles) }
                    "w:outlineLvl" -> { val v = par.getAttributeValue(null, "w:val")?.toIntOrNull(); if (v != null && v in 0..5 && level == 0) level = v + 1 }
                    "w:numPr" -> list = true
                    "w:t" -> inText = true
                    "w:tab" -> sb.append('\t')
                    "w:br", "w:cr" -> sb.append('\n')
                    "w:drawing", "w:pict", "w:object" -> images++
                    "w:fldSimple", "w:instrText" -> fields++
                    "w:tbl" -> { tblDepth++; if (tblDepth == 1) tables++ }
                    "w:tr" -> if (tblDepth == 1) cells.clear()
                }
                XmlPullParser.TEXT -> if (inText) sb.append(par.text)
                XmlPullParser.END_TAG -> when (tag) {
                    "w:t" -> inText = false
                    "w:p" -> {
                        val t = sb.toString().replace(Regex("[ \\t]+"), " ").trim()
                        if (tblDepth > 0) { if (t.isNotEmpty()) cells.add(t) }
                        else if (t.isNotEmpty()) { p.put(JSONArray().put(if (list && level == 0) -1 else level).put(t)); chars += t.length }
                    }
                    "w:tr" -> if (tblDepth == 1 && cells.isNotEmpty()) { val t = cells.joinToString("  ·  "); p.put(JSONArray().put(-2).put(t)); chars += t.length; cells.clear() }
                    "w:tbl" -> tblDepth--
                }
            }
            ev = par.next()
        }
        val notes = JSONArray()
        if (images > 0) notes.put("$images image(s) ou dessin(s) non affiché(s)")
        if (tables > 0) notes.put("$tables tableau(x) simplifié(s) en lignes de texte")
        if (chars >= MAX_TEXT) notes.put("document très long : seul le début est affiché")
        return JSONObject().put("p", p).put("chars", chars).put("partial", notes.length() > 0).put("notes", notes)
    }

    private fun headingStyleIds(styles: ByteArray?): Map<String, Int> {
        val out = HashMap<String, Int>()
        if (styles == null) return out
        try {
            val par = Xml.newPullParser().apply { setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false); setInput(ByteArrayInputStream(styles), "UTF-8") }
            var id: String? = null
            var ev = par.eventType
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG) when (par.name) {
                    "w:style" -> id = par.getAttributeValue(null, "w:styleId")
                    "w:name" -> { val n = (par.getAttributeValue(null, "w:val") ?: "").lowercase(); val lv = headingLevel(n, emptyMap()); if (id != null && lv > 0) out[id!!] = lv }
                    "w:outlineLvl" -> { val v = par.getAttributeValue(null, "w:val")?.toIntOrNull(); if (id != null && v != null && v in 0..5) out.putIfAbsent(id!!, v + 1) }
                }
                ev = par.next()
            }
        } catch (_: Exception) { }
        return out
    }

    private fun headingLevel(style: String, map: Map<String, Int>): Int {
        map[style]?.let { return it }
        val s = style.lowercase().replace(" ", "")
        if (s == "title" || s == "titre") return 1
        val m = Regex("^(heading|titre|überschrift|encabezado|kop)(\\d)$").find(s) ?: return 0
        return m.groupValues[2].toInt().coerceIn(1, 6)
    }

    private fun InputStream.readBytesCapped(max: Int): ByteArray {
        val out = ByteArrayOutputStream(); val buf = ByteArray(64 * 1024); var total = 0
        while (true) { val n = read(buf); if (n < 0) break; total += n; if (total > max) throw IllegalStateException("trop gros"); out.write(buf, 0, n) }
        return out.toByteArray()
    }

    // ------------------------------------------------------------------ DOC (Word 97-2003)

    /**
     * Lecture « au mieux » d'un .doc : on cherche dans le fichier les longues suites de texte
     * (UTF-16 et 8 bits), sans interpréter la structure Word. Le texte principal est en général
     * retrouvé, mais la mise en page, les images, les tableaux et parfois des morceaux sont perdus :
     * le résultat est toujours signalé comme « converti partiellement ».
     */
    private fun doc(f: File): JSONObject {
        val b = f.readBytes()
        val u16 = StringBuilder(); val a8 = StringBuilder()
        run {
            val run = StringBuilder()
            var i = 0
            while (i + 1 < b.size) {
                val c = ((b[i + 1].toInt() and 0xFF) shl 8) or (b[i].toInt() and 0xFF)
                if (isDocChar(c)) run.append(if (c == 13 || c == 11) '\n' else c.toChar())
                else { if (run.count { it.isLetter() } >= 12) u16.append(run).append('\n'); run.setLength(0) }
                i += 2
            }
            if (run.count { it.isLetter() } >= 12) u16.append(run)
        }
        run {
            val run = StringBuilder()
            val cp = Charset.forName("windows-1252")
            var start = -1
            for (i in b.indices) {
                val c = b[i].toInt() and 0xFF
                val ok = c == 13 || c == 9 || c == 11 || (c in 0x20..0x7E) || (c >= 0xA0)
                if (ok) { if (start < 0) start = i }
                else { if (start >= 0 && i - start >= 24) { val s = String(b, start, i - start, cp); if (s.count { it.isLetter() } > (i - start) / 2) run.append(s).append('\n') }; start = -1 }
            }
            a8.append(run)
        }
        val raw = (if (u16.count { it.isLetter() } >= a8.count { it.isLetter() } / 2) u16 else a8).toString()
        val p = JSONArray(); var chars = 0
        raw.replace('\u000B', '\n').split('\n').map { it.replace(Regex("[\\u0000-\\u0008\\u000E-\\u001F]"), "").replace(Regex("[ \\t]+"), " ").trim() }
            .filter { it.length >= 2 && it.count { ch -> ch.isLetter() } * 2 >= it.length && it.toSet().size >= minOf(4, it.length) && (it.length < 25 || it.contains(' ')) }
            .forEach { if (chars < MAX_TEXT) { p.put(JSONArray().put(0).put(it)); chars += it.length } }
        val notes = JSONArray().put("ancien format Word (.doc) : texte récupéré sans mise en page, images ni tableaux, des passages peuvent manquer")
        return JSONObject().put("p", p).put("chars", chars).put("partial", true).put("notes", notes)
    }

    private fun isDocChar(c: Int) = c == 13 || c == 9 || c == 11 || (c in 0x20..0x7E) || (c in 0xA0..0x17F) || (c in 0x0600..0x06FF) || (c in 0x2000..0x206F) || c == 0x20AC

    // ------------------------------------------------------------------ lecture

    /** Texte converti d'un DOC/DOCX (JSON), ou "" si absent. */
    fun text(id: String): String = try { val f = textOf(id); if (ID.matches(id) && f.exists()) f.readText() else "" } catch (_: Exception) { "" }

    /** Liste des identifiants dont le fichier est bien présent sur l'appareil. */
    fun present(idsJson: String): String {
        val out = JSONArray()
        try { val a = JSONArray(idsJson); for (i in 0 until a.length()) { val id = a.optString(i); if (fileOf(id) != null) out.put(id) } } catch (_: Exception) { }
        return out.toString()
    }

    fun delete(id: String): Boolean {
        if (!ID.matches(id)) return false
        render.execute { if (openId == id) closeNow() }
        fileOf(id)?.delete(); textOf(id).delete()
        cacheDir.listFiles()?.filter { it.name.startsWith("${id}_") }?.forEach { it.delete() }
        mem.snapshot().keys.filter { it.startsWith("${id}_") }.forEach { mem.remove(it) }
        return true
    }

    fun usage(): Long = (dir.listFiles()?.sumOf { it.length() } ?: 0L)

    /** Ferme le PDF ouvert et vide le cache mémoire (sortie de la liseuse, manque de mémoire). */
    fun close() { mem.evictAll(); render.execute { closeNow() } }

    fun trim() { mem.evictAll() }

    fun shutdown() {
        render.execute { closeNow() }
        render.shutdown(); io.shutdownNow()
    }

    private fun closeNow() {
        try { renderer?.close() } catch (_: Exception) { }
        try { pfd?.close() } catch (_: Exception) { }
        renderer = null; pfd = null; openId = null
    }

    /** Appelée sur un fil de la WebView (jamais le fil principal) pour /biblio/<id>/<page>?w=… */
    fun serve(uri: Uri): WebResourceResponse? {
        val seg = uri.pathSegments
        if (seg.size != 3 || seg[0] != "biblio") return null
        val id = seg[1]
        val page = seg[2].toIntOrNull()
        val w = (uri.getQueryParameter("w")?.toIntOrNull() ?: 1080).coerceIn(200, 2600)
        if (!ID.matches(id) || page == null || page < 0) return notFound()
        val key = "${id}_${page}_$w"
        val bytes = mem.get(key) ?: try {
            render.submit<ByteArray?> { renderPage(id, page, w, key) }.get(25, TimeUnit.SECONDS)
        } catch (_: Exception) { null }
        if (bytes == null) return notFound()
        return WebResourceResponse("image/jpeg", null, 200, "OK",
            mapOf("Cache-Control" to "no-store", "Access-Control-Allow-Origin" to "*"), ByteArrayInputStream(bytes))
    }

    private fun notFound() = WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    /** Sur le fil de rendu uniquement. */
    private fun renderPage(id: String, page: Int, w: Int, key: String): ByteArray? {
        mem.get(key)?.let { return it }
        val disk = File(cacheDir, "$key.jpg")
        if (disk.exists()) { val b = disk.readBytes(); disk.setLastModified(System.currentTimeMillis()); mem.put(key, b); return b }
        if (openId != id) {
            closeNow()
            val f = fileOf(id)?.takeIf { it.name.endsWith(".pdf") } ?: return null
            pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd!!)
            openId = id
        }
        val r = renderer ?: return null
        if (page >= r.pageCount) return null
        var bmp: Bitmap? = null
        try {
            r.openPage(page).use { p ->
                var bw = w
                var bh = (w.toDouble() * p.height / p.width.coerceAtLeast(1)).toInt().coerceAtLeast(1)
                if (bw.toLong() * bh > MAX_PIXELS) { val k = Math.sqrt(MAX_PIXELS.toDouble() / (bw.toLong() * bh)); bw = (bw * k).toInt(); bh = (bh * k).toInt() }
                bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
                p.render(bmp!!, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            }
            val out = ByteArrayOutputStream()
            bmp!!.compress(Bitmap.CompressFormat.JPEG, 86, out)
            val b = out.toByteArray()
            mem.put(key, b)
            try { disk.writeBytes(b); trimDisk() } catch (_: Exception) { }
            return b
        } catch (e: OutOfMemoryError) {
            mem.evictAll(); return null
        } catch (e: Exception) {
            return null
        } finally { bmp?.recycle() }
    }

    private fun trimDisk() {
        val files = cacheDir.listFiles() ?: return
        var total = files.sumOf { it.length() }
        if (total <= DISK_CACHE) return
        files.sortedBy { it.lastModified() }.forEach { if (total > DISK_CACHE * 3 / 4) { total -= it.length(); it.delete() } }
    }
}
