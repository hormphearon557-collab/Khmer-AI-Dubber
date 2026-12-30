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
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Base64
import android.view.LayoutInflater
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

data class DubSegment(val index: Int, val time: String, val src: String, var kh: String, var character: String = "FEMALE", var acting: String = "និយាយធម្មជាតិ", var audioFile: File? = null)

data class VoiceProfile(
    val slot: Int,
    var filePath: String? = null,
    var mimeType: String? = null,
    var displayName: String? = null,
    var prebuiltVoice: String? = null,
    var pitchFactor: Float = 1.0f,
    var speedFactor: Float = 1.0f,
    var toneStyle: String = "",
    var summary: String = ""
) {
    fun hasSample(): Boolean {
        val p = filePath ?: return false
        val f = File(p)
        return f.exists() && f.length() > 0L
    }
}

class MainActivity : AppCompatActivity() {

    private val API_KEY = "AQ.Ab8RN6Je0s6Xza5OL0UcvTPDi" + "W55Lk-d8808FdMS55KBxLnsMQ"
    private lateinit var videoView: VideoView
    private lateinit var tvStatus: TextView
    private lateinit var llSegments: LinearLayout
    private lateinit var btnTabOriginal: Button
    private lateinit var btnTabPreview: Button
    private lateinit var cardVoiceAi: LinearLayout
    private lateinit var cardVoiceHuman: LinearLayout
    private lateinit var tvVoiceAiTitle: TextView
    private lateinit var tvVoiceAiInfo: TextView
    private lateinit var btnUploadVoiceAi: Button
    private lateinit var tvVoiceHumanTitle: TextView
    private lateinit var tvVoiceHumanInfo: TextView
    private lateinit var btnUploadVoiceHuman: Button

    private var originalVideoUri: Uri? = null
    private var previewVideoFile: File? = null
    private var isPreviewMode = false
    private val segments = mutableListOf<DubSegment>()
    private var mediaPlayer: MediaPlayer? = null
    private val previewHandler = Handler(Looper.getMainLooper())
    private var previewTicker: Runnable? = null
    private var lastTriggeredSegmentIdx = -1
    private var lastVideoPosMs = -1

    private var activeVoiceSlot = 1
    private val voiceProfiles = mutableMapOf(1 to VoiceProfile(1), 2 to VoiceProfile(2))
    private val prefs by lazy { getSharedPreferences("khmer_dub_prefs", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        videoView = findViewById(R.id.videoView)
        tvStatus = findViewById(R.id.tvStatus)
        llSegments = findViewById(R.id.llSegments)
        btnTabOriginal = findViewById(R.id.btnTabOriginal)
        btnTabPreview = findViewById(R.id.btnTabPreview)
        cardVoiceAi = findViewById(R.id.cardVoiceAi)
        cardVoiceHuman = findViewById(R.id.cardVoiceHuman)
        tvVoiceAiTitle = findViewById(R.id.tvVoiceAiTitle)
        tvVoiceAiInfo = findViewById(R.id.tvVoiceAiInfo)
        btnUploadVoiceAi = findViewById(R.id.btnUploadVoiceAi)
        tvVoiceHumanTitle = findViewById(R.id.tvVoiceHumanTitle)
        tvVoiceHumanInfo = findViewById(R.id.tvVoiceHumanInfo)
        btnUploadVoiceHuman = findViewById(R.id.btnUploadVoiceHuman)

        loadVoiceProfiles()
        updateVoiceSelectorUi()

        cardVoiceAi.setOnClickListener { selectVoiceProfile(1) }
        cardVoiceHuman.setOnClickListener { selectVoiceProfile(2) }
        btnUploadVoiceAi.setOnClickListener { openVoiceSamplePicker(1) }
        btnUploadVoiceHuman.setOnClickListener { openVoiceSamplePicker(2) }

        videoView.setOnPreparedListener { mp ->
            try {
                if (isPreviewMode && previewVideoFile == null) {
                    mp.setVolume(0f, 0f)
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

        findViewById<Button>(R.id.btnPickVideo).setOnClickListener {
            try {
                startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).apply { type = "video/*" }, 1002)
            } catch (e: Exception) {
                safeStatus("Error opening picker: ${e.message}")
            }
        }

        findViewById<Button>(R.id.btnTranslate).setOnClickListener {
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
            if (res == Activity.RESULT_OK && data?.data != null) {
                val uri = data.data!!
                when (req) {
                    1002 -> {
                        originalVideoUri = uri
                        previewVideoFile = null
                        videoView.setVideoURI(originalVideoUri)
                        videoView.start()
                        tvStatus.text = "✅ បានបញ្ចូលវីដេអូ! ចុច '✨ បកប្រែ' ដើម្បីបំបែកឃ្លា"
                    }
                    1003 -> importAndAnalyzeVoiceSample(1, uri)
                    1004 -> importAndAnalyzeVoiceSample(2, uri)
                }
            }
        } catch (e: Exception) {
            safeStatus("Error loading video: ${e.message}")
        }
    }

    private fun openVoiceSamplePicker(slot: Int) {
        try {
            val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("video/*", "audio/*"))
                addCategory(Intent.CATEGORY_OPENABLE)
            }
            startActivityForResult(intent, if (slot == 1) 1003 else 1004)
        } catch (e: Exception) {
            safeStatus("Error opening voice picker: ${e.message}")
        }
    }

