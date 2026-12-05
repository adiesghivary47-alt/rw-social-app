package com.adiessetiawan.babakan09.network

import com.adiessetiawan.babakan09.core.supabase.SupabaseClientProvider
import com.adiessetiawan.babakan09.core.supabase.SupabaseConfig
import com.adiessetiawan.babakan09.feed.ChatMessage
import com.adiessetiawan.babakan09.feed.ChatThread
import com.adiessetiawan.babakan09.feed.FeedComment
import com.adiessetiawan.babakan09.feed.FeedPost
import com.adiessetiawan.babakan09.feed.PostCategory
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.storage.storage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class SupabaseFeedPostRow(
    val id: String,
    val author: String,
    val category: String = PostCategory.ANNOUNCEMENT.name,
    val body: String,
    val likes: Int = 0,
    @SerialName("image_url") val imageUrl: String? = null,
    @SerialName("created_at") val createdAt: Long = System.currentTimeMillis()
)

@Serializable
data class SupabaseFeedCommentRow(
    val id: String,
    @SerialName("post_id") val postId: String,
    val author: String,
    val text: String,
    @SerialName("time_ago") val timeAgo: String = "baru saja",
    val likes: Int = 0,
    @SerialName("created_at") val createdAt: Long = System.currentTimeMillis()
)

@Serializable
data class SupabaseChatThreadRow(
    val id: String,
    val name: String,
    val initials: String,
    @SerialName("last_message") val lastMessage: String = "",
    @SerialName("last_time") val lastTime: String = "",
    @SerialName("unread_count") val unreadCount: Int = 0
)

@Serializable
data class SupabaseChatMessageRow(
    val id: String,
    @SerialName("thread_id") val threadId: String,
    val sender: String,
    val text: String,
    val time: String,
    @SerialName("created_at") val createdAt: Long = System.currentTimeMillis()
)

