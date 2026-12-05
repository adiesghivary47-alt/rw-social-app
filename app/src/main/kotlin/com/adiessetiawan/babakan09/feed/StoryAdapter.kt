package com.adiessetiawan.babakan09.feed

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.adiessetiawan.babakan09.R

data class WargaStory(
    val title: String,
    val detail: String,
    val isOwnStory: Boolean = false,
    val isSeen: Boolean = false
)

class StoryAdapter(
    private var stories: List<WargaStory>,
    private val onStoryClick: (WargaStory) -> Unit
) : RecyclerView.Adapter<StoryAdapter.Holder>() {

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val tvName: TextView = view.findViewById(R.id.tvStoryName)
        val tvAddBadge: TextView = view.findViewById(R.id.tvStoryAddBadge)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_story_bubble, parent, false)
        return Holder(v)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = stories[position]
        holder.tvName.text = item.title
        holder.tvName.alpha = if (item.isSeen && !item.isOwnStory) ALPHA_SEEN else ALPHA_DEFAULT
        holder.tvAddBadge.visibility = if (item.isOwnStory) View.VISIBLE else View.GONE
        holder.itemView.setOnClickListener { onStoryClick(item) }
    }

    fun updateStories(newStories: List<WargaStory>) {
        val old = stories
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = old.size
            override fun getNewListSize() = newStories.size
            override fun areItemsTheSame(o: Int, n: Int) = old[o].title == newStories[n].title
            override fun areContentsTheSame(o: Int, n: Int) = old[o] == newStories[n]
        })
        stories = newStories
        diff.dispatchUpdatesTo(this)
    }

    override fun getItemCount(): Int = stories.size

    companion object {
        private const val ALPHA_SEEN = 0.65f
        private const val ALPHA_DEFAULT = 1.0f
    }
}
