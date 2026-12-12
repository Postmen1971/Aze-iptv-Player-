package de.aze.iptv.player

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Untertitel ins Deutsche übersetzen (Aziz 12.12.: „egal welche Sprache – Englisch, Türkisch, Arabisch, Russisch,
 * Japanisch, Chinesisch … – einfach auf Deutsch“). Läuft auf dem Gerät (Google ML Kit), ohne Internet beim Schauen.
 * Je Ausgangssprache wird einmal ein Sprachpaket (~30 MB) geladen. Klappt etwas nicht (z. B. Gerät ohne Google-Dienste,
 * kein Internet beim ersten Mal), bleiben die Original-Untertitel – nie ein Fehler, der den Film stört.
 */
class SubTranslator {
    enum class State { IDLE, PREPARING, READY, FAILED, NOT_NEEDED }

    @Volatile var state = State.IDLE
        private set
    @Volatile var source: String? = null
        private set
    private var translator: Translator? = null
    private val cache = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 400
    }

    /** Sprache der Untertitel (BCP-47, z. B. „en“, „tr“, „zh“) – null/„und“ = erst am Text erkennen */
    suspend fun prepare(lang: String?, sample: String?): State {
        val code = normalize(lang) ?: sample?.let { identify(it) }
        if (code == null) return State.IDLE.also { state = it }
        if (code == TranslateLanguage.GERMAN) return State.NOT_NEEDED.also { state = it; source = code }
        if (code == source && (state == State.READY || state == State.PREPARING)) return state
        val src = TranslateLanguage.fromLanguageTag(code) ?: return State.FAILED.also { state = it; source = code }
        close()
        source = code
        state = State.PREPARING
        val t = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(src).setTargetLanguage(TranslateLanguage.GERMAN).build())
        translator = t
        val ok = suspendCancellableCoroutine { c ->
            t.downloadModelIfNeeded(DownloadConditions.Builder().build())
                .addOnSuccessListener { if (c.isActive) c.resume(true) }
                .addOnFailureListener { if (c.isActive) c.resume(false) }
        }
        state = if (ok && translator === t) State.READY else State.FAILED
        return state
    }

    suspend fun translate(text: String): String? {
        if (state != State.READY) return null
        synchronized(cache) { cache[text] }?.let { return it }
        val t = translator ?: return null
        val out = suspendCancellableCoroutine<String?> { c ->
            t.translate(text)
                .addOnSuccessListener { if (c.isActive) c.resume(it) }
                .addOnFailureListener { if (c.isActive) c.resume(null) }
        }
        if (out != null) synchronized(cache) { cache[text] = out }
        return out
    }

    private suspend fun identify(text: String): String? = runCatching {
        val client = LanguageIdentification.getClient()
        val r = suspendCancellableCoroutine<String?> { c ->
            client.identifyLanguage(text)
                .addOnSuccessListener { if (c.isActive) c.resume(it) }
                .addOnFailureListener { if (c.isActive) c.resume(null) }
        }
        client.close()
        r?.takeIf { it != "und" }?.let { normalize(it) }
    }.getOrNull()

    fun close() {
        runCatching { translator?.close() }
        translator = null
        synchronized(cache) { cache.clear() }
        state = State.IDLE
    }

    companion object {
        /** „eng“/„en-US“/„tur“/„chi“ → „en“/„tr“/„zh“; null bei unbekannt */
        fun normalize(lang: String?): String? {
            val l = lang?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != "und" && it != "unknown" } ?: return null
            val base = l.substringBefore('-').substringBefore('_')
            return ISO3[base] ?: base.takeIf { it.length == 2 }
        }

        private val ISO3 = mapOf(
            "eng" to "en", "tur" to "tr", "ara" to "ar", "rus" to "ru", "jpn" to "ja", "chi" to "zh", "zho" to "zh",
            "ger" to "de", "deu" to "de", "fre" to "fr", "fra" to "fr", "spa" to "es", "ita" to "it", "por" to "pt",
            "pol" to "pl", "dut" to "nl", "nld" to "nl", "kor" to "ko", "per" to "fa", "fas" to "fa", "gre" to "el",
            "ell" to "el", "hin" to "hi", "ukr" to "uk", "swe" to "sv", "dan" to "da", "nor" to "no", "fin" to "fi",
            "hun" to "hu", "cze" to "cs", "ces" to "cs", "rum" to "ro", "ron" to "ro", "bul" to "bg", "heb" to "he",
            "alb" to "sq", "sqi" to "sq", "hrv" to "hr", "srp" to "sr", "kur" to "ku",
        )
    }
}