    private fun loadVoiceProfiles() {
        activeVoiceSlot = prefs.getInt("active_voice_slot", 1).coerceIn(1, 2)
        for (slot in 1..2) {
            val profile = VoiceProfile(slot)
            val savedPath = prefs.getString("voice_${slot}_file_path", null)
            if (!savedPath.isNullOrEmpty() && File(savedPath).exists()) {
                profile.filePath = savedPath
                profile.mimeType = prefs.getString("voice_${slot}_mime_type", "video/mp4")
                profile.displayName = prefs.getString("voice_${slot}_display_name", null)
                val analysisStr = prefs.getString("voice_${slot}_analysis_json", null)
                if (!analysisStr.isNullOrEmpty()) {
                    try {
                        val obj = JSONObject(analysisStr)
                        profile.prebuiltVoice = obj.optString("prebuiltVoice", "").takeIf { it.isNotEmpty() }
                        profile.pitchFactor = obj.optDouble("pitchFactor", 1.0).toFloat().coerceIn(0.75f, 1.30f)
                        profile.speedFactor = obj.optDouble("speedFactor", 1.0).toFloat().coerceIn(0.85f, 1.25f)
                        profile.toneStyle = obj.optString("toneStyle", "")
                        profile.summary = obj.optString("summary", "")
                    } catch (_: Exception) {}
                }
            }
            voiceProfiles[slot] = profile
        }
    }

    private fun saveVoiceProfile(profile: VoiceProfile) {
        val analysisJson = JSONObject().apply {
            put("prebuiltVoice", profile.prebuiltVoice ?: "")
            put("pitchFactor", profile.pitchFactor.toDouble())
            put("speedFactor", profile.speedFactor.toDouble())
            put("toneStyle", profile.toneStyle)
            put("summary", profile.summary)
        }.toString()
        prefs.edit()
            .putString("voice_${profile.slot}_file_path", profile.filePath)
            .putString("voice_${profile.slot}_mime_type", profile.mimeType)
            .putString("voice_${profile.slot}_display_name", profile.displayName)
            .putString("voice_${profile.slot}_analysis_json", analysisJson)
            .apply()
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
        val label = if (activeVoiceSlot == 1) "🤖 សំឡេង AI" else "🎙️ សំឡេងមនុស្សពិត"
        val detail = when {
            p?.hasSample() == true && p.summary.isNotEmpty() -> p.summary
            p?.hasSample() == true -> p.displayName ?: "មានគំរូ"
            activeVoiceSlot == 1 -> "លំនាំដើម (Default)"
            else -> "មិនទាន់មានគំរូ — សូមចុច '+ ដាក់វីដេអូគំរូ'"
        }
        safeStatus("🔊 បានជ្រើសរើស $label ($detail)")
    }

