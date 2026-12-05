package com.adiessetiawan.babakan09.feed

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.view.Gravity
import android.widget.Button
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.adiessetiawan.babakan09.network.OfflineNearbyChatManager
import com.adiessetiawan.babakan09.network.OfflinePeerMessage

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Handler
import android.os.Looper
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.adiessetiawan.babakan09.R
import com.adiessetiawan.babakan09.network.DataResult

class ChatRoomActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_THREAD_ID = "extra_thread_id"
        const val EXTRA_SENDER_NAME = "extra_sender_name"
    }

    private val chatRepo by lazy { ChatRepository(this) }
    private lateinit var rvMessages: RecyclerView
    private lateinit var messageAdapter: ChatMessageAdapter
    private var threadId: String = ""
    private var senderName: String = "warga_babakan09"
    private var replyingToMessage: ChatMessage? = null
    private var tvReplyPreview: TextView? = null
    private val roomPollHandler = Handler(Looper.getMainLooper())
    private val roomPollRunnable = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed) return
            chatRepo.flushPendingMessages(senderName) { sent, _ ->
                if (sent > 0 && !isFinishing && !isDestroyed) {
                    runOnUiThread { renderMessages() }
                }
            }
            syncRoomFromRemote()
            roomPollHandler.postDelayed(this, 4000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_chat_room)

        val root = findViewById<View>(android.R.id.content)
        val header = findViewById<View>(R.id.layoutRoomHeader)
        val inputBar = findViewById<View>(R.id.layoutRoomInput)

        setupWindowInsets(root, header, inputBar)

        threadId = intent.getStringExtra(EXTRA_THREAD_ID).orEmpty().trim()
        senderName = intent.getStringExtra(EXTRA_SENDER_NAME)?.trim().takeUnless { it.isNullOrEmpty() } ?: "warga_babakan09"

        if (threadId.isBlank()) {
            finish()
            return
        }

        val thread = chatRepo.getThreadById(threadId, senderName)
        if (thread != null) {
            chatRepo.markRead(thread.id)
        }

        val roomTitleText = thread?.name ?: "Obrolan RW 09"
        val roomInitials = thread?.initials ?: "RW"
        val tvRoomTitle = findViewById<TextView>(R.id.tvRoomTitle)
        val tvRoomAvatar = findViewById<TextView>(R.id.tvRoomAvatar)
        tvRoomTitle.text = roomTitleText
        tvRoomAvatar.text = roomInitials

        val openPeerInfo = View.OnClickListener {
            showPeerProfileDialog(
                peerName = roomTitleText,
                initials = roomInitials,
                threadIdValue = thread?.id ?: threadId
            )
        }
        tvRoomTitle.setOnClickListener(openPeerInfo)
        tvRoomAvatar.setOnClickListener(openPeerInfo)
        (header.parent as? ViewGroup)?.let { hParent ->
            val hIdx = hParent.indexOfChild(header)
            if (hIdx >= 0) {
                hParent.addView(createOfflineMeshBar(), hIdx + 1)
            }
        }

        findViewById<View>(R.id.btnRoomBack).setOnClickListener { finish() }

        rvMessages = findViewById(R.id.rvRoomMessages)
        rvMessages.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        messageAdapter = ChatMessageAdapter(emptyList()) { index, msg ->
            showMessageOptionsDialog(index, msg)
            true
        }
        rvMessages.adapter = messageAdapter
        renderMessages()

        val etMessage = findViewById<EditText>(R.id.etRoomMessage)
        val btnQuickToneRoom = TextView(this).apply {
            text = "⚡"
            contentDescription = "Nada Singkat"
            textSize = 15f
            gravity = android.view.Gravity.CENTER
            setTextColor(android.graphics.Color.parseColor("#6EE7A3"))
            setBackgroundResource(R.drawable.bg_wa_search_pill)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(44)).apply {
                marginStart = dp(6)
            }
            setOnClickListener {
                showQuickToneDialogForChat(etMessage)
            }
        }
        (etMessage.parent as? ViewGroup)?.let { inputParent ->
            val idx = inputParent.indexOfChild(etMessage)
            if (idx >= 0) {
                if (etMessage.layoutParams is LinearLayout.LayoutParams) {
                    val lp = etMessage.layoutParams as LinearLayout.LayoutParams
                    lp.width = 0
                    lp.weight = 1f
                    etMessage.layoutParams = lp
                }
                inputParent.addView(btnQuickToneRoom, idx + 1)
            }
        }
        val replyBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setBackgroundColor(android.graphics.Color.parseColor("#1D2722"))
            setPadding(dp(12), dp(8), dp(12), dp(8))
            visibility = View.GONE
        }
        val tvReplyText = TextView(this).apply {
            textSize = 12f
            setTextColor(android.graphics.Color.parseColor("#D5E2DA"))
            maxLines = 2
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnCancelReply = TextView(this).apply {
            text = "✕"
            textSize = 15f
            setTextColor(android.graphics.Color.parseColor("#9EB3A7"))
            setPadding(dp(10), dp(2), dp(4), dp(2))
            setOnClickListener {
                replyingToMessage = null
                tvReplyPreview?.text = ""
                replyBar.visibility = View.GONE
            }
        }
        replyBar.addView(tvReplyText)
        replyBar.addView(btnCancelReply)
        tvReplyPreview = tvReplyText

        (inputBar as? ViewGroup)?.let { parentGroup ->
            val outerParent = inputBar.parent as? ViewGroup
            val idxInParent = outerParent?.indexOfChild(inputBar) ?: -1
            if (outerParent != null && idxInParent >= 0) {
                outerParent.addView(replyBar, idxInParent)
            } else if (parentGroup is LinearLayout) {
                parentGroup.addView(replyBar, 0)
            }
        }

        fun clearReplyState() {
            replyingToMessage = null
            tvReplyPreview?.text = ""
            replyBar.visibility = View.GONE
        }

        fun submitCurrentMessage() {
            val rawTxt = etMessage.text.toString().trim()
            if (rawTxt.isNotEmpty() && threadId.isNotEmpty()) {
                val target = replyingToMessage
                val finalText = if (target != null) {
                    val cleanSnippet = target.text
                        .lines()
                        .lastOrNull { !it.startsWith("↩ ") && !it.startsWith("──────────") }
                        ?.trim()
                        .orEmpty()
                        .ifEmpty { target.text }
                        .replace(Regex("\\s+"), " ")
                        .take(80)
                    "[Balasan ke ${target.sender}: \"$cleanSnippet\"]\n$rawTxt"
                } else {
                    rawTxt
                }
                val sentOffline = sendViaOfflineNearbyIfConnected(finalText)
                if (!sentOffline) {
                    chatRepo.sendMessage(threadId, senderName, finalText)
                }
                etMessage.setText("")
                clearReplyState()
                renderMessages()
                syncRoomFromRemote()
            }
        }
        etMessage.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submitCurrentMessage()
                true
            } else {
                false
            }
        }
        findViewById<View>(R.id.btnRoomSend).setOnClickListener {
            submitCurrentMessage()
        }
    }

    private fun setupWindowInsets(root: View, header: View, inputBar: View) {
        val pad8 = dp(8)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            header.setPadding(header.paddingLeft, sysBars.top + pad8, header.paddingRight, pad8)
            val bottomPad = maxOf(sysBars.bottom, ime.bottom)
            inputBar.setPadding(inputBar.paddingLeft, pad8, inputBar.paddingRight, bottomPad + pad8)
            insets
        }
    }

    private fun showPeerProfileDialog(peerName: String, initials: String, threadIdValue: String) {
        val profilePrefs = getSharedPreferences("babakan09_profile", MODE_PRIVATE)
        val cleanKey = peerName.trim().removePrefix("@").lowercase()
        val savedDisplay = if (cleanKey.isNotEmpty()) profilePrefs.getString("display_$cleanKey", null)?.trim().orEmpty() else ""
        val savedRt = if (cleanKey.isNotEmpty()) profilePrefs.getString("rt_$cleanKey", null)?.trim().orEmpty() else ""
        val savedBio = if (cleanKey.isNotEmpty()) profilePrefs.getString("bio_$cleanKey", null)?.trim().orEmpty() else ""

        val titleShown = if (savedDisplay.isNotEmpty()) savedDisplay else peerName
        val regionShown = if (savedRt.isNotEmpty()) savedRt else "Warga RW 09 • Babakan"
        val bioShown = if (savedBio.isNotEmpty()) savedBio else "Anggota komunitas warga Babakan 09."
        val msgCount = chatRepo.getThreadById(threadIdValue, senderName)?.messages?.size ?: 0

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(8))
        }

        val tvBadge = TextView(this).apply {
            text = "[$initials] $titleShown"
            textSize = 17f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(android.graphics.Color.parseColor("#FFFFFF"))
        }

        val tvRegion = TextView(this).apply {
            text = regionShown
            textSize = 13f
            setTextColor(android.graphics.Color.parseColor("#25D366"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(4)
            }
        }

        val tvBio = TextView(this).apply {
            text = bioShown
            textSize = 13f
            setTextColor(android.graphics.Color.parseColor("#D5E2DA"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
            }
        }

        val tvMeta = TextView(this).apply {
            text = "Pesan tersimpan di obrolan ini: $msgCount"
            textSize = 12f
            setTextColor(android.graphics.Color.parseColor("#9EB3A7"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
            }
        }

        box.addView(tvBadge)
        box.addView(tvRegion)
        box.addView(tvBio)
        box.addView(tvMeta)

        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Info Profil")
            .setView(box)
            .setPositiveButton("Tutup", null)
            .create().also { styleChatDialog(it); it.show() }
    }

    private fun showMessageOptionsDialog(index: Int, msg: ChatMessage) {
        val options = arrayOf("Balas Pesan", "Salin Pesan", "Hapus Pesan")
        AlertDialog.Builder(this)
            .setTitle(msg.sender)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        replyingToMessage = msg
                        val previewSnippet = msg.text
                            .lines()
                            .lastOrNull { !it.startsWith("↩ ") && !it.startsWith("──────────") }
                            ?.trim()
                            .orEmpty()
                            .ifEmpty { msg.text }
                            .replace(Regex("\\s+"), " ")
                            .take(65)
                        tvReplyPreview?.text = "Membalas ${msg.sender}: \"$previewSnippet\""
                        (tvReplyPreview?.parent as? View)?.visibility = View.VISIBLE
                        findViewById<EditText>(R.id.etRoomMessage)?.requestFocus()
                    }
                    1 -> {
                        val cm = getSystemService(ClipboardManager::class.java)
                        cm?.setPrimaryClip(ClipData.newPlainText("Pesan RW 09", msg.text))
                        Toast.makeText(this, "Pesan disalin", Toast.LENGTH_SHORT).show()
                    }
                    2 -> {
                        chatRepo.deleteMessage(threadId, index)
                        renderMessages()
                    }
                }
            }
            .setNegativeButton("Tutup", null)
            .create().also { styleChatDialog(it); it.show() }
    }

    private fun syncRoomFromRemote() {
        if (threadId.isBlank()) return
        chatRepo.refreshFromRemote(senderName) { res ->
            if (res is DataResult.Success && !isFinishing && !isDestroyed) {
                runOnUiThread {
                    chatRepo.getThreadById(threadId, senderName)?.let {
                        chatRepo.markThreadSeen(it.id, senderName)
                    }
                    renderMessages()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        chatRepo.flushPendingMessages(senderName) { sent, _ ->
            if (sent > 0 && !isFinishing && !isDestroyed) {
                runOnUiThread { renderMessages() }
            }
        }
        syncRoomFromRemote()
        roomPollHandler.removeCallbacks(roomPollRunnable)
        roomPollHandler.postDelayed(roomPollRunnable, 4000L)
    }

    override fun onPause() {
        roomPollHandler.removeCallbacks(roomPollRunnable)
        super.onPause()
    }

    override fun onDestroy() {
        offlineNearbyManager?.stopNearbyMesh()
        offlineNearbyManager = null
        offlineMeshActive = false
        super.onDestroy()
    }

    private fun renderMessages() {
        val msgs = chatRepo.getThreadById(threadId, senderName)?.messages.orEmpty()
        messageAdapter.updateMessages(msgs)
        if (msgs.isNotEmpty()) {
            rvMessages.scrollToPosition(msgs.size - 1)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private var offlineNearbyManager: OfflineNearbyChatManager? = null
    private var offlineMeshActive = false
    private var tvOfflineMeshStatus: TextView? = null
    private var btnOfflineMeshToggle: Button? = null
    private val nearbyPermissionReqCode = 9041

    private fun quickTonePrefs() = getSharedPreferences("babakan09_chat_quick_tones", MODE_PRIVATE)

    private fun getQuickToneList(): List<String> {
        val defaults = listOf(
            "Siap, segera meluncur!",
            "Oke, sudah diterima infonya ya.",
            "Terima kasih banyak atas infonya!",
            "Mohon maaf, sedang di jalan / ada kegiatan.",
            "Boleh minta detail waktu dan lokasinya?"
        )
        val custom = quickTonePrefs().getStringSet("custom_tones", emptySet()).orEmpty().toList()
        return (custom + defaults).distinct()
    }

    private fun showQuickToneDialogForChat(targetInput: EditText?) {
        val tones = getQuickToneList()
        val menuLabels = (tones + listOf("+ Tambah Nada Singkat Baru")).toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("⚡ Nada Singkat Perpesanan")
            .setItems(menuLabels) { _, which ->
                if (which < tones.size) {
                    val chosen = tones[which]
                    quickTonePrefs().edit().putString("last_used_tone", chosen).apply()
                    targetInput?.let { et ->
                        et.setText(chosen)
                        et.setSelection(chosen.length)
                        et.requestFocus()
                    }
                } else {
                    showAddQuickToneForChat(targetInput)
                }
            }
            .setNegativeButton("Tutup", null)
            .create().also { styleChatDialog(it); it.show() }
    }

    private fun showAddQuickToneForChat(targetInput: EditText?) {
        val input = EditText(this).apply {
            hint = "Tulis nada singkat baru..."
        }
        AlertDialog.Builder(this)
            .setTitle("＋ Tambah Nada Singkat")
            .setView(input)
            .setPositiveButton("Simpan & Pakai") { _, _ ->
                val text = input.text?.toString()?.trim().orEmpty()
                if (text.isEmpty()) {
                    Toast.makeText(this, "Nada singkat tidak boleh kosong", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val prefs = quickTonePrefs()
                val set = prefs.getStringSet("custom_tones", emptySet()).orEmpty().toMutableSet()
                set.add(text)
                prefs.edit()
                    .putStringSet("custom_tones", set)
                    .putString("last_used_tone", text)
                    .apply()
                targetInput?.let { et ->
                    et.setText(text)
                    et.setSelection(text.length)
                    et.requestFocus()
                }
            }
            .setNegativeButton("Batal", null)
            .create().also { styleChatDialog(it); it.show() }
    }

    private fun createOfflineMeshBar(): LinearLayout {
        val tvStatus = TextView(this).apply {
            text = "● Offline P2P siap (tanpa internet)"
            textSize = 11f
            setTextColor(android.graphics.Color.parseColor("#8FA699"))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        }.also { tvOfflineMeshStatus = it }

        val btnToggle = TextView(this).apply {
            text = "Offline: Off"
            textSize = 11f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(android.graphics.Color.parseColor("#9EB3A7"))
            setBackgroundResource(R.drawable.bg_wa_search_pill)
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }

        btnToggle.setOnClickListener {
            toggleOfflineMesh()
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setBackgroundColor(android.graphics.Color.parseColor("#111915"))
            setPadding(dp(14), dp(5), dp(12), dp(5))
            addView(tvStatus)
            addView(btnToggle)
        }.also {
            tvOfflineMeshStatus = tvStatus
            tvOfflineMeshStatus?.let { statusView ->
                statusView.setTag(btnToggle.id, btnToggle)
            }
        }
    }

    private fun syncOfflineToggleUi(active: Boolean) {
        val statusView = tvOfflineMeshStatus ?: return
        val toggleView = (statusView.parent as? ViewGroup)
            ?.let { parent -> (0 until parent.childCount).map { parent.getChildAt(it) }.filterIsInstance<TextView>().lastOrNull() }
        if (active) {
            toggleView?.text = "Offline: On"
            toggleView?.setTextColor(android.graphics.Color.parseColor("#6EE7A3"))
            statusView.setTextColor(android.graphics.Color.parseColor("#6EE7A3"))
        } else {
            toggleView?.text = "Offline: Off"
            toggleView?.setTextColor(android.graphics.Color.parseColor("#9EB3A7"))
            statusView.setTextColor(android.graphics.Color.parseColor("#8FA699"))
        }
    }

    private fun requiredNearbyPermissions(): Array<String> {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms.add(Manifest.permission.BLUETOOTH_SCAN)
            perms.add(Manifest.permission.BLUETOOTH_ADVERTISE)
            perms.add(Manifest.permission.BLUETOOTH_CONNECT)
            perms.add(Manifest.permission.ACCESS_FINE_LOCATION)
        } else {
            perms.add(Manifest.permission.ACCESS_COARSE_LOCATION)
            perms.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
        return perms.distinct().toTypedArray()
    }

    private fun hasNearbyPermissions(): Boolean {
        return requiredNearbyPermissions().all { p ->
            ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun toggleOfflineMesh() {
        if (offlineMeshActive) {
            offlineNearbyManager?.stopNearbyMesh()
            offlineMeshActive = false
            tvOfflineMeshStatus?.text = "Offline P2P: Nonaktif"
            syncOfflineToggleUi(false)
            return
        }
        if (!hasNearbyPermissions()) {
            tvOfflineMeshStatus?.text = "Meminta izin Bluetooth/Lokasi/Perangkat Sekitar..."
            ActivityCompat.requestPermissions(this, requiredNearbyPermissions(), nearbyPermissionReqCode)
            return
        }
        startOfflineMeshNow()
    }

    private fun startOfflineMeshNow() {
        val mgr = offlineNearbyManager ?: OfflineNearbyChatManager(
            context = applicationContext,
            localUserName = senderName,
            onMessageReceived = { peerMsg: OfflinePeerMessage ->
                runOnUiThread {
                    val targetRoom = if (peerMsg.threadId.isNotBlank()) peerMsg.threadId else threadId
                    chatRepo.sendMessage(targetRoom, peerMsg.senderName, peerMsg.body)
                    renderMessages()
                }
            },
            onStatusChanged = { status: String ->
                runOnUiThread {
                    tvOfflineMeshStatus?.text = status
                }
            },
            onMeshFailed = { msg: String ->
                runOnUiThread {
                    offlineMeshActive = false
                    offlineNearbyManager?.stopNearbyMesh()
                    syncOfflineToggleUi(false)
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                }
            }
        ).also { offlineNearbyManager = it }

        offlineMeshActive = true
        syncOfflineToggleUi(true)
        mgr.startNearbyMesh()
    }

    private fun sendViaOfflineNearbyIfConnected(finalText: String): Boolean {
        val mgr = offlineNearbyManager ?: return false
        if (!offlineMeshActive || mgr.connectedPeerCount() <= 0) return false
        val sent = mgr.sendOfflineMessage(threadId, finalText) ?: return false
        chatRepo.sendMessage(threadId, senderName, sent.body)
        return true
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == nearbyPermissionReqCode) {
            if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                startOfflineMeshNow()
            } else {
                offlineMeshActive = false
                syncOfflineToggleUi(false)
                tvOfflineMeshStatus?.text = "Izin perangkat sekitar belum diizinkan"
                Toast.makeText(this, "Izinkan Bluetooth/Lokasi/Perangkat Sekitar untuk chat offline", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun styleChatDialog(dialog: AlertDialog) {
        val dp = { v: Int -> (v * resources.displayMetrics.density).toInt() }
        dialog.window?.setBackgroundDrawableResource(R.drawable.bg_dialog_dark_card)
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawableResource(R.drawable.bg_dialog_dark_card)
            dialog.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)?.setTextColor(0xFFFFFFFF.toInt())
            val androidTitleId = runCatching { resources.getIdentifier("alertTitle", "id", "android") }.getOrDefault(0)
            if (androidTitleId != 0) {
                dialog.findViewById<TextView>(androidTitleId)?.setTextColor(0xFFFFFFFF.toInt())
            }
            dialog.findViewById<TextView>(android.R.id.message)?.setTextColor(0xFFD1E7DD.toInt())
            dialog.listView?.let { lv ->
                lv.setBackgroundColor(0xFF161D19.toInt())
                lv.post {
                    for (i in 0 until lv.childCount) {
                        (lv.getChildAt(i) as? TextView)?.setTextColor(0xFFF3F7F4.toInt())
                    }
                }
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.apply {
                setTextColor(0xFFFFFFFF.toInt())
                setBackgroundResource(R.drawable.bg_btn_primary_green)
                setPadding(dp(18), dp(8), dp(18), dp(8))
            }
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.apply {
                setTextColor(0xFFC7D8CE.toInt())
                setBackgroundResource(R.drawable.bg_btn_secondary_dark)
                setPadding(dp(16), dp(8), dp(16), dp(8))
            }
        }
    }
}
