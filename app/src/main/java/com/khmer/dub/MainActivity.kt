package com.khmer.dub

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.media.*
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.util.Base64
import android.view.LayoutInflater
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

data class DubSegment(val index: Int, val time: String, val src: String, var kh: String, var audioFile: File? = null)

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

        videoView.setOnClickListener { if (videoView.isPlaying) videoView.pause() else videoView.start() }

        findViewById<Button>(R.id.btnPickVideo).setOnClickListener {
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).apply { type = "video/*" }, 1002)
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
            isPreviewMode = false
            btnTabOriginal.setBackgroundColor(Color.parseColor("#6D28D9"))
            btnTabPreview.setBackgroundColor(Color.parseColor("#161326"))
            originalVideoUri?.let { videoView.setVideoURI(it); videoView.start() }
        }

        btnTabPreview.setOnClickListener {
            val f = previewVideoFile ?: return@setOnClickListener Toast.makeText(this, "សូមចុច '💾 MP4' ដើម្បីផលិតវីដេអូខ្មែរជាមុនសិន!", Toast.LENGTH_SHORT).show()
            isPreviewMode = true
            btnTabPreview.setBackgroundColor(Color.parseColor("#6D28D9"))
            btnTabOriginal.setBackgroundColor(Color.parseColor("#161326"))
            videoView.setVideoPath(f.absolutePath); videoView.start()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == 1002 && res == Activity.RESULT_OK && data?.data != null) {
            originalVideoUri = data.data!!
            previewVideoFile = null
            videoView.setVideoURI(originalVideoUri)
            videoView.start()
            tvStatus.text = "✅ បានបញ្ចូលវីដេអូ! ចុច '✨ បកប្រែ' ដើម្បីបំបែកឃ្លា"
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
                val wavBytes = extractRawAudioWav(videoUri)
                val upConn = (URL("https://${apiHost()}/upload/v1beta/files?uploadType=media&key=$API_KEY").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; setRequestProperty("X-Goog-Upload-Protocol", "raw"); setRequestProperty("Content-Type", "audio/wav"); doOutput = true
                }
                upConn.outputStream.use { it.write(wavBytes) }
                val upCode = upConn.responseCode
                val upRes = BufferedReader(InputStreamReader(if (upCode in 200..299) upConn.inputStream else upConn.errorStream)).readText()
                if (upCode !in 200..299) { runOnUiThread { tvStatus.text = "Error Upload (\$upCode)" }; return@Thread }

                val fileUri = JSONObject(upRes).getJSONObject("file").getString("uri")
                val prompt = "សូមស្តាប់សំឡេងរឿងនេះ រួចបំបែកឃ្លានិយាយនីមួយៗជាទម្រង់ JSON Array តែប៉ុណ្ណោះ (កុំដាក់អក្សរក្រៅពី JSON) ដោយមាន key: \"time\" (ឧ. \"00:00:01 - 00:00:04\"), \"src\" (ពាក្យដើម), និង \"kh\" (បកប្រែជាខ្មែរមានទឹកដមរឿង ដាក់សញ្ញា ! ? ... ឱ្យត្រូវអារម្មណ៍តួអង្គ)។"
                val parts = JSONArray().put(JSONObject().put("file_data", JSONObject().put("mime_type", "audio/wav").put("file_uri", fileUri))).put(JSONObject().put("text", prompt))
                val payload = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", parts)))

                val conn = (URL("https://${apiHost()}/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$API_KEY").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; setRequestProperty("Content-Type", "application/json; charset=UTF-8"); doOutput = true
                }
                OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(payload.toString()) }
                val code = conn.responseCode
                val resStr = BufferedReader(InputStreamReader(if (code in 200..299) conn.inputStream else conn.errorStream, "UTF-8")).readText()

                runOnUiThread {
                    if (code in 200..299) {
                        var raw = JSONObject(resStr).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text").trim()
                        raw = raw.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
                        val arr = JSONArray(raw)
                        segments.clear()
                        for (i in 0 until arr.length()) {
                            val o = arr.getJSONObject(i)
                            segments.add(DubSegment(i + 1, o.optString("time", "00:00:00"), o.optString("src", ""), o.optString("kh", "")))
                        }
                        renderSegmentCards()
                        tvStatus.text = "✅ បកប្រែបាន ${segments.size} ឃ្លា! ចុច Play ឬ 💾 MP4"
                    } else tvStatus.text = "Error API ($code): $resStr"
                }
            } catch (e: Exception) { runOnUiThread { tvStatus.text = "Error: ${e.message}" } }
        }.start()
    }

    private fun fetchGeminiTtsPcm(text: String): ByteArray {
        val prompt = "សូមអានបញ្ចូលសំឡេងរឿងភាសាខ្មែរខាងក្រោមនេះ ដោយបញ្ចេញទឹកដម និងមនោសញ្ចេតនាឱ្យរស់រវើកតាមសាច់រឿង៖\n\n$text"
        val speechCfg = JSONObject().put("voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", "Kore")))
        val genCfg = JSONObject().put("responseModalities", JSONArray().put("AUDIO")).put("speechConfig", speechCfg)
        val payload = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt))))).put("generationConfig", genCfg)

        val conn = (URL("https://${apiHost()}/v1beta/models/gemini-2.5-flash-preview-tts:generateContent?key=$API_KEY").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; setRequestProperty("Content-Type", "application/json; charset=UTF-8"); doOutput = true
        }
        OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(payload.toString()) }
        val resStr = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).readText()
        val parts = JSONObject(resStr).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
        var b64 = ""
        for (i in 0 until parts.length()) if (parts.getJSONObject(i).has("inlineData")) { b64 = parts.getJSONObject(i).getJSONObject("inlineData").getString("data"); break }
        val raw = Base64.decode(b64, Base64.DEFAULT)
        return if (raw.size > 44 && raw[0] == 'R'.code.toByte()) raw.copyOfRange(44, raw.size) else raw
    }

    private fun playSingleSegment(seg: DubSegment) {
        tvStatus.text = "⏳ កំពុងបង្កើតសំឡេងឃ្លាទី ${seg.index}..."
        Thread {
            try {
                if (seg.audioFile == null || !seg.audioFile!!.exists()) {
                    val pcm = fetchGeminiTtsPcm(seg.kh)
                    val wav = addWavHeader(pcm, 24000)
                    val f = File(cacheDir, "seg_${seg.index}.wav")
                    FileOutputStream(f).use { it.write(wav) }
                    seg.audioFile = f
                }
                runOnUiThread {
                    tvStatus.text = "▶ កំពុងចាក់ឃ្លាទី ${seg.index}"
                    mediaPlayer?.release()
                    mediaPlayer = MediaPlayer().apply { setDataSource(seg.audioFile!!.absolutePath); prepare(); start() }
                }
            } catch (e: Exception) { runOnUiThread { tvStatus.text = "Error សំឡេង: ${e.message}" } }
        }.start()
    }

    private fun exportFullVideo(videoUri: Uri) {
        Thread {
            try {
                val fullScript = segments.joinToString("\n") { it.kh }
                val khmerPcm = fetchGeminiTtsPcm(fullScript)
                val bgmPcm = extractAudioPcm(videoUri, 24000, keepVoice = false)
                val mixedPcm = mixPcmAudio(bgmPcm, khmerPcm)

                val tempAac = File(cacheDir, "full_dub.m4a")
                encodePcmToAac(mixedPcm, 24000, tempAac)

                val outVideo = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "KhmerDub_Pro_${System.currentTimeMillis()}.mp4")
                muxVideoAndAudio(videoUri, tempAac, outVideo)
                previewVideoFile = outVideo

                runOnUiThread {
                    tvStatus.text = "🎉 រួចរាល់! Download/${outVideo.name}"
                    Toast.makeText(this, "ផលិតវីដេអូខ្មែរជោគជ័យ! ចុច 'Preview (ខ្មែរ)' ដើម្បីមើល", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) { runOnUiThread { tvStatus.text = "Error MP4: ${e.message}" } }
        }.start()
    }

    private fun extractRawAudioWav(uri: Uri): ByteArray = addWavHeader(extractAudioPcm(uri, 16000, true), 16000)

    private fun addWavHeader(pcm: ByteArray, rate: Int): ByteArray {
        val b = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVE".toByteArray()).put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
        b.putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(pcm.size).put(pcm)
        return b.array()
    }

    private fun extractAudioPcm(videoUri: Uri, targetRate: Int, keepVoice: Boolean): ByteArray {
        val out = ByteArrayOutputStream(); val extractor = MediaExtractor()
        try {
            extractor.setDataSource(this, videoUri, null)
            var track = -1; var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) { val f = extractor.getTrackFormat(i); if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; format = f; break } }
            if (track < 0 || format == null) return ByteArray(0)
            extractor.selectTrack(track)
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!); decoder.configure(format, null, null, 0); decoder.start()
            val srcRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE); val ch = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val info = MediaCodec.BufferInfo(); var eos = false; val step = srcRate.toDouble() / targetRate.toDouble(); var pos = 0.0
            while (!eos) {
                val inIdx = decoder.dequeueInputBuffer(10000)
                if (inIdx >= 0) {
                    val s = extractor.readSampleData(decoder.getInputBuffer(inIdx)!!, 0)
                    if (s < 0) { decoder.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); eos = true }
                    else { decoder.queueInputBuffer(inIdx, 0, s, extractor.sampleTime, 0); extractor.advance() }
                }
                var outIdx = decoder.dequeueOutputBuffer(info, 10000)
                while (outIdx >= 0) {
                    val chunk = ByteArray(info.size); decoder.getOutputBuffer(outIdx)!!.get(chunk); decoder.releaseOutputBuffer(outIdx, false)
                    val shorts = ShortArray(chunk.size / 2); ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
                    val frames = shorts.size / ch
                    while (pos.toInt() < frames) {
                        val f = pos.toInt() * ch
                        val sample = (if (keepVoice) shorts[f].toInt() else if (ch >= 2) ((shorts[f].toInt() - shorts[f + 1].toInt()) * 0.45).toInt() else (shorts[f].toInt() * 0.12).toInt()).coerceIn(-32768, 32767)
                        out.write(sample and 0xff); out.write((sample shr 8) and 0xff); pos += step
                    }
                    pos -= frames; outIdx = decoder.dequeueOutputBuffer(info, 0)
                }
            }
            decoder.stop(); decoder.release()
        } catch (_: Exception) {} finally { extractor.release() }
        return out.toByteArray()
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

    override fun onDestroy() { mediaPlayer?.release(); super.onDestroy() }
}
