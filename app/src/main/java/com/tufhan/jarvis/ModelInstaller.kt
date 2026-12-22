
package com.tufhan.jarvis

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

object ModelInstaller {

    private const val TAG = "TUFHAN_INSTALLER"

    private const val MODEL_NAME = "vosk-model-small-hi-0.22"

    private const val MODEL_URL =
        "https://github.com/kuttakhan00332-bot/TUFHAN-JARVIS/releases/download/v1.0.0/vosk-model-small-hi-0.22.zip"

    private const val MAX_DOWNLOAD_BYTES = 150L * 1024L * 1024L
    private const val MAX_EXTRACTED_BYTES = 250L * 1024L * 1024L

    private val mainHandler = Handler(Looper.getMainLooper())

    fun install(
        context: Context,
        callback: (Boolean, String) -> Unit
    ) {
        val appContext = context.applicationContext

        Thread {
            try {
                val destination = File(
                    appContext.filesDir,
                    MODEL_NAME
                )

                if (isModelValid(destination)) {
                    postResult(
                        callback,
                        true,
                        "Hindi voice model pehle se installed hai."
                    )
                    return@Thread
                }

                val cacheDirectory = File(
                    appContext.cacheDir,
                    "tufhan_model_install"
                )

                if (!cacheDirectory.exists() &&
                    !cacheDirectory.mkdirs()
                ) {
                    throw Exception("Temporary folder nahi bana.")
                }

                val zipFile = File(
                    cacheDirectory,
                    "vosk-model.zip"
                )

                val extractDirectory = File(
                    cacheDirectory,
                    "extracted"
                )

                deleteSafely(extractDirectory)

                Log.i(TAG, "Downloading Hindi model")

                downloadModel(zipFile)

                Log.i(TAG, "Extracting Hindi model")

                if (!extractDirectory.mkdirs()) {
                    throw Exception("Extraction folder nahi bana.")
                }

                extractZip(zipFile, extractDirectory)

                val extractedModel = findModelFolder(
                    extractDirectory
                )

                if (!isModelValid(extractedModel)) {
                    throw Exception(
                        "Downloaded Vosk model incomplete hai."
                    )
                }

                val stagedDirectory = File(
                    appContext.filesDir,
                    "$MODEL_NAME.new"
                )

                val backupDirectory = File(
                    appContext.filesDir,
                    "$MODEL_NAME.backup"
                )

                deleteSafely(stagedDirectory)
                deleteSafely(backupDirectory)

                copyDirectory(
                    extractedModel,
                    stagedDirectory
                )

                if (!isModelValid(stagedDirectory)) {
                    throw Exception(
                        "Installed model verification fail hua."
                    )
                }

                if (destination.exists() &&
                    !destination.renameTo(backupDirectory)
                ) {
                    throw Exception(
                        "Purana model backup nahi ho paya."
                    )
                }

                if (!stagedDirectory.renameTo(destination)) {

                    if (backupDirectory.exists()) {
                        backupDirectory.renameTo(destination)
                    }

                    throw Exception(
                        "Model final folder mein move nahi hua."
                    )
                }

                deleteSafely(backupDirectory)
                deleteSafely(cacheDirectory)

                if (!isModelValid(destination)) {
                    throw Exception(
                        "Final model verification fail hua."
                    )
                }

                Log.i(TAG, "Hindi model installed successfully")

                postResult(
                    callback,
                    true,
                    "TUFHAN Hindi voice model successfully install ho gaya."
                )

            } catch (e: Exception) {

                Log.e(TAG, "Model installation failed", e)

                postResult(
                    callback,
                    false,
                    "Model install nahi hua: ${e.message ?: "Unknown error"}"
                )
            }

        }.apply {
            name = "TufhanModelInstaller"
            start()
        }
    }

    // ---------------- Download ----------------

    private fun downloadModel(outputFile: File) {

        var connection: HttpURLConnection? = null

        try {
            connection = URL(MODEL_URL)
                .openConnection() as HttpURLConnection

            connection.apply {
                requestMethod = "GET"
                connectTimeout = 20000
                readTimeout = 30000
                instanceFollowRedirects = true
                setRequestProperty(
                    "User-Agent",
                    "TUFHAN-JARVIS-Android"
                )
                connect()
            }

            val responseCode = connection.responseCode

            if (responseCode != HttpURLConnection.HTTP_OK) {
                throw Exception(
                    "Download server error: HTTP $responseCode"
                )
            }

            val contentLength = connection.contentLengthLong

            if (contentLength > MAX_DOWNLOAD_BYTES) {
                throw Exception("Model ZIP bahut bada hai.")
            }

            connection.inputStream.use { input ->

                BufferedInputStream(input).use { buffered ->

                    FileOutputStream(outputFile).use { output ->

                        val buffer = ByteArray(8192)
                        var total = 0L

                        while (true) {

                            val count = buffered.read(buffer)

                            if (count == -1) break

                            total += count

                            if (total > MAX_DOWNLOAD_BYTES) {
                                throw Exception(
                                    "Download size limit cross ho gayi."
                                )
                            }

                            output.write(buffer, 0, count)
                        }

                        output.flush()

                        if (total == 0L) {
                            throw Exception("Downloaded ZIP empty hai.")
                        }
                    }
                }
            }

        } finally {
            connection?.disconnect()
        }
    }

