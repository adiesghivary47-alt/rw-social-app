package com.adiessetiawan.babakan09.network

import com.adiessetiawan.babakan09.feed.FeedComment
import com.adiessetiawan.babakan09.feed.FeedPost
import com.adiessetiawan.babakan09.feed.PostCategory

interface FeedDataSource {
    fun fetchPosts(category: PostCategory = PostCategory.ALL, onResult: (DataResult<List<FeedPost>>) -> Unit)
    fun publishPost(post: FeedPost, onResult: (DataResult<FeedPost>) -> Unit)
    fun toggleLike(postId: String, username: String, onResult: (DataResult<FeedPost>) -> Unit)
    fun addComment(postId: String, comment: FeedComment, onResult: (DataResult<FeedPost>) -> Unit)
    fun deletePost(postId: String, onResult: (DataResult<Boolean>) -> Unit)
}

interface ChatDataSource {
    fun syncThreads(username: String, onResult: (DataResult<Unit>) -> Unit)
    fun sendDirectOrGroupMessage(
        threadId: String,
        sender: String,
        message: String,
        onResult: (DataResult<Unit>) -> Unit
    )
}
