package com.thirteenthstarlab.redeogi

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.FileOutputStream
import java.io.StringReader
import java.util.Locale
import java.util.zip.ZipFile

class ReaderActivity : AppCompatActivity() {

    private lateinit var rvPages: RecyclerView
    private lateinit var progressBar: ProgressBar
    private lateinit var topHud: LinearLayout
    private lateinit var bottomHud: LinearLayout
    private lateinit var tvPageCounter: TextView
    private lateinit var tvReaderTitle: TextView
    private lateinit var seekBarPage: SeekBar

    private var hudVisible = true
    private var totalPages = 0
    private var chapterUriString = ""
    private val job = Job()
    private val uiScope = CoroutineScope(Dispatchers.Main + job)
    private val prefs by lazy { getSharedPreferences("redeogi_prefs", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_reader)

        rvPages = findViewById(R.id.rvPages)
        progressBar = findViewById(R.id.progressBar)
        topHud = findViewById(R.id.topHud)
        bottomHud = findViewById(R.id.bottomHud)
        tvPageCounter = findViewById(R.id.tvPageCounter)
        tvReaderTitle = findViewById(R.id.tvReaderTitle)
        seekBarPage = findViewById(R.id.seekBarPage)

        val chapterName = intent.getStringExtra("chapter_name") ?: "CHAPTER"
        chapterUriString = intent.getStringExtra("chapter_uri") ?: ""
        val isArchive = intent.getBooleanExtra("is_archive", false)

        tvReaderTitle.text = chapterName
        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }

        val layoutManager = LinearLayoutManager(this)
        rvPages.layoutManager = layoutManager

        rvPages.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (totalPages == 0) return
                val current = layoutManager.findFirstVisibleItemPosition().coerceAtLeast(0)
                tvPageCounter.text = "${current + 1} / $totalPages"
                seekBarPage.progress = current
                prefs.edit().putInt("progress_$chapterUriString", current).apply()
            }
        })

        seekBarPage.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && totalPages > 0) {
                    layoutManager.scrollToPositionWithOffset(progress, 0)
                    tvPageCounter.text = "${progress + 1} / $totalPages"
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        loadPages(Uri.parse(chapterUriString), isArchive)
    }

    private fun loadPages(uri: Uri, isArchive: Boolean) {
        uiScope.launch {
            var detectedTitle: String? = null
            val pageModels: List<Any> = withContext(Dispatchers.IO) {
                if (isArchive) {
                    val result = extractCbzViaZipFile(uri)
                    detectedTitle = result.first
                    result.second
                } else {
                    loadFolderImagesDirectly(uri)
                }
            }

            if (!detectedTitle.isNullOrBlank()) {
                tvReaderTitle.text = detectedTitle
            }

            progressBar.visibility = View.GONE
            totalPages = pageModels.size
            seekBarPage.max = (totalPages - 1).coerceAtLeast(0)

            if (totalPages == 0) {
                Toast.makeText(
                    this@ReaderActivity,
                    "Archive opened, but 0 image pages were extracted.",
                    Toast.LENGTH_LONG
                ).show()
                return@launch
            }

            val savedPage = prefs.getInt("progress_$chapterUriString", 0)
                .coerceIn(0, (totalPages - 1).coerceAtLeast(0))

            rvPages.adapter = WebtoonAdapter(pageModels) {
                toggleHud()
            }

            rvPages.scrollToPosition(savedPage)
            tvPageCounter.text = "${savedPage + 1} / $totalPages"
            seekBarPage.progress = savedPage
        }
    }

    private fun extractCbzViaZipFile(uri: Uri): Pair<String?, List<File>> {
        val cacheFolder = File(cacheDir, "active_chapter")
        if (cacheFolder.exists()) cacheFolder.deleteRecursively()
        cacheFolder.mkdirs()

        val tempZip = File(cacheDir, "temp_archive.cbz")
        if (tempZip.exists()) tempZip.delete()

        contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(tempZip).use { output ->
                input.copyTo(output)
            }
        } ?: return Pair(null, emptyList())

        val extracted = mutableListOf<File>()
        var comicTitle: String? = null

        ZipFile(tempZip).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue

                val entryName = entry.name
                if (entryName.endsWith("ComicInfo.xml", ignoreCase = true)) {
                    val xmlText = zip.getInputStream(entry).bufferedReader().use { it.readText() }
                    comicTitle = parseComicInfoTitle(xmlText)
                } else if (isImageName(entryName)) {
                    val safeName = entryName.replace("/", "_")
                    val outFile = File(cacheFolder, safeName)
                    zip.getInputStream(entry).use { zis ->
                        FileOutputStream(outFile).use { fos ->
                            zis.copyTo(fos)
                        }
                    }
                    extracted.add(outFile)
                }
            }
        }

        tempZip.delete()
        return Pair(comicTitle, extracted.sortedBy { naturalSortKey(it.name) })
    }

    private fun parseComicInfoTitle(xml: String): String? {
        return try {
            val factory = XmlPullParserFactory.newInstance()
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))
            var series = ""
            var title = ""
            var currentTag = ""
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> currentTag = parser.name
                    XmlPullParser.TEXT -> {
                        val text = parser.text.trim()
                        if (text.isNotEmpty()) {
                            if (currentTag == "Series") series = text
                            if (currentTag == "Title") title = text
                        }
                    }
                    XmlPullParser.END_TAG -> currentTag = ""
                }
                event = parser.next()
            }
            when {
                series.isNotEmpty() && title.isNotEmpty() -> "$series - $title"
                title.isNotEmpty() -> title
                series.isNotEmpty() -> series
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun loadFolderImagesDirectly(folderUri: Uri): List<Uri> {
        val docId = if (DocumentsContract.isDocumentUri(this, folderUri)) {
            DocumentsContract.getDocumentId(folderUri)
        } else {
            DocumentsContract.getTreeDocumentId(folderUri)
        }

        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(folderUri, docId)
        val results = mutableListOf<Pair<String, Uri>>()

        contentResolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME
            ),
            null,
            null,
            null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val childId = cursor.getString(0)
                val name = cursor.getString(1)
                if (isImageName(name)) {
                    val itemUri = DocumentsContract.buildDocumentUriUsingTree(folderUri, childId)
                    results.add(name to itemUri)
                }
            }
        }

        return results.sortedBy { naturalSortKey(it.first) }.map { it.second }
    }

    private fun isImageName(name: String?): Boolean {
        val lower = name?.lowercase(Locale.ROOT) ?: return false
        if (lower.startsWith(".") || lower.contains("__macosx")) return false
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
               lower.endsWith(".png") || lower.endsWith(".webp")
    }

    private fun naturalSortKey(input: String): String {
        return Regex("\\d+").replace(input.lowercase(Locale.ROOT)) {
            it.value.padStart(6, '0')
        }
    }

    private fun toggleHud() {
        hudVisible = !hudVisible
        val targetVisibility = if (hudVisible) View.VISIBLE else View.GONE
        topHud.visibility = targetVisibility
        bottomHud.visibility = targetVisibility
    }

    override fun onDestroy() {
        super.onDestroy()
        job.cancel()
    }
}
