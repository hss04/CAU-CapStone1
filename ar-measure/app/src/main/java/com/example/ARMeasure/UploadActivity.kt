package com.example.ARMeasure

import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** Integration screen: credentials exist only in memory, server address is retained. */
class UploadActivity : AppCompatActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private var sending = false
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 64, 32, 32)
        }
        setContentView(ScrollView(this).apply { addView(layout) })
        fun field(hintText: String, password: Boolean = false): EditText {
            return EditText(this).apply {
                hint = hintText
                inputType = if (password) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_CLASS_TEXT
                layout.addView(this)
            }
        }
        val prefs = getSharedPreferences("upload_settings", MODE_PRIVATE)
        layout.addView(TextView(this).apply { text = "저장한 방 서버 전송\n서버에 등록된 계정으로 로그인합니다. 전송할 때마다 새 방이 생성됩니다." })
        val server = field("서버 주소 (예: https://example.com)").apply { setText(prefs.getString("server", "")) }
        val email = field("이메일")
        val password = field("비밀번호", true)
        val name = field("방 이름").apply { setText("AR 측정 방") }
        val status = TextView(this)
        val upload = Button(this).apply { text = "로그인 후 저장된 방 전송" }
        layout.addView(upload); layout.addView(status)
        upload.setOnClickListener {
            if (sending) return@setOnClickListener
            val raw = getSharedPreferences("room_coordinates", MODE_PRIVATE).getString("last_completed_room", null)
            if (raw == null) { status.text = "먼저 방과 창문을 측정해서 저장하세요."; return@setOnClickListener }
            val base = server.text.toString().trim().trimEnd('/')
            val mail = email.text.toString().trim()
            val pass = password.text.toString()
            val roomName = name.text.toString().trim()
            if (roomName.isBlank()) { status.text = "방 이름을 입력하세요."; return@setOnClickListener }
            try {
                val url = URL(base)
                require(url.protocol == "https" || (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0 && url.protocol == "http"))
                require(url.userInfo == null && url.query == null && url.ref == null)
            } catch (_: Exception) { status.text = "올바른 HTTPS 서버 주소를 입력하세요. HTTP는 디버그 앱에서만 허용됩니다."; return@setOnClickListener }
            sending = true; upload.isEnabled = false; status.text = "전송 중…"
            worker.execute {
                val message = try {
                    val login = request("$base/api/v1/auth/login", JSONObject().put("email", mail).put("password", pass).toString(), null)
                    val token = login.getString("access_token")
                    val result = request("$base/api/v1/rooms/import-ar?name=${java.net.URLEncoder.encode(roomName, "UTF-8")}", raw, token)
                    prefs.edit().putString("server", base).apply()
                    "전송 완료 · 방 ID: ${result.getInt("id")}"
                } catch (e: Exception) { "전송 확인 필요: ${e.message}\n시간 초과라면 서버 방 목록에서 저장 여부를 먼저 확인하세요." }
                runOnUiThread {
                    if (!isDestroyed) { sending = false; upload.isEnabled = true; status.text = message; password.text.clear() }
                }
            }
        }
    }
    private fun request(url: String, body: String, token: String?): JSONObject {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15000; connection.readTimeout = 30000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("서버 응답 HTTP $code")
            return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally { connection.disconnect() }
    }
    override fun onDestroy() { worker.shutdown(); super.onDestroy() }
}
