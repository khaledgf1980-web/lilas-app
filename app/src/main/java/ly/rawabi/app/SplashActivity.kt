package ly.rawabi.app

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.animation.AlphaAnimation
import androidx.appcompat.app.AppCompatActivity

/** شاشة الترحيب: أيقونة المنظومة ← اسم الموزع ← شعار زيون */
class SplashActivity : AppCompatActivity() {
    private val ui = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        fade(findViewById(R.id.sp_icon), 0)
        fade(findViewById(R.id.sp_dist), 350)
        fade(findViewById(R.id.sp_xeon), 700)

        ui.postDelayed({
            val next = if (BuildConfig.IS_STAFF && !Session.hasCreds(this))
                Intent(this, LoginActivity::class.java)
            else
                Intent(this, MainActivity::class.java)
            startActivity(next)
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            finish()
        }, 2300)
    }

    private fun fade(v: View, delay: Long) {
        v.alpha = 0f
        ui.postDelayed({
            v.alpha = 1f
            v.startAnimation(AlphaAnimation(0f, 1f).apply { duration = 550 })
        }, delay)
    }

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