class SupabaseFeedDataSource(
    private val bucketName: String = "post-images"
) : FeedDataSource {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun fetchPosts(
        category: PostCategory,
        onResult: (DataResult<List<FeedPost>>) -> Unit
    ) {
        onResult(DataResult.Loading)
        val client = SupabaseClientProvider.createClientOrNull()
        if (!SupabaseConfig.isConfigured || client == null) {
            onResult(DataResult.Error("Supabase belum dikonfigurasi"))
            return
        }
        scope.launch {
            runCatching {
                val postRows = client.from("feed_posts")
                    .select {
                        if (category != PostCategory.ALL) {
                            filter { eq("category", category.name) }
                        }
                        order("created_at", Order.DESCENDING)
                    }
                    .decodeList<SupabaseFeedPostRow>()

                val commentRows = runCatching {
                    client.from("feed_comments")
                        .select { order("created_at", Order.ASCENDING) }
                        .decodeList<SupabaseFeedCommentRow>()
                }.getOrDefault(emptyList())

                val commentsByPost = commentRows.groupBy { it.postId }
                postRows.map { row ->
                    val cat = runCatching { PostCategory.valueOf(row.category) }
                        .getOrDefault(PostCategory.ANNOUNCEMENT)
                    val mappedComments = commentsByPost[row.id].orEmpty().map { c ->
                        FeedComment(
                            id = c.id,
                            author = c.author,
                            text = c.text,
                            timeAgo = c.timeAgo,
                            likes = c.likes,
                            createdAt = c.createdAt
                        )
                    }
                    FeedPost(
                        id = row.id,
                        author = row.author,
                        category = cat,
                        body = row.body,
                        likes = row.likes,
                        likedByMe = false,
                        comments = mappedComments,
                        imagePath = null,
                        imageUrl = row.imageUrl,
                        createdAt = row.createdAt,
                        isSynced = true
                    )
                }
            }.onSuccess { posts ->
                onResult(DataResult.Success(posts, fromCache = false))
            }.onFailure { err ->
                onResult(DataResult.Error(err.message ?: "Gagal memuat feed dari Supabase", cause = err))
            }
        }
    }

    override fun publishPost(post: FeedPost, onResult: (DataResult<FeedPost>) -> Unit) {
        onResult(DataResult.Loading)
        val client = SupabaseClientProvider.createClientOrNull()
        if (!SupabaseConfig.isConfigured || client == null) {
            onResult(DataResult.Error("Supabase belum dikonfigurasi"))
            return
        }
        scope.launch {
            runCatching {
                var resolvedImageUrl = post.imageUrl
                val localPath = post.imagePath
                if (resolvedImageUrl.isNullOrBlank() && !localPath.isNullOrBlank()) {
                    val file = File(localPath)
                    if (file.exists() && file.length() > 0L) {
                        val objectPath = "posts/${post.id}_${file.name}"
                        val bucket = client.storage.from(bucketName)
                        bucket.upload(objectPath, file.readBytes()) {
                            upsert = true
                        }
                        resolvedImageUrl = bucket.publicUrl(objectPath)
                    }
                }

                val row = SupabaseFeedPostRow(
                    id = post.id,
                    author = post.author,
                    category = post.category.name,
                    body = post.body,
                    likes = post.likes,
                    imageUrl = resolvedImageUrl,
                    createdAt = post.createdAt
                )
                client.from("feed_posts").upsert(row)
                post.copy(imageUrl = resolvedImageUrl, isSynced = true)
            }.onSuccess { syncedPost ->
                onResult(DataResult.Success(syncedPost, fromCache = false))
            }.onFailure { err ->
                onResult(DataResult.Error(err.message ?: "Gagal menerbitkan postingan ke Supabase", cause = err))
            }
        }
    }

    override fun toggleLike(
        postId: String,
        username: String,
        onResult: (DataResult<FeedPost>) -> Unit
    ) {
        val client = SupabaseClientProvider.createClientOrNull()
        if (!SupabaseConfig.isConfigured || client == null) {
            onResult(DataResult.Error("Supabase belum dikonfigurasi"))
            return
        }
        scope.launch {
            runCatching {
                val existing = client.from("feed_posts")
                    .select { filter { eq("id", postId) } }
                    .decodeSingleOrNull<SupabaseFeedPostRow>()
                    ?: error("Postingan tidak ditemukan di Supabase")

                val nextLikes = existing.likes + 1
                client.from("feed_posts").update({
                    set("likes", nextLikes)
                }) {
                    filter { eq("id", postId) }
                }

                val cat = runCatching { PostCategory.valueOf(existing.category) }
                    .getOrDefault(PostCategory.ANNOUNCEMENT)
                FeedPost(
                    id = existing.id,
                    author = existing.author,
                    category = cat,
                    body = existing.body,
                    likes = nextLikes,
                    likedByMe = true,
                    imageUrl = existing.imageUrl,
                    createdAt = existing.createdAt,
                    isSynced = true
                )
            }.onSuccess { updated ->
                onResult(DataResult.Success(updated, fromCache = false))
            }.onFailure { err ->
                onResult(DataResult.Error(err.message ?: "Gagal memperbarui suka di Supabase", cause = err))
            }
        }
    }

    override fun addComment(
        postId: String,
        comment: FeedComment,
        onResult: (DataResult<FeedPost>) -> Unit
    ) {
        val client = SupabaseClientProvider.createClientOrNull()
        if (!SupabaseConfig.isConfigured || client == null) {
            onResult(DataResult.Error("Supabase belum dikonfigurasi"))
            return
        }
        scope.launch {
            runCatching {
                val row = SupabaseFeedCommentRow(
                    id = comment.id,
                    postId = postId,
                    author = comment.author,
                    text = comment.text,
                    timeAgo = comment.timeAgo,
                    likes = comment.likes,
                    createdAt = comment.createdAt
                )
                client.from("feed_comments").upsert(row)
                FeedPost(
                    id = postId,
                    author = comment.author,
                    category = PostCategory.ANNOUNCEMENT,
                    body = "",
                    comments = listOf(comment),
                    isSynced = true
                )
            }.onSuccess { placeholder ->
                onResult(DataResult.Success(placeholder, fromCache = false))
            }.onFailure { err ->
                onResult(DataResult.Error(err.message ?: "Gagal mengirim komentar ke Supabase", cause = err))
            }
        }
    }

    override fun deletePost(postId: String, onResult: (DataResult<Boolean>) -> Unit) {
        val client = SupabaseClientProvider.createClientOrNull()
        if (!SupabaseConfig.isConfigured || client == null) {
            onResult(DataResult.Error("Supabase belum dikonfigurasi"))
            return
        }
        scope.launch {
            runCatching {
                client.from("feed_comments").delete { filter { eq("post_id", postId) } }
                client.from("feed_posts").delete { filter { eq("id", postId) } }
                true
            }.onSuccess { deleted ->
                onResult(DataResult.Success(deleted, fromCache = false))
            }.onFailure { err ->
                onResult(DataResult.Error(err.message ?: "Gagal menghapus postingan di Supabase", cause = err))
            }
        }
    }
}

