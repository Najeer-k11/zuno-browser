package com.zuno.browser.browser

import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.zuno.browser.MainActivity
import com.zuno.browser.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.WebResponse
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

enum class DownloadStatus { RUNNING, DONE, FAILED, CANCELLED }

/** One download. [location] is a content:// URI (API 29+) or an absolute file path (older). */
class DownloadItem(
    val id: String = UUID.randomUUID().toString(),
    name: String,
    val url: String,
    val mime: String,
    val time: Long = System.currentTimeMillis(),
    val private: Boolean = false,
    location: String? = null,
    total: Long = -1,
    received: Long = 0,
    status: DownloadStatus = DownloadStatus.RUNNING,
) {
    var name by mutableStateOf(name)
    var location by mutableStateOf(location)
    var total by mutableLongStateOf(total)
    var received by mutableLongStateOf(received)
    var status by mutableStateOf(status)
    internal var job: Job? = null

    val progress: Float? get() = if (total > 0) (received.toFloat() / total).coerceIn(0f, 1f) else null

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("url", url).put("mime", mime).put("time", time)
        .put("location", location ?: "").put("total", total).put("received", received).put("status", status.name)

    companion object {
        fun fromJson(o: JSONObject) = DownloadItem(
            id = o.getString("id"),
            name = o.getString("name"),
            url = o.optString("url"),
            mime = o.optString("mime").ifBlank { "application/octet-stream" },
            time = o.optLong("time"),
            location = o.optString("location").ifBlank { null },
            total = o.optLong("total", -1),
            received = o.optLong("received"),
            // Anything still running when the process died was interrupted.
            status = runCatching { DownloadStatus.valueOf(o.getString("status")) }.getOrDefault(DownloadStatus.FAILED)
                .let { if (it == DownloadStatus.RUNNING) DownloadStatus.FAILED else it },
        )
    }
}

/**
 * Streams Gecko's external responses into the public Downloads folder and keeps a list of them
 * (persisted, minus private-mode downloads) so they can be opened, shared or deleted later.
 */
