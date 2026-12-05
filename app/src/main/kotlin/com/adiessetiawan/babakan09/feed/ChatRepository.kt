package com.adiessetiawan.babakan09.feed

import android.content.Context
import com.adiessetiawan.babakan09.core.supabase.SupabaseClientProvider
import com.adiessetiawan.babakan09.core.supabase.SupabaseConfig
import com.adiessetiawan.babakan09.network.DataResult
import com.adiessetiawan.babakan09.network.SupabaseChatDataSource
import com.adiessetiawan.babakan09.network.SupabaseChatMessageRow
import com.adiessetiawan.babakan09.network.SupabaseChatThreadRow
import io.github.jan.supabase.postgrest.from
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ChatMessage(
    val sender: String,
    val text: String,
    val time: String,
    val isMe: Boolean,
    val isRead: Boolean = false,
    val isPending: Boolean = false,
    val dateLabel: String = "Hari ini"
)

data class ChatThread(
    val id: String,
    val name: String,
    val initials: String,
    val lastMessage: String,
    val lastTime: String,
    val unreadCount: Int,
    val messages: List<ChatMessage>
)

class ChatRepository(
    context: Context,
    private val remoteDataSource: SupabaseChatDataSource = SupabaseChatDataSource()
) {
    private val flushInProgress = java.util.concurrent.atomic.AtomicBoolean(false)
    private val prefs = context.applicationContext.getSharedPreferences("babakan09_chat_store", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val threads = mutableListOf<ChatThread>()

    init {
        loadThreads()
    }

    private fun defaultThreads(): List<ChatThread> = listOf(
        ChatThread(
            id = "rw09_group",
            name = "Grup Info RW 09",
            initials = "RW",
            lastMessage = "Pak RW: Kerja bakti Minggu pukul 07.00 ya warga",
            lastTime = "16.48",
            unreadCount = 2,
            messages = listOf(
                ChatMessage("Pengurus RW 09", "Assalamualaikum warga Babakan 09, Minggu pagi kerja bakti serentak.", "16.45", false),
                ChatMessage("Pak Hendra (RT 02)", "Siap pak RW, warga RT 02 sudah dikabari.", "16.48", false)
            )
        ),
        ChatThread(
            id = "karang_taruna",
            name = "Karang Taruna 09",
            initials = "KT",
            lastMessage = "Rizal: Pendaftaran voli antar-RT ditutup Jumat",
            lastTime = "16.23",
            unreadCount = 3,
            messages = listOf(
                ChatMessage("Rizal", "Halo teman-teman, tim voli tiap RT maksimal 8 orang ya.", "16.23", false)
            )
        ),
        ChatThread(
            id = "lapak_burina",
            name = "Lapak Bu Rina",
            initials = "BR",
            lastMessage = "✓✓ Besok pagi saya pesan 3 bungkus nasi uduk ya Bu",
            lastTime = "15.59",
            unreadCount = 0,
            messages = listOf(
                ChatMessage("Lapak Bu Rina", "Pagi besok ada nasi uduk, lontong sayur, sama bala-bala hangat.", "15.50", false),
                ChatMessage("Saya", "Besok pagi saya pesan 3 bungkus nasi uduk ya Bu", "15.59", true)
            )
        ),
        ChatThread(
            id = "poskamling_09",
            name = "Poskamling Blok Tengah",
            initials = "PK",
            lastMessage = "✓✓ Oke aman, giliran ronda malam ini aman",
            lastTime = "15.36",
            unreadCount = 0,
            messages = listOf(
                ChatMessage("Kang Dedi", "Malam ini jadwal ronda blok tengah pukul 23.00.", "15.30", false),
                ChatMessage("Saya", "Oke aman, giliran ronda malam ini aman", "15.36", true)
            )
        )
    )

    fun isSendReadReceiptsEnabled(): Boolean =
        prefs.getBoolean("send_read_receipts", true)

    fun setSendReadReceiptsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("send_read_receipts", enabled).apply()
    }

    private fun messageReceiptKey(threadId: String, msg: ChatMessage): String {
        val cleanSender = msg.sender.trim().removePrefix("@").lowercase(Locale.getDefault())
        return "${threadId}|${cleanSender}|${msg.time}|${msg.text}"
    }

    private fun loadReadReceiptMap(): MutableMap<String, MutableSet<String>> {
        val map = mutableMapOf<String, MutableSet<String>>()
        val raw = prefs.getString("read_receipts_json", null) ?: return map
        runCatching {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val arr = obj.optJSONArray(k) ?: JSONArray()
                val readers = mutableSetOf<String>()
                for (i in 0 until arr.length()) {
                    val reader = arr.optString(i, "").trim().lowercase(Locale.getDefault())
                    if (reader.isNotEmpty()) readers.add(reader)
                }
                if (readers.isNotEmpty()) map[k] = readers
            }
        }
        return map
    }

    private fun saveReadReceiptMap(map: Map<String, Set<String>>) {
        val obj = JSONObject()
        for ((k, readers) in map) {
            if (readers.isEmpty()) continue
            val arr = JSONArray()
            for (r in readers) arr.put(r)
            obj.put(k, arr)
        }
        prefs.edit().putString("read_receipts_json", obj.toString()).apply()
    }

    fun markThreadMessagesReadBy(threadId: String, readerUsername: String) {
        if (!isSendReadReceiptsEnabled()) return
        val cleanReader = readerUsername.trim().removePrefix("@").lowercase(Locale.getDefault())
        if (cleanReader.isBlank() || cleanReader == "saya") return
        val thread = threads.firstOrNull { it.id == threadId } ?: return
        val map = loadReadReceiptMap()
        var changed = false
        for (m in thread.messages) {
            val cleanSender = m.sender.trim().removePrefix("@").lowercase(Locale.getDefault())
            if (cleanSender != cleanReader && m.sender != "Saya") {
                val key = messageReceiptKey(threadId, m)
                val readers = map.getOrPut(key) { mutableSetOf() }
                if (readers.add(cleanReader)) {
                    changed = true
                }
            }
        }
        if (changed) {
            saveReadReceiptMap(map)
        }
    }

    private fun formatChatDateLabel(epochMillis: Long): String {
        if (epochMillis <= 0L) return "Hari ini"
        val calMsg = java.util.Calendar.getInstance().apply { timeInMillis = epochMillis }
        val calNow = java.util.Calendar.getInstance()

        val sameYear = calMsg.get(java.util.Calendar.YEAR) == calNow.get(java.util.Calendar.YEAR)
        val sameDay = sameYear && calMsg.get(java.util.Calendar.DAY_OF_YEAR) == calNow.get(java.util.Calendar.DAY_OF_YEAR)
        if (sameDay) return "Hari ini"

        val calYesterday = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, -1) }
        val isYesterday = calMsg.get(java.util.Calendar.YEAR) == calYesterday.get(java.util.Calendar.YEAR) &&
            calMsg.get(java.util.Calendar.DAY_OF_YEAR) == calYesterday.get(java.util.Calendar.DAY_OF_YEAR)
        if (isYesterday) return "Kemarin"

        val fmt = java.text.SimpleDateFormat("dd MMM yyyy", Locale("id", "ID"))
        return fmt.format(java.util.Date(epochMillis))
    }

    private fun resolveIsMe(sender: String, currentUser: String?): Boolean {
        if (currentUser.isNullOrBlank() || currentUser == "Saya") return sender == "Saya"
        val cleanSender = sender.trim().removePrefix("@").lowercase(Locale.getDefault())
        val cleanUser = currentUser.trim().removePrefix("@").lowercase(Locale.getDefault())
        return cleanSender == cleanUser || sender == "Saya"
    }

    private fun withCurrentUserFlags(thread: ChatThread, currentUser: String?): ChatThread {
        val receiptMap = loadReadReceiptMap()
        val cleanCurrent = currentUser.orEmpty().trim().removePrefix("@").lowercase(Locale.getDefault())
        val updatedMsgs = thread.messages.map { m ->
            val mine = if (currentUser.isNullOrBlank()) m.isMe else resolveIsMe(m.sender, currentUser)
            val readers = receiptMap[messageReceiptKey(thread.id, m)].orEmpty()
            val readByOther = mine && cleanCurrent.isNotEmpty() && readers.any { it != cleanCurrent }
            val pendingNow = mine && isMessagePending(thread.id, m)
            m.copy(isMe = mine, isRead = readByOther, isPending = pendingNow)
        }
        return thread.copy(messages = updatedMsgs)
    }

    fun getThreads(query: String = "", currentUser: String? = null): List<ChatThread> {
        val q = query.trim().lowercase(Locale.getDefault())
        val mapped = threads.map { withCurrentUserFlags(it, currentUser) }
        if (q.isEmpty()) return mapped
        return mapped.filter {
            it.name.lowercase(Locale.getDefault()).contains(q) ||
                it.lastMessage.lowercase(Locale.getDefault()).contains(q)
        }
    }

    fun getThreadById(id: String, currentUser: String? = null): ChatThread? =
        threads.firstOrNull { it.id == id }?.let { withCurrentUserFlags(it, currentUser) }

    fun refreshFromRemote(
        currentUser: String = "Saya",
        onResult: ((DataResult<List<ChatThread>>) -> Unit)? = null
    ) {
        if (!SupabaseConfig.isConfigured) {
            onResult?.invoke(DataResult.Success(getThreads(), fromCache = true))
            return
        }
        remoteDataSource.fetchThreadsWithMessages(currentUser) { res ->
            when (res) {
                is DataResult.Success -> {
                    if (res.data.isNotEmpty()) {
                        threads.clear()
                        threads.addAll(res.data)
                        saveThreads()
                    }
                    onResult?.invoke(DataResult.Success(getThreads(), fromCache = false))
                }
                is DataResult.Error -> {
                    onResult?.invoke(DataResult.Success(getThreads(), fromCache = true))
                }
                is DataResult.Loading -> onResult?.invoke(DataResult.Loading)
            }
        }
    }

    private fun seenKey(currentUser: String, threadId: String): String {
        val cleanUser = currentUser.trim().removePrefix("@").lowercase(Locale.getDefault()).ifBlank { "guest" }
        return "seen_count_${cleanUser}_$threadId"
    }

    fun getUnreadIncomingCount(currentUser: String): Int {
        var total = 0
        for (t in threads) {
            val mappedMsgs = t.messages.map { m -> m.copy(isMe = resolveIsMe(m.sender, currentUser)) }
            val incomingCount = mappedMsgs.count { !it.isMe }
            val key = seenKey(currentUser, t.id)
            val hasSeen = prefs.contains(key)
            val seenCount = if (hasSeen) prefs.getInt(key, incomingCount) else incomingCount
            if (incomingCount > seenCount) {
                total += (incomingCount - seenCount)
            }
        }
        return total
    }

    fun markThreadSeen(threadId: String, currentUser: String) {
        val t = threads.firstOrNull { it.id == threadId } ?: return
        val incomingCount = t.messages.count { !resolveIsMe(it.sender, currentUser) }
        prefs.edit().putInt(seenKey(currentUser, threadId), incomingCount).apply()
        markThreadMessagesReadBy(threadId, currentUser)
        markRead(threadId)
    }

    fun markAllThreadsSeen(currentUser: String) {
        val editor = prefs.edit()
        for (t in threads) {
            val incomingCount = t.messages.count { !resolveIsMe(it.sender, currentUser) }
            editor.putInt(seenKey(currentUser, t.id), incomingCount)
        }
        editor.apply()
    }

    fun markRead(id: String) {
        val idx = threads.indexOfFirst { it.id == id }
        if (idx >= 0 && threads[idx].unreadCount > 0) {
            threads[idx] = threads[idx].copy(unreadCount = 0)
            saveThreads()
        }
    }

    fun startOrOpenChat(contactName: String): ChatThread {
        val clean = contactName.trim().replace(Regex("\\s+"), " ")
        val existing = threads.firstOrNull { it.name.equals(clean, ignoreCase = true) }
        if (existing != null) {
            markRead(existing.id)
            return getThreadById(existing.id) ?: existing
        }
        val initials = buildInitials(clean)
        val now = currentTime()
        val created = ChatThread(
            id = "chat_${System.currentTimeMillis()}",
            name = clean,
            initials = initials,
            lastMessage = "Mulai obrolan dengan $clean",
            lastTime = now,
            unreadCount = 0,
            messages = emptyList()
        )
        threads.add(0, created)
        saveThreads()
        syncThreadToSupabase(created)
        return created
    }

    fun sendMessage(threadId: String, senderName: String, text: String): ChatThread? {
        val idx = threads.indexOfFirst { it.id == threadId }
        if (idx < 0) return null
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return null
        val now = currentTime()
        val msg = ChatMessage(sender = senderName, text = cleanText, time = now, isMe = true)
        val cur = threads[idx]
        val updated = cur.copy(
            lastMessage = "✓✓ $cleanText",
            lastTime = now,
            unreadCount = 0,
            messages = cur.messages + msg
        )
        threads.removeAt(idx)
        threads.add(0, updated)
        saveThreads()

        val cleanSender = senderName.ifBlank { "Warga Babakan 09" }
        val msgId = "msg_${System.currentTimeMillis()}"
        val pendingItem = PendingChatItem(
            id = msgId,
            threadId = threadId,
            sender = cleanSender,
            text = cleanText,
            time = now,
            createdAt = System.currentTimeMillis()
        )
        enqueuePendingMessage(pendingItem)
        if (SupabaseConfig.isConfigured) {
            remoteDataSource.sendDirectOrGroupMessage(threadId, cleanSender, cleanText) { res ->
                when (res) {
                    is DataResult.Success -> {
                        val remaining = loadPendingQueue().filterNot { it.id == msgId }
                        savePendingQueue(remaining)
                    }
                    is DataResult.Error -> Unit
                    is DataResult.Loading -> Unit
                }
            }
        }
        return updated
    }

    private data class PendingChatItem(
        val id: String,
        val threadId: String,
        val sender: String,
        val text: String,
        val time: String,
        val createdAt: Long
    )

    private fun loadPendingQueue(): MutableList<PendingChatItem> {
        val list = mutableListOf<PendingChatItem>()
        val raw = prefs.getString("pending_messages_json", null) ?: return list
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id = o.optString("id").trim()
                val threadId = o.optString("threadId").trim()
                val text = o.optString("text")
                if (id.isNotEmpty() && threadId.isNotEmpty() && text.isNotEmpty()) {
                    list.add(
                        PendingChatItem(
                            id = id,
                            threadId = threadId,
                            sender = o.optString("sender", "Warga Babakan 09"),
                            text = text,
                            time = o.optString("time", currentTime()),
                            createdAt = o.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                }
            }
        }
        return list
    }

    private fun savePendingQueue(list: List<PendingChatItem>) {
        val arr = JSONArray()
        for (item in list) {
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("threadId", item.threadId)
                    .put("sender", item.sender)
                    .put("text", item.text)
                    .put("time", item.time)
                    .put("createdAt", item.createdAt)
            )
        }
        prefs.edit().putString("pending_messages_json", arr.toString()).apply()
    }

    private fun enqueuePendingMessage(item: PendingChatItem) {
        val queue = loadPendingQueue()
        if (queue.none { it.id == item.id }) {
            queue.add(item)
            savePendingQueue(queue)
        }
    }

    fun getPendingCount(): Int = loadPendingQueue().size

