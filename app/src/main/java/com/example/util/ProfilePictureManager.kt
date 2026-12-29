package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import kotlin.math.max

object ProfilePictureManager {

    /**
     * Copies and optimizes a picked image Uri (e.g. from PhotoPicker content://)
     * to a permanent private app storage file in context.filesDir.
     * Returns the persistent file URI string ("file:///...").
     */
    suspend fun savePickedImageLocally(
        context: Context,
        sourceUri: Uri,
        userId: String
    ): String = withContext(Dispatchers.IO) {
        try {
            val avatarsDir = File(context.filesDir, "avatars").apply { mkdirs() }
            val cleanUid = userId.replace("[^a-zA-Z0-9_]".toRegex(), "_")
            val destFile = File(avatarsDir, "avatar_${cleanUid}.jpg")

            val inputStream: InputStream? = context.contentResolver.openInputStream(sourceUri)
            val originalBitmap = BitmapFactory.decodeStream(inputStream)
            inputStream?.close()

            if (originalBitmap != null) {
                // Check EXIF orientation
                val rotatedBitmap = try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        val exifStream = context.contentResolver.openInputStream(sourceUri)
                        val exif = exifStream?.let { ExifInterface(it) }
                        val orientation = exif?.getAttributeInt(
                            ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_NORMAL
                        ) ?: ExifInterface.ORIENTATION_NORMAL
                        exifStream?.close()
                        rotateBitmapIfNeeded(originalBitmap, orientation)
                    } else {
                        originalBitmap
                    }
                } catch (_: Exception) {
                    originalBitmap
                }

                // Scale down to max 800x800 for optimal memory and storage
                val scaledBitmap = scaleBitmapToMax(rotatedBitmap, 800)

                FileOutputStream(destFile).use { out ->
                    scaledBitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
                }
                Uri.fromFile(destFile).toString()
            } else {
                sourceUri.toString()
            }
        } catch (e: Exception) {
            sourceUri.toString()
        }
    }

    /**
     * Converts a local image (file:// or content://) into a compact Base64 data URI
     * (~10-18KB) suitable for storing in Supabase `profiles.avatar_url` TEXT column,
     * allowing all other contacts to display the user's avatar.
     */
    suspend fun createBase64Thumbnail(
        context: Context,
        imageUriString: String?,
        maxDim: Int = 160
    ): String? = withContext(Dispatchers.IO) {
        if (imageUriString.isNullOrBlank()) return@withContext null
        // If it's already an http/https url (e.g. from Google Account), return as is
        if (imageUriString.startsWith("http://") || imageUriString.startsWith("https://") || imageUriString.startsWith("data:image")) {
            return@withContext imageUriString
        }

        try {
            val uri = Uri.parse(imageUriString)
            val inputStream: InputStream? = if (uri.scheme == "file") {
                File(uri.path ?: "").inputStream()
            } else {
                context.contentResolver.openInputStream(uri)
            }
            val originalBitmap = BitmapFactory.decodeStream(inputStream)
            inputStream?.close() ?: return@withContext null

            val thumbBitmap = scaleBitmapToMax(originalBitmap, maxDim)
            val baos = ByteArrayOutputStream()
            thumbBitmap.compress(Bitmap.CompressFormat.JPEG, 78, baos)
            val bytes = baos.toByteArray()
            val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            "data:image/jpeg;base64,$base64"
        } catch (_: Exception) {
            null
        }
    }

    const val MAX_AVATAR_BYTES = 5 * 1024 * 1024 // 5 MB

    /**
     * Decodes a picked image URI, respects EXIF rotation, and compresses it to a JPEG
     * guaranteed to be strictly under [maxBytes] (default 5 MB) for Supabase Storage upload.
     */
    suspend fun convertToJpegUnder5Mb(
        context: Context,
        sourceUri: Uri,
        maxBytes: Int = MAX_AVATAR_BYTES
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        try {
            val originalBitmap = context.contentResolver.openInputStream(sourceUri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            } ?: return@withContext Result.failure(Exception("Could not decode the selected image."))

            val rotatedBitmap = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    val orientation = context.contentResolver.openInputStream(sourceUri)?.use { exifStream ->
                        ExifInterface(exifStream).getAttributeInt(
                            ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_NORMAL
                        )
                    } ?: ExifInterface.ORIENTATION_NORMAL
                    rotateBitmapIfNeeded(originalBitmap, orientation)
                } else {
                    originalBitmap
                }
            } catch (_: Exception) {
                originalBitmap
            }

            var currentBitmap = scaleBitmapToMax(rotatedBitmap, 1280)
            var bytes = ByteArray(0)
            for (scaleStep in 0..3) {
                for (quality in listOf(90, 82, 74, 65, 55, 45, 35)) {
                    val baos = ByteArrayOutputStream()
                    currentBitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos)
                    bytes = baos.toByteArray()
                    if (bytes.size <= maxBytes) {
                        return@withContext Result.success(bytes)
                    }
                }
                val nextDim = ((max(currentBitmap.width, currentBitmap.height)) * 0.72f).toInt().coerceAtLeast(256)
                currentBitmap = scaleBitmapToMax(currentBitmap, nextDim)
            }
            if (bytes.isNotEmpty() && bytes.size <= maxBytes) {
                Result.success(bytes)
            } else {
                Result.failure(Exception("Selected photo is too large to compress under 5 MB."))
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to convert image to JPEG."))
        }
    }

    private fun scaleBitmapToMax(source: Bitmap, maxDim: Int): Bitmap {
        val width = source.width
        val height = source.height
        if (width <= maxDim && height <= maxDim) return source

        val scale = maxDim.toFloat() / max(width, height).toFloat()
        val newWidth = (width * scale).toInt()
        val newHeight = (height * scale).toInt()
        return Bitmap.createScaledBitmap(source, newWidth, newHeight, true)
    }

    private fun rotateBitmapIfNeeded(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}
