package com.adiessetiawan.babakan09.feed

import java.util.UUID

enum class PostCategory(val label: String) {
    ALL("Semua"),
    ANNOUNCEMENT("Pengumuman"),
    EVENT("Kegiatan"),
    MARKET("Lapak")
}

data class CommentReply(
    val id: String,
    val author: String,
    val text: String,
    val timeAgo: String = "baru saja",
    val likes: Int = 0,
    val likedByMe: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

data class FeedComment(
    val id: String = UUID.randomUUID().toString(),
    val author: String,
    val text: String,
    val timeAgo: String = "1 jam",
    val likes: Int = 0,
    val likedByMe: Boolean = false,
    val replies: List<CommentReply> = emptyList(),
    val createdAt: Long = System.currentTimeMillis()
)

data class FeedPost(
    val id: String,
    val author: String,
    val category: PostCategory,
    val body: String,
    val likes: Int = 0,
    val likedByMe: Boolean = false,
    val comments: List<FeedComment> = emptyList(),
    val imagePath: String? = null,
    val imageUrl: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val isSynced: Boolean = true
)
