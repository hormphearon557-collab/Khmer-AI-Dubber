package com.khmer.dub

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.*
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.OpenableColumns
import android.util.Base64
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

class MainActivity : AppCompatActivity() {

    private lateinit var etApiKey: EditText
    private lateinit var tvSelectedFile: TextView
    private lateinit var etOutputText: EditText
    private var selectedVideoUri: Uri? = null
    private var lastExportedVideo: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        etApiKey = findViewById(R.id.etApiKey)
        tvSelectedFile = findViewById(R.id.tvSelectedFile)
        etOutputText = findViewById(R.id.etOutputText)

        val prefs = getSharedPreferences("KhmerDubPrefs", Context.MODE_PRIVATE)
        etApiKey.setText(prefs.getString("gemini_api_key", ""))

        findViewById<Button>(R.id.btnPickVideo).setOnClickListener {
            val intent = Intent(Intent.ACTION_GET_CONTENT).apply { type = "video/*" }
            startActivityForResult(Intent.createChooser(intent, "រើសវីដេអូ"), 1002)
        }

        findViewById<Button>(R.id.btnTranslate).setOnClickListener {
            val key = etApiKey.text.toString().trim()
            val uri = selectedVideoUri
            if (key.isEmpty() || uri == null) {
                Toast.makeText(this, "សូមដាក់ API Key និងរើសវីដេអូជាមុនសិន!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            prefs.edit().putString("gemini_api_key", key).apply()
            etOutputText.setText("កំពុងបញ្ជូនវីដេអូទៅ AI និងស្តាប់ទឹកដម... សូមរង់ចាំ...")
            processVideoWithGemini(key, uri)
        }

        findViewById<Button>(R.id.btnExportVideo).setOnClickListener {
            val key = etApiKey.text.toString().trim()
            val uri = selectedVideoUri
            val script = etOutputText.text.toString().trim()
            if (key.isEmpty() || uri == null || script.isEmpty()) {
                Toast.makeText(this, "ត្រូវមាន API Key, វីដេអូ និងអត្ថបទបកប្រែជាមុនសិន!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            Toast.makeText(this, "កំពុងបង្កើតសំឡេងខ្មែរ និងច្របាច់ចូលវីដេអូ... សូមរង់ចាំ...", Toast.LENGTH_LONG).show()
            createKhmerDubbedVideo(key, uri, script)
        }

        findViewById<Button>(R.id.btnPlayVideo).setOnClickListener {
            val file = lastExportedVideo
            if (file == null || !file.exists()) {
                Toast.makeText(this, "សូមចុចប៊ូតុងទី ៣ ផលិតវីដេអូជាមុនសិន!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.fromFile(file), "video/mp4")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                startActivity(intent)
            } catch (e: Exception) {
                Toast.makeText(this, "វីដេអូរក្សាទុកក្នុង Download/${file.name}", Toast.LENGTH_LONG).show()
            }
        }

        findViewById<Button>(R.id.btnCopy).setOnClickListener {
            val res = etOutputText.text.toString()
            if (res.isNotEmpty()) {
                val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("Khmer", res))
                Toast.makeText(this, "បានចម្លងអត្ថបទរួចរាល់!", Toast.LENGTH_SHORT).show()
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1002 && resultCode == Activity.RESULT_OK && data?.data != null) {
            selectedVideoUri = data.data!!
            var name = "video.mp4"
            contentResolver.query(selectedVideoUri!!, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (c.moveToFirst() && idx >= 0) name = c.getString(idx)
            }
            tvSelectedFile.text = "✅ បានរើសវីដេអូ៖ $name"
        }
    }

    private fun apiHost(): String = "generativelanguage" + ".googleapis" + ".com"

    private fun processVideoWithGemini(apiKey: String, videoUri: Uri) {
        Thread {
            try {
                val videoBytes = contentResolver.openInputStream(videoUri)?.use { it.readBytes() } ?: throw Exception("អានវីដេអូមិនបាន")
                val mimeType = contentResolver.getType(videoUri) ?: "video/mp4"
                val upConn = (URL("https://${apiHost()}/upload/v1beta/files?uploadType=media&key=$apiKey").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; setRequestProperty("X-Goog-Upload-Protocol", "raw"); setRequestProperty("Content-Type", mimeType); doOutput = true
                }
                upConn.outputStream.use { it.write(videoBytes) }
                val upCode = upConn.responseCode
                val upRes = BufferedReader(InputStreamReader(if (upCode in 200..299) upConn.inputStream else upConn.errorStream)).readText()
                if (upCode !in 200..299) { runOnUiThread { etOutputText.setText("Error Upload ($upCode):\n$upRes") }; return@Thread }

                val fileObj = JSONObject(upRes).getJSONObject("file")
                val fileUri = fileObj.getString("uri"); val fileName = fileObj.getString("name")
                var state = "PROCESSING"; var tries = 0
                while (state == "PROCESSING" && tries < 25) {
                    Thread.sleep(2500)
                    state = JSONObject(URL("https://${apiHost()}/v1beta/$fileName?key=$apiKey").readText()).optString("state", "ACTIVE")
                    tries++
                }

                val prompt = "សូមមើល និងស្តាប់វីដេអូនេះ រួចបកប្រែពាក្យតួអង្គទាំងអស់ទៅជាភាសាខ្មែរសម្រាប់បញ្ចូលសំឡេងរឿង ដោយប្រើពាក្យធម្មជាតិ មានមនោសញ្ចេតនា និងដាក់សញ្ញា (! ? ...) ឱ្យត្រូវតាមទឹកដមដើម។ បញ្ជាក់ [ប្រុស] ឬ [ស្រី] នៅខាងមុខប្រយោគនីមួយៗ។"
                val parts = JSONArray().put(JSONObject().put("file_data", JSONObject().put("mime_type", mimeType).put("file_uri", fileUri))).put(JSONObject().put("text", prompt))
                val payload = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", parts)))
                val conn = (URL("https://${apiHost()}/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; setRequestProperty("Content-Type", "application/json; charset=UTF-8"); doOutput = true
                }
                OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(payload.toString()) }
                val code = conn.responseCode
                val resStr = BufferedReader(InputStreamReader(if (code in 200..299) conn.inputStream else conn.errorStream, "UTF-8")).readText()
                runOnUiThread {
                    if (code in 200..299) {
                        etOutputText.setText(JSONObject(resStr).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text").trim())
                    } else etOutputText.setText("Error ($code):\n$resStr")
                }
            } catch (e: Exception) { runOnUiThread { etOutputText.setText("Error: ${e.message}") } }
        }.start()
    }

    private fun createKhmerDubbedVideo(apiKey: String, videoUri: Uri, script: String) {
        Thread {
            try {
                val prompt = "សូមអានបញ្ចូលសំឡេងអត្ថបទរឿងភាសាខ្មែរខាងក្រោមនេះ ដោយបញ្ចេញទឹកដម លើកដាក់សំឡេង និងមនោសញ្ចេតនាឱ្យរស់រវើកតាមសាច់រឿង (កុំអានពាក្យ [ប្រុស] ឬ [ស្រី] ឱ្យឮសំឡេង គ្រាន់តែប្តូរសំឡេងតាមតួអង្គ)៖\n\n$script"
                val speechCfg = JSONObject().put("voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", "Kore")))
                val genCfg = JSONObject().put("responseModalities", JSONArray().put("AUDIO")).put("speechConfig", speechCfg)
                val payload = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt))))).put("generationConfig", genCfg)

                val conn = (URL("https://${apiHost()}/v1beta/models/gemini-2.5-flash-preview-tts:generateContent?key=$apiKey").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; setRequestProperty("Content-Type", "application/json; charset=UTF-8"); doOutput = true
                }
                OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(payload.toString()) }
                val code = conn.responseCode
                val resStr = BufferedReader(InputStreamReader(if (code in 200..299) conn.inputStream else conn.errorStream, "UTF-8")).readText()
                if (code !in 200..299) { runOnUiThread { etOutputText.setText("Error សំឡេង ($code):\n$resStr") }; return@Thread }

