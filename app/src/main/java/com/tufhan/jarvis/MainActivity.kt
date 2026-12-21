package com.tufhan.jarvis

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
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

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 100)
        }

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
                runOnUiThread { request.grant(request.resources) }
            }
        }
        webView.addJavascriptInterface(Bridge(), "AndroidBridge")
        webView.loadDataWithBaseURL(null, PAGE_HTML, "text/html", "UTF-8", null)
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
        }
    }

    inner class Bridge {
        @JavascriptInterface
        fun speak(text: String) {
            runOnUiThread {
                if (ttsReady) {
                    tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis")
                }
            }
        }

        @JavascriptInterface
        fun listen() {
            runOnUiThread { startListening() }
        }
    }

    private fun js(code: String) {
        webView.evaluateJavascript(code, null)
    }

    private fun startListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 100)
            js("onVoiceStatus('Mic permission allow karo')")
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            js("onVoiceStatus('Is phone mein voice recognition nahi mila')")
            return
        }

        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                js("onVoiceStatus('Sun raha hoon...')")
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                js("onVoiceStatus('Sun nahi paya, dobara try karo (code $error)')")
            }
            override fun onResults(results: Bundle?) {
                val list = results?.getStringArrayList(
                    SpeechRecognizer.RESULTS_RECOGNITION
                )
                val text = list?.firstOrNull()
                if (text != null) {
                    js("onVoiceResult(" + JSONObject.quote(text) + ")")
                } else {
                    js("onVoiceStatus('Kuch sunai nahi diya')")
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
        }
        recognizer?.startListening(intent)
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        recognizer?.destroy()
        webView.destroy()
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
        border-radius:24px;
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
<img id="logo" alt="TUFHAN JARVIS" src="data:image/jpeg;base64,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">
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
  d.className = cls; d.textContent = text;
  log.appendChild(d); log.scrollTop = log.scrollHeight;
}

function speak(text){
  if(window.AndroidBridge){
    try{ AndroidBridge.speak(text); }
    catch(e){ add('ai','Awaaz error: '+e.message); }
    return;
  }
  try{
    if(!('speechSynthesis' in window)){ add('ai','(Is phone mein bolne ki suvidha nahi mili)'); return; }
    speechSynthesis.cancel();
    const u = new SpeechSynthesisUtterance(text);
    u.lang = 'hi-IN'; u.rate = 1; u.volume = 1;
    speechSynthesis.speak(u);
  }catch(e){ add('ai','Awaaz error: '+e.message); }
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

function onVoiceResult(t){ statusEl.textContent = 'Ready'; handle(t); }
function onVoiceStatus(s){ statusEl.textContent = s; }

document.getElementById('send').onclick = () => {
  const t = document.getElementById('txt');
  handle(t.value); t.value = '';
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
  const r = new SR(); r.lang = 'hi-IN';
  r.onstart = () => statusEl.textContent = 'Sun raha hoon...';
  r.onend = () => statusEl.textContent = 'Ready';
  r.onerror = e => { statusEl.textContent = 'Mic error: ' + e.error; };
  r.onresult = e => handle(e.results[0][0].transcript);
  r.start();
};
</script>
</body>
</html>"""
    }
}
