
package com.tufhan.jarvis

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

object ModelInstaller {

    private const val MODEL_URL =
        "https://github.com/kuttakhan00332-bot/TUFHAN-JARVIS/releases/download/v1.0.0/vosk-model-small-hi-0.22.zip"

    private const val MODEL_NAME = "vosk-model-small-hi-0.22"

    private val REQUIRED_FOLDERS =
        listOf("am", "conf", "graph", "ivector")

    fun install(
        context: Context,
        onComplete: (Boolean, String) -> Unit
    ) {
        val mainHandler = Handler(Looper.getMainLooper())

        fun finish(success: Boolean, message: String) {
            mainHandler.post {
                onComplete(success, message)
            }
        }

        Thread {
            val zipFile = File(context.cacheDir, "vosk-model.zip")
            val temp = File(context.cacheDir, "vosk-extracted")
            val staging = File(context.filesDir, "$MODEL_NAME-new")
            val target = File(context.filesDir, MODEL_NAME)
            val backup = File(context.filesDir, "$MODEL_NAME-backup")

            fun isValid(folder: File): Boolean {
                return REQUIRED_FOLDERS.all {
                    File(folder, it).isDirectory
                }
            }

            try {
                if (isValid(target)) {
                    finish(true, "Hindi model already installed")
                    return@Thread
                }

                zipFile.delete()
                temp.deleteRecursively()
                staging.deleteRecursively()

                val connection =
                    URL(MODEL_URL).openConnection() as HttpURLConnection

                try {
                    connection.connectTimeout = 30000
                    connection.readTimeout = 120000
                    connection.instanceFollowRedirects = true
                    connection.connect()

                    if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                        throw Exception(
                            "Download failed: ${connection.responseCode}"
                        )
                    }

                    connection.inputStream.use { input ->
                        FileOutputStream(zipFile).use { output ->
                            input.copyTo(output)
                            output.fd.sync()
                        }
                    }
                } finally {
                    connection.disconnect()
                }

                if (!zipFile.exists() || zipFile.length() == 0L) {
                    throw Exception("Downloaded ZIP is empty")
                }

                temp.mkdirs()

                ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        val out = File(temp, entry.name)

                        val root = temp.canonicalPath +
                            File.separator

                        if (!out.canonicalPath.startsWith(root)) {
                            throw Exception("Invalid ZIP entry")
                        }

                        if (entry.isDirectory) {
                            out.mkdirs()
                        } else {
                            out.parentFile?.mkdirs()

                            FileOutputStream(out).use { output ->
                                zis.copyTo(output)
                            }
                        }

                        zis.closeEntry()
                    }
                }

                val extracted = File(temp, MODEL_NAME)

                if (!isValid(extracted)) {
                    throw Exception("Hindi model folder incomplete or missing")
                }

                extracted.copyRecursively(staging, true)

                if (!isValid(staging)) {
                    throw Exception("Model verification failed")
                }

                backup.deleteRecursively()

                if (target.exists() && !target.renameTo(backup)) {
                    throw Exception("Could not back up old model")
                }

                if (!staging.renameTo(target)) {
                    if (backup.exists()) {
                        backup.renameTo(target)
                    }
                    throw Exception("Could not install new model")
                }

                backup.deleteRecursively()
                zipFile.delete()
                temp.deleteRecursively()

                finish(true, "Hindi model installed successfully")

            } catch (e: Exception) {
                staging.deleteRecursively()

                if (!target.exists() && backup.exists()) {
                    backup.renameTo(target)
                }

                zipFile.delete()
                temp.deleteRecursively()

                finish(
                    false,
                    e.message ?: "Model installation failed"
                )
            }
        }.start()
    }
}