                val parts = JSONObject(resStr).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
                var b64: String? = null
                for (i in 0 until parts.length()) if (parts.getJSONObject(i).has("inlineData")) { b64 = parts.getJSONObject(i).getJSONObject("inlineData").getString("data"); break }
                val rawAudio = Base64.decode(b64 ?: throw Exception("គ្មានទិន្នន័យសំឡេង"), Base64.DEFAULT)
                val khmerPcm = if (rawAudio.size > 44 && rawAudio[0] == 'R'.code.toByte()) rawAudio.copyOfRange(44, rawAudio.size) else rawAudio

                val bgmPcm = extractBackgroundMusicPcm(videoUri, 24000)
                val mixedPcm = mixPcmAudio(bgmPcm, khmerPcm)
                val tempAac = File(cacheDir, "dub_audio.m4a")
                encodePcmToAac(mixedPcm, 24000, tempAac)

                val outVideo = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "KhmerDub_Video_${System.currentTimeMillis()}.mp4")
                muxVideoAndAudio(videoUri, tempAac, outVideo)
                lastExportedVideo = outVideo
                runOnUiThread { Toast.makeText(this, "🎉 ផលិតវីដេអូជោគជ័យ! Download/${outVideo.name}", Toast.LENGTH_LONG).show() }
            } catch (e: Exception) { runOnUiThread { etOutputText.setText("Error: ${e.message}") } }
        }.start()
    }

    private fun extractBackgroundMusicPcm(videoUri: Uri, targetRate: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(this, videoUri, null)
            var audioTrack = -1; var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { audioTrack = i; format = f; break }
            }
            if (audioTrack < 0 || format == null) return ByteArray(0)
            extractor.selectTrack(audioTrack)
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            decoder.configure(format, null, null, 0); decoder.start()
            val srcRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE); val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val info = MediaCodec.BufferInfo(); var isEos = false; val step = srcRate.toDouble() / targetRate.toDouble(); var pos = 0.0
            while (!isEos) {
                val inIdx = decoder.dequeueInputBuffer(10000)
                if (inIdx >= 0) {
                    val size = extractor.readSampleData(decoder.getInputBuffer(inIdx)!!, 0)
                    if (size < 0) { decoder.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); isEos = true }
                    else { decoder.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0); extractor.advance() }
                }
                var outIdx = decoder.dequeueOutputBuffer(info, 10000)
                while (outIdx >= 0) {
                    val chunk = ByteArray(info.size); decoder.getOutputBuffer(outIdx)!!.get(chunk); decoder.releaseOutputBuffer(outIdx, false)
                    val shorts = ShortArray(chunk.size / 2); ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
                    val frames = shorts.size / channels
                    while (pos.toInt() < frames) {
                        val f = pos.toInt() * channels
                        val bgm = (if (channels >= 2) ((shorts[f].toInt() - shorts[f + 1].toInt()) * 0.45).toInt() else (shorts[f].toInt() * 0.12).toInt()).coerceIn(-32768, 32767)
                        out.write(bgm and 0xff); out.write((bgm shr 8) and 0xff); pos += step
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
        for (i in 0 until vExt.trackCount) {
            val f = vExt.getTrackFormat(i)
            if (f.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) { vTrack = i; vExt.selectTrack(i); vMux = muxer.addTrack(f); muxer.setOrientationHint(if (f.containsKey(MediaFormat.KEY_ROTATION)) f.getInteger(MediaFormat.KEY_ROTATION) else 0); break }
        }
        var aTrack = -1; var aMux = -1
        for (i in 0 until aExt.trackCount) { val f = aExt.getTrackFormat(i); if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { aTrack = i; aExt.selectTrack(i); aMux = muxer.addTrack(f); break } }
        muxer.start(); val buf = ByteBuffer.allocate(1024 * 1024); val info = MediaCodec.BufferInfo()
        if (vTrack >= 0) while (true) { val s = vExt.readSampleData(buf, 0); if (s < 0) break; info.set(0, s, vExt.sampleTime, vExt.sampleFlags); muxer.writeSampleData(vMux, buf, info); vExt.advance() }
        if (aTrack >= 0) while (true) { val s = aExt.readSampleData(buf, 0); if (s < 0) break; info.set(0, s, aExt.sampleTime, aExt.sampleFlags); muxer.writeSampleData(aMux, buf, info); aExt.advance() }
        muxer.stop(); muxer.release(); vExt.release(); aExt.release()
    }
}
