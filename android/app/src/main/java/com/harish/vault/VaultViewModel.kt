package com.harish.vault

import android.app.Application
import android.os.Environment
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Immutable
data class CategoryInfo(val name: String, val count: Int, val newest: Long, /** Its newest documents. */ val top: List<Doc>)

val CATEGORY_ORDER = listOf(
    "New", "Exams & Results", "Timetables", "Circulars & Notices", "Question Papers",
    "Notes & Study Material", "Assignments & Lab", "Syllabus", "Certificates",
    "Fees & Payments", "Forms & Applications", "Placements & Internships",
    "Events & Clubs", "Personal", "Other",
)

/** Which documents the app shows. */
enum class Show(val label: String) { ALL("All"), CLAUDE("Renamed by Claude"), RAW("Not renamed yet") }

class VaultViewModel(app: Application) : AndroidViewModel(app) {
    /** Every document, whatever [show] says. */
    var allDocs by mutableStateOf<List<Doc>>(emptyList()); private set
    var show by mutableStateOf(
        runCatching { Show.valueOf(Library.prefs(app).getString("show", Show.CLAUDE.name)!!) }.getOrDefault(Show.CLAUDE),
    ); private set
    var counts by mutableStateOf(mapOf<Show, Int>()); private set
    var hasPermission by mutableStateOf(Environment.isExternalStorageManager()); private set
    var root by mutableStateOf<File?>(Library.savedRoot(app)); private set
    /** No synced library on this phone: just a reader for the phone's own documents. */
    val readerMode get() = root == null
    var docs by mutableStateOf<List<Doc>>(emptyList()); private set
    var categories by mutableStateOf<List<CategoryInfo>>(emptyList()); private set
    var loading by mutableStateOf(false); private set
    var loaded by mutableStateOf(false); private set

    private var stamp = -1L

    fun onResume() {
        hasPermission = Environment.isExternalStorageManager()
        if (!hasPermission) return
        if (root?.isDirectory != true) {
            Library.detectRoot()?.let { chooseRoot(it); return }
        }
        refresh(force = false)
    }

    fun chooseRoot(f: File) {
        Library.saveRoot(getApplication(), f)
        root = f
        refresh(force = true)
    }

    fun refresh(force: Boolean = true) {
        val r = root
        if (loading) return
        val newStamp = if (r != null) Library.indexStamp(r) else Library.phoneStamp()
        if (!force && loaded && newStamp == stamp) return
        loading = true
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { if (r != null) Library.load(r) else Library.loadPhone() }
            if (r != root) { loading = false; refresh(); return@launch } // the folder was chosen meanwhile
            stamp = newStamp
            allDocs = list
            applyShow()
            loading = false
            loaded = true
        }
    }

    fun choose(s: Show) {
        if (s == show) return
        show = s
        Library.prefs(getApplication()).edit().putString("show", s.name).apply()
        applyShow()
    }

    private fun applyShow() {
        val list = when (if (readerMode) Show.ALL else show) {
            Show.ALL -> allDocs
            Show.CLAUDE -> allDocs.filter { it.claude }
            Show.RAW -> allDocs.filter { !it.claude }
        }
        counts = mapOf(
            Show.ALL to allDocs.size,
            Show.CLAUDE to allDocs.count { it.claude },
            Show.RAW to allDocs.count { !it.claude },
        )
        docs = list
        categories = buildCategories(list)
    }

    private fun buildCategories(list: List<Doc>): List<CategoryInfo> {
        val groups = list.groupBy { it.category }
        return groups.map { (k, v) -> CategoryInfo(k, v.size, v.maxOf { it.added }, v.take(3)) }
            .sortedWith(compareBy<CategoryInfo> {
                val i = CATEGORY_ORDER.indexOf(it.name); if (i < 0) 100 else i
            }.thenBy { it.name.lowercase() })
    }
}
