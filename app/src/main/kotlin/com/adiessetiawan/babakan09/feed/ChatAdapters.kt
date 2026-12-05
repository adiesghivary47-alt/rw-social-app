package com.adiessetiawan.babakan09.feed

import android.graphics.Color
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.adiessetiawan.babakan09.R

class ChatThreadAdapter(
    items: List<ChatThread>,
    private val onThreadClick: (ChatThread) -> Unit,
    private val onThreadLongClick: ((ChatThread) -> Boolean)? = null
) : RecyclerView.Adapter<ChatThreadAdapter.Holder>() {

    private val threadItems = items.toMutableList()

    fun updateThreads(newItems: List<ChatThread>) {
        val old = threadItems.toList()
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = old.size
            override fun getNewListSize() = newItems.size
            override fun areItemsTheSame(o: Int, n: Int) = old[o].id == newItems[n].id
            override fun areContentsTheSame(o: Int, n: Int) = old[o] == newItems[n]
        })
        threadItems.clear()
        threadItems.addAll(newItems)
        diff.dispatchUpdatesTo(this)
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val tvInitial: TextView = view.findViewById(R.id.tvChatAvatarInitial)
        val tvName: TextView = view.findViewById(R.id.tvChatName)
        val tvTime: TextView = view.findViewById(R.id.tvChatTime)
        val tvLast: TextView = view.findViewById(R.id.tvChatLastMsg)
        val tvBadge: TextView = view.findViewById(R.id.tvChatUnreadBadge)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_chat_thread, parent, false)
        return Holder(v)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = threadItems[position]
        holder.tvInitial.text = item.initials
        holder.tvName.text = item.name
        holder.tvTime.text = item.lastTime
        val lastMsg = item.messages.lastOrNull()
        val isLastFromMe = lastMsg?.isMe == true
        val isLastPending = isLastFromMe && lastMsg?.isPending == true
        val rawLast = if (item.messages.isEmpty()) "Belum ada pesan" else item.lastMessage.removePrefix("✓✓ ").removePrefix("🕒 Menunggu koneksi: ").trim()
        holder.tvLast.text = when {
            isLastPending -> "🕒 Menunggu koneksi: $rawLast"
            isLastFromMe && item.messages.isNotEmpty() -> "✓✓ $rawLast"
            else -> rawLast
        }
        holder.itemView.setOnLongClickListener {
            onThreadLongClick?.invoke(item) ?: false
        }
        if (item.unreadCount > 0) {
            holder.tvBadge.visibility = View.VISIBLE
            holder.tvBadge.text = item.unreadCount.toString()
            holder.tvTime.setTextColor(0xFF25D366.toInt())
        } else {
            holder.tvBadge.visibility = View.GONE
            holder.tvTime.setTextColor(0xFF8FA699.toInt())
        }
        holder.itemView.setOnClickListener { onThreadClick(item) }
    }

    override fun getItemCount(): Int = threadItems.size
}

