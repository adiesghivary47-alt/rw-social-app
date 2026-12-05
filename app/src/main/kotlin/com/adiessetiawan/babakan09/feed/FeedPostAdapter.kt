package com.adiessetiawan.babakan09.feed

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.adiessetiawan.babakan09.R

class FeedPostAdapter(
    private var items: List<FeedPost>,
    private val onLikeClick: (FeedPost) -> Unit,
    private val onPostClick: (FeedPost) -> Unit,
    private val onMoreClick: (FeedPost) -> Unit,
    private val isOwnedPost: (String) -> Boolean = { false }
) : RecyclerView.Adapter<FeedPostAdapter.Holder>() {

    private val maxCacheKb = ((Runtime.getRuntime().maxMemory() / 1024L) / 8L).toInt().coerceAtLeast(2048)
    private val bitmapCache = object : LruCache<String, Bitmap>(maxCacheKb) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    private fun getCachedBitmap(path: String): Bitmap? {
        val key = "$path#960x720"
        bitmapCache.get(key)?.let { if (!it.isRecycled) return it }
        return PostImageHelper.decodeSampledWithExif(path, 960, 720)?.also {
            bitmapCache.put(key, it)
        }
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val tvAuthor: TextView = view.findViewById(R.id.tvAuthorName)
        val tvCategory: TextView = view.findViewById(R.id.tvPostCategory)
        val frameMedia: FrameLayout = view.findViewById(R.id.framePostMedia)
        val ivPostPhoto: ImageView = view.findViewById(R.id.ivPostPhoto)
        val layoutBannerOverlay: View = view.findViewById(R.id.layoutBannerOverlay)
        val tvMediaBadge: TextView = view.findViewById(R.id.tvMediaBadge)
        val tvMediaHeadline: TextView = view.findViewById(R.id.tvMediaHeadline)
        val ivLikeIcon: ImageView = view.findViewById(R.id.ivLikeIcon)
        val ivCommentIcon: ImageView = view.findViewById(R.id.ivCommentIcon)
        val ivShareIcon: ImageView = view.findViewById(R.id.ivShareIcon)
        val tvLike: TextView = view.findViewById(R.id.tvLikeAction)
        val tvBody: TextView = view.findViewById(R.id.tvPostBody)
        val tvCommentCount: TextView = view.findViewById(R.id.tvCommentAction)
        val tvMore: TextView = view.findViewById(R.id.tvMoreOptions)
        val defaultBannerHeightPx: Int = (240f * view.resources.displayMetrics.density).toInt()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_post_feed, parent, false)
        return Holder(v)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        holder.tvAuthor.text = item.author
        val ownerSuffix = if (isOwnedPost(item.author)) " • Milik Anda" else ""
        holder.tvCategory.text = "RW 09 Babakan • ${item.category.label}$ownerSuffix"
        holder.tvMediaBadge.text = item.category.label.uppercase()
        holder.tvMediaHeadline.text = item.body

        bindMedia(holder, item)

        holder.ivLikeIcon.setImageResource(if (item.likedByMe) R.drawable.ic_ig_heart_filled else R.drawable.ic_ig_heart)
        holder.tvLike.text = if (item.likes > 0) "♥ ${item.likes} Suka" else "♡ 0 Suka"
        holder.tvBody.text = formatAuthorBody(item.author, item.body)
        holder.tvCommentCount.text = if (item.comments.isEmpty()) "💬 0 Komentar · Tambah" else "💬 ${item.comments.size} Komentar · Lihat semua"

        holder.ivLikeIcon.setOnClickListener { onLikeClick(item) }
        holder.tvLike.setOnClickListener { onLikeClick(item) }
        holder.ivCommentIcon.setOnClickListener { onPostClick(item) }
        holder.tvCommentCount.setOnClickListener { onPostClick(item) }
        holder.frameMedia.setOnClickListener { onPostClick(item) }
        holder.tvMore.setOnClickListener { onMoreClick(item) }

        holder.ivShareIcon.setOnClickListener { v -> sharePost(v, item) }
    }

    private fun formatAuthorBody(author: String, body: String): CharSequence {
        val prefix = "$author  "
        return SpannableString("$prefix$body").apply {
            setSpan(StyleSpan(Typeface.BOLD), 0, author.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun bindMedia(holder: Holder, item: FeedPost) {
        val cleanPath = item.imagePath?.takeIf { it.isNotBlank() }
        val cleanUrl = item.imageUrl?.takeIf { it.startsWith("http", ignoreCase = true) }
        val bmp = cleanPath?.let { getCachedBitmap(it) }
        holder.ivPostPhoto.tag = cleanUrl ?: cleanPath
        val mediaParams = holder.frameMedia.layoutParams
        if (bmp != null) {
            if (mediaParams.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
                mediaParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
                holder.frameMedia.layoutParams = mediaParams
            }
            holder.frameMedia.setBackgroundColor(0xFF0B0E0C.toInt())
            holder.ivPostPhoto.adjustViewBounds = true
            holder.ivPostPhoto.scaleType = ImageView.ScaleType.FIT_CENTER
            holder.ivPostPhoto.setImageBitmap(bmp)
            holder.ivPostPhoto.visibility = View.VISIBLE
            holder.layoutBannerOverlay.visibility = View.GONE
        } else {
            if (mediaParams.height != holder.defaultBannerHeightPx) {
                mediaParams.height = holder.defaultBannerHeightPx
                holder.frameMedia.layoutParams = mediaParams
            }
            holder.ivPostPhoto.tag = null
        holder.ivPostPhoto.setImageDrawable(null)
            holder.ivPostPhoto.visibility = View.GONE
            holder.layoutBannerOverlay.visibility = View.VISIBLE
            val bgRes = if (item.category == PostCategory.MARKET) R.drawable.bg_post_banner_warm else R.drawable.bg_post_banner_green
            holder.frameMedia.setBackgroundResource(bgRes)
            if (cleanUrl != null) {
                PostImageHelper.loadUrlAsync(cleanUrl, holder.itemView.context.cacheDir) { remoteBmp ->
                    if (remoteBmp != null && holder.ivPostPhoto.tag == cleanUrl) {
                        val p = holder.frameMedia.layoutParams
                        if (p.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
                            p.height = ViewGroup.LayoutParams.WRAP_CONTENT
                            holder.frameMedia.layoutParams = p
                        }
                        holder.frameMedia.setBackgroundColor(0xFF0B0E0C.toInt())
                        holder.ivPostPhoto.adjustViewBounds = true
                        holder.ivPostPhoto.scaleType = ImageView.ScaleType.FIT_CENTER
                        holder.ivPostPhoto.setImageBitmap(remoteBmp)
                        holder.ivPostPhoto.visibility = View.VISIBLE
                        holder.layoutBannerOverlay.visibility = View.GONE
                    }
                }
            }
        }
    }

    private fun sharePost(view: View, item: FeedPost) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "[Babakan 09 - ${item.category.label}] ${item.author}: ${item.body}")
        }
        val chooser = Intent.createChooser(shareIntent, "Bagikan kabar RW 09").apply {
            if (view.context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        runCatching { view.context.startActivity(chooser) }
    }

    override fun onViewRecycled(holder: Holder) {
        super.onViewRecycled(holder)
        holder.ivPostPhoto.tag = null
        holder.ivPostPhoto.setImageDrawable(null)
    }

    fun updateItems(newItems: List<FeedPost>) {
        val oldItems = items
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldItems.size
            override fun getNewListSize(): Int = newItems.size
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                oldItems[oldItemPosition].id == newItems[newItemPosition].id
            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                oldItems[oldItemPosition] == newItems[newItemPosition]
        })
        items = newItems
        diff.dispatchUpdatesTo(this)
    }

    override fun getItemCount(): Int = items.size
}