    private fun updateVoiceSelectorUi() {
        val aiActive = activeVoiceSlot == 1
        cardVoiceAi.setBackgroundColor(Color.parseColor(if (aiActive) "#312E81" else "#161326"))
        cardVoiceHuman.setBackgroundColor(Color.parseColor(if (!aiActive) "#312E81" else "#161326"))

        tvVoiceAiTitle.setTextColor(Color.parseColor(if (aiActive) "#FFFFFF" else "#94A3B8"))
        tvVoiceHumanTitle.setTextColor(Color.parseColor(if (!aiActive) "#FFFFFF" else "#94A3B8"))

        btnUploadVoiceAi.setBackgroundColor(Color.parseColor(if (aiActive) "#6D28D9" else "#251F42"))
        btnUploadVoiceHuman.setBackgroundColor(Color.parseColor(if (!aiActive) "#6D28D9" else "#251F42"))

        val aiProfile = voiceProfiles[1]
        tvVoiceAiInfo.text = when {
            aiProfile?.hasSample() == true && aiProfile.summary.isNotEmpty() -> "✅ ${aiProfile.summary}"
            aiProfile?.hasSample() == true -> "✅ ${aiProfile.displayName ?: "មានគំរូ"}"
            else -> "លំនាំដើម (Default)"
        }
        tvVoiceAiInfo.setTextColor(Color.parseColor(if (aiProfile?.hasSample() == true) "#34D399" else "#CBD5E1"))

        val humanProfile = voiceProfiles[2]
        tvVoiceHumanInfo.text = when {
            humanProfile?.hasSample() == true && humanProfile.summary.isNotEmpty() -> "✅ ${humanProfile.summary}"
            humanProfile?.hasSample() == true -> "✅ ${humanProfile.displayName ?: "មានគំរូ"}"
            else -> "មិនទាន់មានគំរូ"
        }
        tvVoiceHumanInfo.setTextColor(Color.parseColor(if (humanProfile?.hasSample() == true) "#34D399" else "#94A3B8"))
    }

