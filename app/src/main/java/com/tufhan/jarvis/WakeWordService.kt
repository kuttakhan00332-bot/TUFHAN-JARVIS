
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
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class WakeWordService : Service() {

    private val listening = AtomicBoolean(false)
    private val wakeDetected = AtomicBoolean(false)

    @Volatile
    private var audioRecord: AudioRecord? = null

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
            stopListening()
            stopSelf(startId)
            return START_NOT_STICKY
        }

        if (listening.get()) {
            return START_NOT_STICKY
        }

        return try {
            createNotificationChannel()

            val notification = Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("TUFHAN JARVIS")
                .setContentText("Wake word listening is active")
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

            wakeDetected.set(false)
            startListening(startId)

            START_NOT_STICKY

        } catch (e: Exception) {
            stopSelf(startId)
            START_NOT_STICKY
        }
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

    private fun startListening(startId: Int) {
        if (!listening.compareAndSet(false, true)) return

        thread(name = "TufhanWakeWorker") {

            var localRecorder: AudioRecord? = null
            var localModel: Model? = null
            var localRecognizer: Recognizer? = null

            try {
                val modelFolder = File(
                    filesDir,
                    "vosk-model-small-hi-0.22"
                )

                if (!File(modelFolder, "am").isDirectory) {
                    throw Exception("Hindi model not installed")
                }

                localModel = Model(modelFolder.absolutePath)
                localRecognizer = Recognizer(localModel, 16000.0f)

                if (!listening.get()) return@thread

                val minBuffer = AudioRecord.getMinBufferSize(
                    16000,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )

                if (minBuffer <= 0) {
                    throw Exception("Invalid microphone buffer")
                }

                localRecorder = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    16000,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuffer * 2
                )

                audioRecord = localRecorder

                if (localRecorder.state != AudioRecord.STATE_INITIALIZED) {
                    throw Exception("Microphone initialization failed")
                }

                if (!listening.get()) return@thread

                localRecorder.startRecording()

                val buffer = ByteArray(minBuffer)

                while (listening.get() && !wakeDetected.get()) {

                    val count = localRecorder.read(
                        buffer,
                        0,
                        buffer.size
                    )

                    if (count < 0) {
                        throw Exception("Microphone read failed: $count")
                    }

                    if (count > 0) {
                        val accepted = localRecognizer.acceptWaveForm(
                            buffer,
                            count
                        )

                        if (accepted) {
                            val result = JSONObject(
                                localRecognizer.result
                            )

                            val words = result.optString("text", "")
                                .lowercase()

                            val detected =
                                words.contains("tufhan") ||
                                words.contains("tufan") ||
                                words.contains("तूफान")

                            if (detected &&
                                wakeDetected.compareAndSet(false, true)
                            ) {
                                listening.set(false)

                                sendBroadcast(
                                    Intent(ACTION_WAKE)
                                        .setPackage(packageName)
                                )

                                break
                            }
                        }
                    }
                }

            } catch (e: Exception) {
                listening.set(false)

            } finally {
                listening.set(false)

                if (audioRecord === localRecorder) {
                    audioRecord = null
                }

                try {
                    localRecorder?.let {
                        if (it.recordingState ==
                            AudioRecord.RECORDSTATE_RECORDING
                        ) {
                            it.stop()
                        }
                        it.release()
                    }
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

                stopSelf(startId)
            }
        }
    }

    private fun stopListening() {
        listening.set(false)

        try {
            audioRecord?.let {
                if (it.recordingState ==
                    AudioRecord.RECORDSTATE_RECORDING
                ) {
                    it.stop()
                }
            }
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        stopListening()
        super.onDestroy()
    }
}
