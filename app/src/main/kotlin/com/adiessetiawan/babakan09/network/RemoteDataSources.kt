package com.adiessetiawan.babakan09.network

import com.adiessetiawan.babakan09.feed.FeedComment
import com.adiessetiawan.babakan09.feed.FeedPost
import com.adiessetiawan.babakan09.feed.PostCategory
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

class RemoteFeedDataSource(
    private val timeoutMs: Int = 12_000
) : FeedDataSource {

    private val ioExecutor = Executors.newFixedThreadPool(3)

    override fun fetchPosts(
        category: PostCategory,
        onResult: (DataResult<List<FeedPost>>) -> Unit
    ) {
        onResult(DataResult.Loading)
        if (!AppSyncConfig.isRemoteEnabled()) {
            onResult(DataResult.Error("Mode remote belum aktif (AppSyncConfig belum dikonfigurasi)"))
            return
        }
        ioExecutor.execute {
            runCatching {
                val encodedCat = URLEncoder.encode(category.name, "UTF-8")
                val separator = if (AppSyncConfig.baseUrl.contains("?")) "&" else "?"
                val urlStr = "${AppSyncConfig.baseUrl}${separator}resource=posts&category=$encodedCat"
                val raw = httpGet(urlStr)
                val root = JSONObject(raw)
                if (!root.optBoolean("ok", false)) {
                    error(root.optString("error", "Gagal memuat postingan dari server"))
                }
                val arr = root.optJSONArray("data") ?: JSONArray()
                val posts = parsePostsArray(arr)
                onResult(DataResult.Success(posts, fromCache = false))
            }.onFailure { err ->
                onResult(DataResult.Error(err.message ?: "Gagal mengambil data feed", cause = err))
            }
        }
    }

    override fun publishPost(
        post: FeedPost,
        onResult: (DataResult<FeedPost>) -> Unit
    ) {
        onResult(DataResult.Loading)
        if (!AppSyncConfig.isRemoteEnabled()) {
            onResult(DataResult.Error("Mode remote belum aktif"))
            return
        }
        ioExecutor.execute {
            runCatching {
                val payload = JSONObject().apply {
                    put("action", "create_post")
                    put("post", postToJson(post))
                }
                val raw = httpPostJson(AppSyncConfig.baseUrl, payload.toString())
                val root = JSONObject(raw)
                if (!root.optBoolean("ok", false)) {
                    error(root.optString("error", "Gagal mengirim postingan ke server"))
                }
                val respPost = root.optJSONObject("data")?.let(::jsonToPost) ?: post.copy(isSynced = true)
                onResult(DataResult.Success(respPost, fromCache = false))
            }.onFailure { err ->
                onResult(DataResult.Error(err.message ?: "Gagal mengirim postingan", cause = err))
            }
        }
    }

    override fun toggleLike(
        postId: String,
        username: String,
        onResult: (DataResult<FeedPost>) -> Unit
    ) {
        if (!AppSyncConfig.isRemoteEnabled()) {
            onResult(DataResult.Error("Mode remote belum aktif"))
            return
        }
        ioExecutor.execute {
            runCatching {
                val payload = JSONObject().apply {
                    put("action", "toggle_like")
                    put("postId", postId)
                    put("username", username)
                }
                val raw = httpPostJson(AppSyncConfig.baseUrl, payload.toString())
                val root = JSONObject(raw)
                if (!root.optBoolean("ok", false)) {
                    error(root.optString("error", "Gagal memperbarui status suka"))
                }
                val dataObj = root.optJSONObject("data") ?: error("Data postingan tidak ditemukan")
                onResult(DataResult.Success(jsonToPost(dataObj), fromCache = false))
            }.onFailure { err ->
                onResult(DataResult.Error(err.message ?: "Gagal memperbarui suka", cause = err))
            }
        }
    }

    override fun addComment(
        postId: String,
        comment: FeedComment,
        onResult: (DataResult<FeedPost>) -> Unit
    ) {
        if (!AppSyncConfig.isRemoteEnabled()) {
            onResult(DataResult.Error("Mode remote belum aktif"))
            return
        }
        ioExecutor.execute {
            runCatching {
                val commentObj = JSONObject().apply {
                    put("id", comment.id)
                    put("author", comment.author)
                    put("text", comment.text)
                    put("timeAgo", comment.timeAgo)
                    put("likes", comment.likes)
                    put("likedByMe", comment.likedByMe)
                    put("createdAt", comment.createdAt)
                }
                val payload = JSONObject().apply {
                    put("action", "add_comment")
                    put("postId", postId)
                    put("comment", commentObj)
                }
                val raw = httpPostJson(AppSyncConfig.baseUrl, payload.toString())
                val root = JSONObject(raw)
                if (!root.optBoolean("ok", false)) {
                    error(root.optString("error", "Gagal mengirim komentar"))
                }
                val dataObj = root.optJSONObject("data") ?: error("Data postingan terbaru tidak ditemukan")
                onResult(DataResult.Success(jsonToPost(dataObj), fromCache = false))
            }.onFailure { err ->
                onResult(DataResult.Error(err.message ?: "Gagal mengirim komentar", cause = err))
            }
        }
    }

    override fun deletePost(
        postId: String,
        onResult: (DataResult<Boolean>) -> Unit
    ) {
        if (!AppSyncConfig.isRemoteEnabled()) {
            onResult(DataResult.Error("Mode remote belum aktif"))
            return
        }
        ioExecutor.execute {
            runCatching {
                val payload = JSONObject().apply {
                    put("action", "delete_post")
                    put("postId", postId)
                }
                val raw = httpPostJson(AppSyncConfig.baseUrl, payload.toString())
                val root = JSONObject(raw)
                if (!root.optBoolean("ok", false)) {
                    error(root.optString("error", "Gagal menghapus postingan"))
                }
                onResult(DataResult.Success(true, fromCache = false))
            }.onFailure { err ->
                onResult(DataResult.Error(err.message ?: "Gagal menghapus postingan", cause = err))
            }
        }
    }

    private fun parsePostsArray(arr: JSONArray): List<FeedPost> {
        val out = mutableListOf<FeedPost>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            if (id.isEmpty()) continue
            out.add(jsonToPost(obj))
        }
        return out
    }

    private fun jsonToPost(o: JSONObject): FeedPost {
        val catName = o.optString("category", PostCategory.ANNOUNCEMENT.name)
        val category = runCatching { PostCategory.valueOf(catName) }.getOrDefault(PostCategory.ANNOUNCEMENT)
        val commentsArr = o.optJSONArray("comments") ?: JSONArray()
        val comments = mutableListOf<FeedComment>()
        for (i in 0 until commentsArr.length()) {
            val co = commentsArr.optJSONObject(i) ?: continue
            val cid = co.optString("id", "").trim()
            if (cid.isEmpty()) continue
            comments.add(
                FeedComment(
                    id = cid,
                    author = co.optString("author", "Warga"),
                    text = co.optString("text", ""),
                    timeAgo = co.optString("timeAgo", "baru saja"),
                    likes = co.optInt("likes", 0).coerceAtLeast(0),
                    likedByMe = co.optBoolean("likedByMe", false),
                    createdAt = co.optLong("createdAt", System.currentTimeMillis())
                )
            )
        }
        return FeedPost(
            id = o.optString("id", "").trim(),
            author = o.optString("author", "Warga"),
            category = category,
            body = o.optString("body", ""),
            likes = o.optInt("likes", 0).coerceAtLeast(0),
            likedByMe = o.optBoolean("likedByMe", false),
            comments = comments,
            imagePath = o.optString("imagePath", "").takeIf { it.isNotBlank() },
            imageUrl = o.optString("imageUrl", "").takeIf { it.isNotBlank() },
            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
            isSynced = o.optBoolean("isSynced", true)
        )
    }

    private fun postToJson(post: FeedPost): JSONObject = JSONObject().apply {
        put("id", post.id)
        put("author", post.author)
        put("category", post.category.name)
        put("body", post.body)
        put("likes", post.likes)
        put("likedByMe", post.likedByMe)
        put("imagePath", post.imagePath ?: JSONObject.NULL)
        put("imageUrl", post.imageUrl ?: JSONObject.NULL)
        put("createdAt", post.createdAt)
        put("isSynced", post.isSynced)
    }

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = true
        }
        return readResponse(conn)
    }

    private fun httpPostJson(urlStr: String, bodyJson: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = true
            doOutput = true
            setRequestProperty("Content-Type", "text/plain; charset=utf-8")
        }
        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
            writer.write(bodyJson)
            writer.flush()
        }
        return readResponse(conn)
    }

    private fun readResponse(conn: HttpURLConnection): String {
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use(BufferedReader::readText) }.orEmpty()
            if (code !in 200..299) {
                error("HTTP $code: $text")
            }
            text
        } finally {
            conn.disconnect()
        }
    }
}

