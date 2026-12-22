package panorama.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Listening, on the phone alone (FS-23, FS-32, FS-39): Android's on-device speech recogniser, in
 * English. No sound is kept or sent: the recogniser gives text, and only text leaves it. A
 * phone that offers no on-device recogniser is not listened to at all ([problem]), since the
 * other recognisers may send the sound to a server.
 *
 * - **Listening once** ([listen], [stopListening]), for "Listen": what is said up to the first
 *   pause after something was said is given to [heard]. With nothing said for [QUIET_MS] it
 *   stops and gives nothing; stopped by a second touch, it gives what was recognised so far,
 *   letting the recogniser finish the sound it already has, so that a last word is not cut.
 *   [ended] is told whenever it stops.
 * - **Keeping** ([keep]), for "Keep listening", run by [ListeningService]: each utterance, ended by a pause of [PAUSE_MS], is given to [heard]
 *   as soon as it is recognised, and the recogniser listens again. [hush] stops it while the
 *   phone reads aloud, dropping what it was hearing, and [unhush] starts it again.
 *
 * When the recogniser has no English, the place in Android's settings where it is downloaded
 * is opened ([openSpeechSettings]), from the screen in front, or as a task of its own.
 *
 * Everything here runs on the main thread, as Android's recogniser asks.
 */
