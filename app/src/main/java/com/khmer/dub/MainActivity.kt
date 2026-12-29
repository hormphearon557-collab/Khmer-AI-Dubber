package com.khmer.dub

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.speech.tts.TextToSpeech
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private lateinit var etApiKey: EditText
    private lateinit var etInputText: EditText
    private lateinit var etOutputText: EditText
    private lateinit var tts: TextToSpeech
    private var isTtsReady = false
    private val PICK_FILE_CODE = 1001

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        etApiKey = findViewById(R.id.etApiKey)
        etInputText = findViewById(R.id.etInputText)
        etOutputText = findViewById(R.id.etOutputText)

        val btnPickFile = findViewById<Button>(R.id.btnPickFile)
        val btnTranslate = findViewById<Button>(R.id.btnTranslate)
        val btnSpeak = findViewById<Button>(R.id.btnSpeak)
        val btnSaveAudio = findViewById<Button>(R.id.btnSaveAudio)
        val btnCopy = findViewById<Button>(R.id.btnCopy)

        val prefs = getSharedPreferences("KhmerDubPrefs", Context.MODE_PRIVATE)
        etApiKey.setText(prefs.getString("gemini_api_key", ""))

        tts = TextToSpeech(this, this)

        btnPickFile.setOnClickListener {
            val intent = Intent(Intent.ACTION_GET_CONTENT)
            intent.type = "*/*"
            startActivityForResult(Intent.createChooser(intent, "ជ្រើសរើសឯកសារ"), PICK_FILE_CODE)
        }

        btnTranslate.setOnClickListener {
            val apiKey = etApiKey.text.toString().trim()
            val text = etInputText.text.toString().trim()

            if (apiKey.isEmpty()) {
                Toast.makeText(this, "សូមបញ្ចូល Gemini API Key ជាមុនសិន!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (text.isEmpty()) {
                Toast.makeText(this, "សូមបញ្ចូលអត្ថបទដែលត្រូវបកប្រែ!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            prefs.edit().putString("gemini_api_key", apiKey).apply()
            etOutputText.setText("កំពុងបកប្រែ... សូមរង់ចាំបន្តិច...")
            translateWithGemini(apiKey, text)
        }

        btnSpeak.setOnClickListener {
            val khmerText = etOutputText.text.toString().trim()
            if (khmerText.isEmpty()) {
                Toast.makeText(this, "មិនទាន់មានអត្ថបទខ្មែរសម្រាប់អានទេ!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (isTtsReady) {
                val cleanText = cleanSrtText(khmerText)
                tts.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, "khmer_dub_utterance")
            } else {
                Toast.makeText(this, "ប្រព័ន្ធសំឡេងមិនទាន់រួចរាល់ទេ សូមពិនិត្យ Google TTS ក្នុងទូរស័ព្ទ!", Toast.LENGTH_LONG).show()
            }
        }

        btnSaveAudio.setOnClickListener {
            val khmerText = etOutputText.text.toString().trim()
            if (khmerText.isEmpty()) {
                Toast.makeText(this, "មិនទាន់មានអត្ថបទខ្មែរសម្រាប់រក្សាទុកទេ!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (isTtsReady) {
                val cleanText = cleanSrtText(khmerText)
                val downloadDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val fileName = "KhmerDub_${System.currentTimeMillis()}.wav"
                val outFile = File(downloadDir, fileName)

                val result = tts.synthesizeToFile(cleanText, null, outFile, "khmer_save_audio")
                if (result == TextToSpeech.SUCCESS) {
                    Toast.makeText(this, "កំពុងរក្សាទុកទៅ Download/$fileName", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this, "បរាជ័យក្នុងការបង្កើត File សំឡេង!", Toast.LENGTH_SHORT).show()
                }
            }
        }

        btnCopy.setOnClickListener {
            val resultText = etOutputText.text.toString()
            if (resultText.isNotEmpty()) {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val clip = ClipData.newPlainText("Khmer Translation", resultText)
                clipboard.setPrimaryClip(clip)
                Toast.makeText(this, "បានចម្លងអត្ថបទខ្មែររួចរាល់!", Toast.LENGTH_SHORT).show()
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PICK_FILE_CODE && resultCode == Activity.RESULT_OK) {
            data?.data?.let { uri ->
                try {
                    val inputStream = contentResolver.openInputStream(uri)
                    val reader = BufferedReader(InputStreamReader(inputStream))
                    val content = reader.readText()
                    reader.close()
                    etInputText.setText(content)
                    Toast.makeText(this, "បានបញ្ចូលឯកសារជោគជ័យ!", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this, "មានបញ្ហាក្នុងការអានឯកសារ៖ ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun cleanSrtText(raw: String): String {
        return raw.lines().filter { line ->
            val trimmed = line.trim()
            trimmed.isNotEmpty() && !trimmed.matches(Regex("^\\d+$")) && !trimmed.contains("-->")
        }.joinToString(" ")
    }

    private fun translateWithGemini(apiKey: String, text: String) {
        Thread {
            try {
                val host = "generativelanguage.googleapis.com"
                val path = "/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey"
                val url = URL("https://$host$path")
                val conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                conn.doOutput = true

                val prompt = "សូមបកប្រែអត្ថបទខាងក្រោមនេះទៅជាភាសាខ្មែរឱ្យមានន័យធម្មជាតិ សម្រាប់បញ្ចូលសំឡេងរឿង (បើជាទម្រង់ SRT សូមរក្សាលេខរៀង និងម៉ោងឱ្យនៅដដែល ហើយបកប្រែតែអត្ថបទនិយាយ)៖\n\n$text"

                val partObj = JSONObject().put("text", prompt)
                val partsArr = JSONArray().put(partObj)
                val contentObj = JSONObject().put("parts", partsArr)
                val contentsArr = JSONArray().put(contentObj)
                val payload = JSONObject().put("contents", contentsArr)

                val writer = OutputStreamWriter(conn.outputStream, "UTF-8")
                writer.write(payload.toString())
                writer.flush()
                writer.close()

                val responseCode = conn.responseCode
                val stream = if (responseCode in 200..299) conn.inputStream else conn.errorStream
                val reader = BufferedReader(InputStreamReader(stream, "UTF-8"))
                val responseStr = reader.readText()
                reader.close()

                runOnUiThread {
                    if (responseCode in 200..299) {
                        val jsonRes = JSONObject(responseStr)
                        val translated = jsonRes
                            .getJSONArray("candidates")
                            .getJSONObject(0)
                            .getJSONObject("content")
                            .getJSONArray("parts")
                            .getJSONObject(0)
                            .getString("text")
                        etOutputText.setText(translated.trim())
                    } else {
                        etOutputText.setText("មានបញ្ហា API ($responseCode)៖\n$responseStr")
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    etOutputText.setText("បរាជ័យក្នុងការតភ្ជាប់៖ ${e.message}")
                }
            }
        }.start()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts.setLanguage(Locale("km", "KH"))
            isTtsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
            if (!isTtsReady) {
                Toast.makeText(this, "ទូរស័ព្ទមិនទាន់មានទិន្នន័យសំឡេងខ្មែរ (Khmer TTS) ទេ!", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onDestroy() {
        if (::tts.isInitialized) {
            tts.stop()
            tts.shutdown()
        }
        super.onDestroy()
    }
}
