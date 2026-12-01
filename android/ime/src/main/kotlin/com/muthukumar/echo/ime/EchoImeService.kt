package com.muthukumar.echo.ime

import android.content.Intent
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import com.muthukumar.echo.capture.CaptureTracker
import com.muthukumar.echo.capture.PrivacyRules
import com.muthukumar.echo.data.capture.CaptureStore
import com.muthukumar.echo.data.clipboard.ClipboardHistory
import com.muthukumar.echo.data.lexicon.LanguageModel
import com.muthukumar.echo.data.settings.KeyboardSettings
import com.muthukumar.echo.data.settings.OneHanded
import com.muthukumar.echo.data.settings.SettingsRepository
import com.muthukumar.echo.engine.AutocorrectStrength
import com.muthukumar.echo.engine.FieldInfo
import com.muthukumar.echo.engine.FieldKind
import com.muthukumar.echo.engine.GestureDecoder
import com.muthukumar.echo.engine.ImeAction
import com.muthukumar.echo.engine.Key
import com.muthukumar.echo.engine.KeyType
import com.muthukumar.echo.engine.KeyboardLayout
import com.muthukumar.echo.engine.LayoutId
import com.muthukumar.echo.engine.Layouts
import com.muthukumar.echo.engine.OpenerMode
import com.muthukumar.echo.engine.Openers
import com.muthukumar.echo.engine.Predictor
import com.muthukumar.echo.ime.view.ButtonGridView
import com.muthukumar.echo.ime.view.ClipboardPanel
import com.muthukumar.echo.ime.view.EmojiData
import com.muthukumar.echo.ime.view.EmojiPanel
import com.muthukumar.echo.ime.view.EmojiSearchBar
import com.muthukumar.echo.ime.view.KeyboardView
import com.muthukumar.echo.ime.view.StripView
import com.muthukumar.echo.ime.view.show
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import javax.inject.Inject

/**
 * Echo's keyboard. Builds the views, keeps them in sync with settings and the focused field,
 * and connects them to [InputController] through an [Editor] on the current InputConnection.
 * No network calls happen here.
 */
@AndroidEntryPoint
class EchoImeService : InputMethodService(), KeyboardView.Listener, StripView.Listener, InputController.Host {