fun hasPendingMessages(threadId: String? = null): Boolean {
        val queue = loadPendingQueue()
        if (queue.isEmpty()) return false
        if (threadId.isNullOrBlank()) return true
        return queue.any { it.threadId == threadId }
    }

    private fun isMessagePending(threadId: String, msg: ChatMessage): Boolean {
        val queue = loadPendingQueue()
        if (queue.isEmpty()) return false
        val cleanSender = msg.sender.trim().removePrefix("@").lowercase(Locale.getDefault())
        return queue.any { q ->
            q.threadId == threadId &&
                q.text == msg.text &&
                q.time == msg.time &&
                (q.sender.trim().removePrefix("@").lowercase(Locale.getDefault()) == cleanSender || msg.sender == "Saya")
        }
    }

    fun flushPendingMessages(
        currentUser: String = "Saya",
        onComplete: ((sentCount: Int, remainingCount: Int) -> Unit)? = null
    ) {
        if (!flushInProgress.compareAndSet(false, true)) return
        val queue = loadPendingQueue()
        if (queue.isEmpty()) {
            flushInProgress.set(false)
            onComplete?.invoke(0, 0)
            return
        }
        val client = SupabaseClientProvider.createClientOrNull()
        if (!SupabaseConfig.isConfigured || client == null) {
            flushInProgress.set(false)
            onComplete?.invoke(0, queue.size)
            return
        }
        scope.launch {
            try {
            var sentCount = 0
            val stillPending = mutableListOf<PendingChatItem>()
            for (item in queue) {
                val uploaded = runCatching {
                    val row = SupabaseChatMessageRow(
                        id = item.id,
                        threadId = item.threadId,
                        sender = item.sender,
                        text = item.text,
                        time = item.time,
                        createdAt = item.createdAt
                    )
                    client.from("chat_messages").upsert(row)
                    client.from("chat_threads").update({
                        set("last_message", item.text)
                        set("last_time", item.time)
                    }) {
                        filter { eq("id", item.threadId) }
                    }
                    true
                }.getOrDefault(false)
                if (uploaded) {
                    sentCount++
                } else {
                    stillPending.add(item)
                }
            }
            savePendingQueue(stillPending)
            if (sentCount > 0) {
                refreshFromRemote(currentUser) {
                    onComplete?.invoke(sentCount, stillPending.size)
                }
            } else {
                onComplete?.invoke(0, stillPending.size)
            }
            } finally {
                flushInProgress.set(false)
            }
        }
    }

    fun markUnread(id: String) {
        val idx = threads.indexOfFirst { it.id == id }
        if (idx >= 0) {
            val cur = threads[idx]
            val nextUnread = if (cur.unreadCount > 0) cur.unreadCount else 1
            threads[idx] = cur.copy(unreadCount = nextUnread)
            saveThreads()
        }
    }

    fun deleteThread(id: String) {
        val removed = threads.removeAll { it.id == id }
        if (removed) {
            saveThreads()
            if (SupabaseConfig.isConfigured) {
                val client = SupabaseClientProvider.createClientOrNull()
                if (client != null) {
                    scope.launch {
                        runCatching {
                            client.from("chat_messages").delete { filter { eq("thread_id", id) } }
                            client.from("chat_threads").delete { filter { eq("id", id) } }
                        }
                    }
                }
            }
        }
    }

    fun deleteMessage(threadId: String, index: Int): ChatThread? {
        val idx = threads.indexOfFirst { it.id == threadId }
        if (idx < 0) return null
        val cur = threads[idx]
        if (index !in cur.messages.indices) return cur
        val nextMsgs = cur.messages.toMutableList().apply { removeAt(index) }
        val lastMsg = nextMsgs.lastOrNull()
        val updated = cur.copy(
            lastMessage = lastMsg?.text ?: "Belum ada pesan",
            lastTime = lastMsg?.time ?: cur.lastTime,
            messages = nextMsgs
        )
        threads[idx] = updated
        saveThreads()
        return updated
    }

    private fun syncThreadToSupabase(thread: ChatThread) {
        if (!SupabaseConfig.isConfigured) return
        val client = SupabaseClientProvider.createClientOrNull() ?: return
        scope.launch {
            runCatching {
                client.from("chat_threads").upsert(
                    SupabaseChatThreadRow(
                        id = thread.id,
                        name = thread.name,
                        initials = thread.initials,
                        lastMessage = thread.lastMessage.removePrefix("✓✓ ").trim(),
                        lastTime = thread.lastTime,
                        unreadCount = thread.unreadCount
                    )
                )
            }
        }
    }

    private fun buildInitials(name: String): String =
        name.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercaseChar().toString() }
            .ifBlank { "W9" }

    private fun currentTime(): String = SimpleDateFormat("HH.mm", Locale.getDefault()).format(Date())

    private fun loadThreads() {
        val raw = prefs.getString("threads_json", null)
        if (raw.isNullOrBlank()) {
            threads.clear()
            threads.addAll(defaultThreads())
            saveThreads()
            return
        }
        runCatching {
            val arr = JSONArray(raw)
            val parsed = mutableListOf<ChatThread>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val threadId = o.optString("id").trim()
                if (threadId.isEmpty()) continue
                val mArr = o.optJSONArray("messages") ?: JSONArray()
                val msgs = mutableListOf<ChatMessage>()
                for (j in 0 until mArr.length()) {
                    val mo = mArr.getJSONObject(j)
                    val msgCreatedAt = mo.optLong("createdAt", 0L)
                    msgs.add(
                        ChatMessage(
                            sender = mo.optString("sender"),
                            text = mo.optString("text"),
                            time = mo.optString("time"),
                            isMe = mo.optBoolean("isMe"),
                            dateLabel = formatChatDateLabel(msgCreatedAt)
                        )
                    )
                }
                parsed.add(
                    ChatThread(
                        id = threadId,
                        name = o.optString("name", "Warga RW 09"),
                        initials = o.optString("initials", "W9"),
                        lastMessage = o.optString("lastMessage", "").removePrefix("✓✓ ").trim(),
                        lastTime = o.optString("lastTime", "16.00"),
                        unreadCount = o.optInt("unreadCount", 0),
                        messages = msgs
                    )
                )
            }
            threads.clear()
            threads.addAll(parsed)
        }.onFailure {
            threads.clear()
            threads.addAll(defaultThreads())
        }
    }

    private fun saveThreads() {
        val arr = JSONArray()
        for (t in threads) {
            val mArr = JSONArray()
            for (m in t.messages) {
                mArr.put(JSONObject().put("sender", m.sender).put("text", m.text).put("time", m.time).put("isMe", m.isMe))
            }
            arr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("name", t.name)
                    .put("initials", t.initials)
                    .put("lastMessage", t.lastMessage)
                    .put("lastTime", t.lastTime)
                    .put("unreadCount", t.unreadCount)
                    .put("messages", mArr)
            )
        }
        prefs.edit().putString("threads_json", arr.toString()).apply()
    }
}
