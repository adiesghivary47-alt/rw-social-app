package com.adiessetiawan.babakan09

import com.adiessetiawan.babakan09.feed.ChatRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ChatRepositoryTest {
    @Test
    fun `kirim dan hapus pesan memperbarui thread secara konsisten`() {
        val repo = ChatRepository(null)
        val thread = repo.startOrOpenChat("Pak RT 01")
        val updated = repo.sendMessage(thread.id, "adies", "Halo Pak RT")
        assertNotNull(updated)
        assertEquals(1, updated!!.messages.size)
        val afterDel = repo.deleteMessage(thread.id, 0)
        assertEquals(0, afterDel?.messages?.size)
    }
}
