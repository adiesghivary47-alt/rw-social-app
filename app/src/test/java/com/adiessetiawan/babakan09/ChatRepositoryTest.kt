package com.adiessetiawan.babakan09

import com.adiessetiawan.babakan09.feed.ChatMessage
import com.adiessetiawan.babakan09.feed.ChatThread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatRepositoryTest {
    @Test
    fun `model ChatThread dan ChatMessage menyimpan status pending dengan benar`() {
        val msg = ChatMessage(sender = "adies", text = "Halo", time = "10.00", isMe = true, isPending = true)
        val thread = ChatThread(id = "t1", name = "Pak RT", initials = "PR", lastMessage = msg.text, lastTime = msg.time, messages = listOf(msg))
        assertEquals(1, thread.messages.size)
        assertTrue(thread.messages.first().isPending)
    }
}
