package com.tufhan.jarvis

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import org.json.JSONObject
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    private lateinit var webView: WebView
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var recognizer: SpeechRecognizer? = null
    private var isRecognizing = false

    private val handler = Handler(Looper.getMainLooper())

    private var wakeServiceStarted = false
    private var modelReady = false
    private var modelInstalling = false
    private var wakeReceiver: BroadcastReceiver? = null
    private var batteryReceiver: BroadcastReceiver? = null

    private var lastLowBand = 101
    private var fullAnnounced = false
    private var batteryStateInitialized = false
    private var wasCharging = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        tts = TextToSpeech(this, this)

        webView = WebView(this)
        setContentView(webView)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = true
        }

        webView.webViewClient = WebViewClient()

        webView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(
                request: android.webkit.PermissionRequest
            ) {
                runOnUiThread {
                    request.grant(request.resources)
                }
            }
        }

        webView.addJavascriptInterface(Bridge(), "AndroidBridge")

        // Original TUFHAN design is loaded from assets.
        webView.loadUrl("file:///android_asset/index.html")

        registerWakeReceiver()

        // App launch par greeting nahi bolega.
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED
        ) {
            installModelAndStartService()
        } else {
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                REQUEST_MIC
            )
        }
    }

    // ---------------- TTS: Hindi + English ----------------

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            ttsReady = false
            js("onVoiceStatus('Text-to-speech start nahi hua')")
            return
        }

        val engine = tts ?: return

        engine.setSpeechRate(0.92f)
        engine.setPitch(1.0f)

        engine.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {

                override fun onStart(utteranceId: String?) {}

                override fun onDone(utteranceId: String?) {
                    afterSpeaking(utteranceId)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    js("onVoiceStatus('Awaaz mein dikkat aayi')")
                    afterSpeaking(utteranceId)
                }

                override fun onError(
                    utteranceId: String?,
                    errorCode: Int
                ) {
                    js("onVoiceStatus('Awaaz mein dikkat aayi')")
                    afterSpeaking(utteranceId)
                }
            }
        )

        ttsReady = true
        startBatteryWatch()
        js("onVoiceStatus('TUFHAN taiyar hai')")
    }

    // Bolna khatam hone ke baad wake word wapas chalu.
    private fun afterSpeaking(utteranceId: String?) {
        // Greeting ke baad startListening khud chalta hai.
        if (utteranceId == "wake_greeting") return
        restartWakeServiceLater(500L)
    }

    private fun chooseVoiceForText(text: String) {
        val engine = tts ?: return

        val hasHindiScript = text.any {
            it in '\u0900'..'\u097F'
        }

        val locale = if (hasHindiScript) {
            Locale("hi", "IN")
        } else {
            Locale("en", "IN")
        }

        val result = engine.setLanguage(locale)

        if (result == TextToSpeech.LANG_MISSING_DATA ||
            result == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            engine.setLanguage(Locale.getDefault())
        }
    }

    private fun speakText(text: String, utteranceId: String) {
        if (!ttsReady || text.isBlank()) return

        val engine = tts ?: return

        // Bolte waqt wake word ka mic band.
        stopWakeService()
        chooseVoiceForText(text)

        engine.speak(
            text,
            TextToSpeech.QUEUE_FLUSH,
            null,
            utteranceId
        )
    }

    // ---------------- Wake word ----------------

    private fun registerWakeReceiver() {
        if (wakeReceiver != null) return

        wakeReceiver = object : BroadcastReceiver() {

            override fun onReceive(
                context: Context?,
                intent: Intent?
            ) {
                if (intent?.action != WakeWordService.ACTION_WAKE) return

                speakText("हाँ, बोलो।", "wake_greeting")

                handler.postDelayed({
                    if (!isFinishing && !isDestroyed) {
                        startListening()
                    }
                }, 1800L)
            }
        }

        val filter = IntentFilter(WakeWordService.ACTION_WAKE)

        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(
                wakeReceiver,
                filter,
                Context.RECEIVER_NOT_EXPORTED
            )
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(wakeReceiver, filter)
        }
    }

    // ---------------- Hindi model installation ----------------

    private fun installModelAndStartService() {
        if (modelReady) {
            startWakeService()
            return
        }

        if (modelInstalling) return

        modelInstalling = true

        js("onVoiceStatus('Hindi voice model check ho raha hai...')")

        ModelInstaller.install(this) { success, message ->

            modelInstalling = false

            if (isFinishing || isDestroyed) return@install

            if (success) {
                modelReady = true

                Toast.makeText(
                    this,
                    message,
                    Toast.LENGTH_SHORT
                ).show()

                js("onVoiceStatus('TUFHAN wake word ready')")
                startWakeService()

            } else {
                Toast.makeText(
                    this,
                    message,
                    Toast.LENGTH_LONG
                ).show()

                js("onVoiceStatus('Hindi model install nahi hua')")
            }
        }
    }

    private fun startWakeService() {
        if (wakeServiceStarted || !modelReady) return

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) return

        val intent = Intent(this, WakeWordService::class.java)

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }

            wakeServiceStarted = true
            js("onVoiceStatus('TUFHAN sun raha hai')")

        } catch (_: Exception) {
            wakeServiceStarted = false
            js("onVoiceStatus('Wake service start nahi hua')")
        }
    }

    private fun stopWakeService() {
        stopService(Intent(this, WakeWordService::class.java))
        wakeServiceStarted = false
    }

    private fun restartWakeServiceLater(delay: Long = 3500L) {
        handler.postDelayed({

            if (!isFinishing &&
                !isDestroyed &&
                modelReady &&
                !isRecognizing &&
                tts?.isSpeaking != true
            ) {
                startWakeService()
            }

        }, delay)
    }

    // ---------------- Microphone permission ----------------

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        )

        if (requestCode == REQUEST_MIC) {

            if (grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            ) {
                installModelAndStartService()

            } else {
                Toast.makeText(
                    this,
                    "Microphone permission zaroori hai",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    // ---------------- Battery alerts ----------------

    private fun startBatteryWatch() {
        if (batteryReceiver != null) return

        batteryReceiver = object : BroadcastReceiver() {

            override fun onReceive(
                context: Context?,
                intent: Intent?
            ) {
                if (intent == null) return

                val level = intent.getIntExtra(
                    BatteryManager.EXTRA_LEVEL,
                    -1
                )

                val scale = intent.getIntExtra(
                    BatteryManager.EXTRA_SCALE,
                    100
                )

                val status = intent.getIntExtra(
                    BatteryManager.EXTRA_STATUS,
                    -1
                )

                if (level < 0 || scale <= 0) return

                val pct = level * 100 / scale

                val charging =
                    status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL

                val full =
                    status == BatteryManager.BATTERY_STATUS_FULL ||
                    pct >= 100

                handleBattery(pct, charging, full)
            }
        }

        registerReceiver(
            batteryReceiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
    }

    private fun handleBattery(
        pct: Int,
        charging: Boolean,
        full: Boolean
    ) {
        if (!batteryStateInitialized) {
            batteryStateInitialized = true
            wasCharging = charging

            if (charging) lastLowBand = 101
            if (full) fullAnnounced = true

            return
        }

        // Charger connected: announce only once per connection.
        if (charging && !wasCharging) {

            say(
                "जान, मोबाइल चार्ज हो रहा है।",
                "Jaan, mobile charge ho raha hai."
            )

            lastLowBand = 101
        }

        // Full charge: announce once.
        if (charging && full && !fullAnnounced) {

            fullAnnounced = true

            say(
                "जान, बैटरी फुल चार्ज हो गई है, चार्जर हटा लो।",
                "Jaan, battery full charge ho gayi hai, charger hata lo."
            )
        }

        if (!charging || !full) {
            fullAnnounced = false
        }

        // Low battery alerts: 20, 15, 10, 5 percent.
        if (!charging) {

            val band = listOf(20, 15, 10, 5)
                .filter { pct <= it }
                .minOrNull()

            if (band != null && band < lastLowBand) {

                lastLowBand = band

                say(
                    "जान, बैटरी डिस्चार्ज हो रही है, $pct प्रतिशत बचा है।",
                    "Jaan, battery discharge ho rahi hai, $pct percent bacha hai."
                )
            }
        }

        wasCharging = charging
    }

    private fun say(spoken: String, shown: String) {

        speakText(
            spoken,
            "battery_${System.currentTimeMillis()}"
        )

        js(
            "if(typeof add==='function') add('ai'," +
                JSONObject.quote(shown) + ")"
        )
    }

    // ---------------- JavaScript bridge ----------------

    inner class Bridge {

        @JavascriptInterface
        fun speak(text: String) {
            runOnUiThread {
                speakText(
                    text,
                    "bridge_${System.currentTimeMillis()}"
                )
            }
        }

        @JavascriptInterface
        fun listen() {
            runOnUiThread {
                startListening()
            }
        }
    }

    private fun js(code: String) {
        if (::webView.isInitialized) {

            runOnUiThread {

                if (!isFinishing && !isDestroyed) {
                    webView.evaluateJavascript(code, null)
                }
            }
        }
    }

    // ---------------- Speech recognition ----------------

    private fun startListening() {
        if (isRecognizing) return

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                REQUEST_MIC
            )

            js("onVoiceStatus('Mic permission allow karo')")
            return
        }

        // Tufhan bol raha ho to chup karke suno.
        tts?.stop()
        stopWakeService()

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            js("onVoiceStatus('Voice recognition available nahi hai')")
            restartWakeServiceLater()
            return
        }

        try {
            recognizer?.destroy()

            recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            isRecognizing = true

            recognizer?.setRecognitionListener(
                object : RecognitionListener {

                    override fun onReadyForSpeech(params: Bundle?) {
                        js("onVoiceStatus('Sun raha hoon...')")
                    }

                    override fun onBeginningOfSpeech() {}

                    override fun onRmsChanged(rmsdB: Float) {}

                    override fun onBufferReceived(buffer: ByteArray?) {}

                    override fun onEndOfSpeech() {
                        js("onVoiceStatus('Jawab taiyar ho raha hai...')")
                    }

                    override fun onError(error: Int) {

                        isRecognizing = false

                        js(
                            "onVoiceStatus('Dobara try karo (code $error)')"
                        )

                        destroyRecognizer()
                        restartWakeServiceLater(2500L)
                    }

                    override fun onResults(results: Bundle?) {

                        val list = results?.getStringArrayList(
                            SpeechRecognizer.RESULTS_RECOGNITION
                        )

                        val recognizedText = list?.firstOrNull()

                        // WhatsApp command pehle check hoga.
                        if (recognizedText != null &&
                            WhatsAppHelper.handle(this@MainActivity, recognizedText)
                        ) {
                            isRecognizing = false
                            destroyRecognizer()
                            restartWakeServiceLater()
                            return
                        }

                        if (!recognizedText.isNullOrBlank()) {

                            js(
                                "onVoiceResult(" +
                                    JSONObject.quote(recognizedText) + ")"
                            )

                        } else {
                            js("onVoiceStatus('Kuch sunai nahi diya')")
                        }

                        isRecognizing = false

                        destroyRecognizer()
                        restartWakeServiceLater()
                    }

                    override fun onPartialResults(
                        partialResults: Bundle?
                    ) {}

                    override fun onEvent(
                        eventType: Int,
                        params: Bundle?
                    ) {}
                }
            )

            val intent = Intent(
                RecognizerIntent.ACTION_RECOGNIZE_SPEECH
            ).apply {

                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )

                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE,
                    "hi-IN"
                )

                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE,
                    "hi-IN"
                )

                putExtra(
                    RecognizerIntent.EXTRA_PARTIAL_RESULTS,
                    false
                )
            }

            recognizer?.startListening(intent)

        } catch (_: Exception) {

            isRecognizing = false

            js("onVoiceStatus('Voice recognition start nahi hua')")

            destroyRecognizer()
            restartWakeServiceLater()
        }
    }

    private fun destroyRecognizer() {
        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
        }

        recognizer = null
    }

    // ---------------- Back button ----------------

    @Suppress("DEPRECATION")
    override fun onBackPressed() {

        if (::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    // ---------------- Cleanup ----------------

    override fun onDestroy() {

        handler.removeCallbacksAndMessages(null)

        stopWakeService()

        wakeReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (_: Exception) {
            }
        }

        wakeReceiver = null

        batteryReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (_: Exception) {
            }
        }

        batteryReceiver = null

        isRecognizing = false
        destroyRecognizer()

        tts?.stop()
        tts?.shutdown()
        tts = null
        ttsReady = false

        if (::webView.isInitialized) {
            webView.removeJavascriptInterface("AndroidBridge")
            webView.destroy()
        }

        super.onDestroy()
    }

    companion object {
        private const val REQUEST_MIC = 1001
    }
}
