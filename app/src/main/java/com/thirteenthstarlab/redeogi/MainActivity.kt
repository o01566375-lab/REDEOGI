package com.thirteenthstarlab.redeogi

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.documentfile.provider.DocumentFile
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.Locale

data class ChapterItem(
    val name: String,
    val uri: Uri,
    val isArchive: Boolean,
    val lastPage: Int
)

class MainActivity : AppCompatActivity() {

    private lateinit var rvChapters: RecyclerView
    private lateinit var tvEmptyState: TextView
    private lateinit var tvFolderPath: TextView

    private val prefs by lazy { getSharedPreferences("redeogi_prefs", Context.MODE_PRIVATE) }

    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            prefs.edit().putString("saved_tree_uri", uri.toString()).apply()
            loadChaptersFromTree(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        rvChapters = findViewById(R.id.rvChapters)
        tvEmptyState = findViewById(R.id.tvEmptyState)
        tvFolderPath = findViewById(R.id.tvFolderPath)
        rvChapters.layoutManager = LinearLayoutManager(this)

        findViewById<LinearLayout>(R.id.btnSelectFolder).setOnClickListener {
            folderPicker.launch(null)
        }

        prefs.getString("saved_tree_uri", null)?.let { uriStr ->
            loadChaptersFromTree(Uri.parse(uriStr))
        }
    }

    override fun onResume() {
        super.onResume()
        prefs.getString("saved_tree_uri", null)?.let { uriStr ->
            loadChaptersFromTree(Uri.parse(uriStr))
        }
    }

    private fun loadChaptersFromTree(treeUri: Uri) {
        val root = DocumentFile.fromTreeUri(this, treeUri) ?: return
        tvFolderPath.text = "ARCHIVE // ${root.name?.uppercase(Locale.ROOT) ?: "LINKED"}"

        val items = mutableListOf<ChapterItem>()
        val children = root.listFiles()

        val directImages = children.filter { isImageFile(it.name) }
        if (directImages.isNotEmpty()) {
            val key = treeUri.toString()
            items.add(
                ChapterItem(
                    name = root.name ?: "Chapter",
                    uri = treeUri,
                    isArchive = false,
                    lastPage = prefs.getInt("progress_$key", 0)
                )
            )
        }

        for (file in children) {
            val fileName = file.name ?: continue
            val lower = fileName.lowercase(Locale.ROOT)
            val key = file.uri.toString()

            if (file.isDirectory) {
                items.add(
                    ChapterItem(
                        name = fileName,
                        uri = file.uri,
                        isArchive = false,
                        lastPage = prefs.getInt("progress_$key", 0)
                    )
                )
            } else if (lower.endsWith(".cbz") || lower.endsWith(".zip")) {
                items.add(
                    ChapterItem(
                        name = fileName.substringBeforeLast("."),
                        uri = file.uri,
                        isArchive = true,
                        lastPage = prefs.getInt("progress_$key", 0)
                    )
                )
            }
        }

        items.sortWith(compareBy { naturalSortKey(it.name) })

        if (items.isEmpty()) {
            tvEmptyState.visibility = View.VISIBLE
            rvChapters.visibility = View.GONE
        } else {
            tvEmptyState.visibility = View.GONE
            rvChapters.visibility = View.VISIBLE
            rvChapters.adapter = ChapterAdapter(items) { chapter ->
                val intent = Intent(this, ReaderActivity::class.java).apply {
                    putExtra("chapter_name", chapter.name)
                    putExtra("chapter_uri", chapter.uri.toString())
                    putExtra("is_archive", chapter.isArchive)
                }
                startActivity(intent)
            }
        }
    }

    private fun isImageFile(name: String?): Boolean {
        val lower = name?.lowercase(Locale.ROOT) ?: return false
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
               lower.endsWith(".png") || lower.endsWith(".webp")
    }

    private fun naturalSortKey(input: String): String {
        return Regex("\\d+").replace(input.lowercase(Locale.ROOT)) {
            it.value.padStart(6, '0')
        }
    }
}
