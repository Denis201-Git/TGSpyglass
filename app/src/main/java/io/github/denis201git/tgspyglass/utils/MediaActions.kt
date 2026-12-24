package io.github.denis201git.tgspyglass.utils

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

private val MEDIA_EXTENSIONS = setOf(
    "jpg", "jpeg", "png", "webp", "gif",
    "mp4", "mov", "webm", "mkv"
)

suspend fun downloadMedia(
    context: Context,
    url: String,
    mediaType: String
): Boolean = withContext(Dispatchers.IO) {
    if (url.isBlank()) return@withContext false

    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
        return@withContext enqueueLegacyDownload(context, url, mediaType)
    }

    val file = getCachedOrDownloadedFile(context, url, mediaType)
        ?: return@withContext false
    val fileName = mediaFileName(url, mediaType)
    val mimeType = if (mediaType == "video") "video/*" else "image/*"

    saveToDownloads(context, file, fileName, mimeType)
}

suspend fun shareMedia(
    context: Context,
    url: String,
    mediaType: String
): Boolean {
    if (url.isBlank()) return false

    val file = withContext(Dispatchers.IO) {
        getCachedOrDownloadedFile(context, url, mediaType)
    } ?: return false

    val uri = runCatching {
        FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }.getOrNull() ?: return false

    val mimeType = if (mediaType == "video") "video/*" else "image/*"
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    return withContext(Dispatchers.Main) {
        try {
            val chooser = Intent.createChooser(sendIntent, null).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(chooser)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }
}

private fun enqueueLegacyDownload(
    context: Context,
    url: String,
    mediaType: String
): Boolean {
    return runCatching {
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val fileName = mediaFileName(url, mediaType)
        val mimeType = if (mediaType == "video") "video/*" else "image/*"

        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle(fileName)
            .setMimeType(mimeType)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(true)

        manager.enqueue(request)
        true
    }.getOrDefault(false)
}

private fun saveToDownloads(
    context: Context,
    source: File,
    fileName: String,
    mimeType: String
): Boolean {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
        put(MediaStore.Downloads.MIME_TYPE, mimeType)
        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        put(MediaStore.Downloads.IS_PENDING, 1)
    }

    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
    if (uri == null) {
        Log.e("TGParser", "Download failed: MediaStore insert returned null for $fileName")
        return false
    }

    return try {
        resolver.openOutputStream(uri)?.use { output ->
            source.inputStream().use { input ->
                input.copyTo(output)
            }
        } ?: return false

        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        Log.d("TGParser", "Saved to Downloads: $fileName (${source.length()} bytes)")
        true
    } catch (e: Exception) {
        Log.e("TGParser", "Download failed while copying $fileName", e)
        runCatching { resolver.delete(uri, null, null) }
        false
    }
}

private fun getCachedOrDownloadedFile(
    context: Context,
    url: String,
    mediaType: String
): File? {
    val dir = File(context.cacheDir, "shared_media").apply { mkdirs() }
    val file = File(dir, mediaFileName(url, mediaType))

    if (file.exists() && file.length() > 0L) {
        return file
    }

    if (mediaType == "photo" && copyFromCoilCache(context, url, file)) {
        return file
    }

    return downloadToCache(url, file)
}

@OptIn(ExperimentalCoilApi::class)
private fun copyFromCoilCache(
    context: Context,
    url: String,
    target: File
): Boolean {
    val snapshot = context.imageLoader.diskCache?.openSnapshot(url)
    if (snapshot == null) {
        Log.d("TGParser", "Coil cache miss for $url")
        return false
    }

    return try {
        val source = File(snapshot.data.toString())
        if (!source.exists() || source.length() <= 0L) {
            Log.e("TGParser", "Coil cache file missing: $source")
            false
        } else {
            source.copyTo(target, overwrite = true)
            val copied = target.exists() && target.length() > 0L
            Log.d("TGParser", "Copied from Coil cache: $source -> $target ($copied)")
            copied
        }
    } catch (e: Exception) {
        Log.e("TGParser", "Failed to copy from Coil cache", e)
        false
    } finally {
        snapshot.close()
    }
}

private fun downloadToCache(
    url: String,
    target: File
): File? {
    val connection = runCatching {
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/125.0.0.0 Mobile Safari/537.36"
            )
        }
    }.getOrNull() ?: return null

    return try {
        if (connection.responseCode !in 200..299) {
            Log.e("TGParser", "Media download failed: HTTP ${connection.responseCode} for $url")
            null
        } else {
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            if (target.length() > 0L) target else null
        }
    } catch (e: Exception) {
        Log.e("TGParser", "Media download failed for $url", e)
        null
    } finally {
        connection.disconnect()
    }
}

private fun mediaFileName(
    url: String,
    mediaType: String
): String {
    val path = runCatching { URL(url).path }.getOrDefault("")
    val rawName = path.substringAfterLast('/')
    val decoded = runCatching {
        URLDecoder.decode(rawName, Charsets.UTF_8.name())
    }.getOrDefault(rawName)
    val cleaned = decoded
        .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
        .trim('_')

    val fallbackExtension = if (mediaType == "video") "mp4" else "jpg"

    if (cleaned.isBlank()) {
        return "tgspyglass_${System.currentTimeMillis()}.$fallbackExtension"
    }

    val rawExtension = cleaned.substringAfterLast('.', "").lowercase()
    val extension = if (rawExtension in MEDIA_EXTENSIONS) rawExtension else fallbackExtension
    val baseName = if (cleaned.contains('.')) cleaned.substringBeforeLast('.') else cleaned
    val shortBase = baseName.take(80).trim('_', '.', '-')
        .ifBlank { "tgspyglass_${System.currentTimeMillis()}" }
    val finalBase = if (baseName.length > 80) {
        "${shortBase}_${cleaned.hashCode().toUInt()}"
    } else {
        shortBase
    }

    return "$finalBase.$extension"
}