    // ---------------- ZIP Extraction ----------------

    private fun extractZip(
        zipFile: File,
        destination: File
    ) {

        val canonicalDestination =
            destination.canonicalFile

        var extractedBytes = 0L

        ZipInputStream(
            BufferedInputStream(zipFile.inputStream())
        ).use { zip ->

            val buffer = ByteArray(8192)

            while (true) {

                val entry = zip.nextEntry ?: break

                val outputFile = File(
                    destination,
                    entry.name
                ).canonicalFile

                val validPath =
                    outputFile.path.startsWith(
                        canonicalDestination.path +
                                File.separator
                    ) || outputFile == canonicalDestination

                if (!validPath) {
                    throw Exception(
                        "Unsafe ZIP entry detected."
                    )
                }

                if (entry.isDirectory) {

                    if (!outputFile.exists() &&
                        !outputFile.mkdirs()
                    ) {
                        throw Exception(
                            "Folder create nahi hua."
                        )
                    }

                } else {

                    val parent = outputFile.parentFile

                    if (parent != null &&
                        !parent.exists() &&
                        !parent.mkdirs()
                    ) {
                        throw Exception(
                            "ZIP parent folder create nahi hua."
                        )
                    }

                    FileOutputStream(outputFile).use { output ->

                        while (true) {

                            val count = zip.read(buffer)

                            if (count == -1) break

                            extractedBytes += count

                            if (extractedBytes >
                                MAX_EXTRACTED_BYTES
                            ) {
                                throw Exception(
                                    "Extracted model size limit cross ho gayi."
                                )
                            }

                            output.write(buffer, 0, count)
                        }
                    }
                }

                zip.closeEntry()
            }
        }
    }

    // ---------------- Find Model Folder ----------------

    private fun findModelFolder(root: File): File {

        val directFolder = File(root, MODEL_NAME)

        if (directFolder.exists()) {
            return directFolder
        }

        val folders = root.listFiles()
            ?.filter { it.isDirectory }
            ?: emptyList()

        val matchingFolder = folders.firstOrNull {
            it.name == MODEL_NAME
        }

        if (matchingFolder != null) {
            return matchingFolder
        }

        throw Exception(
            "ZIP ke andar $MODEL_NAME folder nahi mila."
        )
    }

    // ---------------- Verify Model ----------------

    private fun isModelValid(directory: File): Boolean {

        if (!directory.exists() || !directory.isDirectory) {
            return false
        }

        val requiredFolders = listOf(
            "am",
            "conf",
            "graph",
            "ivector"
        )

        return requiredFolders.all { folderName ->

            val folder = File(directory, folderName)

            folder.exists() &&
                    folder.isDirectory &&
                    !folder.listFiles().isNullOrEmpty()
        }
    }

    // ---------------- Copy Directory ----------------

    private fun copyDirectory(
        source: File,
        destination: File
    ) {

        if (!source.exists() || !source.isDirectory) {
            throw Exception("Source model folder nahi mila.")
        }

        if (!destination.exists() &&
            !destination.mkdirs()
        ) {
            throw Exception("Staging folder create nahi hua.")
        }

        val children = source.listFiles()
            ?: throw Exception("Model folder read nahi hua.")

        for (child in children) {

            val target = File(
                destination,
                child.name
            )

            if (child.isDirectory) {

                copyDirectory(child, target)

            } else {

                child.inputStream().use { input ->

                    FileOutputStream(target).use { output ->

                        input.copyTo(output)
                        output.flush()
                    }
                }
            }
        }
    }

    // ---------------- Safe Delete ----------------

    private fun deleteSafely(file: File) {

        if (!file.exists()) return

        if (file.isDirectory) {

            file.listFiles()?.forEach {
                deleteSafely(it)
            }
        }

        if (!file.delete()) {
            Log.w(TAG, "Could not delete: ${file.name}")
        }
    }

    // ---------------- Main Thread Callback ----------------

    private fun postResult(
        callback: (Boolean, String) -> Unit,
        success: Boolean,
        message: String
    ) {

        mainHandler.post {
            callback(success, message)
        }
    }
}