    private fun resolveDisplayName(uri: Uri): String {
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        } catch (_: Exception) {}
        return uri.lastPathSegment?.substringAfterLast('/') ?: "sample_media"
    }

    private fun resolveMimeType(uri: Uri, displayName: String): String {
        val fromResolver = contentResolver.getType(uri)
        if (!fromResolver.isNullOrBlank() && fromResolver != "application/octet-stream") return fromResolver
        val lower = displayName.lowercase()
        return when {
            lower.endsWith(".mp3") -> "audio/mpeg"
            lower.endsWith(".wav") -> "audio/wav"
            lower.endsWith(".m4a") -> "audio/mp4"
            lower.endsWith(".aac") -> "audio/aac"
            lower.endsWith(".ogg") -> "audio/ogg"
            lower.endsWith(".webm") -> "video/webm"
            lower.endsWith(".mov") -> "video/quicktime"
            else -> "video/mp4"
        }
    }

    private fun importAndAnalyzeVoiceSample(slot: Int, uri: Uri) {
        val slotLabel = if (slot == 1) "🤖 សំឡេង AI" else "🎙️ សំឡេងមនុស្សពិត"
        safeStatus("⏳ កំពុងរក្សាទុក & វិភាគសំឡេងគំរូសម្រាប់ $slotLabel...")
        Thread {
            try {
                val dir = File(filesDir, "voice_profiles").apply { mkdirs() }
                val destFile = File(dir, "voice_slot_$slot.bin")
                contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output)
                    }
                } ?: run {
                    safeStatus("⚠️ មិនអាចអានឯកសារគំរូបានទេ")
                    return@Thread
                }

                val displayName = resolveDisplayName(uri)
                val mimeType = resolveMimeType(uri, displayName)

                val upConn = (URL("https://${apiHost()}/upload/v1beta/files?uploadType=media&key=$API_KEY").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("X-Goog-Upload-Protocol", "raw")
                    setRequestProperty("Content-Type", mimeType)
                    connectTimeout = 20000
                    readTimeout = 60000
                    doOutput = true
                }
                FileInputStream(destFile).use { input ->
                    upConn.outputStream.use { output -> input.copyTo(output) }
                }
                val upCode = upConn.responseCode
                val upRes = BufferedReader(InputStreamReader(if (upCode in 200..299) upConn.inputStream else upConn.errorStream, "UTF-8")).readText()
                upConn.disconnect()
                if (upCode !in 200..299) {
                    safeStatus("⚠️ Upload គំរូបរាជ័យ ($upCode)")
                    return@Thread
                }
                val fileUri = JSONObject(upRes).getJSONObject("file").getString("uri")

                val prompt = """
                    Analyze the main speaker's voice in this video/audio sample for Khmer voice-matched dubbing.
                    Return ONLY a single JSON object (no markdown) with these keys:
                    - "gender": "MALE" or "FEMALE"
                    - "ageGroup": "YOUNG", "ADULT", or "ELDER"
                    - "prebuiltVoice": choose the closest match from ["Puck", "Charon", "Kore", "Fenrir", "Aoede", "Leda", "Orus", "Zephyr"] where Puck=warm energetic male, Charon=deep mature male, Fenrir=strong expressive male, Orus=calm clear male, Aoede=warm expressive female, Kore=clear mature female, Leda=youthful light female, Zephyr=bright natural female.
                    - "pitchFactor": float between 0.78 and 1.25 (1.0 is neutral, <1.0 deeper, >1.0 higher) to match the speaker's vocal pitch.
                    - "speedFactor": float between 0.88 and 1.18 (1.0 is normal speaking pace).
                    - "toneStyle": concise Khmer description of the speaker's voice timbre, emotion, and cadence (e.g. "សំឡេងធ្ងន់ ម៉ឺងម៉ាត់ ច្បាស់លាស់" or "សំឡេងស្រទន់ ផ្អែមល្ហែម ធម្មជាតិ").
                    - "summary": very short 2-4 word Khmer label for UI (e.g. "ប្រុស សំឡេងធ្ងន់" or "ស្រី ស្រទន់").
                """.trimIndent()

                val fd = JSONObject().put("mime_type", mimeType as Any).put("file_uri", fileUri as Any)
                val parts = JSONArray()
                    .put(JSONObject().put("file_data", fd as Any))
                    .put(JSONObject().put("text", prompt as Any))
                val payload = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", parts as Any)))

                val conn = (URL("https://${apiHost()}/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$API_KEY").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    connectTimeout = 20000
                    readTimeout = 60000
                    doOutput = true
                }
                OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(payload.toString()) }
                val codeRes = conn.responseCode
                val resStr = BufferedReader(InputStreamReader(if (codeRes in 200..299) conn.inputStream else conn.errorStream, "UTF-8")).readText()
                conn.disconnect()

                val profile = voiceProfiles[slot] ?: VoiceProfile(slot)
                profile.filePath = destFile.absolutePath
                profile.mimeType = mimeType
                profile.displayName = displayName

                if (codeRes in 200..299) {
                    var raw = JSONObject(resStr)
                        .optJSONArray("candidates")?.optJSONObject(0)
                        ?.optJSONObject("content")?.optJSONArray("parts")?.optJSONObject(0)
                        ?.optString("text", "")?.trim() ?: ""
                    raw = raw.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
                    val firstBrace = raw.indexOf('{')
                    val lastBrace = raw.lastIndexOf('}')
                    if (firstBrace >= 0 && lastBrace > firstBrace) {
                        raw = raw.substring(firstBrace, lastBrace + 1)
                    }
                    try {
                        val obj = JSONObject(raw)
                        val allowedVoices = setOf("Puck", "Charon", "Kore", "Fenrir", "Aoede", "Leda", "Orus", "Zephyr")
                        val gender = obj.optString("gender", "FEMALE").uppercase()
                        val rawVoice = obj.optString("prebuiltVoice", "")
                        profile.prebuiltVoice = if (rawVoice in allowedVoices) rawVoice else if (gender == "MALE") "Puck" else "Aoede"
                        profile.pitchFactor = obj.optDouble("pitchFactor", 1.0).toFloat().coerceIn(0.78f, 1.25f)
                        profile.speedFactor = obj.optDouble("speedFactor", 1.0).toFloat().coerceIn(0.88f, 1.18f)
                        profile.toneStyle = obj.optString("toneStyle", "និយាយធម្មជាតិ ដូចមនុស្សពិត")
                        profile.summary = obj.optString("summary", displayName).takeIf { it.isNotBlank() } ?: displayName
                    } catch (_: Exception) {
                        profile.prebuiltVoice = "Aoede"
                        profile.pitchFactor = 1.0f
                        profile.speedFactor = 1.0f
                        profile.toneStyle = "និយាយធម្មជាតិ ដូចមនុស្សពិត"
                        profile.summary = displayName
                    }
                } else {
                    profile.prebuiltVoice = "Aoede"
                    profile.summary = displayName
                }

                voiceProfiles[slot] = profile
                saveVoiceProfile(profile)

                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    activeVoiceSlot = slot
                    prefs.edit().putInt("active_voice_slot", activeVoiceSlot).apply()
                    stopPreviewSync()
                    invalidateSegmentAudioCache()
                    updateVoiceSelectorUi()
                    tvStatus.text = "✅ បានវិភាគ & រក្សាទុក $slotLabel: ${profile.summary}"
                }
            } catch (e: Exception) {
                safeStatus("⚠️ Error វិភាគសំឡេងគំរូ: ${e.message}")
            }
        }.start()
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

