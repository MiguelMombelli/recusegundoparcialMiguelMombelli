package ar.edu.anden

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PanelState(
    val rows: List<Robot> = emptyList(),      // ronda completa
    val selectedId: String? = null,
    val lowOnly: Boolean = false,
    val reviewed: Set<String> = emptySet(),   // ids revisados (persisten en SQLite)
    val busy: Boolean = false,
    val status: String = ""
) {
    /** Filas que muestra la lista: el filtro solo afecta esto. */
    val visibleRows: List<Robot> get() = if (lowOnly) rows.filter { it.battery < LOW_BATTERY } else rows
    /** La ficha se deriva de la ronda completa, así refleja los datos actuales del id. */
    val detail: Robot? get() = rows.firstOrNull { it.id == selectedId }

    companion object { const val LOW_BATTERY = 30 }
}

class PanelModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    private val repo = FleetRepository(app)
    private val current = MutableStateFlow(PanelState(lowOnly = saved[KEY_LOW_ONLY] ?: false))
    val state = current.asStateFlow()

    init { load(false) }

    fun inspect(robot: Robot) = current.update { it.copy(selectedId = robot.id) }

    fun setLowOnly(value: Boolean) {
        saved[KEY_LOW_ONLY] = value
        current.update { it.copy(lowOnly = value) }
    }

    fun load(remote: Boolean) {
        if (current.value.busy) return
        current.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                val (rows, reviewed) = withContext(Dispatchers.IO) {
                    (if (remote) repo.refresh() else repo.local()) to repo.reviewed()
                }
                current.update { s ->
                    s.copy(
                        rows = rows,
                        reviewed = reviewed,
                        // Si la unidad seleccionada ya no está en la ronda, se cierra la ficha.
                        selectedId = s.selectedId?.takeIf { id -> rows.any { it.id == id } },
                        status = if (remote) "Actualización recibida" else "Copia local"
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (invalid: InvalidRoundException) {
                current.update { it.copy(status = "Ronda rechazada: ${invalid.message}. Se conserva la copia anterior.") }
            } catch (error: Exception) {
                current.update { it.copy(status = "Lectura fallida. Podés reintentar.") }
            } finally {
                current.update { it.copy(busy = false) }
            }
        }
    }
    fun markReviewed(id: String) {
        viewModelScope.launch {
            try {
                val reviewed = withContext(Dispatchers.IO) {
                    repo.markReviewed(id)
                    repo.reviewed()
                }
                current.update { it.copy(reviewed = reviewed) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                current.update { it.copy(status = "No se pudo marcar $id como revisada.") }
            }
        }
    }

    override fun onCleared() { repo.close() }

    private companion object { const val KEY_LOW_ONLY = "lowOnly" }
}