class Ears(
    private val context: Context,
    /** What was said, to be sent. */
    private val heard: (String) -> Unit,
    /** What is being heard so far, or "" when nothing is; for the screen. */
    private val hearing: (String) -> Unit,
    /** Why the phone cannot listen. */
    private val problem: (String) -> Unit,
    /** "Listen" has stopped listening, whether or not something was sent. */
    private val ended: () -> Unit = {},
) {
    private enum class Mode { OFF, ONCE, STOPPING, KEEPING }

    private val main = Handler(Looper.getMainLooper())

    /** The end of "Listen" with nothing said; apart from [main], which [hush] empties. */
    private val quiet = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var mode = Mode.OFF
    private var running = false
    private var hushed = false
    private var until = 0L

    /** The latest partial result of what "Listen" is hearing, given if it is stopped first. */
    private var partial = ""

    fun allowed() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Whether "Keep listening" is on. */
    val keeping get() = mode == Mode.KEEPING

    /** Whether "Listen" is listening. */
    val listeningOnce get() = mode == Mode.ONCE || mode == Mode.STOPPING

    /** "Listen" is touched: listens up to the first pause after something is said; false when it cannot. */
    fun listen(): Boolean {
        if (mode != Mode.OFF || !ready()) return false
        partial = ""
        mode = Mode.ONCE
        until = System.currentTimeMillis() + QUIET_MS
        quiet.removeCallbacksAndMessages(null)
        quiet.postDelayed({ if (mode == Mode.ONCE && partial.isEmpty()) giveUp() }, QUIET_MS)
        start()
        return true
    }

    /** "Listen" is touched again while it listens: what was recognised so far is given. */
    fun stopListening() {
        if (mode != Mode.ONCE) return
        mode = Mode.STOPPING
        quiet.removeCallbacksAndMessages(null)
        if (running) recognizer?.stopListening() else finishOnce("")
    }

    /** Switches "Keep listening" on or off; false when it cannot be on. */
    fun keep(on: Boolean): Boolean {
        if (!on) {
            if (mode == Mode.KEEPING) stop()
            return true
        }
        if (mode == Mode.KEEPING) return true
        if (!ready()) return false
        if (mode != Mode.OFF) stop()
        mode = Mode.KEEPING
        if (!hushed) start()
        return true
    }

    /** The phone reads aloud: "Keep listening" stops hearing until [unhush]. */
    fun hush() {
        hushed = true
        if (mode == Mode.KEEPING && running) {
            recognizer?.cancel()
            running = false
            hearing("")
        }
        main.removeCallbacksAndMessages(null)
    }

    fun unhush() {
        hushed = false
        if (mode == Mode.KEEPING) again(AFTER_READING_MS)
    }

    /** Stops listening, and gives nothing of what was being heard. */
    fun stop() {
        main.removeCallbacksAndMessages(null)
        quiet.removeCallbacksAndMessages(null)
        val once = listeningOnce
        mode = Mode.OFF
        partial = ""
        if (running) recognizer?.cancel()
        running = false
        hearing("")
        if (once) ended()
    }

    /** Stops, and lets go of the recogniser. */
    fun close() {
        stop()
        recognizer?.destroy()
        recognizer = null
    }

    private fun ready(): Boolean {
        if (!allowed()) return false
        if (recognizer != null) return true
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            problem("This phone offers no speech recognition of its own, so panorama does not listen: what you say would leave the phone.")
            return false
        }
        recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context).apply { setRecognitionListener(listener) }
        return true
    }

    private fun intent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, LANGUAGE)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, PAUSE_MS)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, PAUSE_MS)
    }

    private fun start() {
        val r = recognizer ?: return
        if (running) r.cancel()
        running = true
        runCatching { r.startListening(intent()) }.onFailure {
            running = false
            problem("The phone could not listen: ${it.message ?: it::class.simpleName}")
            when (mode) {
                Mode.KEEPING -> again(RETRY_MS)
                Mode.ONCE, Mode.STOPPING -> finishOnce("")
                Mode.OFF -> {}
            }
        }
    }

    /** Listens again after `delay`, while "Keep listening" is on and the phone is not reading aloud. */
    private fun again(delay: Long) {
        main.removeCallbacksAndMessages(null)
        main.postDelayed({ if (mode == Mode.KEEPING && !hushed && !running) start() }, delay)
    }

    /** "Listen" ends, giving `said`, or else what was heard so far; nothing when nothing was. */
    private fun finishOnce(said: String) {
        val given = said.ifEmpty { partial }.trim()
        quiet.removeCallbacksAndMessages(null)
        mode = Mode.OFF
        partial = ""
        hearing("")
        if (given.isNotEmpty()) heard(given)
        ended()
    }

    /** Nothing was said for [QUIET_MS]: "Listen" stops, and gives nothing. */
    private fun giveUp() {
        if (running) recognizer?.cancel()
        running = false
        partial = ""
        finishOnce("")
    }

    /** "Listen" heard nothing at a pause of the recogniser's own: on until [QUIET_MS], then nothing. */
    private fun onceAgain() {
        if (System.currentTimeMillis() < until) start() else giveUp()
    }

    private fun best(results: Bundle?): String =
        results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = hearing("…")
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            val now = best(partialResults)
            if (now.isEmpty() || mode == Mode.OFF) return
            if (mode != Mode.KEEPING) partial = now
            hearing(now)
        }

        override fun onResults(results: Bundle?) {
            running = false
            val said = best(results)
            when (mode) {
                // The first pause after something was said ends it; before anything, it listens on.
                Mode.ONCE -> if (said.isNotEmpty() || partial.isNotEmpty()) finishOnce(said) else onceAgain()
                Mode.STOPPING -> finishOnce(said)
                Mode.KEEPING -> {
                    hearing("")
                    if (said.isNotEmpty() && !hushed) heard(said)
                    again(AGAIN_MS)
                }
                Mode.OFF -> {}
            }
        }

        override fun onError(error: Int) {
            running = false
            when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    stop()
                    problem(MICROPHONE_NOT_ALLOWED)
                    return
                }
                SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE, SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> {
                    stop()
                    problem(NO_ENGLISH)
                    openSpeechSettings(context)
                    return
                }
            }
            val nothing = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
            when (mode) {
                Mode.ONCE -> if (partial.isEmpty() && nothing) onceAgain() else finishOnce("")
                Mode.STOPPING -> finishOnce("")
                Mode.KEEPING -> {
                    hearing("")
                    again(if (nothing) AGAIN_MS else RETRY_MS)
                }
                Mode.OFF -> {}
            }
        }
    }

    companion object {
        const val LANGUAGE = "en-US"

        /** A pause: a second and a half in which nothing is said (FS-23, FS-32). */
        const val PAUSE_MS = 1_500L

        /** "Listen" with nothing said stops after ten seconds (FS-23). */
        const val QUIET_MS = 10_000L
        const val AGAIN_MS = 150L
        const val RETRY_MS = 1_000L
        const val AFTER_READING_MS = 400L

        /** Android System Intelligence: the on-device recogniser of the test phone, which keeps its languages. */
        private const val RECOGNISER = "com.google.android.as"

        const val MICROPHONE_NOT_ALLOWED =
            "The microphone is not allowed. To allow it: Android's Settings › Apps › panorama › Permissions › Microphone › Allow only while using the app."

        const val NO_ENGLISH =
            "The phone's speech recognition has no English yet. It is downloaded in Android's settings: Android System Intelligence › " +
                "On-device speech recognition › Add a language › English (US). Then touch \"Listen\" again."

        /**
         * Opens, from the screen in front, as Android allows, where the recogniser's English is
         * downloaded (FS-23): Android System Intelligence's own settings where the phone offers
         * them, else Android's page for that app, else its voice input settings.
         */
        fun openSpeechSettings(context: Context) {
            val tries = listOf(
                Intent(Intent.ACTION_APPLICATION_PREFERENCES).setPackage(RECOGNISER),
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$RECOGNISER")),
                Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
            )
            // From "Keep listening"'s service, which is no screen, the settings open as a task of their own.
            if (context !is android.app.Activity) tries.forEach { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            for (intent in tries) {
                if (intent.resolveActivity(context.packageManager) == null) continue
                if (runCatching { context.startActivity(intent) }.isSuccess) return
            }
        }
    }
}
