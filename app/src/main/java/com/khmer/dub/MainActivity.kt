package com.khmer.dub

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.media.*
import android.net.Uri
import android.os.Bundle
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

data class DubSegment(val index: Int, val time: String, val src: String, var kh: String)

class MainActivity : AppCompatActivity() {

    private val API_KEY = "AQ.Ab8RN6Je0s6Xza5OL0UcvTPDi" + "W55Lk-d8808FdMS55KBxLnsMQ"
    private lateinit var videoView: VideoView
    private lateinit var tvStatus: TextView
    private lateinit var llSegments: LinearLayout
    private var videoUri: Uri? = null
    private val segments = mutableListOf<DubSegment>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        videoView = findViewById(R.id.videoView)
        tvStatus = findViewById(R.id.tvStatus)
        llSegments = findViewById(R.id.llSegments)

        videoView.setOnClickListener { if (videoView.isPlaying) videoView.pause() else videoView.start() }

        findViewById<Button>(R.id.btnPickVideo).setOnClickListener {
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).apply { type = "video/*" }, 1002)
        }

        findViewById<Button>(R.id.btnTranslate).setOnClickListener {
            val uri = videoUri ?: return@setOnClickListener Toast.makeText(this, "សូមរើសវីដេអូសិន!", Toast.LENGTH_SHORT).show()
            tvStatus.text = "⏳ កំពុងបំបែកសំឡេង & បកប្រែតាមឃ្លា..."
            translateVideoToCards(uri)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == 1002 && res == Activity.RESULT_OK && data?.data != null) {
            videoUri = data.data!!
            videoView.setVideoURI(videoUri)
            videoView.start()
            tvStatus.text = "✅ បានបញ្ចូលវីដេអូ! ចុច '✨ បកប្រែ'"
        }
    }

    private fun renderCards() {
        llSegments.removeAllViews()
        val inf = LayoutInflater.from(this)
        for (seg in segments) {
            val card = inf.inflate(R.layout.item_segment, llSegments, false)
            card.findViewById<TextView>(R.id.tvIndex).text = seg.index.toString()
            card.findViewById<TextView>(R.id.tvTime).text = seg.time
            card.findViewById<TextView>(R.id.tvSrc).text = "SRC  ${seg.src}"
            card.findViewById<TextView>(R.id.tvKh).text = "KH   ${seg.kh}"
            card.findViewById<Button>(R.id.btnSegEdit).setOnClickListener {
                val input = EditText(this).apply { setText(seg.kh); setTextColor(Color.BLACK) }
                AlertDialog.Builder(this).setTitle("កែឃ្លាទី ${seg.index}").setView(input)
                    .setPositiveButton("រក្សាទុក") { _, _ -> seg.kh = input.text.toString().trim(); renderCards() }
                    .setNegativeButton("បោះបង់", null).show()
            }
            llSegments.addView(card)
        }
    }

    private fun apiHost(): String = "generativelanguage" + ".googleapis" + ".com"

    private fun translateVideoToCards(uri: Uri) {
        Thread {
            try {
                val wavBytes = extractWav(uri)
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
                        renderCards()
                        tvStatus.text = "✅ បកប្រែជោគជ័យ (${segments.size} ឃ្លា)!"
                    } else tvStatus.text = "Error ($code): $resStr"
                }
            } catch (e: Exception) { runOnUiThread { tvStatus.text = "Error: ${e.message}" } }
        }.start()
    }

    private fun extractWav(uri: Uri): ByteArray {
        val out = ByteArrayOutputStream(); val ext = MediaExtractor()
        try {
            ext.setDataSource(this, uri, null)
            var track = -1; var fmt: MediaFormat? = null
            for (i in 0 until ext.trackCount) { val f = ext.getTrackFormat(i); if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; fmt = f; break } }
            if (track < 0 || fmt == null) return ByteArray(0)
            ext.selectTrack(track)
            val dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!); dec.configure(fmt, null, null, 0); dec.start()
            val rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE); val ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val info = MediaCodec.BufferInfo(); var eos = false; val step = rate / 16000.0; var pos = 0.0
            while (!eos) {
                val inIdx = dec.dequeueInputBuffer(10000)
                if (inIdx >= 0) {
                    val s = ext.readSampleData(dec.getInputBuffer(inIdx)!!, 0)
                    if (s < 0) { dec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); eos = true }
                    else { dec.queueInputBuffer(inIdx, 0, s, ext.sampleTime, 0); ext.advance() }
                }
                var outIdx = dec.dequeueOutputBuffer(info, 10000)
                while (outIdx >= 0) {
                    val chunk = ByteArray(info.size); dec.getOutputBuffer(outIdx)!!.get(chunk); dec.releaseOutputBuffer(outIdx, false)
                    val shorts = ShortArray(chunk.size / 2); ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
                    val frames = shorts.size / ch
                    while (pos.toInt() < frames) { val s = shorts[pos.toInt() * ch].toInt(); out.write(s and 0xff); out.write((s shr 8) and 0xff); pos += step }
                    pos -= frames; outIdx = dec.dequeueOutputBuffer(info, 0)
                }
            }
            dec.stop(); dec.release()
        } catch (_: Exception) {} finally { ext.release() }
        val pcm = out.toByteArray()
        val b = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVE".toByteArray()).put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
        b.putInt(16000).putInt(32000).putShort(2).putShort(16).put("data".toByteArray()).putInt(pcm.size).put(pcm)
        return b.array()
    }
}
