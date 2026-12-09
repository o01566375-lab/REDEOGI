package com.thirteenthstarlab.redeogi

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.Window
import android.widget.CheckBox
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.documentfile.provider.DocumentFile
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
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

    private val filePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val doc = DocumentFile.fromSingleUri(this, uri)
            val title = doc?.name?.substringBeforeLast(".") ?: "CHAPTER"
            val intent = Intent(this, ReaderActivity::class.java).apply {
                putExtra("chapter_name", title)
                putExtra("chapter_uri", uri.toString())
                putExtra("is_archive", true)
            }
            startActivity(intent)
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

        findViewById<LinearLayout>(R.id.btnOpenFile).setOnClickListener {
            filePicker.launch(arrayOf("*/*"))
        }

        findViewById<ImageButton>(R.id.btnPatchNotes).setOnClickListener {
            showPatchNotesDialog()
        }

        findViewById<ImageButton>(R.id.btnSettings).setOnClickListener {
            showSettingsDialog()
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

    private fun showPatchNotesDialog() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_patch_notes)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.90).toInt(),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        dialog.findViewById<TextView>(R.id.btnCloseNotes).setOnClickListener {
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun showSettingsDialog() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_settings)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.90).toInt(),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )

        val tvPad = dialog.findViewById<TextView>(R.id.tvSetPaddingVal)
        val sbPad = dialog.findViewById<SeekBar>(R.id.sbSetPadding)
        val tvZoom = dialog.findViewById<TextView>(R.id.tvSetZoomVal)
        val sbZoom = dialog.findViewById<SeekBar>(R.id.sbSetZoom)
        val cbAwake = dialog.findViewById<CheckBox>(R.id.cbKeepAwake)

        val savedPad = prefs.getInt("reader_padding_dp", 0)
        val savedZoomPct = prefs.getInt("reader_zoom_pct", 100)
        val savedAwake = prefs.getBoolean("keep_screen_awake", true)

        sbPad.progress = savedPad
        tvPad.text = "SIDE PADDING: ${savedPad} dp"

        sbZoom.progress = (savedZoomPct - 60).coerceIn(0, 190)
        tvZoom.text = "DEFAULT ZOOM: ${savedZoomPct}%"
        cbAwake.isChecked = savedAwake

        sbPad.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                tvPad.text = "SIDE PADDING: ${progress} dp"
                prefs.edit().putInt("reader_padding_dp", progress).apply()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        sbZoom.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val pct = 60 + progress
                tvZoom.text = "DEFAULT ZOOM: ${pct}%"
                prefs.edit().putInt("reader_zoom_pct", pct).apply()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        cbAwake.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean("keep_screen_awake", isChecked).apply()
        }

        dialog.findViewById<TextView>(R.id.btnClearCache).setOnClickListener {
            File(cacheDir, "active_chapter").deleteRecursively()
            Toast.makeText(this, "Chapter cache cleared.", Toast.LENGTH_SHORT).show()
        }

        dialog.findViewById<TextView>(R.id.btnSaveSettings).setOnClickListener {
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun loadChaptersFromTree(treeUri: Uri) {
        val root = DocumentFile.fromTreeUri(this, treeUri) ?: return
        tvFolderPath.text = "ARCHIVE // ${root.name?.uppercase(Locale.ROOT) ?: "LINKED"}"

        val items = mutableListOf<ChapterItem>()
        scanDirectory(root, "", items)

        items.sortWith(compareBy { naturalSortKey(it.name) })

        if (items.isEmpty()) {
            tvEmptyState.text = "No .cbz, .zip, or image folders found inside '${root.name}'. Try picking a specific series folder or tap OPEN CBZ/ZIP."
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

    private fun scanDirectory(dir: DocumentFile, prefix: String, out: MutableList<ChapterItem>, depth: Int = 0) {
        if (depth > 2) return
        val children = dir.listFiles()

        val directImages = children.filter { isImageFile(it.name) }
        if (directImages.isNotEmpty()) {
            val key = dir.uri.toString()
            val label = if (prefix.isEmpty()) (dir.name ?: "Chapter") else prefix
            out.add(
                ChapterItem(
                    name = label,
                    uri = dir.uri,
                    isArchive = false,
                    lastPage = prefs.getInt("progress_$key", 0)
                )
            )
        }

        for (file in children) {
            val fileName = file.name ?: continue
            val lower = fileName.lowercase(Locale.ROOT)
            val key = file.uri.toString()
            val fullName = if (prefix.isEmpty()) fileName else "$prefix / $fileName"

            if (file.isDirectory) {
                scanDirectory(file, fullName, out, depth + 1)
            } else if (lower.endsWith(".cbz") || lower.endsWith(".zip")) {
                out.add(
                    ChapterItem(
                        name = fullName.substringBeforeLast("."),
                        uri = file.uri,
                        isArchive = true,
                        lastPage = prefs.getInt("progress_$key", 0)
                    )
                )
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
