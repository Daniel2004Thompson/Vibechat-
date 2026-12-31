package com.example.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale

object FileUtils {

    const val MAX_MEDIA_BYTES = 40L * 1024L * 1024L // 40 MB

    data class FileMetadata(
        val displayName: String,
        val sizeBytes: Long,
        val formattedSize: String,
        val extension: String,
        val mimeType: String,
        val localFilePath: String
    )

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB")
        val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt()
        val index = digitGroups.coerceIn(0, units.size - 1)
        val value = bytes / Math.pow(1024.0, index.toDouble())
        return String.format(Locale.US, "%.1f %s", value, units[index])
    }

    suspend fun savePickedFileLocally(
        context: Context,
        sourceUri: Uri,
        maxBytes: Long = MAX_MEDIA_BYTES
    ): Result<FileMetadata> = withContext(Dispatchers.IO) {
        var fileName = "attachment_${System.currentTimeMillis()}"
        var fileSize = 0L

        val resolvedMime = runCatching { context.contentResolver.getType(sourceUri) }.getOrNull()
            ?.takeIf { it.isNotBlank() }

        try {
            context.contentResolver.query(sourceUri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst()) {
                    if (nameIndex != -1) {
                        fileName = cursor.getString(nameIndex)?.takeIf { it.isNotBlank() } ?: fileName
                    }
                    if (sizeIndex != -1 && !cursor.isNull(sizeIndex)) {
                        fileSize = cursor.getLong(sizeIndex)
                    }
                }
            }
        } catch (_: Exception) {
        }

        if (fileSize > maxBytes) {
            return@withContext Result.failure(Exception("File must be 40 MB or smaller."))
        }

        val mimeExt = resolvedMime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
            ?.lowercase()
        val existingExt = fileName.substringAfterLast(".", "").lowercase()
        val extension = existingExt.ifBlank { mimeExt.orEmpty() }
        val finalName = if (existingExt.isBlank() && !mimeExt.isNullOrBlank()) {
            "$fileName.$mimeExt"
        } else {
            fileName
        }
        val finalMime = resolvedMime
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
            ?: "application/octet-stream"

        val chatFilesDir = File(context.filesDir, "chat_files").apply { mkdirs() }
        val safeName = finalName.replace("[\\\\/:*?\"<>|]".toRegex(), "_")
        val destFile = File(chatFilesDir, "${System.currentTimeMillis()}_$safeName")

        try {
            val inputStream: InputStream = context.contentResolver.openInputStream(sourceUri)
                ?: return@withContext Result.failure(Exception("Could not open the selected file."))
            var copied = 0L
            inputStream.use { input ->
                FileOutputStream(destFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        copied += read
                        if (copied > maxBytes) {
                            destFile.delete()
                            return@withContext Result.failure(Exception("File must be 40 MB or smaller."))
                        }
                        output.write(buffer, 0, read)
                    }
                }
            }
            if (copied <= 0L) {
                destFile.delete()
                return@withContext Result.failure(Exception("Selected file is empty."))
            }
            fileSize = copied
        } catch (e: Exception) {
            destFile.delete()
            return@withContext Result.failure(Exception(e.localizedMessage ?: "Failed to read the selected file."))
        }

        Result.success(
            FileMetadata(
                displayName = finalName,
                sizeBytes = fileSize,
                formattedSize = formatFileSize(fileSize),
                extension = extension,
                mimeType = finalMime,
                localFilePath = destFile.absolutePath
            )
        )
    }

    fun openFile(context: Context, filePathOrUri: String) {
        try {
            val file = File(filePathOrUri)
            val uri = if (file.exists()) {
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
            } else {
                Uri.parse(filePathOrUri)
            }

            val extension = file.extension.lowercase()
            val mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "*/*"

            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            // Fallback: try sharing intent or general view
            try {
                val file = File(filePathOrUri)
                if (file.exists()) {
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        file
                    )
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "*/*"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "Open file with...").apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    })
                }
            } catch (_: Exception) {}
        }
    }
}
