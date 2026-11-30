package ly.rawabi.app

import android.content.Context
import android.content.SharedPreferences
import android.webkit.CookieManager
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/** حفظ بيانات الدخول مشفّرة على الجهاز + الدخول للمنظومة عبر api.php */
object Session {

    private fun prefs(ctx: Context): SharedPreferences {
        return try {
            val key = MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            EncryptedSharedPreferences.create(
                ctx, "secure_session", key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            ctx.getSharedPreferences("session_fallback", Context.MODE_PRIVATE)
        }
    }

    fun user(ctx: Context): String? = prefs(ctx).getString("u", null)
    fun pass(ctx: Context): String? = prefs(ctx).getString("p", null)
    fun hasCreds(ctx: Context): Boolean = !user(ctx).isNullOrEmpty() && !pass(ctx).isNullOrEmpty()

    fun save(ctx: Context, u: String, p: String) {
        prefs(ctx).edit().putString("u", u).putString("p", p).apply()
    }

    fun clear(ctx: Context) {
        prefs(ctx).edit().clear().apply()
        val cm = CookieManager.getInstance()
        cm.removeAllCookies(null)
        cm.flush()
    }

    sealed class Result {
        object Ok : Result()
        data class Denied(val message: String) : Result()
        data class NetError(val message: String) : Result()
    }

    /** يُستدعى في خيط خلفي. يدخل للمنظومة ويضع كوكي الجلسة في WebView. */
    fun login(u: String, p: String): Result {
        val base = BuildConfig.BASE_URL
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(base + "api.php?a=login").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 20000
                doOutput = true
                instanceFollowRedirects = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("X-Lilas", "1")
                setRequestProperty("Accept", "application/json")
            }
            val body = JSONObject().put("u", u).put("p", p).put("remember", true).toString()
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            val json = try { JSONObject(text) } catch (e: Exception) { null }

            if (code in 200..299 && json != null && json.optBoolean("ok", false)) {
                val cm = CookieManager.getInstance()
                cm.setAcceptCookie(true)
                conn.headerFields.forEach { (k, values) ->
                    if (k != null && k.equals("Set-Cookie", ignoreCase = true)) {
                        values.forEach { cm.setCookie(base, it) }
                    }
                }
                cm.flush()
                Result.Ok
            } else if (code == 401 || code == 403 || code == 429 || (json != null && json.has("error"))) {
                Result.Denied(json?.optString("error")?.takeIf { it.isNotBlank() }
                    ?: "اسم المستخدم أو كلمة المرور غير صحيحة")
            } else {
                Result.NetError("استجابة غير متوقعة من الخادم ($code)")
            }
        } catch (e: Exception) {
            Result.NetError("تعذر الاتصال بالخادم — تحقق من الإنترنت")
        } finally {
            conn?.disconnect()
        }
    }

    /** تسجيل الخروج من الخادم (خيط خلفي) */
    fun serverLogout() {
        val base = BuildConfig.BASE_URL
        try {
            val c = (URL(base + "api.php?a=logout").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8000
                readTimeout = 8000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("X-Lilas", "1")
                CookieManager.getInstance().getCookie(base)?.let { setRequestProperty("Cookie", it) }
            }
            OutputStreamWriter(c.outputStream).use { it.write("{}") }
            c.responseCode
            c.disconnect()
        } catch (_: Exception) {
        }
    }
}
