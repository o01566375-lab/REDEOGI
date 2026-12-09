package com.thirteenthstarlab.redeogi

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class ChapterAdapter(
    private val chapters: List<ChapterItem>,
    private val onClick: (ChapterItem) -> Unit
) : RecyclerView.Adapter<ChapterAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvTitle: TextView = view.findViewById(R.id.tvChapterTitle)
        val tvMeta: TextView = view.findViewById(R.id.tvChapterMeta)
        val ivBookmark: ImageView = view.findViewById(R.id.ivBookmark)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_chapter, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = chapters[position]
        holder.tvTitle.text = item.name

        val typeTag = if (item.isArchive) "CBZ/ZIP" else "FOLDER"
        val statusTag = if (item.lastPage > 0) "PAGE ${item.lastPage + 1}" else "UNREAD"
        holder.tvMeta.text = "$typeTag // $statusTag"
        holder.ivBookmark.alpha = if (item.lastPage > 0) 1.0f else 0.3f

        holder.itemView.setOnClickListener { onClick(item) }
    }

    override fun getItemCount(): Int = chapters.size
}
