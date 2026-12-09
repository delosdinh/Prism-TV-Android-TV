package com.prismtv.tv

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import android.util.Log
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.prismtv.design.glass.GlassPlatform
import com.prismtv.tv.settings.StepsKind
import com.prismtv.tv.ui.Env
import com.prismtv.tv.ui.LocalEnv
import com.prismtv.tv.ui.PrismRoot
import com.prismtv.tv.update.InstallEvent
import com.prismtv.tv.update.UpdateInfo
import com.prismtv.tv.update.Updater
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Prism TV's one activity. Every key goes to [AppGraph.onKey] (no Android focus system: each screen's model keeps
 * its own focus, as the Kodi skin's windows do). Intents can open Settings on a page (the launcher's Control
 * Centre will) or the design samples; debug builds also take settings and keys (CI's pictures).
 */
class MainActivity : ComponentActivity() {
    private lateinit var graph: AppGraph
    private var pendingUpdate: UpdateInfo? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as PrismTvApp
        graph = AppGraph(app.store, AndroidPlatform())
        handle(intent)
        setContent {
            val pictures = listOf(R.drawable.backdrop_dusk, R.drawable.backdrop_coast, R.drawable.backdrop_aurora)
                .map { ImageBitmap.imageResource(it) }
            val env = remember(pictures) {
                Env(
                    backdrops = pictures,
                    clock = ::clock,
                    still = if (GlassPlatform.liveBlur) null else Stills::blur,
                    version = BuildConfig.VERSION_NAME,
                )
            }
            CompositionLocalProvider(LocalEnv provides env) { PrismRoot(graph) }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    delay(30_000)
                    graph.tick()
                }
            }
        }
        lifecycleScope.launch {
            Updater.events.collect { e ->
                when (e) {
                    InstallEvent.Installing -> graph.show("Installing Prism TV…")
                    is InstallEvent.Failed -> graph.show(e.message)
                    is InstallEvent.NeedsConfirmation -> runCatching { startActivity(e.intent) }
                        .onFailure { graph.show("Android didn’t show its install question.") }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun clock(): String {
        val pattern = if (DateFormat.is24HourFormat(this)) "H:mm" else "h:mm"
        return SimpleDateFormat(pattern, Locale.getDefault()).format(Date())
    }

    /**
     * `prism.action`: `settings` (with `prism.tab`, the tab's name, and `prism.steps`, a slider page) or `samples`
     * (with `prism.page`). Debug builds: `prism.set.<id>` sets a setting, `prism.keys` presses keys (comma list).
     */
    private fun handle(intent: Intent?) {
        val extras = intent?.extras ?: return
        if (BuildConfig.DEBUG) {
            extras.keySet().filter { it.startsWith(SET) }.forEach { key ->
                val id = key.removePrefix(SET)
                val value = extras.getString(key) ?: return@forEach
                if (id == "settings_bg") graph.store.setSettingsBackground(value) else graph.store[id] = value
            }
            graph.looks.changed()
        }
        when (extras.getString("prism.action")) {
            "settings" -> graph.openSettings(
                extras.getString("prism.tab"),
                extras.getString("prism.steps")?.let { s -> StepsKind.entries.firstOrNull { it.name.equals(s, ignoreCase = true) } },
            )
            "samples" -> graph.openSamples(extras.getInt("prism.page", 0))
            "home" -> graph.goHome()
        }
        if (BuildConfig.DEBUG) {
            extras.getString("prism.keys")?.split(',')?.mapNotNull { k -> Nav.entries.firstOrNull { it.name.equals(k.trim(), ignoreCase = true) } }
                ?.forEach { graph.onKey(it) }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val nav = navOf(event.keyCode) ?: return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) {
            // Back and Menu once per press; the arrows repeat while held
            if (event.repeatCount > 0 && (nav == Nav.BACK || nav == Nav.MENU || nav == Nav.OK)) return true
            graph.onKey(nav)
        }
        return true
    }

    private fun navOf(code: Int): Nav? = when (code) {
        KeyEvent.KEYCODE_DPAD_UP -> Nav.UP
        KeyEvent.KEYCODE_DPAD_DOWN -> Nav.DOWN
        KeyEvent.KEYCODE_DPAD_LEFT -> Nav.LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> Nav.RIGHT
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> Nav.OK
        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BUTTON_B -> Nav.BACK
        KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SETTINGS, KeyEvent.KEYCODE_BUTTON_Y -> Nav.MENU
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> Nav.PLAY_PAUSE
        else -> null
    }

    /** What Prism TV asks of the box. */
    private inner class AndroidPlatform : Platform {
        override val play: Boolean = BuildConfig.PLAY

        override fun openAndroidSettings(): Boolean = start(Intent(Settings.ACTION_SETTINGS))

        /** The launcher's Control Centre: its MainActivity with `prism.action=cc` (the launcher already takes it). */
        override fun openControlCentre(): Boolean = LAUNCHERS.any { pkg ->
            packageManager.getLaunchIntentForPackage(pkg) != null &&
                start(Intent().setComponent(ComponentName(pkg, "com.prismtv.launcher.MainActivity")).putExtra("prism.action", "cc"))
        }

        override fun checkForUpdate(): Boolean {
            if (BuildConfig.PLAY) return false
            lifecycleScope.launch {
                Updater.check().fold(
                    onSuccess = { info ->
                        pendingUpdate = info
                        graph.updateFound(info?.let { UpdateOffer(it.versionName, it.notes) }, current = BuildConfig.VERSION_NAME)
                    },
                    onFailure = { graph.updateFound(null, failed = "Couldn’t reach GitHub. Check the box’s network and try again.") },
                )
            }
            return true
        }

        override fun installUpdate() {
            val info = pendingUpdate ?: return
            val ctx = this@MainActivity
            if (!Updater.canInstall(ctx)) {
                graph.show("Allow Prism TV to install apps, then choose Software update again.")
                start(Updater.permissionIntent(ctx))
                return
            }
            lifecycleScope.launch {
                runCatching {
                    val apk = Updater.download(ctx, info) {}
                    when (Updater.verify(ctx, apk)) {
                        Updater.Verdict.Ok -> Updater.install(ctx, apk)
                        Updater.Verdict.NotAnUpdate -> graph.show("This version is already installed.")
                        Updater.Verdict.DifferentSigner -> graph.show("This download isn’t signed like the installed Prism TV, so it wasn’t installed.")
                        Updater.Verdict.Unreadable -> graph.show("The download couldn’t be read. Try again.")
                    }
                }.onFailure {
                    Log.w("PrismUpdate", "Update failed", it)
                    graph.show("The update couldn’t be downloaded. Try again.")
                }
            }
        }

        override fun leave() {
            moveTaskToBack(true)
        }

        private fun start(i: Intent): Boolean = try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            false
        }
    }

    private companion object {
        const val SET = "prism.set."
        val LAUNCHERS = listOf("com.prismtv.launcher", "com.prismtv.launcher.play")
    }
}
