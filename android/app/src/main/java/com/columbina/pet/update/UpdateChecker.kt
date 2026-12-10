package com.columbina.pet.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val tagName: String,
    val version: String,
    val body: String,
    val htmlUrl: String,
    val apkDownloadUrl: String
)

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val info: ReleaseInfo) : UpdateCheckResult
    data class UpToDate(val currentVersion: String) : UpdateCheckResult
    data class Failed(val message: String) : UpdateCheckResult
}

object UpdateChecker {
    const val APP_VERSION = "2.0.0"
    const val RELEASES_API_URL =
        "https://api.github.com/repos/pqnlyx/columbina-desktop-pet/releases/latest"
    const val RELEASES_PAGE_URL =
        "https://github.com/pqnlyx/columbina-desktop-pet/releases"

    fun parseSemver(versionStr: String): Triple<Int, Int, intOrZero> {
        val cleaned = versionStr.trim().removePrefix("v").removePrefix("V")
        val core = cleaned.substringBefore("-").substringBefore("+")
        val parts = Regex("\\d+").findAll(core).mapNotNull { it.value.toIntOrNull() }.toList()
        return Triple(
            parts.getOrElse(0) { 0 },
            parts.getOrElse(1) { 0 },
            parts.getOrElse(2) { 0 }
        )
    }

    fun isNewerVersion(current: String, remote: String): Boolean {
        val c = parseSemver(current)
        val r = parseSemver(remote)
        if (r.first != c.first) return r.first > c.first
        if (r.second != c.second) return r.second > c.second
        return r.third > c.third
    }

    suspend fun checkLatestRelease(timeoutMs: Int = 6000): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            runCatching {
                val conn = (URL(RELEASES_API_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = timeoutMs
                    readTimeout = timeoutMs
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "ColumbinaDesktopPet-Android/$APP_VERSION")
                }
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        return@runCatching UpdateCheckResult.Failed("检查更新失败（HTTP $code），请稍后重试")
                    }
                    val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val json = JSONObject(raw)
                    val tag = json.optString("tag_name", "").trim()
                    val remoteVersion = tag.removePrefix("v").removePrefix("V").ifEmpty { APP_VERSION }
                    val body = json.optString("body", "").trim().ifEmpty { "暂无更新说明。" }
                    val htmlUrl = json.optString("html_url", RELEASES_PAGE_URL).trim()

                    var apkUrl = htmlUrl
                    val assets = json.optJSONArray("assets")
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val item = assets.optJSONObject(i) ?: continue
                            val name = item.optString("name", "").lowercase()
                            val dl = item.optString("browser_download_url", "").trim()
                            if (dl.isNotEmpty() && name.endsWith(".apk") && "release" in name) {
                                apkUrl = dl
                                break
                            }
                        }
                    }

                    val info = ReleaseInfo(
                        tagName = tag.ifEmpty { "v$remoteVersion" },
                        version = remoteVersion,
                        body = body,
                        htmlUrl = htmlUrl,
                        apkDownloadUrl = apkUrl
                    )
                    if (isNewerVersion(APP_VERSION, remoteVersion)) {
                        UpdateCheckResult.UpdateAvailable(info)
                    } else {
                        UpdateCheckResult.UpToDate(APP_VERSION)
                    }
                } finally {
                    conn.disconnect()
                }
            }.getOrElse {
                UpdateCheckResult.Failed("网络请求超时或不可用，请稍后重试")
            }
        }
}

private typealias intOrZero = Int
