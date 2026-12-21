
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

    fun install(context: Context, onComplete: (Boolean, String) -> Unit) {
        val mainHandler = Handler(Looper.getMainLooper())

        fun finish(success: Boolean, message: String) {
            mainHandler.post {
                onComplete(success, message)
            }
        }

        Thread {
            val zipFile = File(context.cacheDir, "vosk-model.zip")
            val temp = File(context.cacheDir, "vosk-extracted")

            try {
                val target = File(context.filesDir, MODEL_NAME)

                if (listOf("am", "conf", "graph", "ivector")
                        .all { File(target, it).exists() }) {
                    finish(true, "Hindi model already installed")
                    return@Thread
                }

                val connection = URL(MODEL_URL).openConnection()
                        as HttpURLConnection

                try {
                    connection.connectTimeout = 30000
                    connection.readTimeout = 120000
                    connection.instanceFollowRedirects = true
                    connection.connect()

                    if (connection.responseCode != 200) {
                        throw Exception(
                            "Download failed: ${connection.responseCode}"
                        )
                    }

                    connection.inputStream.use { input ->
                        FileOutputStream(zipFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                } finally {
                    connection.disconnect()
                }

                temp.deleteRecursively()
                temp.mkdirs()

                ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        val out = File(temp, entry.name)

                        if (!out.canonicalPath.startsWith(
                                temp.canonicalPath + File.separator
                            )
                        ) {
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

                if (!listOf("am", "conf", "graph", "ivector")
                        .all { File(extracted, it).exists() }) {
                    throw Exception("Hindi model folder incomplete or missing")
                }

                target.deleteRecursively()
                extracted.copyRecursively(target, true)

                zipFile.delete()
                temp.deleteRecursively()

                finish(true, "Hindi model installed successfully")

            } catch (e: Exception) {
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