private fun analyzeVideoToSegments(videoUri: Uri) {
        Thread {
            try {
                val videoBytes = contentResolver.openInputStream(videoUri)?.use { it.readBytes() } ?: return@Thread
                val mimeType = contentResolver.getType(videoUri) ?: "video/mp4"
                val upConn = (URL("https://${apiHost()}/upload/v1beta/files?uploadType=media&key=$API_KEY").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; setRequestProperty("X-Goog-Upload-Protocol", "raw"); setRequestProperty("Content-Type", mimeType); doOutput = true
                }
                upConn.outputStream.use { it.write(videoBytes) }
                val upRes = BufferedReader(InputStreamReader(upConn.inputStream, "UTF-8")).readText()
                val fileUri = JSONObject(upRes).getJSONObject("file").getString("uri")

                val activeProfile = voiceProfiles[activeVoiceSlot]
                val voiceStyleHint = if (activeProfile?.hasSample() == true && activeProfile.toneStyle.isNotEmpty()) {
                    "\nសម្គាល់ទម្រង់សំឡេងដែលបានជ្រើសរើស (${activeProfile.summary}): ${activeProfile.toneStyle}។ សូមប្រើពាក្យសម្ដី និង acting ឱ្យសមស្របនឹងទឹកដមសំឡេងនេះ។"
                } else ""
                val prompt = "អ្នកគឺជាអ្នកដឹកនាំបញ្ចូលសំឡេងរឿងចិន-ខ្មែរអាជីព។ សូមមើលរូបភាព និងអក្សរចិន (Subtitle) នៅលើអេក្រង់វីដេអូនេះ រួចបំបែកជាឃ្លាៗតាមម៉ោងជាក់ស្តែង ហើយឆ្លើយជា JSON Array តែប៉ុណ្ណោះ៖\n" +
                    "មាន key: \"time\" (ឧ. \"00:01 - 00:04\"), \"src\" (អក្សរចិនលើអេក្រង់), \"character\" (ជ្រើសរើសមួយ: MALE, FEMALE, CHILD, ELDER_MALE, ELDER_FEMALE), " +
                    "\"acting\" (របៀបលើកដាក់ទឹកដមសំឡេងខ្លីៗជាភាសាខ្មែរតាមសាច់រឿង ឧ. និយាយខឹងសម្បា, និយាយយំអួលដើមក, និយាយខ្សឹបៗ), និង \"kh\" (បកប្រែជាភាសាខ្មែរនិយាយធម្មជាតិ ខ្លីៗទាន់រូបភាព មានដកឃ្លា និងសញ្ញា ! ? ...)។" + voiceStyleHint
                val fd = JSONObject(); fd.put("mime_type", mimeType as Any); fd.put("file_uri", fileUri as Any)
                val p1 = JSONObject(); p1.put("file_data", fd as Any)
                val p2 = JSONObject(); p2.put("text", prompt as Any)
                val parts = JSONArray(); parts.put(p1); parts.put(p2)
                val payload = JSONObject(); payload.put("contents", JSONArray().put(JSONObject().put("parts", parts as Any)))
                val conn = (URL("https://${apiHost()}/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$API_KEY").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; setRequestProperty("Content-Type", "application/json; charset=UTF-8"); doOutput = true
                }
                OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(payload.toString()) }
                val codeRes = conn.responseCode
                val resStr = BufferedReader(InputStreamReader(if (codeRes in 200..299) conn.inputStream else conn.errorStream, "UTF-8")).readText()

                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    try {
                        if (codeRes in 200..299) {
                            val root = JSONObject(resStr)
                            val candidate = root.optJSONArray("candidates")?.optJSONObject(0)
                            val contentObj = candidate?.optJSONObject("content")
                            val firstPart = contentObj?.optJSONArray("parts")?.optJSONObject(0)
                            var raw = firstPart?.optString("text", "")?.trim() ?: ""
                            if (raw.isEmpty()) {
                                val reason = candidate?.optString("finishReason", "EMPTY") ?: "NO_CANDIDATE"
                                tvStatus.text = "API មិនមានអត្ថបទឆ្លើយតប ($reason)"
                                return@runOnUiThread
                            }
                            raw = raw.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
                            val arr = JSONArray(raw)
                            segments.clear()
                            for (i in 0 until arr.length()) {
                                val o = arr.optJSONObject(i) ?: continue
                                segments.add(DubSegment(
                                    index = i + 1,
                                    time = o.optString("time", "00:00 - 00:03"),
                                    src = o.optString("src", ""),
                                    kh = o.optString("kh", ""),
                                    character = o.optString("character", "FEMALE"),
                                    acting = o.optString("acting", "និយាយធម្មជាតិ")
                                ))
                            }
                            renderSegmentCards()
                            tvStatus.text = "✅ បកប្រែបាន ${segments.size} ឃ្លា! ចុច Play ឬ 🎬 MP4"
                        } else tvStatus.text = "Error API ($codeRes): $resStr"
                    } catch (e: Exception) {
                        tvStatus.text = "Error parse JSON: ${e.message}"
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { tvStatus.text = "Error: ${e.message}" }
            }
        }.start()
    }
    private fun tuneCharacterPcm(pcm: ByteArray, character: String, targetDurationSec: Float, voiceProfile: VoiceProfile? = null): ByteArray {
        val basePitch = if (voiceProfile != null && voiceProfile.hasSample()) {
            (voiceProfile.pitchFactor * voiceProfile.speedFactor).coerceIn(0.75f, 1.35f)
        } else {
            when (character.uppercase()) {
                "CHILD" -> 1.28f
                "ELDER_MALE" -> 0.78f
                "ELDER_FEMALE" -> 0.84f
                else -> 1.0f
            }
        }
        val origSamples = pcm.size / 2
        if (origSamples <= 0) return pcm
        val origDurationSec = origSamples / 24000f
        var speed = basePitch
        if (targetDurationSec > 0.5f && (origDurationSec / speed) > targetDurationSec) {
            speed = (origDurationSec / targetDurationSec).coerceAtMost(1.45f)
        }
        val newSamples = (origSamples / speed).toInt().coerceAtLeast(1)
        val out = ByteArray(newSamples * 2)
        for (i in 0 until newSamples) {
            val srcIdx = (i * speed).toInt().coerceIn(0, origSamples - 1) * 2
            out[i * 2] = pcm[srcIdx]
            out[i * 2 + 1] = pcm[srcIdx + 1]
        }
        return out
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

    private fun fetchGeminiTtsPcm(
        text: String,
        character: String = "FEMALE",
        acting: String = "និយាយធម្មជាតិ",
        targetDurationSec: Float = 0f,
        voiceProfile: VoiceProfile? = null
    ): ByteArray {
        if (text.isBlank()) return ByteArray(0)
        return try {
            val voiceName = if (voiceProfile != null && voiceProfile.hasSample() && !voiceProfile.prebuiltVoice.isNullOrEmpty()) {
                voiceProfile.prebuiltVoice!!
            } else {
                when (character.uppercase()) {
                    "MALE" -> "Puck"
                    "FEMALE" -> "Aoede"
                    "CHILD" -> "Leda"
                    "ELDER_MALE" -> "Charon"
                    "ELDER_FEMALE" -> "Kore"
                    else -> "Aoede"
                }
            }
            val styleDirective = if (voiceProfile != null && voiceProfile.hasSample() && voiceProfile.toneStyle.isNotEmpty()) {
                "[$acting | ទឹកដមសំឡេងគំរូ: ${voiceProfile.toneStyle}]"
            } else {
                "[$acting]"
            }
            val prompt = "អ្នកគឺជាតារាបញ្ចូលសំឡេងភាពយន្តខ្មែរ។ សូមសម្ដែងទឹកដមសំឡេងតាមការណែនាំនេះ៖ $styleDirective។ អានឱ្យមានមនោសញ្ចេតនា លើកដាក់សំឡេងដូចមនុស្សពិត ហាមអានរឹងដូចម៉ាស៊ីន៖\n\n$text"
            val speechCfg = JSONObject().put("voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voiceName)))
            val genCfg = JSONObject().put("responseModalities", JSONArray().put("AUDIO")).put("speechConfig", speechCfg)
            val payload = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "$prompt" as Any))))).put("generationConfig", genCfg)

            val conn = (URL("https://${apiHost()}/v1beta/models/gemini-2.5-flash-preview-tts:generateContent?key=$API_KEY").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                connectTimeout = 15000
                readTimeout = 60000
                doOutput = true
            }
            OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(payload.toString()) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val resStr = stream?.let { BufferedReader(InputStreamReader(it, "UTF-8")).use { r -> r.readText() } } ?: ""
            conn.disconnect()
            if (code !in 200..299 || resStr.isBlank()) return ByteArray(0)

            val root = JSONObject(resStr)
            val candidate = root.optJSONArray("candidates")?.optJSONObject(0) ?: return ByteArray(0)
            val contentObj = candidate.optJSONObject("content") ?: return ByteArray(0)
            val parts = contentObj.optJSONArray("parts") ?: return ByteArray(0)

            var b64 = ""
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                val inlineData = part.optJSONObject("inlineData")
                if (inlineData != null) {
                    b64 = inlineData.optString("data", "")
                    if (b64.isNotEmpty()) break
                }
            }
            if (b64.isEmpty()) return ByteArray(0)
            val raw = Base64.decode(b64, Base64.DEFAULT)
            if (raw.isEmpty()) return ByteArray(0)
            val pcm = if (raw.size > 44 && raw[0] == 'R'.code.toByte()) raw.copyOfRange(44, raw.size) else raw
            tuneCharacterPcm(pcm, character, targetDurationSec, voiceProfile)
        } catch (_: Exception) {
            ByteArray(0)
        }
    }

    private fun splitTextForTts(text: String, maxLen: Int = 180): List<String> {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return emptyList()
        if (clean.length <= maxLen) return listOf(clean)

        val chunks = mutableListOf<String>()
        var idx = 0
        val breakChars = setOf('។', '!', '?', ',', ';', ' ', '\u200B')
        while (idx < clean.length) {
            val end = minOf(idx + maxLen, clean.length)
            if (end == clean.length) {
                chunks.add(clean.substring(idx).trim())
                break
            }
            var splitAt = -1
            for (i in end downTo idx + (maxLen / 3)) {
                if (clean[i - 1] in breakChars) {
                    splitAt = i
                    break
                }
            }
            if (splitAt <= idx) splitAt = end
            val part = clean.substring(idx, splitAt).trim()
            if (part.isNotEmpty()) chunks.add(part)
            idx = splitAt
        }
        return chunks
    }

    private fun fetchGoogleKhmerTtsMp3(text: String): ByteArray {
        val chunks = splitTextForTts(text, 180)
        if (chunks.isEmpty()) return ByteArray(0)
        val out = ByteArrayOutputStream()
        val clients = listOf("tw-ob", "gtx")

        for (chunk in chunks) {
            var chunkBytes: ByteArray? = null
            val encoded = URLEncoder.encode(chunk, "UTF-8")
            outer@ for (client in clients) {
                for (attempt in 0 until 2) {
                    var conn: HttpURLConnection? = null
                    try {
                        val url = URL("https://translate.google.com/translate_tts?ie=UTF-8&client=$client&tl=km&q=$encoded")
                        conn = (url.openConnection() as HttpURLConnection).apply {
                            requestMethod = "GET"
                            setRequestProperty(
                                "User-Agent",
                                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
                            )
                            setRequestProperty("Referer", "https://translate.google.com/")
                            setRequestProperty("Accept", "audio/mpeg, audio/*;q=0.9, */*;q=0.8")
                            connectTimeout = 15000
                            readTimeout = 30000
                        }
                        if (conn.responseCode in 200..299) {
                            val bytes = conn.inputStream.use { it.readBytes() }
                            val isHtml = bytes.size >= 5 && bytes.copyOfRange(0, minOf(15, bytes.size))
                                .toString(Charsets.UTF_8).trimStart().startsWith("<")
                            if (bytes.size > 128 && !isHtml) {
                                chunkBytes = bytes
                                break@outer
                            }
                        }
                    } catch (_: Exception) {
                    } finally {
                        try { conn?.disconnect() } catch (_: Exception) {}
                    }
                    try { Thread.sleep(200) } catch (_: Exception) {}
                }
            }
            if (chunkBytes == null) return ByteArray(0)
            out.write(chunkBytes)
        }
        return out.toByteArray()
    }

    private fun ensureSegmentAudio(seg: DubSegment): File? {
        val existing = seg.audioFile
        if (existing != null && existing.exists() && existing.length() > 128) return existing

        val slot = activeVoiceSlot
        val profile = voiceProfiles[slot]
        val (_, dur) = parseTimeRangeSec(seg.time)

        // When a reference voice sample is uploaded (or Human voice slot is active),
        // prioritize Gemini voice-matched TTS generation first.
        if (profile?.hasSample() == true || slot == 2) {
            val pcm = fetchGeminiTtsPcm(seg.kh, seg.character, seg.acting, dur, profile)
            if (pcm.isNotEmpty()) {
                val wav = addWavHeader(pcm, 24000)
                val f = File(cacheDir, "seg_${seg.index}_v${slot}.wav")
                FileOutputStream(f).use { it.write(wav) }
                seg.audioFile = f
                return f
            }
        }

        val mp3Bytes = fetchGoogleKhmerTtsMp3(seg.kh)
        if (mp3Bytes.isNotEmpty()) {
            val f = File(cacheDir, "seg_${seg.index}_v${slot}.mp3")
            FileOutputStream(f).use { it.write(mp3Bytes) }
            seg.audioFile = f
            return f
        }

        // Secondary fallback: Gemini TTS if Google Translate TTS is unreachable
        val pcm = fetchGeminiTtsPcm(seg.kh, seg.character, seg.acting, dur, profile)
        if (pcm.isNotEmpty()) {
            val wav = addWavHeader(pcm, 24000)
            val f = File(cacheDir, "seg_${seg.index}_v${slot}.wav")
            FileOutputStream(f).use { it.write(wav) }
            seg.audioFile = f
            return f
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
                setOnCompletionListener { onDone?.invoke() }
                setOnErrorListener { _, what, extra ->
                    tvStatus.text = "⚠️ Error ចាក់សំឡេង ($what/$extra)"
                    true
                }
                prepare()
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

    private fun fitDurationPcm(pcm: ByteArray, sampleRate: Int, targetDurationSec: Float): ByteArray {
        val origSamples = pcm.size / 2
        if (origSamples <= 0 || targetDurationSec <= 0.5f) return pcm
        val origDurationSec = origSamples / sampleRate.toFloat()
        if (origDurationSec <= targetDurationSec * 1.05f) return pcm
        val speed = (origDurationSec / targetDurationSec).coerceIn(1.0f, 1.35f)
        val newSamples = (origSamples / speed).toInt().coerceAtLeast(1)
        val out = ByteArray(newSamples * 2)
        for (i in 0 until newSamples) {
            val srcIdx = (i * speed).toInt().coerceIn(0, origSamples - 1) * 2
            out[i * 2] = pcm[srcIdx]
            out[i * 2 + 1] = pcm[srcIdx + 1]
        }
        return out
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

    private fun exportFullVideo(videoUri: Uri) {
        Thread {
            try {
                val rawBgm = try { decodeAudioToMonoPcm(videoUri, 24000) } catch (_: Exception) { ByteArray(0) }
                val bgmPcm = scalePcmVolume(rawBgm, 0.18f)
                val maxEndSec = segments.maxOfOrNull {
                    val (s, d) = parseTimeRangeSec(it.time)
                    s + d
                } ?: 5f
                val voiceBufferSize = maxOf(bgmPcm.size, ((maxEndSec + 2f) * 24000f).toInt() * 2)
                val fullVoicePcm = ByteArray(voiceBufferSize)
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
                    val segPcm = fitDurationPcm(decodedPcm, 24000, durSec)
                    if (segPcm.isNotEmpty()) {
                        generatedCount++
                        val startByte = ((startSec * 24000).toInt() * 2).coerceIn(0, fullVoicePcm.size)
                        val copyLen = minOf(segPcm.size, fullVoicePcm.size - startByte)
                        if (copyLen > 0) System.arraycopy(segPcm, 0, fullVoicePcm, startByte, copyLen)
                    }
                }

                if (generatedCount == 0) {
                    safeStatus("⚠️ មិនអាចបង្កើតសំឡេងឃ្លាណាមួយបានទេ")
                    return@Thread
                }

                safeStatus("⏳ កំពុងផ្គុំសំឡេង & រូបភាពជា MP4...")
                val mixedPcm = mixPcmAudio(bgmPcm, fullVoicePcm)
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
