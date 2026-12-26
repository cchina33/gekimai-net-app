package com.miahina.ongekimai

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

class UpdateManager(private val activity: AppCompatActivity) {

    // GitHub Pages上のJSONファイルURL
    private val updateUrl = "https://cchina33.github.io/gekimai-net-app/update.json"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    data class UpdateInfo(
        val version_code: Int = 0,
        val version_name: String = "",
        val download_url: String = "",
        val changelog: List<String>? = null
    )

    fun cancel() {
        scope.cancel()
    }

    fun checkForUpdates(manualCheck: Boolean = false) {
        scope.launch {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(updateUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 5000
                    readTimeout = 5000
                }
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    throw IllegalStateException("HTTP ${connection.responseCode}")
                }
                val json = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val info = Gson().fromJson(json, UpdateInfo::class.java) ?: return@launch

                withContext(Dispatchers.Main) {
                    if (activity.isFinishing || activity.isDestroyed) return@withContext

                    val currentVersionCode = try {
                        activity.packageManager.getPackageInfo(activity.packageName, 0).let {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                                it.longVersionCode.toInt()
                            } else {
                                @Suppress("DEPRECATION")
                                it.versionCode
                            }
                        }
                    } catch (_: Exception) {
                        0
                    }

                    if (info.version_code > currentVersionCode) {
                        showUpdateDialog(info)
                    } else if (manualCheck) {
                        Toast.makeText(activity, R.string.update_latest_toast, Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                Log.e("UpdateManager", "Failed to check for updates", e)
                if (manualCheck) {
                    withContext(Dispatchers.Main) {
                        if (!activity.isFinishing && !activity.isDestroyed) {
                            Toast.makeText(activity, R.string.update_toast_error, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            } finally {
                connection?.disconnect()
            }
        }
    }

    private fun showUpdateDialog(info: UpdateInfo) {
        if (activity.isFinishing || activity.isDestroyed) return
        val entries = info.changelog.orEmpty().filter { it.isNotBlank() }
        val changelogText = if (entries.isEmpty()) {
            "・改善と不具合修正"
        } else {
            entries.joinToString("\n") { "・$it" }
        }
        AlertDialog.Builder(activity)
            .setTitle(R.string.update_dialog_title)
            .setMessage(activity.getString(R.string.update_dialog_message, info.version_name, changelogText))
            .setPositiveButton(R.string.update_btn_download) { _, _ ->
                if (!info.download_url.startsWith("https://")) {
                    Toast.makeText(activity, R.string.update_toast_error, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                try {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(info.download_url))
                    activity.startActivity(intent)
                } catch (e: ActivityNotFoundException) {
                    Log.e("UpdateManager", "No browser found to open update URL", e)
                    Toast.makeText(activity, R.string.update_toast_error, Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(R.string.update_btn_later, null)
            .show()
    }
}
