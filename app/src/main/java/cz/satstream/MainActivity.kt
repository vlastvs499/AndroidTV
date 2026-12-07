package cz.satstream

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    companion object {
        private const val PREFS_NAME = "satstream_prefs"
        private const val KEY_IP = "sat_ip"
        private const val KEY_BOUQUET = "last_bouquet"
        private const val KEY_CHANNEL = "last_channel"
        private const val KEY_ZAP = "use_zap"
        private const val KEY_HW_DEC = "use_hw_decoder"
        private const val DEFAULT_IP = "192.168.1.130"
    }

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val uiHandler = Handler(Looper.getMainLooper())
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

    private var playJob: Job? = null
    private var channelEpgJob: Job? = null

    private lateinit var libVLC: LibVLC
    private lateinit var mediaPlayer: MediaPlayer
    private lateinit var videoLayout: VLCVideoLayout

    private lateinit var channelPanel: LinearLayout
    private lateinit var bouquetTitle: TextView
    private lateinit var recyclerView: RecyclerView
    private lateinit var adapter: ChannelAdapter

    private lateinit var osdPanel: LinearLayout
    private lateinit var osdChannelName: TextView
    private lateinit var osdNowTitle: TextView
    private lateinit var osdNowTime: TextView
    private lateinit var osdProgress: ProgressBar
    private lateinit var osdNextList: TextView

    private lateinit var statusText: TextView

    private var satIp: String = DEFAULT_IP
    private var useZap: Boolean = true
    private var useHwDecoder: Boolean = false
    private var bouquets: List<Bouquet> = emptyList()
    private var currentBouquetIndex: Int = 0
    private var currentChannelIndex: Int = 0
    private var epgMap: MutableMap<String, ChannelEpg> = mutableMapOf()
    private var lastBackPressTime: Long = 0L

    private val hideOsdRunnable = Runnable {
        osdPanel.visibility = View.GONE
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        satIp = prefs.getString(KEY_IP, DEFAULT_IP) ?: DEFAULT_IP
        useZap = prefs.getBoolean(KEY_ZAP, true)
        useHwDecoder = prefs.getBoolean(KEY_HW_DEC, false)

        buildUi()
        initVlc()
        loadData()
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        // Fullscreen VLC video surface
        videoLayout = VLCVideoLayout(this)
        root.addView(
            videoLayout,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Center status text (loading / errors)
        statusText = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 20f
            setBackgroundColor(0xAA000000.toInt())
            setPadding(dp(24), dp(14), dp(24), dp(14))
            visibility = View.GONE
        }
        root.addView(
            statusText,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )

        // Left Channel List overlay
        channelPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xE610141A.toInt())
            setPadding(dp(16), dp(16), dp(16), dp(16))
            visibility = View.GONE
        }

        bouquetTitle = TextView(this).apply {
            setTextColor(0xFF64B5F6.toInt())
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(8), dp(4), dp(8), dp(10))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        channelPanel.addView(bouquetTitle)

        adapter = ChannelAdapter { index ->
            currentChannelIndex = index
            playCurrentChannel()
            channelPanel.visibility = View.GONE
        }

        recyclerView = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = this@MainActivity.adapter
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
        channelPanel.addView(
            recyclerView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        val hintText = TextView(this).apply {
            text = "◄ ► Buket   |   OK Přehrát   |   MENU Nastavení"
            setTextColor(0xFF90A4AE.toInt())
            textSize = 12f
            setPadding(dp(8), dp(8), dp(8), 0)
        }
        channelPanel.addView(hintText)

        root.addView(
            channelPanel,
            FrameLayout.LayoutParams(
                dp(420),
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.START
            )
        )

        // Bottom OSD Info Bar
        osdPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(0xE60D1117.toInt())
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), 0xFF263238.toInt())
            }
            setPadding(dp(22), dp(16), dp(22), dp(16))
            visibility = View.GONE
        }

        osdChannelName = TextView(this).apply {
            setTextColor(0xFF64B5F6.toInt())
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        osdPanel.addView(osdChannelName)

        val nowRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }
        osdNowTitle = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 19f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        osdNowTime = TextView(this).apply {
            setTextColor(0xFFB0BEC5.toInt())
            textSize = 16f
            setPadding(dp(16), 0, 0, 0)
        }
        nowRow.addView(osdNowTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        nowRow.addView(osdNowTime)
        osdPanel.addView(nowRow)

        osdProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
        }
        osdPanel.addView(
            osdProgress,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(6))
        )

        osdNextList = TextView(this).apply {
            setTextColor(0xFFB0BEC5.toInt())
            textSize = 15f
            setPadding(0, dp(8), 0, 0)
            setLineSpacing(dp(3).toFloat(), 1f)
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
        }
        osdPanel.addView(osdNextList)

        val osdParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        ).apply {
            setMargins(dp(40), 0, dp(40), dp(24))
        }
        root.addView(osdPanel, osdParams)

        setContentView(root)
    }

    private fun initVlc() {
        val args = arrayListOf(
            "--network-caching=1500",
            "--live-caching=1500",
            "--avcodec-threads=4",
            "--deinterlace=1",
            "--deinterlace-mode=linear",
            "--drop-late-frames",
            "--skip-frames"
        )
        if (!useHwDecoder) {
            args.add("--avcodec-hw=none")
        }
        libVLC = LibVLC(this, args)
        mediaPlayer = MediaPlayer(libVLC)
        mediaPlayer.attachViews(videoLayout, null, false, false)
    }

    private fun reinitVlc() {
        mediaPlayer.stop()
        mediaPlayer.detachViews()
        mediaPlayer.release()
        libVLC.release()
        initVlc()
    }

    private fun showStatus(msg: String?) {
        if (msg.isNullOrEmpty()) {
            statusText.visibility = View.GONE
        } else {
            statusText.text = msg
            statusText.visibility = View.VISIBLE
        }
    }

    private fun loadData() {
        showStatus("Připojuji k $satIp ...")
        scope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    EnigmaApi.fetchBouquets(satIp)
                }
                if (loaded.isEmpty()) {
                    showStatus("Nenalezeny žádné kanály na $satIp (MENU = nastavení)")
                    return@launch
                }
                bouquets = loaded

                val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                currentBouquetIndex = prefs.getInt(KEY_BOUQUET, 0).coerceIn(0, bouquets.lastIndex)
                val chList = bouquets[currentBouquetIndex].channels
                currentChannelIndex = prefs.getInt(KEY_CHANNEL, 0).coerceIn(0, chList.lastIndex)

                showStatus(null)
                refreshBouquetUi()
                playCurrentChannel()
                refreshEpg()
            } catch (e: Exception) {
                showStatus("Chyba připojení k $satIp: ${e.message}\n(Stiskněte MENU pro nastavení)")
            }
        }
    }

    private fun refreshEpg() {
        val bouquet = bouquets.getOrNull(currentBouquetIndex) ?: return
        scope.launch {
            try {
                val loadedEpg = withContext(Dispatchers.IO) {
                    EnigmaApi.fetchEpg(satIp, bouquet.sref)
                }
                // Keep richer per-channel EPG if already loaded for current channel
                val currentSref = bouquet.channels.getOrNull(currentChannelIndex)?.sref
                val existingCurrent = if (currentSref != null) epgMap[currentSref] else null

                epgMap = loadedEpg.toMutableMap()
                if (currentSref != null && existingCurrent != null && existingCurrent.nextList.size > 1) {
                    epgMap[currentSref] = existingCurrent
                }

                adapter.updateData(bouquet.channels, epgMap, currentChannelIndex)
                updateOsdText()
            } catch (_: Exception) {
                // Non-fatal
            }
        }
    }

    private fun refreshCurrentChannelEpg(channelRef: String) {
        channelEpgJob?.cancel()
        channelEpgJob = scope.launch {
            try {
                val detailEpg = withContext(Dispatchers.IO) {
                    EnigmaApi.fetchChannelEpg(satIp, channelRef, maxNext = 3)
                }
                if (detailEpg.now != null || detailEpg.nextList.isNotEmpty()) {
                    epgMap[channelRef] = detailEpg
                    val bouquet = bouquets.getOrNull(currentBouquetIndex)
                    if (bouquet != null) {
                        adapter.updateData(bouquet.channels, epgMap, currentChannelIndex)
                    }
                    updateOsdText()
                }
            } catch (_: Exception) {
                // Non-fatal
            }
        }
    }

    private fun refreshBouquetUi() {
        val bouquet = bouquets.getOrNull(currentBouquetIndex) ?: return
        bouquetTitle.text = "◄ ${bouquet.name} (${bouquet.channels.size}) ►"
        adapter.updateData(bouquet.channels, epgMap, currentChannelIndex)
    }

    private fun playCurrentChannel() {
        val bouquet = bouquets.getOrNull(currentBouquetIndex) ?: return
        val channel = bouquet.channels.getOrNull(currentChannelIndex) ?: return

        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putInt(KEY_BOUQUET, currentBouquetIndex)
            .putInt(KEY_CHANNEL, currentChannelIndex)
            .apply()

        adapter.updateData(bouquet.channels, epgMap, currentChannelIndex)
        showOsd()
        refreshCurrentChannelEpg(channel.sref)

        playJob?.cancel()
        mediaPlayer.stop()

        playJob = scope.launch {
            if (useZap) {
                showStatus("Přepínám na ${channel.name}...")
                try {
                    withContext(Dispatchers.IO) {
                        EnigmaApi.zap(satIp, channel.sref)
                    }
                    delay(500L)
                } catch (_: Exception) {
                    // Proceed to stream attempt even if zap fails
                }
                showStatus(null)
            }

            val url = EnigmaApi.streamUrl(satIp, channel.sref)
            val media = Media(libVLC, Uri.parse(url))
            media.setHWDecoderEnabled(useHwDecoder, false)
            if (!useHwDecoder) {
                media.addOption(":avcodec-hw=none")
            }
            media.addOption(":network-caching=1500")
            media.addOption(":live-caching=1500")
            media.addOption(":clock-jitter=0")
            mediaPlayer.media = media
            media.release()
            mediaPlayer.play()
        }
    }

    private fun switchChannel(delta: Int) {
        val bouquet = bouquets.getOrNull(currentBouquetIndex) ?: return
        if (bouquet.channels.isEmpty()) return
        currentChannelIndex = (currentChannelIndex + delta + bouquet.channels.size) % bouquet.channels.size
        playCurrentChannel()
    }

    private fun switchBouquet(delta: Int) {
        if (bouquets.isEmpty()) return
        currentBouquetIndex = (currentBouquetIndex + delta + bouquets.size) % bouquets.size
        currentChannelIndex = 0
        epgMap = mutableMapOf()
        refreshBouquetUi()
        focusChannelInList(0)
        refreshEpg()
    }

    private fun openChannelList() {
        if (bouquets.isEmpty()) {
            loadData()
            return
        }
        osdPanel.visibility = View.GONE
        channelPanel.visibility = View.VISIBLE
        refreshBouquetUi()
        focusChannelInList(currentChannelIndex)
        refreshEpg()
    }

    private fun focusChannelInList(index: Int) {
        recyclerView.scrollToPosition(index)
        recyclerView.post {
            recyclerView.findViewHolderForAdapterPosition(index)?.itemView?.requestFocus()
        }
    }

    private fun updateOsdText() {
        val bouquet = bouquets.getOrNull(currentBouquetIndex) ?: return
        val channel = bouquet.channels.getOrNull(currentChannelIndex) ?: return
        val epg = epgMap[channel.sref]

        osdChannelName.text = "${currentChannelIndex + 1}. ${channel.name}"

        val now = epg?.now
        if (now != null) {
            osdNowTitle.text = now.title
            val startStr = timeFmt.format(Date(now.beginSec * 1000L))
            val endStr = timeFmt.format(Date(now.endSec * 1000L))
            osdNowTime.text = "$startStr – $endStr"
            osdProgress.progress = now.progress
            osdProgress.visibility = View.VISIBLE
        } else {
            osdNowTitle.text = "EPG není k dispozici"
            osdNowTime.text = ""
            osdProgress.visibility = View.INVISIBLE
        }

        val nextItems = epg?.nextList.orEmpty()
        if (nextItems.isNotEmpty()) {
            val sb = StringBuilder()
            nextItems.take(3).forEachIndexed { idx, ev ->
                if (idx > 0) sb.append("\n")
                val startStr = timeFmt.format(Date(ev.beginSec * 1000L))
                sb.append("$startStr  ${ev.title}")
            }
            osdNextList.text = sb.toString()
            osdNextList.visibility = View.VISIBLE
        } else {
            osdNextList.visibility = View.GONE
        }
    }

    private fun showOsd() {
        updateOsdText()
        osdPanel.visibility = View.VISIBLE
        uiHandler.removeCallbacks(hideOsdRunnable)
        uiHandler.postDelayed(hideOsdRunnable, 6500L)
    }

    private fun showSettingsDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }

        val ipLabel = TextView(this).apply {
            text = "IP adresa satelitu:"
            textSize = 15f
        }
        val ipInput = EditText(this).apply {
            setText(satIp)
            setSelection(text.length)
            setSingleLine(true)
        }

        val zapCheck = CheckBox(this).apply {
            text = "Přepínat kanál na satelitu (Zap před streamem)"
            isChecked = useZap
            setPadding(0, dp(10), 0, dp(6))
        }

        val hwCheck = CheckBox(this).apply {
            text = "Hardwarový dekodér videa (vypni při zamrzání obrazu)"
            isChecked = useHwDecoder
            setPadding(0, dp(6), 0, dp(6))
        }

        container.addView(ipLabel)
        container.addView(ipInput)
        container.addView(zapCheck)
        container.addView(hwCheck)

        AlertDialog.Builder(this)
            .setTitle("Nastavení SatStream TV")
            .setView(container)
            .setPositiveButton("Uložit") { _, _ ->
                val newIp = ipInput.text.toString().trim()
                val newZap = zapCheck.isChecked
                val newHw = hwCheck.isChecked

                val ipChanged = newIp.isNotEmpty() && newIp != satIp
                val hwChanged = newHw != useHwDecoder

                if (newIp.isNotEmpty()) satIp = newIp
                useZap = newZap
                useHwDecoder = newHw

                getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                    .putString(KEY_IP, satIp)
                    .putBoolean(KEY_ZAP, useZap)
                    .putBoolean(KEY_HW_DEC, useHwDecoder)
                    .apply()

                channelPanel.visibility = View.GONE
                if (hwChanged) {
                    reinitVlc()
                }
                if (ipChanged) {
                    loadData()
                } else {
                    playCurrentChannel()
                }
            }
            .setNegativeButton("Zrušit", null)
            .show()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            showSettingsDialog()
            return true
        }

        if (channelPanel.visibility == View.VISIBLE) {
            return when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    switchBouquet(-1)
                    true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    switchBouquet(1)
                    true
                }
                KeyEvent.KEYCODE_BACK -> {
                    channelPanel.visibility = View.GONE
                    true
                }
                else -> super.onKeyDown(keyCode, event)
            }
        }

        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_LEFT -> {
                openChannelList()
                true
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> {
                switchChannel(1)
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                switchChannel(-1)
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_INFO -> {
                if (osdPanel.visibility == View.VISIBLE) {
                    osdPanel.visibility = View.GONE
                } else {
                    val chRef = bouquets.getOrNull(currentBouquetIndex)
                        ?.channels?.getOrNull(currentChannelIndex)?.sref
                    if (chRef != null) refreshCurrentChannelEpg(chRef)
                    showOsd()
                }
                true
            }
            KeyEvent.KEYCODE_BACK -> {
                if (osdPanel.visibility == View.VISIBLE) {
                    osdPanel.visibility = View.GONE
                    true
                } else {
                    val now = System.currentTimeMillis()
                    if (now - lastBackPressTime < 2000L) {
                        finish()
                    } else {
                        lastBackPressTime = now
                        Toast.makeText(this, "Stiskněte znovu Zpět pro ukončení", Toast.LENGTH_SHORT).show()
                    }
                    true
                }
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onStop() {
        super.onStop()
        playJob?.cancel()
        mediaPlayer.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        uiHandler.removeCallbacks(hideOsdRunnable)
        scope.cancel()
        mediaPlayer.detachViews()
        mediaPlayer.release()
        libVLC.release()
    }

    private inner class ChannelAdapter(
        private val onSelect: (Int) -> Unit
    ) : RecyclerView.Adapter<ChannelAdapter.VH>() {

        private var items: List<Channel> = emptyList()
        private var epg: Map<String, ChannelEpg> = emptyMap()
        private var playingIndex: Int = -1

        fun updateData(newItems: List<Channel>, newEpg: Map<String, ChannelEpg>, activeIndex: Int) {
            items = newItems
            epg = newEpg
            playingIndex = activeIndex
            notifyDataSetChanged()
        }

        inner class VH(
            val container: LinearLayout,
            val title: TextView,
            val epgText: TextView,
            val bar: ProgressBar
        ) : RecyclerView.ViewHolder(container)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val focusedBg = GradientDrawable().apply {
                setColor(0xFF1E88E5.toInt())
                cornerRadius = dp(8).toFloat()
            }
            val normalBg = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                cornerRadius = dp(8).toFloat()
            }
            val selector = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), focusedBg)
                addState(intArrayOf(), normalBg)
            }

            val box = LinearLayout(parent.context).apply {
                orientation = LinearLayout.VERTICAL
                background = selector
                isFocusable = true
                isFocusableInTouchMode = true
                setPadding(dp(12), dp(8), dp(12), dp(8))
                layoutParams = RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT,
                    RecyclerView.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(4)
                }
            }

            val title = TextView(parent.context).apply {
                setTextColor(Color.WHITE)
                textSize = 17f
                setTypeface(null, Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val epgText = TextView(parent.context).apply {
                setTextColor(0xFFCFD8DC.toInt())
                textSize = 13f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val bar = ProgressBar(parent.context, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
            }

            box.addView(title)
            box.addView(epgText)
            box.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(4)).apply {
                topMargin = dp(3)
            })

            return VH(box, title, epgText, bar)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val ch = items[position]
            val prefix = if (position == playingIndex) "▶ " else ""
            holder.title.text = "$prefix${position + 1}. ${ch.name}"

            val nowEv = epg[ch.sref]?.now
            if (nowEv != null) {
                holder.epgText.text = nowEv.title
                holder.bar.progress = nowEv.progress
                holder.bar.visibility = View.VISIBLE
            } else {
                holder.epgText.text = ""
                holder.bar.visibility = View.GONE
            }

            holder.container.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onSelect(pos)
                }
            }
        }

        override fun getItemCount(): Int = items.size
    }
}
