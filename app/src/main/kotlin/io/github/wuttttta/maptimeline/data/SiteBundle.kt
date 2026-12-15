package io.github.wuttttta.maptimeline.data

import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import io.github.wuttttta.maptimeline.model.ImportResult
import io.github.wuttttta.maptimeline.model.TimelineEntry
import io.github.wuttttta.maptimeline.parse.TakeoutParser
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.InputStreamReader
import java.net.URLDecoder
import java.util.zip.GZIPInputStream
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Reads the website's own encrypted bundle (`data.enc` from cryptid11/timeline's build_site.py),
 * so the app opens on exactly the data the web page shows.
 *
 * Blob layout: "TLV1" | salt(16) | iv(12) | AES-256-GCM(gzip(JSON)), key = PBKDF2-HMAC-SHA256 of
 * the secret, 300 000 iterations. JSON: `{"apiKey": ..., "files": {"2019/2019_MAY.json":
 * {"timelineObjects": [...]}, ..., "TimelinePlaceCache.json": {placeId: {displayName, ...}}}}`.
 */
object SiteBundle {
    const val DEFAULT_SITE = "https://timeline-psi-tawny.vercel.app"
    private val MAGIC = byteArrayOf(0x54, 0x4c, 0x56, 0x31)
    private const val ITER = 300_000
    private const val HEADER = 4 + 16 + 12

    class WrongKeyException : Exception("Wrong key: it does not open the website's data")

    data class Target(val dataUrl: String, val secret: String)

    /** Accepts the bare key, or the website link with the key after '#'. Null if no key is in it. */
    fun parseInput(input: String): Target? {
        val s = input.trim()
        if (s.isEmpty()) return null
        if (!s.startsWith("http://") && !s.startsWith("https://")) return Target("$DEFAULT_SITE/data.enc", s)
        val hash = s.indexOf('#')
        if (hash < 0 || hash == s.length - 1) return null
        // Same as the page's decodeURIComponent: '+' stays a plus.
        val secret = URLDecoder.decode(s.substring(hash + 1).replace("+", "%2B"), "UTF-8")
        val base = s.substring(0, hash).substringBefore('?').removeSuffix("index.html").trimEnd('/')
        return Target("$base/data.enc", secret)
    }

    /** Returns the gzip bytes inside [blob]; throws [WrongKeyException] if [secret] is not the key. */
    fun decrypt(blob: ByteArray, secret: String): ByteArray {
        require(blob.size > HEADER + 16 && blob.copyOfRange(0, 4).contentEquals(MAGIC)) {
            "This is not the website's timeline data (bad header)"
        }
        val salt = blob.copyOfRange(4, 20)
        val iv = blob.copyOfRange(20, HEADER)
        val key = pbkdf2Sha256(secret.toByteArray(Charsets.UTF_8), salt, ITER, 32)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        try {
            return cipher.doFinal(blob, HEADER, blob.size - HEADER)
        } catch (_: BadPaddingException) { // AEADBadTagException: tag check failed
            throw WrongKeyException()
        }
    }

