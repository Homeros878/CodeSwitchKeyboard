package am.homeros.codeswitch

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import am.homeros.codeswitch.ime.KbTheme

/** Setup screen: enable the keyboard, pick it, tweak settings, try it out. */
class MainActivity : Activity() {

    companion object {
        const val EXTRA_REQUEST_MIC = "request_mic"
        private const val REQ_MIC = 7
        private const val REQ_IMAGE = 8
    }

    private lateinit var micBtn: Button
    private lateinit var themeBox: LinearLayout

    private lateinit var status: TextView
    private lateinit var enableBtn: Button
    private lateinit var pickBtn: Button
    private lateinit var clearBtn: Button
    private val dp by lazy { resources.displayMetrics.density }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        EngineHolder.get(this) { refresh() }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20), px(28), px(20), px(28))
            setBackgroundColor(0xFF16171B.toInt())
        }
        col.addView(text("Code-Switch Keyboard", 26f, bold = true, color = 0xFFF2A33A.toInt()))
        col.addView(text("Հայերեն + English մեկ ստեղնաշարում", 15f, color = 0xFFB8BCC6.toInt()).apply { setPadding(0, px(4), 0, px(18)) })

        status = text("", 15f)
        col.addView(status)
        enableBtn = button("1. Միացնել ստեղնաշարը") { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        pickBtn = button("2. Ընտրել այն որպես ստեղնաշար") {
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        }
        col.addView(enableBtn); col.addView(pickBtn)

        col.addView(section("Կարգավորումներ"))
        val prefs = EngineHolder.prefs(this)
        fun toggle(title: String, key: String, def: Boolean) {
            col.addView(Switch(this).apply {
                this.text = title
                textSize = 15f
                setTextColor(0xFFE6E8EC.toInt())
                isChecked = prefs.getBoolean(key, def)
                setPadding(0, px(10), 0, px(10))
                setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean(key, v).apply(); EngineHolder.applySettings(this@MainActivity) }
            })
        }
        toggle("Autocorrect (ավտոմատ ուղղում)", EngineHolder.K_AUTOCORRECT, true)
        toggle("Լատինատառը դարձնել հայատառ ավտոմատ (barev → բարև)", EngineHolder.K_AUTOTRANSLIT, false)
        toggle("Սովորել իմ գրածից (միայն հեռախոսում)", EngineHolder.K_LEARN, true)
        toggle("Թրթռոց սեղմելիս", EngineHolder.K_HAPTIC, true)
        toggle("Swipe-ով գրել (մատը չկտրելով)", EngineHolder.K_SWIPE, true)
        toggle("Թվերի շարք վերևում", EngineHolder.K_NUMROW, false)
        toggle("Ռուսերեն դասավորություն (🌐 Հայ → EN → РУ)", EngineHolder.K_RU, true)

        col.addView(section("Թեմա"))
        themeBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(themeBox)
        buildThemes()
        col.addView(button("🖼️ Ընտրել նկար ֆոնի համար") {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
            try { startActivityForResult(i, REQ_IMAGE) } catch (_: Exception) { }
        })

        col.addView(section("Ձայնային ներածում"))
        micBtn = button("🎤 Թույլատրել միկրոֆոնը") { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC) }
        col.addView(micBtn)

        col.addView(section("Փորձիր այստեղ"))
        col.addView(EditText(this).apply {
            hint = "Վաղը meeting ունենք, barev ախպեր…"
            setHintTextColor(0xFF6E7380.toInt())
            setTextColor(0xFFF2F3F5.toInt())
            minLines = 3
            gravity = Gravity.TOP
            background = GradientDrawable().apply { setColor(0xFF2B2D34.toInt()); cornerRadius = 10 * dp }
            setPadding(px(12), px(12), px(12), px(12))
        })

        col.addView(section("Ինչպես օգտվել"))
        col.addView(
            text(
                """
                • 🌐 — հայերեն ↔ English դասավորություն։ Երկար սեղմել space-ը կամ 🌐-ն՝ ուրիշ ստեղնաշար ընտրելու համար։
                • Գրիր ցանկացած լեզվով, նույնիսկ նույն նախադասության մեջ։ Վերևի տողը ցույց է տալիս բառի լեզուն՝ ՀԱՅ / EN / Hy·lat։
                • Լատինատառ հայերեն (barev, vonc es) գրելիս վերևում կհայտնվի հայատառ տարբերակը՝ բարև, ոնց ես։ Լեզվի նշանի վրա սեղմելով կարող ես միացնել ավտոմատ փոխարինումը։
                • Autocorrect-ը երբեք չի «ուղղում» հայերեն բառը անգլերենի։ Եթե ուղղումը սխալ է, միանգամից սեղմիր ⌫՝ բառը կվերադառնա, և ստեղնաշարն այն կհիշի։
                • Երկար սեղմելով վերևի շարքի տառերը՝ թվեր։ ո → ու, ե → և, , → ՝, . → ։
                • Կրկնակի space՝ կետ։ Երկար սեղմել առաջարկը՝ սովորած բառը մոռանալու համար։
                • Մատը սահեցրու space-ի վրա՝ կուրսորը տեղափոխելու համար, ⌫-ից ձախ՝ ամբողջ բառը ջնջելու համար։
                • Swipe՝ մատը չկտրելով անցիր տառերի վրայով, բառը կգրվի ինքը։
                • 😊՝ էմոջիներ։ Վերևի ⋯ կոճակը՝ 📋 պատճենվածներ, 🎤 ձայն, 🎨 թեմա, 🔢 թվեր, ⚙️ կարգավորումներ։
                """.trimIndent(), 14f, color = 0xFFB8BCC6.toInt()
            )
        )

        clearBtn = button("Ջնջել սովորած բառերը") {
            AlertDialog.Builder(this)
                .setMessage("Ջնջե՞լ ստեղնաշարի սովորած բոլոր բառերն ու բառակապակցությունները")
                .setPositiveButton("Ջնջել") { _, _ -> EngineHolder.clearLearned(this); refresh() }
                .setNegativeButton("Չեղարկել", null)
                .show()
        }
        col.addView(section("Տվյալներ"))
        col.addView(clearBtn)

        val scroll = ScrollView(this).apply { setBackgroundColor(0xFF16171B.toInt()); addView(col) }
        // Edge-to-edge (Android 15+): keep content clear of the status bar, nav bar and keyboard.
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                v.setPadding(0, bars.top, 0, maxOf(bars.bottom, ime.bottom))
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
            }
            insets
        }
        setContentView(scroll)
        window.statusBarColor = 0xFF16171B.toInt()
        if (intent?.getBooleanExtra(EXTRA_REQUEST_MIC, false) == true && !micGranted())
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
    }

    private fun micGranted() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }

    private fun buildThemes() {
        themeBox.removeAllViews()
        val prefs = EngineHolder.prefs(this)
        val cur = prefs.getString(EngineHolder.K_THEME, "dark")
        for (t in KbTheme.ALL) {
            if (t.id == "image" && !KbTheme.backgroundFile(this).exists()) continue
            val b = button((if (t.id == cur) "● " else "○ ") + KbTheme.title(t.id)) {
                prefs.edit().putString(EngineHolder.K_THEME, t.id).apply()
                buildThemes()
            }
            b.background = GradientDrawable().apply {
                setColor(t.bg); cornerRadius = 12 * dp; setStroke((2 * dp).toInt(), t.accent)
            }
            b.setTextColor(t.text)
            themeBox.addView(b)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != REQ_IMAGE || resultCode != RESULT_OK || uri == null) return
        Thread {
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= 1080) sample *= 2
                val bmp = contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                } ?: return@Thread
                KbTheme.backgroundFile(this).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                runOnUiThread {
                    EngineHolder.prefs(this).edit().putString(EngineHolder.K_THEME, "image").apply()
                    buildThemes()
                }
            } catch (_: Exception) { }
        }.start()
    }

    override fun onResume() { super.onResume(); refresh() }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) refresh() }

    private fun refresh() {
        if (!::status.isInitialized) return
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        val enabled = imm.enabledInputMethodList.any { it.packageName == packageName }
        val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) ?: ""
        val selected = current.startsWith("$packageName/")
        status.text = when {
            selected -> "✅ Ստեղնաշարը միացված է և ընտրված"
            enabled -> "☑️ Միացված է։ Հիմա ընտրիր այն (քայլ 2)"
            else -> "⬜ Դեռ միացված չէ (քայլ 1)"
        }
        enableBtn.alpha = if (enabled) 0.5f else 1f
        pickBtn.alpha = if (selected) 0.5f else 1f
        if (::micBtn.isInitialized) {
            micBtn.text = if (micGranted()) "🎤 Միկրոֆոնը թույլատրված է ✓  (⋯ → 🎤)" else "🎤 Թույլատրել միկրոֆոնը"
            micBtn.alpha = if (micGranted()) 0.5f else 1f
        }
        val n = EngineHolder.learnedCount()
        clearBtn.text = if (n > 0) "Ջնջել սովորած բառերը ($n)" else "Ջնջել սովորած բառերը"
    }

    private fun px(v: Int) = (v * dp).toInt()

    private fun text(s: String, size: Float, bold: Boolean = false, color: Int = 0xFFF2F3F5.toInt()) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setLineSpacing(0f, 1.15f)
    }

    private fun section(s: String) = text(s, 13f, bold = true, color = 0xFFF2A33A.toInt()).apply {
        setPadding(0, px(24), 0, px(8))
        isAllCaps = true
    }

    private fun button(s: String, onClick: () -> Unit) = Button(this).apply {
        text = s
        isAllCaps = false
        textSize = 15f
        setTextColor(0xFFFFFFFF.toInt())
        background = GradientDrawable().apply { setColor(0xFF2B2D34.toInt()); cornerRadius = 12 * dp }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = px(10)
        }
        setPadding(px(16), px(14), px(16), px(14))
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        setOnClickListener { onClick() }
    }
}