class Downloads(
    private val context: Context,
    private val scope: CoroutineScope,
    private val message: (String) -> Unit,
) {
    private val file = File(context.filesDir, "downloads.json")
    val items = mutableStateListOf<DownloadItem>()

    val activeCount: Int get() = items.count { it.status == DownloadStatus.RUNNING }

    init {
        runCatching {
            if (file.exists()) {
                val a = JSONArray(file.readText())
                for (i in 0 until a.length()) items += DownloadItem.fromJson(a.getJSONObject(i))
            }
        }
    }

    private fun save() {
        val json = JSONArray(items.filter { !it.private && it.status != DownloadStatus.RUNNING }.take(200).map { it.toJson() }).toString()
        scope.launch(Dispatchers.IO) { runCatching { file.writeText(json) } }
    }

    fun start(response: WebResponse, private: Boolean) {
        val body = response.body ?: return
        val disposition = response.headers["Content-Disposition"] ?: response.headers["content-disposition"]
        val rawMime = (response.headers["Content-Type"] ?: response.headers["content-type"])?.substringBefore(';')?.trim()
        val name = URLUtil.guessFileName(response.uri, disposition, rawMime)
        val mime = rawMime?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
            ?: "application/octet-stream"
        val total = (response.headers["Content-Length"] ?: response.headers["content-length"])?.toLongOrNull() ?: -1
        val item = DownloadItem(name = name, url = response.uri, mime = mime, private = private, total = total)
        items.add(0, item)
        message("Downloading $name…")

        launchDownload(item, body)
    }

    /** Saves an already-available stream (e.g. the printed page as PDF) into Downloads. */
    fun saveStream(input: InputStream, name: String, mime: String, private: Boolean) {
        val item = DownloadItem(name = name, url = "", mime = mime, private = private)
        items.add(0, item)
        message("Saving $name…")
        launchDownload(item, input)
    }

    private fun launchDownload(item: DownloadItem, input: InputStream) {
        item.job = scope.launch {
            val err = writeDownload(item, input)
            item.job = null
            finishDownload(item, err)
        }
    }

    private fun finishDownload(item: DownloadItem, err: Throwable?) {
        when {
            err == null -> { item.status = DownloadStatus.DONE; message("Saved ${item.name} to Downloads") }
            err is CancellationException -> { item.status = DownloadStatus.CANCELLED; item.location = null }
            else -> { item.status = DownloadStatus.FAILED; item.location = null; message("Download failed: ${item.name}") }
        }
        if (item.status == DownloadStatus.DONE || item.status == DownloadStatus.FAILED) notifyDone(item)
        save()
    }

    /** Fetches [url] (context-menu Save image / Download link) into the Downloads folder. */
    fun saveUrl(url: String, private: Boolean) {
        val name = URLUtil.guessFileName(url, null, null)
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
            ?: "application/octet-stream"
        val item = DownloadItem(name = name, url = url, mime = mime, private = private)
        items.add(0, item)
        message("Downloading $name…")
        item.job = scope.launch {
            val err = runCatching {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 30000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Android 14; Mobile) Zuno")
                }
                if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
                if (conn.contentLengthLong > 0) item.total = conn.contentLengthLong
                writeDownload(item, conn.inputStream)?.let { throw it }
            }.exceptionOrNull()
            item.job = null
            finishDownload(item, err)
        }
    }

    /** Downloads an image to cache and shares it through the system chooser. */
    fun shareImage(url: String) {
        scope.launch(Dispatchers.IO) {
            val result = runCatching {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 30000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Android 14; Mobile) Zuno")
                }
                if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
                val guessed = URLUtil.guessFileName(url, null, conn.contentType)
                val ext = guessed.substringAfterLast('.', "").lowercase().ifBlank { "jpg" }
                val mime = conn.contentType?.substringBefore(';')?.trim()?.takeIf { it.startsWith("image/") }
                    ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "image/*"
                val dir = File(context.cacheDir, "shared").apply { mkdirs() }
                val file = File(dir, "image-${System.currentTimeMillis()}.$ext")
                conn.inputStream.use { input ->
                    file.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > 25L * 1024 * 1024) error("image too large")
                            out.write(buf, 0, n)
                        }
                    }
                }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                withContext(Dispatchers.Main) {
                    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            if (result.isFailure) withContext(Dispatchers.Main) { message("Couldn't share this image") }
        }
    }

    private companion object { const val CHANNEL = "downloads" }

    /** Set by the UI lifecycle: completion notifications only fire while backgrounded. */
    @Volatile var foreground: Boolean = true

    private fun notifyDone(item: DownloadItem) {
        if (item.private || foreground) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        runCatching {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_DEFAULT),
            )
            val intent = Intent(context, MainActivity::class.java).apply {
                putExtra("open_downloads", "1")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val pending = PendingIntent.getActivity(
                context, item.id.hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val text = if (item.status == DownloadStatus.DONE) "Saved to Downloads" else "Download failed"
            val notification = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_zuno)
                .setContentTitle(item.name)
                .setContentText(text)
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context).notify(item.id.hashCode(), notification)
        }
    }

    /** Streams [input] into the public Downloads folder. Returns null on success, the error otherwise. */
    private suspend fun writeDownload(item: DownloadItem, input: InputStream): Throwable? = try {
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            var pending: Uri? = null
            var target: File? = null
            try {
                val out = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, item.name)
                        put(MediaStore.Downloads.MIME_TYPE, item.mime)
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("insert")
                    pending = uri
                    // MediaStore renames duplicates ("file (1).pdf"); show the real name.
                    displayName(uri)?.let { real -> withContext(Dispatchers.Main) { item.name = real } }
                    withContext(Dispatchers.Main) { item.location = uri.toString() }
                    resolver.openOutputStream(uri) ?: error("open")
                } else {
                    val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
                    val f = uniqueFile(dir, item.name)
                    target = f
                    withContext(Dispatchers.Main) { item.name = f.name; item.location = f.absolutePath }
                    f.outputStream()
                }
                out.use { o ->
                    input.use { stream ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var lastTick = 0L
                        while (true) {
                            ensureActive()
                            val n = stream.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n)
                            done += n
                            val now = System.currentTimeMillis()
                            if (now - lastTick > 120) {
                                lastTick = now
                                val d = done
                                withContext(Dispatchers.Main) { item.received = d }
                            }
                        }
                        val d = done
                        withContext(Dispatchers.Main) { item.received = d; if (item.total <= 0) item.total = d }
                    }
                }
                pending?.let { uri ->
                    resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
                }
            } catch (t: Throwable) {
                runCatching { input.close() }
                pending?.let { runCatching { resolver.delete(it, null, null) } }
                target?.delete()
                throw t
            }
        }
        null
    } catch (t: Throwable) {
        t
    }

    fun cancel(item: DownloadItem) {
        item.job?.cancel()
    }

    /** Re-downloads through the page so cookies/referrer apply; Gecko hands it back as a new download. */
    fun retry(item: DownloadItem, load: (String) -> Unit) {
        remove(item)
        load(item.url)
    }

    fun open(item: DownloadItem) {
        val uri = contentUri(item) ?: return gone(item)
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, item.mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            message("No app can open this file")
        } catch (_: SecurityException) {
            gone(item)
        }
    }

    fun share(item: DownloadItem) {
        val uri = contentUri(item) ?: return gone(item)
        val send = Intent(Intent.ACTION_SEND).setType(item.mime).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Removes the entry from the list, leaving the file in place. */
    fun remove(item: DownloadItem) {
        item.job?.cancel()
        items.remove(item)
        save()
    }

    /** Deletes the file and the entry. */
    fun delete(item: DownloadItem) {
        item.job?.cancel()
        val loc = item.location
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    when {
                        loc == null -> true
                        loc.startsWith("content://") -> context.contentResolver.delete(Uri.parse(loc), null, null) > 0
                        else -> File(loc).delete()
                    }
                }.getOrDefault(false)
            }
            items.remove(item)
            save()
            message(if (ok) "Deleted ${item.name}" else "Removed from list (couldn't delete the file)")
        }
    }

    fun clearFinished() {
        items.removeAll { it.status != DownloadStatus.RUNNING }
        save()
    }

    /** Drops finished entries whose file was deleted or moved outside the app. */
    fun prune() {
        val snapshot = items.filter { it.status == DownloadStatus.DONE }
        scope.launch {
            val missing = withContext(Dispatchers.IO) { snapshot.filter { !exists(it) }.map { it.id }.toSet() }
            if (missing.isNotEmpty()) {
                items.removeAll { it.id in missing }
                save()
            }
        }
    }

    fun openFolder() {
        try {
            context.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            message("No file manager found")
        }
    }

    private fun gone(item: DownloadItem) {
        message("${item.name} was moved or deleted")
        items.remove(item)
        save()
    }

    private fun contentUri(item: DownloadItem): Uri? {
        val loc = item.location ?: return null
        if (loc.startsWith("content://")) return Uri.parse(loc)
        val f = File(loc)
        if (!f.exists()) return null
        return FileProvider.getUriForFile(context, "${context.packageName}.files", f)
    }

    private fun exists(item: DownloadItem): Boolean {
        val loc = item.location ?: return false
        if (!loc.startsWith("content://")) return File(loc).exists()
        return runCatching {
            context.contentResolver.query(Uri.parse(loc), arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.count > 0 } ?: false
        }.getOrDefault(true) // Unknown (e.g. lost ownership after reinstall): keep it.
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun uniqueFile(dir: File, name: String): File {
        var f = File(dir, name)
        if (!f.exists()) return f
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "").let { if (it.isEmpty() || it == name) "" else ".$it" }
        var i = 1
        while (f.exists()) f = File(dir, "$base ($i)$ext").also { i++ }
        return f
    }
}
