package com.vibecomics.app.ui.main

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.vibecomics.app.R
import com.vibecomics.app.VibeApp
import com.vibecomics.app.core.Db
import com.vibecomics.app.core.Prefs
import com.vibecomics.app.core.toast
import com.vibecomics.app.databinding.FragmentSettingsBinding
import com.vibecomics.app.io.ImagePipeline
import com.vibecomics.app.net.Net
import com.vibecomics.app.net.Ocr
import com.vibecomics.app.net.Translate
import com.vibecomics.app.ui.lock.LockActivity

class SettingsFragment : Fragment() {

    private var _b: FragmentSettingsBinding? = null
    private val b get() = _b!!
    private val db get() = Db.get(VibeApp.instance)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        _b = FragmentSettingsBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        build()
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun toast(msg: String) {
        val c = context ?: return
        c.toast(msg)
    }

    private fun cc(id: Int): Int =
        androidx.core.content.ContextCompat.getColor(requireContext(), id)

    // ---------------- builders ----------------

    private fun header(text: String): TextView =
        TextView(requireContext()).apply {
            this.text = text
            textSize = 24f
            setTextColor(cc(R.color.vibe_text))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(6), 0, 0, dp(14)) }
            layoutParams = lp
        }

    private fun sectionTitle(card: LinearLayout, text: String) {
        card.addView(TextView(requireContext()).apply {
            this.text = text
            textSize = 12f
            setTextColor(cc(R.color.vibe_accent))
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(16), dp(14), dp(16), dp(4)) }
            layoutParams = lp
        })
    }

    private fun card(): Pair<MaterialCardView, LinearLayout> {
        val card = MaterialCardView(requireContext()).apply {
            radius = dp(18).toFloat()
            setCardBackgroundColor(cc(R.color.vibe_surface))
            strokeColor = cc(R.color.vibe_stroke)
            strokeWidth = dp(1)
            cardElevation = 0f
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
            layoutParams = lp
        }
        val inner = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        card.addView(inner)
        return card to inner
    }

    private fun dp(v: Int): Int =
        (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun navRow(
        parent: LinearLayout,
        title: String,
        value: String? = null,
        sub: String? = null,
        icon: Int? = null,
        onClick: () -> Unit
    ) {
        val row = LayoutInflater.from(requireContext())
            .inflate(R.layout.item_setting_row, parent, false)
        row.findViewById<TextView>(R.id.rowTitle).text = title
        val subView = row.findViewById<TextView>(R.id.rowSub)
        if (sub.isNullOrBlank()) subView.visibility = View.GONE
        else { subView.visibility = View.VISIBLE; subView.text = sub }
        val valueView = row.findViewById<TextView>(R.id.rowValue)
        if (value == null) {
            valueView.visibility = View.GONE
            row.findViewById<ImageView>(R.id.rowChevron).visibility = View.GONE
        } else {
            valueView.visibility = View.VISIBLE
            valueView.text = value
        }
        icon?.let {
            row.findViewById<ImageView>(R.id.rowIcon).visibility = View.VISIBLE
            row.findViewById<ImageView>(R.id.rowIcon).setImageResource(it)
        }
        row.setOnClickListener { onClick() }
        parent.addView(row)
    }

    private fun switchRow(
        parent: LinearLayout,
        title: String,
        checked: Boolean,
        sub: String? = null,
        icon: Int? = null,
        onChange: (Boolean) -> Unit
    ) {
        val row = LayoutInflater.from(requireContext())
            .inflate(R.layout.item_setting_switch, parent, false)
        row.findViewById<TextView>(R.id.rowTitle).text = title
        val subView = row.findViewById<TextView>(R.id.rowSub)
        if (sub.isNullOrBlank()) subView.visibility = View.GONE
        else { subView.visibility = View.VISIBLE; subView.text = sub }
        icon?.let {
            row.findViewById<ImageView>(R.id.rowIcon).visibility = View.VISIBLE
            row.findViewById<ImageView>(R.id.rowIcon).setImageResource(it)
        }
        val sw = row.findViewById<MaterialSwitch>(R.id.rowSwitch)
        sw.isChecked = checked
        sw.setOnCheckedChangeListener { _, isChecked -> onChange(isChecked) }
        parent.addView(row)
    }

    // ---------------- sections ----------------

    private fun build() {
        val container = b.sections
        container.removeAllViews()
        container.addView(header("تنظیمات"))

        appearanceSection(container)
        readerSection(container)
        translationSection(container)
        sourceSection(container)
        adultSection(container)
        antiFilterSection(container)
        lockSection(container)
        storageSection(container)
        aboutSection(container)
    }

    private fun appearanceSection(container: LinearLayout) {
        val (card, inner) = card()
        sectionTitle(inner, "ظاهر")
        val themeName = if (Prefs.theme == "ios") "روشن (iOS)" else "تیره شیشه‌ای"
        navRow(inner, "تم برنامه", themeName, icon = R.drawable.ic_image) {
            val opts = arrayOf("تیره شیشه‌ای", "روشن (iOS)")
            val cur = if (Prefs.theme == "ios") 1 else 0
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("تم")
                .setSingleChoiceItems(opts, cur) { d, which ->
                    Prefs.theme = if (which == 1) "ios" else "glass"
                    d.dismiss()
                    requireActivity().recreate()
                }
                .setNegativeButton("لغو", null)
                .show()
        }
        navRow(inner, "آیکون و برند", "VibeComics", icon = R.drawable.ic_info) {
            toast("آیکون تطبیقی VibeComics فعال است")
        }
        container.addView(card)
    }

    private fun readerSection(container: LinearLayout) {
        val (card, inner) = card()
        sectionTitle(inner, "خواننده")
        val modes = arrayOf("تک‌صفحه", "دو صفحه", "وب‌تون")
        navRow(inner, "حالت پیش‌فرض صفحه", modes[Prefs.readerMode.coerceIn(0, 2)], icon = R.drawable.ic_single) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("حالت نمایش")
                .setSingleChoiceItems(modes, Prefs.readerMode.coerceIn(0, 2)) { d, which ->
                    Prefs.readerMode = which
                    d.dismiss()
                    build()
                }
                .setNegativeButton("لغو", null)
                .show()
        }
        switchRow(inner, "جهت راست‌به‌چپ (مانگا)", Prefs.readingRtl, icon = R.drawable.ic_globe) {
            Prefs.readingRtl = it
        }
        switchRow(inner, "روشن ماندن صفحه هنگام مطالعه", Prefs.keepScreenOn, icon = R.drawable.ic_image) {
            Prefs.keepScreenOn = it
        }
        switchRow(inner, "انیمیشن تعویض صفحه", Prefs.pageAnimation) { Prefs.pageAnimation = it }

        val enh = arrayOf("خاموش", "ملایم", "متوسط", "قوی")
        navRow(inner, "ترمیم کیفیت تصویر", enh[Prefs.enhancement.coerceIn(0, 3)], icon = R.drawable.ic_enhance) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("ترمیم کیفیت تصویر")
                .setSingleChoiceItems(enh, Prefs.enhancement.coerceIn(0, 3)) { d, which ->
                    Prefs.enhancement = which
                    d.dismiss()
                    build()
                }
                .setNegativeButton("لغو", null)
                .show()
        }
        container.addView(card)
    }

    private fun translationSection(container: LinearLayout) {
        val (card, inner) = card()
        sectionTitle(inner, "ترجمه")
        switchRow(inner, "ترجمه روی حباب متن", Prefs.translateEnabled,
            "متن صفحه خودکار تشخیص و ترجمه می‌شود", R.drawable.ic_translate) {
            Prefs.translateEnabled = it
        }
        navRow(inner, "زبان مقصد", Translate.langLabel(Prefs.translateTarget), icon = R.drawable.ic_layers) {
            val labels = Translate.languages.map { it.second }.toTypedArray()
            val idx = Translate.languages.indexOfFirst { it.first == Prefs.translateTarget }.coerceAtLeast(0)
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("زبان مقصد ترجمه")
                .setSingleChoiceItems(labels, idx) { d, which ->
                    Prefs.translateTarget = Translate.languages[which].first
                    d.dismiss()
                    build()
                }
                .setNegativeButton("لغو", null)
                .show()
        }
        val routeIds = Prefs.translateRoutes.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        navRow(inner, "مسیرهای جایگزین ترجمه", "${routeIds.size} مسیر فعال",
            "اگر یک مسیر جواب ندهد، مسیر بعدی امتحان می‌شود", R.drawable.ic_shield) {
            val all = Translate.all
            val checked = BooleanArray(all.size) { i -> all[i].id in routeIds }
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("مسیرهای ترجمه")
                .setMultiChoiceItems(all.map { it.name }.toTypedArray(), checked) { _, which, isChecked ->
                    checked[which] = isChecked
                }
                .setPositiveButton("ذخیره") { _, _ ->
                    val sel = all.filterIndexed { i, _ -> checked[i] }.map { it.id }
                    Prefs.translateRoutes = sel.joinToString(",").ifEmpty { "gtx" }
                    build()
                }
                .setNegativeButton("لغو", null)
                .show()
        }
        val ocrOpts = arrayOf("خودکار (لاتین + ژاپنی)", "فقط لاتین", "فقط ژاپنی")
        val ocrIdx = when (Prefs.ocrMode) { "latin" -> 1; "japanese" -> 2; else -> 0 }
        navRow(inner, "موتور تشخیص متن (OCR)", ocrOpts[ocrIdx], icon = R.drawable.ic_eye) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("موتور OCR")
                .setSingleChoiceItems(ocrOpts, ocrIdx) { d, which ->
                    Prefs.ocrMode = when (which) { 1 -> "latin"; 2 -> "japanese"; else -> "auto" }
                    Ocr.mode = Prefs.ocrMode
                    d.dismiss()
                    build()
                }
                .setNegativeButton("لغو", null)
                .show()
        }
        container.addView(card)
    }

    private fun sourceSection(container: LinearLayout) {
        val (card, inner) = card()
        sectionTitle(inner, "منابع آنلاین")
        switchRow(inner, "MangaDex", Prefs.sourceMangaDex, "API رسمی، پایدارترین منبع", R.drawable.ic_globe) {
            Prefs.sourceMangaDex = it
        }
        switchRow(inner, "Comick", Prefs.sourceComick, null, R.drawable.ic_globe) {
            Prefs.sourceComick = it
        }
        switchRow(inner, "Asura Scans", Prefs.sourceAsura, "با مسیرهای جایگزین خودکار", R.drawable.ic_shield) {
            Prefs.sourceAsura = it
        }
        if (Prefs.adultEnabled) {
            switchRow(inner, "NHentai (۱۸+)", Prefs.sourceNhentai, null, R.drawable.ic_eye) {
                Prefs.sourceNhentai = it
            }
        }
        container.addView(card)
    }

    private fun adultSection(container: LinearLayout) {
        val (card, inner) = card()
        sectionTitle(inner, "بخش ۱۸+")
        switchRow(inner, "فعال‌سازی محتوای بزرگسال",
            Prefs.adultEnabled,
            "با تأیید سن فعال می‌شود؛ MangaDex 18+ و NHentai",
            R.drawable.ic_lock) { wantOn ->
            if (wantOn) {
                if (Prefs.ageConfirmed) {
                    Prefs.adultEnabled = true
                    build()
                } else {
                    MaterialAlertDialogBuilder(requireContext())
                        .setTitle("تأیید سن")
                        .setMessage("این بخش شامل محتوای بزرگسال است. تأیید می‌کنم که ۱۸ سال یا بیشتر دارم.")
                        .setPositiveButton("تأیید می‌کنم") { _, _ ->
                            Prefs.ageConfirmed = true
                            Prefs.adultEnabled = true
                            build()
                            toast("بخش ۱۸+ فعال شد")
                        }
                        .setNegativeButton("انصراف", null)
                        .setOnCancelListener { build() }
                        .show()
                }
            } else {
                Prefs.adultEnabled = false
                Prefs.adultAll = false
                Prefs.sourceNhentai = false
                build()
            }
        }
        switchRow(inner, "حالت «همه ۱۸+»", Prefs.adultAll,
            "نمایش محتوای صریح در همه منابع فعال",
            R.drawable.ic_filter) { want ->
            if (want && !Prefs.adultEnabled) {
                toast("اول بخش ۱۸+ را فعال کن")
                build()
            } else {
                Prefs.adultAll = want
            }
        }
        container.addView(card)
    }

    private fun antiFilterSection(container: LinearLayout) {
        val (card, inner) = card()
        sectionTitle(inner, "ضد فیلتر و شبکه")
        switchRow(inner, "مسیرهای جایگزین خودکار",
            Prefs.antiFilter,
            "بدون VPN به منابع و مترجم‌های مسدود دسترسی می‌دهد",
            R.drawable.ic_shield) {
            Prefs.antiFilter = it
        }
        switchRow(inner, "استفاده از پروکسی", Prefs.useProxy,
            "پروکسی HTTP سفارشی برای همه درخواست‌ها", R.drawable.ic_proxy) { want ->
            if (want && (Prefs.proxyHost.isBlank() || Prefs.proxyPort <= 0)) {
                build()
                showProxyDialog()
            } else {
                Prefs.useProxy = want
                Net.invalidate()
                build()
            }
        }
        val proxyValue = if (Prefs.proxyHost.isNotBlank() && Prefs.proxyPort > 0)
            "${Prefs.proxyHost}:${Prefs.proxyPort}" else "تنظیم نشده"
        navRow(inner, "آدرس پروکسی", proxyValue, icon = R.drawable.ic_proxy) {
            showProxyDialog()
        }
        container.addView(card)
    }

    private fun showProxyDialog() {
        val layout = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(20)
            setPadding(pad, dp(8), pad, 0)
        }
        val hostInput = EditText(requireContext()).apply {
            hint = "آدرس (مثلاً 10.0.2.2)"
            setText(Prefs.proxyHost)
            setTextColor(cc(R.color.vibe_text))
            setHintTextColor(cc(R.color.vibe_text_3))
        }
        val portInput = EditText(requireContext()).apply {
            hint = "پورت (مثلاً 8080)"
            setText(if (Prefs.proxyPort > 0) Prefs.proxyPort.toString() else "")
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setTextColor(cc(R.color.vibe_text))
            setHintTextColor(cc(R.color.vibe_text_3))
        }
        layout.addView(hostInput)
        layout.addView(portInput)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("پروکسی")
            .setView(layout)
            .setPositiveButton("ذخیره") { _, _ ->
                Prefs.proxyHost = hostInput.text.toString().trim()
                Prefs.proxyPort = portInput.text.toString().toIntOrNull() ?: 0
                Prefs.useProxy = Prefs.proxyHost.isNotBlank() && Prefs.proxyPort > 0
                Net.invalidate()
                build()
                toast("پروکسی ذخیره شد")
            }
            .setNegativeButton("لغو", null)
            .show()
    }

    private fun lockSection(container: LinearLayout) {
        val (card, inner) = card()
        sectionTitle(inner, "قفل برنامه")
        switchRow(inner, "قفل با رمز عبور", Prefs.lockEnabled,
            "برای باز شدن اپ رمز وارد می‌شود", R.drawable.ic_lock) { want ->
            if (want) {
                if (Prefs.pinHash.isNotEmpty()) {
                    Prefs.lockEnabled = true
                    toast("قفل فعال شد")
                } else {
                    startActivity(Intent(requireContext(), LockActivity::class.java).putExtra("create", true))
                }
            } else {
                Prefs.lockEnabled = false
                toast("قفل غیرفعال شد")
            }
        }
        val timeoutLabels = arrayOf("همیشه", "۳۰ ثانیه", "۱ دقیقه", "۵ دقیقه")
        val timeoutValues = intArrayOf(0, 30, 60, 300)
        val tIdx = timeoutValues.indexOf(Prefs.lockTimeoutSec).let { if (it >= 0) it else 1 }
        navRow(inner, "قفل مجدد پس از", timeoutLabels[tIdx], icon = R.drawable.ic_clock) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("قفل مجدد")
                .setSingleChoiceItems(timeoutLabels, tIdx) { d, which ->
                    Prefs.lockTimeoutSec = timeoutValues[which]
                    d.dismiss()
                    build()
                }
                .setNegativeButton("لغو", null)
                .show()
        }
        if (Prefs.pinHash.isNotEmpty()) {
            navRow(inner, "تغییر رمز عبور", icon = R.drawable.ic_shield) {
                startActivity(
                    Intent(requireContext(), LockActivity::class.java).putExtra("create", true)
                )
            }
        }
        container.addView(card)
    }

    private fun storageSection(container: LinearLayout) {
        val (card, inner) = card()
        sectionTitle(inner, "ذخیره‌سازی و داده")
        val cacheMb = ImagePipeline.diskSize() / (1024 * 1024)
        navRow(inner, "کش تصاویر", "$cacheMb مگابایت",
            "صفحات آنلاین و جلد کمیک‌ها", R.drawable.ic_storage) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("کش پاک شود؟")
                .setMessage("همه تصاویر کش‌شده دانلود می‌شوند.")
                .setPositiveButton("پاک کن") { _, _ ->
                    ImagePipeline.clearAllCaches()
                    build()
                    toast("کش پاک شد")
                }
                .setNegativeButton("لغو", null)
                .show()
        }
        navRow(inner, "کش ترجمه", "${db.translationCacheSize()} مورد", icon = R.drawable.ic_layers) {
            db.clearTranslationCache()
            build()
            toast("کش ترجمه پاک شد")
        }
        navRow(inner, "ریست آمار مطالعه", icon = R.drawable.ic_trash) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("آمار ریست شود؟")
                .setMessage("همه آمار صفحات و زمان مطالعه حذف می‌شود.")
                .setPositiveButton("ریست") { _, _ ->
                    db.resetStats()
                    toast("آمار ریست شد")
                }
                .setNegativeButton("لغو", null)
                .show()
        }
        container.addView(card)
    }

    private fun aboutSection(container: LinearLayout) {
        val (card, inner) = card()
        sectionTitle(inner, "درباره")
        val version = try {
            requireContext().packageManager.getPackageInfo(requireContext().packageName, 0).versionName
        } catch (_: Throwable) { "2.0.0" }
        navRow(inner, "نسخه", "VibeComics $version", icon = R.drawable.ic_info) {
            toast("ساخته‌شده با ❤️ برای عاشقان کمیک و مانگا")
        }
        navRow(inner, "منابع", "MangaDex • Comick • Asura • NHentai", icon = R.drawable.ic_globe) {
            toast("از منابع عمومی و APIهای رسمی استفاده می‌شود")
        }
        container.addView(card)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
