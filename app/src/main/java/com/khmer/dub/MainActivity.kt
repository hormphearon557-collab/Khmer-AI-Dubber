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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

data class DubSegment(val index: Int, val time: String, val src: String, var kh: String, var character: String = "FEMALE", var acting: String = "និយាយធម្មជាតិ", var audioFile: File? = null)

class MainActivity : AppCompatActivity() {

    private val API_KEY = "AQ.Ab8RN6Je0s6Xza5OL0UcvTPDi" + "W55Lk-d8808FdMS55KBxLnsMQ"
    private lateinit var videoView: VideoView
    private lateinit var tvStatus: TextView
    private lateinit var llSegments: LinearLayout
    private lateinit var btnTabOriginal: Button
    private lateinit var btnTabPreview: Button

    private var originalVideoUri: Uri? = null
    private var previewVideoFile: File? = null
    private var isPreviewMode = false
    private val segments = mutableListOf<DubSegment>()
    private var mediaPlayer: MediaPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        videoView = findViewById(R.id.videoView)
        tvStatus = findViewById(R.id.tvStatus)
        llSegments = findViewById(R.id.llSegments)
        btnTabOriginal = findViewById(R.id.btnTabOriginal)
        btnTabPreview = findViewById(R.id.btnTabPreview)

        videoView.setOnErrorListener { _, _, _ ->
            safeStatus("⚠️ មិនអាចចាក់វីដេអូនេះបានទេ")
            true
        }
        videoView.setOnClickListener {
            try { if (videoView.isPlaying) videoView.pause() else videoView.start() } catch (_: Exception) {}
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
            tvStatus.text = "⏳ កំពុងផលិតសំឡេងខ្មែរមានទឹកដម & វីដេអូ MP4..."
            exportFullVideo(uri)
        }

        btnTabOriginal.setOnClickListener {
            try {
                isPreviewMode = false
                btnTabOriginal.setBackgroundColor(Color.parseColor("#6D28D9"))
                btnTabPreview.setBackgroundColor(Color.parseColor("#161326"))
                originalVideoUri?.let { videoView.setVideoURI(it); videoView.start() }
            } catch (_: Exception) {}
        }

        btnTabPreview.setOnClickListener {
            try {
                val f = previewVideoFile ?: return@setOnClickListener Toast.makeText(this, "សូមចុច '💾 MP4' ដើម្បីផលិតវីដេអូខ្មែរជាមុនសិន!", Toast.LENGTH_SHORT).show()
                if (!f.exists()) return@setOnClickListener Toast.makeText(this, "រកមិនឃើញឯកសារ MP4 ទេ!", Toast.LENGTH_SHORT).show()
                isPreviewMode = true
                btnTabPreview.setBackgroundColor(Color.parseColor("#6D28D9"))
                btnTabOriginal.setBackgroundColor(Color.parseColor("#161326"))
                videoView.setVideoPath(f.absolutePath); videoView.start()
            } catch (_: Exception) {}
        }

        try { checkForUpdates() } catch (_: Exception) {}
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

