package app.calm.nashub.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File

/** NAS list, app tiles and settings, kept in one JSON file. Passwords are not in here (see [Secrets]). */
class Store(context: Context) {
    private val file = File(context.filesDir, "state.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Mutex()

    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppState> = _state.asStateFlow()
    val value: AppState get() = _state.value

    private fun load(): AppState = runCatching {
        if (file.exists()) AppState.fromJson(JSONObject(file.readText())) else AppState()
    }.getOrElse { AppState() }

    fun update(change: (AppState) -> AppState) {
        _state.update(change)
        save()
    }

    fun updateApp(id: String, change: (AppEntry) -> AppEntry) = update { s ->
        s.copy(apps = s.apps.map { if (it.id == id) change(it) else it })
    }

    fun replaceAll(newState: AppState) {
        _state.value = newState
        save()
    }

    private fun save() {
        val snapshot = _state.value
        scope.launch {
            writeLock.withLock {
                val tmp = File(file.parentFile, "state.json.tmp")
                tmp.writeText(snapshot.toJson().toString(2))
                if (!tmp.renameTo(file)) {
                    file.delete()
                    tmp.renameTo(file)
                }
            }
        }
    }
}
