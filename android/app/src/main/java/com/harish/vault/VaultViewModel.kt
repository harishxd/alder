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

/** Subjects first (same names as laptop/vault/config.py), then everything else. */
val SUBJECTS = listOf("Mathematics", "Chemistry", "EC", "AI", "C Programming", "Kannada", "Design Thinking", "Other Subjects")

val CATEGORY_ORDER = listOf("New") + SUBJECTS + listOf(
    "Timetables", "Exams & Results", "Courses & Certificates", "Circulars & Notices", "Projects & Hackathons",
    "Events & Clubs", "Student Lists", "Admissions", "Fees & Payments", "Forms & Applications",
    "Placements & Internships", "Personal", "Other",
)

/** What a document inside a subject is, in the order the filters show them. */
val DOC_TYPES = listOf("Question Banks", "Notes", "Lab & Assignments", "Syllabus")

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

    /** Where a shortcut wants to go: "search", "scan", "favorites" or "doc:<key>". */
    var wanted by mutableStateOf<String?>(null)

    init { viewModelScope.launch(Dispatchers.IO) { if (hasPermission) runCatching { Bin.tidy() } } }

    private var stamp = -1L
    private var again = false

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
        if (loading) { again = again || force; return }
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
            if (again) { again = false; refresh() }
        }
    }

    fun choose(s: Show) {
        if (s == show) return
        show = s
        Library.prefs(getApplication()).edit().putString("show", s.name).apply()
        applyShow()
    }

    // ---------------------------------------------------------------- changes made on the phone

    /** Runs a file operation off the main thread, then lists the library again. [done] gets how many files worked. */
    private fun change(docs: List<Doc>, done: (Int) -> Unit, op: (Doc) -> Boolean) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { docs.count { d -> runCatching { op(d) }.getOrDefault(false) } }
            done(ok)
            refresh()
        }
    }

    fun rename(d: Doc, title: String, done: (Int) -> Unit) = root?.let { r -> change(listOf(d), done) { Shelf.rename(r, it, title) } }
    fun move(docs: List<Doc>, folder: String, done: (Int) -> Unit) = root?.let { r -> change(docs, done) { Shelf.move(r, it, folder) } }
    fun bin(docs: List<Doc>, done: (Int) -> Unit) = change(docs, done) { Bin.put(it) }
    fun restore(items: List<Bin.Item>, done: (Int) -> Unit) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { items.count { runCatching { Bin.restore(it) }.getOrDefault(false) } }
            done(ok)
            refresh()
        }
    }

    /** Copies phone files into the synced "waiting" folder; Claude on the laptop names and sorts them. */
    fun sendToLaptop(docs: List<Doc>, done: (Int) -> Unit) = root?.let { r ->
        change(docs, done) { d -> Shelf.toLaptop(r, d.file, d.original.ifBlank { d.file.name }) != null }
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
