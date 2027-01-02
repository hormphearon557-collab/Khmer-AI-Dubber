package com.khmer.dub

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.media.*
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.InputType
import android.text.TextUtils
import android.util.Base64
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sqrt

enum class CharacterType(
    val code: String,
    val badge: String,
    val menuLabel: String,
    val voiceName: String,
    val basePitchPct: Int,
    val baseRatePct: Int,
    val baseVolumePct: Int,
    val ttsPitch: Float,
    val ttsRate: Float,
    val chipColorHex: String
) {
    MALE(
        code = "MALE",
        badge = "👨 ប្រុស",
        menuLabel = "👨 ប្រុស (Piseth — ធម្មតា)",
        voiceName = "km-KH-PisethNeural",
        basePitchPct = 0,
        baseRatePct = 0,
        baseVolumePct = 0,
        ttsPitch = 0.85f,
        ttsRate = 0.98f,
        chipColorHex = "#1E3A5F"
    ),
    BOSS_MALE(
        code = "BOSS_MALE",
        badge = "😎 បងធំ",
        menuLabel = "😎 បងធំ/គំហក (Piseth — ធ្ងន់មាំ & ឮខ្លាំង)",
        voiceName = "km-KH-PisethNeural",
        basePitchPct = -10,
        baseRatePct = 8,
        baseVolumePct = 30,
        ttsPitch = 0.72f,
        ttsRate = 1.08f,
        chipColorHex = "#7C2D12"
    ),
    FEMALE(
        code = "FEMALE",
        badge = "👩 ស្រី",
        menuLabel = "👩 ស្រី (Sreymom — ធម្មតា)",
        voiceName = "km-KH-SreymomNeural",
        basePitchPct = 0,
        baseRatePct = 0,
        baseVolumePct = 0,
        ttsPitch = 1.12f,
        ttsRate = 1.00f,
        chipColorHex = "#581C87"
    ),
    SCREAM_FEMALE(
        code = "SCREAM_FEMALE",
        badge = "😱 ស្រីស្រែក",
        menuLabel = "😱 ស្រីស្រែក/ខឹង (Sreymom — ខ្ពស់ & ឮខ្លាំង)",
        voiceName = "km-KH-SreymomNeural",
        basePitchPct = 12,
        baseRatePct = 10,
        baseVolumePct = 25,
        ttsPitch = 1.30f,
        ttsRate = 1.12f,
        chipColorHex = "#831843"
    ),
    CHILD(
        code = "CHILD",
        badge = "🧒 ក្មេង",
        menuLabel = "🧒 ក្មេង (Sreymom — ស្រួយ/ខ្ពស់)",
        voiceName = "km-KH-SreymomNeural",
        basePitchPct = 18,
        baseRatePct = 6,
        baseVolumePct = 0,
        ttsPitch = 1.48f,
        ttsRate = 1.08f,
        chipColorHex = "#065F46"
    ),
    ELDER(
        code = "ELDER",
        badge = "👴 ចាស់",
        menuLabel = "👴 ចាស់ (Piseth — ធ្ងន់/យឺត)",
        voiceName = "km-KH-PisethNeural",
        basePitchPct = -14,
        baseRatePct = -10,
        baseVolumePct = 0,
        ttsPitch = 0.68f,
        ttsRate = 0.82f,
        chipColorHex = "#44403C"
    );

    companion object {
        fun fromCode(code: String): CharacterType =
            values().firstOrNull { it.code.equals(code, ignoreCase = true) } ?: FEMALE
    }
}

data class SegmentAcousticStats(
    val medianPitchHz: Float = 0f,
    val rmsEnergy: Float = 0f,
    val voicedFrames: Int = 0
)

data class EdgeProsody(
    val rate: String = "+0%",
    val pitch: String = "+0%",
    val volume: String = "+0%"
)

data class SmartVoiceResult(
    val character: CharacterType,
    val acting: String,
    val volumeLevel: String,
    val prosody: EdgeProsody,
    val pitchHz: Float,
    val rmsEnergy: Float
)

data class DubSegment(
    val index: Int,
    val time: String,
    val src: String,
    var kh: String,
    var character: String = "FEMALE",
    var acting: String = "និយាយធម្មជាតិ",
    var vocalDelivery: String = "",
    var pitchHz: Float = 0f,
    var rmsEnergy: Float = 0f,
    var volumeLevel: String = "NORMAL",
    var prosodyVolume: String = "+0%",
    var prosodyPitch: String = "+0%",
    var prosodyRate: String = "+0%",
    var manualOverride: Boolean = false,
    var audioFile: File? = null
)

data class VoiceProfile(
    val slot: Int,
    val label: String,
    val prebuiltVoice: String,
    val pitchFactor: Float,
    val speedFactor: Float,
    val toneStyle: String
)

data class OcrSegmentCandidate(
    val startMs: Long,
    var endMs: Long,
    var text: String
)

class MainActivity : AppCompatActivity() {

    private lateinit var videoView: VideoView
    private lateinit var tvStatus: TextView
    private var tvSubtitleOverlay: TextView? = null
    private lateinit var llSegments: LinearLayout
    private lateinit var btnTabOriginal: Button
    private lateinit var btnTabPreview: Button
    private var btnVoiceAuto: Button? = null
    private lateinit var btnVoiceAi: Button
    private lateinit var btnVoiceHuman: Button
    private var btnCopyChinese: Button? = null
    private var btnPasteKhmer: Button? = null
    private lateinit var tvVoiceSpeed: TextView
    private lateinit var seekVoiceSpeed: SeekBar
    private var btnVoiceDuo: Button? = null
    private var btnAudioMode: Button? = null

    private var originalVideoUri: Uri? = null
    private var previewVideoFile: File? = null
    private var isPreviewMode = false
    private val segments = mutableListOf<DubSegment>()
    private var mediaPlayer: MediaPlayer? = null
    private var videoMediaPlayer: MediaPlayer? = null
    private val previewHandler = Handler(Looper.getMainLooper())
    private var previewTicker: Runnable? = null
    private var subtitleTicker: Runnable? = null
    private var lastTriggeredSegmentIdx = -1
    private val previewVoiceQueue = mutableListOf<DubSegment>()
    private val queuedPreviewSegmentIds = mutableSetOf<Int>()
    private var lastVideoPosMs = -1
    private var activeSubtitleIndex = -1
    private val segmentCards = mutableMapOf<Int, View>()
    private var bgmPlayer: MediaPlayer? = null
    private var audioMode = 0 // 0 = keep filtered background music, 1 = mute original audio

    // Android on-device TextToSpeech fallback (Locale("km", "KH"))
    private var androidTts: TextToSpeech? = null
    @Volatile private var androidTtsReady = false
    @Volatile private var androidTtsKmSupported = false
    private val androidTtsInitLock = Any()
    private val androidTtsSynthLock = Any()
    private val ttsUtteranceLatches = ConcurrentHashMap<String, CountDownLatch>()
    private val ttsUtteranceResults = ConcurrentHashMap<String, Boolean>()

    // Edge TTS v2 DRM state
    @Volatile private var edgeClockSkewSeconds = 0.0
    @Volatile private var lastEdgeTtsError = ""
    private val secureRandom = SecureRandom()

