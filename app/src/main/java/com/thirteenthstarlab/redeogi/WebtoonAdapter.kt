package com.thirteenthstarlab.redeogi

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import coil.load
import coil.size.Precision

class WebtoonAdapter(
    private val pages: List<Any>,
    private val onTapCanvas: () -> Unit
) : RecyclerView.Adapter<WebtoonAdapter.PageViewHolder>() {

    class PageViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val ivPage: ImageView = view.findViewById(R.id.ivPage)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_page, parent, false)
        return PageViewHolder(view)
    }

    override fun onBindViewHolder(holder: PageViewHolder, position: Int) {
        holder.ivPage.load(pages[position]) {
            crossfade(false)
            precision(Precision.INEXACT)
        }
        holder.ivPage.setOnClickListener { onTapCanvas() }
    }

    override fun getItemCount(): Int = pages.size
}
