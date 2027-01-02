package com.khmer.dub

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.media.*
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Base64
import android.view.LayoutInflater
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min

data class DubSegment(
    val index: Int,
    val time: String,
    val src: String,
    var kh: String,
    var character: String = "FEMALE",
    var acting: String = "និយាយធម្មជាតិ",
    var vocalDelivery: String = "",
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

data class GeminiApiResult(
    val isSuccess: Boolean,
    val code: Int,
    val body: String,
    val modelUsed: String
)

class MainActivity : AppCompatActivity() {

    companion object {
        private const val PREF_GEMINI_MODEL = "gemini_model"
        private const val PREF_GEMINI_API_KEY = "gemini_api_key"
        private const val DEFAULT_GEMINI_MODEL = "gemini-3.8-flash"
        private val GEMINI_MODELS = arrayOf(
            "gemini-3.8-flash",
            "gemini-2.5-flash"
        )
        private val FALLBACK_GEMINI_MODELS = listOf(
            "gemini-2.5-flash"
        )
        private const val GEMINI_MAX_RETRIES = 3
        private const val GEMINI_RETRY_DELAY_MS = 2000L
    }

    private lateinit var videoView: VideoView
    private lateinit var tvStatus: TextView
    private lateinit var llSegments: LinearLayout
    private lateinit var btnTabOriginal: Button
    private lateinit var btnTabPreview: Button
    private lateinit var btnVoiceAi: Button
    private lateinit var btnVoiceHuman: Button
    private lateinit var tvVoiceSpeed: TextView
    private lateinit var seekVoiceSpeed: SeekBar

    private var originalVideoUri: Uri? = null
    private var previewVideoFile: File? = null
    private var isPreviewMode = false
    private val segments = mutableListOf<DubSegment>()
    private var mediaPlayer: MediaPlayer? = null
    private var videoMediaPlayer: MediaPlayer? = null
    private val previewHandler = Handler(Looper.getMainLooper())
    private var previewTicker: Runnable? = null
    private var lastTriggeredSegmentIdx = -1
    private var lastVideoPosMs = -1

    private var activeVoiceSlot = 1
    private var voiceSpeed = 1.0f
    private val prefs by lazy { getSharedPreferences("khmer_dub_prefs", MODE_PRIVATE) }
    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    // Microsoft Edge Neural Khmer voices
    private val voiceProfiles = mapOf(
        1 to VoiceProfile(
            slot = 1,
            label = "🤖 សំឡេង AI",
            prebuiltVoice = "km-KH-PisethNeural",
            pitchFactor = 1.00f,
            speedFactor = 1.02f,
            toneStyle = "សំឡេងបុរសខ្មែរធម្មជាតិ ស្វាហាប់ ច្បាស់ និងត្រាប់តាមអារម្មណ៍ដើម"
        ),
        2 to VoiceProfile(
            slot = 2,
            label = "🎙️ សំឡេងមនុស្សពិត",
            prebuiltVoice = "km-KH-SreymomNeural",
            pitchFactor = 1.00f,
            speedFactor = 1.00f,
            toneStyle = "សំឡេងស្ត្រីខ្មែរធម្មជាតិ ស្រទន់ រួសរាយរាក់ទាក់ និងដូចមនុស្សពិត"
        )
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        videoView = findViewById(R.id.videoView)
        tvStatus = findViewById(R.id.tvStatus)
        llSegments = findViewById(R.id.llSegments)
        btnTabOriginal = findViewById(R.id.btnTabOriginal)
        btnTabPreview = findViewById(R.id.btnTabPreview)
        btnVoiceAi = findViewById(R.id.btnVoiceAi)
        btnVoiceHuman = findViewById(R.id.btnVoiceHuman)
        tvVoiceSpeed = findViewById(R.id.tvVoiceSpeed)
        seekVoiceSpeed = findViewById(R.id.seekVoiceSpeed)

        activeVoiceSlot = prefs.getInt("active_voice_slot", 1).coerceIn(1, 2)
        voiceSpeed = prefs.getFloat("voice_speed", 1.0f).coerceIn(0.5f, 2.0f)
        seekVoiceSpeed.progress = ((voiceSpeed - 0.5f) / 0.05f).toInt().coerceIn(0, 30)
        tvVoiceSpeed.text = "ល្បឿនសំឡេង: ${formatSpeed(voiceSpeed)}"
        updateVoiceSelectorUi()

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
                    mp.setVolume(0.85f, 0.85f)
                } else {
                    mp.setVolume(1f, 1f)
                }
            } catch (_: Exception) {}
        }
        videoView.setOnErrorListener { _, _, _ ->
            safeStatus("⚠️ មិនអាចចាក់វីដេអូនេះបានទេ")
            true
        }
        videoView.setOnClickListener {
            try { if (videoView.isPlaying) videoView.pause() else videoView.start() } catch (_: Exception) {}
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
            val geminiKey = getGeminiApiKey()
            if (geminiKey.isEmpty()) {
                if (segments.isNotEmpty()) {
                    translateExistingSegmentsWithGoogleFree()
                } else {
                    tvStatus.text = "ℹ️ មិនទាន់មាន Gemini API Key — សូមបញ្ចូលក្នុង '⚙️ API / Voice' ដើម្បីវិភាគវីដេអូ"
                    Toast.makeText(this, "សូមបញ្ចូល Gemini API Key ក្នុង API / Voice សិន!", Toast.LENGTH_LONG).show()
                }
                return@setOnClickListener
            }
            val uri = originalVideoUri ?: return@setOnClickListener Toast.makeText(this, "សូមរើសវីដេអូសិន!", Toast.LENGTH_SHORT).show()
            tvStatus.text = "⏳ កំពុងបំបែកសំឡេង & បកប្រែតាមឃ្លា..."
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
        val clamped = slot.coerceIn(1, 2)
        if (activeVoiceSlot != clamped) {
            activeVoiceSlot = clamped
            prefs.edit().putInt("active_voice_slot", activeVoiceSlot).apply()
            stopPreviewSync()
            invalidateSegmentAudioCache()
        }
        updateVoiceSelectorUi()
        val p = voiceProfiles[activeVoiceSlot]
        safeStatus("🔊 បានជ្រើសរើស ${p?.label ?: ""}")
    }

    private fun updateVoiceSelectorUi() {
        val aiActive = activeVoiceSlot == 1
        btnVoiceAi.setBackgroundColor(Color.parseColor(if (aiActive) "#6D28D9" else "#161326"))
        btnVoiceHuman.setBackgroundColor(Color.parseColor(if (!aiActive) "#6D28D9" else "#161326"))
        btnVoiceAi.setTextColor(Color.parseColor(if (aiActive) "#FFFFFF" else "#94A3B8"))
        btnVoiceHuman.setTextColor(Color.parseColor(if (!aiActive) "#FFFFFF" else "#94A3B8"))
    }

    private fun renderSegmentCards() {
        llSegments.removeAllViews()
        val inflater = LayoutInflater.from(this)
        for (seg in segments) {
            val card = inflater.inflate(R.layout.item_segment, llSegments, false)
            card.findViewById<TextView>(R.id.tvIndex).text = seg.index.toString()
            card.findViewById<TextView>(R.id.tvTime).text = seg.time
            card.findViewById<TextView>(R.id.tvSrc).text = "SRC  ${seg.src}"
            card.findViewById<TextView>(R.id.tvKh).text = "KH   ${seg.kh}"

            card.findViewById<Button>(R.id.btnSegPlay).setOnClickListener {
                playSingleSegment(seg)
            }
            card.findViewById<Button>(R.id.btnSegEdit).setOnClickListener {
                val input = EditText(this).apply { setText(seg.kh); setTextColor(Color.BLACK) }
                AlertDialog.Builder(this)
                    .setTitle("កែអត្ថបទឃ្លាទី ${seg.index}")
                    .setView(input)
                    .setPositiveButton("រក្សាទុក") { _, _ ->
                        seg.kh = input.text.toString().trim()
                        seg.audioFile = null
                        renderSegmentCards()
                    }
                    .setNegativeButton("បោះបង់", null).show()
            }
            llSegments.addView(card)
        }
    }

    private fun apiHost(): String = "generativelanguage" + ".googleapis" + ".com"

    private fun parseOrRepairJsonArray(raw: String): JSONArray {
        val trimmed = raw.trim()
        val arrStart = trimmed.indexOf('[')
        val clean = if (arrStart >= 0) trimmed.substring(arrStart) else trimmed
        try {
            return JSONArray(clean)
        } catch (origEx: Exception) {
            var inString = false
            var escaped = false
            var braceDepth = 0
            var lastCompleteObjEnd = -1
            for (i in clean.indices) {
                val c = clean[i]
                if (escaped) {
                    escaped = false
                    continue
                }
                if (c == '\\' && inString) {
                    escaped = true
                    continue
                }
                if (c == '"') {
                    inString = !inString
                    continue
                }
                if (!inString) {
                    if (c == '{') {
                        braceDepth++
                    } else if (c == '}' && braceDepth > 0) {
                        braceDepth--
                        if (braceDepth == 0) {
                            lastCompleteObjEnd = i
                        }
                    }
                }
            }
            if (lastCompleteObjEnd > 0) {
                val repaired = clean.substring(0, lastCompleteObjEnd + 1).trimEnd(',', ' ', '\n', '\r', '\t') + "]"
                return JSONArray(repaired)
            }
            throw origEx
        }
    }

    private fun getGeminiApiKey(): String {
        return prefs.getString(PREF_GEMINI_API_KEY, "")?.trim().orEmpty()
    }

    private fun getSelectedGeminiModel(): String {
        val saved = prefs.getString(PREF_GEMINI_MODEL, DEFAULT_GEMINI_MODEL)?.trim().orEmpty()
        return if (saved in GEMINI_MODELS) saved else DEFAULT_GEMINI_MODEL
    }

    private fun buildGeminiModelOrder(primaryModel: String = getSelectedGeminiModel()): List<String> {
        return (listOf(primaryModel) + FALLBACK_GEMINI_MODELS).distinct()
    }

    private fun translateTextWithGoogleFree(text: String, targetLang: String = "km"): String? {
        val clean = text.trim()
        if (clean.isEmpty()) return ""
        var conn: HttpURLConnection? = null
        return try {
            val encoded = URLEncoder.encode(clean, "UTF-8")
            val url = URL("https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$targetLang&dt=t&q=$encoded")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Mozilla/5.0")
                connectTimeout = 12000
                readTimeout = 20000
            }
            if (conn.responseCode !in 200..299) {
                return null
            }
            val body = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { it.readText() }
            val root = JSONArray(body)
            val sentences = root.optJSONArray(0) ?: return null
            val sb = StringBuilder()
            for (i in 0 until sentences.length()) {
                val part = sentences.optJSONArray(i)?.optString(0, "") ?: ""
                sb.append(part)
            }
            val translated = sb.toString().trim()
            if (translated.isEmpty()) null else translated
        } catch (_: Exception) {
            null
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    private fun translateBatchWithGoogleFree(
        batchList: List<JSONObject>,
        contextLabel: String = ""
    ): Pair<List<DubSegment>, Int> {
        val result = mutableListOf<DubSegment>()
        var successCount = 0
        val prefix = if (contextLabel.isNotEmpty()) "$contextLabel " else ""
        for (idx in batchList.indices) {
            val o = batchList[idx]
            val src = o.optString("src", "").trim()
            val existingKh = o.optString("kh", "").trim()
            safeStatus("🌐 ${prefix}កំពុងបកប្រែដោយ Google Translate (ឥតគិតថ្លៃ) ${idx + 1}/${batchList.size}...")
            val translated = if (src.isNotEmpty()) translateTextWithGoogleFree(src, "km") else null
            val finalKh = when {
                !translated.isNullOrEmpty() -> {
                    successCount++
                    translated
                }
                existingKh.isNotEmpty() -> existingKh
                else -> "(បកប្រែមិនបានសម្រេច)"
            }
            result.add(
                DubSegment(
                    index = 0,
                    time = o.optString("time", "00:00 - 00:03"),
                    src = src,
                    kh = finalKh,
                    character = o.optString("character", "FEMALE"),
                    acting = o.optString("acting", "និយាយធម្មជាតិ"),
                    vocalDelivery = o.optString("vocal_delivery", "")
                )
            )
        }
        return result to successCount
    }

    private fun translateExistingSegmentsWithGoogleFree() {
        val snapshot = segments.toList()
        if (snapshot.isEmpty()) {
            safeStatus("ℹ️ មិនទាន់មាន Gemini API Key — សូមបញ្ចូលក្នុង '⚙️ API / Voice' ដើម្បីវិភាគវីដេអូ")
            return
        }
        Thread {
            var successCount = 0
            for (i in snapshot.indices) {
                val seg = snapshot[i]
                safeStatus("🌐 កំពុងបកប្រែដោយ Google Translate (ឥតគិតថ្លៃ) ${i + 1}/${snapshot.size}...")
                val translated = translateTextWithGoogleFree(seg.src, "km")
                if (!translated.isNullOrEmpty()) {
                    seg.kh = translated
                    seg.audioFile = null
                    successCount++
                }
            }
            previewVideoFile = null
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                renderSegmentCards()
                tvStatus.text = if (successCount > 0) {
                    "✅ បកប្រែបាន $successCount/${snapshot.size} ឃ្លា (Google Translate ឥតគិតថ្លៃ)!"
                } else {
                    "⚠️ មិនអាចបកប្រែតាម Google Translate បានទេ (សូមពិនិត្យអ៊ីនធឺណិត)"
                }
            }
        }.start()
    }

    private fun callGeminiGenerateContent(
        basePayload: JSONObject,
        primaryModel: String = getSelectedGeminiModel(),
        apiKey: String = getGeminiApiKey(),
        contextLabel: String = ""
    ): GeminiApiResult {
        if (apiKey.isBlank()) {
            return GeminiApiResult(false, 401, "Missing Gemini API Key", primaryModel)
        }
        val modelsToTry = buildGeminiModelOrder(primaryModel)
        val payloadStr = basePayload.toString()
        val prefix = if (contextLabel.isNotEmpty()) "$contextLabel " else ""
        var lastCode = -1
        var lastBody = ""
        var lastModel = primaryModel

        for (mIdx in modelsToTry.indices) {
            val model = modelsToTry[mIdx]
            lastModel = model
            var shouldFallback = false

            for (attempt in 0..GEMINI_MAX_RETRIES) {
                var conn: HttpURLConnection? = null
                try {
                    conn = (URL("https://${apiHost()}/v1beta/models/$model:generateContent?key=$apiKey").openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                        connectTimeout = 20000
                        readTimeout = 90000
                        doOutput = true
                    }
                    OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(payloadStr) }
                    val code = conn.responseCode
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val resStr = if (stream != null) {
                        BufferedReader(InputStreamReader(stream, "UTF-8")).use { it.readText() }
                    } else {
                        ""
                    }
                    lastCode = code
                    lastBody = resStr

                    if (code in 200..299) {
                        return GeminiApiResult(true, code, resStr, model)
                    }

                    if (code == 404) {
                        if (mIdx < modelsToTry.lastIndex) {
                            shouldFallback = true
                            break
                        } else {
                            return GeminiApiResult(false, lastCode, lastBody, model)
                        }
                    }

                    if (code == 503 || code == 429) {
                        if (attempt < GEMINI_MAX_RETRIES) {
                            val retryNum = attempt + 1
                            safeStatus("⏳ ${prefix}Error $code ($model) — ព្យាយាមឡើងវិញ $retryNum/$GEMINI_MAX_RETRIES ក្នុង 2 វិនាទី...")
                            try {
                                Thread.sleep(GEMINI_RETRY_DELAY_MS)
                            } catch (_: InterruptedException) {
                                Thread.currentThread().interrupt()
                                return GeminiApiResult(false, lastCode, lastBody, model)
                            }
                            continue
                        } else if (code == 503 && mIdx < modelsToTry.lastIndex) {
                            shouldFallback = true
                            break
                        } else {
                            return GeminiApiResult(false, lastCode, lastBody, model)
                        }
                    } else {
                        return GeminiApiResult(false, lastCode, lastBody, model)
                    }
                } catch (e: Exception) {
                    return GeminiApiResult(false, -1, e.message ?: "Network error", model)
                } finally {
                    try { conn?.disconnect() } catch (_: Exception) {}
                }
            }

            if (shouldFallback && mIdx < modelsToTry.lastIndex) {
                val nextModel = modelsToTry[mIdx + 1]
                safeStatus("🔄 ${prefix}$model ជាប់ Error $lastCode — ប្តូរទៅប្រើ $nextModel ដោយស្វ័យប្រវត្តិ...")
            }
        }

        return GeminiApiResult(false, lastCode, lastBody, lastModel)
    }

    private fun analyzeVideoToSegments(videoUri: Uri) {
        Thread {
            try {
                val geminiKey = getGeminiApiKey()
                if (geminiKey.isBlank()) {
                    if (segments.isNotEmpty()) {
                        translateExistingSegmentsWithGoogleFree()
                    } else {
                        safeStatus("ℹ️ មិនទាន់មាន Gemini API Key — សូមបញ្ចូលក្នុង '⚙️ API / Voice' ដើម្បីវិភាគវីដេអូ")
                    }
                    return@Thread
                }

                safeStatus("⏳ កំពុងបង្ហោះវីដេអូទៅ Gemini...")
                val videoBytes = contentResolver.openInputStream(videoUri)?.use { it.readBytes() } ?: return@Thread
                val mimeType = contentResolver.getType(videoUri) ?: "video/mp4"
                val upConn = (URL("https://${apiHost()}/upload/v1beta/files?uploadType=media&key=$geminiKey").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("X-Goog-Upload-Protocol", "raw")
                    setRequestProperty("Content-Type", mimeType)
                    connectTimeout = 20000
                    readTimeout = 90000
                    doOutput = true
                }
                val fileUri: String
                try {
                    upConn.outputStream.use { it.write(videoBytes) }
                    val upCode = upConn.responseCode
                    val upStream = if (upCode in 200..299) upConn.inputStream else upConn.errorStream
                    val upRes = if (upStream != null) {
                        BufferedReader(InputStreamReader(upStream, "UTF-8")).use { it.readText() }
                    } else {
                        ""
                    }
                    if (upCode !in 200..299) {
                        safeStatus("⚠️ Gemini Upload Error ($upCode): $upRes")
                        return@Thread
                    }
                    fileUri = JSONObject(upRes).getJSONObject("file").getString("uri")
                } finally {
                    try { upConn.disconnect() } catch (_: Exception) {}
                }

                val selectedModel = getSelectedGeminiModel()
                safeStatus("⏳ កំពុងវិភាគរូបភាព និងបំបែកឃ្លា ($selectedModel)...")
                val prompt = "អ្នកគឺជាអ្នកដឹកនាំបញ្ចូលសំឡេងរឿងចិន-ខ្មែរអាជីព។ សូមមើលរូបភាព ស្តាប់សំឡេងដើម និងអានអក្សរចិន (Subtitle) នៅលើអេក្រង់វីដេអូនេះ រួចបំបែកជាឃ្លាៗតាមម៉ោងជាក់ស្តែង ហើយឆ្លើយជា JSON Array តែប៉ុណ្ណោះ៖\n" +
                    "មាន key: \"time\" (ឧ. \"00:01 - 00:04\"), \"src\" (អក្សរចិនលើអេក្រង់ កែពាក្យ OCR ឱ្យត្រូវតាមបរិបទ), \"character\" (ជ្រើសរើសមួយ: MALE, FEMALE, CHILD, ELDER_MALE, ELDER_FEMALE), " +
                    "\"acting\" (របៀបលើកដាក់ទឹកដមសំឡេងខ្លីៗជាភាសាខ្មែរតាមសាច់រឿង ឧ. និយាយខឹងសម្បា, និយាយយំអួលដើមក, និយាយខ្សឹបៗ), " +
                    "និង \"vocal_delivery\" (វិភាគសំឡេងដើមក្នុងវីដេអូឱ្យលម្អិតជាភាសាអង់គ្លេសសម្រាប់ Voice Actor: pitch contour, speed, tone e.g. whispering softly, excited rush, angry drop, crying tremble)។ " +
                    "ចំណាំ៖ មិនបាច់សរសេរ field \"kh\" ក្នុងដំណាក់កាលនេះទេ (ទុកទទេ ឬមិនបាច់ដាក់)។"

                val fd = JSONObject(); fd.put("mime_type", mimeType as Any); fd.put("file_uri", fileUri as Any)
                val p1 = JSONObject(); p1.put("file_data", fd as Any)
                val p2 = JSONObject(); p2.put("text", prompt as Any)
                val parts = JSONArray(); parts.put(p1); parts.put(p2)
                val genConfig = JSONObject()
                    .put("maxOutputTokens", 8192)
                    .put("responseMimeType", "application/json")
                    .put("thinkingConfig", JSONObject().put("thinkingBudget", 512))

                val payload = JSONObject()
                    .put("contents", JSONArray().put(JSONObject().put("parts", parts as Any)))
                    .put("generationConfig", genConfig)

                val apiResult = callGeminiGenerateContent(payload, selectedModel, geminiKey)
                if (!apiResult.isSuccess) {
                    safeStatus("⚠️ Gemini API Error (${apiResult.code}, ${apiResult.modelUsed}): ${apiResult.body}")
                    return@Thread
                }
                val activeModel = apiResult.modelUsed
                val resStr = apiResult.body

                val root = JSONObject(resStr)
                val candidate = root.optJSONArray("candidates")?.optJSONObject(0)
                val contentObj = candidate?.optJSONObject("content")
                val firstPart = contentObj?.optJSONArray("parts")?.optJSONObject(0)
                var raw = firstPart?.optString("text", "")?.trim() ?: ""
                if (raw.isEmpty()) {
                    val reason = candidate?.optString("finishReason", "EMPTY") ?: "NO_CANDIDATE"
                    safeStatus("⚠️ API មិនមានអត្ថបទឆ្លើយតប ($reason)")
                    return@Thread
                }
                raw = raw.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
                val arr = parseOrRepairJsonArray(raw)
                val rawSegments = mutableListOf<JSONObject>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    rawSegments.add(o)
                }

                if (rawSegments.isEmpty()) {
                    safeStatus("⚠️ រកមិនឃើញឃ្លាវីដេអូទេ")
                    return@Thread
                }

                safeStatus("⏳ កំពុងបកប្រែជា Batch 25 ឃ្លា Parallel ($activeModel)...")

                val batchSize = 25
                val batches = rawSegments.chunked(batchSize)
                val translatedSegments = arrayOfNulls<List<DubSegment>>(batches.size)
                val usedModels = java.util.Collections.synchronizedSet(LinkedHashSet<String>())
                val latch = CountDownLatch(batches.size)

                val activeProfile = voiceProfiles[activeVoiceSlot]
                val voiceStyleHint = if (activeProfile != null) {
                    "ទម្រង់សំឡេងដែលបានជ្រើសរើស (${activeProfile.label}): ${activeProfile.toneStyle}។"
                } else ""

                for (bIdx in batches.indices) {
                    val batchList = batches[bIdx]
                    Thread {
                        try {
                            val batchArray = JSONArray()
                            for (item in batchList) {
                                batchArray.put(JSONObject().apply {
                                    put("time", item.optString("time", ""))
                                    put("src", item.optString("src", ""))
                                    put("character", item.optString("character", "FEMALE"))
                                    put("acting", item.optString("acting", "និយាយធម្មជាតិ"))
                                    put("vocal_delivery", item.optString("vocal_delivery", ""))
                                })
                            }

                            val transPrompt = "អ្នកគឺជាអ្នកបកប្រែ និងកែសម្រួលការបញ្ចូលសំឡេងរឿងចិន-ខ្មែរអាជីព។ ខាងក្រោមនេះជាបញ្ជីឃ្លា (JSON Array)៖\n" +
                                batchArray.toString() + "\n\n" +
                                "សូមបកប្រែ និងកែសម្រួល field \"kh\" សម្រាប់រាល់ឃ្លាទាំងអស់ដោយបំពេញលក្ខខណ្ឌដូចខាងក្រោម៖\n" +
                                "1. ជាភាសាខ្មែរនិយាយធម្មជាតិ ស៊ីជម្រៅ ពិរោះ យល់ន័យសាច់រឿងភាពយន្តយ៉ាងច្បាស់។\n" +
                                "2. កែពាក្យ OCR ដើម (src) ដែលខុស ឬអានមិនយល់ ឱ្យត្រូវទៅតាមអត្ថន័យពិតនៃសាច់រឿង។\n" +
                                "3. ហាមដាច់ខាតមិនឱ្យមានអក្សរចិន ឬអង់គ្លេសលាយឡំក្នុងអត្ថបទបកប្រែខ្មែរ (`kh`) ឡើយ។\n" +
                                "4. រក្សាទុក format JSON Array ដើមដដែល ដោយបន្ថែម ឬកំណត់តម្លៃ field \"kh\" និងអាចកែសម្រួល \"src\" ឱ្យត្រូវប្រសិនបើ OCR ខុស។ ឆ្លើយជា JSON Array សុទ្ធសាធ។ " + voiceStyleHint

                            val tParts = JSONArray().put(JSONObject().put("text", transPrompt))
                            val tGenConfig = JSONObject()
                                .put("maxOutputTokens", 8192)
                                .put("responseMimeType", "application/json")
                                .put("thinkingConfig", JSONObject().put("thinkingBudget", 512))

                            val tPayload = JSONObject()
                                .put("contents", JSONArray().put(JSONObject().put("parts", tParts)))
                                .put("generationConfig", tGenConfig)

                            val tResult = callGeminiGenerateContent(
                                basePayload = tPayload,
                                primaryModel = activeModel,
                                apiKey = geminiKey,
                                contextLabel = "[Batch ${bIdx + 1}/${batches.size}]"
                            )

                            if (tResult.isSuccess) {
                                usedModels.add(tResult.modelUsed)
                                var tRaw = JSONObject(tResult.body).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")?.optJSONObject(0)?.optString("text", "")?.trim() ?: ""
                                tRaw = tRaw.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
                                val tArr = parseOrRepairJsonArray(tRaw)
                                val subSegs = mutableListOf<DubSegment>()
                                for (i in 0 until tArr.length()) {
                                    val o = tArr.optJSONObject(i) ?: continue
                                    subSegs.add(DubSegment(
                                        index = 0,
                                        time = o.optString("time", "00:00 - 00:03"),
                                        src = o.optString("src", ""),
                                        kh = o.optString("kh", ""),
                                        character = o.optString("character", "FEMALE"),
                                        acting = o.optString("acting", "និយាយធម្មជាតិ"),
                                        vocalDelivery = o.optString("vocal_delivery", "")
                                    ))
                                }
                                translatedSegments[bIdx] = subSegs
                            } else if (tResult.code == 404 || tResult.code == 503 || geminiKey.isBlank()) {
                                safeStatus("🔄 [Batch ${bIdx + 1}/${batches.size}] Gemini Error ${tResult.code} — ប្តូរទៅ Google Translate (ឥតគិតថ្លៃ)...")
                                val (gtSegs, gtOk) = translateBatchWithGoogleFree(batchList, "[Batch ${bIdx + 1}/${batches.size}]")
                                if (gtOk > 0) usedModels.add("Google Translate (Free)")
                                translatedSegments[bIdx] = gtSegs
                            } else {
                                val fallbackSegs = batchList.map { o ->
                                    DubSegment(
                                        index = 0,
                                        time = o.optString("time", "00:00 - 00:03"),
                                        src = o.optString("src", ""),
                                        kh = o.optString("kh", "(បកប្រែមិនបានសម្រេច)"),
                                        character = o.optString("character", "FEMALE"),
                                        acting = o.optString("acting", "និយាយធម្មជាតិ"),
                                        vocalDelivery = o.optString("vocal_delivery", "")
                                    )
                                }
                                translatedSegments[bIdx] = fallbackSegs
                            }
                        } catch (e: Exception) {
                            val fallbackSegs = batchList.map { o ->
                                DubSegment(
                                    index = 0,
                                    time = o.optString("time", "00:00 - 00:03"),
                                    src = o.optString("src", ""),
                                    kh = o.optString("kh", ""),
                                    character = o.optString("character", "FEMALE"),
                                    acting = o.optString("acting", "និយាយធម្មជាតិ"),
                                    vocalDelivery = o.optString("vocal_delivery", "")
                                )
                            }
                            translatedSegments[bIdx] = fallbackSegs
                        } finally {
                            latch.countDown()
                        }
                    }.start()
                }

                latch.await(180, TimeUnit.SECONDS)

                val finalSegments = mutableListOf<DubSegment>()
                for (subList in translatedSegments) {
                    if (subList != null) {
                        finalSegments.addAll(subList)
                    }
                }

                segments.clear()
                for (i in finalSegments.indices) {
                    val seg = finalSegments[i]
                    segments.add(seg.copy(index = i + 1))
                }

                val modelsLabel = synchronized(usedModels) {
                    if (usedModels.isNotEmpty()) usedModels.joinToString(", ") else activeModel
                }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    renderSegmentCards()
                    tvStatus.text = "✅ បកប្រែបាន ${segments.size} ឃ្លា (Parallel Batch 25 - $modelsLabel) រួចរាល់!"
                }

            } catch (e: Exception) {
                runOnUiThread { tvStatus.text = "Error: ${e.message}" }
            }
        }.start()
    }
    private fun showVoiceSettingsDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 16)
        }

        val tvModelLabel = TextView(this).apply {
            text = "🤖 ម៉ូដែល Gemini AI (Translation Model):"
            textSize = 14f
            setPadding(0, 0, 0, 8)
        }
        val modelAdapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            GEMINI_MODELS
        ).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        val currentModel = getSelectedGeminiModel()
        val spGeminiModel = Spinner(this).apply {
            adapter = modelAdapter
            setSelection(GEMINI_MODELS.indexOf(currentModel).coerceAtLeast(0))
        }
        val etGeminiApiKey = EditText(this).apply {
            hint = "Gemini API Key (ទុកទទេ = Google Translate ឥតគិតថ្លៃ)"
            setText(getGeminiApiKey())
            setSingleLine()
        }
        val tvModelHint = TextView(this).apply {
            text = "Auto-retry 3 ដង (រង់ចាំ 2s) ពេល Error 503/429 និងប្តូរទៅ Fallback (gemini-2.5-flash → Google Translate) ពេល Error 404/503 ឬគ្មាន Key។"
            textSize = 11f
            setPadding(0, 6, 0, 24)
        }

        val tvHint = TextView(this).apply {
            text = "ទុកទទេដើម្បីប្រើសំឡេង Microsoft Edge Neural (ឥតគិតថ្លៃ) ឬបញ្ចូល ElevenLabs API Key + Voice ID ខាងក្រោម៖"
            textSize = 13f
            setPadding(0, 0, 0, 20)
        }
        val etApiKey = EditText(this).apply {
            hint = "ElevenLabs API Key (xi-api-key)"
            setText(prefs.getString("elevenlabs_api_key", "") ?: "")
            setSingleLine()
        }
        val etVoiceId = EditText(this).apply {
            hint = "ElevenLabs Voice ID"
            setText(prefs.getString("elevenlabs_voice_id", "") ?: "")
            setSingleLine()
        }

        layout.addView(tvModelLabel)
        layout.addView(spGeminiModel)
        layout.addView(etGeminiApiKey)
        layout.addView(tvModelHint)
        layout.addView(tvHint)
        layout.addView(etApiKey)
        layout.addView(etVoiceId)

        val scrollView = ScrollView(this).apply {
            addView(layout)
        }

        AlertDialog.Builder(this)
            .setTitle("⚙️ API / Voice Settings")
            .setView(scrollView)
            .setPositiveButton("រក្សាទុក") { _, _ ->
                val selectedModel = GEMINI_MODELS.getOrElse(spGeminiModel.selectedItemPosition) { DEFAULT_GEMINI_MODEL }
                val geminiKey = etGeminiApiKey.text.toString().trim()
                val prevKey = prefs.getString("elevenlabs_api_key", "") ?: ""
                val prevVid = prefs.getString("elevenlabs_voice_id", "") ?: ""
                val key = etApiKey.text.toString().trim()
                val vid = etVoiceId.text.toString().trim()
                prefs.edit()
                    .putString(PREF_GEMINI_MODEL, selectedModel)
                    .putString(PREF_GEMINI_API_KEY, geminiKey)
                    .putString("elevenlabs_api_key", key)
                    .putString("elevenlabs_voice_id", vid)
                    .apply()
                if (key != prevKey || vid != prevVid) {
                    invalidateSegmentAudioCache()
                    previewVideoFile = null
                }
                val aiLabel = if (geminiKey.isNotEmpty()) selectedModel else "Google Translate (Free)"
                val voiceLabel = if (key.isNotEmpty() && vid.isNotEmpty()) "ElevenLabs" else "Microsoft Edge Khmer Neural"
                tvStatus.text = "✅ AI: $aiLabel | Voice: $voiceLabel"
            }
            .setNeutralButton("សម្អាត (Use Edge TTS)") { _, _ ->
                prefs.edit()
                    .remove("elevenlabs_api_key")
                    .remove("elevenlabs_voice_id")
                    .apply()
                invalidateSegmentAudioCache()
                previewVideoFile = null
                tvStatus.text = "✅ បានប្តូរមកប្រើ Microsoft Edge Khmer Neural TTS"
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

    private fun generateSecMsGec(): String {
        val winEpochOffset = 11644473600L
        var ticks = (System.currentTimeMillis() / 1000L) + winEpochOffset
        ticks -= (ticks % 300L)
        ticks *= 10_000_000L
        val strToHash = "${ticks}6A5AA1D4EAFF4E9FB37E23D68491D6F4"
        val digest = MessageDigest.getInstance("SHA-256").digest(strToHash.toByteArray(Charsets.US_ASCII))
        return digest.joinToString("") { "%02X".format(it) }
    }

    private fun buildEdgeProsody(acting: String, vocalDelivery: String): Pair<String, String> {
        val cue = "$acting $vocalDelivery".lowercase(Locale.ROOT)
        return when {
            cue.contains("ខឹង") || cue.contains("angry") || cue.contains("sharp") -> "+6%" to "-3%"
            cue.contains("រំភើប") || cue.contains("សប្បាយ") || cue.contains("excited") || cue.contains("happy") -> "+6%" to "+4%"
            cue.contains("យំ") || cue.contains("សោកសៅ") || cue.contains("sad") || cue.contains("cry") -> "-8%" to "-4%"
            cue.contains("ខ្សឹប") || cue.contains("whisper") || cue.contains("gentle") || cue.contains("ស្រទន់") -> "-6%" to "-2%"
            else -> "+0%" to "+0%"
        }
    }

    private fun escapeXml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private fun fetchEdgeNeuralTtsMp3(
        text: String,
        voiceName: String,
        acting: String = "",
        vocalDelivery: String = ""
    ): ByteArray {
        val cleanText = text.replace(Regex("\\s+"), " ").trim()
        if (cleanText.isEmpty()) return ByteArray(0)
        return try {
            val connId = UUID.randomUUID().toString().replace("-", "")
            val gec = generateSecMsGec()
            val wsUrl = "wss://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1" +
                "?TrustedClientToken=6A5AA1D4EAFF4E9FB37E23D68491D6F4" +
                "&Sec-MS-GEC=$gec" +
                "&Sec-MS-GEC-Version=1-130.0.2849.68" +
                "&ConnectionId=$connId"

            val sdf = SimpleDateFormat("EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            val timestamp = sdf.format(Date())
            val (rateStr, pitchStr) = buildEdgeProsody(acting, vocalDelivery)
            val ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='km-KH'>" +
                "<voice name='$voiceName'><prosody rate='$rateStr' pitch='$pitchStr'>${escapeXml(cleanText)}</prosody></voice></speak>"

            val audioOut = ByteArrayOutputStream()
            val latch = CountDownLatch(1)
            var errorReason = ""

            val request = Request.Builder()
                .url(wsUrl)
                .header("Pragma", "no-cache")
                .header("Cache-Control", "no-cache")
                .header("Origin", "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36 Edg/130.0.0.0")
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
                    val marker = "Path:audio\r\n".toByteArray(Charsets.US_ASCII)
                    val idx = indexOfBytes(raw, marker)
                    if (idx >= 0) {
                        val audioStart = idx + marker.size
                        if (audioStart < raw.size) {
                            synchronized(audioOut) {
                                audioOut.write(raw, audioStart, raw.size - audioStart)
                            }
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    errorReason = t.message ?: "WebSocket failure"
                    latch.countDown()
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (code != 1000) {
                        errorReason = "Closed with code $code: $reason"
                    }
                    latch.countDown()
                }
            })

            val completed = latch.await(25, TimeUnit.SECONDS)
            try { ws.cancel() } catch (_: Exception) {}
            val bytes = audioOut.toByteArray()
            if (!completed) {
                safeStatus("⚠️ Edge TTS Timeout (25s)")
                ByteArray(0)
            } else if (errorReason.isNotEmpty()) {
                safeStatus("⚠️ Edge TTS Error: $errorReason")
                ByteArray(0)
            } else if (bytes.size <= 128) {
                safeStatus("⚠️ Edge TTS Error: Audio empty or too small (${bytes.size} bytes)")
                ByteArray(0)
            } else {
                bytes
            }
        } catch (e: Exception) {
            safeStatus("⚠️ Edge TTS Exception: ${e.message}")
            ByteArray(0)
        }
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

    private fun fetchElevenLabsMp3(text: String, apiKey: String, voiceId: String): ByteArray {
        val cleanText = text.replace(Regex("\\s+"), " ").trim()
        if (cleanText.isEmpty() || apiKey.isBlank() || voiceId.isBlank()) return ByteArray(0)
        return try {
            val conn = (URL("https://api.elevenlabs.io/v1/text-to-speech/$voiceId").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("xi-api-key", apiKey)
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Accept", "audio/mpeg")
                connectTimeout = 15000
                readTimeout = 30000
                doOutput = true
            }
            val payload = JSONObject()
                .put("text", cleanText)
                .put("model_id", "eleven_multilingual_v2")
                .put("voice_settings", JSONObject().put("stability", 0.5).put("similarity_boost", 0.75))
            OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(payload.toString()) }
            val code = conn.responseCode
            if (code in 200..299) {
                val bytes = conn.inputStream.use { it.readBytes() }
                conn.disconnect()
                if (bytes.size > 128) bytes else {
                    safeStatus("⚠️ ElevenLabs Error: Audio response too small (${bytes.size} bytes)")
                    ByteArray(0)
                }
            } else {
                val errBody = try {
                    BufferedReader(InputStreamReader(conn.errorStream, "UTF-8")).readText()
                } catch (_: Exception) { "Unknown error" }
                conn.disconnect()
                safeStatus("⚠️ ElevenLabs API Error ($code): $errBody")
                ByteArray(0)
            }
        } catch (e: Exception) {
            safeStatus("⚠️ ElevenLabs Exception: ${e.message}")
            ByteArray(0)
        }
    }

    private fun ensureSegmentAudio(seg: DubSegment): File? {
        val existing = seg.audioFile
        if (existing != null && existing.exists() && existing.length() > 128) return existing

        val slot = activeVoiceSlot
        val profile = voiceProfiles[slot]
        val voiceName = profile?.prebuiltVoice ?: "km-KH-PisethNeural"

        // Optional ElevenLabs override if user configured API Key + Voice ID
        val elKey = prefs.getString("elevenlabs_api_key", "")?.trim() ?: ""
        val elVoice = prefs.getString("elevenlabs_voice_id", "")?.trim() ?: ""
        if (elKey.isNotEmpty() && elVoice.isNotEmpty()) {
            val elMp3 = fetchElevenLabsMp3(seg.kh, elKey, elVoice)
            if (elMp3.isNotEmpty()) {
                val f = File(cacheDir, "seg_${seg.index}_v${slot}_el.mp3")
                FileOutputStream(f).use { it.write(elMp3) }
                seg.audioFile = f
                return f
            }
        }

        // Primary: Microsoft Edge Neural Khmer TTS (km-KH-PisethNeural / km-KH-SreymomNeural)
        val mp3Bytes = fetchEdgeNeuralTtsMp3(seg.kh, voiceName, seg.acting, seg.vocalDelivery)
        if (mp3Bytes.isNotEmpty()) {
            val f = File(cacheDir, "seg_${seg.index}_v${slot}.mp3")
            FileOutputStream(f).use { it.write(mp3Bytes) }
            seg.audioFile = f
            return f
        }
        return null
    }

    private fun playAudioFile(file: File, statusOnStart: String, onDone: (() -> Unit)? = null) {
        try {
            mediaPlayer?.release()
            if (isPreviewMode && previewVideoFile == null) {
                try { videoMediaPlayer?.setVolume(0.20f, 0.20f) } catch (_: Exception) {}
            }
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
                    if (isPreviewMode && previewVideoFile == null) {
                        try { videoMediaPlayer?.setVolume(0.85f, 0.85f) } catch (_: Exception) {}
                    }
                    onDone?.invoke()
                }
                setOnErrorListener { _, what, extra ->
                    if (isPreviewMode && previewVideoFile == null) {
                        try { videoMediaPlayer?.setVolume(0.85f, 0.85f) } catch (_: Exception) {}
                    }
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
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {}
        mediaPlayer = null
        try {
            val vol = if (isPreviewMode && previewVideoFile == null) 0.85f else 1.0f
            videoMediaPlayer?.setVolume(vol, vol)
        } catch (_: Exception) {}
    }

    private fun playSingleSegment(seg: DubSegment) {
        stopPreviewSync()
        try { if (videoView.isPlaying) videoView.pause() } catch (_: Exception) {}
        tvStatus.text = "⏳ កំពុងបង្កើតសំឡេងខ្មែរឃ្លាទី ${seg.index}..."
        Thread {
            try {
                val audioFile = ensureSegmentAudio(seg)
                if (audioFile == null) {
                    safeStatus("⚠️ មិនអាចបង្កើតសំឡេងឃ្លាទី ${seg.index} បានទេ (សូមពិនិត្យអ៊ីនធឺណិត)")
                    return@Thread
                }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    playAudioFile(audioFile, "▶ កំពុងចាក់ឃ្លាទី ${seg.index}") {
                        tvStatus.text = "✅ ចាក់ចប់ឃ្លាទី ${seg.index}"
                    }
                }
            } catch (e: Exception) { safeStatus("Error សំឡេង: ${e.message}") }
        }.start()
    }

    private fun startKhmerPreview() {
        try {
            stopPreviewSync()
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
                for (seg in segments) {
                    safeStatus("⏳ កំពុងបង្កើតសំឡេងខ្មែរ ${seg.index}/${segments.size}...")
                    if (ensureSegmentAudio(seg) != null) readyCount++
                }
                runOnUiThread {
                    if (isFinishing || isDestroyed || !isPreviewMode) return@runOnUiThread
                    if (readyCount == 0) {
                        tvStatus.text = "⚠️ មិនអាចបង្កើតសំឡេងខ្មែរបានទេ (សូមពិនិត្យអ៊ីនធឺណិត)"
                        return@runOnUiThread
                    }
                    val vUri = originalVideoUri
                    if (vUri != null) {
                        videoView.setVideoURI(vUri)
                        videoView.start()
                        val ticker = object : Runnable {
                            override fun run() {
                                if (!isPreviewMode || isFinishing || isDestroyed) return
                                try {
                                    if (videoView.isPlaying) {
                                        val posMs = videoView.currentPosition
                                        if (posMs < lastVideoPosMs) {
                                            lastTriggeredSegmentIdx = -1
                                        }
                                        lastVideoPosMs = posMs
                                        for (seg in segments) {
                                            val (startSec, durSec) = parseTimeRangeSec(seg.time)
                                            val startMs = (startSec * 1000f).toInt()
                                            val endMs = ((startSec + durSec) * 1000f).toInt()
                                            if (posMs in startMs..endMs && seg.index != lastTriggeredSegmentIdx) {
                                                val af = seg.audioFile
                                                if (af != null && af.exists()) {
                                                    lastTriggeredSegmentIdx = seg.index
                                                    playAudioFile(af, "🎧 Preview (ខ្មែរ) — ឃ្លាទី ${seg.index}/${segments.size}")
                                                }
                                                break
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
        val af = seg.audioFile
        if (af == null || !af.exists()) {
            playSegmentsSequentially(idx + 1)
            return
        }
        playAudioFile(af, "🎧 Preview (ខ្មែរ) — ឃ្លាទី ${seg.index}/${segments.size}") {
            playSegmentsSequentially(idx + 1)
        }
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
        idleGain: Float = 0.85f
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

    private fun exportFullVideo(videoUri: Uri) {
        Thread {
            try {
                val rawBgm = try { decodeAudioToMonoPcm(videoUri, 24000) } catch (_: Exception) { ByteArray(0) }
                val maxEndSec = segments.maxOfOrNull {
                    val (s, d) = parseTimeRangeSec(it.time)
                    s + d
                } ?: 5f
                val voiceBufferSize = maxOf(rawBgm.size, ((maxEndSec + 2f) * 24000f).toInt() * 2)
                val fullVoicePcm = ByteArray(voiceBufferSize)
                val speechIntervals = mutableListOf<Pair<Int, Int>>()
                var generatedCount = 0

                for (seg in segments) {
                    safeStatus("🎙️ កំពុងបង្កើត & បញ្ចូលសំឡេងឃ្លាទី ${seg.index}/${segments.size}...")
                    val (startSec, durSec) = parseTimeRangeSec(seg.time)
                    val audioFile = ensureSegmentAudio(seg)
                    if (audioFile == null || !audioFile.exists()) {
                        safeStatus("⚠️ មិនអាចបង្កើតសំឡេងឃ្លាទី ${seg.index} បានទេ")
                        return@Thread
                    }
                    val decodedPcm = decodeAudioToMonoPcm(audioFile, 24000)
                    val speedPcm = timeStretchPcmNoPitch(decodedPcm, 24000, voiceSpeed)
                    val segPcm = fitDurationPcm(speedPcm, 24000, durSec)
                    if (segPcm.isNotEmpty()) {
                        generatedCount++
                        val startSample = (startSec * 24000f).toInt().coerceAtLeast(0)
                        val startByte = (startSample * 2).coerceIn(0, fullVoicePcm.size)
                        val copyLen = minOf(segPcm.size, fullVoicePcm.size - startByte)
                        if (copyLen > 0) {
                            System.arraycopy(segPcm, 0, fullVoicePcm, startByte, copyLen)
                            speechIntervals.add(startSample to (startSample + copyLen / 2))
                        }
                    }
                }

                if (generatedCount == 0) {
                    safeStatus("⚠️ មិនអាចបង្កើតសំឡេងឃ្លាណាមួយបានទេ")
                    return@Thread
                }

                safeStatus("⏳ កំពុងផ្គុំសំឡេងខ្មែរ + ភ្លេងដើម (Auto-Ducking) ជា MP4...")
                val duckedBgm = applyAutoDuckingPcm(rawBgm, 24000, speechIntervals, duckGain = 0.20f, idleGain = 0.85f)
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
                    tvStatus.text = if (generatedCount == segments.size) {
                        "✅ រួចរាល់! រក្សាទុកនៅ ${outVideo.name}"
                    } else {
                        "✅ រួចរាល់ ($generatedCount/${segments.size} ឃ្លាមានសំឡេង) — ${outVideo.name}"
                    }
                }
            } catch (e: Exception) {
                safeStatus("Export Error: ${e.message}")
            }
        }.start()
    }

    private fun addWavHeader(pcm: ByteArray, sampleRate: Int): ByteArray { val h = ByteArray(44); val total = pcm.size + 36; val byteRate = sampleRate * 2; h[0]=82;h[1]=73;h[2]=70;h[3]=70; h[4]=(total and 0xff).toByte();h[5]=(total shr 8 and 0xff).toByte();h[6]=(total shr 16 and 0xff).toByte();h[7]=(total shr 24 and 0xff).toByte(); h[8]=87;h[9]=65;h[10]=86;h[11]=69;h[12]=102;h[13]=109;h[14]=116;h[15]=32; h[16]=16;h[20]=1;h[22]=1; h[24]=(sampleRate and 0xff).toByte();h[25]=(sampleRate shr 8 and 0xff).toByte();h[26]=(sampleRate shr 16 and 0xff).toByte();h[27]=(sampleRate shr 24 and 0xff).toByte(); h[28]=(byteRate and 0xff).toByte();h[29]=(byteRate shr 8 and 0xff).toByte();h[30]=(byteRate shr 16 and 0xff).toByte();h[31]=(byteRate shr 24 and 0xff).toByte(); h[32]=2;h[34]=16;h[36]=100;h[37]=97;h[38]=116;h[39]=97; h[40]=(pcm.size and 0xff).toByte();h[41]=(pcm.size shr 8 and 0xff).toByte();h[42]=(pcm.size shr 16 and 0xff).toByte();h[43]=(pcm.size shr 24 and 0xff).toByte(); return h + pcm }

    private fun decodeAudioToMonoPcm(source: Any, targetRate: Int): ByteArray {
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
                var sum = 0
                for (c in 0 until ch) {
                    sum += inBuf.getShort((i * ch + c) * 2).toInt()
                }
                mono[i] = (sum / ch).toShort()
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
        super.onDestroy()
    }
}
