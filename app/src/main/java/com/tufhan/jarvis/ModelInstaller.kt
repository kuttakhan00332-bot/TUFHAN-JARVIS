
package com.tufhan.jarvis

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

object ModelInstaller {

    private const val MODEL_URL =
        "PASTE_GITHUB_RELEASE_ASSET_DIRECT_DOWNLOAD_URL_HERE"

    private const val MODEL_NAME = "vosk-model-small-hi-0.22"

    fun install(context: Context, onComplete: (Boolean, String) -> Unit) {
        Thread {
            try {
                val target = File(context.filesDir, MODEL_NAME)

                if (File(target, "am").exists() &&
                    File(target, "conf").exists() &&
                    File(target, "graph").exists() &&
                    File(target, "ivector").exists()
                ) {
                    onComplete(true, "Hindi model already installed")
                    return@Thread
                }

                val zipFile = File(context.cacheDir, "vosk-model.zip")
                val connection = URL(MODEL_URL).openConnection()
                    as HttpURLConnection

                connection.connectTimeout = 30000
                connection.readTimeout = 120000
                connection.instanceFollowRedirects = true
                connection.connect()

                if (connection.responseCode != 200) {
                    throw Exception("Download failed: ${connection.responseCode}")
                }

                connection.inputStream.use { input ->
                    FileOutputStream(zipFile).use { output ->
                        input.copyTo(output)
                    }
                }
                connection.disconnect()

                val temp = File(context.cacheDir, "vosk-extracted")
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
                            FileOutputStream(out).use { fileOut ->
                                zis.copyTo(fileOut)
                            }
                        }
                        zis.closeEntry()
                    }
                }

                val extracted = File(temp, MODEL_NAME)
                if (!File(extracted, "am").exists()) {
                    throw Exception("Hindi model folder not found in ZIP")
                }

                target.deleteRecursively()
                if (!extracted.copyRecursively(target, true).exists()) {
                    throw Exception("Model extraction failed")
                }

                zipFile.delete()
                temp.deleteRecursively()

                onComplete(true, "Hindi model installed successfully")

            } catch (e: Exception) {
                onComplete(false, e.message ?: "Model installation failed")
            }
        }.start()
    }
}
