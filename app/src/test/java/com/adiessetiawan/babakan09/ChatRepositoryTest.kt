package com.adiessetiawan.babakan09

import com.adiessetiawan.babakan09.feed.ChatMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatRepositoryTest {
    @Test
    fun `model ChatMessage menyimpan status pending dengan benar`() {
        val msg = ChatMessage(sender = "adies", text = "Halo", time = "10.00", isMe = true, isPending = true)
        assertEquals("adies", msg.sender)
        assertTrue(msg.isPending)
    }
}
