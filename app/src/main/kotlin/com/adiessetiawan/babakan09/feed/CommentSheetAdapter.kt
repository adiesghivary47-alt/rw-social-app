package com.adiessetiawan.babakan09.feed

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.adiessetiawan.babakan09.R

class CommentSheetAdapter(
    private var items: List<FeedComment>,
    private val currentUsername: String = "",
    private val onLikeComment: (FeedComment) -> Unit,
    private val onReplyComment: (FeedComment) -> Unit,
    private val onDeleteComment: (FeedComment) -> Unit = {}
) : RecyclerView.Adapter<CommentSheetAdapter.Holder>() {

    private val expandedIds = mutableSetOf<String>()

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val tvAuthor: TextView = view.findViewById(R.id.tvCommentAuthor)
        val tvTime: TextView = view.findViewById(R.id.tvCommentTime)
        val tvText: TextView = view.findViewById(R.id.tvCommentText)
        val tvReplyAction: TextView = view.findViewById(R.id.tvReplyAction)
        val tvTranslateAction: TextView = view.findViewById(R.id.tvTranslateAction)
        val tvRepliesToggle: TextView = view.findViewById(R.id.tvRepliesToggle)
        val tvRepliesList: TextView = view.findViewById(R.id.tvRepliesList)
        val layoutLike: View = view.findViewById(R.id.layoutCommentLike)
        val ivLike: ImageView = view.findViewById(R.id.ivCommentLike)
        val tvLikes: TextView = view.findViewById(R.id.tvCommentLikes)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_comment_row, parent, false)
        return Holder(v)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val comment = items[position]
        val canDelete = currentUsername.isNotBlank() &&
            comment.author.trim().equals(currentUsername.trim(), ignoreCase = true)

        holder.tvAuthor.text = if (canDelete) "${comment.author} • Anda" else comment.author
        holder.tvTime.text = comment.timeAgo
        holder.tvText.text = comment.text
        holder.tvLikes.text = comment.likes.toString()
        holder.ivLike.setImageResource(if (comment.likedByMe) R.drawable.ic_ig_heart_filled else R.drawable.ic_ig_heart)

        holder.layoutLike.setOnClickListener { onLikeComment(comment) }
        holder.tvReplyAction.setOnClickListener { onReplyComment(comment) }
        if (canDelete) {
            holder.itemView.setOnLongClickListener {
                onDeleteComment(comment)
                true
            }
        } else {
            holder.itemView.setOnLongClickListener(null)
            holder.itemView.isLongClickable = false
        }
        holder.tvTranslateAction.setOnClickListener {
            Toast.makeText(holder.itemView.context, "Sudah dalam bahasa Indonesia: ${comment.text}", Toast.LENGTH_SHORT).show()
        }

        bindReplies(holder, comment)
    }

    private fun bindReplies(holder: Holder, comment: FeedComment) {
        if (comment.replies.isNotEmpty()) {
            val isExpanded = expandedIds.contains(comment.id)
            holder.tvRepliesToggle.visibility = View.VISIBLE
            holder.tvRepliesToggle.text = if (isExpanded) {
                "Sembunyikan balasan"
            } else {
                "Lihat ${comment.replies.size} balasan"
            }
            holder.tvRepliesList.visibility = if (isExpanded) View.VISIBLE else View.GONE
            holder.tvRepliesList.text = if (isExpanded) {
                comment.replies.joinToString("\n") { r ->
                    "↳ ${r.author} (${r.timeAgo}): ${r.text}"
                }
            } else {
                ""
            }
            holder.tvRepliesToggle.setOnClickListener {
                if (expandedIds.contains(comment.id)) expandedIds.remove(comment.id)
                else expandedIds.add(comment.id)
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) notifyItemChanged(pos)
            }
        } else {
            holder.tvRepliesToggle.visibility = View.GONE
            holder.tvRepliesList.visibility = View.GONE
            holder.tvRepliesToggle.setOnClickListener(null)
        }
    }

    fun updateComments(newItems: List<FeedComment>) {
        val oldItems = items
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldItems.size
            override fun getNewListSize(): Int = newItems.size
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                oldItems[oldItemPosition].id == newItems[newItemPosition].id
            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                oldItems[oldItemPosition] == newItems[newItemPosition]
        })
        expandedIds.retainAll(newItems.map { it.id }.toSet())
        items = newItems
        diff.dispatchUpdatesTo(this)
    }

    override fun getItemCount(): Int = items.size
}