                val prompt = "អ្នកគឺជាអ្នកដឹកនាំបញ្ចូលសំឡេងរឿងចិន-ខ្មែរអាជីព។ សូមមើលរូបភាព និងអក្សរចិន (Subtitle) នៅលើអេក្រង់វីដេអូនេះ រួចបំបែកជាឃ្លាៗតាមម៉ោងជាក់ស្តែង ហើយឆ្លើយជា JSON Array តែប៉ុណ្ណោះ៖\n" +
                    "មាន key: \"time\" (ឧ. \"00:01 - 00:04\"), \"src\" (អក្សរចិនលើអេក្រង់), \"character\" (ជ្រើសរើសមួយ: MALE, FEMALE, CHILD, ELDER_MALE, ELDER_FEMALE), " +
                    "\"acting\" (របៀបលើកដាក់ទឹកដមសំឡេងខ្លីៗជាភាសាខ្មែរតាមសាច់រឿង ឧ. និយាយខឹងសម្បា, និយាយយំអួលដើមក, និយាយខ្សឹបៗ), និង \"kh\" (បកប្រែជាភាសាខ្មែរនិយាយធម្មជាតិ ខ្លីៗទាន់រូបភាព មានដកឃ្លា និងសញ្ញា ! ? ...)។"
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
    private fun tuneCharacterPcm(pcm: ByteArray, character: String, targetDurationSec: Float): ByteArray {
        val basePitch = when (character.uppercase()) {
            "CHILD" -> 1.28f
            "ELDER_MALE" -> 0.78f
            "ELDER_FEMALE" -> 0.84f
            else -> 1.0f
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

    private fun fetchGeminiTtsPcm(text: String, character: String = "FEMALE", acting: String = "និយាយធម្មជាតិ", targetDurationSec: Float = 0f): ByteArray {
        if (text.isBlank()) return ByteArray(0)
        return try {
            val voiceName = when (character.uppercase()) {
                "MALE" -> "Puck"
                "FEMALE" -> "Aoede"
                "CHILD" -> "Leda"
                "ELDER_MALE" -> "Charon"
                "ELDER_FEMALE" -> "Kore"
                else -> "Aoede"
            }
            val prompt = "អ្នកគឺជាតារាបញ្ចូលសំឡេងភាពយន្តខ្មែរ។ សូមសម្ដែងទឹកដមសំឡេងតាមការណែនាំនេះ៖ [$acting]។ អានឱ្យមានមនោសញ្ចេតនា លើកដាក់សំឡេងដូចមនុស្សពិត ហាមអានរឹងដូចម៉ាស៊ីន៖\n\n$text"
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
            tuneCharacterPcm(pcm, character, targetDurationSec)
        } catch (_: Exception) {
            ByteArray(0)
        }
    }

    private fun playSingleSegment(seg: DubSegment) {
        tvStatus.text = "⏳ កំពុងបង្កើតសំឡេងឃ្លាទី ${seg.index} (${seg.character})..."
        Thread {
            try {
                if (seg.audioFile == null || !seg.audioFile!!.exists()) {
                    val (_, dur) = parseTimeRangeSec(seg.time)
                    val pcm = fetchGeminiTtsPcm(seg.kh, seg.character, seg.acting, dur)
                    if (pcm.isEmpty()) {
                        safeStatus("⚠️ មិនអាចបង្កើតសំឡេងឃ្លាទី ${seg.index} បានទេ")
                        return@Thread
                    }
                    val wav = addWavHeader(pcm, 24000)
                    val f = File(cacheDir, "seg_${seg.index}.wav")
                    FileOutputStream(f).use { it.write(wav) }
                    seg.audioFile = f
                }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    try {
                        tvStatus.text = "▶ កំពុងចាក់ឃ្លាទី ${seg.index}"
                        mediaPlayer?.release()
                        mediaPlayer = MediaPlayer().apply {
                            setDataSource(seg.audioFile!!.absolutePath)
                            setOnCompletionListener { tvStatus.text = "✅ ចាក់ចប់ឃ្លាទី ${seg.index}" }
                            setOnErrorListener { _, _, _ ->
                                tvStatus.text = "⚠️ Error ចាក់សំឡេងឃ្លាទី ${seg.index}"
                                true
                            }
                            prepare()
                            start()
                        }
                    } catch (e: Exception) {
                        tvStatus.text = "Error ចាក់សំឡេង: ${e.message}"
                    }
                }
            } catch (e: Exception) { safeStatus("Error សំឡេង: ${e.message}") }
        }.start()
    }

    private fun exportFullVideo(videoUri: Uri) {
        Thread {
            try {
                val bgmPcm = try { extractAudioPcm(videoUri, 24000, keepVoice = false) } catch (_: Exception) { ByteArray(0) }
                val maxEndSec = segments.maxOfOrNull {
                    val (s, d) = parseTimeRangeSec(it.time)
                    s + d
                } ?: 5f
                val voiceBufferSize = maxOf(bgmPcm.size, ((maxEndSec + 1f) * 24000f).toInt() * 2)
                val fullVoicePcm = ByteArray(voiceBufferSize)
                var generatedCount = 0

                for (seg in segments) {
                    safeStatus("🎙️ កំពុងបញ្ចូលសំឡេងឃ្លាទី ${seg.index}/${segments.size}...")
                    val (startSec, durSec) = parseTimeRangeSec(seg.time)
                    val cachedFile = seg.audioFile
                    val segPcm = if (cachedFile != null && cachedFile.exists() && cachedFile.length() > 44) {
                        try {
                            val raw = cachedFile.readBytes()
                            if (raw.size > 44 && raw[0] == 'R'.code.toByte()) raw.copyOfRange(44, raw.size) else raw
                        } catch (_: Exception) {
                            fetchGeminiTtsPcm(seg.kh, seg.character, seg.acting, durSec)
                        }
                    } else {
                        fetchGeminiTtsPcm(seg.kh, seg.character, seg.acting, durSec)
                    }
                    if (segPcm.isNotEmpty()) {
                        generatedCount++
                        val startByte = ((startSec * 24000).toInt() * 2).coerceIn(0, fullVoicePcm.size)
                        val copyLen = minOf(segPcm.size, fullVoicePcm.size - startByte)
                        if (copyLen > 0) System.arraycopy(segPcm, 0, fullVoicePcm, startByte, copyLen)
                    }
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
    private fun extractAudioPcm(uri: Uri, targetRate: Int, keepVoice: Boolean): ByteArray { val ext = MediaExtractor(); ext.setDataSource(this, uri, null); var track = -1; var fmt: MediaFormat? = null; for (i in 0 until ext.trackCount) { val f = ext.getTrackFormat(i); if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; fmt = f; break } }; if (track == -1 || fmt == null) return ByteArray(0); ext.selectTrack(track); val dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!); dec.configure(fmt, null, null, 0); dec.start(); val out = ByteArrayOutputStream(); val info = MediaCodec.BufferInfo(); var eos = false; while (!eos) { val inIdx = dec.dequeueInputBuffer(10000); if (inIdx >= 0) { val buf = dec.getInputBuffer(inIdx)!!; val sz = ext.readSampleData(buf, 0); if (sz < 0) { dec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); eos = true } else { dec.queueInputBuffer(inIdx, 0, sz, ext.sampleTime, 0); ext.advance() } }; var outIdx = dec.dequeueOutputBuffer(info, 10000); while (outIdx >= 0) { val buf = dec.getOutputBuffer(outIdx)!!; val chunk = ByteArray(info.size); buf.get(chunk); buf.clear(); out.write(chunk); dec.releaseOutputBuffer(outIdx, false); outIdx = dec.dequeueOutputBuffer(info, 0) } }; dec.stop(); dec.release(); ext.release(); return out.toByteArray() }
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
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); var trackIdx = -1; var started = false; val info = MediaCodec.BufferInfo(); var offset = 0; var pts = 0L; var done = false
        while (!done) {
            val inIdx = encoder.dequeueInputBuffer(10000)
            if (inIdx >= 0) {
                val buf = encoder.getInputBuffer(inIdx)!!; buf.clear()
                if (offset >= pcm.size) encoder.queueInputBuffer(inIdx, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                else { val len = min(buf.remaining(), pcm.size - offset); buf.put(pcm, offset, len); encoder.queueInputBuffer(inIdx, 0, len, pts, 0); offset += len; pts += (len / 2) * 1_000_000L / rate }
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

    private fun checkForUpdates() {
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
                if (conn.responseCode !in 200..299) return@Thread
                val body = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { it.readText() }
                val json = JSONObject(body)
                val latestTag = json.optString("tag_name", "").trim()
                if (latestTag.isEmpty()) return@Thread

                val pInfo = packageManager.getPackageInfo(packageName, 0)
                val currentVersion = pInfo.versionName ?: "1.0.0"
                if (!isNewerVersion(latestTag, currentVersion)) return@Thread

                val assets = json.optJSONArray("assets") ?: return@Thread
                var apkUrl: String? = null
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    if (asset.optString("name", "").endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url", "")
                        if (apkUrl.isNotEmpty()) break
                    }
                }
                if (apkUrl.isNullOrEmpty()) return@Thread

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
                        .setPositiveButton("Update Now") { _, _ ->
                            downloadAndInstallApk(downloadUrl)
                        }
                        .setNegativeButton("Later", null)
                        .show()
                }
            } catch (_: Exception) {
                // Ignore update check errors when offline or rate-limited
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
        try { mediaPlayer?.release() } catch (_: Exception) {}
        mediaPlayer = null
        super.onDestroy()
    }
}
