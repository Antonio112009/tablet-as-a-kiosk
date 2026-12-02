package app.tabletkiosk.power

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import app.tabletkiosk.Graph
import app.tabletkiosk.browser.UrlRules
import app.tabletkiosk.log.TechLog
import java.util.Locale

/** Sounds and speech requested through commands or the bridge (spec 7.2). */
class Sound(private val context: Context) {

    private var player: MediaPlayer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpeech: Pair<String, String?>? = null

    fun play(url: String) {
        val allowed = Graph.config.current.list("bridge.soundOrigins")
        val host = UrlRules.hostOf(url)
        val siteHosts = Graph.config.current.tiles.filter { it.isSite }.mapNotNull { UrlRules.hostOf(it.url) }
        require(url.startsWith("https://")) { "only https sounds" }
        require(host != null && (host in siteHosts || allowed.any { UrlRules.hostOf(if (it.contains("://")) it else "https://$it") == host })) {
            "sound address not allowed"
        }
        stop()
        player = MediaPlayer().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            setDataSource(url)
            setOnPreparedListener { it.start() }
            setOnCompletionListener { it.release(); if (player === it) player = null }
            setOnErrorListener { mp, what, _ -> TechLog.w("sound", "playback error $what"); mp.release(); true }
            prepareAsync()
        }
    }

    fun stop() {
        runCatching { player?.stop(); player?.release() }
        player = null
        runCatching { tts?.stop() }
    }

    fun speak(text: String, lang: String?) {
        val engine = tts
        if (engine == null) {
            pendingSpeech = text to lang
            tts = TextToSpeech(context) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                pendingSpeech?.let { (t, l) -> if (ttsReady) doSpeak(t, l) }
                pendingSpeech = null
            }
            return
        }
        if (ttsReady) doSpeak(text, lang) else pendingSpeech = text to lang
    }

    private fun doSpeak(text: String, lang: String?) {
        val engine = tts ?: return
        val locale = lang?.takeIf { it.isNotBlank() }?.let { Locale.forLanguageTag(it) }
            ?: if (Graph.config.current.language == "en") Locale.ENGLISH else Locale.forLanguageTag("ru")
        engine.language = locale
        engine.speak(text.take(1000), TextToSpeech.QUEUE_FLUSH, null, "kiosk")
    }
}
