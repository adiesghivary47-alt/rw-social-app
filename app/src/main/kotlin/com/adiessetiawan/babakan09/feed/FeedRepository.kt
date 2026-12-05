package com.adiessetiawan.babakan09.feed

import android.content.Context
import com.adiessetiawan.babakan09.network.AppSyncConfig
import com.adiessetiawan.babakan09.network.DataResult
import com.adiessetiawan.babakan09.network.FeedDataSource
import com.adiessetiawan.babakan09.network.SupabaseFeedDataSource
import org.json.JSONArray
import org.json.JSONObject

class FeedRepository(
    context: Context? = null,
    private val remoteDataSource: FeedDataSource = SupabaseFeedDataSource()
) {
    private val prefs = context?.applicationContext?.getSharedPreferences("babakan09_feed_store", Context.MODE_PRIVATE)
    private val actorId: String by lazy {
        val existing = prefs?.getString("sync_actor_id", null)
        if (!existing.isNullOrBlank()) existing
        else {
            val generated = "warga_" + java.util.UUID.randomUUID().toString().take(8)
            prefs?.edit()?.putString("sync_actor_id", generated)?.apply()
            generated
        }
    }
    private val posts = mutableListOf<FeedPost>()

    init {
        loadPosts()
    }

    private fun defaultPosts(): List<FeedPost> = listOf(
        FeedPost("1", "Pengurus RW 09", PostCategory.ANNOUNCEMENT, "Kerja bakti lingkungan Babakan 09 dimulai Minggu pukul 07.00 WIB.", 12, false, listOf(FeedComment(author = "Pak Hendra (RT 02)", text = "Siap hadir jam 07.00.")), null),
        FeedPost("2", "Karang Taruna 09", PostCategory.EVENT, "Turnamen voli antar-RT Babakan 09 dibuka pendaftaran hingga Jumat.", 8, false, emptyList(), null),
        FeedPost("3", "Lapak Bu Rina", PostCategory.MARKET, "Tersedia sarapan nasi uduk & gorengan hangat setiap pagi di blok tengah.", 5, false, emptyList(), null)
    )

    fun getPosts(filter: PostCategory = PostCategory.ALL): List<FeedPost> =
        if (filter == PostCategory.ALL) posts.toList() else posts.filter { it.category == filter }

    fun getPostById(postId: String): FeedPost? = posts.firstOrNull { it.id == postId }

    fun refreshFromRemote(
        filter: PostCategory = PostCategory.ALL,
        onResult: ((DataResult<List<FeedPost>>) -> Unit)? = null
    ) {
        if (!AppSyncConfig.isRemoteEnabled()) {
            onResult?.invoke(DataResult.Success(getPosts(filter), fromCache = true))
            return
        }
        remoteDataSource.fetchPosts(filter) { result ->
            when (result) {
                is DataResult.Success -> {
                    val localById = posts.associateBy { it.id }
                    val merged = result.data.map { remotePost ->
                        val local = localById[remotePost.id]
                        remotePost.copy(
                            imagePath = local?.imagePath ?: remotePost.imagePath
                        )
                    }
                    if (merged.isNotEmpty() || posts.isEmpty()) {
                        posts.clear()
                        posts.addAll(merged)
                        savePosts()
                    }
                    onResult?.invoke(DataResult.Success(getPosts(filter), fromCache = false))
                }
                is DataResult.Error -> {
                    val localFallback = getPosts(filter)
                    if (localFallback.isNotEmpty()) {
                        onResult?.invoke(DataResult.Success(localFallback, fromCache = true))
                    } else {
                        onResult?.invoke(DataResult.Error(result.message, cause = result.cause))
                    }
                }
                is DataResult.Loading -> {
                    onResult?.invoke(DataResult.Loading)
                }
            }
        }
    }

    private fun syncPostCreated(post: FeedPost) {
        if (!AppSyncConfig.isRemoteEnabled()) return
        remoteDataSource.publishPost(post) { result ->
            if (result is DataResult.Success) {
                val idx = posts.indexOfFirst { it.id == post.id }
                if (idx >= 0) {
                    posts[idx] = result.data.copy(isSynced = true)
                    savePosts()
                }
            }
        }
    }

    private fun syncLikeToggled(postId: String) {
        if (!AppSyncConfig.isRemoteEnabled()) return
        val expectedPost = posts.firstOrNull { it.id == postId } ?: return
        val expectedLiked = expectedPost.likedByMe
        remoteDataSource.toggleLike(postId, actorId) { result ->
            if (result is DataResult.Success) {
                val idx = posts.indexOfFirst { it.id == postId }
                if (idx >= 0) {
                    val localPost = posts[idx]
                    val preservedImage = localPost.imagePath ?: result.data.imagePath
                    val nextLiked = if (localPost.likedByMe != expectedLiked) localPost.likedByMe else result.data.likedByMe
                    val nextLikes = if (localPost.likedByMe != expectedLiked) localPost.likes else result.data.likes
                    posts[idx] = result.data.copy(
                        imagePath = preservedImage,
                        likes = nextLikes,
                        likedByMe = nextLiked
                    )
                    savePosts()
                }
            }
        }
    }

    private fun syncCommentAdded(postId: String, comment: FeedComment) {
        if (!AppSyncConfig.isRemoteEnabled()) return
        remoteDataSource.addComment(postId, comment) { result ->
            if (result is DataResult.Success) {
                val idx = posts.indexOfFirst { it.id == postId }
                if (idx >= 0) {
                    val localPost = posts[idx]
                    val preservedImage = localPost.imagePath ?: result.data.imagePath
                    posts[idx] = result.data.copy(imagePath = preservedImage)
                    savePosts()
                }
            }
        }
    }

    private fun syncPostDeleted(postId: String) {
        if (!AppSyncConfig.isRemoteEnabled()) return
        remoteDataSource.deletePost(postId) {}
    }


    fun addPost(author: String, category: PostCategory, body: String, imagePath: String? = null): FeedPost? {
        val trimmedBody = body.trim()
        if (trimmedBody.isEmpty()) return null
        val cat = if (category == PostCategory.ALL) PostCategory.ANNOUNCEMENT else category
        val cleanPath = imagePath?.takeIf { it.isNotBlank() }
        val item = FeedPost("post_${System.currentTimeMillis()}", author.ifBlank { "Warga Babakan 09" }, cat, trimmedBody, 0, false, emptyList(), cleanPath)
        posts.add(0, item)
        savePosts()
        syncPostCreated(item)
        return item
    }

    fun toggleLike(postId: String): List<FeedPost> {
        val idx = posts.indexOfFirst { it.id == postId }
        if (idx >= 0) {
            val cur = posts[idx]
            val nextLiked = !cur.likedByMe
            val nextLikes = if (nextLiked) cur.likes + 1 else maxOf(0, cur.likes - 1)
            posts[idx] = cur.copy(likes = nextLikes, likedByMe = nextLiked)
            savePosts()
            syncLikeToggled(postId)
        }
        return posts.toList()
    }


    fun toggleCommentLike(postId: String, commentId: String) {
        val idx = posts.indexOfFirst { it.id == postId }
        if (idx == -1) return
        val updatedComments = posts[idx].comments.map { c ->
            if (c.id != commentId) c
            else {
                val nextLiked = !c.likedByMe
                val nextLikes = if (nextLiked) c.likes + 1 else (c.likes - 1).coerceAtLeast(0)
                c.copy(likedByMe = nextLiked, likes = nextLikes)
            }
        }
        posts[idx] = posts[idx].copy(comments = updatedComments)
        savePosts()
    }

    fun addReply(postId: String, commentId: String, author: String, text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val idx = posts.indexOfFirst { it.id == postId }
        if (idx == -1) return
        val cleanAuthor = author.ifBlank { "Warga Babakan 09" }
        val updatedComments = posts[idx].comments.map { c ->
            if (c.id != commentId) c
            else c.copy(
                replies = c.replies + CommentReply(
                    id = "rep_${System.currentTimeMillis()}",
                    author = cleanAuthor,
                    text = trimmed,
                    timeAgo = "baru saja",
                    likes = 0,
                    likedByMe = false
                )
            )
        }
        posts[idx] = posts[idx].copy(comments = updatedComments)
        savePosts()
    }

    fun addComment(postId: String, author: String, text: String): FeedPost? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val idx = posts.indexOfFirst { it.id == postId }
        if (idx < 0) return null
        val newComment = FeedComment(author = author.ifBlank { "Warga Babakan 09" }, text = trimmed)
        val updated = posts[idx].copy(comments = posts[idx].comments + newComment)
        posts[idx] = updated
        savePosts()
        syncCommentAdded(postId, newComment)
        return updated
    }

    fun deletePost(postId: String): FeedPost? {
        val idx = posts.indexOfFirst { it.id == postId }
        if (idx < 0) return null
        val removed = posts.removeAt(idx)
        savePosts()
        syncPostDeleted(postId)
        return removed
    }

    fun deleteComment(postId: String, commentId: String) {
        val idx = posts.indexOfFirst { it.id == postId }
        if (idx < 0) return
        val nextComments = posts[idx].comments.filterNot { it.id == commentId }
        if (nextComments.size == posts[idx].comments.size) return
        posts[idx] = posts[idx].copy(comments = nextComments)
        savePosts()
    }

    private fun loadPosts() {
        val raw = prefs?.getString("posts_json", null)
        if (raw.isNullOrBlank()) {
            posts.clear()
            posts.addAll(defaultPosts())
            savePosts()
            return
        }
        runCatching {
            val arr = JSONArray(raw)
            val list = mutableListOf<FeedPost>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val cat = runCatching { PostCategory.valueOf(o.optString("category")) }.getOrDefault(PostCategory.ANNOUNCEMENT)
                                val comments = parseComments(o.optJSONArray("comments") ?: JSONArray())
                val img = o.optString("imagePath", "").takeIf { it.isNotBlank() }
                val rawId = o.optString("id", "").trim()
                if (rawId.isEmpty()) continue
                list.add(
                    FeedPost(
                        id = rawId,
                        author = o.optString("author", "Warga"),
                        category = cat,
                        body = o.optString("body", ""),
                        likes = o.optInt("likes", 0).coerceAtLeast(0),
                        likedByMe = o.optBoolean("likedByMe", false),
                        comments = comments,
                        imagePath = img
                    )
                )
            }
            posts.clear()
            posts.addAll(list)
        }.onFailure {
            posts.clear()
            posts.addAll(defaultPosts())
        savePosts()
            }
    }

    private fun parseReplies(rArr: JSONArray): List<CommentReply> {
        val replies = mutableListOf<CommentReply>()
        for (k in 0 until rArr.length()) {
            runCatching {
                val ro = rArr.optJSONObject(k) ?: return@runCatching
                replies.add(
                    CommentReply(
                        id = ro.optString("id", java.util.UUID.randomUUID().toString()),
                        author = ro.optString("author", "Warga"),
                        text = ro.optString("text", ""),
                        timeAgo = ro.optString("timeAgo", "baru saja"),
                        likes = ro.optInt("likes", 0),
                        likedByMe = ro.optBoolean("likedByMe", false)
                    )
                )
            }
        }
        return replies
    }

    private fun parseComments(cArr: JSONArray): List<FeedComment> {
        val comments = mutableListOf<FeedComment>()
        for (j in 0 until cArr.length()) {
            runCatching {
                val co = cArr.optJSONObject(j) ?: return@runCatching
                val replies = parseReplies(co.optJSONArray("replies") ?: JSONArray())
                comments.add(
                    FeedComment(
                        id = co.optString("id", java.util.UUID.randomUUID().toString()),
                        author = co.optString("author", "Warga"),
                        text = co.optString("text", ""),
                        timeAgo = co.optString("timeAgo", "1 jam"),
                        likes = co.optInt("likes", 0),
                        likedByMe = co.optBoolean("likedByMe", false),
                        replies = replies
                    )
                )
            }
        }
        return comments
    }

    private fun savePosts() {
        runCatching {
        val arr = JSONArray()
        for (p in posts) {
            val cArr = JSONArray()
            for (c in p.comments) {
                val rArr = JSONArray()
                for (r in c.replies) {
                    rArr.put(
                        JSONObject()
                            .put("id", r.id)
                            .put("author", r.author)
                            .put("text", r.text)
                            .put("timeAgo", r.timeAgo)
                            .put("likes", r.likes)
                            .put("likedByMe", r.likedByMe)
                    )
                }
                cArr.put(
                    JSONObject()
                        .put("id", c.id)
                        .put("author", c.author)
                        .put("text", c.text)
                        .put("timeAgo", c.timeAgo)
                        .put("likes", c.likes)
                        .put("likedByMe", c.likedByMe)
                        .put("replies", rArr)
                )
            }
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("author", p.author)
                    .put("category", p.category.name)
                    .put("body", p.body)
                    .put("likes", p.likes)
                    .put("likedByMe", p.likedByMe)
                    .put("comments", cArr)
                    .put("imagePath", p.imagePath ?: "")
            )
        }
        prefs?.edit()?.putString("posts_json", arr.toString())?.apply()
        }
    }
}
