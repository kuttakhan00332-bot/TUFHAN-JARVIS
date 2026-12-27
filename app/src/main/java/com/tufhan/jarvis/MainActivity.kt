    // ---------------- JavaScript bridge ----------------

    inner class Bridge {

        @JavascriptInterface
        fun speak(text: String) {
            runOnUiThread {
                speakText(text, "bridge_${System.currentTimeMillis()}")
            }
        }

        @JavascriptInterface
        fun listen() {
            runOnUiThread { startListening() }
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

            recognizer?.setRecognitionListener(object : RecognitionListener {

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
                    js("onVoiceStatus('Dobara try karo (code $error)')")
                    destroyRecognizer()
                    restartWakeServiceLater(2500L)
                }

                override fun onResults(results: Bundle?) {
                    val recognizedText = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()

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
                        js("onVoiceResult(" + JSONObject.quote(recognizedText) + ")")
                    } else {
                        js("onVoiceStatus('Kuch sunai nahi diya')")
                    }

                    isRecognizing = false
                    destroyRecognizer()
                    restartWakeServiceLater()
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
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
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
            try { unregisterReceiver(it) } catch (_: Exception) {}
        }
        wakeReceiver = null

        batteryReceiver?.let {
            try { unregisterReceiver(it) } catch (_: Exception) {}
        }
        batteryReceiver = null

        isRecognizing = false
        destroyRecognizer()

        tts?.stop()
        tts?.shutdown()
        tts = null
        ttsReady = false

        if (::we
