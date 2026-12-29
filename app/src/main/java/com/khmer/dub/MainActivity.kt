package com.khmer.dub

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.OpenableColumns
import android.util.Base64
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MainActivity : AppCompatActivity() {

    private lateinit var etApiKey: EditText
    private lateinit var tvSelectedFile: TextView
    private lateinit var etInputText: EditText
    private lateinit var etOutputText: EditText
    private var selectedVideoUri: Uri? = null
    private var lastSavedAudioFile: File? = null
    private var mediaPlayer: MediaPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        etApiKey = findViewById(R.id.etApiKey)
        tvSelectedFile = findViewById(R.id.tvSelectedFile)
        etInputText = findViewById(R.id.etInputText)
        etOutputText = findViewById(R.id.etOutputText)

        val prefs = getSharedPreferences("KhmerDubPrefs", Context.MODE_PRIVATE)
        etApiKey.setText(prefs.getString("gemini_api_key", ""))

        findViewById<Button>(R.id.btnPickVideo).setOnClickListener {
            val intent = Intent(Intent.ACTION_GET_CONTENT).apply { type = "video/*" }
            startActivityForResult(Intent.createChooser(intent, "រើសវីដេអូ"), 1002)
        }

        findViewById<Button>(R.id.btnPickFile).setOnClickListener {
            val intent = Intent(Intent.ACTION_GET_CONTENT).apply { type = "*/*" }
            startActivityForResult(Intent.createChooser(intent, "រើសឯកសារ"), 1001)
        }

        findViewById<Button>(R.id.btnTranslate).setOnClickListener {
            val key = etApiKey.text.toString().trim()
            if (key.isEmpty()) {
                Toast.makeText(this, "សូមបញ្ចូល API Key!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            prefs.edit().putString("gemini_api_key", key).apply()
            if (selectedVideoUri != null) {
                etOutputText.setText("កំពុងបញ្ជូនវីដេអូទៅ AI និងស្តាប់ទឹកដម... សូមរង់ចាំ...")
                processVideoWithGemini(key, selectedVideoUri!!)
            } else {
                val txt = etInputText.text.toString().trim()
                if (txt.isEmpty()) {
                    Toast.makeText(this, "សូមរើសវីដេអូ ឬវាយអត្ថបទ!", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                etOutputText.setText("កំពុងបកប្រែបែបមានទឹកដម...")
                translateTextWithGemini(key, txt)
            }
        }

        findViewById<Button>(R.id.btnGenerateVoice).setOnClickListener {
            val key = etApiKey.text.toString().trim()
            val script = etOutputText.text.toString().trim()
            if (key.isEmpty() || script.isEmpty()) {
                Toast.makeText(this, "ត្រូវមាន API Key និងអត្ថបទខ្មែរ!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            Toast.makeText(this, "កំពុងបង្កើតសំឡេង AI មានទឹកដម...", Toast.LENGTH_LONG).show()
            generateEmotionalAudio(key, script)
        }

        findViewById<Button>(R.id.btnPlayAudio).setOnClickListener {
            val file = lastSavedAudioFile
            if (file == null || !file.exists()) {
                Toast.makeText(this, "សូមចុចប៊ូតុងទី ២ បង្កើតសំឡេងសិន!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            try {
                mediaPlayer?.release()
                mediaPlayer = MediaPlayer().apply {
                    setDataSource(file.absolutePath)
                    prepare()
                    start()
                }
                Toast.makeText(this, "កំពុងចាក់៖ ${file.name}", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<Button>(R.id.btnCopy).setOnClickListener {
            val res = etOutputText.text.toString()
            if (res.isNotEmpty()) {
                val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("Khmer", res))
                Toast.makeText(this, "បានចម្លងរួចរាល់!", Toast.LENGTH_SHORT).show()
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != Activity.RESULT_OK || data?.data == null) return
        val uri = data.data!!
        if (requestCode == 1002) {
            selectedVideoUri = uri
            var name = "video.mp4"
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (c.moveToFirst() && idx >= 0) name = c.getString(idx)
            }
            tvSelectedFile.text = "✅ បានរើសវីដេអូ៖ $name"
        } else if (requestCode == 1001) {
            selectedVideoUri = null
            tvSelectedFile.text = "ប្រើអត្ថបទពីឯកសារ"
            try {
                BufferedReader(InputStreamReader(contentResolver.openInputStream(uri))).use {
                    etInputText.setText(it.readText())
                }
            } catch (e: Exception) {
                Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun apiHost(): String = "generativelanguage" + ".googleapis" + ".com"

    private fun processVideoWithGemini(apiKey: String, videoUri: Uri) {
        Thread {
            try {
                val videoBytes = contentResolver.openInputStream(videoUri)?.use { it.readBytes() }
                    ?: throw Exception("មិនអាចអានវីដេអូបាន")
                val mimeType = contentResolver.getType(videoUri) ?: "video/mp4"

                val upUrl = URL("https://${apiHost()}/upload/v1beta/files?uploadType=media&key=$apiKey")
                val upConn = (upUrl.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("X-Goog-Upload-Protocol", "raw")
                    setRequestProperty("Content-Type", mimeType)
                    doOutput = true
                }
                upConn.outputStream.use { it.write(videoBytes) }

                val upCode = upConn.responseCode
                val upRes = BufferedReader(InputStreamReader(if (upCode in 200..299) upConn.inputStream else upConn.errorStream)).readText()
                if (upCode !in 200..299) {
                    runOnUiThread { etOutputText.setText("បរាជ័យ Upload ($upCode)៖\n$upRes") }
                    return@Thread
                }

                val fileObj = JSONObject(upRes).getJSONObject("file")
                val fileUri = fileObj.getString("uri")
                val fileName = fileObj.getString("name")

                var state = "PROCESSING"
                var tries = 0
                while (state == "PROCESSING" && tries < 25) {
                    Thread.sleep(2500)
                    val checkRes = JSONObject(URL("https://${apiHost()}/v1beta/$fileName?key=$apiKey").readText())
                    state = checkRes.optString("state", "ACTIVE")
                    tries++
                }

                val prompt = "សូមមើល និងស្តាប់សំឡេងក្នុងវីដេអូនេះ រួចបកប្រែពាក្យតួអង្គទាំងអស់ទៅជាភាសាខ្មែរសម្រាប់បញ្ចូលសំឡេងរឿង ដោយប្រើពាក្យធម្មជាតិ មានមនោសញ្ចេតនា និងដាក់សញ្ញា (! ? ...) ឱ្យត្រូវតាមទឹកដមដើម។ បញ្ជាក់ [ប្រុស] ឬ [ស្រី] នៅខាងមុខប្រយោគនីមួយៗ។"
                val parts = JSONArray()
                    .put(JSONObject().put("file_data", JSONObject().put("mime_type", mimeType).put("file_uri", fileUri)))
                    .put(JSONObject().put("text", prompt))
                val payload = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", parts)))

                val conn = (URL("https://${apiHost()}/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    doOutput = true
                }
                OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(payload.toString()) }

                val code = conn.responseCode
                val resStr = BufferedReader(InputStreamReader(if (code in 200..299) conn.inputStream else conn.errorStream, "UTF-8")).readText()
                runOnUiThread {
                    if (code in 200..299) {
                        val txt = JSONObject(resStr).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
                        etOutputText.setText(txt.trim())
                    } else {
                        etOutputText.setText("Error ($code)៖\n$resStr")
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { etOutputText.setText("Error៖ ${e.message}") }
            }
        }.start()
    }

    private fun translateTextWithGemini(apiKey: String, text: String) {
        Thread {
            try {
                val prompt = "សូមបកប្រែអត្ថបទរឿងខាងក្រោមនេះទៅជាភាសាខ្មែរសម្រាប់បញ្ចូលសំឡេង ដោយប្រើពាក្យធម្មជាតិ មានមនោសញ្ចេតនា និងដាក់សញ្ញា (! ? ...) ឱ្យមានទឹកដមលើកដាក់សំឡេង៖\n\n$text"
                val payload = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
                val conn = (URL("https://${apiHost()}/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    doOutput = true
                }
                OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(payload.toString()) }
                val code = conn.responseCode
                val resStr = BufferedReader(InputStreamReader(if (code in 200..299) conn.inputStream else conn.errorStream, "UTF-8")).readText()
                runOnUiThread {
                    if (code in 200..299) {
                        val txt = JSONObject(resStr).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
                        etOutputText.setText(txt.trim())
                    } else {
                        etOutputText.setText("Error ($code)៖\n$resStr")
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { etOutputText.setText("Error៖ ${e.message}") }
            }
        }.start()
    }

    private fun generateEmotionalAudio(apiKey: String, script: String) {
        Thread {
            try {
                val prompt = "សូមអានបញ្ចូលសំឡេងអត្ថបទរឿងភាសាខ្មែរខាងក្រោមនេះ ដោយបញ្ចេញទឹកដម លើកដាក់សំឡេង និងមនោសញ្ចេតនាឱ្យរស់រវើកតាមសាច់រឿង (កុំអានពាក្យ [ប្រុស] ឬ [ស្រី] ឱ្យឮសំឡេង គ្រាន់តែប្តូរសំឡេងតាមតួអង្គ)៖\n\n$script"
                val payload = JSONObject()
                    .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
                    .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("AUDIO")))

                val conn = (URL("https://${apiHost()}/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    doOutput = true
                }
                OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(payload.toString()) }

                val code = conn.responseCode
                val resStr = BufferedReader(InputStreamReader(if (code in 200..299) conn.inputStream else conn.errorStream, "UTF-8")).readText()
                if (code in 200..299) {
                    val parts = JSONObject(resStr).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
                    var b64: String? = null
                    for (i in 0 until parts.length()) {
                        if (parts.getJSONObject(i).has("inlineData")) {
                            b64 = parts.getJSONObject(i).getJSONObject("inlineData").getString("data")
                            break
                        }
                    }
                    if (b64 != null) {
                        val pcm = Base64.decode(b64, Base64.DEFAULT)
                        val wav = addWavHeader(pcm, 24000)
                        val outFile = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "KhmerDub_AI_${System.currentTimeMillis()}.wav")
                        FileOutputStream(outFile).use { it.write(wav) }
                        lastSavedAudioFile = outFile
                        runOnUiThread { Toast.makeText(this, "✅ រក្សាទុកក្នុង Download/${outFile.name}", Toast.LENGTH_LONG).show() }
                    } else {
                        runOnUiThread { Toast.makeText(this, "មិនមានទិន្នន័យសំឡេងពី AI!", Toast.LENGTH_LONG).show() }
                    }
                } else {
                    runOnUiThread { etOutputText.setText("Error សំឡេង ($code)៖\n$resStr") }
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Error៖ ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    private fun addWavHeader(pcm: ByteArray, rate: Int): ByteArray {
        val buf = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVE".toByteArray())
        buf.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
        buf.putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        buf.put("data".toByteArray()).putInt(pcm.size).put(pcm)
        return buf.array()
    }

    override fun onDestroy() {
        mediaPlayer?.release()
        super.onDestroy()
    }
}
