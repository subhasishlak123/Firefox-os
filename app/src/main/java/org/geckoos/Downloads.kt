package org.geckoos

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ContentValues
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.URLUtil
import android.widget.Toast
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebResponse
import java.io.File

class Downloads(private val activity: Activity) {
    private fun toast(s: String) = Toast.makeText(activity, s, Toast.LENGTH_LONG).show()

    fun offer(response: WebResponse) {
        val headers = response.headers
        val mime = headers["Content-Type"]?.substringBefore(';')?.trim()
        val name = URLUtil.guessFileName(response.uri, headers["Content-Disposition"], mime)
            .replace('/', '_')
        AlertDialog.Builder(activity).setTitle("Download file?").setMessage(name)
            .setPositiveButton("Download") { _, _ -> start(response, name, mime) }
            .setNegativeButton("Cancel") { _, _ -> response.body?.close() }
            .setOnCancelListener { response.body?.close() }
            .show()
    }

    private fun start(response: WebResponse, name: String, mime: String?) {
        if (Build.VERSION.SDK_INT < 29 && activity.checkSelfPermission(
                Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
            response.body?.close()
            toast("Allow storage, then tap the download again")
            return
        }
        try {
            if (response.uri.startsWith("http")) {
                response.body?.close()
                val request = DownloadManager.Request(Uri.parse(response.uri))
                    .setTitle(name)
                    .setMimeType(mime)
                    .addRequestHeader("User-Agent", GeckoSession.getDefaultUserAgent())
                    .setNotificationVisibility(
                        DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                activity.getSystemService(DownloadManager::class.java).enqueue(request)
                toast("Downloading $name")
            } else save(response, name, mime) // blob: and data: are unknown to DownloadManager
        } catch (e: Exception) {
            toast("Download failed: ${e.message}")
        }
    }

    private fun save(response: WebResponse, name: String, mime: String?) {
        val body = response.body ?: return toast("Nothing to download")
        val app = activity.applicationContext
        Thread {
            val ok = runCatching {
                body.use { input ->
                    if (Build.VERSION.SDK_INT >= 29) {
                        val values = ContentValues().apply {
                            put(MediaStore.Downloads.DISPLAY_NAME, name)
                            put(MediaStore.Downloads.MIME_TYPE, mime ?: "application/octet-stream")
                        }
                        val uri = app.contentResolver.insert(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
                        try {
                            app.contentResolver.openOutputStream(uri)!!.use { input.copyTo(it) }
                        } catch (e: Exception) {
                            app.contentResolver.delete(uri, null, null)
                            throw e
                        }
                    } else {
                        val dir = Environment.getExternalStoragePublicDirectory(
                            Environment.DIRECTORY_DOWNLOADS)
                        File(dir, "${System.currentTimeMillis()}-$name").outputStream()
                            .use { input.copyTo(it) }
                    }
                }
            }.isSuccess
            activity.runOnUiThread { toast(if (ok) "Saved $name to Downloads" else "Download failed") }
        }.start()
    }
}
