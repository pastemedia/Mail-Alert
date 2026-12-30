package app.mailalert

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Holds UI, vault, and WorkManager sync state across configuration changes (such as screen rotation)
 * so screens, filters, and unlock status are preserved and the database is observed reactively.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MailViewModel(application: Application) : AndroidViewModel(application) {
    var tab by mutableIntStateOf(0)
    var selectedBank by mutableStateOf("")
    var inboxView by mutableStateOf("All")
    var groupByBank by mutableStateOf(false)
    var searchQuery by mutableStateOf("")
    var reportPeriod by mutableStateOf("Month")
    var reportAccount by mutableStateOf("All")
    var message by mutableStateOf("")
    var unlocked by mutableStateOf(false)
    var pendingExportIsExcel by mutableStateOf(false)

    private data class VaultKey(val connected: Boolean, val locked: Boolean, val generation: Long)

    private val vaultState = MutableStateFlow(VaultKey(connected = false, locked = false, generation = 0L))

    fun updateVaultState(connected: Boolean, locked: Boolean, generation: Long) {
        vaultState.value = VaultKey(connected, locked, generation)
    }

    val syncing: StateFlow<Boolean> = runCatching {
        WorkManager.getInstance(application)
            .getWorkInfosForUniqueWorkFlow("mail")
            .map { infos ->
                infos.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }
            }
            .catch { emit(false) }
    }.getOrElse { flowOf(false) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val entries: StateFlow<List<Entry>> = vaultState
        .flatMapLatest { state ->
            if (!state.connected || state.locked) {
                flowOf(emptyList())
            } else {
                flow {
                    val dao = synchronized(Store) {
                        val app = getApplication<Application>()
                        if (app.config.contains("email") && app.config.getLong("start", 0) == state.generation) {
                            Store.records(app)
                        } else {
                            null
                        }
                    }
                    if (dao != null) emitAll(dao.historyFlow()) else emit(emptyList())
                }
                    .flowOn(Dispatchers.IO)
                    .catch {
                        message = "Cannot unlock local history. Erase local data in Settings if the device key was reset."
                        emit(emptyList())
                    }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val reminders: StateFlow<List<Reminder>> = vaultState
        .flatMapLatest { state ->
            if (!state.connected || state.locked) {
                flowOf(emptyList())
            } else {
                flow {
                    val dao = synchronized(Store) {
                        val app = getApplication<Application>()
                        if (app.config.contains("email") && app.config.getLong("start", 0) == state.generation) {
                            Store.records(app)
                        } else {
                            null
                        }
                    }
                    if (dao != null) emitAll(dao.remindersFlow()) else emit(emptyList())
                }
                    .flowOn(Dispatchers.IO)
                    .catch { emit(emptyList()) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}