    // 0 = Auto Smart Emotion, 1 = Piseth, 2 = Sreymom, 3 = Piseth + Sreymom
    private var activeVoiceSlot = 3
    private var voiceSpeed = 1.0f
    private val prefs by lazy { getSharedPreferences("khmer_dub_prefs", MODE_PRIVATE) }
    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    // Microsoft Edge Neural Khmer voices & Smart Adaptive Emotion mode
    private val voiceProfiles = mapOf(
        0 to VoiceProfile(
            slot = 0,
            label = "🧠 Auto Smart Emotion",
            prebuiltVoice = "AUTO",
            pitchFactor = 1.00f,
            speedFactor = 1.00f,
            toneStyle = "ស្វ័យប្រវត្តិតាមតួអង្គ & អារម្មណ៍ (វិភាគ Pitch + RMS Energy)"
        ),
        1 to VoiceProfile(
            slot = 1,
            label = "👨 ប្រុស AI",
            prebuiltVoice = "km-KH-PisethNeural",
            pitchFactor = 1.00f,
            speedFactor = 1.02f,
            toneStyle = "សំឡេងបុរសខ្មែរធម្មជាតិ ស្វាហាប់ ច្បាស់ និងត្រាប់តាមអារម្មណ៍ដើម"
        ),
        2 to VoiceProfile(
            slot = 2,
            label = "👩 ស្រី",
            prebuiltVoice = "km-KH-SreymomNeural",
            pitchFactor = 1.00f,
            speedFactor = 1.00f,
            toneStyle = "សំឡេងស្ត្រីខ្មែរធម្មជាតិ ស្រទន់ រួសរាយរាក់ទាក់ និងដូចមនុស្សពិត"
        ),
        3 to VoiceProfile(
            slot = 3,
            label = "👥 ពីរនាក់អូតូ (Piseth + Sreymom)",
            prebuiltVoice = "AUTO",
            pitchFactor = 1.00f,
            speedFactor = 1.00f,
            toneStyle = "បែងចែកប្រុស/ស្រីដោយ Median Pitch (Piseth + Sreymom)"
        )
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        videoView = findViewById(R.id.videoView)
        tvStatus = findViewById(R.id.tvStatus)
        setupSubtitleOverlay()
        llSegments = findViewById(R.id.llSegments)
        btnTabOriginal = findViewById(R.id.btnTabOriginal)
        btnTabPreview = findViewById(R.id.btnTabPreview)
        btnVoiceAi = findViewById(R.id.btnVoiceAi)
        btnVoiceHuman = findViewById(R.id.btnVoiceHuman)
        tvVoiceSpeed = findViewById(R.id.tvVoiceSpeed)
        seekVoiceSpeed = findViewById(R.id.seekVoiceSpeed)

        // Add "Auto Smart" button dynamically to the voice selector row as the default mode
        setupVoiceModeRow()
        // Add Copy Chinese / Paste Khmer bar directly below the character voice bar
        setupCopyPasteRow()

        activeVoiceSlot = prefs.getInt("voice_mode_slot", 3).coerceIn(0, 3)
        audioMode = prefs.getInt("audio_mode", 0).coerceIn(0, 1)
        voiceSpeed = prefs.getFloat("voice_speed", 1.0f).coerceIn(0.5f, 2.0f)
        seekVoiceSpeed.progress = ((voiceSpeed - 0.5f) / 0.05f).toInt().coerceIn(0, 30)
        tvVoiceSpeed.text = "ល្បឿនសំឡេង: ${formatSpeed(voiceSpeed)}"
        updateVoiceSelectorUi()
        updateAudioModeUi()

        btnVoiceAuto?.setOnClickListener { selectVoiceProfile(0) }
        btnVoiceDuo?.setOnClickListener { selectVoiceProfile(3) }
        btnVoiceAi.setOnClickListener { selectVoiceProfile(1) }
        btnVoiceHuman.setOnClickListener { selectVoiceProfile(2) }

        seekVoiceSpeed.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                voiceSpeed = (0.5f + progress * 0.05f).coerceIn(0.5f, 2.0f)
                tvVoiceSpeed.text = "ល្បឿនសំឡេង: ${formatSpeed(voiceSpeed)}"
                if (fromUser) {
                    previewVideoFile = null
                    try {
                        mediaPlayer?.let { mp ->
                            if (mp.isPlaying && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                mp.playbackParams = mp.playbackParams.setSpeed(voiceSpeed).setPitch(1.0f)
                            }
                        }
                    } catch (_: Exception) {}
                }

            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                prefs.edit().putFloat("voice_speed", voiceSpeed).apply()
            }
        })

        videoView.setOnPreparedListener { mp ->
            videoMediaPlayer = mp
            try {
                if (isPreviewMode && previewVideoFile == null) {
                    mp.setVolume(0f, 0f)
                } else {
                    mp.setVolume(1f, 1f)
                }
            } catch (_: Exception) {}
            if (isPreviewMode && previewVideoFile == null && bgmPlayer != null) {
                try {
                    bgmPlayer?.seekTo(mp.currentPosition)
                    bgmPlayer?.start()
                } catch (_: Exception) {}
            }
            startSubtitleTracking()
        }
        videoView.setOnErrorListener { _, _, _ ->
            safeStatus("⚠️ មិនអាចចាក់វីដេអូនេះបានទេ")
            true
        }
        videoView.setOnClickListener {
            try {
                if (videoView.isPlaying) {
                    videoView.pause()
                } else {
                    videoView.start()
                    startSubtitleTracking()
                }
            } catch (_: Exception) {}
        }

        findViewById<Button>(R.id.btnUpdate).setOnClickListener {
            checkForUpdates(manual = true)
        }

        findViewById<Button>(R.id.btnVoiceSettings).setOnClickListener {
            showVoiceSettingsDialog()
        }

        findViewById<Button>(R.id.btnPickVideo).setOnClickListener {
            try {
                startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).apply { type = "video/*" }, 1002)
            } catch (e: Exception) {
                safeStatus("Error opening picker: ${e.message}")
            }
        }

        findViewById<Button>(R.id.btnTranslate).setOnClickListener {
            val uri = originalVideoUri ?: return@setOnClickListener Toast.makeText(this, "សូមរើសវីដេអូសិន!", Toast.LENGTH_SHORT).show()
            tvStatus.text = "⏳ កំពុងស្កេនអក្សរចិន, វិភាគសំឡេងដើម (Pitch/Volume) & បកប្រែខ្មែរ..."
            analyzeVideoToSegments(uri)
        }

        findViewById<Button>(R.id.btnExportVideo).setOnClickListener {
            val uri = originalVideoUri ?: return@setOnClickListener
            if (segments.isEmpty()) return@setOnClickListener Toast.makeText(this, "សូមចុចបកប្រែជាមុនសិន!", Toast.LENGTH_SHORT).show()
            stopPreviewSync()
            tvStatus.text = "⏳ កំពុងផលិតសំឡេងខ្មែរមានទឹកដម & វីដេអូ MP4..."
            exportFullVideo(uri)
        }

        btnTabOriginal.setOnClickListener {
            try {
                isPreviewMode = false
                stopPreviewSync()
                btnTabOriginal.setBackgroundColor(Color.parseColor("#6D28D9"))
                btnTabPreview.setBackgroundColor(Color.parseColor("#161326"))
                originalVideoUri?.let { videoView.setVideoURI(it); videoView.start() }
            } catch (_: Exception) {}
        }

        btnTabPreview.setOnClickListener {
            startKhmerPreview()
        }

        try { checkForUpdates(manual = false) } catch (_: Exception) {}
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        try {
            if (req == 1002 && res == Activity.RESULT_OK && data?.data != null) {
                originalVideoUri = data.data!!
                previewVideoFile = null
                videoView.setVideoURI(originalVideoUri)
                videoView.start()
                tvStatus.text = "✅ បានបញ្ចូលវីដេអូ! ចុច '✨ បកប្រែ' ដើម្បីបំបែកឃ្លា"
            }
        } catch (e: Exception) {
            safeStatus("Error loading video: ${e.message}")
        }
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    private fun setupSubtitleOverlay() {
        val container = videoView.parent as? FrameLayout ?: return
        val overlay = TextView(this).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            setTextColor(Color.WHITE)
            textSize = 17f
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dpToPx(12), dpToPx(6), dpToPx(12), dpToPx(6))
            setBackgroundColor(Color.argb(200, 0, 0, 0))
            visibility = View.GONE
        }
        container.addView(
            overlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply {
                leftMargin = dpToPx(8)
                rightMargin = dpToPx(8)
                bottomMargin = dpToPx(34)
            }
        )
        tvSubtitleOverlay = overlay
    }

    private fun setupVoiceModeRow() {
        val parent = btnVoiceAi.parent as? LinearLayout ?: return
        val margin4 = dpToPx(4)

        val autoBtn = Button(this).apply {
            text = "🧠 Auto Smart"
            textSize = 11f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minWidth = 0
            minimumWidth = 0
            setPadding(dpToPx(6), 0, dpToPx(6), 0)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.25f).apply {
                marginEnd = margin4
            }
        }
        parent.addView(autoBtn, 0)
        btnVoiceAuto = autoBtn
        val duoBtn = Button(this).apply {
            text = "👥 ពីរនាក់អូតូ"
            textSize = 10f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minWidth = 0
            minimumWidth = 0
            setPadding(dpToPx(4), 0, dpToPx(4), 0)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.3f).apply {
                marginEnd = margin4
            }
        }
        parent.addView(duoBtn, 1)
        btnVoiceDuo = duoBtn

        btnVoiceAi.apply {
            text = "👨 ប្រុស AI"
            textSize = 11f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minWidth = 0
            minimumWidth = 0
            setPadding(dpToPx(4), 0, dpToPx(4), 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f).apply {
                marginEnd = margin4
            }
        }
        btnVoiceHuman.apply {
            text = "👩 ស្រី"
            textSize = 11f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minWidth = 0
            minimumWidth = 0
            setPadding(dpToPx(4), 0, dpToPx(4), 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.8f)
        }
    }

    private fun setupCopyPasteRow() {
        val copyPasteRow = findViewById<LinearLayout>(R.id.llCopyPasteActions)

        val copyBtn = Button(this).apply {
            text = "📋 Copy ចិន"
            textSize = 11.5f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minWidth = 0
            minimumWidth = 0
            setPadding(dpToPx(6), 0, dpToPx(6), 0)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#E2E8F0"))
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#1E3A5F"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.9f).apply {
                marginEnd = dpToPx(4)
            }
            setOnClickListener { copyChineseSubtitlesToClipboard() }
        }

        val geminiBtn = Button(this).apply {
            text = "✨ Gemini"
            contentDescription = "✨ បកប្រែ Gemini"
            textSize = 10f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minWidth = 0
            minimumWidth = 0
            setPadding(dpToPx(4), 0, dpToPx(4), 0)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#4F46E5"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.95f).apply {
                marginStart = dpToPx(2)
                marginEnd = dpToPx(2)
            }
            setOnClickListener {
                if (copyChineseSubtitlesToClipboard()) openGemini()
            }
        }

        val pasteBtn = Button(this).apply {
            text = "📥 Paste ខ្មែរ"
            textSize = 11.5f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minWidth = 0
            minimumWidth = 0
            setPadding(dpToPx(6), 0, dpToPx(6), 0)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#E2E8F0"))
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#065F46"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.9f).apply {
                marginStart = dpToPx(2)
                marginEnd = dpToPx(2)
            }
            setOnClickListener { showPasteKhmerDialog() }
        }

        val audioBtn = Button(this).apply {
            textSize = 10f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minWidth = 0
            minimumWidth = 0
            setPadding(dpToPx(3), 0, dpToPx(3), 0)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f).apply {
                marginStart = dpToPx(2)
            }
            setOnClickListener {
                audioMode = if (audioMode == 0) 1 else 0
                prefs.edit().putInt("audio_mode", audioMode).apply()
                previewVideoFile = null
                updateAudioModeUi()
                if (isPreviewMode && originalVideoUri != null) startKhmerPreview()
            }
        }
        btnAudioMode = audioBtn
        copyPasteRow.addView(copyBtn)
        copyPasteRow.addView(geminiBtn)
        copyPasteRow.addView(pasteBtn)
        copyPasteRow.addView(audioBtn)

        btnCopyChinese = copyBtn
        btnPasteKhmer = pasteBtn
        updateAudioModeUi()
    }

    private fun updateAudioModeUi() {
        btnAudioMode?.apply {
            text = if (audioMode == 0) "🎵 ទុកតែភ្លេង" else "🔇 បិទសំឡេងដើម"
            backgroundTintList = ColorStateList.valueOf(
                Color.parseColor(if (audioMode == 0) "#065F46" else "#7F1D1D")
            )
            setTextColor(Color.WHITE)
        }
    }

    private fun readClipboardText(): String {
        return try {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
            val clip = clipboard.primaryClip ?: return ""
            if (clip.itemCount <= 0) return ""
            clip.getItemAt(0).coerceToText(this)?.toString().orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    private fun buildChineseTranslationPrompt(): String {
        return buildString {
            append("សូមបកប្រែអត្ថបទចិនខាងក្រោមទៅជាភាសាខ្មែរនិយាយធម្មតា ឱ្យខ្លីល្មមនិយាយទាន់មាត់ និងសមនឹងសន្ទនាក្នុងរឿង។ សូមរក្សាលេខរៀង និងស្លាក [ប្រុស]/[ស្រី] ដដែលនៅដើមឃ្លានីមួយៗ (ឧ. 1. [ស្រី] អត្ថបទខ្មែរ) ដើម្បីរក្សាអ្នកនិយាយ និងសព្វនាមឱ្យត្រឹមត្រូវ។ កុំបកប្រែ ឬលុបស្លាក កុំបន្ថែមពាក្យពន្យល់ និងឆ្លើយតែបញ្ជីឃ្លាបកប្រែ៖\n\n")
            for (seg in segments) {
                val srcClean = seg.src.replace("\n", " ").trim()
                val speakerTag = if (CharacterType.fromCode(seg.character).voiceName == CharacterType.MALE.voiceName) {
                    "[ប្រុស]"
                } else {
                    "[ស្រី]"
                }
                append("${seg.index}. $speakerTag $srcClean\n")
            }
        }.trimEnd()
    }

    private fun copyChineseSubtitlesToClipboard(): Boolean {
        if (segments.isEmpty()) {
            Toast.makeText(this, "មិនទាន់មានឃ្លាអក្សរចិនទេ! សូមចុច '✨ បកប្រែ' សិន", Toast.LENGTH_SHORT).show()
            return false
        }

        try {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("KhmerDub Chinese SRC", buildChineseTranslationPrompt()))
            val msg = "📋 បាន Copy អក្សរចិន ${segments.size} ឃ្លា! យកទៅ Paste ឱ្យ AI បកប្រែបានភ្លាម"
            tvStatus.text = msg
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            return true
        } catch (e: Exception) {
            safeStatus("⚠️ មិនអាច Copy បានទេ: ${e.message}")
            return false
        }
    }

    private fun openGemini() {
        val geminiIntent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage("com.google.android.apps.bard")
        try {
            startActivity(geminiIntent)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://gemini.google.com")))
            } catch (e: Exception) {
                safeStatus("⚠️ មិនអាចបើក Gemini ឬ Browser បានទេ: ${e.message}")
            }
        }
    }

    private fun normalizeDigitsToAscii(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            when (ch) {
                in '០'..'៩' -> sb.append(('0'.code + (ch.code - '០'.code)).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun parsePastedKhmerLines(raw: String, validIndices: Set<Int>): Map<Int, String> {
        val lines = raw.replace("\r\n", "\n").replace("\r", "\n")
            .split("\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("```") }
        if (lines.isEmpty() || validIndices.isEmpty()) return emptyMap()

        // Regex matches: "1. text", "1) text", "[1] text", "**1.** text", "1៖ text", "1: text", "1 - text"
        // Avoids matching timestamps like "00:05" via :(?!\d)
        val numberedRegex = Regex("^\\*{0,2}\\[?\\s*([0-9០-៩]{1,4})\\s*(?:[\\.)\\]៖、–—]|:(?!\\d)|\\s+-\\s+)\\s*\\*{0,2}\\s*(.*)$")
        val numberedMap = linkedMapOf<Int, StringBuilder>()
        var lastMatchedIdx: Int? = null
        var matchedLines = 0

        for (line in lines) {
            val match = numberedRegex.find(line)
            if (match != null) {
                val idxNum = normalizeDigitsToAscii(match.groupValues[1]).toIntOrNull()
                if (idxNum != null && idxNum in validIndices) {
                    val text = match.groupValues[2].trim()
                    numberedMap[idxNum] = StringBuilder(text)
                    lastMatchedIdx = idxNum
                    matchedLines++
                    continue
                }
            }
            if (lastMatchedIdx != null) {
                // Continuation line belonging to the previous numbered subtitle
                val prev = numberedMap[lastMatchedIdx]
                if (prev != null) {
                    if (prev.isNotEmpty()) prev.append(" ")
                    prev.append(line)
                }
            }
        }

        if (matchedLines >= 1) {
            return numberedMap
                .mapValues { (_, sb) -> sb.toString().trim().removeSurrounding("**").trim() }
                .filterValues { it.isNotEmpty() }
        }

        // Fallback: plain line-by-line mapping preserving order
        val bulletRegex = Regex("^[\\-•*]+\\s+")
        val orderedIndices = validIndices.sorted()
        val lineMap = linkedMapOf<Int, String>()
        val count = minOf(lines.size, orderedIndices.size)
        for (i in 0 until count) {
            val cleaned = lines[i].replace(bulletRegex, "").trim()
            if (cleaned.isNotEmpty()) {
                lineMap[orderedIndices[i]] = cleaned
            }
        }
        return lineMap
    }

    private fun extractPastedSpeakerTag(text: String): Pair<String, CharacterType?> {
        val tagMatch = Regex("^\\s*(?:\\*\\*)?\\[\\s*(ប្រុស|ស្រី)\\s*\\](?:\\*\\*)?\\s*").find(text)
            ?: return text.trim() to null
        val character = when (tagMatch.groupValues[1]) {
            "ប្រុស" -> CharacterType.MALE
            "ស្រី" -> CharacterType.FEMALE
            else -> null
        }
        return text.removeRange(tagMatch.range).trim() to character
    }

    private fun applyPastedKhmerText(rawText: String): Int {
        if (segments.isEmpty()) return 0
        val validIndices = segments.map { it.index }.toSet()
        val parsed = parsePastedKhmerLines(rawText, validIndices)
        if (parsed.isEmpty()) return 0

        var updatedCount = 0
        for (seg in segments) {
            val (newKh, pastedCharacter) = extractPastedSpeakerTag(parsed[seg.index].orEmpty())
            if (newKh.isNotEmpty()) {
                seg.kh = newKh
                pastedCharacter?.let { character ->
                    seg.character = character.code
                    seg.manualOverride = true
                    seg.acting = "និយាយធម្មជាតិ"
                    seg.prosodyRate = formatSignedPct(character.baseRatePct)
                    seg.prosodyPitch = formatSignedPct(character.basePitchPct)
                    seg.prosodyVolume = formatSignedPct(character.baseVolumePct)
                }
                seg.audioFile = null // Force regenerating audio for updated Khmer text
                updatedCount++
            }
        }

        if (updatedCount > 0) {
            stopPreviewSync()
            previewVideoFile = null
            renderSegmentCards()
            val msg = "✅ បានជំនួសអក្សរខ្មែរ $updatedCount/${segments.size} ឃ្លា (Timestamp នៅដដែល; ស្លាកភេទកំណត់តួអង្គ)"
            tvStatus.text = msg
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            preCachePastedSpeech()
        }
        return updatedCount
    }

    private fun preCachePastedSpeech() {
        val segmentsToCache = segments.filter { it.kh.isNotBlank() }.toList()
        Thread {
            var cachedCount = 0
            for (seg in segmentsToCache) {
                safeStatus("🔊 កំពុងរៀបចំសំឡេង Offline ${seg.index}/${segmentsToCache.size}...")
                val target = offlineTtsCacheFile(seg)
                if (synthesizeWithAndroidTtsWav(seg, target) && trimWavSilenceInPlace(target)) {
                    seg.audioFile = target
                    cachedCount++
                } else {
                    try { target.delete() } catch (_: Exception) {}
                }
            }
            safeStatus(
                if (cachedCount == segmentsToCache.size) {
                    "✅ សំឡេង Offline ត្រៀមរួចរាល់ $cachedCount/${segmentsToCache.size} ឃ្លា"
                } else {
                    "⚠️ សំឡេង Offline ត្រៀមបាន $cachedCount/${segmentsToCache.size} ឃ្លា; ពិនិត្យ Khmer TTS លើឧបករណ៍"
                }
            )
        }.start()
    }

    private fun offlineTtsCacheFile(seg: DubSegment): File {
        val (pitch, rate) = resolveAndroidTtsPitchAndRate(seg)
        val ttsTag = "p${(pitch * 100).toInt()}_r${(rate * 100).toInt()}"
        return File(cacheDir, "seg_${seg.index}_v${activeVoiceSlot}_${ttsTag}_tts.wav")
    }

    private fun showPasteKhmerDialog() {
        if (segments.isEmpty()) {
            Toast.makeText(this, "មិនទាន់មានឃ្លាវីដេអូទេ! សូមចុច '✨ បកប្រែ' សិន", Toast.LENGTH_SHORT).show()
            return
        }

        val clipText = readClipboardText().trim()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(16), dpToPx(10), dpToPx(16), dpToPx(4))
        }

        val tvHint = TextView(this).apply {
            text = "ទម្រង់៖ 1. [ស្រី] អត្ថបទខ្មែរ  2. ... ឬតាមបន្ទាត់នីមួយៗ\n(ស្លាក [ប្រុស]/[ស្រី] នឹងលាក់ពីអក្សរលើវីដេអូ ហើយកំណត់សំឡេង TTS)"
            textSize = 12f
            setPadding(0, 0, 0, dpToPx(8))
        }

        val input = EditText(this).apply {
            hint = "Paste អត្ថបទខ្មែរនៅទីនេះ..."
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            gravity = Gravity.TOP or Gravity.START
            minLines = 6
            maxLines = 12
            isVerticalScrollBarEnabled = true
            setTextColor(Color.BLACK)
            if (clipText.isNotEmpty()) setText(clipText)
        }

        container.addView(tvHint)
        container.addView(input)

        val dialog = AlertDialog.Builder(this)
            .setTitle("📥 Paste អក្សរខ្មែរ (${segments.size} ឃ្លា)")
            .setView(container)
            .setPositiveButton("ជំនួសអក្សរខ្មែរ") { _, _ ->
                val raw = input.text.toString()
                if (raw.isBlank()) {
                    Toast.makeText(this, "សូម Paste អត្ថបទខ្មែរជាមុនសិន!", Toast.LENGTH_SHORT).show()
                } else {
                    val updated = applyPastedKhmerText(raw)
                    if (updated == 0) {
                        Toast.makeText(this, "⚠️ មិនអាចបំបែកអត្ថបទបានទេ (សូមប្រើទម្រង់ 1., 2., 3.)", Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNeutralButton("📋 Clipboard", null)
            .setNegativeButton("បោះបង់", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val latest = readClipboardText().trim()
                if (latest.isNotEmpty()) {
                    input.setText(latest)
                    input.setSelection(latest.length)
                } else {
                    Toast.makeText(this, "Clipboard ទទេ!", Toast.LENGTH_SHORT).show()
                }
            }
        }
        dialog.show()
    }

    private fun formatSpeed(speed: Float): String {
        val rounded = (Math.round(speed * 100f) / 100f)
        return if ((Math.round(rounded * 100) % 10) == 0) {
            String.format(Locale.US, "%.1fx", rounded)
        } else {
            String.format(Locale.US, "%.2fx", rounded)
        }
    }

    private fun invalidateSegmentAudioCache() {
        previewVideoFile = null
        for (seg in segments) {
            seg.audioFile = null
        }
    }

    private fun selectVoiceProfile(slot: Int) {
        val clamped = slot.coerceIn(0, 3)
        if (activeVoiceSlot != clamped) {
            activeVoiceSlot = clamped
            prefs.edit().putInt("voice_mode_slot", activeVoiceSlot).apply()
            stopPreviewSync()
            invalidateSegmentAudioCache()
            if (segments.isNotEmpty()) {
                renderSegmentCards()
            }
        }
        updateVoiceSelectorUi()
        val p = voiceProfiles[activeVoiceSlot]
        safeStatus("🔊 បានជ្រើសរើស ${p?.label ?: ""}")
    }

    private fun updateVoiceSelectorUi() {
        val autoActive = activeVoiceSlot == 0
        val aiActive = activeVoiceSlot == 1
        val humanActive = activeVoiceSlot == 2
        val duoActive = activeVoiceSlot == 3

        val activeBg = ColorStateList.valueOf(Color.parseColor("#6D28D9"))
        val inactiveBg = ColorStateList.valueOf(Color.parseColor("#161326"))
        val activeTxt = Color.parseColor("#FFFFFF")
        val inactiveTxt = Color.parseColor("#94A3B8")

        btnVoiceAuto?.apply {
            backgroundTintList = if (autoActive) activeBg else inactiveBg
            setTextColor(if (autoActive) activeTxt else inactiveTxt)
        }
        btnVoiceAi.apply {
            backgroundTintList = if (aiActive) activeBg else inactiveBg
            setTextColor(if (aiActive) activeTxt else inactiveTxt)
        }
        btnVoiceHuman.apply {
            backgroundTintList = if (humanActive) activeBg else inactiveBg
            setTextColor(if (humanActive) activeTxt else inactiveTxt)
        }
        btnVoiceDuo?.apply {
            backgroundTintList = if (duoActive) activeBg else inactiveBg
            setTextColor(if (duoActive) activeTxt else inactiveTxt)
        }
    }

    private fun showCharacterPickerDialog(seg: DubSegment) {
        val options = arrayOf(
            CharacterType.MALE,
            CharacterType.BOSS_MALE,
            CharacterType.FEMALE,
            CharacterType.SCREAM_FEMALE,
            CharacterType.CHILD,
            CharacterType.ELDER
        )
        val labels = options.map { it.menuLabel }.toTypedArray()
        val currentIdx = options.indexOfFirst { it.code.equals(seg.character, ignoreCase = true) }.coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle("ជ្រើសតួអង្គ & អារម្មណ៍ (ឃ្លាទី ${seg.index})")
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                val chosen = options[which]
                seg.character = chosen.code
                seg.manualOverride = true
                seg.prosodyPitch = formatSignedPct(chosen.basePitchPct)
                seg.prosodyRate = formatSignedPct(chosen.baseRatePct)
                seg.prosodyVolume = formatSignedPct(chosen.baseVolumePct)
                seg.volumeLevel = when {
                    chosen.baseVolumePct >= 20 -> "LOUD"
                    chosen.baseVolumePct <= -10 -> "SOFT"
                    else -> "NORMAL"
                }
                seg.acting = when (chosen) {
                    CharacterType.BOSS_MALE -> "😎 បងធំ/គំហក"
                    CharacterType.SCREAM_FEMALE -> "😱 ស្រីស្រែក/ខឹង"
                    CharacterType.CHILD -> "🧒 ក្មេងធម្មជាតិ"
                    CharacterType.ELDER -> "👴 ចាស់ធម្មជាតិ"
                    else -> "និយាយធម្មជាតិ"
                }
                seg.audioFile = null
                previewVideoFile = null
                renderSegmentCards()
                safeStatus("🎭 ឃ្លាទី ${seg.index}: ${chosen.badge} (rate=${seg.prosodyRate}, pitch=${seg.prosodyPitch}, vol=${seg.prosodyVolume})")
                dialog.dismiss()
            }
            .setNegativeButton("បោះបង់", null)
            .show()
    }

    private fun renderSegmentCards() {
        llSegments.removeAllViews()
        segmentCards.clear()
        val inflater = LayoutInflater.from(this)
        val margin6 = dpToPx(6)
        for (seg in segments) {
            val card = inflater.inflate(R.layout.item_segment, llSegments, false)
            card.setBackgroundColor(if (seg.index == activeSubtitleIndex) Color.parseColor("#312E81") else Color.parseColor("#161326"))
            card.findViewById<TextView>(R.id.tvIndex).text = seg.index.toString()
            card.findViewById<TextView>(R.id.tvTime).text = seg.time
            card.findViewById<TextView>(R.id.tvSrc).text = "SRC  ${seg.src}"
            card.findViewById<TextView>(R.id.tvKh).text = "KH   ${seg.kh}"

            val charType = CharacterType.fromCode(seg.character)
            val tvBadge = card.findViewById<TextView>(R.id.tvBadge)
            val lockMark = if (seg.manualOverride) "✋ " else ""
            val pitchInfo = if (seg.pitchHz > 0f) "${seg.pitchHz.toInt()}Hz" else ""
            val volInfo = when (seg.volumeLevel) {
                "LOUD" -> "ខ្លាំង"
                "SOFT" -> "តិច"
                else -> ""
            }
            val detailText = listOf(pitchInfo, volInfo).filter { it.isNotEmpty() }.joinToString(" • ")
            when {
                activeVoiceSlot in 1..2 && !seg.manualOverride -> {
                    tvBadge.text = if (activeVoiceSlot == 1) "👨 ប្រុស (Fixed)" else "👩 ស្រី (Fixed)"
                    tvBadge.setTextColor(Color.parseColor("#94A3B8"))
                }
                seg.volumeLevel == "LOUD" -> {
                    tvBadge.text = "${lockMark}🔊 ${detailText.ifEmpty { "ខ្លាំង" }}"
                    tvBadge.setTextColor(Color.parseColor("#F59E0B"))
                }
                seg.volumeLevel == "SOFT" -> {
                    tvBadge.text = "${lockMark}🤫 ${detailText.ifEmpty { "តិច" }}"
                    tvBadge.setTextColor(Color.parseColor("#38BDF8"))
                }
                detailText.isNotEmpty() -> {
                    tvBadge.text = "${lockMark}● $detailText"
                    tvBadge.setTextColor(Color.parseColor("#10B981"))
                }
                else -> {
                    tvBadge.text = "${lockMark}● Ready"
                    tvBadge.setTextColor(Color.parseColor("#10B981"))
                }
            }

            val btnPlay = card.findViewById<Button>(R.id.btnSegPlay)
            val btnEdit = card.findViewById<Button>(R.id.btnSegEdit)

            // Add manual character & emotion switcher button next to Play and Edit
            val actionRow = btnPlay.parent as? LinearLayout
            if (actionRow != null) {
                val btnVoice = Button(this).apply {
                    text = charType.badge
                    textSize = 11f
                    isAllCaps = false
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    minWidth = 0
                    minimumWidth = 0
                    setPadding(dpToPx(6), 0, dpToPx(6), 0)
                    setTextColor(Color.WHITE)
                    backgroundTintList = ColorStateList.valueOf(Color.parseColor(charType.chipColorHex))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.35f).apply {
                        marginEnd = margin6
                    }
                    setOnClickListener { showCharacterPickerDialog(seg) }
                }
                actionRow.addView(btnVoice, 0)

                btnPlay.apply {
                    textSize = 11f
                    isAllCaps = false
                    maxLines = 1
                    minWidth = 0
                    minimumWidth = 0
                    setPadding(dpToPx(4), 0, dpToPx(4), 0)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f).apply {
                        marginEnd = margin6
                    }
                }
                btnEdit.apply {
                    textSize = 11f
                    isAllCaps = false
                    maxLines = 1
                    minWidth = 0
                    minimumWidth = 0
                    setPadding(dpToPx(4), 0, dpToPx(4), 0)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.95f)
                }
            }

            btnPlay.setOnClickListener {
                playSingleSegment(seg)
            }
            btnEdit.setOnClickListener {
                val input = EditText(this).apply { setText(seg.kh); setTextColor(Color.BLACK) }
                AlertDialog.Builder(this)
                    .setTitle("កែអត្ថបទឃ្លាទី ${seg.index}")
                    .setView(input)
                    .setPositiveButton("រក្សាទុក") { _, _ ->
                        seg.kh = input.text.toString().trim()
                        seg.audioFile = null
                        previewVideoFile = null
                        renderSegmentCards()
                    }
                    .setNegativeButton("បោះបង់", null).show()
            }
            llSegments.addView(card)
            segmentCards[seg.index] = card
        }
    }

    private fun updateActiveSubtitle(positionMs: Int) {
        val active = segments.firstOrNull { seg ->
            val (startSec, durationSec) = parseTimeRangeSec(seg.time)
            positionMs >= (startSec * 1000f).toInt() &&
                positionMs <= ((startSec + durationSec) * 1000f).toInt()
        }?.index ?: -1
        val activeSegment = segments.firstOrNull { it.index == active }
        tvSubtitleOverlay?.apply {
            val translatedText = activeSegment?.kh?.trim().orEmpty()
            if (isPreviewMode && translatedText.isNotEmpty()) {
                if (text.toString() != translatedText) text = translatedText
                visibility = View.VISIBLE
            } else {
                visibility = View.GONE
            }
        }
        if (active == activeSubtitleIndex) return

        segmentCards[activeSubtitleIndex]?.setBackgroundColor(Color.parseColor("#161326"))
        activeSubtitleIndex = active
        val card = segmentCards[active] ?: return
        card.setBackgroundColor(Color.parseColor("#312E81"))
        val scrollView = llSegments.parent as? ScrollView ?: return
        val centeredY = (card.top - (scrollView.height - card.height) / 2).coerceAtLeast(0)
        scrollView.smoothScrollTo(0, centeredY)
    }

    private fun startSubtitleTracking() {
        subtitleTicker?.let { previewHandler.removeCallbacks(it) }
        val ticker = object : Runnable {
            override fun run() {
                if (isFinishing || isDestroyed) return
                if (videoView.isPlaying) updateActiveSubtitle(videoView.currentPosition)
                previewHandler.postDelayed(this, 120)
            }
        }
        subtitleTicker = ticker
        previewHandler.post(ticker)
    }

    private fun formatTimestampMs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    private fun containsCjk(text: String): Boolean {
        for (ch in text) {
            val code = ch.code
            if (code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF || code in 0xF900..0xFAFF) {
                return true
            }
        }
        return false
    }

    private fun normalizeSubtitleText(text: String): String {
        val sb = StringBuilder()
        for (ch in text) {
            if (ch.isLetterOrDigit() || containsCjk(ch.toString())) {
                sb.append(ch.lowercaseChar())
            }
        }
        return sb.toString()
    }

    private fun subtitleSimilarity(a: String, b: String): Float {
        val na = normalizeSubtitleText(a)
        val nb = normalizeSubtitleText(b)
        if (na.isEmpty() || nb.isEmpty()) return 0f
        val maxLength = maxOf(na.length, nb.length)
        var previous = IntArray(nb.length + 1) { it }
        for (i in na.indices) {
            val current = IntArray(nb.length + 1)
            current[0] = i + 1
            for (j in nb.indices) {
                val substitutionCost = if (na[i] == nb[j]) 0 else 1
                current[j + 1] = minOf(
                    previous[j + 1] + 1,
                    current[j] + 1,
                    previous[j] + substitutionCost
                )
            }
            previous = current
        }
        return 1f - previous[nb.length].toFloat() / maxLength
    }

    private fun isSimilarSubtitle(a: String, b: String): Boolean =
        subtitleSimilarity(a, b) > 0.70f

    private fun deduplicateConsecutiveSubtitleCandidates(
        candidates: List<OcrSegmentCandidate>
    ): List<OcrSegmentCandidate> {
        val deduplicated = mutableListOf<OcrSegmentCandidate>()
        for (candidate in candidates.sortedBy { it.startMs }) {
            val previous = deduplicated.lastOrNull()
            if (previous != null &&
                candidate.startMs <= previous.endMs + 2000L &&
                subtitleSimilarity(previous.text, candidate.text) > 0.70f
            ) {
                previous.endMs = maxOf(previous.endMs, candidate.endMs)
                if (normalizeSubtitleText(candidate.text).length >
                    normalizeSubtitleText(previous.text).length
                ) {
                    previous.text = candidate.text
                }
            } else {
                deduplicated.add(candidate.copy())
            }
        }
        return deduplicated
    }

    private fun extractSubtitleText(visionText: Text): String {
        val lines = mutableListOf<Pair<Int, String>>()
        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                val cleaned = line.text.replace(Regex("\\s+"), " ").trim()
                if (cleaned.isNotEmpty() && containsCjk(cleaned)) {
                    val top = line.boundingBox?.top ?: 0
                    lines.add(top to cleaned)
                }
            }
        }
        if (lines.isEmpty()) return ""
        lines.sortBy { it.first }
        return lines.joinToString(" ") { it.second }.trim()
    }

    private fun recognizeChineseText(
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        bitmap: Bitmap
    ): String {
        val latch = CountDownLatch(1)
        var detectedText = ""
        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    detectedText = extractSubtitleText(result)
                    latch.countDown()
                }
                .addOnFailureListener {
                    latch.countDown()
                }
            latch.await(15, TimeUnit.SECONDS)
        } catch (_: Exception) {
            // Skip failed frame safely
        }
        return detectedText
    }

    private fun grabVideoFrameScaled(
        retriever: MediaMetadataRetriever,
        timeMs: Long,
        targetW: Int,
        targetH: Int
    ): Bitmap? {
        return try {
            val timeUs = timeMs * 1000L
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && targetW > 0 && targetH > 0) {
                retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, targetW, targetH)
            } else {
                val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST) ?: return null
                if (targetW > 0 && targetH > 0 && (raw.width > targetW || raw.height > targetH)) {
                    val scaled = Bitmap.createScaledBitmap(raw, targetW, targetH, true)
                    if (scaled != raw) raw.recycle()
                    scaled
                } else {
                    raw
                }
            }
        } catch (_: Exception) {
            try {
                retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun scanVideoForSubtitles(
        retriever: MediaMetadataRetriever,
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        durationMs: Long,
        targetW: Int,
        targetH: Int,
        cropBottomOnly: Boolean,
        stepMs: Long
    ): List<OcrSegmentCandidate> {
        val candidates = mutableListOf<OcrSegmentCandidate>()
        var currentText = ""
        var currentStartMs = 0L
        var currentEndMs = 0L
        val totalFrames = ((durationMs / stepMs) + 1L).coerceAtLeast(1L)
        var frameIdx = 0L
        var t = 0L

        while (t < durationMs) {
            frameIdx++
            val pct = ((frameIdx * 100L) / totalFrames).coerceIn(0L, 100L)
            val passHint = if (cropBottomOnly) "" else " (Full Frame)"
            safeStatus("🔍 កំពុងស្កេនអក្សរចិន ML Kit$passHint: $pct% (${formatTimestampMs(t)})...")

            val frame = grabVideoFrameScaled(retriever, t, targetW, targetH)
            val detected = if (frame != null) {
                var crop: Bitmap? = null
                try {
                    val bmpToScan = if (cropBottomOnly && frame.height >= 120) {
                        val yStart = (frame.height * 0.52f).toInt().coerceIn(0, frame.height - 60)
                        crop = Bitmap.createBitmap(frame, 0, yStart, frame.width, frame.height - yStart)
                        crop
                    } else {
                        frame
                    }
                    recognizeChineseText(recognizer, bmpToScan)
                } catch (_: Exception) {
                    ""
                } finally {
                    if (crop != null && crop != frame) {
                        try { crop.recycle() } catch (_: Exception) {}
                    }
                    try { frame.recycle() } catch (_: Exception) {}
                }
            } else {
                ""
            }

            if (detected.isNotEmpty()) {
                if (currentText.isEmpty()) {
                    currentText = detected
                    currentStartMs = t
                    currentEndMs = (t + stepMs).coerceAtMost(durationMs)
                } else if (isSimilarSubtitle(currentText, detected)) {
                    currentEndMs = (t + stepMs).coerceAtMost(durationMs)
                    if (detected.length > currentText.length) {
                        currentText = detected
                    }
                } else {
                    candidates.add(
                        OcrSegmentCandidate(
                            startMs = currentStartMs,
                            endMs = maxOf(currentEndMs, currentStartMs + 1000L).coerceAtMost(durationMs),
                            text = currentText
                        )
                    )
                    currentText = detected
                    currentStartMs = t
                    currentEndMs = (t + stepMs).coerceAtMost(durationMs)
                }
            } else if (currentText.isNotEmpty()) {
                candidates.add(
                    OcrSegmentCandidate(
                        startMs = currentStartMs,
                        endMs = maxOf(currentEndMs, currentStartMs + 1000L).coerceAtMost(durationMs),
                        text = currentText
                    )
                )
                currentText = ""
            }

            t += stepMs
        }

        if (currentText.isNotEmpty()) {
            candidates.add(
                OcrSegmentCandidate(
                    startMs = currentStartMs,
                    endMs = maxOf(currentEndMs, currentStartMs + 1000L).coerceAtMost(durationMs),
                    text = currentText
                )
            )
        }
        return candidates
    }

    private fun extractChineseSubtitlesFromVideo(videoUri: Uri): List<OcrSegmentCandidate> {
        val retriever = MediaMetadataRetriever()
        val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        return try {
            retriever.setDataSource(this, videoUri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            if (durationMs <= 0L) {
                safeStatus("⚠️ មិនអាចអានរយៈពេលវីដេអូបានទេ")
                return emptyList()
            }

            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 720
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1280
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val vidW = (if (rot == 90 || rot == 270) rawH else rawW).coerceAtLeast(1)
            val vidH = (if (rot == 90 || rot == 270) rawW else rawH).coerceAtLeast(1)
            val maxDim = 960f
            val scale = minOf(1f, maxDim / maxOf(vidW, vidH).toFloat())
            val targetW = (vidW * scale).toInt().coerceAtLeast(1)
            val targetH = (vidH * scale).toInt().coerceAtLeast(1)

            val stepMs = when {
                durationMs <= 120_000L -> 500L
                durationMs <= 300_000L -> 750L
                else -> 1000L
            }

            val lowerPass = scanVideoForSubtitles(
                retriever = retriever,
                recognizer = recognizer,
                durationMs = durationMs,
                targetW = targetW,
                targetH = targetH,
                cropBottomOnly = true,
                stepMs = stepMs
            )
            val candidates = if (lowerPass.isNotEmpty()) {
                lowerPass
            } else {
                // Fallback: scan entire frame in case subtitles are placed near the top or center
                scanVideoForSubtitles(
                    retriever = retriever,
                    recognizer = recognizer,
                    durationMs = durationMs,
                    targetW = targetW,
                    targetH = targetH,
                    cropBottomOnly = false,
                    stepMs = stepMs
                )
            }
            deduplicateConsecutiveSubtitleCandidates(candidates)
        } catch (e: Exception) {
            safeStatus("⚠️ ML Kit OCR Error: ${e.message}")
            emptyList()
        } finally {
            try { recognizer.close() } catch (_: Exception) {}
            try { retriever.release() } catch (_: Exception) {}
        }
    }

    private fun parseGoogleTranslateJson(body: String): String? {
        return try {
            val root = JSONArray(body)
            val sentences = root.optJSONArray(0) ?: return null
            val sb = StringBuilder()
            for (i in 0 until sentences.length()) {
                val entry = sentences.optJSONArray(i) ?: continue
                val piece = entry.optString(0, "")
                if (piece.isNotEmpty() && piece != "null") {
                    sb.append(piece)
                }
            }
            val result = sb.toString().trim()
            if (result.isEmpty()) null else result
        } catch (_: Exception) {
            null
        }
    }

    private fun requestGoogleTranslateKm(text: String, sourceLang: String = "zh-CN"): String? {
        val clean = text.trim()
        if (clean.isEmpty()) return ""
        val encoded = try {
            URLEncoder.encode(clean, "UTF-8")
        } catch (_: Exception) {
            return null
        }
        val urlStr = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=$sourceLang&tl=km&dt=t&q=$encoded"
        for (attempt in 0..2) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "Mozilla/5.0")
                    setRequestProperty("Accept", "application/json")
                    connectTimeout = 12000
                    readTimeout = 20000
                }
                val code = conn.responseCode
                if (code in 200..299) {
                    val body = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { it.readText() }
                    val parsed = parseGoogleTranslateJson(body)
                    if (!parsed.isNullOrEmpty()) return parsed
                }
                if (code == 429 || code == 503) {
                    try { Thread.sleep(1000L * (attempt + 1)) } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return null
                    }
                    continue
                }
                if (code !in 200..299) return null
            } catch (_: Exception) {
                if (attempt < 2) {
                    try { Thread.sleep(1000L * (attempt + 1)) } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return null
                    }
                }
            } finally {
                try { conn?.disconnect() } catch (_: Exception) {}
            }
        }
        return null
    }

    private fun translateSingleWithGoogleFree(text: String): String? {
        val primary = requestGoogleTranslateKm(text, "zh-CN")
        if (!primary.isNullOrEmpty() && !containsCjk(primary)) return primary
        val auto = requestGoogleTranslateKm(text, "auto")
        if (!auto.isNullOrEmpty()) return auto
        return primary
    }

    private fun translateTextsBatchWithGoogleFree(texts: List<String>): List<String?> {
        if (texts.isEmpty()) return emptyList()
        val results = arrayOfNulls<String>(texts.size)
        val maxBatchSize = 10
        val maxBatchChars = 900
        var startIdx = 0

        while (startIdx < texts.size) {
            var endIdx = startIdx
            var charCount = 0
            while (endIdx < texts.size && (endIdx - startIdx) < maxBatchSize) {
                val len = texts[endIdx].length + 1
                if (endIdx > startIdx && charCount + len > maxBatchChars) break
                charCount += len
                endIdx++
            }

            safeStatus("🌐 កំពុងបកប្រែខ្មែរ (Google Translate Free) ${startIdx + 1}-$endIdx/${texts.size}...")
            val batch = texts.subList(startIdx, endIdx).map { it.replace("\n", " ").trim() }
            val joined = batch.joinToString("\n")
            val batchOut = requestGoogleTranslateKm(joined, "zh-CN")
            val splitLines = batchOut?.split("\n")?.map { it.trim() }

            if (splitLines != null && splitLines.size == batch.size && splitLines.none { it.isEmpty() }) {
                for (i in batch.indices) {
                    val line = splitLines[i]
                    results[startIdx + i] = if (containsCjk(line)) {
                        translateSingleWithGoogleFree(batch[i]) ?: line
                    } else {
                        line
                    }
                }
            } else {
                for (i in batch.indices) {
                    val src = batch[i]
                    results[startIdx + i] = if (src.isNotEmpty()) translateSingleWithGoogleFree(src) else ""
                }
            }

            startIdx = endIdx
            if (startIdx < texts.size) {
                try { Thread.sleep(120L) } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
        }

        return results.toList()
    }

    private fun formatSignedPct(value: Int): String = if (value >= 0) "+$value%" else "$value%"

    private fun computeMedian(values: List<Float>): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[mid]
        } else {
            (sorted[mid - 1] + sorted[mid]) * 0.5f
        }
    }

    /**
     * Normalized autocorrelation pitch estimator (F0 in 85Hz..300Hz).
     * Picks the first strong peak >= 90% of global maximum to reduce octave-halving errors,
     * then applies parabolic interpolation for sub-sample frequency precision.
     */
    private fun estimatePitchAutocorrelation(frame: FloatArray, sampleRate: Int): Float {
        val n = frame.size
        val minLag = (sampleRate / 300).coerceAtLeast(2)
        val maxLag = (sampleRate / 85).coerceAtMost(n - 2)
        if (maxLag <= minLag) return 0f

        val ac = DoubleArray(maxLag + 1)
        var maxCorr = 0.0
        for (lag in minLag..maxLag) {
            var sum = 0.0
            var e1 = 0.0
            var e2 = 0.0
            val limit = n - lag
            var j = 0
            while (j < limit) {
                val a = frame[j].toDouble()
                val b = frame[j + lag].toDouble()
                sum += a * b
                e1 += a * a
                e2 += b * b
                j++
            }
            val denom = sqrt(e1 * e2)
            val corr = if (denom > 1e-8) sum / denom else 0.0
            ac[lag] = corr
            if (corr > maxCorr) maxCorr = corr
        }

        if (maxCorr < 0.45) return 0f
        val threshold = maxCorr * 0.90
        var bestLag = -1
        for (lag in (minLag + 1) until maxLag) {
            val c = ac[lag]
            if (c >= threshold && c >= ac[lag - 1] && c >= ac[lag + 1]) {
                bestLag = lag
                break
            }
        }
        if (bestLag < 0) {
            for (lag in minLag..maxLag) {
                if (ac[lag] == maxCorr) {
                    bestLag = lag
                    break
                }
            }
        }
        if (bestLag <= 0) return 0f

        val refinedLag = if (bestLag in (minLag + 1) until maxLag) {
            val l = ac[bestLag - 1]
            val c = ac[bestLag]
            val r = ac[bestLag + 1]
            val d = l - 2.0 * c + r
            if (abs(d) > 1e-8) bestLag + 0.5 * (l - r) / d else bestLag.toDouble()
        } else {
            bestLag.toDouble()
        }
        if (refinedLag <= 1.0) return 0f
        val pitchHz = (sampleRate / refinedLag).toFloat()
        return if (pitchHz in 85f..300f) pitchHz else 0f
    }

    /**
     * Streams the original video's audio track with MediaExtractor + MediaCodec at 16 kHz mono
     * and computes per-segment median Pitch (Hz) and active-speech RMS Energy without holding
     * the whole PCM buffer in memory.
     */
    private fun analyzeAudioForSegments(
        videoUri: Uri,
        ocrItems: List<OcrSegmentCandidate>
    ): List<SegmentAcousticStats> {
        if (ocrItems.isEmpty()) return emptyList()
        val count = ocrItems.size
        val allRmsSumSq = DoubleArray(count)
        val allFrameCount = IntArray(count)
        val activeRmsSumSq = DoubleArray(count)
        val activeFrameCount = IntArray(count)
        val noiseFloors = FloatArray(count) { 0.008f }
        val pitchBuckets = Array(count) { mutableListOf<Float>() }
        val sortedOrder = ocrItems.indices.sortedBy { ocrItems[it].startMs }
        val maxEndMs = ocrItems.maxOf { it.endMs } + 300L

        val targetRate = 16000
        val frameSize = 512
        val hopSize = 256
        val frameRing = FloatArray(frameSize)
        var ringFill = 0
        var frameIdx = 0L
        var firstPtsMs = -1L
        var activePtr = 0

        val ext = MediaExtractor()
        var dec: MediaCodec? = null
        try {
            ext.setDataSource(this, videoUri, null)
            var track = -1
            var fmt: MediaFormat? = null
            for (i in 0 until ext.trackCount) {
                val f = ext.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    track = i
                    fmt = f
                    break
                }
            }
            if (track == -1 || fmt == null) {
                return List(count) { SegmentAcousticStats() }
            }
            ext.selectTrack(track)

            var srcRate = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) else targetRate
            var channels = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return List(count) { SegmentAcousticStats() }

            dec = MediaCodec.createDecoderByType(mime)
            dec.configure(fmt, null, null, 0)
            dec.start()

            val info = MediaCodec.BufferInfo()
            var inputEos = false
            var outputEos = false
            var resampleCursor = 0.0
            val workFrame = FloatArray(frameSize)

            fun processFrame(centerMs: Long) {
                while (activePtr < sortedOrder.size && ocrItems[sortedOrder[activePtr]].endMs < centerMs) {
                    activePtr++
                }
                if (activePtr >= sortedOrder.size) return

                var hasOverlap = false
                var k = activePtr
                while (k < sortedOrder.size) {
                    val segIdx = sortedOrder[k]
                    val seg = ocrItems[segIdx]
                    if (seg.startMs > centerMs) break
                    if (centerMs in seg.startMs..seg.endMs) {
                        hasOverlap = true
                        break
                    }
                    k++
                }
                if (!hasOverlap) return

                var mean = 0.0
                for (i in 0 until frameSize) mean += frameRing[i]
                mean /= frameSize

                var sumSq = 0.0
                for (i in 0 until frameSize) {
                    val v = (frameRing[i] - mean).toFloat()
                    workFrame[i] = v
                    sumSq += v * v
                }
                val rmsSq = sumSq / frameSize
                val rms = sqrt(rmsSq).toFloat()
                var computedPitch = -1f

                k = activePtr
                while (k < sortedOrder.size) {
                    val segIdx = sortedOrder[k]
                    val seg = ocrItems[segIdx]
                    if (seg.startMs > centerMs) break
                    if (centerMs in seg.startMs..seg.endMs) {
                        allRmsSumSq[segIdx] += rmsSq
                        allFrameCount[segIdx]++
                        if (rms < 0.03f && rms < noiseFloors[segIdx]) noiseFloors[segIdx] = rms
                        val aboveNoiseFloor = rms >= maxOf(0.01f, noiseFloors[segIdx] * 1.8f)
                        val isActive = aboveNoiseFloor
                        if (isActive) {
                            activeRmsSumSq[segIdx] += rmsSq
                            activeFrameCount[segIdx]++
                            if (pitchBuckets[segIdx].size < 120) {
                                if (computedPitch < 0f) {
                                    computedPitch = estimatePitchAutocorrelation(workFrame, targetRate)
                                }
                                if (computedPitch in 85f..300f) {
                                    pitchBuckets[segIdx].add(computedPitch)
                                }
                            }
                        }
                    }
                    k++
                }
            }

            fun pushMonoSample(sample: Float) {
                if (ringFill < frameSize) {
                    frameRing[ringFill++] = sample
                    if (ringFill == frameSize) {
                        val centerMs = firstPtsMs + ((frameIdx * hopSize + frameSize / 2) * 1000L) / targetRate
                        processFrame(centerMs)
                        frameIdx++
                        System.arraycopy(frameRing, hopSize, frameRing, 0, frameSize - hopSize)
                        ringFill = frameSize - hopSize
                    }
                }
            }

            while (!outputEos) {
                if (!inputEos) {
                    val inIdx = dec.dequeueInputBuffer(10000)
                    if (inIdx >= 0) {
                        val buf = dec.getInputBuffer(inIdx)!!
                        val sz = ext.readSampleData(buf, 0)
                        if (sz < 0) {
                            dec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEos = true
                        } else {
                            dec.queueInputBuffer(inIdx, 0, sz, ext.sampleTime, 0)
                            ext.advance()
                        }
                    }
                }

                var outIdx = dec.dequeueOutputBuffer(info, 10000)
                while (outIdx >= 0 || outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val of = dec.outputFormat
                        if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) srcRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    } else if (outIdx >= 0) {
                        val buf = dec.getOutputBuffer(outIdx)!!
                        if (info.size > 0) {
                            val ptsMs = (info.presentationTimeUs / 1000L).coerceAtLeast(0L)
                            if (firstPtsMs < 0L) firstPtsMs = ptsMs

                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            val chunk = ByteArray(info.size)
                            buf.get(chunk)

                            val ch = channels.coerceAtLeast(1)
                            val frameBytes = 2 * ch
                            val srcFrames = chunk.size / frameBytes
                            if (srcFrames > 0) {
                                val bb = ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN)
                                if (srcRate == targetRate) {
                                    for (i in 0 until srcFrames) {
                                        var sum = 0
                                        for (c in 0 until ch) {
                                            sum += bb.getShort((i * ch + c) * 2).toInt()
                                        }
                                        val norm = (sum / ch) / 32768f
                                        pushMonoSample(norm)
                                    }
                                } else {
                                    val step = srcRate.toDouble() / targetRate.toDouble()
                                    val mono = FloatArray(srcFrames)
                                    for (i in 0 until srcFrames) {
                                        var sum = 0
                                        for (c in 0 until ch) {
                                            sum += bb.getShort((i * ch + c) * 2).toInt()
                                        }
                                        mono[i] = (sum / ch) / 32768f
                                    }
                                    while (resampleCursor < srcFrames) {
                                        val idx0 = resampleCursor.toInt().coerceIn(0, srcFrames - 1)
                                        val idx1 = (idx0 + 1).coerceIn(0, srcFrames - 1)
                                        val frac = (resampleCursor - idx0).toFloat()
                                        val interpolated = mono[idx0] + (mono[idx1] - mono[idx0]) * frac
                                        pushMonoSample(interpolated)
                                        resampleCursor += step
                                    }
                                    resampleCursor -= srcFrames
                                }
                            }

                            if (ptsMs > maxEndMs) {
                                outputEos = true
                            }
                        }
                        dec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputEos = true
                            break
                        }
                        if (outputEos) break
                    }
                    outIdx = dec.dequeueOutputBuffer(info, 0)
                }
            }
        } catch (_: Exception) {
            // Gracefully fall back if video has no decodable audio track
        } finally {
            try { dec?.stop() } catch (_: Exception) {}
            try { dec?.release() } catch (_: Exception) {}
            try { ext.release() } catch (_: Exception) {}
        }

        return List(count) { i ->
            val rms = when {
                activeFrameCount[i] >= 2 -> sqrt(activeRmsSumSq[i] / activeFrameCount[i]).toFloat()
                allFrameCount[i] > 0 -> sqrt(allRmsSumSq[i] / allFrameCount[i]).toFloat()
                else -> 0f
            }
            val pitches = pitchBuckets[i]
            val medianPitch = if (pitches.isNotEmpty()) computeMedian(pitches) else 0f
            SegmentAcousticStats(
                medianPitchHz = medianPitch,
                rmsEnergy = rms,
                voicedFrames = pitches.size
            )
        }
    }

    /**
     * Whole-video Smart Character Clustering & Dynamic Emotion classification:
     * - If only 2 voice groups exist, strictly assigns Male/Female (plus loud emotion variants).
     * - If extra high/low speakers exist (Pitch > 255Hz or < 115Hz), automatically adds Child/Elder.
     * - Compares each segment's RMS Energy against video average to assign Loud/Shouting,
     *   Soft/Whisper, or Normal prosody (rate, pitch, volume).
     */
    private fun classifySegmentsSmartVoice(
        stats: List<SegmentAcousticStats>
    ): Pair<List<SmartVoiceResult>, String> {
        val validPitches = stats.filter { it.voicedFrames >= 2 && it.medianPitchHz in 85f..300f }.map { it.medianPitchHz }
        val validRms = stats.filter { it.rmsEnergy > 0.005f }.map { it.rmsEnergy }
        val avgRms = if (validRms.isNotEmpty()) validRms.average().toFloat() else 0f

        val hasChildVoice = activeVoiceSlot != 3 && stats.any { it.voicedFrames >= 2 && it.medianPitchHz > 255f }
        val hasElderVoice = activeVoiceSlot != 3 && stats.any { it.voicedFrames >= 2 && it.medianPitchHz in 85f..114.99f }
        val useExtendedAgeVoices = hasChildVoice || hasElderVoice

        // Adaptive 2-cluster pitch boundary (1D k-means) for Male vs Female separation
        val maleFemaleSplit = if (validPitches.size >= 2) {
            var cLow = validPitches.minOrNull() ?: 135f
            var cHigh = validPitches.maxOrNull() ?: 220f
            if (cHigh - cLow >= 35f) {
                for (iter in 0 until 12) {
                    val lowGroup = mutableListOf<Float>()
                    val highGroup = mutableListOf<Float>()
                    for (p in validPitches) {
                        if (abs(p - cLow) <= abs(p - cHigh)) lowGroup.add(p) else highGroup.add(p)
                    }
                    if (lowGroup.isNotEmpty()) cLow = lowGroup.average().toFloat()
                    if (highGroup.isNotEmpty()) cHigh = highGroup.average().toFloat()
                }
            }
            if ((cHigh - cLow) >= 35f && cLow < 185f && cHigh >= 165f) {
                ((cLow + cHigh) * 0.5f).coerceIn(155f, 190f)
            } else {
                172f
            }
        } else {
            172f
        }

        val results = mutableListOf<SmartVoiceResult>()
        var lastBaseChar = if (activeVoiceSlot == 2) CharacterType.FEMALE else CharacterType.MALE
        var loudCount = 0
        var softCount = 0
        val distinctGroups = mutableSetOf<CharacterType>()

        for (stat in stats) {
            val ratio = if (avgRms > 0.005f && stat.rmsEnergy > 0.005f) {
                stat.rmsEnergy / avgRms
            } else {
                1.0f
            }
            val volumeLevel = when {
                ratio >= 1.28f -> "LOUD"
                ratio <= 0.72f -> "SOFT"
                else -> "NORMAL"
            }
            if (volumeLevel == "LOUD") loudCount++
            if (volumeLevel == "SOFT") softCount++

            val baseChar = if (stat.voicedFrames >= 2 && stat.medianPitchHz in 85f..300f) {
                val p = stat.medianPitchHz
                if (activeVoiceSlot == 3) {
                    if (p < 165f) CharacterType.MALE else CharacterType.FEMALE
                } else when {
                    // Distinguish shouting adult woman from calm child, and roaring boss from calm elder
                    useExtendedAgeVoices && p > 255f && (volumeLevel != "LOUD" || p > 290f) -> CharacterType.CHILD
                    useExtendedAgeVoices && p < 115f && (volumeLevel != "LOUD" || p < 100f) -> CharacterType.ELDER
                    p >= maleFemaleSplit -> CharacterType.FEMALE
                    else -> CharacterType.MALE
                }
            } else {
                lastBaseChar
            }
            if (baseChar == CharacterType.MALE || baseChar == CharacterType.FEMALE) {
                lastBaseChar = baseChar
            }
            distinctGroups.add(baseChar)

            val (finalChar, acting, prosody) = when (baseChar) {
                CharacterType.MALE -> when (volumeLevel) {
                    "LOUD" -> Triple(
                        CharacterType.BOSS_MALE,
                        "😎 បងធំ/គំហក",
                        EdgeProsody(rate = "+8%", pitch = "-10%", volume = "+30%")
                    )
                    "SOFT" -> Triple(
                        CharacterType.MALE,
                        "🤫 និយាយតិច/ខ្សឹប",
                        EdgeProsody(rate = "-5%", pitch = "+0%", volume = "-15%")
                    )
                    else -> Triple(
                        CharacterType.MALE,
                        "និយាយធម្មជាតិ",
                        EdgeProsody(rate = "+0%", pitch = "+0%", volume = "+0%")
                    )
                }
                CharacterType.FEMALE -> when (volumeLevel) {
                    "LOUD" -> Triple(
                        CharacterType.SCREAM_FEMALE,
                        "😱 ស្រីស្រែក/ខឹង",
                        EdgeProsody(rate = "+10%", pitch = "+12%", volume = "+25%")
                    )
                    "SOFT" -> Triple(
                        CharacterType.FEMALE,
                        "🤫 និយាយតិច/ខ្សឹប",
                        EdgeProsody(rate = "-5%", pitch = "+0%", volume = "-15%")
                    )
                    else -> Triple(
                        CharacterType.FEMALE,
                        "និយាយធម្មជាតិ",
                        EdgeProsody(rate = "+0%", pitch = "+0%", volume = "+0%")
                    )
                }
                CharacterType.CHILD -> when (volumeLevel) {
                    "LOUD" -> Triple(
                        CharacterType.CHILD,
                        "🧒 ក្មេងស្រែក/រំភើប",
                        EdgeProsody(rate = "+10%", pitch = "+22%", volume = "+25%")
                    )
                    "SOFT" -> Triple(
                        CharacterType.CHILD,
                        "🧒 ក្មេងខ្សឹប/ស្រទន់",
                        EdgeProsody(rate = "-5%", pitch = "+18%", volume = "-15%")
                    )
                    else -> Triple(
                        CharacterType.CHILD,
                        "🧒 ក្មេងធម្មជាតិ",
                        EdgeProsody(rate = "+6%", pitch = "+18%", volume = "+0%")
                    )
                }
                CharacterType.ELDER -> when (volumeLevel) {
                    "LOUD" -> Triple(
                        CharacterType.ELDER,
                        "👴 ចាស់គំហក/ខឹង",
                        EdgeProsody(rate = "-2%", pitch = "-16%", volume = "+25%")
                    )
                    "SOFT" -> Triple(
                        CharacterType.ELDER,
                        "👴 ចាស់និយាយតិចៗ",
                        EdgeProsody(rate = "-15%", pitch = "-14%", volume = "-15%")
                    )
                    else -> Triple(
                        CharacterType.ELDER,
                        "👴 ចាស់ធម្មជាតិ",
                        EdgeProsody(rate = "-10%", pitch = "-14%", volume = "+0%")
                    )
                }
                else -> Triple(
                    baseChar,
                    "និយាយធម្មជាតិ",
                    EdgeProsody(
                        rate = formatSignedPct(baseChar.baseRatePct),
                        pitch = formatSignedPct(baseChar.basePitchPct),
                        volume = formatSignedPct(baseChar.baseVolumePct)
                    )
                )
            }

            results.add(
                SmartVoiceResult(
                    character = finalChar,
                    acting = acting,
                    volumeLevel = volumeLevel,
                    prosody = prosody,
                    pitchHz = stat.medianPitchHz,
                    rmsEnergy = stat.rmsEnergy
                )
            )
        }

        val groupNames = distinctGroups.joinToString("/") { it.badge }
        val summary = "តួអង្គ: $groupNames | ខ្លាំង: $loudCount, តិច: $softCount"
        return results to summary
    }

    private fun analyzeVideoToSegments(videoUri: Uri) {
        Thread {
            try {
                safeStatus("🔍 កំពុងចាប់ផ្តើមស្កេនអក្សរចិនលើវីដេអូ (ML Kit Free)...")
                val ocrItems = extractChineseSubtitlesFromVideo(videoUri)
                if (ocrItems.isEmpty()) {
                    safeStatus("⚠️ រកមិនឃើញអក្សរចិន (Subtitle) លើវីដេអូនេះទេ")
                    return@Thread
                }

                safeStatus("🎙️ កំពុងវិភាគសំឡេងដើម (Pitch & RMS Energy) ទាំង ${ocrItems.size} ឃ្លា...")
                val acousticStats = analyzeAudioForSegments(videoUri, ocrItems)
                val (smartVoices, voiceSummary) = classifySegmentsSmartVoice(acousticStats)

                safeStatus("🌐 រកឃើញ ${ocrItems.size} ឃ្លា — កំពុងបកប្រែជាភាសាខ្មែរ (Google Translate Free)...")
                val srcTexts = ocrItems.map { it.text }
                val khTexts = translateTextsBatchWithGoogleFree(srcTexts)

                val finalSegments = mutableListOf<DubSegment>()
                var translatedCount = 0
                for (i in ocrItems.indices) {
                    val item = ocrItems[i]
                    val smart = smartVoices[i]
                    val kh = khTexts.getOrNull(i)?.trim().orEmpty()
                    if (kh.isNotEmpty()) translatedCount++
                    val timeRange = "${formatTimestampMs(item.startMs)} - ${formatTimestampMs(item.endMs)}"
                    finalSegments.add(
                        DubSegment(
                            index = i + 1,
                            time = timeRange,
                            src = item.text,
                            kh = if (kh.isNotEmpty()) kh else item.text,
                            character = smart.character.code,
                            acting = smart.acting,
                            vocalDelivery = smart.volumeLevel,
                            pitchHz = smart.pitchHz,
                            rmsEnergy = smart.rmsEnergy,
                            volumeLevel = smart.volumeLevel,
                            prosodyVolume = smart.prosody.volume,
                            prosodyPitch = smart.prosody.pitch,
                            prosodyRate = smart.prosody.rate,
                            manualOverride = false
                        )
                    )
                }

                segments.clear()
                segments.addAll(finalSegments)
                previewVideoFile = null

                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    renderSegmentCards()
                    tvStatus.text = if (translatedCount == finalSegments.size) {
                        "✅ បាន ${segments.size} ឃ្លា | $voiceSummary"
                    } else {
                        "⚠️ បកប្រែបាន $translatedCount/${finalSegments.size} ឃ្លា | $voiceSummary"
                    }
                }
            } catch (e: Exception) {
                safeStatus("Error: ${e.message}")
            }
        }.start()
    }

    private fun showVoiceSettingsDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 16)
        }

        val tvInfo = TextView(this).apply {
            text = "100% ឥតគិតថ្លៃ (No API Key)\n• ចាប់អក្សរចិន: Google ML Kit OCR (Offline)\n• វិភាគតួអង្គ & អារម្មណ៍: Autocorrelation Pitch + RMS Energy (On-Device)\n• បកប្រែខ្មែរ: Google Translate Free / Copy-Paste AI\n• សំឡេងនិយាយ: Microsoft Edge Khmer Neural (v2) + Fallback Phone TTS (km-KH)"
            textSize = 13f
            setPadding(0, 0, 0, 24)
        }

        val tvVoiceTitle = TextView(this).apply {
            text = "🎙️ ជ្រើសរើសប្រព័ន្ធសំឡេងខ្មែរ (Edge TTS):"
            textSize = 14f
            setPadding(0, 0, 0, 12)
        }

        val radioGroup = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
        }
        val rbAuto = RadioButton(this).apply {
            id = 0
            text = "🧠 Auto Smart Emotion (ស្វ័យប្រវត្តិតាមតួអង្គ & អារម្មណ៍) [Default]"
            textSize = 14f
            setPadding(8, 12, 8, 12)
        }
        val rbMale = RadioButton(this).apply {
            id = 1
            text = "👨 សំឡេងប្រុសខ្មែរ — km-KH-PisethNeural"
            textSize = 14f
            setPadding(8, 12, 8, 12)
        }
        val rbFemale = RadioButton(this).apply {
            id = 2
            text = "👩 សំឡេងស្រីខ្មែរ — km-KH-SreymomNeural"
            textSize = 14f
            setPadding(8, 12, 8, 12)
        }
        val rbDuo = RadioButton(this).apply {
            id = 3
            text = "👥 ពីរនាក់អូតូ (Piseth ប្រុស + Sreymom ស្រី) [Default]"
            textSize = 14f
            setPadding(8, 12, 8, 12)
        }
        radioGroup.addView(rbAuto)
        radioGroup.addView(rbMale)
        radioGroup.addView(rbFemale)
        radioGroup.addView(rbDuo)
        radioGroup.check(activeVoiceSlot.coerceIn(0, 3))

        layout.addView(tvInfo)
        layout.addView(tvVoiceTitle)
        layout.addView(radioGroup)

        AlertDialog.Builder(this)
            .setTitle("🎙️ Voice Settings (Smart Emotion)")
            .setView(layout)
            .setPositiveButton("រក្សាទុក") { _, _ ->
                val chosenSlot = when (radioGroup.checkedRadioButtonId) {
                    1 -> 1
                    2 -> 2
                    3 -> 3
                    else -> 0
                }
                selectVoiceProfile(chosenSlot)
            }
            .setNegativeButton("បោះបង់", null)
            .show()
    }

    private fun parseTimeRangeSec(timeStr: String): Pair<Float, Float> {
        return try {
            val parts = timeStr.split("-")
            fun toSec(s: String): Float {
                val t = s.trim().split(":")
                return when (t.size) {
                    2 -> t[0].toFloat() * 60f + t[1].toFloat()
                    3 -> t[0].toFloat() * 3600f + t[1].toFloat() * 60f + t[2].toFloat()
                    else -> 0f
                }
            }
            val start = toSec(parts[0])
            val end = if (parts.size > 1) toSec(parts[1]) else start + 3f
            Pair(start, (end - start).coerceAtLeast(1f))
        } catch (e: Exception) { Pair(0f, 3f) }
    }

    private fun safeStatus(msg: String) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                try { tvStatus.text = msg } catch (_: Exception) {}
            }
        }
    }

    private fun rol16(x: Int): Int = (x shl 16) or (x ushr 16)

    private fun gecSwapTerm(word: Int, key: Int, a: Int, b: Int, c: Int): Int {
        val sum = (word * key) + (rol16(word) * a)
        val prod = rol16(sum) * b
        return (rol16(prod) * c) + prod
    }

    private fun gecMixTerm(value: Int, m1: Int, m2: Int, m3: Int, m4: Int): Int {
        var v = value
        v = rol16(v) * m1
        v = rol16(v) * m2
        v = rol16(v) * m3
        v = rol16(v) * m4
        return v
    }

    private fun computeSecMsGecCs64(message: ByteArray, digest: ByteArray): String {
        val dBuf = ByteBuffer.wrap(digest).order(ByteOrder.LITTLE_ENDIAN)
        val firstKey = dBuf.getInt(0) or 1
        val secondKey = dBuf.getInt(4) or 1

        val paddedLen = ((message.size + 7) / 8) * 8
        val padded = message.copyOf(paddedLen)
        val mBuf = ByteBuffer.wrap(padded).order(ByteOrder.LITTLE_ENDIAN)

        var swapSum = 0
        var lastSwap = 0
        var mix = 0
        var mixSum = 0

        var o = 0
        while (o < paddedLen) {
            val w1 = mBuf.getInt(o)
            val w2 = mBuf.getInt(o + 4)

            val s1 = gecSwapTerm(w1, firstKey, 0xEF0569FB.toInt(), 0x76F50F34, 0xC3EFEA97.toInt())
            lastSwap = gecSwapTerm(w2, secondKey, 0xC31713DB.toInt(), 0x1881CE3C, 0x35BD1EC9)
            swapSum = swapSum + s1 + lastSwap

            mix = gecMixTerm(
                (mix + w1) * firstKey,
                0xCF98B111.toInt(),
                0x87085B9F.toInt(),
                0x12CEB96D,
                0x257E1D83
            )
            mixSum += mix

            mix = gecMixTerm(
                (mix + w2) * secondKey,
                0xA27416F5.toInt(),
                0xD38396FF.toInt(),
                0x7C932B89,
                0xBFA49F69.toInt()
            )
            mixSum += mix

            o += 8
        }

        val outBytes = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(lastSwap xor mix)
            .putInt(swapSum xor mixSum)
            .array()
        return outBytes.joinToString("") { "%02X".format(Locale.US, it) }
    }

    private fun generateSecMsGec(unixSecondsOverride: Double? = null): String {
        val edgeTokenPrefix = "Copyright (C) Microsoft Corporation. All rights reserved."
        val trustedClientToken = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
        val winEpochOffset = 11644473600L
        val unixSec = unixSecondsOverride ?: ((System.currentTimeMillis() / 1000.0) + edgeClockSkewSeconds)
        var ticks = unixSec.toLong() + winEpochOffset
        ticks -= (ticks % 300L)
        if (ticks < 0L) ticks = 0L
        ticks *= 10_000_000L
        val message = "${edgeTokenPrefix}${ticks}${trustedClientToken}".toByteArray(Charsets.US_ASCII)
        val digest = MessageDigest.getInstance("SHA-256").digest(message)
        val cs64Hex = computeSecMsGecCs64(message, digest)
        val sha256Hex = digest.joinToString("") { "%02X".format(Locale.US, it) }
        return "$cs64Hex-$sha256Hex"
    }

    private fun generateEdgeMuid(): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02X".format(Locale.US, it) }
    }

    private fun parseHttpDateToUnixSeconds(dateHeader: String?): Double? {
        if (dateHeader.isNullOrBlank()) return null
        val patterns = arrayOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEEE, dd-MMM-yy HH:mm:ss zzz",
            "EEE MMM d HH:mm:ss yyyy"
        )
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                    isLenient = true
                }
                val parsed = sdf.parse(dateHeader.trim())
                if (parsed != null) {
                    return parsed.time / 1000.0
                }
            } catch (_: Exception) {}
        }
        return null
    }

    private fun buildEdgeProsody(acting: String, vocalDelivery: String): Pair<String, String> {
        val cue = "$acting $vocalDelivery".lowercase(Locale.ROOT)
        return when {
            cue.contains("ខឹង") || cue.contains("angry") || cue.contains("sharp") || cue.contains("គំហក") -> "+6%" to "-3%"
            cue.contains("រំភើប") || cue.contains("សប្បាយ") || cue.contains("excited") || cue.contains("happy") -> "+6%" to "+4%"
            cue.contains("យំ") || cue.contains("សោកសៅ") || cue.contains("sad") || cue.contains("cry") -> "-8%" to "-4%"
            cue.contains("ខ្សឹប") || cue.contains("whisper") || cue.contains("gentle") || cue.contains("ស្រទន់") -> "-5%" to "+0%"
            else -> "+0%" to "+0%"
        }
    }

    private fun resolveSegmentVoiceAndProsody(seg: DubSegment): Pair<String, EdgeProsody> {
        val charType = CharacterType.fromCode(seg.character)
        if (activeVoiceSlot == 0 || activeVoiceSlot == 3 || seg.manualOverride) {
            val prosody = EdgeProsody(
                rate = seg.prosodyRate.ifEmpty { formatSignedPct(charType.baseRatePct) },
                pitch = seg.prosodyPitch.ifEmpty { formatSignedPct(charType.basePitchPct) },
                volume = seg.prosodyVolume.ifEmpty { formatSignedPct(charType.baseVolumePct) }
            )
            return charType.voiceName to prosody
        }
        val fixedVoice = voiceProfiles[activeVoiceSlot]?.prebuiltVoice ?: "km-KH-PisethNeural"
        val (rate, pitch) = buildEdgeProsody(seg.acting, seg.vocalDelivery)
        return fixedVoice to EdgeProsody(rate = rate, pitch = pitch, volume = "+0%")
    }

    private fun resolveAndroidTtsPitchAndRate(seg: DubSegment): Pair<Float, Float> {
        val charType = if (activeVoiceSlot == 0 || activeVoiceSlot == 3 || seg.manualOverride) {
            CharacterType.fromCode(seg.character)
        } else if (activeVoiceSlot == 1) {
            CharacterType.MALE
        } else {
            CharacterType.FEMALE
        }
        var pitch = charType.ttsPitch
        var rate = charType.ttsRate
        when (seg.volumeLevel) {
            "LOUD" -> {
                rate *= 1.04f
                if (charType == CharacterType.FEMALE) pitch += 0.06f
            }
            "SOFT" -> {
                rate *= 0.94f
            }
        }
        val durationSec = parseTimeRangeSec(seg.time).second.coerceAtLeast(0.1f)
        val textLength = seg.kh.count { !it.isWhitespace() }
        val fittedRate = maxOf(1.0f, rate, textLength / (5f * durationSec)).coerceIn(1.0f, 1.35f)
        return pitch.coerceIn(0.5f, 2.0f) to fittedRate
    }

    private fun ensureAndroidTtsReady(): TextToSpeech? {
        synchronized(androidTtsInitLock) {
            androidTts?.let { existing ->
                if (androidTtsReady) return existing
            }

            val latch = CountDownLatch(1)
            var initStatus = TextToSpeech.ERROR
            var created: TextToSpeech? = null

            val createAction = Runnable {
                try {
                    created = TextToSpeech(applicationContext) { status ->
                        initStatus = status
                        latch.countDown()
                    }
                } catch (_: Exception) {
                    latch.countDown()
                }
            }

            if (Looper.myLooper() == Looper.getMainLooper()) {
                // Should normally be called from a background thread; avoid deadlocking main looper
                return androidTts
            } else {
                previewHandler.post(createAction)
            }

            val initialized = try {
                latch.await(8, TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                false
            }

            val tts = created
            if (!initialized || initStatus != TextToSpeech.SUCCESS || tts == null) {
                try { tts?.shutdown() } catch (_: Exception) {}
                androidTts = null
                androidTtsReady = false
                androidTtsKmSupported = false
                return null
            }

            var langResult = try {
                tts.setLanguage(Locale("km", "KH"))
            } catch (_: Exception) {
                TextToSpeech.LANG_NOT_SUPPORTED
            }
            if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                langResult = try {
                    tts.setLanguage(Locale("km"))
                } catch (_: Exception) {
                    TextToSpeech.LANG_NOT_SUPPORTED
                }
            }
            androidTtsKmSupported =
                langResult != TextToSpeech.LANG_MISSING_DATA && langResult != TextToSpeech.LANG_NOT_SUPPORTED

            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    if (utteranceId != null) {
                        ttsUtteranceResults[utteranceId] = true
                        ttsUtteranceLatches.remove(utteranceId)?.countDown()
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId != null) {
                        ttsUtteranceResults[utteranceId] = false
                        ttsUtteranceLatches.remove(utteranceId)?.countDown()
                    }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId != null) {
                        ttsUtteranceResults[utteranceId] = false
                        ttsUtteranceLatches.remove(utteranceId)?.countDown()
                    }
                }
            })

            androidTts = tts
            androidTtsReady = true
            return tts
        }
    }

    private fun synthesizeWithAndroidTtsWav(seg: DubSegment, targetFile: File): Boolean {
        val cleanText = seg.kh.replace(Regex("\\s+"), " ").trim()
        if (cleanText.isEmpty()) return false
        val tts = ensureAndroidTtsReady() ?: return false
        val (pitch, rate) = resolveAndroidTtsPitchAndRate(seg)
        val utteranceId = "km_seg_${seg.index}_${System.nanoTime()}"
        val latch = CountDownLatch(1)

        return synchronized(androidTtsSynthLock) {
            try {
                if (targetFile.exists()) targetFile.delete()
                tts.setPitch(pitch)
                tts.setSpeechRate(rate)
                val params = Bundle().apply {
                    val vol = when (seg.volumeLevel) {
                        "LOUD" -> 1.0f
                        "SOFT" -> 0.78f
                        else -> 0.95f
                    }
                    putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, vol)
                }

                ttsUtteranceLatches[utteranceId] = latch
                ttsUtteranceResults[utteranceId] = false
                val reqStatus = tts.synthesizeToFile(cleanText, params, targetFile, utteranceId)
                if (reqStatus != TextToSpeech.SUCCESS) {
                    ttsUtteranceLatches.remove(utteranceId)
                    ttsUtteranceResults.remove(utteranceId)
                    return@synchronized false
                }

                val finished = latch.await(22, TimeUnit.SECONDS)
                ttsUtteranceLatches.remove(utteranceId)
                val ok = ttsUtteranceResults.remove(utteranceId) == true
                if (!finished || !ok || !targetFile.exists() || targetFile.length() <= 44L) {
                    try { if (targetFile.exists()) targetFile.delete() } catch (_: Exception) {}
                    false
                } else {
                    true
                }
            } catch (_: Exception) {
                ttsUtteranceLatches.remove(utteranceId)
                ttsUtteranceResults.remove(utteranceId)
                try { if (targetFile.exists()) targetFile.delete() } catch (_: Exception) {}
                false
            }
        }
    }

    private fun speakLiveWithAndroidTtsFallback(seg: DubSegment, statusLabel: String): Boolean {
        val cleanText = seg.kh.replace(Regex("\\s+"), " ").trim()
        if (cleanText.isEmpty()) return false
        val tts = ensureAndroidTtsReady() ?: return false
        val (pitch, rate) = resolveAndroidTtsPitchAndRate(seg)
        return try {
            synchronized(androidTtsSynthLock) {
                tts.setPitch(pitch)
                tts.setSpeechRate(rate)
                val params = Bundle().apply {
                    putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, if (seg.volumeLevel == "LOUD") 1.0f else 0.95f)
                }
                val rc = tts.speak(cleanText, TextToSpeech.QUEUE_FLUSH, params, "live_${seg.index}_${System.nanoTime()}")
                if (rc == TextToSpeech.SUCCESS) {
                    safeStatus(statusLabel)
                    true
                } else {
                    false
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun escapeXml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private fun ensureSignedProsody(value: String, fallback: String): String {
        val v = value.trim()
        if (v.isEmpty()) return fallback
        return if (v.startsWith("+") || v.startsWith("-")) v else "+$v"
    }

    private data class EdgeAttemptResult(
        val audioBytes: ByteArray,
        val httpCode: Int = 0,
        val serverDateHeader: String? = null,
        val error: String = ""
    )

    private fun performEdgeTtsWebSocketOnce(
        wsBaseUrl: String,
        tokenParamName: String,
        cleanText: String,
        voiceName: String,
        prosody: EdgeProsody,
        gecToken: String
    ): EdgeAttemptResult {
        return try {
            val trustedClientToken = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
            val chromiumMajor = "143"
            val secMsGecVersion = "2-143.0.3650.75"
            val connId = UUID.randomUUID().toString().replace("-", "")
            val wsUrl = "$wsBaseUrl?$tokenParamName=$trustedClientToken" +
                "&Sec-MS-GEC=$gecToken" +
                "&Sec-MS-GEC-Version=$secMsGecVersion" +
                "&ConnectionId=$connId"

            val sdf = SimpleDateFormat("EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            val timestamp = sdf.format(Date())
            val rate = ensureSignedProsody(prosody.rate, "+0%")
            val pitch = ensureSignedProsody(prosody.pitch, "+0%")
            val volume = ensureSignedProsody(prosody.volume, "+0%")
            val ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='km-KH'>" +
                "<voice name='$voiceName'><prosody rate='$rate' pitch='$pitch' volume='$volume'>${escapeXml(cleanText)}</prosody></voice></speak>"

            val audioOut = ByteArrayOutputStream()
            val latch = CountDownLatch(1)
            var errorReason = ""
            var responseCode = 0
            var responseDate: String? = null

            val request = Request.Builder()
                .url(wsUrl)
                .header("Pragma", "no-cache")
                .header("Cache-Control", "no-cache")
                .header("Origin", "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chromiumMajor.0.0.0 Safari/537.36 Edg/$chromiumMajor.0.0.0")
                .header("Accept-Encoding", "gzip, deflate, br, zstd")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Cookie", "muid=${generateEdgeMuid()};")
                .build()

            val ws = httpClient.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val cfgMsg = "X-Timestamp:$timestamp\r\n" +
                        "Content-Type:application/json; charset=utf-8\r\n" +
                        "Path:speech.config\r\n\r\n" +
                        "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"false\"},\"outputFormat\":\"audio-24khz-48kbitrate-mono-mp3\"}}}}"
                    webSocket.send(cfgMsg)

                    val reqId = UUID.randomUUID().toString().replace("-", "")
                    val ssmlMsg = "X-RequestId:$reqId\r\n" +
                        "Content-Type:application/ssml+xml\r\n" +
                        "X-Timestamp:$timestamp\r\n" +
                        "Path:ssml\r\n\r\n" +
                        ssml
                    webSocket.send(ssmlMsg)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (text.contains("Path:turn.end")) {
                        webSocket.close(1000, "done")
                        latch.countDown()
                    }
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    val raw = bytes.toByteArray()
                    var audioStart = -1
                    if (raw.size >= 2) {
                        val headerLen = ((raw[0].toInt() and 0xFF) shl 8) or (raw[1].toInt() and 0xFF)
                        val bodyOffset = 2 + headerLen
                        if (headerLen > 0 && bodyOffset <= raw.size) {
                            val headerStr = String(raw, 2, headerLen, Charsets.US_ASCII)
                            if (headerStr.contains("Path:audio")) {
                                audioStart = bodyOffset
                            }
                        }
                    }
                    if (audioStart < 0) {
                        val marker = "Path:audio\r\n".toByteArray(Charsets.US_ASCII)
                        val idx = indexOfBytes(raw, marker)
                        if (idx >= 0) audioStart = idx + marker.size
                    }
                    if (audioStart in 0 until raw.size) {
                        synchronized(audioOut) {
                            audioOut.write(raw, audioStart, raw.size - audioStart)
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    responseCode = response?.code ?: 0
                    responseDate = response?.header("Date")
                    errorReason = if (responseCode > 0) {
                        "HTTP $responseCode: ${t.message ?: "handshake failed"}"
                    } else {
                        t.message ?: "WebSocket failure"
                    }
                    latch.countDown()
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (code != 1000) {
                        errorReason = "Closed with code $code: $reason"
                    }
                    latch.countDown()
                }
            })

            val completed = latch.await(20, TimeUnit.SECONDS)
            try { ws.cancel() } catch (_: Exception) {}
            val bytes = audioOut.toByteArray()
            when {
                !completed -> EdgeAttemptResult(ByteArray(0), responseCode, responseDate, "Timeout (20s)")
                errorReason.isNotEmpty() -> EdgeAttemptResult(ByteArray(0), responseCode, responseDate, errorReason)
                bytes.size <= 128 -> EdgeAttemptResult(ByteArray(0), responseCode, responseDate, "Audio too small (${bytes.size}B)")
                else -> EdgeAttemptResult(bytes, responseCode, responseDate, "")
            }
        } catch (e: Exception) {
            EdgeAttemptResult(ByteArray(0), error = e.message ?: "Exception")
        }
    }

    private fun fetchEdgeNeuralTtsMp3(
        text: String,
        voiceName: String,
        prosody: EdgeProsody
    ): ByteArray {
        val cleanText = text.replace(Regex("\\s+"), " ").trim()
        if (cleanText.isEmpty()) return ByteArray(0)

        val endpoints = listOf(
            "wss://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1" to "TrustedClientToken",
            "wss://api.msedgeservices.com/tts/cognitiveservices/websocket/v1" to "Ocp-Apim-Subscription-Key"
        )

        var lastError = ""
        for ((url, tokenParam) in endpoints) {
            val firstToken = generateSecMsGec()
            val firstRes = performEdgeTtsWebSocketOnce(url, tokenParam, cleanText, voiceName, prosody, firstToken)
            if (firstRes.audioBytes.isNotEmpty()) {
                lastEdgeTtsError = ""
                return firstRes.audioBytes
            }
            lastError = firstRes.error

            // If server rejected with 403 and provided a Date header, adjust clock skew and retry if token window changes
            if (firstRes.httpCode == 403 && !firstRes.serverDateHeader.isNullOrBlank()) {
                val serverUnix = parseHttpDateToUnixSeconds(firstRes.serverDateHeader)
                if (serverUnix != null) {
                    val localUnix = (System.currentTimeMillis() / 1000.0) + edgeClockSkewSeconds
                    edgeClockSkewSeconds += (serverUnix - localUnix)
                    val adjustedToken = generateSecMsGec()
                    if (adjustedToken != firstToken) {
                        val retryRes = performEdgeTtsWebSocketOnce(url, tokenParam, cleanText, voiceName, prosody, adjustedToken)
                        if (retryRes.audioBytes.isNotEmpty()) {
                            lastEdgeTtsError = ""
                            return retryRes.audioBytes
                        }
                        lastError = retryRes.error
                    }
                }
            }
        }

        lastEdgeTtsError = lastError
        return ByteArray(0)
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun ensureSegmentAudio(seg: DubSegment): File? {
        val (voiceName, prosody) = resolveSegmentVoiceAndProsody(seg)
        val (ttsPitch, ttsRate) = resolveAndroidTtsPitchAndRate(seg)
        val voiceTag = "${voiceName}_${prosody.rate}_${prosody.pitch}_${prosody.volume}"
            .replace(Regex("[^a-zA-Z0-9_-]"), "")
        val ttsTag = "p${(ttsPitch * 100).toInt()}_r${(ttsRate * 100).toInt()}"
        val edgeTargetFile = File(cacheDir, "seg_${seg.index}_v${activeVoiceSlot}_${voiceTag}_edge.mp3")
        val ttsTargetFile = File(cacheDir, "seg_${seg.index}_v${activeVoiceSlot}_${ttsTag}_tts.wav")

        val existing = seg.audioFile
        if (existing != null && existing.exists() &&
            ((existing.name == edgeTargetFile.name && existing.length() > 128) ||
                (existing.name == ttsTargetFile.name && existing.length() > 44))
        ) {
            return existing
        }

        // Primary: Microsoft Edge Neural Khmer TTS (v2 Sec-MS-GEC)
        val mp3Bytes = fetchEdgeNeuralTtsMp3(seg.kh, voiceName, prosody)
        if (mp3Bytes.isNotEmpty()) {
            FileOutputStream(edgeTargetFile).use { it.write(mp3Bytes) }
            seg.audioFile = edgeTargetFile
            return edgeTargetFile
        }

        // Automatic Fallback #2: On-device Android TextToSpeech (Locale("km", "KH"))
        if (synthesizeWithAndroidTtsWav(seg, ttsTargetFile)) {
            seg.audioFile = ttsTargetFile
            return ttsTargetFile
        }

        return null
    }

    private fun playAudioFile(file: File, statusOnStart: String, onDone: (() -> Unit)? = null) {
        try {
            mediaPlayer?.release()
            mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                setDataSource(file.absolutePath)
                setVolume(1.0f, 1.0f)
                setOnCompletionListener {
                    onDone?.invoke()
                }
                setOnErrorListener { _, what, extra ->
                    tvStatus.text = "⚠️ Error ចាក់សំឡេង ($what/$extra)"
                    true
                }
                prepare()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    try {
                        playbackParams = playbackParams.setSpeed(voiceSpeed).setPitch(1.0f)
                    } catch (_: Exception) {}
                }
                start()
            }
            tvStatus.text = statusOnStart
        } catch (e: Exception) {
            tvStatus.text = "Error ចាក់សំឡេង: ${e.message}"
        }
    }

    private fun stopPreviewSync() {
        previewTicker?.let { previewHandler.removeCallbacks(it) }
        previewTicker = null
        lastTriggeredSegmentIdx = -1
        lastVideoPosMs = -1
        previewVoiceQueue.clear()
        queuedPreviewSegmentIds.clear()
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {}
        mediaPlayer = null
        try {
            androidTts?.stop()
        } catch (_: Exception) {}
        try {
            bgmPlayer?.release()
        } catch (_: Exception) {}
        bgmPlayer = null
        try {
            val volume = if (isPreviewMode && previewVideoFile == null) 0f else 1f
            videoMediaPlayer?.setVolume(volume, volume)
        } catch (_: Exception) {}
    }

    private fun playSingleSegment(seg: DubSegment) {
        stopPreviewSync()
        updateActiveSubtitle((parseTimeRangeSec(seg.time).first * 1000f).toInt())
        try { if (videoView.isPlaying) videoView.pause() } catch (_: Exception) {}
        val charBadge = CharacterType.fromCode(seg.character).badge
        tvStatus.text = "⏳ កំពុងបង្កើតសំឡេងឃ្លាទី ${seg.index} ($charBadge)..."
        Thread {
            try {
                val audioFile = ensureSegmentAudio(seg)
                if (audioFile == null) {
                    val liveLabel = "▶ កំពុងចាក់ឃ្លាទី ${seg.index} ($charBadge • 📱 Phone TTS)"
                    if (speakLiveWithAndroidTtsFallback(seg, liveLabel)) {
                        return@Thread
                    }
                    val detail = if (lastEdgeTtsError.isNotBlank()) " — $lastEdgeTtsError" else ""
                    safeStatus("⚠️ មិនអាចបង្កើតសំឡេងឃ្លាទី ${seg.index} បានទេ$detail")
                    return@Thread
                }
                val isPhoneTts = audioFile.name.endsWith("_tts.wav")
                val (_, prosody) = resolveSegmentVoiceAndProsody(seg)
                val (ttsPitch, ttsRate) = resolveAndroidTtsPitchAndRate(seg)
                val label = when {
                    isPhoneTts -> "$charBadge • 📱 Phone TTS (${String.format(Locale.US, "p=%.2f r=%.2f", ttsPitch, ttsRate)})"
                    activeVoiceSlot == 0 || activeVoiceSlot == 3 || seg.manualOverride -> "$charBadge • vol=${prosody.volume}"
                    else -> voiceProfiles[activeVoiceSlot]?.label ?: charBadge
                }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    playAudioFile(audioFile, "▶ កំពុងចាក់ឃ្លាទី ${seg.index} ($label)") {
                        tvStatus.text = "✅ ចាក់ចប់ឃ្លាទី ${seg.index} ($label)"
                    }
                }
            } catch (e: Exception) { safeStatus("Error សំឡេង: ${e.message}") }
        }.start()
    }

    private fun startKhmerPreview() {
        try {
            stopPreviewSync()
            try {
                videoView.pause()
                if (previewVideoFile == null) videoMediaPlayer?.setVolume(0f, 0f)
            } catch (_: Exception) {}
            val exported = previewVideoFile
            if (exported != null && exported.exists()) {
                isPreviewMode = true
                btnTabPreview.setBackgroundColor(Color.parseColor("#6D28D9"))
                btnTabOriginal.setBackgroundColor(Color.parseColor("#161326"))
                videoView.setVideoPath(exported.absolutePath)
                videoView.start()
                tvStatus.text = "🎧 កំពុងចាក់ Preview MP4 ខ្មែរ"
                return
            }

            if (segments.isEmpty()) {
                Toast.makeText(this, "សូមចុច '✨ បកប្រែ' ជាមុនសិន!", Toast.LENGTH_SHORT).show()
                return
            }

            isPreviewMode = true
            btnTabPreview.setBackgroundColor(Color.parseColor("#6D28D9"))
            btnTabOriginal.setBackgroundColor(Color.parseColor("#161326"))
            tvStatus.text = "⏳ កំពុងរៀបចំសំឡេងខ្មែរសម្រាប់ Preview..."

            Thread {
                var readyCount = 0
                var phoneTtsCount = 0
                for (seg in segments) {
                    safeStatus("⏳ កំពុងបង្កើតសំឡេងខ្មែរ ${seg.index}/${segments.size}...")
                    val af = ensureSegmentAudio(seg)
                    if (af != null) {
                        readyCount++
                        if (af.name.endsWith("_tts.wav")) phoneTtsCount++
                    }
                }
                val vUri = originalVideoUri
                val previewBgmFile = if (audioMode == 0 && vUri != null) {
                    try { prepareBgmPreviewTrack(vUri) } catch (e: Exception) {
                        safeStatus("⚠️ មិនអាចរៀបចំភ្លេង Background បានទេ: ${e.message}")
                        null
                    }
                } else null
                runOnUiThread {
                    if (isFinishing || isDestroyed || !isPreviewMode) return@runOnUiThread
                    if (readyCount == 0) {
                        val hint = if (lastEdgeTtsError.isNotBlank()) " ($lastEdgeTtsError)" else " (សូមពិនិត្យអ៊ីនធឺណិត ឬដំឡើង Khmer TTS)"
                        tvStatus.text = "⚠️ មិនអាចបង្កើតសំឡេងខ្មែរបានទេ$hint"
                        return@runOnUiThread
                    }
                    if (phoneTtsCount > 0) {
                        tvStatus.text = "🎧 Preview រួចរាល់ ($readyCount/${segments.size} • 📱 Phone TTS: $phoneTtsCount)"
                    }
                    if (vUri != null) {
                        if (audioMode == 0 && previewBgmFile != null) {
                            try {
                                bgmPlayer = MediaPlayer().apply {
                                    setAudioAttributes(
                                        AudioAttributes.Builder()
                                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                            .setUsage(AudioAttributes.USAGE_MEDIA)
                                            .build()
                                    )
                                    setDataSource(previewBgmFile.absolutePath)
                                    prepare()
                                }
                            } catch (e: Exception) {
                                safeStatus("⚠️ មិនអាចចាក់ភ្លេង Background បានទេ: ${e.message}")
                                bgmPlayer = null
                            }
                        } else if (audioMode == 0) {
                            safeStatus("⚠️ មិនអាចច្រោះសំឡេងដើមបានទេ; Preview នឹងមិនចាក់សំឡេងវីដេអូដើម")
                        }
                        videoView.setVideoURI(vUri)
                        videoView.start()
                        startSubtitleTracking()
                        val ticker = object : Runnable {
                            override fun run() {
                                if (!isPreviewMode || isFinishing || isDestroyed) return
                                try {
                                    if (videoView.isPlaying) {
                                        val posMs = videoView.currentPosition
                                        updateActiveSubtitle(posMs)
                                        syncPreviewBgm(posMs)
                                        adjustPreviewVideoRate(posMs)
                                        if (lastVideoPosMs < 0 || posMs < lastVideoPosMs || posMs - lastVideoPosMs > 1000) {
                                            lastTriggeredSegmentIdx = -1
                                            previewVoiceQueue.clear()
                                            queuedPreviewSegmentIds.clear()
                                            val current = segments.firstOrNull { seg ->
                                                val (startSec, durationSec) = parseTimeRangeSec(seg.time)
                                                posMs in (startSec * 1000f).toInt()..((startSec + durationSec) * 1000f).toInt()
                                            }
                                            if (current != null) {
                                                previewVoiceQueue.add(current)
                                                queuedPreviewSegmentIds.add(current.index)
                                            }
                                        } else {
                                            for (seg in segments) {
                                                val startMs = (parseTimeRangeSec(seg.time).first * 1000f).toInt()
                                                if (startMs > lastVideoPosMs && startMs <= posMs &&
                                                    queuedPreviewSegmentIds.add(seg.index)
                                                ) {
                                                    previewVoiceQueue.add(seg)
                                                }
                                            }
                                        }
                                        lastVideoPosMs = posMs
                                        if (mediaPlayer?.isPlaying != true && previewVoiceQueue.isNotEmpty()) {
                                            val seg = previewVoiceQueue.removeAt(0)
                                            val af = seg.audioFile
                                            if (af != null && af.exists()) {
                                                lastTriggeredSegmentIdx = seg.index
                                                playAudioFile(af, "🎧 Preview (ខ្មែរ) — ឃ្លាទី ${seg.index}/${segments.size}")
                                            }
                                        }
                                    }
                                } catch (_: Exception) {}
                                previewHandler.postDelayed(this, 120)
                            }
                        }
                        previewTicker = ticker
                        previewHandler.post(ticker)
                    } else {
                        playSegmentsSequentially(0)
                    }
                }
            }.start()
        } catch (e: Exception) {
            safeStatus("Preview Error: ${e.message}")
        }
    }

    private fun playSegmentsSequentially(idx: Int) {
        if (!isPreviewMode || isFinishing || isDestroyed || idx >= segments.size) {
            if (isPreviewMode) tvStatus.text = "✅ ចាក់ Preview ខ្មែរចប់រួចរាល់"
            return
        }

        val seg = segments[idx]
        updateActiveSubtitle((parseTimeRangeSec(seg.time).first * 1000f).toInt())
        val af = seg.audioFile
        if (af == null || !af.exists()) {
            playSegmentsSequentially(idx + 1)
            return
        }
        playAudioFile(af, "🎧 Preview (ខ្មែរ) — ឃ្លាទី ${seg.index}/${segments.size}") {
            playSegmentsSequentially(idx + 1)
        }
    }

    private fun syncPreviewBgm(positionMs: Int) {
        if (!isPreviewMode || previewVideoFile != null) return
        val player = bgmPlayer ?: return
        try {
            if (abs(player.currentPosition - positionMs) > 450) player.seekTo(positionMs)
            if (videoView.isPlaying && !player.isPlaying) player.start()
            if (!videoView.isPlaying && player.isPlaying) player.pause()
        } catch (_: Exception) {}
    }

    private fun adjustPreviewVideoRate(positionMs: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || !isPreviewMode || previewVideoFile != null) return
        val seg = segments.firstOrNull { candidate ->
            val (startSec, durationSec) = parseTimeRangeSec(candidate.time)
            positionMs >= (startSec * 1000f).toInt() &&
                positionMs <= ((startSec + durationSec) * 1000f).toInt()
        }
        val rate = if (seg != null) {
            val slotDuration = parseTimeRangeSec(seg.time).second.coerceAtLeast(0.1f)
            val charsPerSecond = seg.kh.count { !it.isWhitespace() } / slotDuration
            if (charsPerSecond > 6f) 0.90f else 1.0f
        } else 1.0f
        try {
            val player = videoMediaPlayer ?: return
            player.playbackParams = player.playbackParams.setSpeed(rate).setPitch(1f)
        } catch (_: Exception) {}
    }

    /**
     * Time-stretches 16-bit mono PCM by [speed] (0.5f..2.0f) using Hann-windowed OLA
     * so speaking speed changes without altering vocal pitch (no chipmunk effect).
     */
    private fun timeStretchPcmNoPitch(pcm: ByteArray, sampleRate: Int, speed: Float): ByteArray {
        val sp = speed.coerceIn(0.5f, 2.0f)
        if (sp in 0.98f..1.02f) return pcm
        val inSamples = pcm.size / 2
        if (inSamples < 1024) return pcm

        val inBuf = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)
        val src = ShortArray(inSamples) { i -> inBuf.getShort(i * 2) }

        val winSize = (sampleRate / 25).coerceAtLeast(512).let { if (it % 2 == 0) it else it + 1 }
        val synHop = winSize / 2
        val anaHop = (synHop * sp).toDouble()

        val outSamples = (inSamples / sp).toInt().coerceAtLeast(winSize)
        val acc = DoubleArray(outSamples + winSize)
        val norm = DoubleArray(outSamples + winSize)
        val hann = DoubleArray(winSize) { i -> 0.5 * (1.0 - cos(2.0 * PI * i / (winSize - 1))) }

        var outPos = 0
        var inPosD = 0.0
        while (outPos < outSamples) {
            val inPos = inPosD.toInt()
            if (inPos >= inSamples) break
            for (i in 0 until winSize) {
                val sIdx = inPos + i
                if (sIdx < inSamples && outPos + i < acc.size) {
                    val w = hann[i]
                    acc[outPos + i] += src[sIdx] * w
                    norm[outPos + i] += w
                }
            }
            outPos += synHop
            inPosD += anaHop
        }

        val out = ByteArray(outSamples * 2)
        val outBuf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until outSamples) {
            val v = if (norm[i] > 1e-6) acc[i] / norm[i] else acc[i]
            outBuf.putShort(i * 2, v.toInt().coerceIn(-32768, 32767).toShort())
        }
        return out
    }

    private fun fitDurationPcm(pcm: ByteArray, sampleRate: Int, targetDurationSec: Float): ByteArray {
        val origSamples = pcm.size / 2
        if (origSamples <= 0 || targetDurationSec <= 0.5f) return pcm
        val origDurationSec = origSamples / sampleRate.toFloat()
        if (origDurationSec <= targetDurationSec * 1.05f) return pcm
        val speed = (origDurationSec / targetDurationSec).coerceIn(1.0f, 1.35f)
        return timeStretchPcmNoPitch(pcm, sampleRate, speed)
    }

    private fun scalePcmVolume(pcm: ByteArray, gain: Float): ByteArray {
        if (pcm.isEmpty()) return pcm
        val out = ByteArray(pcm.size)
        val inBuf = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)
        val outBuf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until pcm.size / 2) {
            val s = (inBuf.getShort(i * 2) * gain).toInt().coerceIn(-32768, 32767).toShort()
            outBuf.putShort(i * 2, s)
        }
        return out
    }

    private fun applyAutoDuckingPcm(
        bgmPcm: ByteArray,
        sampleRate: Int,
        speechIntervals: List<Pair<Int, Int>>,
        duckGain: Float = 0.20f,
        idleGain: Float = 0.30f
    ): ByteArray {
        val totalSamples = bgmPcm.size / 2
        if (totalSamples == 0) return bgmPcm
        val isSpeech = BooleanArray(totalSamples)
        for ((s, e) in speechIntervals) {
            val start = s.coerceIn(0, totalSamples - 1)
            val end = e.coerceIn(start, totalSamples)
            for (i in start until end) isSpeech[i] = true
        }
        val out = ByteArray(bgmPcm.size)
        val inBuf = ByteBuffer.wrap(bgmPcm).order(ByteOrder.LITTLE_ENDIAN)
        val outBuf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        val rampStep = 1.0f / (sampleRate * 0.15f).coerceAtLeast(1f)
        var currentGain = idleGain
        for (i in 0 until totalSamples) {
            val targetGain = if (isSpeech[i]) duckGain else idleGain
            if (currentGain < targetGain) {
                currentGain = minOf(targetGain, currentGain + rampStep)
            } else if (currentGain > targetGain) {
                currentGain = maxOf(targetGain, currentGain - rampStep)
            }
            val s = (inBuf.getShort(i * 2) * currentGain).toInt().coerceIn(-32768, 32767).toShort()
            outBuf.putShort(i * 2, s)
        }
        return out
    }

    private fun filterDialogueBandPcm(pcm: ByteArray, sampleRate: Int): ByteArray {
        if (pcm.isEmpty()) return pcm
        val frequencies = intArrayOf(300, 550, 900, 1400, 2100, 2800, 3400)
        val q = 0.7
        val input = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)
        val samples = ShortArray(pcm.size / 2) { i -> input.getShort(i * 2) }
        for (frequency in frequencies) {
            val omega = 2.0 * PI * frequency.coerceAtMost(sampleRate / 2 - 1) / sampleRate
            val cosine = cos(omega)
            val alpha = kotlin.math.sin(omega) / (2.0 * q)
            val a0 = 1.0 + alpha
            val b0 = 1.0 / a0
            val b1 = -2.0 * cosine / a0
            val b2 = b0
            val a1 = -2.0 * cosine / a0
            val a2 = (1.0 - alpha) / a0
            var x1 = 0.0
            var x2 = 0.0
            var y1 = 0.0
            var y2 = 0.0
            for (i in samples.indices) {
                val x0 = samples[i].toDouble()
                val y0 = b0 * x0 + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
                samples[i] = y0.toInt().coerceIn(-32768, 32767).toShort()
                x2 = x1
                x1 = x0
                y2 = y1
                y1 = y0
            }
        }
        val filtered = ByteArray(samples.size * 2)
        val out = ByteBuffer.wrap(filtered).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEachIndexed { index, sample -> out.putShort(index * 2, sample) }
        return filtered
    }

    private fun speechIntervalsForSegments(sampleRate: Int): List<Pair<Int, Int>> =
        segments.map { seg ->
            val (startSec, durationSec) = parseTimeRangeSec(seg.time)
            val start = (startSec * sampleRate).toInt().coerceAtLeast(0)
            val end = ((startSec + durationSec) * sampleRate).toInt().coerceAtLeast(start)
            start to end
        }

    private fun processBackgroundAudio(rawPcm: ByteArray, sampleRate: Int): ByteArray {
        if (audioMode == 1) return ByteArray(rawPcm.size)
        val filtered = filterDialogueBandPcm(rawPcm, sampleRate)
        return applyAutoDuckingPcm(
            filtered,
            sampleRate,
            speechIntervalsForSegments(sampleRate),
            duckGain = 0.18f,
            idleGain = 0.30f
        )
    }

    private fun prepareBgmPreviewTrack(videoUri: Uri): File? {
        val raw = decodeAudioToMonoPcm(videoUri, 24000, centerCancel = true)
        if (raw.isEmpty()) return null
        val processed = processBackgroundAudio(raw, 24000)
        val out = File(cacheDir, "preview_bgm_${audioMode}.m4a")
        encodePcmToAac(processed, 24000, out)
        return out.takeIf { it.exists() && it.length() > 0L }
    }

    private fun exportFullVideo(videoUri: Uri) {
        Thread {
            try {
                val rawBgm = try { decodeAudioToMonoPcm(videoUri, 24000, centerCancel = true) } catch (_: Exception) { ByteArray(0) }
                val maxEndSec = segments.maxOfOrNull {
                    val (s, d) = parseTimeRangeSec(it.time)
                    s + d
                } ?: 5f
                val voiceBufferSize = maxOf(rawBgm.size, ((maxEndSec + 2f) * 24000f).toInt() * 2)
                var fullVoicePcm = ByteArray(voiceBufferSize)
                val speechIntervals = mutableListOf<Pair<Int, Int>>()
                var generatedCount = 0
                var phoneTtsCount = 0
                var nextSpeechSample = 0

                for (seg in segments.sortedBy { parseTimeRangeSec(it.time).first }) {
                    if (seg.kh.isBlank()) continue
                    safeStatus("🎙️ កំពុងបង្កើត & បញ្ចូលសំឡេងឃ្លាទី ${seg.index}/${segments.size}...")
                    val (startSec, durSec) = parseTimeRangeSec(seg.time)
                    val audioFile = ensureSegmentAudio(seg)
                    if (audioFile == null || !audioFile.exists()) {
                        safeStatus("⚠️ មិនអាចបង្កើតសំឡេងឃ្លាទី ${seg.index} បានទេ — បន្តឃ្លាបន្ទាប់...")
                        continue
                    }
                    if (audioFile.name.endsWith("_tts.wav")) phoneTtsCount++
                    val decodedPcm = decodeAudioToMonoPcm(audioFile, 24000)
                    val sourceDuration = decodedPcm.size / 2 / 24000f
                    val characterRate = seg.kh.count { !it.isWhitespace() } / (5f * durSec.coerceAtLeast(0.1f))
                    val durationRate = sourceDuration / durSec.coerceAtLeast(0.1f)
                    val speechRate = maxOf(voiceSpeed, characterRate, durationRate).coerceIn(1.0f, 1.35f)
                    val segPcm = timeStretchPcmNoPitch(decodedPcm, 24000, speechRate)
                    if (segPcm.isNotEmpty()) {
                        generatedCount++
                        val requestedStartSample = (startSec * 24000f).toInt().coerceAtLeast(0)
                        val startSample = maxOf(requestedStartSample, nextSpeechSample)
                        val startByte = startSample * 2
                        val requiredBytes = startByte + segPcm.size
                        if (requiredBytes > fullVoicePcm.size) {
                            fullVoicePcm = fullVoicePcm.copyOf(requiredBytes)
                        }
                        System.arraycopy(segPcm, 0, fullVoicePcm, startByte, segPcm.size)
                        val endSample = startSample + segPcm.size / 2
                        speechIntervals.add(startSample to endSample)
                        nextSpeechSample = endSample
                    }
                }

                if (generatedCount == 0) {
                    val hint = if (lastEdgeTtsError.isNotBlank()) " ($lastEdgeTtsError)" else ""
                    safeStatus("⚠️ មិនអាចបង្កើតសំឡេងឃ្លាណាមួយបានទេ$hint")
                    return@Thread
                }

                safeStatus("⏳ កំពុងផ្គុំសំឡេងខ្មែរ + ភ្លេងដើម (Auto-Ducking) ជា MP4...")
                val duckedBgm = if (audioMode == 1) {
                    ByteArray(rawBgm.size)
                } else {
                    applyAutoDuckingPcm(
                        filterDialogueBandPcm(rawBgm, 24000),
                        24000,
                        speechIntervals,
                        duckGain = 0.18f,
                        idleGain = 0.30f
                    )
                }
                val mixedPcm = mixPcmAudio(duckedBgm, fullVoicePcm)
                val tempAac = File(cacheDir, "full_dub.m4a")
                encodePcmToAac(mixedPcm, 24000, tempAac)

                val fileName = "KhmerDub_Pro_${System.currentTimeMillis()}.mp4"
                val outVideo = try {
                    val pubDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    if (!pubDir.exists()) pubDir.mkdirs()
                    val candidate = File(pubDir, fileName)
                    muxVideoAndAudio(videoUri, tempAac, candidate)
                    candidate
                } catch (_: Exception) {
                    val fallbackDir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: cacheDir
                    if (!fallbackDir.exists()) fallbackDir.mkdirs()
                    val fallbackFile = File(fallbackDir, fileName)
                    muxVideoAndAudio(videoUri, tempAac, fallbackFile)
                    fallbackFile
                }

                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    previewVideoFile = outVideo
                    val ttsNote = if (phoneTtsCount > 0) " • 📱 Phone TTS: $phoneTtsCount" else ""
                    tvStatus.text = if (generatedCount == segments.size) {
                        "✅ រួចរាល់!$ttsNote រក្សាទុកនៅ ${outVideo.name}"
                    } else {
                        "✅ រួចរាល់ ($generatedCount/${segments.size} ឃ្លាមានសំឡេង$ttsNote) — ${outVideo.name}"
                    }
                }
            } catch (e: Exception) {
                safeStatus("Export Error: ${e.message}")
            }
        }.start()
    }

    private fun addWavHeader(pcm: ByteArray, sampleRate: Int): ByteArray { val h = ByteArray(44); val total = pcm.size + 36; val byteRate = sampleRate * 2; h[0]=82;h[1]=73;h[2]=70;h[3]=70; h[4]=(total and 0xff).toByte();h[5]=(total shr 8 and 0xff).toByte();h[6]=(total shr 16 and 0xff).toByte();h[7]=(total shr 24 and 0xff).toByte(); h[8]=87;h[9]=65;h[10]=86;h[11]=69;h[12]=102;h[13]=109;h[14]=116;h[15]=32; h[16]=16;h[20]=1;h[22]=1; h[24]=(sampleRate and 0xff).toByte();h[25]=(sampleRate shr 8 and 0xff).toByte();h[26]=(sampleRate shr 16 and 0xff).toByte();h[27]=(sampleRate shr 24 and 0xff).toByte(); h[28]=(byteRate and 0xff).toByte();h[29]=(byteRate shr 8 and 0xff).toByte();h[30]=(byteRate shr 16 and 0xff).toByte();h[31]=(byteRate shr 24 and 0xff).toByte(); h[32]=2;h[34]=16;h[36]=100;h[37]=97;h[38]=116;h[39]=97; h[40]=(pcm.size and 0xff).toByte();h[41]=(pcm.size shr 8 and 0xff).toByte();h[42]=(pcm.size shr 16 and 0xff).toByte();h[43]=(pcm.size shr 24 and 0xff).toByte(); return h + pcm }

    private fun trimWavSilenceInPlace(file: File): Boolean {
        return try {
            val sampleRate = 24000
            val pcm = decodeAudioToMonoPcm(file, sampleRate)
            if (pcm.size < sampleRate / 5 * 2) return false
            val samples = ShortArray(pcm.size / 2)
            val input = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)
            for (i in samples.indices) samples[i] = input.getShort(i * 2)

            val windowSize = sampleRate / 100
            val windowRms = FloatArray((samples.size + windowSize - 1) / windowSize)
            for (window in windowRms.indices) {
                val start = window * windowSize
                val end = minOf(start + windowSize, samples.size)
                var sumSquares = 0.0
                for (i in start until end) {
                    val value = samples[i].toDouble()
                    sumSquares += value * value
                }
                windowRms[window] = sqrt(sumSquares / (end - start)).toFloat()
            }
            val peakRms = windowRms.maxOrNull() ?: return false
            val threshold = maxOf(180f, peakRms * 0.04f)
            val firstVoiceWindow = windowRms.indexOfFirst { it >= threshold }
            val lastVoiceWindow = windowRms.indexOfLast { it >= threshold }
            if (firstVoiceWindow < 0 || lastVoiceWindow < firstVoiceWindow) return false

            val paddingSamples = sampleRate / 12
            val firstSample = (firstVoiceWindow * windowSize - paddingSamples).coerceAtLeast(0)
            val lastSampleExclusive = minOf(
                samples.size,
                (lastVoiceWindow + 1) * windowSize + paddingSamples
            )
            val trimmed = ByteArray((lastSampleExclusive - firstSample) * 2)
            val output = ByteBuffer.wrap(trimmed).order(ByteOrder.LITTLE_ENDIAN)
            for (i in firstSample until lastSampleExclusive) output.putShort(samples[i])
            file.writeBytes(addWavHeader(trimmed, sampleRate))
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun resampleMonoShortPcm(mono: ShortArray, srcRate: Int, targetRate: Int): ByteArray {
        val frameCount = mono.size
        if (frameCount <= 0) return ByteArray(0)
        if (srcRate <= 0 || srcRate == targetRate) {
            val res = ByteArray(frameCount * 2)
            ByteBuffer.wrap(res).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(mono)
            return res
        }
        val outFrames = ((frameCount.toLong() * targetRate) / srcRate).toInt().coerceAtLeast(1)
        val res = ByteArray(outFrames * 2)
        val resBuf = ByteBuffer.wrap(res).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until outFrames) {
            val srcPos = i.toDouble() * srcRate / targetRate
            val i0 = srcPos.toInt().coerceIn(0, frameCount - 1)
            val i1 = (i0 + 1).coerceIn(0, frameCount - 1)
            val frac = srcPos - i0
            val sample = (mono[i0] * (1.0 - frac) + mono[i1] * frac).toInt().coerceIn(-32768, 32767).toShort()
            resBuf.putShort(i * 2, sample)
        }
        return res
    }

    private fun decodeWavFileToMonoPcm(file: File, targetRate: Int, centerCancel: Boolean = false): ByteArray? {
        return try {
            val bytes = file.readBytes()
            if (bytes.size < 44) return null
            if (bytes[0] != 'R'.code.toByte() || bytes[1] != 'I'.code.toByte() ||
                bytes[2] != 'F'.code.toByte() || bytes[3] != 'F'.code.toByte() ||
                bytes[8] != 'W'.code.toByte() || bytes[9] != 'A'.code.toByte() ||
                bytes[10] != 'V'.code.toByte() || bytes[11] != 'E'.code.toByte()
            ) {
                return null
            }

            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            var audioFormat = 1
            var channels = 1
            var srcRate = targetRate
            var bitsPerSample = 16
            var dataOffset = -1
            var dataSize = 0

            var pos = 12
            while (pos + 8 <= bytes.size) {
                val chunkId = String(bytes, pos, 4, Charsets.US_ASCII)
                val chunkSize = bb.getInt(pos + 4)
                val chunkDataPos = pos + 8
                if (chunkSize < 0 || chunkDataPos > bytes.size) break
                when (chunkId) {
                    "fmt " -> if (chunkSize >= 16 && chunkDataPos + 16 <= bytes.size) {
                        audioFormat = bb.getShort(chunkDataPos).toInt() and 0xFFFF
                        channels = (bb.getShort(chunkDataPos + 2).toInt() and 0xFFFF).coerceAtLeast(1)
                        srcRate = bb.getInt(chunkDataPos + 4).coerceAtLeast(1)
                        bitsPerSample = (bb.getShort(chunkDataPos + 14).toInt() and 0xFFFF).coerceAtLeast(8)
                    }
                    "data" -> {
                        dataOffset = chunkDataPos
                        dataSize = minOf(chunkSize, bytes.size - chunkDataPos)
                        break
                    }
                }
                pos = chunkDataPos + chunkSize + (chunkSize and 1)
            }

            if (dataOffset < 0 || dataSize <= 0) return null
            if (audioFormat != 1 && audioFormat != 3) return null // PCM integer or float

            val bytesPerSample = bitsPerSample / 8
            val frameBytes = bytesPerSample * channels
            if (frameBytes <= 0) return null
            val frameCount = dataSize / frameBytes
            if (frameCount <= 0) return ByteArray(0)

            val mono = ShortArray(frameCount)
            for (i in 0 until frameCount) {
                val leftOffset = dataOffset + i * frameBytes
                fun readSample(sampleOffset: Int): Int {
                    val sampleVal = when {
                        audioFormat == 3 && bitsPerSample == 32 ->
                            (bb.getFloat(sampleOffset).coerceIn(-1f, 1f) * 32767f).toInt()
                        bitsPerSample == 16 -> bb.getShort(sampleOffset).toInt()
                        bitsPerSample == 8 -> ((bytes[sampleOffset].toInt() and 0xFF) - 128) shl 8
                        else -> 0
                    }
                    return sampleVal
                }
                val sample = if (centerCancel && channels >= 2) {
                    (readSample(leftOffset) - readSample(leftOffset + bytesPerSample)) / 2
                } else {
                    var sum = 0
                    for (c in 0 until channels) sum += readSample(leftOffset + c * bytesPerSample)
                    sum / channels
                }
                mono[i] = sample.coerceIn(-32768, 32767).toShort()
            }
            resampleMonoShortPcm(mono, srcRate, targetRate)
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeAudioToMonoPcm(source: Any, targetRate: Int, centerCancel: Boolean = false): ByteArray {
        if (source is File && source.name.endsWith(".wav", ignoreCase = true)) {
            decodeWavFileToMonoPcm(source, targetRate, centerCancel)?.let { return it }
        }
        val ext = MediaExtractor()
        var dec: MediaCodec? = null
        try {
            when (source) {
                is File -> ext.setDataSource(source.absolutePath)
                is Uri -> ext.setDataSource(this, source, null)
                else -> return ByteArray(0)
            }
            var track = -1
            var fmt: MediaFormat? = null
            for (i in 0 until ext.trackCount) {
                val f = ext.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    track = i
                    fmt = f
                    break
                }
            }
            if (track == -1 || fmt == null) return ByteArray(0)
            ext.selectTrack(track)

            var srcRate = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) else targetRate
            var channels = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1

            dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            dec.configure(fmt, null, null, 0)
            dec.start()

            val out = ByteArrayOutputStream()
            val info = MediaCodec.BufferInfo()
            var inputEos = false
            var outputEos = false
            while (!outputEos) {
                if (!inputEos) {
                    val inIdx = dec.dequeueInputBuffer(10000)
                    if (inIdx >= 0) {
                        val buf = dec.getInputBuffer(inIdx)!!
                        val sz = ext.readSampleData(buf, 0)
                        if (sz < 0) {
                            dec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEos = true
                        } else {
                            dec.queueInputBuffer(inIdx, 0, sz, ext.sampleTime, 0)
                            ext.advance()
                        }
                    }
                }
                var outIdx = dec.dequeueOutputBuffer(info, 10000)
                while (outIdx >= 0 || outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val of = dec.outputFormat
                        if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) srcRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    } else if (outIdx >= 0) {
                        val buf = dec.getOutputBuffer(outIdx)!!
                        if (info.size > 0) {
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            val chunk = ByteArray(info.size)
                            buf.get(chunk)
                            out.write(chunk)
                        }
                        dec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputEos = true
                            break
                        }
                    }
                    outIdx = dec.dequeueOutputBuffer(info, 0)
                }
            }

            val raw = out.toByteArray()
            if (raw.isEmpty()) return raw

            val ch = channels.coerceAtLeast(1)
            val frameCount = raw.size / (2 * ch)
            if (frameCount <= 0) return ByteArray(0)
            val inBuf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            val mono = ShortArray(frameCount)
            for (i in 0 until frameCount) {
                if (centerCancel && ch >= 2) {
                    val left = inBuf.getShort(i * ch * 2).toInt()
                    val right = inBuf.getShort((i * ch + 1) * 2).toInt()
                    mono[i] = ((left - right) / 2).toShort()
                } else {
                    var sum = 0
                    for (c in 0 until ch) {
                        sum += inBuf.getShort((i * ch + c) * 2).toInt()
                    }
                    mono[i] = (sum / ch).toShort()
                }
            }

            if (srcRate == targetRate) {
                val res = ByteArray(frameCount * 2)
                ByteBuffer.wrap(res).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(mono)
                return res
            }

            val outFrames = ((frameCount.toLong() * targetRate) / srcRate).toInt().coerceAtLeast(1)
            val res = ByteArray(outFrames * 2)
            val resBuf = ByteBuffer.wrap(res).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until outFrames) {
                val srcPos = i.toDouble() * srcRate / targetRate
                val i0 = srcPos.toInt().coerceIn(0, frameCount - 1)
                val i1 = (i0 + 1).coerceIn(0, frameCount - 1)
                val frac = srcPos - i0
                val sample = (mono[i0] * (1.0 - frac) + mono[i1] * frac).toInt().coerceIn(-32768, 32767).toShort()
                resBuf.putShort(i * 2, sample)
            }
            return res
        } finally {
            try { dec?.stop() } catch (_: Exception) {}
            try { dec?.release() } catch (_: Exception) {}
            try { ext.release() } catch (_: Exception) {}
        }
    }
    private fun mixPcmAudio(bgm: ByteArray, voice: ByteArray): ByteArray {
        val maxLen = maxOf(bgm.size, voice.size); val res = ByteArray(maxLen)
        val bBuf = ByteBuffer.wrap(bgm).order(ByteOrder.LITTLE_ENDIAN); val vBuf = ByteBuffer.wrap(voice).order(ByteOrder.LITTLE_ENDIAN); val rBuf = ByteBuffer.wrap(res).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until maxLen / 2) {
            val b = if (i * 2 + 1 < bgm.size) bBuf.getShort(i * 2).toInt() else 0
            val v = if (i * 2 + 1 < voice.size) vBuf.getShort(i * 2).toInt() else 0
            rBuf.putShort(i * 2, (b + v).coerceIn(-32768, 32767).toShort())
        }
        return res
    }

    private fun encodePcmToAac(pcm: ByteArray, rate: Int, outFile: File) {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1).apply { setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC); setInteger(MediaFormat.KEY_BIT_RATE, 96000) }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC); encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); encoder.start()
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); var trackIdx = -1; var started = false; val info = MediaCodec.BufferInfo(); var offset = 0; var pts = 0L; var inputDone = false; var done = false
        while (!done) {
            if (!inputDone) {
                val inIdx = encoder.dequeueInputBuffer(10000)
                if (inIdx >= 0) {
                    val buf = encoder.getInputBuffer(inIdx)!!; buf.clear()
                    if (offset >= pcm.size) {
                        encoder.queueInputBuffer(inIdx, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        val len = min(buf.remaining(), pcm.size - offset); buf.put(pcm, offset, len); encoder.queueInputBuffer(inIdx, 0, len, pts, 0); offset += len; pts += (len / 2) * 1_000_000L / rate
                    }
                }
            }
            var outIdx = encoder.dequeueOutputBuffer(info, 10000)
            while (outIdx >= 0) {
                val outBuf = encoder.getOutputBuffer(outIdx)!!
                if ((info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) info.size = 0
                if (info.size > 0) {
                    if (!started) { trackIdx = muxer.addTrack(encoder.outputFormat); muxer.start(); started = true }
                    outBuf.position(info.offset); outBuf.limit(info.offset + info.size); muxer.writeSampleData(trackIdx, outBuf, info)
                }
                encoder.releaseOutputBuffer(outIdx, false); if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) done = true; outIdx = encoder.dequeueOutputBuffer(info, 0)
            }
        }
        encoder.stop(); encoder.release(); if (started) { muxer.stop(); muxer.release() }
    }

    private fun muxVideoAndAudio(videoUri: Uri, audioFile: File, outFile: File) {
        val vExt = MediaExtractor().apply { setDataSource(this@MainActivity, videoUri, null) }; val aExt = MediaExtractor().apply { setDataSource(audioFile.absolutePath) }
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); var vTrack = -1; var vMux = -1
        for (i in 0 until vExt.trackCount) { val f = vExt.getTrackFormat(i); if (f.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) { vTrack = i; vExt.selectTrack(i); vMux = muxer.addTrack(f); muxer.setOrientationHint(if (f.containsKey(MediaFormat.KEY_ROTATION)) f.getInteger(MediaFormat.KEY_ROTATION) else 0); break } }
        var aTrack = -1; var aMux = -1
        for (i in 0 until aExt.trackCount) { val f = aExt.getTrackFormat(i); if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { aTrack = i; aExt.selectTrack(i); aMux = muxer.addTrack(f); break } }
        muxer.start(); val buf = ByteBuffer.allocate(1024 * 1024); val info = MediaCodec.BufferInfo()
        if (vTrack >= 0) while (true) { val s = vExt.readSampleData(buf, 0); if (s < 0) break; info.set(0, s, vExt.sampleTime, vExt.sampleFlags); muxer.writeSampleData(vMux, buf, info); vExt.advance() }
        if (aTrack >= 0) while (true) { val s = aExt.readSampleData(buf, 0); if (s < 0) break; info.set(0, s, aExt.sampleTime, aExt.sampleFlags); muxer.writeSampleData(aMux, buf, info); aExt.advance() }
        muxer.stop(); muxer.release(); vExt.release(); aExt.release()
    }

    private fun isNewerVersion(remote: String, current: String): Boolean {
        val rParts = remote.trim().removePrefix("v").removePrefix("V").split(".").map { it.toIntOrNull() ?: 0 }
        val cParts = current.trim().removePrefix("v").removePrefix("V").split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(rParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }

    private fun checkForUpdates(manual: Boolean = false) {
        if (manual) safeStatus("⏳ កំពុងពិនិត្យកំណែថ្មី...")
        Thread {
            try {
                val url = URL("https://api.github.com/repos/hormphearon557-collab/Khmer-AI-Dubber/releases/latest")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "Khmer-AI-Dubber")
                    connectTimeout = 8000
                    readTimeout = 8000
                }
                if (conn.responseCode !in 200..299) {
                    if (manual) safeStatus("⚠️ មិនអាចពិនិត្យកំណែថ្មីបានទេ (HTTP ${conn.responseCode})")
                    return@Thread
                }
                val body = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { it.readText() }
                val json = JSONObject(body)
                val latestTag = json.optString("tag_name", "").trim()
                if (latestTag.isEmpty()) {
                    if (manual) safeStatus("⚠️ រកមិនឃើញព័ត៌មានកំណែថ្មីទេ")
                    return@Thread
                }

                val pInfo = packageManager.getPackageInfo(packageName, 0)
                val currentVersion = pInfo.versionName ?: "1.0.0"
                if (!isNewerVersion(latestTag, currentVersion)) {
                    if (manual) safeStatus("✅ អ្នកកំពុងប្រើកំណែថ្មីបំផុតហើយ (v${currentVersion.removePrefix("v")})")
                    return@Thread
                }

                val assets = json.optJSONArray("assets") ?: return@Thread
                var apkUrl: String? = null
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    if (asset.optString("name", "").endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url", "")
                        if (apkUrl.isNotEmpty()) break
                    }
                }
                if (apkUrl.isNullOrEmpty()) {
                    if (manual) safeStatus("⚠️ រកមិនឃើញឯកសារ APK ក្នុងកំណែថ្មីទេ")
                    return@Thread
                }

                val notes = json.optString("body", "").trim()
                val downloadUrl = apkUrl
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    val msg = buildString {
                        append("Current version: v${currentVersion.removePrefix("v")}\n")
                        append("New version: $latestTag")
                        if (notes.isNotEmpty()) append("\n\n$notes")
                    }
                    AlertDialog.Builder(this)
                        .setTitle("មានកំណែថ្មី (Update Available)")
                        .setMessage(msg)
                        .setCancelable(false)
                        .setPositiveButton("Update Now") { _, _ ->
                            downloadAndInstallApk(downloadUrl)
                        }
                        .setNegativeButton("Later", null)
                        .show()
                }
            } catch (_: Exception) {
                if (manual) safeStatus("⚠️ មិនអាចពិនិត្យកំណែថ្មីបានទេ (សូមពិនិត្យអ៊ីនធឺណិត)")
            }
        }.start()
    }

    private fun downloadAndInstallApk(initialUrl: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            Toast.makeText(this, "Please allow installing unknown apps, then tap Update Now again.", Toast.LENGTH_LONG).show()
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            } catch (e: Exception) {
                safeStatus("Unable to open install permission settings: ${e.message}")
            }
            return
        }
        tvStatus.text = "⏳ កំពុងទាញយកកំណែថ្មី..."
        Thread {
            try {
                var currentUrl = initialUrl
                var conn: HttpURLConnection
                var redirects = 0
                while (true) {
                    conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "Khmer-AI-Dubber")
                        connectTimeout = 15000
                        readTimeout = 60000
                    }
                    val code = conn.responseCode
                    if (code in 300..399 && redirects < 5) {
                        val loc = conn.getHeaderField("Location") ?: break
                        conn.disconnect()
                        currentUrl = loc
                        redirects++
                        continue
                    }
                    break
                }
                if (conn.responseCode !in 200..299) {
                    val code = conn.responseCode
                    conn.disconnect()
                    runOnUiThread { tvStatus.text = "Update download failed (HTTP $code)" }
                    return@Thread
                }
                val totalBytes = conn.contentLengthLong
                val updatesDir = File(cacheDir, "updates").apply { mkdirs() }
                val apkFile = File(updatesDir, "update.apk")
                if (apkFile.exists()) apkFile.delete()

                conn.inputStream.use { input ->
                    FileOutputStream(apkFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var downloaded = 0L
                        var lastPct = -1
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0) {
                                val pct = ((downloaded * 100) / totalBytes).toInt()
                                if (pct != lastPct && pct % 5 == 0) {
                                    lastPct = pct
                                    runOnUiThread { tvStatus.text = "⏳ កំពុងទាញយកកំណែថ្មី... $pct%" }
                                }
                            }
                        }
                    }
                }
                conn.disconnect()

                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    try {
                        tvStatus.text = "✅ ទាញយករួចរាល់! កំពុងបើកការដំឡើង..."
                        val apkUri = FileProvider.getUriForFile(this, "$packageName.fileprovider", apkFile)
                        val installIntent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(apkUri, "application/vnd.android.package-archive")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        startActivity(installIntent)
                    } catch (e: Exception) {
                        tvStatus.text = "Install Error: ${e.message}"
                    }
                }
            } catch (e: Exception) {
                safeStatus("Update Error: ${e.message}")
            }
        }.start()
    }

    override fun onDestroy() {
        stopPreviewSync()
        try {
            androidTts?.stop()
            androidTts?.shutdown()
        } catch (_: Exception) {}
        androidTts = null
        androidTtsReady = false
        super.onDestroy()
    }
}
