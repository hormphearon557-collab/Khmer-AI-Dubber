package com.khmer.dub

import android.content.*
import android.os.Bundle
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import org.json.*
import java.net.*
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val etKey = findViewById<EditText>(R.id.etKey)
        val etInput = findViewById<EditText>(R.id.etInput)
        val tvOut = findViewById<TextView>(R.id.tvOut)
        val prefs = getSharedPreferences("app", MODE_PRIVATE)
        etKey.setText(prefs.getString("k", ""))

        val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            uri?.let {
                etInput.setText(contentResolver.openInputStream(it)?.bufferedReader()?.readText() ?: "")
            }
        }
        findViewById<Button>(R.id.btnPick).setOnClickListener { picker.launch("*/*") }

        findViewById<Button>(R.id.btnRun).setOnClickListener {
            val key = etKey.text.toString().trim()
            val txt = etInput.text.toString().trim()
            if (key.isEmpty() || txt.isEmpty()) return@setOnClickListener
            prefs.edit().putString("k", key).apply()
            tvOut.text = "កំពុងបកប្រែ..."
            thread {
                val res = try {
                    val h = listOf("generativelanguage", "googleapis", "com").joinToString(".")
                    val pth = "/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$key"
                    val c = (URL("https://$h$pth").openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        setRequestProperty("Content-Type", "application/json")
                        doOutput = true
                    }
                    val p = "បកប្រែអត្ថបទរឿងនេះមកជាភាសាខ្មែរឱ្យបានពិរោះ និងរក្សាទម្រង់ដើម (បើជា SRT សូមរក្សាម៉ោងដដែល)៖\n\n$txt"
                    val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", p)))))
                    c.outputStream.use { it.write(body.toString().toByteArray()) }
                    val s = if (c.responseCode in 200..299) c.inputStream else c.errorStream
                    val raw = s.bufferedReader().readText()
                    if (c.responseCode in 200..299) {
                        JSONObject(raw).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
                    } else "Error ${c.responseCode}: $raw"
                } catch (e: Exception) { "Error: ${e.message}" }
                runOnUiThread { tvOut.text = res }
            }
        }

        findViewById<Button>(R.id.btnCopy).setOnClickListener {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("km", tvOut.text))
            Toast.makeText(this, "បានចម្លងរួចរាល់!", Toast.LENGTH_SHORT).show()
        }
    }
}
