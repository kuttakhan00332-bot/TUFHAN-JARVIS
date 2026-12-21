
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

        webView.loadDataWithBaseURL(
            "file:///android_asset/",
            PAGE_HTML,
            "text/html",
            "UTF-8",
            null
        )

        registerWakeReceiver()

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED
        ) {
            installModelAndStartService()
        } else {
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                1001
            )
        }
    }

    // ---------- Hindi model installation ----------

    private fun installModelAndStartService() {

        if (modelReady) {
            startWakeService()
            return
        }

        if (modelInstalling) return

        modelInstalling = true

        js("onVoiceStatus('Hindi model check ho raha hai...')")

        Toast.makeText(
            this,
            "TUFHAN Hindi model check kar raha hai",
            Toast.LENGTH_LONG
        ).show()

        ModelInstaller.install(this) { success, message ->

            modelInstalling = false

            if (isFinishing || isDestroyed) return@install

            if (success) {
                modelReady = true

                Toast.makeText(
                    this,
                    message,
                    Toast.LENGTH_LONG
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

    // ---------- Text to speech ----------

    override fun onInit(status: Int) {

        if (status == TextToSpeech.SUCCESS) {

            val result = tts?.setLanguage(Locale("hi", "IN"))

            if (
                result == TextToSpeech.LANG_MISSING_DATA ||
                result == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                tts?.setLanguage(Locale.getDefault())
            }

            ttsReady = true
            startBatteryWatch()
        }
    }

    // ---------- Wake word receiver ----------

    private fun registerWakeReceiver() {

        if (wakeReceiver != null) return

        wakeReceiver = object : BroadcastReceiver() {

            override fun onReceive(
                context: Context?,
                intent: Intent?
            ) {

                if (intent?.action == WakeWordService.ACTION_WAKE) {

                    wakeServiceStarted = false

                    say("हाँ जान, बोलो।", "Haan jaan, bolo.")

                    handler.postDelayed({
                        startListening()
                    }, 2000)
                }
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

    // ---------- Start wake service ----------

    private fun startWakeService() {

        if (wakeServiceStarted) return
        if (!modelReady) return

        if (
            checkSelfPermission(Manifest.permission.RECORD_AUDIO)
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

        } catch (e: Exception) {

            wakeServiceStarted = false

            js("onVoiceStatus('Wake service start nahi hua')")
        }
    }

    private fun stopWakeService() {

        stopService(
            Intent(this, WakeWordService::class.java)
        )

        wakeServiceStarted = false
    }

    private fun restartWakeServiceLater(delay: Long = 4000L) {

        handler.postDelayed({

            if (!isFinishing && !isDestroyed && modelReady) {
                startWakeService()
            }

        }, delay)
    }

    // ---------- Microphone permission ----------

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

        if (requestCode == 1001) {

            if (
                grantResults.isNotEmpty() &&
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

    // ---------- Battery alerts ----------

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

        if (charging && !wasCharging) {

            say(
                "जान, मोबाइल चार्ज हो रहा है।",
                "Jaan, mobile charge ho raha hai."
            )

            lastLowBand = 101
        }

        if (charging && full && !fullAnnounced) {

            fullAnnounced = true

            say(
                "जान, बैटरी फुल चार्ज हो गई है, चार्जर हटा लो।",
                "Jaan, battery full charge ho gayi hai, charger remove kar lo."
            )
        }

        if (!charging || !full) {
            fullAnnounced = false
        }

        if (!charging) {

            val band = listOf(20, 15, 10, 5)
                .filter { pct <= it }
                .minOrNull()

            if (band != null && band < lastLowBand) {

                lastLowBand = band

                say(
                    "जान, बैटरी डिस्चार्ज हो रही है, $pct प्रतिशत बचा है जान।",
                    "Jaan, battery discharge ho rahi hai, $pct% bacha hai Jaan."
                )
            }
        }

        wasCharging = charging
    }

    private fun say(spoken: String, shown: String) {

        if (ttsReady) {

            tts?.speak(
                spoken,
                TextToSpeech.QUEUE_ADD,
                null,
                "tufhan"
            )
        }

        js(
            "if(typeof add==='function') add('ai'," +
                JSONObject.quote(shown) + ")"
        )
    }

    // ---------- JavaScript bridge ----------

    inner class Bridge {

        @JavascriptInterface
        fun speak(text: String) {

            runOnUiThread {

                if (ttsReady) {

                    tts?.speak(
                        text,
                        TextToSpeech.QUEUE_FLUSH,
                        null,
                        "jarvis"
                    )
                }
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
            webView.evaluateJavascript(code, null)
        }
    }

    // ---------- Speech recognition ----------

    private fun startListening() {

        if (
            checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {

            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                1001
            )

            js("onVoiceStatus('Mic permission allow karo')")
            return
        }

        stopWakeService()

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {

            js("onVoiceStatus('Voice recognition available nahi hai')")

            restartWakeServiceLater()
            return
        }

        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this)

        recognizer?.setRecognitionListener(
            object : RecognitionListener {

                override fun onReadyForSpeech(params: Bundle?) {
                    js("onVoiceStatus('Sun raha hoon...')")
                }

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {}

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {}

                override fun onError(error: Int) {

                    js(
                        "onVoiceStatus('Dobara try karo (code $error)')"
                    )

                    recognizer?.destroy()
                    recognizer = null

                    restartWakeServiceLater(2000L)
                }

                override fun onResults(results: Bundle?) {

                    val list = results?.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION
                    )

                    val text = list?.firstOrNull()

                    if (text != null) {

                        js(
                            "onVoiceResult(" +
                                JSONObject.quote(text) + ")"
                        )

                    } else {

                        js("onVoiceStatus('Kuch sunai nahi diya')")
                    }

                    recognizer?.destroy()
                    recognizer = null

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
        }

        try {

            recognizer?.startListening(intent)

        } catch (e: Exception) {

            js("onVoiceStatus('Voice recognition start nahi hua')")

            recognizer?.destroy()
            recognizer = null

            restartWakeServiceLater()
        }
    }

    // ---------- Back button ----------

    @Suppress("DEPRECATION")
    override fun onBackPressed() {

        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    // ---------- Cleanup ----------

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

        recognizer?.destroy()
        recognizer = null

        tts?.stop()
        tts?.shutdown()
        tts = null

        if (::webView.isInitialized) {
            webView.destroy()
        }

        super.onDestroy()
    }

    // ---------- TUFHAN interface ----------

    companion object {

        private const val PAGE_HTML = """
<!DOCTYPE html>
<html>
<head>
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<style>
body {
    background: #101827;
    color: white;
    font-family: Arial, sans-serif;
    text-align: center;
    padding: 20px;
}
h1 {
    color: #36d6ff;
    margin-top: 35px;
}
#status {
    color: #8ee7ff;
    margin: 25px;
}
button {
    background: #087fa5;
    color: white;
    border: none;
    border-radius: 25px;
    padding: 15px 25px;
    margin: 10px;
    font-size: 17px;
}
input {
    padding: 13px;
    width: 85%;
    border-radius: 15px;
    border: none;
    margin-top: 15px;
}
#messages {
    text-align: left;
    margin-top: 25px;
    overflow-wrap: anywhere;
}
</style>
</head>
<body>

<h1>TUFHAN JARVIS</h1>

<p id="status">Ready</p>

<button onclick="AndroidBridge.speak('Haan jaan, main taiyar hoon')">
🔊 Awaaz test
</button>

<button onclick="AndroidBridge.listen()">
🎤 Bolo
</button>

<div>
<input id="message" placeholder="Apna message likho">
<button onclick="sendMessage()">Bhejo</button>
</div>

<div id="messages"></div>

<script>

function onVoiceStatus(text) {
    document.getElementById('status').innerText = text;
}

function add(type, text) {
    const messages = document.getElementById('messages');
    const p = document.createElement('p');
    p.innerText = (type === 'ai' ? 'TUFHAN: ' : 'You: ') + text;
    messages.appendChild(p);
}

function onVoiceResult(text) {
    add('user', text);
    onVoiceStatus('Voice received');
}

function sendMessage() {
    const box = document.getElementById('message');
    const text = box.value.trim();

    if (!text) return;

    add('user', text);
    box.value = '';

    AndroidBridge.speak(text);
}

</script>

</body>
</html>
"""
    }
}
