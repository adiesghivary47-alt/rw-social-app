package com.adiessetiawan.babakan09

import com.adiessetiawan.babakan09.feed.FeedRepository
import com.adiessetiawan.babakan09.feed.PostCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FeedRepositoryTest {
    @Test
    fun `tambah suka komentar dan hapus postingan bekerja konsisten`() {
        val repo = FeedRepository(null)
        val initialCount = repo.getPosts().size
        val created = repo.addPost("adies", PostCategory.ANNOUNCEMENT, "Kerja bakti besok pagi")
        assertNotNull(created)
        assertEquals(initialCount + 1, repo.getPosts().size)

        repo.toggleLike(created!!.id)
        assertEquals(1, repo.getPostById(created.id)?.likes)

        repo.addComment(created.id, "budi", "Siap hadir!")
        assertEquals(1, repo.getPostById(created.id)?.comments?.size)

        val cId = repo.getPostById(created.id)!!.comments.first().id
        repo.deleteComment(created.id, cId)
        assertEquals(0, repo.getPostById(created.id)?.comments?.size)

        repo.deletePost(created.id)
        assertNull(repo.getPostById(created.id))
    }
}
