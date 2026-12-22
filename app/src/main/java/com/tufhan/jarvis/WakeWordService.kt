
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

    @Volatile
    private var audioThread: Thread? = null

    @Volatile
    private var model: Model? = null

    @Volatile
    private var recognizer: Recognizer? = null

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

        audioThread = Thread {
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

        val notification: Notification =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {

                Notification.Builder(this, CHANNEL_ID)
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

            } else {

                @Suppress("DEPRECATION")
                Notification.Builder(this)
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
            }

        if (Build.VERSION.SDK_INT >= 29) {

            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )

        } else {

            startForeground(
                NOTIFICATION_ID,
                notification
            )
        }
    }

    // ---------------- Vosk Wake Word ----------------

    private fun listenForWakeWord() {

        var localModel: Model? = null
        var localRecognizer: Recognizer? = null
        var localRecorder: AudioRecord? = null

        try {

            if (!running.get()) return

            val modelDirectory = File(
                filesDir,
                MODEL_FOLDER
            )

            val requiredFolders = listOf(
                "am",
                "conf",
                "graph",
                "ivector"
            )

            if (!modelDirectory.exists() ||
                !modelDirectory.isDirectory ||
                !requiredFolders.all {
                    File(modelDirectory, it).exists()
                }
            ) {
                throw IllegalStateException(
                    "Vosk Hindi model incomplete hai"
                )
            }

            Log.i(TAG, "Loading Hindi model")

            localModel = Model(modelDirectory.absolutePath)
            model = localModel

            localRecognizer = Recognizer(
                localModel,
                SAMPLE_RATE.toFloat()
            )

            recognizer = localRecognizer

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

            val bufferSize = maxOf(
                minBuffer * 2,
                SAMPLE_RATE
            )

            localRecorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )

            audioRecord = localRecorder

            if (localRecorder.state != AudioRecord.STATE_INITIALIZED) {
                throw IllegalStateException(
                    "Microphone initialize nahi hua"
                )
            }

            if (!running.get()) return

            localRecorder.startRecording()

            Log.i(TAG, "Wake listener started")

            val audioBuffer = ByteArray(bufferSize)

            while (running.get()) {

                val read = localRecorder.read(
                    audioBuffer,
                    0,
                    audioBuffer.size
                )

                if (!running.get()) break

                if (read <= 0) {
                    Log.w(TAG, "Audio read error: $read")
                    continue
                }

                val recognized =
                    localRecognizer.acceptWaveForm(
                        audioBuffer,
                        read
                    )

                if (recognized) {

                    val result = localRecognizer.result

                    if (isWakeWordDetected(result)) {

                        Log.i(TAG, "Wake word detected")

                        running.set(false)

                        sendBroadcast(
                            Intent(ACTION_WAKE).setPackage(packageName)
                        )

                        break
                    }
                }
            }

        } catch (e: Exception) {

            Log.e(TAG, "Wake listener error", e)

        } finally {

            running.set(false)

            try {
                if (localRecorder?.recordingState ==
                    AudioRecord.RECORDSTATE_RECORDING
                ) {
                    localRecorder.stop()
                }
            } catch (_: Exception) {
            }

            try {
                localRecorder?.release()
            } catch (_: Exception) {
            }

            try {
                localRecognizer?.close()
            } catch (_: Exception) {
            }

            try {
                localModel?.close()
            } catch (_: Exception) {
            }

            if (audioRecord === localRecorder) {
                audioRecord = null
            }

            if (recognizer === localRecognizer) {
                recognizer = null
            }

            if (model === localModel) {
                model = null
            }

            audioThread = null

            Log.i(TAG, "Wake listener stopped")

            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    // ---------------- Wake Word Matching ----------------

    private fun isWakeWordDetected(jsonResult: String): Boolean {

        return try {

            val text = JSONObject(jsonResult)
                .optString("text", "")
                .lowercase(Locale.ROOT)

            val normalized = text
                .replace(" ", "")
                .replace("-", "")
                .replace(".", "")
                .replace(",", "")

            Log.d(TAG, "Recognized: $text")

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
            val recorder = audioRecord

            if (recorder?.recordingState ==
                AudioRecord.RECORDSTATE_RECORDING
            ) {
                recorder.stop()
            }

        } catch (e: Exception) {
            Log.e(TAG, "Recorder stop error", e)
        }
    }

    override fun onDestroy() {

        stopListening()

        try {
            recognizer?.close()
        } catch (_: Exception) {
        }

        try {
            model?.close()
        } catch (_: Exception) {
        }

        try {
            audioRecord?.release()
        } catch (_: Exception) {
        }

        recognizer = null
        model = null
        audioRecord = null

        super.onDestroy()
    }
}