class SupabaseChatDataSource : ChatDataSource {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun syncThreads(username: String, onResult: (DataResult<Unit>) -> Unit) {
        val client = SupabaseClientProvider.createClientOrNull()
        if (!SupabaseConfig.isConfigured || client == null) {
            onResult(DataResult.Error("Supabase belum dikonfigurasi"))
            return
        }
        scope.launch {
            runCatching {
                client.from("chat_threads").select()
                Unit
            }.onSuccess {
                onResult(DataResult.Success(Unit, fromCache = false))
            }.onFailure { err ->
                onResult(DataResult.Error(err.message ?: "Gagal sinkronisasi obrolan", cause = err))
            }
        }
    }

    fun fetchThreadsWithMessages(
        currentUser: String,
        onResult: (DataResult<List<ChatThread>>) -> Unit
    ) {
        val client = SupabaseClientProvider.createClientOrNull()
        if (!SupabaseConfig.isConfigured || client == null) {
            onResult(DataResult.Error("Supabase belum dikonfigurasi"))
            return
        }
        scope.launch {
            runCatching {
                val threadRows = client.from("chat_threads")
                    .select()
                    .decodeList<SupabaseChatThreadRow>()
                val msgRows = runCatching {
                    client.from("chat_messages")
                        .select { order("created_at", Order.ASCENDING) }
                        .decodeList<SupabaseChatMessageRow>()
                }.getOrDefault(emptyList())

                val byThread = msgRows.groupBy { it.threadId }
                threadRows.map { tr ->
                    val msgs = byThread[tr.id].orEmpty().map { m ->
                        ChatMessage(
                            sender = m.sender,
                            text = m.text,
                            time = m.time,
                            isMe = m.sender.equals(currentUser, ignoreCase = true) || m.sender == "Saya"
                        )
                    }
                    ChatThread(
                        id = tr.id,
                        name = tr.name,
                        initials = tr.initials,
                        lastMessage = tr.lastMessage,
                        lastTime = tr.lastTime,
                        unreadCount = tr.unreadCount,
                        messages = msgs
                    )
                }
            }.onSuccess { list ->
                onResult(DataResult.Success(list, fromCache = false))
            }.onFailure { err ->
                onResult(DataResult.Error(err.message ?: "Gagal memuat obrolan dari Supabase", cause = err))
            }
        }
    }

    override fun sendDirectOrGroupMessage(
        threadId: String,
        sender: String,
        message: String,
        onResult: (DataResult<Unit>) -> Unit
    ) {
        val client = SupabaseClientProvider.createClientOrNull()
        if (!SupabaseConfig.isConfigured || client == null) {
            onResult(DataResult.Error("Supabase belum dikonfigurasi"))
            return
        }
        scope.launch {
            runCatching {
                val now = System.currentTimeMillis()
                val timeStr = java.text.SimpleDateFormat("HH.mm", java.util.Locale.getDefault())
                    .format(java.util.Date(now))
                val msgRow = SupabaseChatMessageRow(
                    id = "msg_$now",
                    threadId = threadId,
                    sender = sender,
                    text = message,
                    time = timeStr,
                    createdAt = now
                )
                client.from("chat_messages").insert(msgRow)
                client.from("chat_threads").update({
                    set("last_message", message)
                    set("last_time", timeStr)
                }) {
                    filter { eq("id", threadId) }
                }
                Unit
            }.onSuccess {
                onResult(DataResult.Success(Unit, fromCache = false))
            }.onFailure { err ->
                onResult(DataResult.Error(err.message ?: "Gagal mengirim pesan ke Supabase", cause = err))
            }
        }
    }
}
