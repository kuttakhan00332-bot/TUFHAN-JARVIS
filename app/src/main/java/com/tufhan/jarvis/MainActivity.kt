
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
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    private lateinit var webView: WebView
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var recognizer: SpeechRecognizer? = null

    private val handler = Handler(Looper.getMainLooper())
    private var wakeReceiver: BroadcastReceiver? = null
    private var wakeServiceStarted = false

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
            override fun onPermissionRequest(request: PermissionRequest) {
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
            startWakeService()
        } else {
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                100
            )
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val r = tts?.setLanguage(Locale("hi", "IN"))

            if (r == TextToSpeech.LANG_MISSING_DATA ||
                r == TextToSpeech.LANG_NOT_SUPPORTED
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
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == WakeWordService.ACTION_WAKE) {
                    wakeServiceStarted = false

                    tts?.speak(
                        "हाँ जान, बोलो।",
                        TextToSpeech.QUEUE_FLUSH,
                        null,
                        "wake_reply"
                    )

                    handler.postDelayed({
                        startListening()
                    }, 1500)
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

    private fun startWakeService() {
        if (wakeServiceStarted) return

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
        } catch (e: Exception) {
            js("onVoiceStatus('Wake service start nahi hua')")
        }
    }

    private fun stopWakeService() {
        stopService(Intent(this, WakeWordService::class.java))
        wakeServiceStarted = false
    }

    private fun restartWakeServiceLater(delay: Long = 4000L) {
        handler.postDelayed({
            if (!isFinishing && !isDestroyed) {
                startWakeService()
            }
        }, delay)
    }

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

        if (requestCode == 100 &&
            grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        ) {
            startWakeService()
        }
    }

    // ---------- Battery alerts ----------

    private fun startBatteryWatch() {
        if (batteryReceiver != null) return

        batteryReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent == null) return

                val level = intent.getIntExtra(
                    BatteryManager.EXTRA_LEVEL, -1
                )
                val scale = intent.getIntExtra(
                    BatteryManager.EXTRA_SCALE, 100
                )
                val status = intent.getIntExtra(
                    BatteryManager.EXTRA_STATUS, -1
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
                "battery"
            )
        }

        js(
            "if (typeof add === 'function') add('ai', " +
                JSONObject.quote(shown) + ")"
        )
    }

    // ---------- Voice bridge ----------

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
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                100
            )
            js("onVoiceStatus('Mic permission allow karo')")
            return
        }

        stopWakeService()

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            js("onVoiceStatus('Is phone mein voice recognition nahi mila')")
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
                        "onVoiceStatus('Sun nahi paya, dobara try karo (code $error)')"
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

                override fun onPartialResults(partialResults: Bundle?) {}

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

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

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

        tts?.stop()
        tts?.shutdown()
        recognizer?.destroy()

        if (::webView.isInitialized) {
            webView.destroy()
        }

        super.onDestroy()
    }

    companion object {
        private const val PAGE_HTML = """<!DOCTYPE html>
<html lang="hi">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>TUFHAN JARVIS</title>
<style>
  body{margin:0;background:#050a14;color:#7fd8ff;font-family:sans-serif;
       display:flex;flex-direction:column;height:100vh}
  #logo{display:block;width:110px;height:110px;margin:14px auto 0;
        border-radius:24px;object-fit:cover;
        box-shadow:0 0 12px #0e7bb5,0 0 28px rgba(0,180,255,.6)}
  h1{text-align:center;margin:10px 0 4px;letter-spacing:3px;
     text-shadow:0 0 8px #0e7bb5,0 0 18px #00b4ff}
  #status{text-align:center;font-size:14px;color:#4fa3c7}
  #log{flex:1;overflow-y:auto;padding:12px}
  .me{color:#fff;margin:8px 0;text-align:right}
  .ai{color:#7fd8ff;margin:8px 0}
  #bar{display:flex;gap:8px;padding:10px}
  input{flex:1;padding:12px;border-radius:10px;border:1px solid #1e4a66;
        background:#0a1626;color:#fff;font-size:16px}
  button{padding:12px 14px;border:0;border-radius:10px;background:#0e7bb5;
         color:#fff;font-size:16px}
  #mic{background:#c0392b}
  #test{margin:0 10px 10px;background:#1e4a66}
  body::before{
    content:"";position:fixed;inset:0;pointer-events:none;z-index:9999;
    border-radius:18px;
    box-shadow:inset 0 0 22px 5px #0e7bb5,
               inset 0 0 70px 12px rgba(0,180,255,.35);
    animation:glow 2.5s ease-in-out infinite alternate;
  }
  @keyframes glow{from{opacity:.5}to{opacity:1}}
</style>
</head>
<body>
<img id="logo" alt="TUFHAN JARVIS" src="file:///android_res/drawable/file_000000007ad48211b322591bba903245.png">
<h1>TUFHAN JARVIS</h1>
<div id="status">Ready</div>
<div id="log"></div>
<button id="test">🔊 Awaaz test</button>
<div id="bar">
  <input id="txt" placeholder="Yahan likho...">
  <button id="send">Bhejo</button>
  <button id="mic">🎤</button>
</div>
<script>
const log = document.getElementById('log');
const statusEl = document.getElementById('status');

function add(cls, text){
  const d = document.createElement('div');
  d.className = cls;
  d.textContent = text;
  log.appendChild(d);
  log.scrollTop = log.scrollHeight;
}

function speak(text){
  if(window.AndroidBridge){
    try{
      AndroidBridge.speak(text);
    }catch(e){
      add('ai','Awaaz error: '+e.message);
    }
    return;
  }

  try{
    if(!('speechSynthesis' in window)){
      add('ai','(Is phone mein bolne ki suvidha nahi mili)');
      return;
    }

    speechSynthesis.cancel();
    const u = new SpeechSynthesisUtterance(text);
    u.lang = 'hi-IN';
    u.rate = 1;
    u.volume = 1;
    speechSynthesis.speak(u);
  }catch(e){
    add('ai','Awaaz error: '+e.message);
  }
}

function reply(q){
  const s = q.toLowerCase();
  const now = new Date();

  if(/time|samay|waqt|baje/.test(s))
    return 'Abhi samay hai ' + now.toLocaleTimeString('hi-IN');

  if(/date|tarikh|aaj kya din|din kya/.test(s))
    return 'Aaj ki tarikh hai ' + now.toLocaleDateString('hi-IN');

  if(/hello|hi|namaste|salam|jarvis/.test(s))
    return 'Namaste! Main TUFHAN JARVIS hoon. Bataiye, kya madad karoon?';

  if(/naam|name|kaun/.test(s))
    return 'Main TUFHAN JARVIS hoon, aapka apna AI assistant.';

  if(/shukriya|thanks|thank/.test(s))
    return 'Koi baat nahi, hamesha haazir hoon.';

  return 'Maine suna: ' + q + '. Abhi main sirf basic sawaalon ke jawab de sakta hoon.';
}

function handle(q){
  if(!q.trim()) return;

  add('me', q);
  const r = reply(q);
  add('ai', r);
  speak(r);
}

function onVoiceResult(t){
  statusEl.textContent = 'Ready';
  handle(t);
}

function onVoiceStatus(s){
  statusEl.textContent = s;
}

document.getElementById('send').onclick = () => {
  const t = document.getElementById('txt');
  handle(t.value);
  t.value = '';
};

document.getElementById('test').onclick = () => {
  add('ai','Awaaz test chal raha hai');
  speak('Namaste, main JARVIS hoon. Kya aapko meri awaaz aa rahi hai?');
};

document.getElementById('mic').onclick = () => {
  if(window.AndroidBridge){
    statusEl.textContent = 'Sun raha hoon...';
    AndroidBridge.listen();
    return;
  }

  const SR = window.SpeechRecognition || window.webkitSpeechRecognition;

  if(!SR){
    statusEl.textContent = 'Is app mein sunna abhi supported nahi';
    add('ai','Mic se sunna yahan nahi chal raha. Likh kar poochho.');
    return;
  }

  const r = new SR();
  r.lang = 'hi-IN';
  r.onstart = () => statusEl.textContent = 'Sun raha hoon...';
  r.onend = () => statusEl.textContent = 'Ready';
  r.onerror = e => {
    statusEl.textContent = 'Mic error: ' + e.error;
  };
  r.onresult = e => handle(e.results[0][0].transcript);
  r.start();
};
</script>
</body>
</html>"""
    }
}
