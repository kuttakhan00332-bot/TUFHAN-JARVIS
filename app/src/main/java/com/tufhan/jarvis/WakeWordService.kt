
package com.tufhan.jarvis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import org.vosk.Model
import org.vosk.Recognizer
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

class WakeWordService : Service() {

    private var audioRecord: AudioRecord? = null
    private var model: Model? = null
    private var recognizer: Recognizer? = null
    private var listening = false

    companion object {
        const val CHANNEL_ID = "tufhan_wake_channel"
        const val NOTIFICATION_ID = 101
        const val ACTION_STOP = "com.tufhan.jarvis.STOP_WAKE"
        const val ACTION_WAKE = "com.tufhan.jarvis.WAKE_DETECTED"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        createNotificationChannel()

        val notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("TUFHAN JARVIS")
            .setContentText("Wake word service active")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        startListening()
        return START_STICKY
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "TUFHAN Wake Word",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun startListening() {
        if (listening) return

        thread {
            try {
                val modelFolder = File(
                    filesDir,
                    "vosk-model-small-hi-0.22"
                )

                if (!File(modelFolder, "am").exists()) {
                    stopSelf()
                    return@thread
                }

                model = Model(modelFolder.absolutePath)
                recognizer = Recognizer(model, 16000.0f)

                val minBuffer = AudioRecord.getMinBufferSize(
                    16000,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )

                audioRecord = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    16000,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuffer * 2
                )

                audioRecord?.startRecording()
                listening = true

                val buffer = ByteArray(minBuffer)

                while (listening) {
                    val count = audioRecord?.read(
                        buffer, 0, buffer.size
                    ) ?: 0

                    if (count > 0 &&
                        recognizer?.acceptWaveForm(buffer, count) == true
                    ) {
                        val result = JSONObject(
                            recognizer?.result ?: "{}"
                        )
                        val words = result.optString("text", "")
                            .lowercase()

                        if (
                            words.contains("tufhan") ||
                            words.contains("tufan") ||
                            words.contains("तूफान")
                        ) {
                            sendBroadcast(
                                Intent(ACTION_WAKE)
                                    .setPackage(packageName)
                            )
                        }
                    }
                }

            } catch (e: Exception) {
                stopSelf()
            }
        }
    }

    override fun onDestroy() {
        listening = false

        try {
            audioRecord?.stop()
            audioRecord?.release()
            recognizer?.close()
            model?.close()
        } catch (_: Exception) {
        }

        audioRecord = null
        recognizer = null
        model = null

        super.onDestroy()
    }
}