class ChatMessageAdapter(
    private val items: List<ChatMessage>,
    private val onMessageLongClick: ((Int, ChatMessage) -> Boolean)? = null
) : RecyclerView.Adapter<ChatMessageAdapter.Holder>() {

    private val messageItems = items.toMutableList()

    fun updateMessages(newItems: List<ChatMessage>) {
        val old = messageItems.toList()
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = old.size
            override fun getNewListSize() = newItems.size
            override fun areItemsTheSame(o: Int, n: Int) = old[o].time == newItems[n].time && old[o].sender == newItems[n].sender && old[o].text == newItems[n].text
            override fun areContentsTheSame(o: Int, n: Int) = old[o] == newItems[n]
        })
        messageItems.clear()
        messageItems.addAll(newItems)
        diff.dispatchUpdatesTo(this)
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val row: LinearLayout = view.findViewById(R.id.layoutMsgRow)
        val bubble: LinearLayout = view.findViewById(R.id.layoutMsgBubble)
        val tvSender: TextView = view.findViewById(R.id.tvMsgSender)
        val tvText: TextView = view.findViewById(R.id.tvMsgText)
        val tvTime: TextView = view.findViewById(R.id.tvMsgTime)
        val tvDateDivider: TextView? = runCatching {
            val ctx = view.context
            val density = ctx.resources.displayMetrics.density
            val tv = TextView(ctx).apply {
                gravity = Gravity.CENTER
                textSize = 11f
                setTextColor(Color.parseColor("#9EB3A7"))
                setBackgroundColor(Color.parseColor("#18221D"))
                val padH = (12 * density).toInt()
                val padV = (4 * density).toInt()
                val marginTop = (10 * density).toInt()
                val marginBottom = (6 * density).toInt()
                setPadding(padH, padV, padH, padV)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    topMargin = marginTop
                    bottomMargin = marginBottom
                }
                visibility = View.GONE
            }
            val rootLinear = view as? LinearLayout ?: (row.parent as? LinearLayout)
            rootLinear?.addView(tv, 0)
            tv
        }.getOrNull()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_chat_message, parent, false)
        return Holder(v)
    }

    private fun extractOfflinePeerSender(rawText: String): Pair<String?, String> {
        if (!rawText.startsWith("[")) return null to rawText
        val closeIdx = rawText.indexOf("]")
        if (closeIdx <= 1) return null to rawText
        val inside = rawText.substring(1, closeIdx)
        val marker = " · Offline"
        if (!inside.endsWith(marker)) return null to rawText
        val peerName = inside.removeSuffix(marker).trim().ifEmpty { "Warga Sekitar" }
        val rest = rawText.substring(closeIdx + 1).trimStart()
        return "$peerName · Offline" to rest
    }

    private fun splitReplyQuote(rawText: String): Pair<String?, String> {
        val prefix = "[Balasan ke "
        if (!rawText.startsWith(prefix)) return null to rawText
        val nlIdx = rawText.indexOf("\n")
        if (nlIdx <= prefix.length) return null to rawText
        val headerPart = rawText.substring(prefix.length, nlIdx).removeSuffix("]")
        val bodyPart = rawText.substring(nlIdx + 1)
        val cleanQuote = headerPart.removeSuffix("\"")
        return cleanQuote to bodyPart
    }

    private fun bindMessageStyle(holder: Holder, msg: ChatMessage, incomingOfflineSender: String?) {
        val isIncomingOffline = incomingOfflineSender != null
        if (msg.isMe && !isIncomingOffline) {
            holder.row.gravity = Gravity.END
            holder.bubble.setBackgroundResource(R.drawable.bg_wa_bubble_me)
            holder.tvSender.visibility = View.GONE
            when {
                msg.isPending -> {
                    holder.tvTime.text = "${msg.time} 🕒 Menunggu koneksi"
                    holder.tvTime.setTextColor(0xFFFFB74D.toInt())
                }
                msg.isRead -> {
                    holder.tvTime.text = "${msg.time} ✓✓ Dibaca"
                    holder.tvTime.setTextColor(0xFF25D366.toInt())
                }
                else -> {
                    holder.tvTime.text = "${msg.time} ✓"
                    holder.tvTime.setTextColor(0xFF9EB3A7.toInt())
                }
            }
        } else {
            holder.row.gravity = Gravity.START
            holder.bubble.setBackgroundResource(R.drawable.bg_wa_bubble_other)
            holder.tvSender.visibility = View.VISIBLE
            holder.tvSender.text = incomingOfflineSender ?: msg.sender
            holder.tvTime.text = msg.time
        }
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val msg = messageItems[position]
        val prevLabel = messageItems.getOrNull(position - 1)?.dateLabel
        val currentLabel = msg.dateLabel.ifBlank { "Hari ini" }
        val showDivider = position == 0 || prevLabel != currentLabel
        holder.tvDateDivider?.let { divider ->
            if (showDivider) {
                divider.text = "── $currentLabel ──"
                divider.visibility = View.VISIBLE
            } else {
                divider.visibility = View.GONE
            }
        }
        val (offlineSenderLabel, strippedOfflineText) = extractOfflinePeerSender(msg.text)
        val (quoteMeta, bodyText) = splitReplyQuote(strippedOfflineText)
        holder.tvText.text = if (quoteMeta != null) {
            "↩ $quoteMeta\n──────────\n$bodyText"
        } else {
            strippedOfflineText
        }
        bindMessageStyle(holder, msg, offlineSenderLabel)
        holder.itemView.setOnLongClickListener {
            onMessageLongClick?.invoke(position, msg) ?: false
        }
    }

    override fun getItemCount(): Int = messageItems.size
}
