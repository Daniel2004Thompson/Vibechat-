package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.remote.SupabaseChatMediaService
import com.example.ui.theme.VibeBlue
import com.example.util.FileUtils
import kotlinx.coroutines.launch

/**
 * Renders a chat photo from either a local URI (self-chat) or a private Supabase
 * Storage path in "chat-media" using a short-lived signed URL with retry on error.
 */
@Composable
fun ChatMediaImage(
    mediaUri: String,
    imageHeight: Dp,
    bubbleTextColor: Color,
    modifier: Modifier = Modifier
) {
    val isPrivatePath = SupabaseChatMediaService.isStoragePath(mediaUri)
    var resolvedUrl by remember(mediaUri) { mutableStateOf(if (isPrivatePath) null else mediaUri) }
    var isLoading by remember(mediaUri) { mutableStateOf(isPrivatePath) }
    var errorMessage by remember(mediaUri) { mutableStateOf<String?>(null) }
    var retryToken by remember(mediaUri) { mutableIntStateOf(0) }

    LaunchedEffect(mediaUri, retryToken) {
        if (!isPrivatePath) {
            resolvedUrl = mediaUri
            isLoading = false
            errorMessage = null
            return@LaunchedEffect
        }
        isLoading = true
        errorMessage = null
        val res = SupabaseChatMediaService.createSignedUrl(mediaUri)
        isLoading = false
        res.onSuccess { url ->
            resolvedUrl = url
        }.onFailure { err ->
            errorMessage = err.localizedMessage ?: "Failed to load photo"
        }
    }

    when {
        isLoading -> {
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .height(imageHeight)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    strokeWidth = 2.5.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        errorMessage != null -> {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                modifier = modifier
                    .fillMaxWidth()
                    .height(imageHeight.coerceAtLeast(120.dp))
                    .testTag("chat_image_error_card")
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.BrokenImage,
                        contentDescription = "Photo unavailable",
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    TextButton(
                        onClick = { retryToken++ },
                        modifier = Modifier.testTag("retry_load_image_button")
                    ) {
                        Text(
                            text = "Retry",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
        !resolvedUrl.isNullOrBlank() -> {
            AsyncImage(
                model = resolvedUrl,
                contentDescription = "Attached image",
                modifier = modifier
                    .fillMaxWidth()
                    .height(imageHeight)
                    .clip(RoundedCornerShape(14.dp)),
                contentScale = ContentScale.Crop,
                onError = {
                    if (isPrivatePath) {
                        errorMessage = "Photo could not be displayed."
                    }
                }
            )
        }
        else -> {
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .height(imageHeight)
                    .clip(RoundedCornerShape(14.dp))
                    .background(bubbleTextColor.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Photo unavailable",
                    style = MaterialTheme.typography.bodySmall,
                    color = bubbleTextColor.copy(alpha = 0.7f)
                )
            }
        }
    }
}

/**
 * Renders a chat document card. For private "chat-media" paths, tapping downloads
 * the file using a signed URL into app cache and opens it via FileProvider, with
 * inline error message and Retry button if downloading fails.
 */
@Composable
fun ChatMediaFileCard(
    mediaUri: String,
    displayName: String,
    bubbleTextColor: Color,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isPrivatePath = SupabaseChatMediaService.isStoragePath(mediaUri)
    var isDownloading by remember(mediaUri) { mutableStateOf(false) }
    var errorMessage by remember(mediaUri) { mutableStateOf<String?>(null) }

    fun openOrDownload() {
        if (mediaUri.isBlank() || isDownloading) return
        if (!isPrivatePath) {
            errorMessage = null
            FileUtils.openFile(context, mediaUri)
            return
        }
        isDownloading = true
        errorMessage = null
        scope.launch {
            val res = SupabaseChatMediaService.downloadToCache(
                context = context,
                objectPath = mediaUri,
                displayName = displayName
            )
            isDownloading = false
            res.onSuccess { localFile ->
                FileUtils.openFile(context, localFile.absolutePath)
            }.onFailure { err ->
                errorMessage = err.localizedMessage ?: "Failed to open file"
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (!isDark) Color(0xFFEDF5FF) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        border = if (!isDark) BorderStroke(1.dp, Color(0xFFD0E3FC)) else null,
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = ::openOrDownload)
            .testTag("chat_file_card")
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(VibeBlue.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (isDownloading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = VibeBlue
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.InsertDriveFile,
                            contentDescription = "Document",
                            tint = VibeBlue
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayName.ifBlank { "Attached File" },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = bubbleTextColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = when {
                            isDownloading -> "Downloading…"
                            errorMessage != null -> "Tap Retry to try again"
                            else -> "Tap to open document"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (errorMessage != null) MaterialTheme.colorScheme.error else bubbleTextColor.copy(alpha = 0.7f)
                    )
                }
            }
            if (errorMessage != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = ::openOrDownload,
                        modifier = Modifier.testTag("retry_load_file_button")
                    ) {
                        Text(
                            text = "Retry",
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