class RemoteChatDataSource(
    private val timeoutMs: Int = 12_000
) : ChatDataSource {

    private val ioExecutor = Executors.newCachedThreadPool()

    override fun syncThreads(
        username: String,
        onResult: (DataResult<Unit>) -> Unit
    ) {
        onResult(DataResult.Loading)
        if (!AppSyncConfig.isRemoteEnabled()) {
            onResult(DataResult.Error("Mode remote belum aktif"))
            return
        }
        ioExecutor.execute {
            runCatching {
                val encodedUser = URLEncoder.encode(username, "UTF-8")
                val separator = if (AppSyncConfig.baseUrl.contains("?")) "&" else "?"
                val urlStr = "${AppSyncConfig.baseUrl}${separator}resource=chat&username=$encodedUser"
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = timeoutMs
                    readTimeout = timeoutMs
                    instanceFollowRedirects = true
                }
                try {
                    val code = conn.responseCode
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use(BufferedReader::readText)
                    if (code !in 200..299) error("HTTP $code: $body")
                    val root = JSONObject(body)
                    if (!root.optBoolean("ok", false)) {
                        error(root.optString("error", "Gagal sinkronisasi chat"))
                    }
                    onResult(DataResult.Success(Unit, fromCache = false))
                } finally {
                    conn.disconnect()
                }
            }.onFailure { err ->
                onResult(DataResult.Error(err.message ?: "Gagal sinkronisasi chat", cause = err))
            }
        }
    }

    override fun sendDirectOrGroupMessage(
        threadId: String,
        sender: String,
        message: String,
        onResult: (DataResult<Unit>) -> Unit
    ) {
        if (!AppSyncConfig.isRemoteEnabled()) {
            onResult(DataResult.Error("Mode remote belum aktif"))
            return
        }
        ioExecutor.execute {
            runCatching {
                val payload = JSONObject().apply {
                    put("action", "send_message")
                    put("threadId", threadId)
                    put("sender", sender)
                    put("message", message)
                    put("createdAt", System.currentTimeMillis())
                }
                val conn = (URL(AppSyncConfig.baseUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = timeoutMs
                    readTimeout = timeoutMs
                    instanceFollowRedirects = true
                    doOutput = true
                    setRequestProperty("Content-Type", "text/plain; charset=utf-8")
                }
                try {
                    OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                        writer.write(payload.toString())
                        writer.flush()
                    }
                    val code = conn.responseCode
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use(BufferedReader::readText)
                    if (code !in 200..299) error("HTTP $code: $body")
                    val root = JSONObject(body)
                    if (!root.optBoolean("ok", false)) {
                        error(root.optString("error", "Gagal mengirim pesan"))
                    }
                    onResult(DataResult.Success(Unit, fromCache = false))
                } finally {
                    conn.disconnect()
                }
            }.onFailure { err ->
                onResult(DataResult.Error(err.message ?: "Gagal mengirim pesan", cause = err))
            }
        }
    }
}
