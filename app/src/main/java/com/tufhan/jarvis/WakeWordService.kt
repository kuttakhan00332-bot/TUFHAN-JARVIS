package com.tufhan.jarvis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.util.Log
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class WakeWordService : Service() {

    companion object {
        private const val TAG = "TUFHAN_WAKE"
        private const val CHANNEL_ID = "tufhan_wake_channel"
        private const val NOTIFICATION_ID = 101

        const val ACTION_STOP =
            "com.tufhan.jarvis.STOP_WAKE"

        const val ACTION_WAKE =
            "com.tufhan.jarvis.WAKE_DETECTED"

        private const val SAMPLE_RATE = 16000
        private const val MODEL_FOLDER = "vosk-model-small-hi-0.22"
    }

    private val running = AtomicBoolean(false)

    @Volatile
    private var audioRecord: AudioRecord? = null

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        if (intent?.action == ACTION_STOP) {
            stopListening()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        if (running.get()) {
            return START_NOT_STICKY
        }

        try {
            startWakeForeground()
        } catch (e: Exception) {
            Log.e(TAG, "Foreground start failed", e)
            stopSelf()
            return START_NOT_STICKY
        }

        if (!running.compareAndSet(false, true)) {
            return START_NOT_STICKY
        }

        Thread {
            listenForWakeWord()
        }.apply {
            name = "TufhanWakeListener"
            start()
        }

        return START_NOT_STICKY
    }

    // ---------------- Notification ----------------

    private fun createNotificationChannel() {

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {

            val channel = NotificationChannel(
                CHANNEL_ID,
                "TUFHAN Wake Word",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "TUFHAN wake word listening service"
            }

            val manager =
                getSystemService(Context.NOTIFICATION_SERVICE)
                        as NotificationManager

            manager.createNotificationChannel(channel)
        }
    }

    private fun startWakeForeground() {

        val stopIntent = Intent(
            this,
            WakeWordService::class.java
        ).apply {
            action = ACTION_STOP
        }

        val pendingIntent = PendingIntent.getService(
            this,
            101,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
        )

        val builder =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(this, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(this)
            }

        @Suppress("DEPRECATION")
        val notification: Notification = builder
            .setContentTitle("TUFHAN JARVIS")
            .setContentText("TUFHAN wake word sun raha hai")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .addAction(
                android.R.drawable.ic_media_pause,
                "Stop",
                pendingIntent
            )
            .build()

        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    // ---------------- Vosk Wake Word ----------------

    private fun listenForWakeWord() {

        var model: Model? = null
        var recognizer: Recognizer? = null
        var recorder: AudioRecord? = null

        try {

            val modelDirectory = File(filesDir, MODEL_FOLDER)

            val requiredFolders = listOf(
                "am",
                "conf",
                "graph",
                "ivector"
            )

            if (!modelDirectory.isDirectory ||
                !requiredFolders.all {
                    File(modelDirectory, it).exists()
                }
            ) {
                throw IllegalStateException(
                    "Vosk Hindi model incomplete hai"
                )
            }

            model = Model(modelDirectory.absolutePath)

            if (!running.get()) return

            recognizer = Recognizer(model, SAMPLE_RATE.toFloat())

            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )

            if (minBuffer <= 0) {
                throw IllegalStateException(
                    "Audio buffer create nahi hua"
                )
            }

            val bufferSize = maxOf(minBuffer * 2, SAMPLE_RATE)

            recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )

            audioRecord = recorder

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                throw IllegalStateException(
                    "Microphone initialize nahi hua"
                )
            }

            if (!running.get()) return

            recorder.startRecording()

            // Chhote tukde padhne se service jaldi rukti hai.
            val audioBuffer = ByteArray(4000)

            while (running.get()) {

                val read = recorder.read(
                    audioBuffer,
                    0,
                    audioBuffer.size
                )

                if (!running.get()) break

                if (read <= 0) {
                    Log.w(TAG, "Audio read error: $read")
                    break
                }

                if (recognizer.acceptWaveForm(audioBuffer, read) &&
                    isWakeWordDetected(recognizer.result)
                ) {
                    running.set(false)

                    sendBroadcast(
                        Intent(ACTION_WAKE).setPackage(packageName)
                    )
                }
            }

        } catch (e: Throwable) {

            Log.e(TAG, "Wake listener error", e)

        } finally {

            running.set(false)
            audioRecord = null

            // Sirf yahi thread mic aur model band karta hai.
            try {
                recorder?.release()
            } catch (_: Exception) {
            }

            try {
                recognizer?.close()
            } catch (_: Exception) {
            }

            try {
                model?.close()
            } catch (_: Exception) {
            }

            stopSelf()
        }
    }

    // ---------------- Wake Word Matching ----------------

    private fun isWakeWordDetected(jsonResult: String): Boolean {

        return try {

            val normalized = JSONObject(jsonResult)
                .optString("text", "")
                .lowercase(Locale.ROOT)
                .replace(" ", "")

            normalized.contains("tufhan") ||
                    normalized.contains("tufan") ||
                    normalized.contains("तूफान")

        } catch (e: Exception) {

            Log.e(TAG, "Result parsing error", e)
            false
        }
    }

    // ---------------- Stop Listening ----------------

    private fun stopListening() {

        running.set(false)

        try {
            audioRecord?.stop()
        } catch (e: Exception) {
            Log.e(TAG, "Recorder stop error", e)
        }
    }

    override fun onDestroy() {
        // Model aur mic ko listening thread khud band karega.
        stopListening()
        super.onDestroy()
    }
}
