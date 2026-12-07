package cz.satstream

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class Channel(
    val name: String,
    val sref: String
)

data class Bouquet(
    val name: String,
    val sref: String,
    val channels: List<Channel>
)

data class EpgEvent(
    val title: String,
    val beginSec: Long,
    val durationSec: Long,
    val nowSec: Long
) {
    val endSec: Long get() = beginSec + durationSec
    val progress: Int
        get() = if (durationSec > 0) {
            (((nowSec - beginSec) * 100L) / durationSec).toInt().coerceIn(0, 100)
        } else 0
}

data class ChannelEpg(
    val now: EpgEvent? = null,
    val nextList: List<EpgEvent> = emptyList()
)

object EnigmaApi {

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5000
            readTimeout = 7000
        }
        try {
            if (conn.responseCode != 200) {
                throw RuntimeException("HTTP ${conn.responseCode}")
            }
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    fun zap(ip: String, channelRef: String) {
        val encodedRef = URLEncoder.encode(channelRef, "UTF-8")
        httpGet("http://$ip/api/zap?sRef=$encodedRef")
    }

    fun fetchBouquets(ip: String): List<Bouquet> {
        val body = httpGet("http://$ip/api/getallservices")
        val root = JSONObject(body)
        val services = root.optJSONArray("services") ?: return emptyList()
        val result = mutableListOf<Bouquet>()

        for (i in 0 until services.length()) {
            val bObj = services.getJSONObject(i)
            val bName = bObj.optString("servicename", "Buket ${i + 1}")
            val bRef = bObj.optString("servicereference", "")
            val sub = bObj.optJSONArray("subservices") ?: continue

            val channels = mutableListOf<Channel>()
            for (j in 0 until sub.length()) {
                val cObj = sub.getJSONObject(j)
                val cName = cObj.optString("servicename", "").trim()
                val cRef = cObj.optString("servicereference", "").trim()
                // Filter out Enigma2 markers and invalid entries
                if (cName.isNotEmpty() && cRef.isNotEmpty() &&
                    !cRef.startsWith("1:64:") && !cRef.startsWith("1:320:")
                ) {
                    channels.add(Channel(cName, cRef))
                }
            }
            if (channels.isNotEmpty()) {
                result.add(Bouquet(bName, bRef, channels))
            }
        }
        return result
    }

    fun fetchEpg(ip: String, bouquetRef: String): Map<String, ChannelEpg> {
        val encodedRef = URLEncoder.encode(bouquetRef, "UTF-8")
        val body = httpGet("http://$ip/api/epgnownext?bRef=$encodedRef")
        val root = JSONObject(body)
        val events = root.optJSONArray("events") ?: return emptyMap()

        val grouped = mutableMapOf<String, MutableList<EpgEvent>>()
        val fallbackNow = System.currentTimeMillis() / 1000L

        for (i in 0 until events.length()) {
            val eObj = events.getJSONObject(i)
            val sref = eObj.optString("sref", "").trim()
            val title = eObj.optString("title", "").trim()
            if (sref.isEmpty() || title.isEmpty()) continue

            val ev = EpgEvent(
                title = title,
                beginSec = eObj.optLong("begin_timestamp", 0L),
                durationSec = eObj.optLong("duration_sec", 0L),
                nowSec = eObj.optLong("now_timestamp", fallbackNow)
            )
            grouped.getOrPut(sref) { mutableListOf() }.add(ev)
        }

        val map = mutableMapOf<String, ChannelEpg>()
        for ((sref, list) in grouped) {
            val nowEv = list.getOrNull(0)
            val nextList = list.drop(1).take(3)
            map[sref] = ChannelEpg(now = nowEv, nextList = nextList)
        }
        return map
    }

    fun fetchChannelEpg(ip: String, channelRef: String, maxNext: Int = 3): ChannelEpg {
        val encodedRef = URLEncoder.encode(channelRef, "UTF-8")
        val body = httpGet("http://$ip/api/epgservice?sRef=$encodedRef")
        val root = JSONObject(body)
        val events = root.optJSONArray("events") ?: return ChannelEpg()

        val fallbackNow = System.currentTimeMillis() / 1000L
        val upcoming = mutableListOf<EpgEvent>()

        for (i in 0 until events.length()) {
            val eObj = events.getJSONObject(i)
            val title = eObj.optString("title", "").trim()
            if (title.isEmpty()) continue

            val beginSec = eObj.optLong("begin_timestamp", 0L)
            val durationSec = eObj.optLong("duration_sec", 0L)
            val nowSec = eObj.optLong("now_timestamp", fallbackNow)

            if (beginSec + durationSec > nowSec) {
                upcoming.add(
                    EpgEvent(
                        title = title,
                        beginSec = beginSec,
                        durationSec = durationSec,
                        nowSec = nowSec
                    )
                )
            }
        }

        upcoming.sortBy { it.beginSec }
        val nowEv = upcoming.firstOrNull()
        val nextEvs = if (upcoming.size > 1) upcoming.drop(1).take(maxNext) else emptyList()
        return ChannelEpg(now = nowEv, nextList = nextEvs)
    }

    fun streamUrl(ip: String, channelRef: String): String {
        return "http://$ip:8001/$channelRef"
    }
}
