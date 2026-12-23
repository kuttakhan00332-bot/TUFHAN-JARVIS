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
        private const val MODEL_FOLDER
