package ly.rawabi.app

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText

/** شاشة الدخول الأصلية — تُطلب مرة واحدة فقط حتى تسجيل الخروج */
class LoginActivity : AppCompatActivity() {

    private lateinit var user: TextInputEditText
    private lateinit var pass: TextInputEditText
    private lateinit var btn: MaterialButton
    private lateinit var err: TextView
    private lateinit var busy: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        user = findViewById(R.id.lg_user)
        pass = findViewById(R.id.lg_pass)
        btn = findViewById(R.id.lg_btn)
        err = findViewById(R.id.lg_err)
        busy = findViewById(R.id.lg_busy)

        intent.getStringExtra(EXTRA_MSG)?.let { showErr(it) }

        pass.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_DONE || id == EditorInfo.IME_ACTION_GO) { submit(); true } else false
        }
        btn.setOnClickListener { submit() }
    }

    private fun submit() {
        val u = user.text?.toString()?.trim().orEmpty()
        val p = pass.text?.toString().orEmpty()
        if (u.isEmpty() || p.isEmpty()) { showErr("أدخل اسم المستخدم وكلمة المرور"); return }
        setBusy(true)
        Thread {
            val r = Session.login(u, p)
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                setBusy(false)
                when (r) {
                    is Session.Result.Ok -> {
                        Session.save(this, u, p)
                        startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_FRESH, true))
                        finish()
                    }
                    is Session.Result.Denied -> showErr(r.message)
                    is Session.Result.NetError -> showErr(r.message)
                }
            }
        }.start()
    }

    private fun setBusy(b: Boolean) {
        busy.visibility = if (b) View.VISIBLE else View.GONE
        btn.isEnabled = !b
        btn.text = if (b) "جاري الدخول…" else getString(R.string.login_btn)
    }

    private fun showErr(m: String) {
        err.text = m
        err.visibility = View.VISIBLE
    }

    companion object {
        const val EXTRA_MSG = "msg"
    }
}