    /** Done by hand rather than via SecretKeyFactory so the password is always UTF-8, as in WebCrypto. */
    internal fun pbkdf2Sha256(password: ByteArray, salt: ByteArray, iterations: Int, length: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(password, "HmacSHA256"))
        val out = ByteArray(length)
        var offset = 0
        var block = 1
        while (offset < length) {
            mac.update(salt)
            mac.update(byteArrayOf((block ushr 24).toByte(), (block ushr 16).toByte(), (block ushr 8).toByte(), block.toByte()))
            var u = mac.doFinal()
            val t = u.copyOf()
            for (i in 1 until iterations) {
                u = mac.doFinal(u)
                for (j in t.indices) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
            }
            val n = minOf(t.size, length - offset)
            System.arraycopy(t, 0, out, offset, n)
            offset += n
            block++
        }
        return out
    }

    /**
     * Streams the decrypted gzip JSON (it is ~100 MB unpacked, too big to load as one string on a
     * phone): each timeline object is read on its own and handed to the Takeout parser.
     */
    fun parse(gzip: InputStream): ImportResult {
        val entries = mutableListOf<TimelineEntry>()
        val places = HashMap<String, Pair<String, String>>()
        var months = 0
        var skipped = 0
        JsonReader(InputStreamReader(GZIPInputStream(gzip, 64 * 1024), Charsets.UTF_8)).use { r ->
            r.beginObject()
            while (r.hasNext()) {
                if (r.nextName() != "files" || r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); continue }
                r.beginObject()
                while (r.hasNext()) {
                    val name = r.nextName()
                    if (name.endsWith("TimelinePlaceCache.json")) readPlaces(r, places)
                    else { months++; skipped += readMonth(r, entries) }
                }
                r.endObject()
            }
            r.endObject()
        }
        // Visits converted from newer exports carry only a placeId; the bundled cache has the name.
        val named = entries.map { e ->
            if (e !is TimelineEntry.Visit || e.placeId.isEmpty()) return@map e
            val (name, address) = places[e.placeId] ?: return@map e
            e.copy(name = e.name.ifBlank { name }, address = e.address.ifBlank { address })
        }
        val warnings = buildList {
            if (months == 0) add("The website's data has no timeline months in it")
            if (skipped > 0) add("$skipped entr(y/ies) could not be read and were skipped")
        }
        return ImportResult(named.sortedBy { it.startMs }, "Website data ($months month(s))", warnings)
    }

    private fun readMonth(r: JsonReader, out: MutableList<TimelineEntry>): Int {
        if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); return 0 }
        var skipped = 0
        r.beginObject()
        while (r.hasNext()) {
            if (r.nextName() != "timelineObjects" || r.peek() != JsonToken.BEGIN_ARRAY) { r.skipValue(); continue }
            r.beginArray()
            while (r.hasNext()) {
                val entry = (readValue(r) as? JSONObject)?.let { TakeoutParser.parseObject(it) }
                if (entry != null) out += entry else skipped++
            }
            r.endArray()
        }
        r.endObject()
        return skipped
    }

    private fun readPlaces(r: JsonReader, out: MutableMap<String, Pair<String, String>>) {
        if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); return }
        r.beginObject()
        while (r.hasNext()) {
            val id = r.nextName()
            if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); continue }
            var name = ""
            var address = ""
            r.beginObject()
            while (r.hasNext()) {
                when (r.nextName()) {
                    "displayName" -> name = readText(r)
                    "formattedAddress" -> address = readText(r)
                    else -> r.skipValue()
                }
            }
            r.endObject()
            if (name.isNotEmpty() || address.isNotEmpty()) out[id] = name to address
        }
        r.endObject()
    }

    /** A string, or a Places-style `{"text": ...}` object, or null. */
    private fun readText(r: JsonReader): String = when (r.peek()) {
        JsonToken.STRING -> r.nextString()
        JsonToken.BEGIN_OBJECT -> (readValue(r) as JSONObject).optString("text", "")
        else -> { r.skipValue(); "" }
    }

    private fun readValue(r: JsonReader): Any = when (r.peek()) {
        JsonToken.BEGIN_OBJECT -> {
            val o = JSONObject()
            r.beginObject()
            while (r.hasNext()) {
                val k = r.nextName()
                o.put(k, readValue(r))
            }
            r.endObject()
            o
        }
        JsonToken.BEGIN_ARRAY -> {
            val a = JSONArray()
            r.beginArray()
            while (r.hasNext()) a.put(readValue(r))
            r.endArray()
            a
        }
        JsonToken.STRING -> r.nextString()
        JsonToken.NUMBER -> r.nextString().let { it.toLongOrNull() ?: it.toDouble() }
        JsonToken.BOOLEAN -> r.nextBoolean()
        JsonToken.NULL -> { r.nextNull(); JSONObject.NULL }
        else -> { r.skipValue(); JSONObject.NULL }
    }
}
