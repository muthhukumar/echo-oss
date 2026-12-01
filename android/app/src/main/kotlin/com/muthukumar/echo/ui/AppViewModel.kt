package com.muthukumar.echo.ui

import android.app.Application
import android.net.Uri
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.muthukumar.echo.data.lexicon.LanguageModel
import com.muthukumar.echo.data.settings.KeyboardSettings
import com.muthukumar.echo.data.settings.SettingsRepository
import com.muthukumar.echo.engine.UserHistory
import com.muthukumar.echo.ime.EchoImeService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class KeyboardStatus(val enabled: Boolean = false, val selected: Boolean = false)

@HiltViewModel
class AppViewModel @Inject constructor(
    private val app: Application,
    private val settingsRepo: SettingsRepository,
    private val lm: LanguageModel,
) : AndroidViewModel(app) {

    val settings: StateFlow<KeyboardSettings> =
        settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, KeyboardSettings())

    private val _status = MutableStateFlow(KeyboardStatus())
    val status: StateFlow<KeyboardStatus> = _status

    private val _words = MutableStateFlow<List<UserHistory.Row>>(emptyList())
    val words: StateFlow<List<UserHistory.Row>> = _words

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    init {
        viewModelScope.launch { lm.version.collect { refreshWords() } }
    }

    fun update(transform: (KeyboardSettings) -> KeyboardSettings) = viewModelScope.launch { settingsRepo.update(transform) }

    fun refreshKeyboardStatus() {
        val imm = app.getSystemService(InputMethodManager::class.java)
        val ours = imm.enabledInputMethodList.firstOrNull { it.packageName == app.packageName && it.serviceName == EchoImeService::class.java.name }
        val current = Settings.Secure.getString(app.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        _status.value = KeyboardStatus(enabled = ours != null, selected = ours != null && current == ours.id)
        refreshWords()
    }

    fun refreshWords() = viewModelScope.launch { _words.value = lm.personalWords() }
    fun addWord(word: String) = viewModelScope.launch { if (word.isNotBlank()) lm.addWord(word) }
    fun forget(word: String) = viewModelScope.launch { lm.forget(word) }
    fun clearLearned() = viewModelScope.launch { lm.clear(); _message.value = "Learned words and phrases cleared" }
    fun consumeMessage() { _message.value = null }

    fun export(uri: Uri) = viewModelScope.launch {
        val json = lm.exportJson()
        withContext(Dispatchers.IO) { app.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) } }
        _message.value = "Exported learned data"
    }

    fun import(uri: Uri) = viewModelScope.launch {
        _message.value = try {
            val text = withContext(Dispatchers.IO) { app.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } } ?: ""
            "Imported ${lm.importJson(text)} entries"
        } catch (t: Throwable) {
            "That file isn't an Echo export"
        }
    }
}
