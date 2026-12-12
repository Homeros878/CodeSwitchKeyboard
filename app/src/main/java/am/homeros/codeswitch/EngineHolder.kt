package am.homeros.codeswitch

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import am.homeros.codeswitch.engine.CodeSwitchEngine
import am.homeros.codeswitch.engine.UserModel
import java.io.File
import java.util.concurrent.Executors

/** Loads the dictionaries once per process (in the background) and saves what the keyboard learns. */
object EngineHolder {
    const val PREFS = "settings"
    const val K_AUTOCORRECT = "autocorrect"
    const val K_AUTOTRANSLIT = "autotranslit"
    const val K_LEARN = "learn"
    const val K_HAPTIC = "haptic"
    const val K_LAYOUT = "layout"
    const val K_THEME = "theme"
    const val K_NUMROW = "numrow"
    const val K_RU = "ru_enabled"
    const val K_SWIPE = "swipe"

    @Volatile var engine: CodeSwitchEngine? = null
        private set
    private var loading = false
    private val waiters = ArrayList<(CodeSwitchEngine) -> Unit>()
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    fun prefs(ctx: Context): SharedPreferences = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun userFile(ctx: Context) = File(ctx.applicationContext.filesDir, "user_model.tsv")

    /** Calls [onReady] on the main thread once the engine is loaded. */
    fun get(ctx: Context, onReady: (CodeSwitchEngine) -> Unit) {
        engine?.let { onReady(it); return }
        waiters.add(onReady)
        if (loading) return
        loading = true
        val app = ctx.applicationContext
        io.execute {
            val user = UserModel()
            try { user.load(userFile(app)) } catch (_: Exception) { }
            val e = app.assets.open("dict_en.txt").bufferedReader().use { en ->
                app.assets.open("dict_hy.txt").bufferedReader().use { hy ->
                    app.assets.open("seed_bigrams.txt").bufferedReader().use { seed ->
                        app.assets.open("dict_ru.txt").bufferedReader().use { ru ->
                            CodeSwitchEngine(en.lineSequence(), hy.lineSequence(), seed.lineSequence(), user, ruLines = ru.lineSequence())
                        }
                    }
                }
            }
            main.post {
                engine = e
                applySettings(app)
                loading = false
                val list = waiters.toList(); waiters.clear()
                list.forEach { it(e) }
            }
        }
    }

    fun applySettings(ctx: Context) {
        val e = engine ?: return
        val p = prefs(ctx)
        e.settings.autoCorrect = p.getBoolean(K_AUTOCORRECT, true)
        e.settings.autoTranslit = p.getBoolean(K_AUTOTRANSLIT, false)
        e.settings.learn = p.getBoolean(K_LEARN, true)
    }

    /** Must be called on the main thread (the model is only touched there). */
    fun save(ctx: Context) {
        val e = engine ?: return
        if (!e.user.dirty) return
        val text = e.user.serialize()
        val f = userFile(ctx)
        io.execute { try { UserModel.write(f, text) } catch (_: Exception) { } }
    }

    fun clearLearned(ctx: Context) {
        engine?.user?.clear()
        val f = userFile(ctx)
        io.execute { f.delete() }
    }

    fun learnedCount(): Int = engine?.user?.words?.size ?: 0
}