    @Inject lateinit var languageModel: LanguageModel
    @Inject lateinit var settingsRepo: SettingsRepository
    @Inject lateinit var clipboard: ClipboardHistory
    @Inject lateinit var captureStore: CaptureStore

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "echo-predict").apply { priority = Thread.NORM_PRIORITY + 1 } }
    private lateinit var feedback: Feedback
    private lateinit var controller: InputController
    private lateinit var editor: CachedEditor
    private var settings = KeyboardSettings()
    /** Until the stored settings arrive, nothing is captured (the user's denylist isn't known yet). */
    private var settingsLoaded = false
    private lateinit var capture: CaptureSession
    /** onFinishInput ran since the last start: the next start is a new field, not a restart. */
    private var inputFinished = true
    private var theme: KeyboardTheme? = null
    private val emojiData by lazy { EmojiData.load(this) }

    // views
    private var root: LinearLayout? = null
    private lateinit var stripHost: FrameLayout
    private lateinit var strip: StripView
    private lateinit var searchBar: EmojiSearchBar
    private lateinit var body: LinearLayout
    private lateinit var panelHost: FrameLayout
    private lateinit var keyboard: KeyboardView
    private var emojiPanel: EmojiPanel? = null
    private var clipboardPanel: ClipboardPanel? = null
    private var editPanel: ButtonGridView? = null
    private lateinit var sideBar: ButtonGridView

    private var layoutId = LayoutId.QWERTY
    private var emojiQuery: StringBuilder? = null
    private var selecting = false
    private val latency = LatencyStats()

    // ---- lifecycle ----

    override fun onCreate() {
        super.onCreate()
        feedback = Feedback(this)
        editor = CachedEditor({ currentInputConnection }, { currentInputEditorInfo?.inputType ?: 0 }, { code -> sendDownUpKeyEvents(code) })
        controller = InputController(editor, this)
        val timer = object : CaptureSession.Timer {
            override fun post(r: Runnable, delayMs: Long) { mainHandler.postDelayed(r, delayMs) }
            override fun cancel(r: Runnable) = mainHandler.removeCallbacks(r)
        }
        capture = CaptureSession({ currentInputConnection }, { editor.snapshot() }, timer, SystemClock::uptimeMillis) { c -> onCaptured(c) }
        // Never block the main thread on disk: start with defaults, settings arrive in a few ms.
        applySettings(settings)
        scope.launch {
            settingsRepo.settings.collect { s ->
                val first = !settingsLoaded
                settingsLoaded = true
                if (s != settings || first) { settings = s; applySettings(s) }
            }
        }
        clipboard.start()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        clipboard.stop()
        scope.cancel()
        worker.shutdownNow()
        super.onDestroy()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onCreateInputView(): View {
        val t = theme ?: KeyboardTheme.resolve(this, settings).also { theme = it }
        keyboard = KeyboardView(this, this)
        strip = StripView(this, this)
        searchBar = EmojiSearchBar(this, onEmoji = { e -> commitEmoji(e) }, onClose = { closeEmojiSearch(backToPanel = true) })
        stripHost = FrameLayout(this).apply {
            addView(strip)
            addView(searchBar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (t.dp(46f)).toInt()))
            searchBar.visibility = View.GONE
        }
        panelHost = FrameLayout(this).apply { clipChildren = false; clipToPadding = false; addView(keyboard) }
        sideBar = ButtonGridView(this) { id -> onSideBar(id) }.apply { columns = 1f; rows = 3f }
        body = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false
            addView(panelHost, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            addView(stripHost, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            setOnApplyWindowInsetsListener { v, insets ->
                // Keep the keys clear of the navigation bar (and the IME's own back/switch buttons in it).
                val nav = maxOf(
                    insets.getInsets(WindowInsets.Type.navigationBars()).bottom,
                    insets.getInsets(WindowInsets.Type.tappableElement()).bottom,
                )
                // Only grow, and only on change: padding resizes our window, which re-sends insets.
                if (nav > v.paddingBottom) v.setPadding(0, 0, 0, nav)
                insets
            }
        }
        root = r
        applyTheme()
        return r
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val field = FieldInfo(info.inputType, info.imeOptions, info.packageName.orEmpty())
        closeEmojiSearch(backToPanel = false)
        selecting = false
        layoutId = when (field.kind) { FieldKind.NUMBER, FieldKind.DATETIME -> LayoutId.NUMBER; FieldKind.PHONE -> LayoutId.PHONE; else -> LayoutId.QWERTY }
        setLayout(layoutId, field)
        keyboard.actionIcon = iconFor(field.action)
        keyboard.gestureEnabled = settings.swipeTyping && field.allowsGesture
        showPanel(keyboard)
        editor.reset(info.initialSelStart, info.initialSelEnd)
        controller.start(field, info.initialSelStart, info.initialSelEnd)
        // A start without onFinishInput in between is the same input coming back (a restart, or the
        // keyboard shown again): the draft may continue.
        capture.start(field.packageName, captureAllowed(field), restarting = restarting || !inputFinished)
        inputFinished = false
        updateCaptureIndicator()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        controller.finish()
        keyboard.cancelAll()
        super.onFinishInputView(finishingInput)
    }

    override fun onFinishInput() {
        capture.finish()
        inputFinished = true
        controller.finish()
        super.onFinishInput()
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        capture.onSelectionUpdate(newSelStart, newSelEnd) {
            controller.onSelectionUpdate(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        }
    }

    // ---- capture ----

    private fun captureAllowed(field: FieldInfo): Boolean = settingsLoaded &&
        PrivacyRules.mayCapture(field, settings.appPolicy(setOf(packageName)), settings.captureActive(System.currentTimeMillis()), settings.incognito)

    private fun updateCaptureIndicator() {
        if (root == null) return
        strip.captureOn = settings.captureActive(System.currentTimeMillis())
        strip.captureHere = capture.active
    }

    private fun onCaptured(c: CaptureTracker.Capture) {
        val log = controller.log
        controller.resetLog()
        captureStore.submit(CaptureStore.Raw(
            text = c.text,
            appId = c.appId,
            trigger = c.trigger.name.lowercase().replace('_', '-'),
            at = System.currentTimeMillis(),
            backspaces = log.backspaces,
            swipedWords = log.swipedWords,
            tappedWords = log.tappedWords,
            durationMs = if (log.firstKeyAt > 0) log.lastKeyAt - log.firstKeyAt else 0L,
            autocorrections = log.autocorrections.toList(),
        ))
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applySettings(settings)
    }

    // ---- settings and theme ----

    private fun applySettings(s: KeyboardSettings) {
        theme = KeyboardTheme.resolve(this, s)
        feedback.hapticStrength = s.hapticStrength
        feedback.soundVolume = s.soundVolume
        if (root != null) {
            applyTheme()
            setLayout(layoutId, controller.field)
            keyboard.gestureEnabled = s.swipeTyping && controller.field.allowsGesture
        }
        if (::capture.isInitialized && !inputFinished) capture.setAllowed(captureAllowed(controller.field))
        if (::capture.isInitialized) updateCaptureIndicator()
    }

    private fun applyTheme() {
        val t = theme ?: return
        val r = root ?: return
        r.setBackgroundColor(t.kbBg)
        keyboard.theme = t
        strip.theme = t
        searchBar.bind(t)
        sideBar.theme = t
        emojiPanel?.bind(t)
        clipboardPanel?.bind(t)
        editPanel?.theme = t
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        keyboard.rowHeightPx = t.dp(if (landscape) 40f else 54f) * settings.heightPercent / 100f
        keyboard.showTrail = settings.swipeTrail
        keyboard.showPreview = settings.keyPopup
        keyboard.spaceCursor = settings.spaceCursor
        applyOneHanded()
    }

    private fun applyOneHanded() {
        val mode = settings.oneHanded
        if (body.indexOfChild(sideBar) >= 0) body.removeView(sideBar)
        val lp = panelHost.layoutParams as LinearLayout.LayoutParams
        if (mode == OneHanded.OFF) {
            lp.weight = 1f
        } else {
            lp.weight = 0.84f
            sideBar.cells = listOf(
                ButtonGridView.Cell("expand", 0f, 0f, icon = "expand"),
                ButtonGridView.Cell("swap", 0f, 1f, icon = if (mode == OneHanded.RIGHT) "left" else "right"),
            )
            sideBar.rows = 2f
            val slp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.16f)
            if (mode == OneHanded.RIGHT) body.addView(sideBar, 0, slp) else body.addView(sideBar, slp)
        }
        panelHost.layoutParams = lp
    }

    private fun onSideBar(id: String) {
        scope.launch {
            settingsRepo.update {
                when (id) {
                    "expand" -> it.copy(oneHanded = OneHanded.OFF)
                    else -> it.copy(oneHanded = if (it.oneHanded == OneHanded.RIGHT) OneHanded.LEFT else OneHanded.RIGHT)
                }
            }
        }
    }

    private fun setLayout(id: LayoutId, field: FieldInfo) {
        layoutId = id
        keyboard.layout = when (id) {
            LayoutId.QWERTY -> Layouts.qwerty(field.kind, settings.numberRow)
            LayoutId.SYMBOLS -> Layouts.symbols(field.kind)
            LayoutId.SYMBOLS_MORE -> Layouts.symbolsMore(field.kind)
            LayoutId.NUMBER -> Layouts.number()
            LayoutId.PHONE -> Layouts.phone()
        }
    }

    private fun iconFor(a: ImeAction) = when (a) {
        ImeAction.SEND -> "send"; ImeAction.GO -> "go"; ImeAction.SEARCH -> "search"; ImeAction.NEXT -> "next"
        ImeAction.DONE -> "done"; ImeAction.PREVIOUS -> "previous"; ImeAction.ENTER -> "enter"
    }

    // ---- panels ----

    private fun showPanel(v: View) {
        if (v.parent == null) panelHost.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, keyboardHeight()))
        else (v.layoutParams as? FrameLayout.LayoutParams)?.let { if (v !== keyboard) { it.height = keyboardHeight(); v.layoutParams = it } }
        panelHost.show(v)
    }

    private fun keyboardHeight(): Int = (keyboard.rowHeightPx * 4 + (theme?.dp(4f) ?: 0f)).toInt()

    private fun openEmoji() {
        val t = theme ?: return
        val p = emojiPanel ?: EmojiPanel(this, emojiData, recents = { EmojiRecents.get(this) },
            onEmoji = { e -> commitEmoji(e) }, onBackspace = { controller.onBackspace() },
            onSearch = { openEmojiSearch() }, onClose = { showPanel(keyboard) }).also { emojiPanel = it; it.bind(t) }
        p.rebuild()
        showPanel(p)
    }

    private fun commitEmoji(e: String) {
        feedback.haptic()
        controller.onText(e)
        capture.onTyped()
        EmojiRecents.add(this, e)
    }

    private fun openEmojiSearch() {
        emojiQuery = StringBuilder()
        strip.visibility = View.GONE
        searchBar.visibility = View.VISIBLE
        searchBar.show("", emptyList())
        setLayout(LayoutId.QWERTY, controller.field)
        showPanel(keyboard)
    }

    private fun closeEmojiSearch(backToPanel: Boolean) {
        if (emojiQuery == null) return
        emojiQuery = null
        if (::searchBar.isInitialized) { searchBar.visibility = View.GONE; strip.visibility = View.VISIBLE }
        if (backToPanel) openEmoji()
    }

    private fun updateEmojiSearch() {
        val q = emojiQuery ?: return
        searchBar.show(q.toString(), emojiData.search(q.toString()).map { it.text })
    }

    private fun openClipboard() {
        val t = theme ?: return
        val p = clipboardPanel ?: ClipboardPanel(this,
            onPaste = { text -> controller.onText(text); capture.onTyped(); feedback.haptic() },
            onPin = { id, pin -> clipboard.setPinned(id, pin) },
            onDelete = { id -> clipboard.delete(id) },
            onClearAll = { clipboard.clearUnpinned() },
            onClose = { showPanel(keyboard) },
        ).also { panel ->
            clipboardPanel = panel
            panel.bind(t)
            scope.launch { clipboard.items.collect { panel.submit(it) } }
        }
        showPanel(p)
    }

    private fun openEditPanel() {
        val t = theme ?: return
        val p = editPanel ?: ButtonGridView(this) { id -> onEdit(id) }.also { g ->
            editPanel = g
            g.theme = t
            g.columns = 4f; g.rows = 4f
            g.cells = listOf(
                ButtonGridView.Cell("up", 1f, 0f, icon = "up", repeats = true),
                ButtonGridView.Cell("select", 3f, 0f, icon = "select", label = "Select"),
                ButtonGridView.Cell("left", 0f, 1f, icon = "left", repeats = true),
                ButtonGridView.Cell("selectall", 1f, 1f, icon = "selectall", label = "All"),
                ButtonGridView.Cell("right", 2f, 1f, icon = "right", repeats = true),
                ButtonGridView.Cell("copy", 3f, 1f, icon = "copy", label = "Copy"),
                ButtonGridView.Cell("home", 0f, 0f, icon = "home", label = "Start"),
                ButtonGridView.Cell("end", 2f, 0f, icon = "end", label = "End"),
                ButtonGridView.Cell("down", 1f, 2f, icon = "down", repeats = true),
                ButtonGridView.Cell("cut", 3f, 2f, icon = "cut", label = "Cut"),
                ButtonGridView.Cell("undo", 0f, 2f, icon = "undo", label = "Undo"),
                ButtonGridView.Cell("bksp", 2f, 2f, icon = "bksp", repeats = true),
                ButtonGridView.Cell("abc", 0f, 3f, w = 2f, label = "ABC"),
                ButtonGridView.Cell("paste", 2f, 3f, w = 2f, icon = "paste", label = "Paste", accent = true),
            )
        }
        p.active = if (selecting) setOf("select") else emptySet()
        showPanel(p)
    }

    private fun onEdit(id: String) {
        val ic = currentInputConnection ?: return
        feedback.haptic()
        if (controller.isComposing) ic.finishComposingText()
        fun key(code: Int, meta: Int = 0) {
            val now = SystemClock.uptimeMillis()
            ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta))
            ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, meta))
        }
        val shift = if (selecting) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
        when (id) {
            "left" -> key(KeyEvent.KEYCODE_DPAD_LEFT, shift)
            "right" -> key(KeyEvent.KEYCODE_DPAD_RIGHT, shift)
            "up" -> key(KeyEvent.KEYCODE_DPAD_UP, shift)
            "down" -> key(KeyEvent.KEYCODE_DPAD_DOWN, shift)
            "home" -> key(KeyEvent.KEYCODE_MOVE_HOME, shift)
            "end" -> key(KeyEvent.KEYCODE_MOVE_END, shift)
            "select" -> { selecting = !selecting; editPanel?.active = if (selecting) setOf("select") else emptySet() }
            "selectall" -> ic.performContextMenuAction(android.R.id.selectAll)
            "copy" -> ic.performContextMenuAction(android.R.id.copy)
            "cut" -> { capture.onDeleted(); ic.performContextMenuAction(android.R.id.cut) }
            "paste" -> { ic.performContextMenuAction(android.R.id.paste); capture.onTyped() }
            "undo" -> { capture.onDeleted(); key(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON); capture.onTyped() }
            "bksp" -> { capture.onDeleted(); controller.onBackspace() }
            "abc" -> { selecting = false; showPanel(keyboard) }
        }
    }

    private fun switchToVoice() {
        val imm = getSystemService(InputMethodManager::class.java)
        for (imi in imm.enabledInputMethodList) {
            for (st in imm.getEnabledInputMethodSubtypeList(imi, true)) {
                if (st.mode == "voice") { switchInputMethod(imi.id, st); return }
            }
        }
        Toast.makeText(this, "Turn on a voice keyboard (like Google voice typing) in system settings first.", Toast.LENGTH_LONG).show()
    }

    private fun openSettings() {
        val intent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_SCREEN, "settings")
        } ?: return
        startActivity(intent)
    }

    // ---- KeyboardView.Listener ----

    override fun onKeyDown(key: Key) = feedback.key(key)

    override fun onKey(key: Key) {
        val t0 = SystemClock.uptimeMillis()
        val search = emojiQuery
        if (search != null) { onKeyInSearch(key, search); return }
        when (key.type) {
            KeyType.CHAR -> { controller.onText(key.text); capture.onTyped() }
            KeyType.SPACE -> { controller.onSpace(); capture.onTyped() }
            KeyType.SHIFT -> controller.onShift()
            KeyType.ACTION -> {
                capture.onActionKey(controller.field.action)
                controller.onAction()
            }
            KeyType.SYMBOLS -> setLayout(LayoutId.SYMBOLS, controller.field)
            KeyType.SYMBOLS_MORE -> setLayout(LayoutId.SYMBOLS_MORE, controller.field)
            KeyType.ALPHA -> setLayout(LayoutId.QWERTY, controller.field)
            KeyType.EMOJI -> openEmoji()
            KeyType.BACKSPACE -> {}
        }
        val ms = SystemClock.uptimeMillis() - t0
        if (ms >= 8) Log.i("EchoLatency", "slow key ${key.type} ${key.text}: $ms ms")
        latency.add(ms)
    }

    private fun onKeyInSearch(key: Key, q: StringBuilder) {
        when (key.type) {
            KeyType.CHAR -> q.append(key.text)
            KeyType.SPACE -> q.append(' ')
            KeyType.ACTION -> { emojiData.search(q.toString()).firstOrNull()?.let { commitEmoji(it.text) }; return }
            else -> {}
        }
        updateEmojiSearch()
    }

    override fun onText(text: String) {
        emojiQuery?.let { it.append(text); updateEmojiSearch(); return }
        controller.onText(text)
        capture.onTyped()
    }

    override fun onBackspace() {
        emojiQuery?.let { if (it.isNotEmpty()) it.setLength(it.length - 1); updateEmojiSearch(); return }
        capture.onDeleted()
        controller.onBackspace()
    }

    override fun onBackspaceSelect(words: Int) = controller.onSelectWords(words)
    override fun onBackspaceSelectDone(words: Int) { capture.onDeleted(); controller.onSelectWordsDone(words) }

    override fun onCursorDrag(steps: Int) {
        feedback.haptic(0.5f)
        controller.onCursorDrag(steps)
    }

    override fun onLongPressSpace() {
        getSystemService(InputMethodManager::class.java).showInputMethodPicker()
    }

    override fun onGestureStart() {}

    override fun onGesture(points: List<GestureDecoder.Point>) {
        val l = keyboard.layout ?: return
        val geo = GestureDecoder.Geometry(l.keys.filter { it.isLetter }.associate { it.text[0] to keyboard.keyCenterPx(it) }, keyboard.keyWidthPx)
        controller.onGesture(points, geo)
        capture.onTyped()
        feedback.gestureLanded()
    }

    override fun onAlternateSpecial(text: String) {
        when (text) {
            "emoji" -> openEmoji()
            "capslock" -> controller.onCapsLock()
        }
    }

    // ---- StripView.Listener ----

    override fun onSuggestion(word: String) {
        feedback.haptic()
        controller.onSuggestion(word)
        capture.onTyped()
    }

    override fun onSuggestionLongPress(word: String) {
        controller.onForget(word)
        Toast.makeText(this, "Echo forgot \"$word\"", Toast.LENGTH_SHORT).show()
    }

    override fun onToolbar(item: StripView.Item) {
        feedback.haptic()
        when (item) {
            StripView.Item.TOOLBAR -> strip.toolbar = !strip.toolbar
            StripView.Item.CLIPBOARD -> openClipboard()
            StripView.Item.EMOJI -> openEmoji()
            StripView.Item.CAPTURE -> scope.launch {
                settingsRepo.update { it.copy(captureEnabled = !it.captureActive(System.currentTimeMillis()), capturePausedUntil = 0L) }
            }
            StripView.Item.ONE_HANDED -> scope.launch {
                settingsRepo.update { it.copy(oneHanded = if (it.oneHanded == OneHanded.OFF) OneHanded.RIGHT else OneHanded.OFF) }
            }
            StripView.Item.SETTINGS -> openSettings()
            StripView.Item.VOICE -> switchToVoice()
            StripView.Item.EDIT -> openEditPanel()
        }
    }

    // ---- InputController.Host ----

    override val predictor: Predictor? get() = languageModel.engine?.predictor
    override val gestures: GestureDecoder? get() = languageModel.engine?.gestures
    override val autocorrect: AutocorrectStrength get() = settings.autocorrect
    override val autoCapitalize: Boolean get() = settings.autoCapitalize
    override val doubleSpacePeriod: Boolean get() = settings.doubleSpacePeriod
    override val incognito: Boolean get() = settings.incognito
    override fun now(): Long = SystemClock.uptimeMillis()
    override fun background(job: () -> Unit) {
        // Late callbacks can arrive after onDestroy shut the worker down; drop them.
        if (worker.isShutdown) return
        try { worker.execute { try { job() } catch (t: Throwable) { Log.e(TAG, "prediction failed", t) } } }
        catch (_: java.util.concurrent.RejectedExecutionException) {}
    }
    override fun main(job: () -> Unit) { mainHandler.post { if (!worker.isShutdown) job() } }

    override val openers: Openers? get() = languageModel.engine?.openers
    override val openerMode: OpenerMode get() = settings.openers

    override fun showOpeners(slots: List<String>) {
        if (root == null) return
        strip.suggestions = slots
        strip.forgettable = emptySet()
        strip.toolbar = false
    }

    override fun showSuggestions(slots: List<String>, typing: Boolean, forgettable: Set<String>) {
        if (root == null) return
        strip.suggestions = slots
        strip.forgettable = forgettable
        val fieldEmpty = editor.textBefore(1).isNullOrEmpty()
        strip.toolbar = !typing && (slots.all { it.isEmpty() } || fieldEmpty)
    }

    override fun trace(what: String, ms: Long) { if (ms >= 8) Log.i("EchoLatency", "$what: $ms ms") }

    override fun shiftChanged(shifted: Boolean, locked: Boolean) {
        if (root == null) return
        keyboard.shifted = shifted
        keyboard.capsLock = locked
    }

    // ---- Editor on the current InputConnection ----

    /** Logs key handling time (key up → text committed) every 100 keys; see `adb logcat -s EchoLatency`. */
    private class LatencyStats {
        private val samples = LongArray(100)
        private var n = 0
        fun add(ms: Long) {
            samples[n++] = ms
            if (n == samples.size) {
                val sorted = samples.sorted()
                Log.i("EchoLatency", "key→commit over 100 keys: median ${sorted[50]} ms, p95 ${sorted[95]} ms, max ${sorted[99]} ms")
                n = 0
            }
        }
    }

    companion object {
        private const val TAG = "EchoIme"
        const val EXTRA_SCREEN = "echo.screen"

    }
}
