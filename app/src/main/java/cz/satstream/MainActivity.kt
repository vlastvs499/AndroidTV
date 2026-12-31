package cz.satstream

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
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
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    companion object {
        private const val PREFS_NAME = "satstream_prefs"
        private const val KEY_BOUQUET = "last_bouquet"
        private const val KEY_CHANNEL = "last_channel"
        private const val KEY_ZAP = "use_zap"
        private const val KEY_HW_DEC = "use_hw_decoder"
        private const val KEY_EXTENDED_EPG = "use_extended_epg"
        private const val KEY_EPG_DETAIL = "use_epg_detail"
        private const val KEY_AUTO_SWITCH_REMOTE = "auto_switch_opposite_on_remote"
        private const val KEY_TUNE_ORIGINAL_ON_BOX_SWITCH = "tune_original_on_box_switch"
        private const val KEY_AUTO_RESTART_OSCAM = "auto_restart_oscam"
        private const val STREAM_START_TIMEOUT_MS = 6000L
        private const val APP_RESTART_AFTER_OSCAM_TIMEOUT_MS = 8000L
        private const val KEY_APP_RESTARTED_ONCE = "app_restarted_once_for_stream"
        private const val KEY_RESTART_SAT_IP = "restart_sat_ip"
        private const val OSCAM_RESTART_COOLDOWN_MS = 30_000L
        private const val EPG_CACHE_TTL_MS = 20L * 60L * 60L * 1000L
        private const val SIDE_INACTIVITY_MS = 45_000L
        private const val KEY_DEFAULT_IP = "default_sat_ip"
        private const val IP_MAREK = "192.168.1.110"
        private const val IP_MARCI = "192.168.1.130"
        private const val DEFAULT_IP = IP_MARCI
        private const val KEY_STREAM_CACHE_MS = "stream_cache_ms"
        private const val DEFAULT_STREAM_CACHE_MS = 200
        private const val AUDIO_LANG_PREF = "ces,cze,cs,slk,slo,sk"
        private const val OK_LONG_PRESS_MS = 550L
        private const val OSD_DOUBLE_OK_WINDOW_MS = 3000L
        private const val OSD_DETAIL_TIMEOUT_MS = 35_000L
        private val PAREN_BLOCK_REGEX = Regex("\\(([^()]{1,60})\\)")
        private val EXACT_YEAR_REGEX = Regex("^(19\\d{2}|20\\d{2})$")
        private val YEAR_TOKEN_REGEX = Regex("(?<![0-9])(19\\d{2}|20\\d{2})(?![0-9])")
        private val YEAR_RANGE_REGEX = Regex("(?<![0-9])(?:19\\d{2}|20\\d{2})\\s*[-–—]\\s*(?:19\\d{2}|20\\d{2})(?![0-9])")
        private const val KEY_TMDB_API_KEY = "tmdb_api_key"
        private const val KEY_USE_TMDB_LOOKUP = "use_tmdb_lookup"
        private const val TMDB_KEY_EXTERNAL_FILE = "tmdb_key.txt"
        private const val TMDB_SEARCH_MULTI_URL = "https://api.themoviedb.org/3/search/multi"
        private const val TMDB_IDLE_DELAY_MS = 10L * 60L * 1000L
        private const val TMDB_MAX_SESSION_MS = 3L * 60L * 1000L
        private const val TMDB_MAX_LOOKUPS_PER_PASS = 150
        private const val EPG_YEARS_CACHE_FILE = "epg_years.json"
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val COMBINING_MARKS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
        private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")
        private val TRAILING_EPG_TAG_REGEX = Regex("\\s*(?:\\((?:\\d+(?:/\\d+)?|[RrPp]|[Hh][Dd]|[Aa][Dd]|[Ss][Tt]|[Cc][Cc]|[IiVvXx]{1,5})\\)|\\[[^\\]]{1,12}\\])\\s*$")
        private val TRAILING_BROADCAST_SUFFIX_REGEX = Regex("\\s*(?:[-–—]\\s*(?:repríza|repriza|premiéra|premiera|opakování|opakovani)|\\(\\s*(?:repríza|repriza|premiéra|premiera)\\s*\\))\\s*$", RegexOption.IGNORE_CASE)
        private val TRAILING_ROMAN_SEASON_REGEX = Regex("\\s+(?:X{1,3}(?:IX|IV|V?I{0,3})|IX|IV|V?I{1,3})\\.?\\s*$")
        private val TMDB_SKIP_EXACT = setOf(
            "zpravy", "pocasi", "udalosti", "udalosti v regionech", "udalosti komentare",
            "televizni noviny", "odpoledni televizni noviny", "poledni televizni noviny",
            "ranni televizni noviny", "sportovni noviny", "branky body vteriny",
            "hlavni zpravy", "krimi zpravy", "ranni zpravy", "poledni zpravy",
            "odpoledni zpravy", "vecerni zpravy", "teleshopping", "reklama",
            "sportka", "eurojackpot", "stastnych deset", "losovani", "vysilaci pauza",
            "studio 6", "studio ct24", "horizont ct24", "interview ct24",
            "90 ct24", "devadesatka ct24", "ekonomika ct24", "regiony ct24"
        )
        private val TMDB_SKIP_PREFIXES = listOf(
            "zpravy v ", "pocasi ", "teleshopping ", "losovani ", "primy prenos"
        )
        private const val GITHUB_LATEST_RELEASE_API = "https://api.github.com/repos/vlastvs499/AndroidTV/releases/latest"
    }

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val uiHandler = Handler(Looper.getMainLooper())
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val maxValidYear: Int = maxOf(2027, Calendar.getInstance().get(Calendar.YEAR) + 1)

    private var playJob: Job? = null
    private var streamWatchdogJob: Job? = null
    private var channelEpgJob: Job? = null
    private var bouquetEpgJob: Job? = null
    private var focusedEpgJob: Job? = null
    private var sideEpgJob: Job? = null
    private var detailScrollJob: Job? = null
    private var remoteMonitorJob: Job? = null
    private var epgYearsSaveJob: Job? = null
    private var tmdbLookupJob: Job? = null

    private data class CachedYearEntry(
        val year: String,
        val endSec: Long
    )

    private enum class TmdbStatus { FOUND, NOT_FOUND, INVALID_KEY, NETWORK_ERROR }

    private data class TmdbLookupResult(
        val status: TmdbStatus,
        val year: String? = null
    )

    private data class PendingTmdbShow(
        val cleanTitle: String,
        val cleanNorm: String,
        val events: MutableList<Pair<String, EpgEvent>>,
        var maxEndSec: Long
    )

    private val epgYearsLock = Any()
    private val vlcLock = Any()
    private val epgYearBySlot = ConcurrentHashMap<String, CachedYearEntry>()
    private val epgYearByTitle = ConcurrentHashMap<String, CachedYearEntry>()
    private val epgYearMisses = ConcurrentHashMap<String, Long>()
    @Volatile
    private var epgYearsDirty: Boolean = false
    @Volatile
    private var tmdbInvalidKeyNotified: Boolean = false

    private lateinit var libVLC: LibVLC
    private lateinit var mediaPlayer: MediaPlayer
    private lateinit var videoLayout: VLCVideoLayout

    // Left Channel List + optional right compact EPG popup
    private lateinit var sideOverlayContainer: LinearLayout
    private lateinit var channelPanel: LinearLayout
    private lateinit var sideSatBadge: TextView
    private lateinit var bouquetTitle: TextView
    private lateinit var recyclerView: RecyclerView
    private lateinit var adapter: ChannelAdapter
    private lateinit var sideRightColumn: LinearLayout
    private lateinit var sideEpgPanel: LinearLayout
    private lateinit var sideEpgTitle: TextView
    private lateinit var sideEpgScroll: ScrollView
    private lateinit var sideEpgListContainer: LinearLayout
    private lateinit var sideDetailPanel: LinearLayout
    private lateinit var sideDetailTitle: TextView
    private lateinit var sideDetailText: TextView
    private lateinit var sideDetailScroll: ScrollView
    private var focusedSideIndex: Int = 0
    private var sideInEpgPane: Boolean = false
    private var sideInBouquetHeader: Boolean = false
    private var sideEpgEvents: List<EpgEvent> = emptyList()
    private var sideEpgSelectedIndex: Int = 0

    // Fullscreen Two-Column EPG Overlay (Long-press OK or Yellow button)
    private lateinit var epgOverlay: LinearLayout
    private lateinit var epgOverlayTitle: TextView
    private lateinit var epgChannelRecycler: RecyclerView
    private lateinit var epgChannelAdapter: EpgChannelAdapter
    private lateinit var epgDetailChannelTitle: TextView
    private lateinit var epgDetailListContainer: LinearLayout
    private var focusedEpgIndex: Int = 0

    // Bottom OSD Info Bar
    private lateinit var osdPanel: LinearLayout
    private lateinit var osdDetailPanel: LinearLayout
    private lateinit var osdDetailChannel: TextView
    private lateinit var osdDetailTitle: TextView
    private lateinit var osdDetailScroll: ScrollView
    private lateinit var osdDetailText: TextView
    private lateinit var osdDetailHint: TextView
    private var osdDetailScrollJob: Job? = null
    private var osdDetailAutoScrollPaused: Boolean = false
    private var osdShownAtMs: Long = 0L
    private lateinit var osdChannelName: TextView
    private lateinit var osdSatInfo: TextView
    private lateinit var osdNowTitle: TextView
    private lateinit var osdNowTime: TextView
    private lateinit var osdCurrentTime: TextView
    private lateinit var osdYearText: TextView
    private lateinit var osdProgress: ProgressBar
    private lateinit var osdNextList: TextView

    // Top-right channel number input overlay
    private lateinit var numberInputText: TextView
    private val numberBuffer = StringBuilder()

    // Prominent top warning banner when receiver is switched manually
    private lateinit var remoteWarningText: TextView

    private lateinit var statusText: TextView

    // Always start on 192.168.1.110 (Marek)
    private var satIp: String = DEFAULT_IP
    private var useZap: Boolean = true
    private var useHwDecoder: Boolean = false
    private var streamCacheMs: Int = DEFAULT_STREAM_CACHE_MS
    private var useExtendedEpg: Boolean = true
    private var useEpgDetail: Boolean = true
    private var useAutoSwitchOnRemote: Boolean = true
    private var useTuneOriginalOnBoxSwitch: Boolean = false
    private var useAutoRestartOscam: Boolean = true
    private var useTmdbLookup: Boolean = true
    private var tmdbApiKey: String = ""

    @Volatile
    private var streamVideoStarted: Boolean = false
    private var lastOscamRestartTimeMs: Long = 0L
    private var lastOscamRestartIp: String = ""
    @Volatile
    private var appRestartedOnce: Boolean = false
    private var bouquets: List<Bouquet> = emptyList()
    private var currentBouquetIndex: Int = 0
    private var currentChannelIndex: Int = 0
    private var epgMap: MutableMap<String, ChannelEpg> = mutableMapOf()
    private var lastBackPressTime: Long = 0L

    // Tracking for remote switch detection
    private var currentPlayingSref: String? = null
    private var lastLocalTuneTimeMs: Long = 0L
    private var lastWarnedRemoteSref: String? = null
    private var lastAutoSatelliteSwitchTimeMs: Long = 0L

    // Long-press OK detection for opening fullscreen EPG
    private var okDownInPlayback: Boolean = false
    private var okLongPressTriggered: Boolean = false
    private val okLongPressRunnable = Runnable {
        if (okDownInPlayback) {
            okLongPressTriggered = true
            openEpgOverview()
        }
    }

    // Software auto-repeat for smooth continuous scrolling in side channel list
    private var sideScrollDelta: Int = 0
    private val sideScrollRepeatRunnable = object : Runnable {
        override fun run() {
            if (sideScrollDelta != 0 && sideOverlayContainer.visibility == View.VISIBLE) {
                moveSideSelection(sideScrollDelta)
                uiHandler.postDelayed(this, 110L)
            }
        }
    }

    private val hideOsdRunnable = Runnable {
        hideOsd()
    }

    private val channelSwitchDebounceRunnable = Runnable {
        playCurrentChannel()
    }

    private var pendingSideEpgIndex: Int = -1
    private val sideEpgUpdateDebounceRunnable = Runnable {
        if (sideOverlayContainer.visibility == View.VISIBLE && useExtendedEpg && pendingSideEpgIndex >= 0) {
            updateSideEpgBox(pendingSideEpgIndex)
        }
    }

    private fun scheduleSideEpgBoxUpdate(index: Int, delayMs: Long = 100L) {
        pendingSideEpgIndex = index
        uiHandler.removeCallbacks(sideEpgUpdateDebounceRunnable)
        uiHandler.postDelayed(sideEpgUpdateDebounceRunnable, delayMs)
    }

    private val sideInactivityRunnable = Runnable {
        closeSideOverlay()
    }

    private fun resetSideInactivityTimer() {
        uiHandler.removeCallbacks(sideInactivityRunnable)
        if (sideOverlayContainer.visibility == View.VISIBLE) {
            uiHandler.postDelayed(sideInactivityRunnable, SIDE_INACTIVITY_MS)
        }
    }

    private fun cancelSideInactivityTimer() {
        uiHandler.removeCallbacks(sideInactivityRunnable)
    }

    private fun updateBouquetTitleFocusUi() {
        if (!::bouquetTitle.isInitialized) return
        if (sideInBouquetHeader) {
            bouquetTitle.setTextColor(Color.WHITE)
            bouquetTitle.background = GradientDrawable().apply {
                setColor(0xFF1E88E5.toInt())
                cornerRadius = dp(8).toFloat()
            }
        } else {
            bouquetTitle.setTextColor(0xFF64B5F6.toInt())
            bouquetTitle.background = null
        }
    }

    private fun setBouquetHeaderFocused(focused: Boolean) {
        sideInBouquetHeader = focused
        if (::bouquetTitle.isInitialized) {
            bouquetTitle.isFocusable = focused
            bouquetTitle.isFocusableInTouchMode = focused
        }
        updateBouquetTitleFocusUi()
    }

    private fun closeSideOverlay() {
        stopSideAutoScroll()
        cancelSideInactivityTimer()
        detailScrollJob?.cancel()
        sideInEpgPane = false
        setBouquetHeaderFocused(false)
        sideOverlayContainer.visibility = View.GONE
    }

    private val hideWarningRunnable = Runnable {
        remoteWarningText.visibility = View.GONE
    }

    private val commitNumberRunnable = Runnable {
        commitNumberInput()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val restartIp = prefs.getString(KEY_RESTART_SAT_IP, null)?.trim()
        satIp = if (!restartIp.isNullOrEmpty()) {
            prefs.edit().remove(KEY_RESTART_SAT_IP).apply()
            restartIp
        } else {
            prefs.getString(KEY_DEFAULT_IP, DEFAULT_IP) ?: DEFAULT_IP
        }
        appRestartedOnce = prefs.getBoolean(KEY_APP_RESTARTED_ONCE, false)
        useZap = prefs.getBoolean(KEY_ZAP, true)
        useHwDecoder = prefs.getBoolean(KEY_HW_DEC, false)
        streamCacheMs = prefs.getInt(KEY_STREAM_CACHE_MS, DEFAULT_STREAM_CACHE_MS)
        useExtendedEpg = prefs.getBoolean(KEY_EXTENDED_EPG, true)
        useEpgDetail = prefs.getBoolean(KEY_EPG_DETAIL, true)
        useAutoSwitchOnRemote = prefs.getBoolean(KEY_AUTO_SWITCH_REMOTE, true)
        useTuneOriginalOnBoxSwitch = prefs.getBoolean(KEY_TUNE_ORIGINAL_ON_BOX_SWITCH, false)
        useAutoRestartOscam = prefs.getBoolean(KEY_AUTO_RESTART_OSCAM, true)
        useTmdbLookup = prefs.getBoolean(KEY_USE_TMDB_LOOKUP, true)
        tmdbApiKey = prefs.getString(KEY_TMDB_API_KEY, "")?.trim() ?: ""
        loadExternalTmdbKeyIfPresent()

        loadEpgYearsCacheFromDisk()
        buildUi()
        initVlc()
        loadData()
        startRemoteSwitchMonitor()
    }

    private fun stopSideAutoScroll() {
        sideScrollDelta = 0
        uiHandler.removeCallbacks(sideScrollRepeatRunnable)
    }

    private fun cancelOkLongPress() {
        okDownInPlayback = false
        okLongPressTriggered = false
        uiHandler.removeCallbacks(okLongPressRunnable)
    }

    private fun satLabel(ip: String): String {
        return when (ip) {
            IP_MAREK -> ".110 Marek"
            IP_MARCI -> ".130 Marci"
            else -> ip
        }
    }

    private fun satFullLabel(ip: String): String {
        return when (ip) {
            IP_MAREK -> "$IP_MAREK  Marek"
            IP_MARCI -> "$IP_MARCI  Marci"
            else -> ip
        }
    }

    private fun oppositeSatelliteIp(ip: String): String? {
        return when (ip) {
            IP_MARCI -> IP_MAREK
            IP_MAREK -> IP_MARCI
            else -> null
        }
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

        // Center status text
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

        // 1) Left Channel List + Compact Right EPG Box
        sideOverlayContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
        }

        channelPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xE610141A.toInt())
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }

        sideSatBadge = TextView(this).apply {
            setTextColor(0xFFFFD54F.toInt())
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(8), 0, dp(8), dp(2))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        channelPanel.addView(sideSatBadge)

        bouquetTitle = TextView(this).apply {
            setTextColor(0xFF64B5F6.toInt())
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(8), dp(2), dp(8), dp(10))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            isFocusable = false
            isFocusableInTouchMode = false
        }
        channelPanel.addView(bouquetTitle)

        adapter = ChannelAdapter(
            onSelect = { index ->
                closeSideOverlay()
                currentChannelIndex = index
                playCurrentChannel()
            },
            onFocus = { index ->
                if (!sideInBouquetHeader) {
                    focusedSideIndex = index
                    if (useExtendedEpg) {
                        scheduleSideEpgBoxUpdate(index, 100L)
                    }
                }
            }
        )

        recyclerView = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = this@MainActivity.adapter
            itemAnimator = null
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
            text = "► Pořady/Detail | ◄ Buket | MENU Nastavení"
            setTextColor(0xFF90A4AE.toInt())
            textSize = 12f
            setPadding(dp(8), dp(8), dp(8), 0)
        }
        channelPanel.addView(hintText)

        sideOverlayContainer.addView(
            channelPanel,
            LinearLayout.LayoutParams(dp(420), LinearLayout.LayoutParams.MATCH_PARENT)
        )

        // Right column next to side channel list: Top = Upcoming shows, Bottom = Optional show detail
        sideRightColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (useExtendedEpg) View.VISIBLE else View.GONE
        }

        sideEpgPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(0xE60D1117.toInt())
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), 0xFF263238.toInt())
            }
            setPadding(dp(16), dp(12), dp(16), dp(12))
            visibility = if (useExtendedEpg) View.VISIBLE else View.GONE
        }

        sideEpgTitle = TextView(this).apply {
            setTextColor(0xFF64B5F6.toInt())
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(6))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        sideEpgPanel.addView(sideEpgTitle)

        sideEpgScroll = ScrollView(this).apply {
            isFocusable = false
            isVerticalScrollBarEnabled = true
        }
        sideEpgListContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        sideEpgScroll.addView(
            sideEpgListContainer,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )
        sideEpgPanel.addView(
            sideEpgScroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(220)
            )
        )

        sideRightColumn.addView(
            sideEpgPanel,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        // Optional detail window below the shows list (same width)
        sideDetailPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(0xE60D1117.toInt())
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), 0xFF263238.toInt())
            }
            setPadding(dp(16), dp(12), dp(16), dp(12))
            visibility = if (useExtendedEpg && useEpgDetail) View.VISIBLE else View.GONE
        }

        sideDetailTitle = TextView(this).apply {
            setTextColor(0xFFFFD54F.toInt())
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(6))
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        sideDetailPanel.addView(sideDetailTitle)

        sideDetailScroll = ScrollView(this).apply {
            isFocusable = false
        }
        sideDetailText = TextView(this).apply {
            setTextColor(0xFFE0E6ED.toInt())
            textSize = 14f
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        sideDetailScroll.addView(
            sideDetailText,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        sideDetailPanel.addView(
            sideDetailScroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        sideRightColumn.addView(
            sideDetailPanel,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply {
                topMargin = dp(10)
            }
        )

        sideOverlayContainer.addView(
            sideRightColumn,
            LinearLayout.LayoutParams(dp(380), LinearLayout.LayoutParams.MATCH_PARENT).apply {
                setMargins(dp(12), dp(24), dp(12), dp(24))
            }
        )

        root.addView(
            sideOverlayContainer,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.START
            )
        )

        // 2) Fullscreen Two-Column Vertical EPG Overlay (Long-press OK or Yellow Button)
        epgOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xF50B0F14.toInt())
            setPadding(dp(24), dp(18), dp(24), dp(16))
            visibility = View.GONE
        }

        epgOverlayTitle = TextView(this).apply {
            setTextColor(0xFF64B5F6.toInt())
            textSize = 21f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(6), 0, dp(6), dp(12))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        epgOverlay.addView(epgOverlayTitle)

        val columnsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        // Left column: Channels (36% width)
        epgChannelAdapter = EpgChannelAdapter(
            onSelect = { index ->
                currentChannelIndex = index
                epgOverlay.visibility = View.GONE
                playCurrentChannel()
            },
            onFocus = { index ->
                focusedEpgIndex = index
                updateEpgDetailPane(index)
            }
        )

        epgChannelRecycler = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = this@MainActivity.epgChannelAdapter
            itemAnimator = null
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
        columnsRow.addView(
            epgChannelRecycler,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.36f)
        )

        // Divider
        val divider = View(this).apply {
            setBackgroundColor(0xFF263238.toInt())
        }
        columnsRow.addView(
            divider,
            LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT).apply {
                setMargins(dp(16), 0, dp(16), 0)
            }
        )

        // Right column: Vertical program list for focused channel (64% width)
        val rightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        epgDetailChannelTitle = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(4), 0, dp(4), dp(12))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        rightCol.addView(epgDetailChannelTitle)

        val detailScroll = ScrollView(this).apply {
            isFocusable = false
        }
        epgDetailListContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        detailScroll.addView(
            epgDetailListContainer,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        rightCol.addView(
            detailScroll,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        columnsRow.addView(
            rightCol,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.64f)
        )

        epgOverlay.addView(
            columnsRow,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        val epgHint = TextView(this).apply {
            text = "▲ ▼ Výběr stanice  |  ◄ ► Změna buketu  |  OK Přepnout  |  ZPĚT Zavřít"
            setTextColor(0xFF90A4AE.toInt())
            textSize = 13f
            setPadding(dp(6), dp(10), dp(6), 0)
        }
        epgOverlay.addView(epgHint)

        root.addView(
            epgOverlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // 3) Bottom OSD Info Bar (Short OK button)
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

        val osdTopRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        osdChannelName = TextView(this).apply {
            setTextColor(0xFF64B5F6.toInt())
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        osdSatInfo = TextView(this).apply {
            setTextColor(0xFFFFD54F.toInt())
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            background = GradientDrawable().apply {
                setColor(0xFF1A2634.toInt())
                cornerRadius = dp(6).toFloat()
                setStroke(dp(1), 0xFF37474F.toInt())
            }
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        osdTopRow.addView(osdChannelName, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        osdTopRow.addView(osdSatInfo)
        osdPanel.addView(osdTopRow)

        val nowRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(6))
        }
        osdNowTitle = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 19f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        val timeRightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            setPadding(dp(16), 0, 0, 0)
        }
        osdNowTime = TextView(this).apply {
            setTextColor(0xFFB0BEC5.toInt())
            textSize = 16f
            gravity = Gravity.END
        }
        osdCurrentTime = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 32f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.END
            setPadding(0, dp(2), 0, 0)
        }
        timeRightCol.addView(osdNowTime)
        timeRightCol.addView(osdCurrentTime)

        nowRow.addView(osdNowTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        nowRow.addView(timeRightCol)
        osdPanel.addView(nowRow)

        osdProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
        }
        osdPanel.addView(
            osdProgress,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(6))
        )

        val osdBottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
            gravity = Gravity.BOTTOM
            setPadding(0, dp(8), 0, 0)
        }
        osdNextList = TextView(this).apply {
            setTextColor(0xFFB0BEC5.toInt())
            textSize = 15f
            setLineSpacing(dp(3).toFloat(), 1f)
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
        }
        osdYearText = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            gravity = Gravity.END or Gravity.BOTTOM
            setPadding(dp(16), 0, 0, 0)
            maxLines = 1
            visibility = View.GONE
        }
        osdBottomRow.addView(osdNextList, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        osdBottomRow.addView(
            osdYearText,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.END
            }
        )
        osdPanel.addView(
            osdBottomRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val osdParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        ).apply {
            setMargins(dp(40), 0, dp(40), dp(24))
        }
        root.addView(osdPanel, osdParams)

        // Fullscreen Show Detail Overlay (Second OK within 3s)
        osdDetailPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xF50B0F14.toInt())
            setPadding(dp(48), dp(36), dp(48), dp(30))
            visibility = View.GONE
        }

        osdDetailChannel = TextView(this).apply {
            setTextColor(0xFF64B5F6.toInt())
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(6))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        osdDetailPanel.addView(osdDetailChannel)

        osdDetailTitle = TextView(this).apply {
            setTextColor(0xFFFFD54F.toInt())
            textSize = 26f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(14))
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
        }
        osdDetailPanel.addView(osdDetailTitle)

        val osdDetailDivider = View(this).apply {
            setBackgroundColor(0xFF263238.toInt())
        }
        osdDetailPanel.addView(
            osdDetailDivider,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)).apply {
                bottomMargin = dp(16)
            }
        )

        osdDetailScroll = ScrollView(this).apply {
            isFocusable = false
            isVerticalScrollBarEnabled = true
        }
        osdDetailText = TextView(this).apply {
            setTextColor(0xFFE0E6ED.toInt())
            textSize = 20f
            setLineSpacing(dp(5).toFloat(), 1f)
        }
        osdDetailScroll.addView(
            osdDetailText,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )
        osdDetailPanel.addView(
            osdDetailScroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        osdDetailHint = TextView(this).apply {
            text = "OK pauza rolování  •  ▲▼ ruční posun  •  Exit / Zpět zavřít"
            setTextColor(0xFF90A4AE.toInt())
            textSize = 13f
            setPadding(0, dp(14), 0, 0)
        }
        osdDetailPanel.addView(osdDetailHint)

        root.addView(
            osdDetailPanel,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // 4) Top-right numeric channel input badge
        numberInputText = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 36f
            setTypeface(null, Typeface.BOLD)
            background = GradientDrawable().apply {
                setColor(0xE60D47A1.toInt())
                cornerRadius = dp(10).toFloat()
                setStroke(dp(2), 0xFF64B5F6.toInt())
            }
            setPadding(dp(24), dp(10), dp(24), dp(10))
            visibility = View.GONE
        }
        val numParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        ).apply {
            setMargins(0, dp(28), dp(36), 0)
        }
        root.addView(numberInputText, numParams)

        // 5) Prominent top-center warning banner for remote receiver switch
        remoteWarningText = TextView(this).apply {
            text = "Pozor! Na přijímači někdo ručně přepnul!"
            setTextColor(Color.WHITE)
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(0xE6B71C1C.toInt())
                cornerRadius = dp(10).toFloat()
                setStroke(dp(2), 0xFFFF8A80.toInt())
            }
            setPadding(dp(26), dp(14), dp(26), dp(14))
            visibility = View.GONE
        }
        val warnParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        ).apply {
            setMargins(dp(24), dp(28), dp(24), 0)
        }
        root.addView(remoteWarningText, warnParams)

        setContentView(root)
    }

    private fun showRemoteSwitchWarning(customText: String? = null) {
        remoteWarningText.text = customText ?: "Pozor! Na přijímači někdo ručně přepnul!"
        remoteWarningText.visibility = View.VISIBLE
        uiHandler.removeCallbacks(hideWarningRunnable)
        uiHandler.postDelayed(hideWarningRunnable, 8000L)
    }

    private fun startRemoteSwitchMonitor() {
        remoteMonitorJob?.cancel()
        remoteMonitorJob = scope.launch {
            while (isActive) {
                delay(4000L)
                val expectedSref = currentPlayingSref
                if (expectedSref.isNullOrEmpty()) continue
                val now = System.currentTimeMillis()
                if (now - lastLocalTuneTimeMs < 5500L) continue

                val activeRemoteRef = withContext(Dispatchers.IO) {
                    EnigmaApi.fetchCurrentServiceRef(satIp)
                }
                if (!activeRemoteRef.isNullOrEmpty() &&
                    !activeRemoteRef.equals(expectedSref, ignoreCase = true)
                ) {
                    if (lastWarnedRemoteSref != activeRemoteRef) {
                        lastWarnedRemoteSref = activeRemoteRef
                        val oppositeIp = oppositeSatelliteIp(satIp)
                        val canAutoSwitch = useAutoSwitchOnRemote &&
                            oppositeIp != null &&
                            (now - lastAutoSatelliteSwitchTimeMs >= 20_000L)
                        if (canAutoSwitch && oppositeIp != null) {
                            lastAutoSatelliteSwitchTimeMs = now
                            val fromLabel = satLabel(satIp)
                            val toLabel = satLabel(oppositeIp)
                            showRemoteSwitchWarning("Na $fromLabel někdo přepnul – přepínám na $toLabel...")
                            switchToSatellite(
                                newIp = oppositeIp,
                                preferredChannelSref = if (useTuneOriginalOnBoxSwitch) expectedSref else null,
                                keepWarningBanner = true
                            )
                        } else {
                            showRemoteSwitchWarning()
                        }
                    }
                } else if (activeRemoteRef != null && activeRemoteRef.equals(expectedSref, ignoreCase = true)) {
                    lastWarnedRemoteSref = null
                }
            }
        }
    }

    private fun cycleAudioTrack() {
        val tracks = mediaPlayer.audioTracks?.filter { it.id != -1 } ?: emptyList()
        if (tracks.isEmpty()) {
            Toast.makeText(this, "Žádné další zvukové stopy", Toast.LENGTH_SHORT).show()
            return
        }
        if (tracks.size == 1) {
            Toast.makeText(this, "Zvuk: ${tracks[0].name}", Toast.LENGTH_SHORT).show()
            return
        }
        val currentId = mediaPlayer.audioTrack
        val currentIdx = tracks.indexOfFirst { it.id == currentId }
        val nextTrack = tracks[(currentIdx + 1) % tracks.size]
        mediaPlayer.setAudioTrack(nextTrack.id)
        Toast.makeText(this, "Zvuk: ${nextTrack.name}", Toast.LENGTH_SHORT).show()
    }

    private fun showAudioTrackPickerDialog() {
        val tracks = mediaPlayer.audioTracks?.filter { it.id != -1 } ?: emptyList()
        if (tracks.isEmpty()) {
            Toast.makeText(this, "Žádné dostupné zvukové stopy", Toast.LENGTH_SHORT).show()
            return
        }
        val currentId = mediaPlayer.audioTrack
        val labels = tracks.map { t ->
            if (t.id == currentId) "● ${t.name}" else t.name
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Výběr zvukové stopy")
            .setItems(labels) { _, which ->
                val chosen = tracks[which]
                mediaPlayer.setAudioTrack(chosen.id)
                Toast.makeText(this, "Zvuk: ${chosen.name}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Zavřít", null)
            .show()
    }

    private fun handleDigitKey(digit: Int) {
        if (bouquets.isEmpty()) return
        if (numberBuffer.length >= 4) {
            numberBuffer.clear()
        }
        numberBuffer.append(digit)
        numberInputText.text = numberBuffer.toString()
        numberInputText.visibility = View.VISIBLE

        uiHandler.removeCallbacks(commitNumberRunnable)
        uiHandler.postDelayed(commitNumberRunnable, 1500L)
    }

    private fun commitNumberInput() {
        uiHandler.removeCallbacks(commitNumberRunnable)
        val raw = numberBuffer.toString()
        numberBuffer.clear()
        numberInputText.visibility = View.GONE

        val num = raw.toIntOrNull() ?: return
        val bouquet = bouquets.getOrNull(currentBouquetIndex) ?: return
        val targetIdx = num - 1
        if (targetIdx in bouquet.channels.indices) {
            currentChannelIndex = targetIdx
            stopSideAutoScroll()
            sideOverlayContainer.visibility = View.GONE
            epgOverlay.visibility = View.GONE
            playCurrentChannel()
        } else {
            Toast.makeText(this, "Kanál č. $num v tomto buketu není", Toast.LENGTH_SHORT).show()
        }
    }

    private fun pruneExpiredEpgInMemory() {
        val nowSec = System.currentTimeMillis() / 1000L
        val updated = mutableMapOf<String, ChannelEpg>()
        for ((sref, chEpg) in epgMap) {
            val all = mutableListOf<EpgEvent>()
            if (chEpg.now != null) all.add(chEpg.now)
            all.addAll(chEpg.nextList)
            val upcoming = all.filter { it.endSec > nowSec }.sortedBy { it.beginSec }
            if (upcoming.isNotEmpty()) {
                updated[sref] = ChannelEpg(
                    now = upcoming.firstOrNull(),
                    nextList = if (upcoming.size > 1) upcoming.drop(1) else emptyList()
                )
            }
        }
        epgMap = updated
        if (pruneExpiredEpgYearsInMemory()) {
            scheduleSaveEpgYearsCache()
        }
    }

    private fun updateSideEpgBox(index: Int) {
        if (!useExtendedEpg) {
            sideRightColumn.visibility = View.GONE
            return
        }
        val bouquet = bouquets.getOrNull(currentBouquetIndex) ?: return
        val channel = bouquet.channels.getOrNull(index) ?: return

        sideRightColumn.visibility = View.VISIBLE
        sideEpgPanel.visibility = View.VISIBLE
        sideDetailPanel.visibility = if (useEpgDetail) View.VISIBLE else View.GONE
        sideEpgTitle.text = "Pořady: ${channel.name}"
        sideEpgSelectedIndex = 0
        renderSideEpgList(epgMap[channel.sref])

        // Fetch full channel EPG if missing or fewer than 9 upcoming shows (we display 10 shows total)
        val existing = epgMap[channel.sref]
        if (existing == null || existing.nextList.size < 9) {
            sideEpgJob?.cancel()
            sideEpgJob = scope.launch {
                delay(200L)
                try {
                    val detail = withContext(Dispatchers.IO) {
                        val d = EnigmaApi.fetchChannelEpg(satIp, channel.sref, maxNext = 40)
                        if (d.now != null || d.nextList.isNotEmpty()) {
                            harvestYearsFromChannelEpg(channel.sref, d)
                        }
                        d
                    }
                    if (detail.now != null || detail.nextList.isNotEmpty()) {
                        epgMap[channel.sref] = detail
                        adapter.updateEpgOnly(epgMap)
                        epgChannelAdapter.updateEpgOnly(epgMap)
                        if (focusedSideIndex == index && sideOverlayContainer.visibility == View.VISIBLE) {
                            renderSideEpgList(detail)
                        }
                    }
                } catch (_: Exception) {
                    // Non-fatal
                }
            }
        }
    }

    private fun renderSideEpgList(chEpg: ChannelEpg?) {
        sideEpgListContainer.removeAllViews()
        val combined = mutableListOf<EpgEvent>()
        if (chEpg?.now != null) combined.add(chEpg.now)
        val maxNext = if (chEpg?.now != null) 9 else 10
        combined.addAll(chEpg?.nextList.orEmpty().take(maxNext))
        sideEpgEvents = combined

        if (combined.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = "Pořady nejsou k dispozici."
                setTextColor(0xFF90A4AE.toInt())
                textSize = 14f
                setPadding(0, dp(4), 0, dp(4))
            }
            sideEpgListContainer.addView(emptyTv)
            renderSideEpgDetail(null)
            return
        }

        sideEpgSelectedIndex = sideEpgSelectedIndex.coerceIn(0, combined.lastIndex)

        combined.forEachIndexed { idx, ev ->
            val isSelected = sideInEpgPane && idx == sideEpgSelectedIndex
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
                setPadding(dp(6), dp(5), dp(6), dp(5))
                if (isSelected) {
                    background = GradientDrawable().apply {
                        setColor(0xFF1E88E5.toInt())
                        cornerRadius = dp(6).toFloat()
                    }
                }
            }
            val startStr = timeFmt.format(Date(ev.beginSec * 1000L))
            val timeTv = TextView(this).apply {
                text = startStr
                setTextColor(
                    when {
                        isSelected -> Color.WHITE
                        idx == 0 && chEpg?.now != null -> 0xFFFFD54F.toInt()
                        else -> 0xFF90CAF9.toInt()
                    }
                )
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
            }
            val titleTv = TextView(this).apply {
                text = ev.title
                setTextColor(if (isSelected) Color.WHITE else 0xFFE0E6ED.toInt())
                textSize = 14f
                if (idx == 0 && chEpg?.now != null) setTypeface(null, Typeface.BOLD)
                setPadding(dp(10), 0, 0, 0)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            row.addView(timeTv)
            row.addView(titleTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            sideEpgListContainer.addView(row)

            if (idx < combined.lastIndex) {
                val sep = View(this).apply {
                    setBackgroundColor(0xFF1E2733.toInt())
                }
                sideEpgListContainer.addView(
                    sep,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                )
            }
        }

        renderSideEpgDetail(combined.getOrNull(sideEpgSelectedIndex))
        if (sideInEpgPane) {
            val targetIdx = sideEpgSelectedIndex
            sideEpgScroll.post {
                val childIdx = targetIdx * 2
                val targetView = sideEpgListContainer.getChildAt(childIdx) ?: return@post
                val scrollY = sideEpgScroll.scrollY
                val viewTop = targetView.top
                val viewBottom = targetView.bottom
                val viewportH = sideEpgScroll.height
                if (viewTop < scrollY) {
                    sideEpgScroll.scrollTo(0, viewTop)
                } else if (viewBottom > scrollY + viewportH) {
                    sideEpgScroll.scrollTo(0, (viewBottom - viewportH).coerceAtLeast(0))
                }
            }
        } else {
            sideEpgScroll.scrollTo(0, 0)
        }
    }

    private fun renderSideEpgDetail(ev: EpgEvent?) {
        detailScrollJob?.cancel()
        if (!useExtendedEpg || !useEpgDetail) {
            sideDetailPanel.visibility = View.GONE
            return
        }
        sideDetailPanel.visibility = View.VISIBLE
        if (ev == null) {
            sideDetailTitle.text = "Detail pořadu"
            sideDetailText.text = "Žádné informace o pořadu."
            sideDetailScroll.scrollTo(0, 0)
            return
        }
        val startStr = timeFmt.format(Date(ev.beginSec * 1000L))
        val endStr = timeFmt.format(Date(ev.endSec * 1000L))
        sideDetailTitle.text = "${ev.title} ($startStr - $endStr)"
        sideDetailText.text = if (ev.description.isNotBlank()) {
            ev.description
        } else {
            "Podrobný popis pořadu není v EPG k dispozici."
        }
        sideDetailScroll.scrollTo(0, 0)

        if (ev.description.isNotBlank()) {
            detailScrollJob = scope.launch {
                delay(400L)
                while (sideOverlayContainer.visibility == View.VISIBLE && sideDetailPanel.visibility == View.VISIBLE) {
                    val maxScroll = sideDetailText.height - sideDetailScroll.height
                    if (maxScroll <= 4) break
                    delay(3000L)
                    var y = 0
                    while (y < maxScroll && sideOverlayContainer.visibility == View.VISIBLE) {
                        y = (y + 2).coerceAtMost(maxScroll)
                        sideDetailScroll.scrollTo(0, y)
                        delay(55L)
                    }
                    delay(3000L)
                    sideDetailScroll.scrollTo(0, 0)
                }
            }
        }
    }

    private fun updateEpgDetailPane(index: Int) {
        val bouquet = bouquets.getOrNull(currentBouquetIndex) ?: return
        val channel = bouquet.channels.getOrNull(index) ?: return

        epgDetailChannelTitle.text = "${index + 1}. ${channel.name}"
        renderEpgDetailList(epgMap[channel.sref])

        val existing = epgMap[channel.sref]
        if (existing == null || existing.nextList.size < 5) {
            focusedEpgJob?.cancel()
            focusedEpgJob = scope.launch {
                delay(150L)
                try {
                    val detail = withContext(Dispatchers.IO) {
                        val d = EnigmaApi.fetchChannelEpg(satIp, channel.sref, maxNext = 40)
                        if (d.now != null || d.nextList.isNotEmpty()) {
                            harvestYearsFromChannelEpg(channel.sref, d)
                        }
                        d
                    }
                    if (detail.now != null || detail.nextList.isNotEmpty()) {
                        epgMap[channel.sref] = detail
                        if (focusedEpgIndex == index && epgOverlay.visibility == View.VISIBLE) {
                            renderEpgDetailList(detail)
                        }
                    }
                } catch (_: Exception) {
                    // Non-fatal
                }
            }
        }
    }

    private fun renderEpgDetailList(chEpg: ChannelEpg?) {
        epgDetailListContainer.removeAllViews()

        if (chEpg == null || (chEpg.now == null && chEpg.nextList.isEmpty())) {
            val emptyTv = TextView(this).apply {
                text = "EPG pro tuto stanici není k dispozici."
                setTextColor(0xFF90A4AE.toInt())
                textSize = 16f
                setPadding(dp(8), dp(12), dp(8), dp(12))
            }
            epgDetailListContainer.addView(emptyTv)
            return
        }

        val nowEv = chEpg.now
        if (nowEv != null) {
            val nowCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(0xFF162436.toInt())
                    cornerRadius = dp(8).toFloat()
                    setStroke(dp(1), 0xFF1E88E5.toInt())
                }
                setPadding(dp(14), dp(10), dp(14), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(10)
                }
            }

            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val startStr = timeFmt.format(Date(nowEv.beginSec * 1000L))
            val endStr = timeFmt.format(Date(nowEv.endSec * 1000L))

            val timeTv = TextView(this).apply {
                text = "$startStr – $endStr"
                setTextColor(0xFFFFD54F.toInt())
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
            }
            val titleTv = TextView(this).apply {
                text = nowEv.title
                setTextColor(Color.WHITE)
                textSize = 17f
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(14), 0, 0, 0)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
            topRow.addView(timeTv)
            topRow.addView(titleTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            nowCard.addView(topRow)

            val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = nowEv.progress
            }
            nowCard.addView(
                bar,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(5)).apply {
                    topMargin = dp(8)
                }
            )
            epgDetailListContainer.addView(nowCard)
        }

        chEpg.nextList.take(7).forEachIndexed { idx, ev ->
            val rowBgColor = if (idx % 2 == 0) 0xFF121821.toInt() else 0xFF0E131B.toInt()
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply {
                    setColor(rowBgColor)
                    cornerRadius = dp(6).toFloat()
                }
                setPadding(dp(14), dp(10), dp(14), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(6)
                }
            }

            val startStr = timeFmt.format(Date(ev.beginSec * 1000L))
            val endStr = timeFmt.format(Date(ev.endSec * 1000L))

            val timeTv = TextView(this).apply {
                text = "$startStr – $endStr"
                setTextColor(0xFF90CAF9.toInt())
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
            }
            val titleTv = TextView(this).apply {
                text = ev.title
                setTextColor(0xFFE0E6ED.toInt())
                textSize = 16f
                setPadding(dp(14), 0, 0, 0)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }

            row.addView(timeTv)
            row.addView(titleTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            epgDetailListContainer.addView(row)
        }
    }

    private fun initVlc() {
        val args = arrayListOf(
            "--network-caching=$streamCacheMs",
            "--live-caching=$streamCacheMs",
            "--audio-language=$AUDIO_LANG_PREF",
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
        mediaPlayer.setEventListener { event ->
            when (event.type) {
                MediaPlayer.Event.Vout -> {
                    if (event.voutCount > 0) {
                        markStreamStarted()
                    }
                }
                MediaPlayer.Event.TimeChanged -> {
                    // Never query mediaPlayer.videoTracks here; it locks native libVLC on the UI thread
                    if (!streamVideoStarted && event.timeChanged > 1500L) {
                        markStreamStarted()
                    }
                }
            }
        }
        mediaPlayer.attachViews(videoLayout, null, false, false)
    }

    private fun markStreamStarted() {
        streamVideoStarted = true
        if (appRestartedOnce) {
            appRestartedOnce = false
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_APP_RESTARTED_ONCE, false)
                .apply()
        }
    }

    private fun restartAppProcess() {
        try {
            if (epgYearsDirty) {
                saveEpgYearsCacheToDisk()
            }
            val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
                ?: Intent(this, MainActivity::class.java)
            launchIntent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
            startActivity(launchIntent)
            finishAffinity()
            android.os.Process.killProcess(android.os.Process.myPid())
        } catch (_: Exception) {
            recreate()
        }
    }

    private fun reinitVlc() {
        streamWatchdogJob?.cancel()
        streamVideoStarted = false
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

    private fun loadData(
        preferredChannelSref: String? = null,
        keepWarningBanner: Boolean = false
    ) {
        showStatus("Připojuji k ${satFullLabel(satIp)} ...")
        scope.launch {
            try {
                val (loaded, currentSatRef) = withContext(Dispatchers.IO) {
                    val bList = EnigmaApi.fetchBouquets(satIp)
                    val curRef = EnigmaApi.fetchCurrentServiceRef(satIp)
                    Pair(bList, curRef)
                }
                if (loaded.isEmpty()) {
                    showStatus("Nenalezeny žádné kanály na ${satFullLabel(satIp)} (MENU = výběr IP)")
                    return@launch
                }
                bouquets = loaded

                var matchedBouquet = -1
                var matchedChannel = -1
                var alreadyTuned = false

                // 1) If switching due to remote switch, try to keep watching the same channel on the opposite receiver
                if (!preferredChannelSref.isNullOrEmpty()) {
                    outerPref@ for (bi in bouquets.indices) {
                        val chs = bouquets[bi].channels
                        for (ci in chs.indices) {
                            if (chs[ci].sref.equals(preferredChannelSref, ignoreCase = true)) {
                                matchedBouquet = bi
                                matchedChannel = ci
                                alreadyTuned = !currentSatRef.isNullOrEmpty() &&
                                    currentSatRef.equals(preferredChannelSref, ignoreCase = true)
                                break@outerPref
                            }
                        }
                    }
                }

                // 2) Otherwise match whatever channel the receiver is currently tuned to
                if (matchedBouquet < 0 && !currentSatRef.isNullOrEmpty()) {
                    outer@ for (bi in bouquets.indices) {
                        val chs = bouquets[bi].channels
                        for (ci in chs.indices) {
                            if (chs[ci].sref.equals(currentSatRef, ignoreCase = true)) {
                                matchedBouquet = bi
                                matchedChannel = ci
                                alreadyTuned = true
                                break@outer
                            }
                        }
                    }
                }

                if (matchedBouquet >= 0 && matchedChannel >= 0) {
                    currentBouquetIndex = matchedBouquet
                    currentChannelIndex = matchedChannel
                } else {
                    val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    currentBouquetIndex = prefs.getInt(KEY_BOUQUET, 0).coerceIn(0, bouquets.lastIndex)
                    val chList = bouquets[currentBouquetIndex].channels
                    currentChannelIndex = prefs.getInt(KEY_CHANNEL, 0).coerceIn(0, chList.lastIndex)
                }

                showStatus(null)
                refreshBouquetUi()
                playCurrentChannel(skipZap = alreadyTuned, keepWarningBanner = keepWarningBanner)
                loadBouquetEpgFromCacheAndNetwork(quickNowNextDelayMs = 2000L, networkDelayMs = 45_000L)
            } catch (e: Exception) {
                showStatus("Chyba připojení k ${satFullLabel(satIp)}: ${e.message}\n(Stiskněte MENU pro výběr IP)")
            }
        }
    }

    private fun applyEpgToUi() {
        adapter.updateEpgOnly(epgMap)
        epgChannelAdapter.updateEpgOnly(epgMap)
        updateOsdText()
        if (epgOverlay.visibility == View.VISIBLE) {
            updateEpgDetailPane(focusedEpgIndex)
        }
        if (sideOverlayContainer.visibility == View.VISIBLE && useExtendedEpg) {
            updateSideEpgBox(focusedSideIndex)
        }
    }

    private fun loadBouquetEpgFromCacheAndNetwork(
        forceRefresh: Boolean = false,
        quickNowNextDelayMs: Long = 0L,
        networkDelayMs: Long = 0L
    ) {
        val bouquet = bouquets.getOrNull(currentBouquetIndex) ?: return
        val targetBouquetSref = bouquet.sref
        bouquetEpgJob?.cancel()
        bouquetEpgJob = scope.launch {
            var cacheIsFresh = false
            if (!forceRefresh) {
                val cached = withContext(Dispatchers.IO) {
                    val res = EnigmaApi.loadEpgCacheWithMeta(filesDir, satIp, targetBouquetSref, maxNext = 40)
                    if (res.data.isNotEmpty()) {
                        harvestYearsFromEpgMap(res.data)
                    }
                    res
                }
                if (bouquets.getOrNull(currentBouquetIndex)?.sref != targetBouquetSref) return@launch
                if (cached.data.isNotEmpty()) {
                    if (epgMap.isEmpty()) {
                        epgMap = cached.data.toMutableMap()
                        applyEpgToUi()
                    }
                    val ageMs = System.currentTimeMillis() - cached.savedAtMs
                    if (cached.savedAtMs > 0L && ageMs in 0L..EPG_CACHE_TTL_MS) {
                        cacheIsFresh = true
                    }
                }
            }

            // Phase 1: Fast Now/Next fetch (~2s after start or bouquet switch) so ALL channels show running programs
            val missingAnyNow = bouquet.channels.any { epgMap[it.sref]?.now == null }
            if (!forceRefresh && quickNowNextDelayMs > 0L && (!cacheIsFresh || missingAnyNow)) {
                delay(quickNowNextDelayMs)
                if (bouquets.getOrNull(currentBouquetIndex)?.sref != targetBouquetSref) return@launch
                try {
                    val quickData = withContext(Dispatchers.IO) {
                        EnigmaApi.fetchNowNextEpg(satIp, targetBouquetSref)
                    }
                    if (bouquets.getOrNull(currentBouquetIndex)?.sref == targetBouquetSref && quickData.isNotEmpty()) {
                        for ((sref, qEpg) in quickData) {
                            val existing = epgMap[sref]
                            if (existing != null && existing.nextList.size > 2) {
                                val mergedNow = mergeEventPreservingDescription(qEpg.now, existing)
                                epgMap[sref] = existing.copy(now = mergedNow ?: existing.now)
                            } else if (existing != null) {
                                val mergedNow = mergeEventPreservingDescription(qEpg.now, existing)
                                val mergedNext = qEpg.nextList.map { ev -> mergeEventPreservingDescription(ev, existing) ?: ev }
                                epgMap[sref] = qEpg.copy(
                                    now = mergedNow ?: existing.now,
                                    nextList = mergedNext.ifEmpty { existing.nextList }
                                )
                            } else {
                                epgMap[sref] = qEpg
                            }
                        }
                        val snapshotForHarvest = HashMap(epgMap)
                        scope.launch(Dispatchers.Default) {
                            harvestYearsFromEpgMap(snapshotForHarvest)
                        }
                        applyEpgToUi()
                        scheduleTmdbYearLookup(delayMs = TMDB_IDLE_DELAY_MS)
                    }
                } catch (_: Exception) {
                    // Non-fatal; Phase 2 or single-channel fetch will retry
                }
            }

            if (cacheIsFresh && !forceRefresh) {
                scheduleTmdbYearLookup(delayMs = TMDB_IDLE_DELAY_MS)
                return@launch
            }

            // Phase 2: Full Multi-EPG (40 shows + descriptions) saved into 20h local cache
            if (networkDelayMs > 0L && !forceRefresh) {
                delay(networkDelayMs)
            }
            if (bouquets.getOrNull(currentBouquetIndex)?.sref != targetBouquetSref) return@launch

            try {
                val fresh = withContext(Dispatchers.IO) {
                    val data = EnigmaApi.fetchMultiEpg(satIp, targetBouquetSref, maxNext = 40)
                    if (data.isNotEmpty()) {
                        EnigmaApi.saveEpgCache(filesDir, satIp, targetBouquetSref, data)
                        harvestYearsFromEpgMap(data)
                    }
                    data
                }
                if (bouquets.getOrNull(currentBouquetIndex)?.sref == targetBouquetSref && fresh.isNotEmpty()) {
                    epgMap = fresh.toMutableMap()
                    applyEpgToUi()
                    scheduleTmdbYearLookup(delayMs = TMDB_IDLE_DELAY_MS)
                    if (forceRefresh) {
                        Toast.makeText(this@MainActivity, "EPG aktualizováno a uloženo", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (_: Exception) {
                if (forceRefresh) {
                    Toast.makeText(this@MainActivity, "Nepodařilo se stáhnout EPG", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun refreshCurrentChannelEpg(channelRef: String) {
        channelEpgJob?.cancel()
        channelEpgJob = scope.launch {
            try {
                val detailEpg = withContext(Dispatchers.IO) {
                    val d = EnigmaApi.fetchChannelEpg(satIp, channelRef, maxNext = 40)
                    if (d.now != null || d.nextList.isNotEmpty()) {
                        harvestYearsFromChannelEpg(channelRef, d)
                    }
                    d
                }
                if (detailEpg.now != null || detailEpg.nextList.isNotEmpty()) {
                    epgMap[channelRef] = detailEpg
                    adapter.updateEpgOnly(epgMap)
                    epgChannelAdapter.updateEpgOnly(epgMap)
                    updateOsdText()
                    if (osdDetailPanel.visibility == View.VISIBLE) {
                        updateOsdDetailText()
                    }
                }
            } catch (_: Exception) {
                // Non-fatal
            }
        }
    }

    private fun refreshBouquetUi() {
        val bouquet = bouquets.getOrNull(currentBouquetIndex) ?: return
        sideSatBadge.text = "Satelit: ${satLabel(satIp)}"
        bouquetTitle.text = "◄ ${bouquet.name} (${bouquet.channels.size}) ►"
        epgOverlayTitle.text = "EPG [${satLabel(satIp)}]:  ◄ ${bouquet.name} ►"
        adapter.setChannels(bouquet.channels, epgMap, currentChannelIndex)
        epgChannelAdapter.setChannels(bouquet.channels, epgMap, currentChannelIndex)
    }

    private fun playCurrentChannel(
        skipZap: Boolean = false,
        keepWarningBanner: Boolean = false,
        isOscamRetry: Boolean = false
    ) {
        val bouquet = bouquets.getOrNull(currentBouquetIndex) ?: return
        val channel = bouquet.channels.getOrNull(currentChannelIndex) ?: return

        streamWatchdogJob?.cancel()
        streamVideoStarted = false
        currentPlayingSref = channel.sref
        lastLocalTuneTimeMs = System.currentTimeMillis()
        lastWarnedRemoteSref = null
        if (!keepWarningBanner) {
            remoteWarningText.visibility = View.GONE
            uiHandler.removeCallbacks(hideWarningRunnable)
        }

        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putInt(KEY_BOUQUET, currentBouquetIndex)
            .putInt(KEY_CHANNEL, currentChannelIndex)
            .apply()

        adapter.setActiveIndex(currentChannelIndex)
        epgChannelAdapter.setActiveIndex(currentChannelIndex)
        showOsd()

        // Cancel pending debounce and competing background jobs so zap is never blocked
        uiHandler.removeCallbacks(channelSwitchDebounceRunnable)
        uiHandler.removeCallbacks(sideEpgUpdateDebounceRunnable)
        bouquetEpgJob?.cancel()
        channelEpgJob?.cancel()
        sideEpgJob?.cancel()
        focusedEpgJob?.cancel()
        resetTmdbIdleTimer()
        streamWatchdogJob?.cancel()
        playJob?.cancel()

        playJob = scope.launch {
            if (useZap && !skipZap) {
                showStatus("Přepínám na ${channel.name}...")
            }

            // Stop previous stream off the UI thread under vlcLock so UI never blocks
            withContext(Dispatchers.IO) {
                synchronized(vlcLock) {
                    try {
                        mediaPlayer.stop()
                    } catch (_: Exception) {
                    }
                }
            }
            if (!isActive) return@launch

            if (useZap && !skipZap) {
                delay(80L)
                var zapped = false
                for (attempt in 1..3) {
                    if (!isActive) return@launch
                    zapped = try {
                        withContext(Dispatchers.IO) {
                            EnigmaApi.zap(satIp, channel.sref)
                        }
                    } catch (_: Exception) {
                        false
                    }
                    if (zapped) break
                    delay(250L)
                }
                delay(180L)
                showStatus(null)
            }
            if (!isActive) return@launch

            val url = EnigmaApi.streamUrl(satIp, channel.sref)
            val hwDec = useHwDecoder
            val cacheMs = streamCacheMs
            withContext(Dispatchers.IO) {
                synchronized(vlcLock) {
                    try {
                        val media = Media(libVLC, Uri.parse(url))
                        media.setHWDecoderEnabled(hwDec, false)
                        if (!hwDec) {
                            media.addOption(":avcodec-hw=none")
                        }
                        media.addOption(":network-caching=$cacheMs")
                        media.addOption(":live-caching=$cacheMs")
                        media.addOption(":audio-language=$AUDIO_LANG_PREF")
                        media.addOption(":clock-jitter=0")
                        mediaPlayer.media = media
                        media.release()
                        mediaPlayer.play()
                    } catch (_: Exception) {
                    }
                }
            }

            // Background watchdog: if video stream does not start within 6s, restart OSCam and re-tune once
            if (useAutoRestartOscam && !isOscamRetry) {
                val watchedSref = channel.sref
                val watchedIp = satIp
                streamWatchdogJob = scope.launch {
                    delay(STREAM_START_TIMEOUT_MS)
                    if (!isActive || streamVideoStarted) return@launch
                    if (currentPlayingSref != watchedSref || satIp != watchedIp) return@launch

                    val now = System.currentTimeMillis()
                    if (lastOscamRestartIp == watchedIp && now - lastOscamRestartTimeMs < OSCAM_RESTART_COOLDOWN_MS) {
                        return@launch
                    }
                    lastOscamRestartTimeMs = now
                    lastOscamRestartIp = watchedIp
                    lastLocalTuneTimeMs = now

                    showStatus("Stream nenajel – restartuji OSCam (${satLabel(watchedIp)})...")
                    withContext(Dispatchers.IO) {
                        EnigmaApi.restartSoftcam(watchedIp)
                    }
                    delay(2800L)
                    if (!isActive || streamVideoStarted || currentPlayingSref != watchedSref || satIp != watchedIp) {
                        showStatus(null)
                        return@launch
                    }
                    lastLocalTuneTimeMs = System.currentTimeMillis()
                    playCurrentChannel(
                        skipZap = false,
                        keepWarningBanner = keepWarningBanner,
                        isOscamRetry = true
                    )
                }
            } else if (useAutoRestartOscam && isOscamRetry && !appRestartedOnce) {
                val watchedSref = channel.sref
                val watchedIp = satIp
                streamWatchdogJob = scope.launch {
                    delay(APP_RESTART_AFTER_OSCAM_TIMEOUT_MS)
                    if (!isActive || streamVideoStarted) return@launch
                    if (currentPlayingSref != watchedSref || satIp != watchedIp) return@launch

                    appRestartedOnce = true
                    getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                        .putBoolean(KEY_APP_RESTARTED_ONCE, true)
                        .putString(KEY_RESTART_SAT_IP, watchedIp)
                        .commit()

                    showStatus("Stream nenajel ani po restartu OSCam – restartuji aplikaci...")
                    delay(400L)
                    if (!isActive || streamVideoStarted || currentPlayingSref != watchedSref || satIp != watchedIp) {
                        showStatus(null)
                        return@launch
                    }
                    restartAppProcess()
                }
            }

            // Resume background Now/Next EPG for all channels 2s after stream starts if any are missing
            val curBouquet = bouquets.getOrNull(currentBouquetIndex)
            val needsBouquetNowNext = curBouquet != null &&
                (epgMap.isEmpty() || curBouquet.channels.any { epgMap[it.sref]?.now == null })
            if (needsBouquetNowNext) {
                loadBouquetEpgFromCacheAndNetwork(quickNowNextDelayMs = 2000L, networkDelayMs = 20_000L)
            } else if (epgMap[channel.sref]?.now == null) {
                delay(1500L)
                refreshCurrentChannelEpg(channel.sref)
            }
        }
    }

    private fun switchChannel(delta: Int) {
        val bouquet = bouquets.getOrNull(currentBouquetIndex) ?: return
        if (bouquet.channels.isEmpty()) return
        currentChannelIndex = (currentChannelIndex + delta + bouquet.channels.size) % bouquet.channels.size
        adapter.setActiveIndex(currentChannelIndex)
        epgChannelAdapter.setActiveIndex(currentChannelIndex)
        showOsd()
        resetTmdbIdleTimer()
        uiHandler.removeCallbacks(channelSwitchDebounceRunnable)
        uiHandler.removeCallbacks(sideEpgUpdateDebounceRunnable)
        uiHandler.postDelayed(channelSwitchDebounceRunnable, 350L)
    }

    private fun switchBouquet(
        delta: Int,
        forEpgOverlay: Boolean = false,
        keepFocusOnBouquetHeader: Boolean = false
    ) {
        if (bouquets.isEmpty()) return
        tmdbLookupJob?.cancel()
        stopSideAutoScroll()
        currentBouquetIndex = (currentBouquetIndex + delta + bouquets.size) % bouquets.size
        currentChannelIndex = 0
        focusedEpgIndex = 0
        focusedSideIndex = 0
        epgMap = mutableMapOf()
        refreshBouquetUi()
        if (forEpgOverlay) {
            setBouquetHeaderFocused(false)
            focusInRecycler(epgChannelRecycler, 0)
            updateEpgDetailPane(0)
        } else if (keepFocusOnBouquetHeader) {
            setBouquetHeaderFocused(true)
            bouquetTitle.requestFocus()
            bouquetTitle.post {
                if (sideInBouquetHeader && sideOverlayContainer.visibility == View.VISIBLE) {
                    bouquetTitle.requestFocus()
                }
            }
            if (useExtendedEpg) updateSideEpgBox(0)
        } else {
            setBouquetHeaderFocused(false)
            focusInRecycler(recyclerView, 0)
            if (useExtendedEpg) updateSideEpgBox(0)
        }
        loadBouquetEpgFromCacheAndNetwork(quickNowNextDelayMs = 2000L, networkDelayMs = 6000L)
    }

    private fun openChannelList() {
        resetTmdbIdleTimer()
        if (bouquets.isEmpty()) {
            loadData()
            return
        }
        hideOsd()
        epgOverlay.visibility = View.GONE
        sideInEpgPane = false
        setBouquetHeaderFocused(false)

        val targetIdx = currentChannelIndex.coerceIn(0, (bouquets.getOrNull(currentBouquetIndex)?.channels?.lastIndex ?: 0).coerceAtLeast(0))
        focusedSideIndex = targetIdx

        pruneExpiredEpgInMemory()
        adapter.updateEpgOnly(epgMap)
        adapter.setActiveIndex(targetIdx)
        (recyclerView.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(targetIdx, dp(120))

        sideOverlayContainer.visibility = View.VISIBLE
        sideRightColumn.visibility = if (useExtendedEpg) View.VISIBLE else View.GONE
        sideEpgPanel.visibility = if (useExtendedEpg) View.VISIBLE else View.GONE
        sideDetailPanel.visibility = if (useExtendedEpg && useEpgDetail) View.VISIBLE else View.GONE
        resetSideInactivityTimer()

        focusInRecycler(recyclerView, targetIdx)
        if (useExtendedEpg) {
            updateSideEpgBox(targetIdx)
        }
        loadBouquetEpgFromCacheAndNetwork()
    }

    private fun moveSideSelection(delta: Int) {
        resetTmdbIdleTimer()
        val bouquet = bouquets.getOrNull(currentBouquetIndex) ?: return
        if (bouquet.channels.isEmpty()) return

        if (sideInBouquetHeader) {
            setBouquetHeaderFocused(false)
            val targetIdx = if (delta > 0) 0 else bouquet.channels.lastIndex
            focusedSideIndex = targetIdx
            focusInRecycler(recyclerView, targetIdx)
            if (useExtendedEpg) {
                updateSideEpgBox(targetIdx)
            }
            return
        }

        if (delta < 0 && focusedSideIndex == 0) {
            stopSideAutoScroll()
            setBouquetHeaderFocused(true)
            bouquetTitle.requestFocus()
            return
        }

        val nextIdx = (focusedSideIndex + delta + bouquet.channels.size) % bouquet.channels.size
        focusedSideIndex = nextIdx
        focusInRecycler(recyclerView, nextIdx)
        if (useExtendedEpg) {
            scheduleSideEpgBoxUpdate(nextIdx, 100L)
        }
    }

    private fun openEpgOverview() {
        if (bouquets.isEmpty()) {
            loadData()
            return
        }
        stopSideAutoScroll()
        hideOsd()
        sideOverlayContainer.visibility = View.GONE
        epgOverlay.visibility = View.VISIBLE
        focusedEpgIndex = currentChannelIndex
        pruneExpiredEpgInMemory()
        epgChannelAdapter.updateEpgOnly(epgMap)
        epgChannelAdapter.setActiveIndex(currentChannelIndex)
        focusInRecycler(epgChannelRecycler, currentChannelIndex)
        updateEpgDetailPane(currentChannelIndex)
        loadBouquetEpgFromCacheAndNetwork()
    }

    private fun focusInRecycler(rv: RecyclerView, index: Int) {
        val lm = rv.layoutManager as? LinearLayoutManager
        val firstVis = lm?.findFirstCompletelyVisibleItemPosition() ?: -1
        val lastVis = lm?.findLastCompletelyVisibleItemPosition() ?: -1
        if (index < firstVis || index > lastVis || firstVis == -1) {
            lm?.scrollToPositionWithOffset(index, dp(120))
        }
        val vh = rv.findViewHolderForAdapterPosition(index)
        if (vh != null) {
            vh.itemView.requestFocus()
        } else {
            rv.post {
                val target = if (rv === recyclerView && !sideInBouquetHeader) focusedSideIndex else index
                rv.findViewHolderForAdapterPosition(target)?.itemView?.requestFocus()
            }
        }
    }

    private fun updateOsdText() {
        val bouquet = bouquets.getOrNull(currentBouquetIndex) ?: return
        val channel = bouquet.channels.getOrNull(currentChannelIndex) ?: return
        val epg = epgMap[channel.sref]

        osdChannelName.text = "${currentChannelIndex + 1}. ${channel.name}"
        osdSatInfo.text = satLabel(satIp)
        osdCurrentTime.text = timeFmt.format(Date())

        val now = epg?.now
        if (now != null) {
            osdNowTitle.text = now.title
            val startStr = timeFmt.format(Date(now.beginSec * 1000L))
            val endStr = timeFmt.format(Date(now.endSec * 1000L))
            osdNowTime.text = "$startStr – $endStr"
            val yearLabel = resolveProductionYear(channel.sref, now)
            if (yearLabel != null) {
                osdYearText.text = yearLabel
                osdYearText.visibility = View.VISIBLE
            } else {
                osdYearText.text = ""
                osdYearText.visibility = View.GONE
            }
            osdProgress.progress = now.progress
            osdProgress.visibility = View.VISIBLE
        } else {
            osdNowTitle.text = "EPG není k dispozici"
            osdNowTime.text = ""
            osdYearText.text = ""
            osdYearText.visibility = View.GONE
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
            osdNextList.text = ""
            osdNextList.visibility = if (osdYearText.visibility == View.VISIBLE) View.INVISIBLE else View.GONE
        }
    }

    private fun isOsdOrDetailVisible(): Boolean {
        return osdPanel.visibility == View.VISIBLE || osdDetailPanel.visibility == View.VISIBLE
    }

    private fun hideOsd() {
        uiHandler.removeCallbacks(hideOsdRunnable)
        osdDetailScrollJob?.cancel()
        osdDetailAutoScrollPaused = false
        osdPanel.visibility = View.GONE
        osdDetailPanel.visibility = View.GONE
        osdShownAtMs = 0L
    }

    private fun showOsd() {
        osdDetailScrollJob?.cancel()
        osdDetailPanel.visibility = View.GONE
        updateOsdText()
        osdPanel.visibility = View.VISIBLE
        osdShownAtMs = System.currentTimeMillis()
        uiHandler.removeCallbacks(hideOsdRunnable)
        uiHandler.postDelayed(hideOsdRunnable, 6500L)
    }

    private fun updateOsdDetailText() {
        val bouquet = bouquets.getOrNull(currentBouquetIndex) ?: return
        val channel = bouquet.channels.getOrNull(currentChannelIndex) ?: return
        osdDetailChannel.text = "${currentChannelIndex + 1}. ${channel.name}   •   ${satLabel(satIp)}"
        val now = epgMap[channel.sref]?.now
        if (now != null) {
            val startStr = timeFmt.format(Date(now.beginSec * 1000L))
            val endStr = timeFmt.format(Date(now.endSec * 1000L))
            val yearLabel = resolveProductionYear(channel.sref, now)
            val yearSuffix = if (yearLabel != null) " $yearLabel" else ""
            osdDetailTitle.text = "${now.title}$yearSuffix  ($startStr – $endStr)"
            osdDetailText.text = if (now.description.isNotBlank()) {
                now.description
            } else {
                "Podrobný popis pořadu není v EPG k dispozici."
            }
        } else {
            osdDetailTitle.text = "EPG není k dispozici"
            osdDetailText.text = "Podrobný popis pořadu není v EPG k dispozici."
        }
    }

    private fun resetOsdDetailTimeout() {
        uiHandler.removeCallbacks(hideOsdRunnable)
        uiHandler.postDelayed(hideOsdRunnable, OSD_DETAIL_TIMEOUT_MS)
    }

    private fun updateOsdDetailHint() {
        if (!::osdDetailHint.isInitialized) return
        osdDetailHint.text = if (osdDetailAutoScrollPaused) {
            "Rolování zastaveno (OK spustit)  •  ▲▼ ruční posun  •  Exit / Zpět zavřít"
        } else {
            "OK zastavit rolování  •  ▲▼ ruční posun  •  Exit / Zpět zavřít"
        }
    }

    private fun stopOsdDetailAutoScroll() {
        osdDetailAutoScrollPaused = true
        osdDetailScrollJob?.cancel()
        updateOsdDetailHint()
    }

    private fun startOsdDetailAutoScroll(initialDelayMs: Long = 3000L) {
        osdDetailAutoScrollPaused = false
        updateOsdDetailHint()
        osdDetailScrollJob?.cancel()
        osdDetailScrollJob = scope.launch {
            delay(initialDelayMs)
            while (osdDetailPanel.visibility == View.VISIBLE && !osdDetailAutoScrollPaused) {
                val maxScroll = osdDetailText.height - osdDetailScroll.height
                if (maxScroll <= 4) break
                var y = osdDetailScroll.scrollY.coerceIn(0, maxScroll)
                if (y >= maxScroll) {
                    osdDetailScroll.scrollTo(0, 0)
                    delay(3000L)
                    if (osdDetailPanel.visibility != View.VISIBLE || osdDetailAutoScrollPaused) break
                    y = 0
                }
                while (y < maxScroll && osdDetailPanel.visibility == View.VISIBLE && !osdDetailAutoScrollPaused) {
                    y = (y + 2).coerceAtMost(maxScroll)
                    osdDetailScroll.scrollTo(0, y)
                    delay(55L)
                }
                if (osdDetailPanel.visibility == View.VISIBLE && !osdDetailAutoScrollPaused) {
                    delay(3000L)
                    if (osdDetailPanel.visibility == View.VISIBLE && !osdDetailAutoScrollPaused) {
                        osdDetailScroll.scrollTo(0, 0)
                        delay(3000L)
                    }
                }
            }
        }
    }

    private fun toggleOsdDetailAutoScroll() {
        resetOsdDetailTimeout()
        if (osdDetailAutoScrollPaused) {
            startOsdDetailAutoScroll(initialDelayMs = 250L)
        } else {
            stopOsdDetailAutoScroll()
        }
    }

    private fun scrollOsdDetailByPage(direction: Int) {
        stopOsdDetailAutoScroll()
        resetOsdDetailTimeout()
        val maxScroll = (osdDetailText.height - osdDetailScroll.height).coerceAtLeast(0)
        val pageStep = (osdDetailScroll.height - dp(20)).coerceAtLeast(dp(80))
        val targetY = (osdDetailScroll.scrollY + direction * pageStep).coerceIn(0, maxScroll)
        osdDetailScroll.smoothScrollTo(0, targetY)
    }

    private fun showOsdWithDetail() {
        osdDetailScrollJob?.cancel()
        updateOsdDetailText()
        // Hide bottom infobar and show fullscreen detail overlay
        osdPanel.visibility = View.GONE
        osdDetailPanel.visibility = View.VISIBLE
        osdDetailScroll.scrollTo(0, 0)
        resetOsdDetailTimeout()

        val ch = bouquets.getOrNull(currentBouquetIndex)?.channels?.getOrNull(currentChannelIndex)
        if (ch != null && epgMap[ch.sref]?.now?.description.isNullOrBlank()) {
            refreshCurrentChannelEpg(ch.sref)
        }

        startOsdDetailAutoScroll(initialDelayMs = 3000L)
    }

    private fun getCurrentVersionName(): String {
        return try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "2.34"
        } catch (_: Exception) {
            "2.34"
        }
    }

    private fun getCurrentVersionCode(): Long {
        return try {
            val info = packageManager.getPackageInfo(packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
        } catch (_: Exception) {
            45L
        }
    }

    private fun checkGithubUpdate() {
        showStatus("Kontroluji aktualizace na GitHubu...")
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val conn = (URL(GITHUB_LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 8000
                        readTimeout = 10000
                        setRequestProperty("Accept", "application/vnd.github+json")
                        setRequestProperty("User-Agent", "SatStreamTV")
                    }
                    try {
                        if (conn.responseCode != 200) {
                            throw RuntimeException("HTTP ${conn.responseCode}")
                        }
                        val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                        val json = JSONObject(body)
                        val tag = json.optString("tag_name", "").trim()
                        val relBody = json.optString("body", "")
                        val remoteCode = Regex("versionCode=(\\d+)").find(relBody)?.groupValues?.get(1)?.toLongOrNull() ?: -1L
                        val assets = json.optJSONArray("assets")
                        var apkUrl: String? = null
                        if (assets != null) {
                            for (i in 0 until assets.length()) {
                                val a = assets.getJSONObject(i)
                                val name = a.optString("name", "")
                                if (name.endsWith(".apk", ignoreCase = true)) {
                                    apkUrl = a.optString("browser_download_url", "")
                                    break
                                }
                            }
                        }
                        Triple(tag, remoteCode, apkUrl)
                    } finally {
                        conn.disconnect()
                    }
                }
                showStatus(null)
                val (tag, remoteCode, apkUrl) = result
                if (apkUrl.isNullOrBlank()) {
                    Toast.makeText(this@MainActivity, "Na GitHubu zatím není publikované APK", Toast.LENGTH_LONG).show()
                    return@launch
                }
                val localCode = getCurrentVersionCode()
                val localTag = "v${getCurrentVersionName()}"
                val isNewer = if (remoteCode > 0) remoteCode > localCode else tag != localTag

                val msg = if (isNewer) {
                    "K dispozici je nová verze $tag (aktuální: $localTag).\nChceš stáhnout a nainstalovat aktualizaci?"
                } else {
                    "Máš nejnovější verzi ($localTag).\nChceš přesto znovu stáhnout a přeinstalovat $tag?"
                }

                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Aktualizace z GitHubu")
                    .setMessage(msg)
                    .setPositiveButton("Stáhnout a instalovat") { _, _ ->
                        downloadAndInstallApk(apkUrl, tag)
                    }
                    .setNegativeButton("Zavřít", null)
                    .show()
            } catch (e: Exception) {
                showStatus(null)
                Toast.makeText(this@MainActivity, "Chyba kontroly GitHubu: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun downloadAndInstallApk(apkUrl: String, tag: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(this)
                .setTitle("Povolit instalaci aktualizací")
                .setMessage("Pro instalaci z GitHubu je potřeba jednou povolit 'Instalovat neznámé aplikace' pro SatStream TV. Otevřít nastavení?")
                .setPositiveButton("Otevřít nastavení") { _, _ ->
                    try {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:$packageName")
                        )
                        startActivity(intent)
                    } catch (_: Exception) {
                        Toast.makeText(this, "Otevři Nastavení -> Aplikace -> SatStream TV", Toast.LENGTH_LONG).show()
                    }
                }
                .setNegativeButton("Zrušit", null)
                .show()
            return
        }

        showStatus("Stahuji $tag ...")
        scope.launch {
            try {
                val apkFile = withContext(Dispatchers.IO) {
                    val outFile = File(cacheDir, "SatStreamTV-update.apk")
                    if (outFile.exists()) outFile.delete()
                    val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 10000
                        readTimeout = 30000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "SatStreamTV")
                    }
                    try {
                        if (conn.responseCode != 200) {
                            throw RuntimeException("HTTP ${conn.responseCode}")
                        }
                        val total = conn.contentLengthLong
                        var downloaded = 0L
                        var lastPct = -1
                        conn.inputStream.use { input ->
                            FileOutputStream(outFile).use { output ->
                                val buf = ByteArray(16384)
                                while (true) {
                                    val n = input.read(buf)
                                    if (n <= 0) break
                                    output.write(buf, 0, n)
                                    downloaded += n
                                    if (total > 0) {
                                        val pct = ((downloaded * 100L) / total).toInt()
                                        if (pct != lastPct && pct % 5 == 0) {
                                            lastPct = pct
                                            withContext(Dispatchers.Main) {
                                                showStatus("Stahuji $tag ... $pct %")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } finally {
                        conn.disconnect()
                    }
                    outFile
                }

                showStatus(null)
                val uri = FileProvider.getUriForFile(this@MainActivity, "$packageName.fileprovider", apkFile)
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(installIntent)
            } catch (e: Exception) {
                showStatus(null)
                Toast.makeText(this@MainActivity, "Chyba stahování: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun switchToSatellite(
        newIp: String,
        preferredChannelSref: String? = null,
        keepWarningBanner: Boolean = false
    ) {
        if (newIp.isBlank()) return
        tmdbLookupJob?.cancel()
        streamWatchdogJob?.cancel()
        streamVideoStarted = false
        stopSideAutoScroll()
        satIp = newIp.trim()
        currentPlayingSref = null
        lastWarnedRemoteSref = null
        if (!keepWarningBanner) {
            remoteWarningText.visibility = View.GONE
            uiHandler.removeCallbacks(hideWarningRunnable)
        }
        bouquets = emptyList()
        epgMap = mutableMapOf()
        sideOverlayContainer.visibility = View.GONE
        epgOverlay.visibility = View.GONE
        hideOsd()
        mediaPlayer.stop()
        loadData(
            preferredChannelSref = preferredChannelSref,
            keepWarningBanner = keepWarningBanner
        )
    }

    private fun showIpAndSettingsDialog() {
        closeSideOverlay()
        cancelOkLongPress()
        loadExternalTmdbKeyIfPresent()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }

        // 1) Clickable Satellite IP Selection (first in Menu)
        val quickLabel = TextView(this).apply {
            text = "Výběr satelitu (IP):"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(8))
        }
        container.addView(quickLabel)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(10))
        }

        var dialogRef: AlertDialog? = null

        val btnMarek = Button(this).apply {
            text = if (satIp == IP_MAREK) "● .110 Marek" else ".110 Marek"
            isAllCaps = false
            textSize = 15f
            setOnClickListener {
                dialogRef?.dismiss()
                switchToSatellite(IP_MAREK)
            }
        }
        val btnMarci = Button(this).apply {
            text = if (satIp == IP_MARCI) "● .130 Marci" else ".130 Marci"
            isAllCaps = false
            textSize = 15f
            setOnClickListener {
                dialogRef?.dismiss()
                switchToSatellite(IP_MARCI)
            }
        }
        btnRow.addView(btnMarek, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(8)
        })
        btnRow.addView(btnMarci, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(8)
        })
        container.addView(btnRow)

        // 2) Clickable Audio Track / Language Selection (right under IP)
        val tracks = mediaPlayer.audioTracks?.filter { it.id != -1 } ?: emptyList()
        val currentTrackName = tracks.firstOrNull { it.id == mediaPlayer.audioTrack }?.name ?: "Výchozí"
        val btnAudio = Button(this).apply {
            id = View.generateViewId()
            text = "Zvuková stopa (jazyk): $currentTrackName"
            isAllCaps = false
            textSize = 15f
            setOnClickListener {
                dialogRef?.dismiss()
                showAudioTrackPickerDialog()
            }
        }
        container.addView(
            btnAudio,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(12)
            }
        )

        val ipLabel = TextView(this).apply {
            text = "Jiná IP adresa (porty 80 a 8001 zůstávají stejné):"
            textSize = 14f
        }
        val zapCheck = CheckBox(this).apply {
            id = View.generateViewId()
            text = "Přepínat kanál na satelitu (Zap před streamem)"
            isChecked = useZap
            setPadding(0, dp(10), 0, dp(6))
        }
        val ipInput = EditText(this).apply {
            id = View.generateViewId()
            setText(satIp)
            setSelection(text.length)
            setSingleLine(true)
            nextFocusUpId = btnAudio.id
            nextFocusDownId = zapCheck.id
            setOnKeyListener { v, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN) {
                    when (keyCode) {
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                            imm?.hideSoftInputFromWindow(v.windowToken, 0)
                            zapCheck.requestFocus()
                            return@setOnKeyListener true
                        }
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                            imm?.hideSoftInputFromWindow(v.windowToken, 0)
                            btnAudio.requestFocus()
                            return@setOnKeyListener true
                        }
                    }
                }
                false
            }
        }

        val hwCheck = CheckBox(this).apply {
            text = "Hardwarový dekodér videa (vypni při zamrzání obrazu)"
            isChecked = useHwDecoder
            setPadding(0, dp(6), 0, dp(6))
        }

        val extEpgCheck = CheckBox(this).apply {
            text = "Rozšířené EPG (pořady vedle seznamu kanálů)"
            isChecked = useExtendedEpg
            setPadding(0, dp(6), 0, dp(6))
        }

        val detailEpgCheck = CheckBox(this).apply {
            text = "Zobrazit detail pořadu pod seznamem pořadů"
            isChecked = useEpgDetail
            setPadding(0, dp(6), 0, dp(6))
        }

        val autoSwitchRemoteCheck = CheckBox(this).apply {
            text = "Při ručním přepnutí na satelitu přepnout na druhý satelit"
            isChecked = useAutoSwitchOnRemote
            setPadding(0, dp(6), 0, dp(6))
        }

        val tuneOriginalOnBoxSwitchCheck = CheckBox(this).apply {
            text = "Při změně boxu přepnout na původní program"
            isChecked = useTuneOriginalOnBoxSwitch
            setPadding(0, dp(6), 0, dp(6))
        }

        val autoRestartOscamCheck = CheckBox(this).apply {
            text = "Restartovat OSCam, pokud stream nenajede do 6 s"
            isChecked = useAutoRestartOscam
            setPadding(0, dp(6), 0, dp(6))
        }

        val tmdbCheck = CheckBox(this).apply {
            id = View.generateViewId()
            text = "Dohledávat chybějící rok výroby přes TMDB"
            isChecked = useTmdbLookup
            setPadding(0, dp(6), 0, dp(6))
        }

        val tmdbLabel = TextView(this).apply {
            text = "TMDB API klíč (v3 nebo v4 token) – zdroj dat: TMDB:"
            textSize = 14f
            setPadding(0, dp(4), 0, dp(2))
        }

        // Default startup IP selector
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedDefaultIp = prefs.getString(KEY_DEFAULT_IP, DEFAULT_IP) ?: DEFAULT_IP

        val rbMarci = RadioButton(this).apply {
            id = View.generateViewId()
            text = ".130 Marci"
            setPadding(0, 0, dp(16), 0)
        }
        val rbMarek = RadioButton(this).apply {
            id = View.generateViewId()
            text = ".110 Marek"
        }

        val tmdbInput = EditText(this).apply {
            id = View.generateViewId()
            setText(tmdbApiKey)
            hint = "Vlož klíč z themoviedb.org (nebo soubor tmdb_key.txt)"
            setSelection(text.length)
            setSingleLine(true)
            nextFocusUpId = tmdbCheck.id
            nextFocusDownId = if (savedDefaultIp == IP_MAREK) rbMarek.id else rbMarci.id
            setOnKeyListener { v, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN) {
                    when (keyCode) {
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                            imm?.hideSoftInputFromWindow(v.windowToken, 0)
                            if (savedDefaultIp == IP_MAREK) rbMarek.requestFocus() else rbMarci.requestFocus()
                            return@setOnKeyListener true
                        }
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                            imm?.hideSoftInputFromWindow(v.windowToken, 0)
                            tmdbCheck.requestFocus()
                            return@setOnKeyListener true
                        }
                    }
                }
                false
            }
        }

        container.addView(ipLabel)
        container.addView(ipInput)
        container.addView(zapCheck)
        container.addView(hwCheck)
        container.addView(extEpgCheck)
        container.addView(detailEpgCheck)
        container.addView(autoSwitchRemoteCheck)
        container.addView(tuneOriginalOnBoxSwitchCheck)
        container.addView(autoRestartOscamCheck)
        container.addView(tmdbCheck)
        container.addView(tmdbLabel)
        container.addView(tmdbInput)

        val defIpLabel = TextView(this).apply {
            text = "Výchozí IP při spuštění aplikace:"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(10), 0, dp(4))
        }
        container.addView(defIpLabel)

        val defIpGroup = RadioGroup(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        defIpGroup.addView(rbMarci)
        defIpGroup.addView(rbMarek)
        defIpGroup.check(if (savedDefaultIp == IP_MAREK) rbMarek.id else rbMarci.id)
        container.addView(defIpGroup)

        val bufLabel = TextView(this).apply {
            text = "Buffer přehrávače (menší = rychlejší přepnutí):"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(10), 0, dp(4))
        }
        container.addView(bufLabel)

        val bufGroup = RadioGroup(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val rbBuf150 = RadioButton(this).apply {
            id = View.generateViewId()
            text = "150 ms"
            setPadding(0, 0, dp(10), 0)
        }
        val rbBuf200 = RadioButton(this).apply {
            id = View.generateViewId()
            text = "200 ms"
            setPadding(0, 0, dp(10), 0)
        }
        val rbBuf350 = RadioButton(this).apply {
            id = View.generateViewId()
            text = "350 ms"
            setPadding(0, 0, dp(10), 0)
        }
        val rbBuf600 = RadioButton(this).apply {
            id = View.generateViewId()
            text = "600 ms"
        }
        bufGroup.addView(rbBuf150)
        bufGroup.addView(rbBuf200)
        bufGroup.addView(rbBuf350)
        bufGroup.addView(rbBuf600)
        bufGroup.check(
            when (streamCacheMs) {
                150 -> rbBuf150.id
                350 -> rbBuf350.id
                600 -> rbBuf600.id
                else -> rbBuf200.id
            }
        )
        container.addView(bufGroup)

        val btnRefreshEpg = Button(this).apply {
            text = "Obnovit EPG nyní (aktualizace cache)"
            isAllCaps = false
            textSize = 15f
            setOnClickListener {
                dialogRef?.dismiss()
                Toast.makeText(this@MainActivity, "Stahuji čerstvé EPG ze satelitu...", Toast.LENGTH_SHORT).show()
                loadBouquetEpgFromCacheAndNetwork(forceRefresh = true)
            }
        }
        container.addView(
            btnRefreshEpg,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
            }
        )

        val currentVerName = getCurrentVersionName()
        val btnUpdate = Button(this).apply {
            text = "Aktualizovat z GitHubu (v$currentVerName)"
            isAllCaps = false
            textSize = 15f
            setOnClickListener {
                dialogRef?.dismiss()
                checkGithubUpdate()
            }
        }
        container.addView(
            btnUpdate,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
            }
        )

        val scrollWrapper = ScrollView(this).apply {
            addView(container)
        }

        dialogRef = AlertDialog.Builder(this)
            .setTitle("Menu – Satelit, Zvuk a Nastavení")
            .setView(scrollWrapper)
            .setPositiveButton("Uložit") { _, _ ->
                val newIp = ipInput.text.toString().trim()
                val newZap = zapCheck.isChecked
                val newHw = hwCheck.isChecked
                val newExtEpg = extEpgCheck.isChecked
                val newDetailEpg = detailEpgCheck.isChecked
                val newAutoSwitchRemote = autoSwitchRemoteCheck.isChecked
                val newTuneOriginalOnBoxSwitch = tuneOriginalOnBoxSwitchCheck.isChecked
                val newAutoRestartOscam = autoRestartOscamCheck.isChecked
                val newUseTmdbLookup = tmdbCheck.isChecked
                val newTmdbApiKey = tmdbInput.text.toString().trim()
                val chosenDefaultIp = if (defIpGroup.checkedRadioButtonId == rbMarek.id) IP_MAREK else IP_MARCI
                val chosenCacheMs = when (bufGroup.checkedRadioButtonId) {
                    rbBuf150.id -> 150
                    rbBuf350.id -> 350
                    rbBuf600.id -> 600
                    else -> 200
                }

                val ipChanged = newIp.isNotEmpty() && newIp != satIp
                val hwChanged = newHw != useHwDecoder
                val cacheChanged = chosenCacheMs != streamCacheMs
                val tmdbChanged = newTmdbApiKey != tmdbApiKey || newUseTmdbLookup != useTmdbLookup

                if (newIp.isNotEmpty()) satIp = newIp
                useZap = newZap
                useHwDecoder = newHw
                streamCacheMs = chosenCacheMs
                useExtendedEpg = newExtEpg
                useEpgDetail = newDetailEpg
                useAutoSwitchOnRemote = newAutoSwitchRemote
                useTuneOriginalOnBoxSwitch = newTuneOriginalOnBoxSwitch
                useAutoRestartOscam = newAutoRestartOscam
                useTmdbLookup = newUseTmdbLookup
                tmdbApiKey = newTmdbApiKey

                getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                    .putBoolean(KEY_ZAP, useZap)
                    .putBoolean(KEY_HW_DEC, useHwDecoder)
                    .putInt(KEY_STREAM_CACHE_MS, streamCacheMs)
                    .putBoolean(KEY_EXTENDED_EPG, useExtendedEpg)
                    .putBoolean(KEY_EPG_DETAIL, useEpgDetail)
                    .putBoolean(KEY_AUTO_SWITCH_REMOTE, useAutoSwitchOnRemote)
                    .putBoolean(KEY_TUNE_ORIGINAL_ON_BOX_SWITCH, useTuneOriginalOnBoxSwitch)
                    .putBoolean(KEY_AUTO_RESTART_OSCAM, useAutoRestartOscam)
                    .putBoolean(KEY_USE_TMDB_LOOKUP, useTmdbLookup)
                    .putString(KEY_TMDB_API_KEY, tmdbApiKey)
                    .apply()

                if (tmdbChanged) {
                    tmdbInvalidKeyNotified = false
                    clearExternalTmdbKeyFile()
                    if (useTmdbLookup && tmdbApiKey.isNotBlank()) {
                        epgYearMisses.clear()
                        scheduleSaveEpgYearsCache(800L)
                    } else {
                        tmdbLookupJob?.cancel()
                    }
                }

                closeSideOverlay()
                sideRightColumn.visibility = if (useExtendedEpg) View.VISIBLE else View.GONE
                sideEpgPanel.visibility = if (useExtendedEpg) View.VISIBLE else View.GONE
                sideDetailPanel.visibility = if (useExtendedEpg && useEpgDetail) View.VISIBLE else View.GONE
                epgOverlay.visibility = View.GONE
                if (hwChanged || cacheChanged) {
                    reinitVlc()
                }
                if (ipChanged) {
                    switchToSatellite(satIp)
                } else {
                    playCurrentChannel()
                    if (tmdbChanged && useTmdbLookup && tmdbApiKey.isNotBlank()) {
                        scheduleTmdbYearLookup(delayMs = TMDB_IDLE_DELAY_MS)
                    }
                }
            }
            .setNegativeButton("Zrušit", null)
            .create()

        dialogRef.show()
        if (satIp == IP_MAREK) {
            btnMarci.requestFocus()
        } else {
            btnMarek.requestFocus()
        }
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            stopSideAutoScroll()
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            if (okDownInPlayback) {
                uiHandler.removeCallbacks(okLongPressRunnable)
                val wasLong = okLongPressTriggered
                okDownInPlayback = false
                okLongPressTriggered = false
                if (!wasLong &&
                    sideOverlayContainer.visibility != View.VISIBLE &&
                    epgOverlay.visibility != View.VISIBLE &&
                    numberBuffer.isEmpty()
                ) {
                    if (osdDetailPanel.visibility == View.VISIBLE) {
                        toggleOsdDetailAutoScroll()
                    } else if (osdPanel.visibility == View.VISIBLE) {
                        if (System.currentTimeMillis() - osdShownAtMs <= OSD_DOUBLE_OK_WINDOW_MS) {
                            showOsdWithDetail()
                        } else {
                            hideOsd()
                        }
                    } else {
                        val chRef = bouquets.getOrNull(currentBouquetIndex)
                            ?.channels?.getOrNull(currentChannelIndex)?.sref
                        if (chRef != null) refreshCurrentChannelEpg(chRef)
                        showOsd()
                    }
                }
                return true
            }
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun handleStepBackWithoutExit() {
        when {
            epgOverlay.visibility == View.VISIBLE -> {
                epgOverlay.visibility = View.GONE
            }
            sideOverlayContainer.visibility == View.VISIBLE -> {
                if (sideInEpgPane) {
                    sideInEpgPane = false
                    val ch = bouquets.getOrNull(currentBouquetIndex)?.channels?.getOrNull(focusedSideIndex)
                    renderSideEpgList(if (ch != null) epgMap[ch.sref] else null)
                    focusInRecycler(recyclerView, focusedSideIndex)
                    resetSideInactivityTimer()
                } else {
                    closeSideOverlay()
                }
            }
            remoteWarningText.visibility == View.VISIBLE -> {
                remoteWarningText.visibility = View.GONE
            }
            numberBuffer.isNotEmpty() -> {
                uiHandler.removeCallbacks(commitNumberRunnable)
                numberBuffer.clear()
                numberInputText.visibility = View.GONE
            }
            isOsdOrDetailVisible() -> {
                hideOsd()
            }
            else -> {
                // Already at top-level playback: never exit the app
            }
        }
    }

    private fun jumpToFirstChannel() {
        val bouquet = bouquets.getOrNull(currentBouquetIndex) ?: return
        if (bouquet.channels.isEmpty()) return

        if (epgOverlay.visibility == View.VISIBLE) {
            focusedEpgIndex = 0
            focusInRecycler(epgChannelRecycler, 0)
            updateEpgDetailPane(0)
            return
        }

        if (sideOverlayContainer.visibility == View.VISIBLE) {
            stopSideAutoScroll()
            sideInEpgPane = false
            setBouquetHeaderFocused(false)
            focusedSideIndex = 0
            focusInRecycler(recyclerView, 0)
            if (useExtendedEpg) {
                updateSideEpgBox(0)
            }
            resetSideInactivityTimer()
            return
        }

        currentChannelIndex = 0
        playCurrentChannel()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val digit = when (keyCode) {
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> keyCode - KeyEvent.KEYCODE_0
            in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> keyCode - KeyEvent.KEYCODE_NUMPAD_0
            else -> -1
        }
        if (digit >= 0) {
            handleDigitKey(digit)
            return true
        }

        if (numberBuffer.isNotEmpty() &&
            (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)
        ) {
            commitNumberInput()
            return true
        }

        if (keyCode == KeyEvent.KEYCODE_PROG_GREEN || keyCode == KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK) {
            cycleAudioTrack()
            return true
        }

        if (keyCode == KeyEvent.KEYCODE_PROG_RED ||
            keyCode == KeyEvent.KEYCODE_MENU ||
            keyCode == KeyEvent.KEYCODE_SETTINGS
        ) {
            showIpAndSettingsDialog()
            return true
        }

        if (keyCode == KeyEvent.KEYCODE_PROG_YELLOW || keyCode == KeyEvent.KEYCODE_GUIDE) {
            if (epgOverlay.visibility == View.VISIBLE) {
                epgOverlay.visibility = View.GONE
            } else {
                openEpgOverview()
            }
            return true
        }

        // P+ / Escape acts as Exit / Step one level up without ever closing the app
        if (keyCode == KeyEvent.KEYCODE_PAGE_UP ||
            keyCode == KeyEvent.KEYCODE_CHANNEL_UP ||
            keyCode == KeyEvent.KEYCODE_ESCAPE
        ) {
            handleStepBackWithoutExit()
            return true
        }

        // P- jumps directly to position 1 (channel #1 in current bouquet)
        if (keyCode == KeyEvent.KEYCODE_PAGE_DOWN || keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN) {
            jumpToFirstChannel()
            return true
        }

        if (epgOverlay.visibility == View.VISIBLE) {
            return when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    switchBouquet(-1, forEpgOverlay = true)
                    true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    switchBouquet(1, forEpgOverlay = true)
                    true
                }
                KeyEvent.KEYCODE_BACK -> {
                    epgOverlay.visibility = View.GONE
                    true
                }
                else -> super.onKeyDown(keyCode, event)
            }
        }

        if (sideOverlayContainer.visibility == View.VISIBLE) {
            resetSideInactivityTimer()
            if (sideInEpgPane) {
                return when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (sideEpgEvents.isNotEmpty()) {
                            sideEpgSelectedIndex = (sideEpgSelectedIndex - 1 + sideEpgEvents.size) % sideEpgEvents.size
                            val ch = bouquets.getOrNull(currentBouquetIndex)?.channels?.getOrNull(focusedSideIndex)
                            renderSideEpgList(if (ch != null) epgMap[ch.sref] else null)
                        }
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (sideEpgEvents.isNotEmpty()) {
                            sideEpgSelectedIndex = (sideEpgSelectedIndex + 1) % sideEpgEvents.size
                            val ch = bouquets.getOrNull(currentBouquetIndex)?.channels?.getOrNull(focusedSideIndex)
                            renderSideEpgList(if (ch != null) epgMap[ch.sref] else null)
                        }
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        sideInEpgPane = false
                        val ch = bouquets.getOrNull(currentBouquetIndex)?.channels?.getOrNull(focusedSideIndex)
                        renderSideEpgList(if (ch != null) epgMap[ch.sref] else null)
                        focusInRecycler(recyclerView, focusedSideIndex)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        closeSideOverlay()
                        currentChannelIndex = focusedSideIndex
                        playCurrentChannel()
                        true
                    }
                    KeyEvent.KEYCODE_BACK -> {
                        closeSideOverlay()
                        true
                    }
                    else -> super.onKeyDown(keyCode, event)
                }
            }
            return when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (event == null || event.repeatCount == 0) {
                        moveSideSelection(-1)
                        sideScrollDelta = -1
                        uiHandler.removeCallbacks(sideScrollRepeatRunnable)
                        uiHandler.postDelayed(sideScrollRepeatRunnable, 280L)
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (event == null || event.repeatCount == 0) {
                        moveSideSelection(1)
                        sideScrollDelta = 1
                        uiHandler.removeCallbacks(sideScrollRepeatRunnable)
                        uiHandler.postDelayed(sideScrollRepeatRunnable, 280L)
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (sideInBouquetHeader) {
                        switchBouquet(1, forEpgOverlay = false, keepFocusOnBouquetHeader = true)
                    } else if (useExtendedEpg && sideEpgEvents.isNotEmpty()) {
                        stopSideAutoScroll()
                        sideInEpgPane = true
                        sideEpgSelectedIndex = 0
                        val ch = bouquets.getOrNull(currentBouquetIndex)?.channels?.getOrNull(focusedSideIndex)
                        renderSideEpgList(if (ch != null) epgMap[ch.sref] else null)
                    } else {
                        switchBouquet(1, forEpgOverlay = false)
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (sideInBouquetHeader) {
                        switchBouquet(-1, forEpgOverlay = false, keepFocusOnBouquetHeader = true)
                    } else {
                        switchBouquet(-1, forEpgOverlay = false)
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (sideInBouquetHeader) {
                        moveSideSelection(1)
                        true
                    } else {
                        super.onKeyDown(keyCode, event)
                    }
                }

                KeyEvent.KEYCODE_BACK -> {
                    closeSideOverlay()
                    true
                }
                else -> super.onKeyDown(keyCode, event)
            }
        }

        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (event == null || event.repeatCount == 0) {
                    okDownInPlayback = true
                    okLongPressTriggered = false
                    uiHandler.removeCallbacks(okLongPressRunnable)
                    uiHandler.postDelayed(okLongPressRunnable, OK_LONG_PRESS_MS)
                }
                true
            }
            KeyEvent.KEYCODE_INFO -> {
                if (isOsdOrDetailVisible()) {
                    hideOsd()
                } else {
                    val chRef = bouquets.getOrNull(currentBouquetIndex)
                        ?.channels?.getOrNull(currentChannelIndex)?.sref
                    if (chRef != null) refreshCurrentChannelEpg(chRef)
                    showOsd()
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (osdDetailPanel.visibility == View.VISIBLE) {
                    scrollOsdDetailByPage(-1)
                } else if (event == null || event.repeatCount == 0) {
                    openChannelList()
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (osdDetailPanel.visibility == View.VISIBLE) {
                    scrollOsdDetailByPage(1)
                } else if (event == null || event.repeatCount == 0) {
                    openChannelList()
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                switchChannel(-1)
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                switchChannel(1)
                true
            }
            KeyEvent.KEYCODE_BACK -> {
                if (remoteWarningText.visibility == View.VISIBLE) {
                    remoteWarningText.visibility = View.GONE
                    true
                } else if (numberBuffer.isNotEmpty()) {
                    uiHandler.removeCallbacks(commitNumberRunnable)
                    numberBuffer.clear()
                    numberInputText.visibility = View.GONE
                    true
                } else if (isOsdOrDetailVisible()) {
                    hideOsd()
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
        stopSideAutoScroll()
        cancelSideInactivityTimer()
        detailScrollJob?.cancel()
        cancelOkLongPress()
        uiHandler.removeCallbacks(channelSwitchDebounceRunnable)
        uiHandler.removeCallbacks(sideEpgUpdateDebounceRunnable)
        streamWatchdogJob?.cancel()
        playJob?.cancel()
        remoteMonitorJob?.cancel()
        tmdbLookupJob?.cancel()
        if (epgYearsDirty) {
            epgYearsSaveJob?.cancel()
            Thread { saveEpgYearsCacheToDisk() }.start()
        }
        mediaPlayer.stop()
    }

    override fun onStart() {
        super.onStart()
        if (bouquets.isNotEmpty()) {
            startRemoteSwitchMonitor()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopSideAutoScroll()
        cancelSideInactivityTimer()
        detailScrollJob?.cancel()
        tmdbLookupJob?.cancel()
        epgYearsSaveJob?.cancel()
        cancelOkLongPress()
        uiHandler.removeCallbacks(channelSwitchDebounceRunnable)
        uiHandler.removeCallbacks(sideEpgUpdateDebounceRunnable)
        uiHandler.removeCallbacks(hideOsdRunnable)
        uiHandler.removeCallbacks(hideWarningRunnable)
        uiHandler.removeCallbacks(commitNumberRunnable)
        scope.cancel()
        mediaPlayer.detachViews()
        mediaPlayer.release()
        libVLC.release()
    }

    private fun extractProductionYear(description: String): String? {
        if (description.isBlank()) return null
        val maxYear = maxValidYear
        val parenContents = PAREN_BLOCK_REGEX.findAll(description).map { it.groupValues[1].trim() }.toList()
        if (parenContents.isEmpty()) return null

        // Pass 1: exact (YYYY)
        for (inner in parenContents) {
            val match = EXACT_YEAR_REGEX.matchEntire(inner) ?: continue
            val year = match.groupValues[1].toIntOrNull() ?: continue
            if (year in 1900..maxYear) return "($year)"
        }

        // Pass 2: (Country, YYYY) or similar metadata inside parentheses, ignoring year ranges
        for (inner in parenContents) {
            if (inner.contains("roce", ignoreCase = true) || inner.contains("roku", ignoreCase = true)) continue
            if (YEAR_RANGE_REGEX.containsMatchIn(inner)) continue
            val match = YEAR_TOKEN_REGEX.find(inner) ?: continue
            val year = match.groupValues[1].toIntOrNull() ?: continue
            if (year in 1900..maxYear) return "($year)"
        }
        return null
    }

    private fun normalizeYearTitle(title: String): String {
        return WHITESPACE_REGEX.replace(title.trim().lowercase(Locale.ROOT), " ")
    }

    private fun yearSlotKey(sref: String, beginSec: Long): String = "$sref|$beginSec"

    private fun mergeEventPreservingDescription(incoming: EpgEvent?, existing: ChannelEpg?): EpgEvent? {
        if (incoming == null) return null
        if (existing == null) return incoming
        val candidates = mutableListOf<EpgEvent>()
        if (existing.now != null) candidates.add(existing.now)
        candidates.addAll(existing.nextList)

        val matched = candidates.firstOrNull { cand ->
            cand.beginSec == incoming.beginSec ||
                (cand.title.equals(incoming.title, ignoreCase = true) && abs(cand.beginSec - incoming.beginSec) <= 900L)
        } ?: return incoming

        if (matched.description.isBlank()) return incoming
        val incomingHasYear = extractProductionYear(incoming.description) != null
        val matchedHasYear = extractProductionYear(matched.description) != null
        val useMatchedDesc = incoming.description.isBlank() ||
            (!incomingHasYear && matchedHasYear) ||
            matched.description.length > incoming.description.length
        return if (useMatchedDesc) incoming.copy(description = matched.description) else incoming
    }

    private fun loadExternalTmdbKeyIfPresent() {
        val candidates = listOfNotNull(
            getExternalFilesDir(null)?.let { File(it, TMDB_KEY_EXTERNAL_FILE) },
            File(filesDir, TMDB_KEY_EXTERNAL_FILE)
        )
        for (f in candidates) {
            if (!f.exists() || !f.isFile) continue
            try {
                val fileKey = f.readText(Charsets.UTF_8)
                    .lineSequence()
                    .map { it.trim() }
                    .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                    ?: continue
                if (fileKey.length >= 16 && fileKey != tmdbApiKey) {
                    tmdbApiKey = fileKey
                    tmdbInvalidKeyNotified = false
                    getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                        .putString(KEY_TMDB_API_KEY, tmdbApiKey)
                        .apply()
                }
                break
            } catch (_: Exception) {
                // Ignore unreadable external file
            }
        }
    }

    private fun clearExternalTmdbKeyFile() {
        val candidates = listOfNotNull(
            getExternalFilesDir(null)?.let { File(it, TMDB_KEY_EXTERNAL_FILE) },
            File(filesDir, TMDB_KEY_EXTERNAL_FILE)
        )
        for (f in candidates) {
            try {
                if (f.exists()) f.delete()
            } catch (_: Exception) {
                // Non-fatal
            }
        }
    }

    private fun cleanTitleForTmdb(rawTitle: String): String {
        var s = rawTitle.trim()
        while (true) {
            val prev = s
            s = TRAILING_BROADCAST_SUFFIX_REGEX.replace(s, "").trim()
            s = TRAILING_EPG_TAG_REGEX.replace(s, "").trim()
            if (s == prev) break
        }
        return WHITESPACE_REGEX.replace(s, " ").trim()
    }

    private fun stripTrailingRomanSeason(cleanedTitle: String): String? {
        val match = TRAILING_ROMAN_SEASON_REGEX.find(cleanedTitle) ?: return null
        val base = cleanedTitle.substring(0, match.range.first).trimEnd(' ', '-', '–', '—', ':', '.')
        return if (base.length >= 3) base else null
    }

    private fun foldForCompare(text: String): String {
        val nfd = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        val noMarks = COMBINING_MARKS_REGEX.replace(nfd, "")
        val alnum = NON_ALNUM_REGEX.replace(noMarks, " ")
        return WHITESPACE_REGEX.replace(alnum, " ").trim()
    }

    private fun shouldSkipTmdbLookup(cleanedTitle: String): Boolean {
        if (cleanedTitle.length < 2) return true
        val folded = foldForCompare(cleanedTitle)
        if (folded.length < 2) return true
        if (folded.all { it.isDigit() || it == ' ' }) return true
        if (folded in TMDB_SKIP_EXACT) return true
        if (TMDB_SKIP_PREFIXES.any { folded.startsWith(it) }) return true
        return false
    }

    private fun pruneExpiredEpgYearsInMemory(): Boolean {
        val nowSec = System.currentTimeMillis() / 1000L
        var removed = false
        val slotIter = epgYearBySlot.entries.iterator()
        while (slotIter.hasNext()) {
            if (slotIter.next().value.endSec <= nowSec) {
                slotIter.remove()
                removed = true
            }
        }
        val titleIter = epgYearByTitle.entries.iterator()
        while (titleIter.hasNext()) {
            if (titleIter.next().value.endSec <= nowSec) {
                titleIter.remove()
                removed = true
            }
        }
        val missIter = epgYearMisses.entries.iterator()
        while (missIter.hasNext()) {
            if (missIter.next().value <= nowSec) {
                missIter.remove()
                removed = true
            }
        }
        return removed
    }

    private fun loadEpgYearsCacheFromDisk() {
        val file = File(filesDir, EPG_YEARS_CACHE_FILE)
        if (!file.exists()) return
        val nowSec = System.currentTimeMillis() / 1000L
        var hadExpired = false
        try {
            val text = synchronized(epgYearsLock) { file.readText(Charsets.UTF_8) }
            if (text.isBlank()) return
            val root = JSONObject(text)
            val slotsObj = root.optJSONObject("slots")
            if (slotsObj != null) {
                val keys = slotsObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val item = slotsObj.optJSONObject(key) ?: continue
                    val year = item.optString("y", "")
                    val endSec = item.optLong("e", 0L)
                    if (year.isNotBlank() && endSec > nowSec) {
                        epgYearBySlot[key] = CachedYearEntry(year, endSec)
                    } else {
                        hadExpired = true
                    }
                }
            }
            val titlesObj = root.optJSONObject("titles")
            if (titlesObj != null) {
                val keys = titlesObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val item = titlesObj.optJSONObject(key) ?: continue
                    val year = item.optString("y", "")
                    val endSec = item.optLong("e", 0L)
                    if (year.isNotBlank() && endSec > nowSec) {
                        epgYearByTitle[key] = CachedYearEntry(year, endSec)
                    } else {
                        hadExpired = true
                    }
                }
            }
            val missesObj = root.optJSONObject("misses")
            if (missesObj != null) {
                val keys = missesObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val endSec = missesObj.optLong(key, 0L)
                    if (endSec > nowSec) {
                        epgYearMisses[key] = endSec
                    } else {
                        hadExpired = true
                    }
                }
            }
            if (hadExpired) {
                scheduleSaveEpgYearsCache(1500L)
            }
        } catch (_: Exception) {
            // Ignore corrupted cache; it will be rebuilt from EPG
        }
    }

    private fun saveEpgYearsCacheToDisk() {
        try {
            synchronized(epgYearsLock) {
                pruneExpiredEpgYearsInMemory()
                val root = JSONObject()
                val slotsObj = JSONObject()
                for ((key, entry) in epgYearBySlot) {
                    val obj = JSONObject()
                    obj.put("y", entry.year)
                    obj.put("e", entry.endSec)
                    slotsObj.put(key, obj)
                }
                val titlesObj = JSONObject()
                for ((key, entry) in epgYearByTitle) {
                    val obj = JSONObject()
                    obj.put("y", entry.year)
                    obj.put("e", entry.endSec)
                    titlesObj.put(key, obj)
                }
                val missesObj = JSONObject()
                for ((key, endSec) in epgYearMisses) {
                    missesObj.put(key, endSec)
                }
                root.put("slots", slotsObj)
                root.put("titles", titlesObj)
                root.put("misses", missesObj)

                val target = File(filesDir, EPG_YEARS_CACHE_FILE)
                val tmp = File(filesDir, "$EPG_YEARS_CACHE_FILE.tmp")
                tmp.writeText(root.toString(), Charsets.UTF_8)
                if (!tmp.renameTo(target)) {
                    target.writeText(root.toString(), Charsets.UTF_8)
                    tmp.delete()
                }
                epgYearsDirty = false
            }
        } catch (_: Exception) {
            // Non-fatal
        }
    }

    private fun scheduleSaveEpgYearsCache(delayMs: Long = 500L) {
        epgYearsDirty = true
        uiHandler.post {
            epgYearsSaveJob?.cancel()
            epgYearsSaveJob = scope.launch {
                delay(delayMs)
                withContext(Dispatchers.IO) {
                    saveEpgYearsCacheToDisk()
                }
            }
        }
    }

    private fun recordProductionYear(sref: String, ev: EpgEvent, yearLabel: String): Boolean {
        val nowSec = System.currentTimeMillis() / 1000L
        if (ev.endSec <= nowSec) return false
        var changed = false

        val slotKey = yearSlotKey(sref, ev.beginSec)
        val prevSlot = epgYearBySlot[slotKey]
        if (prevSlot == null || prevSlot.year != yearLabel || ev.endSec > prevSlot.endSec) {
            epgYearBySlot[slotKey] = CachedYearEntry(yearLabel, maxOf(ev.endSec, prevSlot?.endSec ?: 0L))
            changed = true
        }

        val normTitle = normalizeYearTitle(ev.title)
        if (normTitle.length >= 3) {
            val prevTitle = epgYearByTitle[normTitle]
            val mergedEnd = maxOf(ev.endSec, prevTitle?.endSec ?: 0L)
            if (prevTitle == null || prevTitle.year != yearLabel || mergedEnd > prevTitle.endSec) {
                epgYearByTitle[normTitle] = CachedYearEntry(yearLabel, mergedEnd)
                changed = true
            }
        }

        val cleanNorm = normalizeYearTitle(cleanTitleForTmdb(ev.title))
        if (cleanNorm.length >= 3) {
            epgYearMisses.remove(cleanNorm)
            if (cleanNorm != normTitle) {
                val prevClean = epgYearByTitle[cleanNorm]
                val mergedCleanEnd = maxOf(ev.endSec, prevClean?.endSec ?: 0L)
                if (prevClean == null || prevClean.year != yearLabel || mergedCleanEnd > prevClean.endSec) {
                    epgYearByTitle[cleanNorm] = CachedYearEntry(yearLabel, mergedCleanEnd)
                    changed = true
                }
            }
        }
        return changed
    }

    private fun harvestYearsFromChannelEpg(sref: String, chEpg: ChannelEpg, persist: Boolean = true): Boolean {
        val nowSec = System.currentTimeMillis() / 1000L
        var changed = false
        val allEvents = mutableListOf<EpgEvent>()
        if (chEpg.now != null) allEvents.add(chEpg.now)
        allEvents.addAll(chEpg.nextList)
        for (ev in allEvents) {
            if (ev.endSec <= nowSec) continue
            val year = extractProductionYear(ev.description) ?: continue
            if (recordProductionYear(sref, ev, year)) {
                changed = true
            }
        }
        if (changed && persist) {
            scheduleSaveEpgYearsCache()
        }
        return changed
    }

    private fun harvestYearsFromEpgMap(map: Map<String, ChannelEpg>) {
        var changed = false
        for ((sref, chEpg) in map) {
            if (harvestYearsFromChannelEpg(sref, chEpg, persist = false)) {
                changed = true
            }
        }
        if (changed) {
            scheduleSaveEpgYearsCache()
        }
    }

    private fun resolveProductionYear(sref: String, ev: EpgEvent): String? {
        val extracted = extractProductionYear(ev.description)
        if (extracted != null) {
            if (recordProductionYear(sref, ev, extracted)) {
                scheduleSaveEpgYearsCache()
            }
            return extracted
        }
        val nowSec = System.currentTimeMillis() / 1000L
        val bySlot = epgYearBySlot[yearSlotKey(sref, ev.beginSec)]
        if (bySlot != null && bySlot.endSec > nowSec) {
            return bySlot.year
        }
        val normTitle = normalizeYearTitle(ev.title)
        if (normTitle.length >= 3) {
            val byTitle = epgYearByTitle[normTitle]
            if (byTitle != null && byTitle.endSec > nowSec) {
                return byTitle.year
            }
        }
        val cleanNorm = normalizeYearTitle(cleanTitleForTmdb(ev.title))
        if (cleanNorm.length >= 3 && cleanNorm != normTitle) {
            val byClean = epgYearByTitle[cleanNorm]
            if (byClean != null && byClean.endSec > nowSec) {
                return byClean.year
            }
        }
        return null
    }

    private fun queryTmdbSingleQuery(queryText: String, apiKey: String): TmdbLookupResult {
        val encoded = URLEncoder.encode(queryText, "UTF-8")
        val isBearer = apiKey.startsWith("eyJ") || apiKey.length > 45
        val urlStr = if (isBearer) {
            "$TMDB_SEARCH_MULTI_URL?language=cs-CZ&include_adult=false&query=$encoded"
        } else {
            val encodedKey = URLEncoder.encode(apiKey, "UTF-8")
            "$TMDB_SEARCH_MULTI_URL?api_key=$encodedKey&language=cs-CZ&include_adult=false&query=$encoded"
        }

        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5000
            readTimeout = 6000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "SatStreamTV")
            if (isBearer) {
                setRequestProperty("Authorization", "Bearer $apiKey")
            }
        }

        return try {
            val code = conn.responseCode
            if (code == 401 || code == 403) {
                return TmdbLookupResult(TmdbStatus.INVALID_KEY)
            }
            if (code == 429 || code >= 500) {
                return TmdbLookupResult(TmdbStatus.NETWORK_ERROR)
            }
            if (code !in 200..299) {
                return TmdbLookupResult(TmdbStatus.NOT_FOUND)
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val results = JSONObject(body).optJSONArray("results")
                ?: return TmdbLookupResult(TmdbStatus.NOT_FOUND)

            val maxYear = maxValidYear
            val foldedQuery = foldForCompare(queryText)
            val queryTokens = foldedQuery.split(" ").filter { it.length >= 3 }.toSet()

            var bestTier = 0
            var bestPop = -1.0
            var bestYear: Int? = null

            val limit = minOf(results.length(), 10)
            for (i in 0 until limit) {
                val item = results.optJSONObject(i) ?: continue
                val mediaType = item.optString("media_type", "")
                if (mediaType != "movie" && mediaType != "tv") continue

                val dateStr = if (mediaType == "movie") {
                    item.optString("release_date", "")
                } else {
                    item.optString("first_air_date", "")
                }
                if (dateStr.length < 4) continue
                val year = dateStr.substring(0, 4).toIntOrNull() ?: continue
                if (year !in 1900..maxYear) continue

                val title1 = if (mediaType == "movie") item.optString("title", "") else item.optString("name", "")
                val title2 = if (mediaType == "movie") item.optString("original_title", "") else item.optString("original_name", "")
                val f1 = foldForCompare(title1)
                val f2 = foldForCompare(title2)
                val pop = item.optDouble("popularity", 0.0)

                val tier = when {
                    f1 == foldedQuery || f2 == foldedQuery -> 3
                    (f1.isNotEmpty() && (f1.startsWith("$foldedQuery ") || foldedQuery.startsWith("$f1 "))) ||
                        (f2.isNotEmpty() && (f2.startsWith("$foldedQuery ") || foldedQuery.startsWith("$f2 "))) -> 2
                    queryTokens.isNotEmpty() && (
                        queryTokens.any { tok -> f1.contains(tok) || f2.contains(tok) }
                        ) -> 1
                    foldedQuery.length <= 3 && (f1.contains(foldedQuery) || f2.contains(foldedQuery)) -> 1
                    else -> 0
                }

                if (tier > bestTier || (tier == bestTier && tier > 0 && pop > bestPop)) {
                    bestTier = tier
                    bestPop = pop
                    bestYear = year
                }
            }

            if (bestYear != null) {
                TmdbLookupResult(TmdbStatus.FOUND, "($bestYear)")
            } else {
                TmdbLookupResult(TmdbStatus.NOT_FOUND)
            }
        } catch (_: Exception) {
            TmdbLookupResult(TmdbStatus.NETWORK_ERROR)
        } finally {
            conn.disconnect()
        }
    }

    private fun queryTmdbProductionYear(cleanedTitle: String, apiKey: String): TmdbLookupResult {
        val primary = queryTmdbSingleQuery(cleanedTitle, apiKey)
        if (primary.status != TmdbStatus.NOT_FOUND) return primary
        val fallbackTitle = stripTrailingRomanSeason(cleanedTitle) ?: return primary
        return queryTmdbSingleQuery(fallbackTitle, apiKey)
    }

    private fun resetTmdbIdleTimer() {
        tmdbLookupJob?.cancel()
        if (useTmdbLookup && tmdbApiKey.isNotBlank() && bouquets.isNotEmpty()) {
            scheduleTmdbYearLookup(delayMs = TMDB_IDLE_DELAY_MS)
        }
    }

    private fun scheduleTmdbYearLookup(delayMs: Long = TMDB_IDLE_DELAY_MS) {
        if (!useTmdbLookup || tmdbApiKey.isBlank()) return
        val bouquet = bouquets.getOrNull(currentBouquetIndex) ?: return
        val targetBouquetSref = bouquet.sref
        val apiKeySnapshot = tmdbApiKey

        tmdbLookupJob?.cancel()
        tmdbLookupJob = scope.launch {
            if (delayMs > 0L) delay(delayMs)
            if (!isActive || !useTmdbLookup || tmdbApiKey != apiKeySnapshot) return@launch
            if (bouquets.getOrNull(currentBouquetIndex)?.sref != targetBouquetSref) return@launch
            if (sideOverlayContainer.visibility == View.VISIBLE) return@launch

            val nowSec = System.currentTimeMillis() / 1000L
            val sessionDeadlineMs = System.currentTimeMillis() + TMDB_MAX_SESSION_MS

            // Build prioritized unique lookup list: currently running shows first, then immediate next shows
            val pendingByCleanNorm = LinkedHashMap<String, PendingTmdbShow>()

            fun enqueueEvent(sref: String, ev: EpgEvent) {
                if (ev.endSec <= nowSec) return
                if (resolveProductionYear(sref, ev) != null) return
                val cleaned = cleanTitleForTmdb(ev.title)
                if (shouldSkipTmdbLookup(cleaned)) return
                val cleanNorm = normalizeYearTitle(cleaned)
                if (cleanNorm.length < 2) return
                val missUntil = epgYearMisses[cleanNorm]
                if (missUntil != null && missUntil > nowSec) return

                val existing = pendingByCleanNorm[cleanNorm]
                if (existing != null) {
                    existing.events.add(Pair(sref, ev))
                    if (ev.endSec > existing.maxEndSec) existing.maxEndSec = ev.endSec
                } else {
                    pendingByCleanNorm[cleanNorm] = PendingTmdbShow(
                        cleanTitle = cleaned,
                        cleanNorm = cleanNorm,
                        events = mutableListOf(Pair(sref, ev)),
                        maxEndSec = ev.endSec
                    )
                }
            }

            // Priority 1: currently running shows in active bouquet
            for (ch in bouquet.channels) {
                val nowEv = epgMap[ch.sref]?.now ?: continue
                enqueueEvent(ch.sref, nowEv)
            }

            // Priority 2: next 2 upcoming shows on each channel
            for (ch in bouquet.channels) {
                for (nextEv in epgMap[ch.sref]?.nextList.orEmpty().take(2)) {
                    enqueueEvent(ch.sref, nextEv)
                }
            }

            if (pendingByCleanNorm.isEmpty()) return@launch

            val queue = pendingByCleanNorm.values.take(TMDB_MAX_LOOKUPS_PER_PASS)
            var anyFound = false
            var anyCacheMutation = false

            try {
                for ((idx, item) in queue.withIndex()) {
                    if (!isActive || !useTmdbLookup || tmdbApiKey != apiKeySnapshot) break
                    if (bouquets.getOrNull(currentBouquetIndex)?.sref != targetBouquetSref) break
                    if (sideOverlayContainer.visibility == View.VISIBLE) break
                    if (System.currentTimeMillis() >= sessionDeadlineMs) break

                    val result = withContext(Dispatchers.IO) {
                        queryTmdbProductionYear(item.cleanTitle, apiKeySnapshot)
                    }

                    when (result.status) {
                        TmdbStatus.FOUND -> {
                            val yearLabel = result.year
                            if (!yearLabel.isNullOrBlank()) {
                                for ((sref, ev) in item.events) {
                                    if (recordProductionYear(sref, ev, yearLabel)) {
                                        anyCacheMutation = true
                                    }
                                }
                                anyFound = true
                            }
                        }
                        TmdbStatus.NOT_FOUND -> {
                            epgYearMisses[item.cleanNorm] = item.maxEndSec
                            anyCacheMutation = true
                        }
                        TmdbStatus.INVALID_KEY -> {
                            if (!tmdbInvalidKeyNotified) {
                                tmdbInvalidKeyNotified = true
                                Toast.makeText(
                                    this@MainActivity,
                                    "TMDB: neplatný API klíč (zkontroluj v Menu)",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                            break
                        }
                        TmdbStatus.NETWORK_ERROR -> {
                            delay(1200L)
                        }
                    }

                    if (idx + 1 < queue.size) {
                        delay(220L)
                    }
                }
            } finally {
                if (anyFound) {
                    adapter.updateEpgOnly(epgMap)
                    updateOsdText()
                }
                if (anyCacheMutation) {
                    scheduleSaveEpgYearsCache(600L)
                }
            }
        }
    }

    // Side Channel List Adapter
    private inner class ChannelAdapter(
        private val onSelect: (Int) -> Unit,
        private val onFocus: (Int) -> Unit
    ) : RecyclerView.Adapter<ChannelAdapter.VH>() {

        private var items: List<Channel> = emptyList()
        private var epg: Map<String, ChannelEpg> = emptyMap()
        private var playingIndex: Int = -1

        init {
            setHasStableIds(true)
        }

        override fun getItemId(position: Int): Long = items[position].sref.hashCode().toLong()

        fun setChannels(newItems: List<Channel>, newEpg: Map<String, ChannelEpg>, activeIndex: Int) {
            items = newItems
            epg = newEpg
            playingIndex = activeIndex
            notifyDataSetChanged()
        }

        fun updateEpgOnly(newEpg: Map<String, ChannelEpg>) {
            epg = newEpg
            if (items.isNotEmpty()) {
                notifyItemRangeChanged(0, items.size, "epg")
            }
        }

        fun setActiveIndex(activeIndex: Int) {
            val old = playingIndex
            playingIndex = activeIndex
            if (old in items.indices) notifyItemChanged(old, "active")
            if (playingIndex in items.indices) notifyItemChanged(playingIndex, "active")
        }

        inner class VH(
            val container: LinearLayout,
            val title: TextView,
            val endTimeText: TextView,
            val epgText: TextView,
            val yearText: TextView,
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

            val topRow = LinearLayout(parent.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val title = TextView(parent.context).apply {
                setTextColor(Color.WHITE)
                textSize = 17f
                setTypeface(null, Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val endTimeText = TextView(parent.context).apply {
                setTextColor(0xFFFFD54F.toInt())
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(8), 0, 0, 0)
                maxLines = 1
            }
            topRow.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            topRow.addView(endTimeText)

            val epgRow = LinearLayout(parent.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val epgText = TextView(parent.context).apply {
                setTextColor(0xFFCFD8DC.toInt())
                textSize = 13f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val yearText = TextView(parent.context).apply {
                setTextColor(Color.WHITE)
                textSize = 13f
                gravity = Gravity.END
                setPadding(dp(8), 0, 0, 0)
                maxLines = 1
                visibility = View.GONE
            }
            epgRow.addView(epgText, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            epgRow.addView(yearText)

            val bar = ProgressBar(parent.context, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
            }

            box.addView(topRow)
            box.addView(epgRow)
            box.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(4)).apply {
                topMargin = dp(3)
            })

            return VH(box, title, endTimeText, epgText, yearText, bar)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            bindContent(holder, position)
            holder.container.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onSelect(pos)
                }
            }
            holder.container.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    val pos = holder.bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION) {
                        onFocus(pos)
                    }
                }
            }
            if (position == focusedSideIndex &&
                sideOverlayContainer.visibility == View.VISIBLE &&
                !sideInBouquetHeader &&
                !sideInEpgPane &&
                !holder.container.hasFocus()
            ) {
                holder.container.requestFocus()
            }
        }

        override fun onBindViewHolder(holder: VH, position: Int, payloads: MutableList<Any>) {
            if (payloads.isEmpty()) {
                onBindViewHolder(holder, position)
            } else {
                bindContent(holder, position)
            }
        }

        private fun bindContent(holder: VH, position: Int) {
            val ch = items[position]
            val prefix = if (position == playingIndex) "▶ " else ""
            holder.title.text = "$prefix${position + 1}. ${ch.name}"

            val nowEv = epg[ch.sref]?.now
            if (nowEv != null) {
                holder.endTimeText.text = "${timeFmt.format(Date(nowEv.beginSec * 1000L))} - ${timeFmt.format(Date(nowEv.endSec * 1000L))}"
                holder.endTimeText.visibility = View.VISIBLE
                holder.epgText.text = nowEv.title
                val yearLabel = resolveProductionYear(ch.sref, nowEv)
                if (yearLabel != null) {
                    holder.yearText.text = yearLabel
                    holder.yearText.visibility = View.VISIBLE
                } else {
                    holder.yearText.text = ""
                    holder.yearText.visibility = View.GONE
                }
                holder.bar.progress = nowEv.progress
                holder.bar.visibility = View.VISIBLE
            } else {
                holder.endTimeText.text = ""
                holder.endTimeText.visibility = View.GONE
                holder.epgText.text = ""
                holder.yearText.text = ""
                holder.yearText.visibility = View.GONE
                holder.bar.visibility = View.GONE
            }
        }

        override fun getItemCount(): Int = items.size
    }

    // Left-Column Channel Adapter for Two-Column EPG Overview
    private inner class EpgChannelAdapter(
        private val onSelect: (Int) -> Unit,
        private val onFocus: (Int) -> Unit
    ) : RecyclerView.Adapter<EpgChannelAdapter.VH>() {

        private var items: List<Channel> = emptyList()
        private var epg: Map<String, ChannelEpg> = emptyMap()
        private var playingIndex: Int = -1

        init {
            setHasStableIds(true)
        }

        override fun getItemId(position: Int): Long = items[position].sref.hashCode().toLong()

        fun setChannels(newItems: List<Channel>, newEpg: Map<String, ChannelEpg>, activeIndex: Int) {
            items = newItems
            epg = newEpg
            playingIndex = activeIndex
            notifyDataSetChanged()
        }

        fun updateEpgOnly(newEpg: Map<String, ChannelEpg>) {
            epg = newEpg
            if (items.isNotEmpty()) {
                notifyItemRangeChanged(0, items.size, "epg")
            }
        }

        fun setActiveIndex(activeIndex: Int) {
            val old = playingIndex
            playingIndex = activeIndex
            if (old in items.indices) notifyItemChanged(old, "active")
            if (playingIndex in items.indices) notifyItemChanged(playingIndex, "active")
        }

        inner class VH(
            val container: LinearLayout,
            val title: TextView,
            val bar: ProgressBar
        ) : RecyclerView.ViewHolder(container)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val focusedBg = GradientDrawable().apply {
                setColor(0xFF1565C0.toInt())
                cornerRadius = dp(7).toFloat()
            }
            val normalBg = GradientDrawable().apply {
                setColor(0xFF121821.toInt())
                cornerRadius = dp(7).toFloat()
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
                setPadding(dp(12), dp(9), dp(12), dp(9))
                layoutParams = RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT,
                    RecyclerView.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(5)
                }
            }

            val title = TextView(parent.context).apply {
                setTextColor(Color.WHITE)
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val bar = ProgressBar(parent.context, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
            }

            box.addView(title)
            box.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(3)).apply {
                topMargin = dp(4)
            })

            return VH(box, title, bar)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            bindContent(holder, position)
            holder.container.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onSelect(pos)
                }
            }
            holder.container.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    val pos = holder.bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION) {
                        onFocus(pos)
                    }
                }
            }
        }

        override fun onBindViewHolder(holder: VH, position: Int, payloads: MutableList<Any>) {
            if (payloads.isEmpty()) {
                onBindViewHolder(holder, position)
            } else {
                bindContent(holder, position)
            }
        }

        private fun bindContent(holder: VH, position: Int) {
            val ch = items[position]
            val prefix = if (position == playingIndex) "▶ " else ""
            holder.title.text = "$prefix${position + 1}. ${ch.name}"

            val nowEv = epg[ch.sref]?.now
            if (nowEv != null) {
                holder.bar.progress = nowEv.progress
                holder.bar.visibility = View.VISIBLE
            } else {
                holder.bar.visibility = View.GONE
            }
        }

        override fun getItemCount(): Int = items.size
    }
}
