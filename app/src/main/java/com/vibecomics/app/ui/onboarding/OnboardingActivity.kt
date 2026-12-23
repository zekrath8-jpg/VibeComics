package com.vibecomics.app.ui.onboarding

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.vibecomics.app.R
import com.vibecomics.app.core.Prefs
import com.vibecomics.app.databinding.ActivityOnboardingBinding
import com.vibecomics.app.ui.main.MainActivity

class OnboardingActivity : AppCompatActivity() {

    private data class Slide(val icon: Int, val title: String, val desc: String)

    private val slides = listOf(
        Slide(
            R.drawable.ob_reader,
            "خواندن، به هر شکلی که دوست داری",
            "حالت تک‌صفحه، دو صفحه و وب‌تون عمودی، زوم دو انگشتی، دو ضربه برای بزرگ‌نمایی و پیش‌بارگذاری روان صفحه‌ها."
        ),
        Slide(
            R.drawable.ob_translate,
            "ترجمه‌ی روی حباب متن",
            "متن روی صفحه را خودکار تشخیص می‌دهد و ترجمه را روی همان نقطه نشان می‌دهد؛ با چند مسیر جایگزین و کش محلی."
        ),
        Slide(
            R.drawable.ob_online,
            "دنیای آنلاین، بدون دردسر",
            "جستجو در MangaDex و Comick و Asura، ذخیره‌ی علاقه‌مندی‌ها، ادامه‌ی مطالعه و مسیرهای ضدفیلتر خودکار."
        )
    )

    private lateinit var b: ActivityOnboardingBinding
    private val dotIds = intArrayOf(R.id.dot0, R.id.dot1, R.id.dot2)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Prefs.onboarded) { goMain(); return }
        b = ActivityOnboardingBinding.inflate(layoutInflater)
        setContentView(b.root)

        b.pager.adapter = SlideAdapter(slides)
        b.pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                for (i in dotIds.indices) {
                    val d = findViewById<View>(dotIds[i])
                    d.layoutParams = d.layoutParams.apply {
                        width = resources.getDimensionPixelSize(
                            if (i == position) R.dimen.dot_active else R.dimen.dot_normal
                        )
                    }
                    d.setBackgroundResource(if (i == position) R.drawable.bg_dot_active else R.drawable.bg_dot)
                }
                b.btnNext.text = if (position == slides.lastIndex) "بیایید شروع کنیم" else "بعدی"
            }
        })

        b.btnNext.setOnClickListener {
            if (b.pager.currentItem < slides.lastIndex) {
                b.pager.currentItem = b.pager.currentItem + 1
            } else finishOnboarding()
        }
        b.btnSkip.setOnClickListener { finishOnboarding() }
    }

    private fun finishOnboarding() {
        Prefs.onboarded = true
        goMain()
    }

    private fun goMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private class SlideAdapter(private val items: List<Slide>) :
        RecyclerView.Adapter<SlideHolder>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SlideHolder {
            val v = LayoutInflater.from(parent.context)
                .inflate(R.layout.page_onboarding, parent, false)
            return SlideHolder(v)
        }

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: SlideHolder, position: Int) {
            val s = items[position]
            holder.image.setImageResource(s.icon)
            holder.title.text = s.title
            holder.desc.text = s.desc
        }
    }

    private class SlideHolder(v: View) : RecyclerView.ViewHolder(v) {
        val image: ImageView = v.findViewById(R.id.illustration)
        val title: TextView = v.findViewById(R.id.title)
        val desc: TextView = v.findViewById(R.id.desc)
    }
}
