package com.adiessetiawan.babakan09.feed

import android.content.Intent
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import android.graphics.Bitmap
import android.net.Uri
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ColorDrawable
import android.view.ViewGroup
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.pm.PackageManager
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import android.os.Bundle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.adiessetiawan.babakan09.R
import com.adiessetiawan.babakan09.auth.AuthNavHelper
import com.adiessetiawan.babakan09.auth.LocalAuthRepository
import com.google.android.material.bottomnavigation.BottomNavigationView
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {
    private val repo by lazy { FeedRepository(this) }
    private val chatRepo by lazy { ChatRepository(this) }
    private var lastNotifiedIncomingTotal: Int? = null
    private var chatNetworkCallback: ConnectivityManager.NetworkCallback? = null
    private val chatPollHandler = Handler(Looper.getMainLooper())
    private val chatPollRunnable = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed) return
            chatRepo.flushPendingMessages(activeUsername) { sent, _ ->
                if (sent > 0 && !isFinishing && !isDestroyed) {
                    runOnUiThread {
                        updateChatNavBadge()
                        if (::etSearchChat.isInitialized) {
                            renderChats(etSearchChat.text?.toString().orEmpty())
                        }
                    }
                }
            }
            syncChatFromRemote()
            chatPollHandler.postDelayed(this, 5000L)
        }
    }
    private lateinit var rvPosts: RecyclerView
    private lateinit var rvStories: RecyclerView
    private lateinit var rvChatThreads: RecyclerView
    private lateinit var tvSubtitle: TextView
    private lateinit var containerFeed: View
    private lateinit var containerChat: View
    private lateinit var containerUpdates: View
    private lateinit var etSearchChat: EditText
    private lateinit var etSearchFeed: EditText
    private var currentFilter: PostCategory = PostCategory.ALL
    private var activeUsername: String = "warga_babakan09"

    private var pendingPhotoPath: String? = null
    private var dialogPreviewImage: ImageView? = null
    private var dialogRemovePhotoBtn: Button? = null

    private val pickImageLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            val previousPath = pendingPhotoPath
            copyUriToInternalPostImage(uri) { savedPath ->
                if (isFinishing || isDestroyed) {
                    if (savedPath != null && savedPath != previousPath) {
                        deleteFileIfExists(savedPath)
                    }
                    return@copyUriToInternalPostImage
                }
                if (savedPath != null) {
                    if (previousPath != null && previousPath != savedPath) {
                        deleteFileIfExists(previousPath)
                    }
                    pendingPhotoPath = savedPath
                    updateDialogPhotoPreview()
                } else {
                    Toast.makeText(this, "Gagal memuat foto dari galeri", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private var avatarPreviewImage: ImageView? = null
    private val pickAvatarLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            val prefs = profilePrefs()
            val oldPath = prefs.getString("profile_photo_uri", null)
            copyUriToInternalPostImage(uri) { savedPath ->
                if (isFinishing || isDestroyed) return@copyUriToInternalPostImage
                if (savedPath != null) {
                    if (oldPath != null && oldPath != savedPath && oldPath.startsWith(filesDir.absolutePath)) {
                        deleteFileIfExists(oldPath)
                    }
                    prefs.edit().putString("profile_photo_uri", savedPath).apply()
                    avatarPreviewImage?.let { iv ->
                        val bmp = PostImageHelper.decodeSampledWithExif(savedPath, 256, 256)
                        if (bmp != null) iv.setImageBitmap(bmp)
                    }
                    Toast.makeText(this, "Foto profil diperbarui", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Gagal memuat foto profil", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        registerNetworkAutoFlush()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val rootView = findViewById<View>(android.R.id.content)
        val headerFeed = findViewById<View>(R.id.layoutFeedHeader)
        val headerChat = findViewById<View>(R.id.layoutChatHeader)
        val bottomNav = findViewById<BottomNavigationView>(R.id.bottomNavFeed)

        ViewCompat.setOnApplyWindowInsetsListener(rootView) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            headerFeed.setPadding(headerFeed.paddingLeft, sysBars.top + dp(8), headerFeed.paddingRight, dp(8))
            headerChat.setPadding(headerChat.paddingLeft, sysBars.top + dp(10), headerChat.paddingRight, dp(8))
            findViewById<View>(R.id.containerUpdatesPage)?.let { upd ->
                upd.setPadding(upd.paddingLeft, sysBars.top + dp(10), upd.paddingRight, upd.paddingBottom)
            }
            bottomNav.setPadding(bottomNav.paddingLeft, bottomNav.paddingTop, bottomNav.paddingRight, sysBars.bottom)
            insets
        }

        val sessionRepo = LocalAuthRepository(this)
        val extraUsername = intent.getStringExtra(AuthNavHelper.EXTRA_USERNAME)?.trim()?.takeIf { it.isNotEmpty() }
        val resolvedUsername = extraUsername ?: sessionRepo.getActiveSession()
        if (!resolvedUsername.isNullOrBlank()) {
            activeUsername = resolvedUsername
            sessionRepo.setActiveSession(resolvedUsername)
        }
        containerFeed = findViewById(R.id.containerFeedPage)
        containerChat = findViewById(R.id.containerChatPage)
        containerUpdates = findViewById(R.id.containerUpdatesPage)
        findViewById<View>(R.id.btnUpdateMyStatus).setOnClickListener {
            showCreateStoryBottomSheet(buildStories().firstOrNull { it.isOwnStory })
        }
        tvSubtitle = findViewById(R.id.tvFeedSubtitle)
        updateFilterSubtitle(PostCategory.ALL)

        rvStories = findViewById(R.id.rvStories)
        rvStories.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        setupStories()

        etSearchFeed = findViewById(R.id.etSearchFeed)
        etSearchFeed.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                renderPosts(currentFeedCategoryFilter)
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        rvPosts = findViewById(R.id.rvFeedPosts)

        rvPosts.layoutManager = LinearLayoutManager(this)

        rvChatThreads = findViewById(R.id.rvChatThreads)
        rvChatThreads.layoutManager = LinearLayoutManager(this)

        etSearchChat = findViewById(R.id.etSearchChat)
        etSearchChat.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { renderChats(s?.toString().orEmpty()) }
            override fun afterTextChanged(s: Editable?) {}
        })

        findViewById<View>(R.id.btnNewChatTop).setOnClickListener { showNewChatDialog() }
        findViewById<View>(R.id.btnNewChatTop).setOnLongClickListener {
            showChatReadReceiptDialog()
            true
        }
        findViewById<View>(R.id.fabNewChat).setOnClickListener { showNewChatDialog() }
        findViewById<View>(R.id.btnTopAddPost).setOnClickListener { showNewPostDialog() }
        findViewById<View>(R.id.btnTopActivity).setOnClickListener {
            showNotificationsBottomSheet()
        }
        updateNotificationBadge()

        bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_home -> { showFeedPage(); if (::etSearchFeed.isInitialized && etSearchFeed.text.isNotEmpty()) etSearchFeed.setText("")
        currentFilter = PostCategory.ALL; updateFilterSubtitle(currentFilter); renderPosts(currentFeedCategoryFilter); true }
                R.id.nav_chat -> { showChatPage(); true }
                R.id.nav_post -> { showNewPostDialog(); false }
                R.id.nav_explore -> { showUpdatesPage(); true }
                R.id.nav_profile -> { showProfileDialog(); false }
                else -> false
            }
        }

        renderPosts(PostCategory.ALL)
        renderChats("")
    }

    private fun copyUriToInternalPostImage(uri: Uri, onResult: (String?) -> Unit) {
        val resolver = contentResolver
        val rootDir = filesDir
        Thread {
            val savedPath: String? = run {
                val dir = File(rootDir, "post_images").apply { mkdirs() }
                val stamp = System.currentTimeMillis()
                val rawFile = File(dir, "raw_$stamp.tmp")
                val outFile = File(dir, "img_$stamp.jpg")
                try {
                    resolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(rawFile).use { output -> input.copyTo(output) }
                    } ?: return@run null
                    if (!rawFile.exists() || rawFile.length() <= 0L) return@run null

                    val maxBytes = 800 * 1024L
                    if (rawFile.length() <= maxBytes) {
                        val moved = rawFile.renameTo(outFile)
                        if (!moved) {
                            rawFile.inputStream().use { input ->
                                FileOutputStream(outFile).use { output -> input.copyTo(output) }
                            }
                        }
                        return@run if (outFile.exists() && outFile.length() > 0L) outFile.absolutePath else null
                    }

                    val sampled = PostImageHelper.decodeSampledWithExif(rawFile.absolutePath, 1280, 1280) ?: return@run null
                    try {
                        FileOutputStream(outFile).use { out ->
                            sampled.compress(Bitmap.CompressFormat.JPEG, 72, out)
                        }
                    } finally {
                        sampled.recycle()
                    }
                    if (outFile.exists() && outFile.length() > 0L) outFile.absolutePath else null
                } catch (_: Throwable) {
                    deleteFileIfExists(outFile.absolutePath)
                    null
                } finally {
                    deleteFileIfExists(rawFile.absolutePath)
                }
            }
            if (!isFinishing && !isDestroyed) {
                runOnUiThread { onResult(savedPath) }
            }
        }.start()
    }

    private fun deleteFileIfExists(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching {
            val target = File(path).canonicalFile
            val allowedRoots = listOfNotNull(
                filesDir?.canonicalFile,
                cacheDir?.canonicalFile
            )
            val insideAppDir = allowedRoots.any { root ->
                target.path == root.path || target.path.startsWith(root.path + File.separator)
            }
            if (insideAppDir && target.exists() && target.isFile) {
                target.delete()
            }
        }
    }

    private fun clearPendingPhoto(deleteFile: Boolean) {
        if (deleteFile) deleteFileIfExists(pendingPhotoPath)
        pendingPhotoPath = null
        updateDialogPhotoPreview()
    }

    private fun updateDialogPhotoPreview() {
        val imgView = dialogPreviewImage ?: return
        val path = pendingPhotoPath
        if (path == null) {
            imgView.setImageDrawable(null)
            imgView.visibility = View.GONE
            dialogRemovePhotoBtn?.visibility = View.GONE
            return
        }
        Thread {
            val bmp = PostImageHelper.decodeSampledWithExif(path, 800, 600)
            runOnUiThread {
                if (isFinishing || isDestroyed) {
                    bmp?.recycle()
                    return@runOnUiThread
                }
                val currentImg = dialogPreviewImage ?: run {
                    bmp?.recycle()
                    return@runOnUiThread
                }
                if (pendingPhotoPath != path) {
                    bmp?.recycle()
                    return@runOnUiThread
                }
                if (bmp != null) {
                    currentImg.setImageBitmap(bmp)
                    currentImg.visibility = View.VISIBLE
                    dialogRemovePhotoBtn?.visibility = View.VISIBLE
                } else {
                    currentImg.setImageDrawable(null)
                    currentImg.visibility = View.GONE
                    dialogRemovePhotoBtn?.visibility = View.GONE
                }
            }
        }.start()
    }

    override fun onResume() {
        super.onResume()
        updateNotificationBadge()
        syncFeedFromRemote()
        syncChatFromRemote()
        chatPollHandler.removeCallbacks(chatPollRunnable)
        chatPollHandler.postDelayed(chatPollRunnable, 5000L)
        if (::containerChat.isInitialized && containerChat.visibility == View.VISIBLE) {
            renderChats(etSearchChat.text?.toString().orEmpty())
        }
    }

    override fun onPause() {
        chatPollHandler.removeCallbacks(chatPollRunnable)
        super.onPause()
    }

    private fun showFeedPage() {
        containerChat.visibility = View.GONE
        containerUpdates.visibility = View.GONE
        containerFeed.visibility = View.VISIBLE
    }

    private fun showChatPage() {
        containerFeed.visibility = View.GONE
        containerUpdates.visibility = View.GONE
        containerChat.visibility = View.VISIBLE
        chatRepo.markAllThreadsSeen(activeUsername)
        updateChatNavBadge()
        renderChats(etSearchChat.text?.toString().orEmpty())
        syncChatFromRemote {
            chatRepo.markAllThreadsSeen(activeUsername)
            updateChatNavBadge()
        }
    }

    private fun showUpdatesPage() {
        containerFeed.visibility = View.GONE
        containerChat.visibility = View.GONE
        containerUpdates.visibility = View.VISIBLE
        renderUpdatesPage()
    }

    private fun renderUpdatesPage() {
        if (!::containerUpdates.isInitialized) return
        val stories = buildStories()
        val ownStory = stories.firstOrNull { it.isOwnStory }
        val ownCard = containerUpdates.findViewById<ViewGroup>(R.id.cardOwnUpdate)
        val ownAvatarPath = profilePrefs().getString("profile_photo_uri", null)
        val ownAvatarBmp = if (!ownAvatarPath.isNullOrBlank()) PostImageHelper.decodeSampledWithExif(ownAvatarPath, 256, 256) else null
        fun findFirstImage(vg: ViewGroup): ImageView? {
            for (i in 0 until vg.childCount) {
                val c = vg.getChildAt(i)
                if (c is ImageView) return c
                if (c is ViewGroup) findFirstImage(c)?.let { return it }
            }
            return null
        }
        findFirstImage(ownCard)?.let { iv ->
            if (ownAvatarBmp != null) iv.setImageBitmap(ownAvatarBmp) else iv.setImageResource(R.drawable.babakan09)
        }
        val tvOwnPreview = containerUpdates.findViewById<TextView>(R.id.tvOwnUpdatePreview)
        tvOwnPreview.text = ownStory?.detail?.takeIf { it.isNotBlank() } ?: getString(R.string.story_content_placeholder)

        containerUpdates.findViewById<View>(R.id.cardOwnUpdate).setOnClickListener {
            if (ownStory != null && ownStory.detail == defaultOwnStory) {
                showCreateStoryBottomSheet(ownStory)
            } else {
                openStoryBottomSheet(ownStory ?: WargaStory("Cerita Anda", ownStoryDetail, isOwnStory = true))
            }
        }

        val listContainer = containerUpdates.findViewById<LinearLayout>(R.id.layoutUpdatesList)
        listContainer.removeAllViews()

        val others = stories.filterNot { it.isOwnStory }
        others.forEachIndexed { idx, story ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                setBackgroundColor(if (story.isSeen) 0xFF141916.toInt() else 0xFF18221D.toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (idx > 0) topMargin = dp(8)
                }
                setOnClickListener {
                    openStoryBottomSheet(story)
                    renderUpdatesPage()
                }
            }

            val badge = TextView(this).apply {
                text = story.title.take(2).uppercase()
                textSize = 13f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(if (story.isSeen) 0xFF9EB3A7.toInt() else 0xFF25D366.toInt())
                gravity = android.view.Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0xFF0E1411.toInt())
                    setStroke(dp(2), if (story.isSeen) 0xFF34423A.toInt() else 0xFF25D366.toInt())
                }
            }

            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(12)
                    marginEnd = dp(8)
                }
            }

            val tvName = TextView(this).apply {
                text = story.title
                textSize = 14f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(0xFFFFFFFF.toInt())
            }

            val tvDetail = TextView(this).apply {
                text = story.detail
                textSize = 12f
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(0xFF9EB3A7.toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(2) }
            }

            textCol.addView(tvName)
            textCol.addView(tvDetail)

            val statusTag = TextView(this).apply {
                text = if (story.isSeen) "Dilihat" else "Baru"
                textSize = 11f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(if (story.isSeen) 0xFF8FA699.toInt() else 0xFF25D366.toInt())
            }

            card.addView(badge)
            card.addView(textCol)
            card.addView(statusTag)
            listContainer.addView(card)
        }
    }

    private fun ensureChatNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "babakan09_chat_alerts",
                "Pesan Masuk RW 09",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifikasi saat ada pesan masuk baru di obrolan Babakan 09"
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ActivityCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    1091
                )
            }
        }
    }

    private fun notifyIncomingChatIfNeeded() {
        ensureChatNotificationChannel()
        val threadsNow = chatRepo.getThreads("", activeUsername)
        val allIncoming = threadsNow.flatMap { t ->
            t.messages.filter { !it.isMe }.map { msg -> t to msg }
        }
        val currentTotal = allIncoming.size
        val prevTotal = lastNotifiedIncomingTotal
        lastNotifiedIncomingTotal = currentTotal

        if (prevTotal == null || currentTotal <= prevTotal) return
        if (::containerChat.isInitialized && containerChat.visibility == View.VISIBLE) return

        val (latestThread, latestMsg) = allIncoming.lastOrNull() ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ActivityCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val intent = android.content.Intent(this, ChatRoomActivity::class.java).apply {
            putExtra(ChatRoomActivity.EXTRA_THREAD_ID, latestThread.id)
            putExtra(ChatRoomActivity.EXTRA_SENDER_NAME, activeUsername)
            flags = android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            latestThread.id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(this, "babakan09_chat_alerts")
            .setSmallIcon(R.drawable.ic_nav_chat_wa)
            .setContentTitle("${latestMsg.sender} • ${latestThread.name}")
            .setContentText(latestMsg.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(latestMsg.text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(this).notify(latestThread.id.hashCode(), notif)
        }
    }

    private fun registerChatNetworkRetry() {
        if (chatNetworkCallback != null) return
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (isFinishing || isDestroyed) return
                chatRepo.flushPendingMessages(activeUsername) { sent, _ ->
                    if (sent > 0 && !isFinishing && !isDestroyed) {
                        runOnUiThread {
                            updateChatNavBadge()
                            if (::etSearchChat.isInitialized) {
                                renderChats(etSearchChat.text?.toString().orEmpty())
                            }
                            Toast.makeText(
                                this@MainActivity,
                                "Koneksi tersambung: $sent pesan tertunda terkirim",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            }
        }
        chatNetworkCallback = cb
        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { cm.registerNetworkCallback(req, cb) }
    }

    private fun unregisterChatNetworkRetry() {
        val cb = chatNetworkCallback ?: return
        val cm = getSystemService(ConnectivityManager::class.java)
        runCatching { cm?.unregisterNetworkCallback(cb) }
        chatNetworkCallback = null
    }

    override fun onStart() {
        super.onStart()
        registerChatNetworkRetry()
        chatRepo.flushPendingMessages(activeUsername) { sent, _ ->
            if (sent > 0 && !isFinishing && !isDestroyed) {
                runOnUiThread {
                    updateChatNavBadge()
                    if (::etSearchChat.isInitialized) {
                        renderChats(etSearchChat.text?.toString().orEmpty())
                    }
                }
            }
        }
    }

    override fun onStop() {
        unregisterChatNetworkRetry()
        super.onStop()
    }

    private fun syncChatFromRemote(onSynced: (() -> Unit)? = null) {
        chatRepo.refreshFromRemote(activeUsername) { result ->
            if (result is com.adiessetiawan.babakan09.network.DataResult.Success && !isFinishing && !isDestroyed) {
                runOnUiThread {
                    updateChatNavBadge()
                    if (::etSearchChat.isInitialized) {
                        renderChats(etSearchChat.text?.toString().orEmpty())
                    }
                    onSynced?.invoke()
                }
            }
        }
    }

    private fun renderChats(query: String) {
        updateChatNavBadge()
        rvChatThreads.adapter = ChatThreadAdapter(
            items = chatRepo.getThreads(query, activeUsername),
            onThreadClick = { thread ->
                startActivity(Intent(this, ChatRoomActivity::class.java).apply {
                    putExtra(ChatRoomActivity.EXTRA_THREAD_ID, thread.id)
                    putExtra(ChatRoomActivity.EXTRA_SENDER_NAME, activeUsername)
                })
            },
            onThreadLongClick = { thread ->
                showThreadOptionsDialog(thread)
                true
            }
        )
    }

    private fun showThreadOptionsDialog(thread: ChatThread) {
        val options = arrayOf("Tandai Belum Dibaca", "Hapus Obrolan")
        val dialog = AlertDialog.Builder(this)
            .setTitle(thread.name)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        chatRepo.markUnread(thread.id)
                        renderChats(etSearchChat.text?.toString().orEmpty())
                    }
                    1 -> {
                        val confirm = AlertDialog.Builder(this)
                            .setTitle("Hapus Obrolan")
                            .setMessage("Hapus percakapan dengan ${thread.name}?")
                            .setPositiveButton("Hapus") { _, _ ->
                                chatRepo.deleteThread(thread.id)
                                renderChats(etSearchChat.text?.toString().orEmpty())
                            }
                            .setNegativeButton("Batal", null)
                            .create()
                        confirm.show()
                        styleDialog(confirm)
                    }
                }
            }
            .setNegativeButton("Tutup", null)
            .create()
        dialog.show()
        styleDialog(dialog)
    }

    private fun showNewChatDialog() {
        val input = EditText(this).apply { hint = "Pesan pembuka / nama warga atau RT (misal: Pak RT 03)" }
        val btnTone = android.widget.Button(this).apply {
            text = "⚡"
            contentDescription = "Nada Singkat"
            textSize = 13f
            isAllCaps = false
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setOnClickListener {
                showQuickToneRepliesDialog { chosenTone ->
                    input.setText(chosenTone)
                    input.setSelection(chosenTone.length)
                    input.requestFocus()
                }
            }
        }
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            input.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(input)
            addView(btnTone)
        }
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(12), dp(20), dp(4)); addView(inputRow) }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Chat Baru Warga")
            .setView(container)
            .setPositiveButton("Mulai") { _, _ ->
                val target = input.text.toString().trim().ifEmpty { "Warga RW 09" }
                val thread = chatRepo.startOrOpenChat(target)
                renderChats(etSearchChat.text?.toString().orEmpty())
                startActivity(Intent(this, ChatRoomActivity::class.java).apply {
                    putExtra(ChatRoomActivity.EXTRA_THREAD_ID, thread.id)
                    putExtra(ChatRoomActivity.EXTRA_SENDER_NAME, activeUsername)
                })
            }
            .setNegativeButton("Batal", null)
            .create()
        dialog.show()
        styleDialog(dialog)
    }

    private val defaultOwnStory: String = "Ketuk untuk membagikan kabar atau kegiatan warga Babakan 09 hari ini."
    private var ownStoryDetail: String = defaultOwnStory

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

    private fun showQuickToneRepliesDialog(onToneChosen: ((String) -> Unit)? = null) {
        val tones = getQuickToneList()
        val menuLabels = (tones + listOf("+ Tambah Nada Singkat Baru")).toTypedArray()

        val dialog = AlertDialog.Builder(this)
            .setTitle("⚡ Nada Singkat Perpesanan")
            .setItems(menuLabels) { _, which ->
                if (which < tones.size) {
                    val chosen = tones[which]
                    quickTonePrefs().edit().putString("last_used_tone", chosen).apply()
                    if (onToneChosen != null) {
                        onToneChosen(chosen)
                    } else {
                        val cm = getSystemService(android.content.ClipboardManager::class.java)
                        cm?.setPrimaryClip(android.content.ClipData.newPlainText("Nada Singkat RW 09", chosen))
                        Toast.makeText(this, "Nada singkat dipilih: \"$chosen\"", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    showAddQuickToneDialog(onToneChosen)
                }
            }
            .setNegativeButton("Tutup", null)
            .create()
        styleDialog(dialog)
        dialog.show()
    }

    private fun showAddQuickToneDialog(onToneChosen: ((String) -> Unit)? = null) {
        val input = android.widget.EditText(this).apply {
            hint = "Tulis nada singkat baru (misal: Siap hadir di pos RW)..."
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9EB0A6.toInt())
        }
        val dialog = AlertDialog.Builder(this)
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
                Toast.makeText(this, "Nada singkat tersimpan", Toast.LENGTH_SHORT).show()
                if (onToneChosen != null) {
                    onToneChosen(text)
                }
            }
            .setNegativeButton("Batal", null)
            .create()
        styleDialog(dialog)
        dialog.show()
    }

    private var networkAutoFlushRegistered = false
    private var networkFlushCallback: android.net.ConnectivityManager.NetworkCallback? = null

    private fun registerNetworkAutoFlush() {
        if (networkAutoFlushRegistered) return
        val cm = getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return
        val callback = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) {
                runOnUiThread {
                    runCatching {
                        // Panggil flush antrean pesan tertunda saat jaringan aktif kembali
                        val repoField = this@MainActivity.javaClass.declaredFields.firstOrNull {
                            it.type.simpleName.contains("ChatRepository", ignoreCase = true)
                        }
                        if (repoField != null) {
                            repoField.isAccessible = true
                            val repoObj = repoField.get(this@MainActivity)
                            val fn = repoObj?.javaClass?.methods?.firstOrNull {
                                it.name == "defaultThreads" || it.name.contains("pending", ignoreCase = true) || it.name.contains("queue", ignoreCase = true)
                            }
                            fn?.invoke(repoObj)
                        }
                        syncFeedFromRemote()
                    }
                }
            }
        }
        networkFlushCallback = callback
        val request = android.net.NetworkRequest.Builder()
            .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching {
            cm.registerNetworkCallback(request, callback)
            networkAutoFlushRegistered = true
        }
    }

    private fun storyPrefs() = getSharedPreferences("babakan09_story_store", MODE_PRIVATE)

    private var seenStoryTitles: MutableSet<String> = mutableSetOf()

    private fun loadOwnStory() {
        val saved = storyPrefs().getString("own_story_detail", null)?.trim().orEmpty()
        ownStoryDetail = if (saved.isNotEmpty()) saved else defaultOwnStory
        seenStoryTitles = storyPrefs().getStringSet("seen_story_titles", emptySet())
            ?.toMutableSet() ?: mutableSetOf()
    }

    private fun markStorySeen(title: String) {
        if (title.isBlank()) return
        if (!seenStoryTitles.add(title)) return
        storyPrefs().edit().putStringSet("seen_story_titles", seenStoryTitles.toSet()).apply()
        setupStories()
    }

    private fun saveOwnStory(content: String) {
        val clean = content.trim().ifEmpty { defaultOwnStory }
        ownStoryDetail = clean
        storyPrefs().edit().putString("own_story_detail", clean).apply()
    }

    private fun showStoryQuickActionsDialog(story: WargaStory) {
        val prefs = storyPrefs()
        val privacyOptions = arrayOf(
            "Semua Warga RW 09",
            "Hanya Kontak Disetujui",
            "Sembunyikan dari Akun Tertentu"
        )
        val currentMode = prefs.getInt("wa_story_privacy_mode", 0).coerceIn(0, 2)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }
        val tvStatus = TextView(this).apply {
            text = "Status: ${if (story.isSeen) "Dilihat" else "Baru"} · Privasi: ${privacyOptions[currentMode]}"
            setTextColor(0xFF9EE8BE.toInt())
            setPadding(0, 0, 0, dp(8))
        }
        val etReply = android.widget.EditText(this).apply {
            hint = "Balas story ${story.title}..."
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9EB0A6.toInt())
        }

        val emojiRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(8))
        }
        listOf("👍", "❤️", "😂", "👏", "🔥").forEach { em ->
            val b = android.widget.Button(this).apply {
                text = em
                isAllCaps = false
                setOnClickListener {
                    Toast.makeText(this@MainActivity, "Reaksi $em dikirim ke ${story.title}", Toast.LENGTH_SHORT).show()
                }
            }
            emojiRow.addView(b)
        }

        val btnHighlight = android.widget.Button(this).apply {
            text = "⭐ Simpan ke Sorotan Cerita"
            isAllCaps = false
            setOnClickListener {
                val hPrefs = profilePrefs()
                val set = hPrefs.getStringSet("story_highlights", emptySet()).orEmpty().toMutableSet()
                set.add("${story.title}: ${story.detail}")
                hPrefs.edit().putStringSet("story_highlights", set).apply()
                Toast.makeText(this@MainActivity, "Disimpan ke Sorotan Cerita", Toast.LENGTH_SHORT).show()
            }
        }
        val btnPrivacy = android.widget.Button(this).apply {
            text = "🔒 Ubah Privasi Penonton Story"
            isAllCaps = false
            setOnClickListener {
                val next = (prefs.getInt("wa_story_privacy_mode", 0) + 1) % privacyOptions.size
                prefs.edit().putInt("wa_story_privacy_mode", next).apply()
                tvStatus.text = "Status: ${if (story.isSeen) "Dilihat" else "Baru"} · Privasi: ${privacyOptions[next]}"
                Toast.makeText(this@MainActivity, "Privasi story: ${privacyOptions[next]}", Toast.LENGTH_SHORT).show()
            }
        }

        container.addView(tvStatus)
        container.addView(etReply)
        container.addView(emojiRow)
        container.addView(btnHighlight)
        container.addView(btnPrivacy)

        val dialog = AlertDialog.Builder(this)
            .setTitle("◐ Story · ${story.title}")
            .setView(container)
            .setPositiveButton("Kirim Balasan") { _, _ ->
                val msg = etReply.text?.toString()?.trim().orEmpty()
                if (msg.isNotEmpty()) {
                    Toast.makeText(this, "Balasan ke ${story.title}: $msg", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Story ditandai dilihat", Toast.LENGTH_SHORT).show()
                }
                markStorySeen(story.title)
            }
            .setNegativeButton("Tutup") { _, _ -> markStorySeen(story.title) }
            .create()
        styleDialog(dialog)
        dialog.show()
    }

    private fun buildStories(): List<WargaStory> = listOf(
        WargaStory(title = "Cerita Anda", detail = ownStoryDetail, isOwnStory = true, isSeen = "Cerita Anda" in seenStoryTitles),
        WargaStory(title = "pengurus_rw09", detail = "Jadwal kerja bakti Minggu ini pukul 07.00 WIB di balai RW.", isSeen = "pengurus_rw09" in seenStoryTitles),
        WargaStory(title = "karangtaruna", detail = "Latihan voli sore jam 16.00 WIB di lapangan RW 09.", isSeen = "karangtaruna" in seenStoryTitles),
        WargaStory(title = "lapak_burina", detail = "Tersedia sayur segar, tempe mendoan, dan kue basah mulai pukul 06.30 WIB.", isSeen = "lapak_burina" in seenStoryTitles)
    )

    private fun setupStories() {
        if (seenStoryTitles.isEmpty() && ownStoryDetail == defaultOwnStory) {
            loadOwnStory()
        }
        rvStories.adapter = StoryAdapter(buildStories()) { story ->
            if (story.isOwnStory && story.detail == defaultOwnStory) {
                showCreateStoryBottomSheet(story)
            } else {
                openStoryBottomSheet(story)
            }
        }
    }

    private fun setupQuickEmojiBar(layoutEmojiBar: LinearLayout, etInput: EditText) {
        val quickEmojis = listOf("❤️", "🙌", "🔥", "👏", "😍", "😂")
        layoutEmojiBar.removeAllViews()
        quickEmojis.forEachIndexed { index, emoji ->
            val tvEmoji = TextView(this).apply {
                text = emoji
                textSize = 19f
                val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    leftMargin = if (index == 0) 0 else dp(3)
                    rightMargin = if (index == quickEmojis.lastIndex) 0 else dp(3)
                }
                layoutParams = lp
                gravity = android.view.Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(10).toFloat()
                    setColor(0xFF1D2722.toInt())
                }
                setPadding(dp(4), dp(6), dp(4), dp(6))
                setOnClickListener {
                    val editable = etInput.text
                    if (editable != null) {
                        val maxLen = editable.length
                        val start = etInput.selectionStart.coerceIn(0, maxLen)
                        val end = etInput.selectionEnd.coerceIn(0, maxLen)
                        editable.replace(minOf(start, end), maxOf(start, end), emoji)
                    }
                    etInput.requestFocus()
                }
            }
            layoutEmojiBar.addView(tvEmoji)
        }
    }

    private fun showCreateStoryBottomSheet(currentStory: WargaStory?) {
        val sheetDialog = BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.bottom_sheet_comments, null)
        sheetDialog.setContentView(view)

        val tvTitle = view.findViewById<TextView>(R.id.tvSheetTitle)
        val rvComments = view.findViewById<RecyclerView>(R.id.rvCommentsSheet)
        val tvEmpty = view.findViewById<TextView>(R.id.tvEmptyCommentsSheet)
        val layoutEmojiBar = view.findViewById<LinearLayout>(R.id.layoutEmojiBar)
        val tvReplyingBanner = view.findViewById<TextView>(R.id.tvReplyingBanner)
        val etInput = view.findViewById<EditText>(R.id.etCommentInput)
        val tvSend = view.findViewById<TextView>(R.id.tvSendComment)

        tvTitle.text = "Cerita Anda"
        rvComments.visibility = View.GONE
        tvEmpty.visibility = View.VISIBLE
        tvEmpty.text = "Bagikan kabar, kegiatan RT/RW, atau info lapak warga Babakan 09."
        tvReplyingBanner.visibility = View.GONE
        etInput.hint = "Tulis cerita warga hari ini..."
        val initialStory = currentStory?.detail?.takeIf { it.isNotBlank() && it != defaultOwnStory }
        if (initialStory != null) {
            etInput.setText(initialStory)
            etInput.setSelection(etInput.text.length)
        }
        tvSend.text = "Simpan"

        setupQuickEmojiBar(layoutEmojiBar, etInput)

        tvSend.setOnClickListener {
            val content = etInput.text.toString().trim()
            if (content.isEmpty()) {
                Toast.makeText(this, "Tulis isi cerita terlebih dahulu", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            saveOwnStory(content)
            setupStories()
            sheetDialog.dismiss()
            Toast.makeText(this, "Cerita Anda diperbarui", Toast.LENGTH_SHORT).show()
        }

        sheetDialog.show()
    }

    private fun openStoryBottomSheet(story: WargaStory) {
        markStorySeen(story.title)
        markStorySeen(story.title)
        val dialog = BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.bottom_sheet_story, null)
        dialog.setContentView(view)

        val tvAuthor = view.findViewById<TextView>(R.id.tvStoryAuthor)
        val tvSubtitle = view.findViewById<TextView>(R.id.tvStorySubtitle)
        val tvContent = view.findViewById<TextView>(R.id.tvStoryContent)
        val btnEdit = view.findViewById<TextView>(R.id.btnStoryEdit)
        val btnClose = view.findViewById<TextView>(R.id.btnStoryClose)

        tvAuthor.text = story.title
        tvSubtitle.text = if (story.isOwnStory) "Cerita Anda • Babakan 09" else "Cerita Warga • Babakan 09"
        tvContent.text = story.detail

        if (story.isOwnStory) {
            btnEdit.visibility = View.VISIBLE
            btnEdit.setOnClickListener {
                dialog.dismiss()
                showCreateStoryBottomSheet(story)
            }
        } else {
            btnEdit.visibility = View.GONE
        }

        btnClose.setOnClickListener { dialog.dismiss() }
        dialog.show()
    
        showStoryQuickActionsDialog(story)
    }

    private fun showPostDetailDialog(postId: String) {
        val dialog = BottomSheetDialog(this)
        val sheetView = layoutInflater.inflate(R.layout.bottom_sheet_comments, null)
        dialog.setContentView(sheetView)

        val rvComments = sheetView.findViewById<RecyclerView>(R.id.rvCommentsSheet)
        val tvEmpty = sheetView.findViewById<TextView>(R.id.tvEmptyCommentsSheet)
        val layoutEmojiBar = sheetView.findViewById<LinearLayout>(R.id.layoutEmojiBar)
        val tvReplyingBanner = sheetView.findViewById<TextView>(R.id.tvReplyingBanner)
        val etInput = sheetView.findViewById<EditText>(R.id.etCommentInput)
        val tvSend = sheetView.findViewById<TextView>(R.id.tvSendComment)

        var replyTargetCommentId: String? = null
        rvComments.layoutManager = LinearLayoutManager(this)

        fun refreshSheet() {
            val latestPost = repo.getPostById(postId)
            if (latestPost == null) {
                dialog.dismiss()
                return
            }
            if (latestPost.comments.isEmpty()) {
                tvEmpty.visibility = View.VISIBLE
                rvComments.visibility = View.GONE
            } else {
                tvEmpty.visibility = View.GONE
                rvComments.visibility = View.VISIBLE
                val existingAdapter = rvComments.adapter as? CommentSheetAdapter
                if (existingAdapter == null) {
                    rvComments.adapter = CommentSheetAdapter(
                        items = latestPost.comments,
                        currentUsername = activeUsername,
                        onLikeComment = { comment ->
                            repo.toggleCommentLike(postId, comment.id)
                            refreshSheet()
                        },
                        onReplyComment = { comment ->
                            replyTargetCommentId = comment.id
                            tvReplyingBanner.visibility = View.VISIBLE
                            tvReplyingBanner.text = "Membalas @${comment.author} • ketuk untuk batal"
                            etInput.hint = "Balas ${comment.author}..."
                            etInput.requestFocus()
                        }
                                                            ,
                                        onDeleteComment = { comment ->
                                            confirmDeleteComment(postId, comment) { refreshSheet() }
                                        }
)
                } else {
                    existingAdapter.updateComments(latestPost.comments)
                }
            }
        }

        fun clearReplyState() {
        replyTargetCommentId = null
        tvReplyingBanner.visibility = View.GONE
        etInput.hint = "Bergabung dengan percakapan..."
    }

    tvReplyingBanner.setOnClickListener {
        clearReplyState()
    }

        setupQuickEmojiBar(layoutEmojiBar, etInput)

        tvSend.setOnClickListener {
            val message = etInput.text.toString().trim()
            if (message.length < 1) {
                Toast.makeText(this, "Tulis komentar terlebih dahulu", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val targetId = replyTargetCommentId
            if (targetId != null) {
                repo.addReply(postId, targetId, activeUsername, message)
                Toast.makeText(this, "Balasan terkirim", Toast.LENGTH_SHORT).show()
                syncFeedFromRemote { refreshSheet() }
            } else {
                repo.addComment(postId, activeUsername, message)
                Toast.makeText(this, "Komentar terkirim", Toast.LENGTH_SHORT).show()
            }
            etInput.setText("")
        clearReplyState()
            refreshSheet()
            renderPosts(currentFeedCategoryFilter)
        }

        dialog.setOnDismissListener {
            renderPosts(currentFeedCategoryFilter)
        }

        refreshSheet()
        dialog.show()
    }

    private fun resolveActiveDisplayName(): String {
        val cleanUsername = activeUsername.trim()
        val userKey = cleanUsername.lowercase().ifEmpty { "warga" }
        val profilePrefs = getSharedPreferences("babakan09_profile", MODE_PRIVATE)
        val savedDisplay = profilePrefs.getString("display_$userKey", null)?.trim().orEmpty()
        return if (savedDisplay.isNotEmpty()) savedDisplay else "@$cleanUsername"
    }

    private fun countUserActivity(posts: List<FeedPost>, username: String): Pair<Int, Int> {
        var postCount = 0
        var commentCount = 0
        for (post in posts) {
            if (post.author.equals(username, ignoreCase = true)) {
                postCount++
            }
            for (comment in post.comments) {
                if (comment.author.equals(username, ignoreCase = true)) {
                    commentCount++
                }
            }
        }
        return postCount to commentCount
    }

    private fun profilePrefs() = getSharedPreferences("babakan09_profile_suite", MODE_PRIVATE)

    private fun openProfileAndSettingsHub() {
        val prefs = profilePrefs()
        val displayName = prefs.getString("display_name", "Warga Babakan 09").orEmpty()
        val handle = prefs.getString("username_handle", "@warga_rw09").orEmpty()
        val bio = prefs.getString("user_bio", "Warga Kampung Babakan RW 09").orEmpty()
        val phone = prefs.getString("contact_phone", "").orEmpty()
        val isPrivateAccount = prefs.getBoolean("is_private_account", false)
        val archivedCount = prefs.getStringSet("archived_items", emptySet())?.size ?: 0
        val highlightsCount = prefs.getStringSet("story_highlights", emptySet())?.size ?: 0

        val summary = buildString {
            appendLine("$displayName ($handle)")
            if (bio.isNotBlank()) appendLine("Bio: $bio")
            if (phone.isNotBlank()) appendLine("Telepon: $phone")
            appendLine("Mode Akun: ${if (isPrivateAccount) "Akun Pribadi" else "Akun Publik"}")
            appendLine("Arsip: $archivedCount item · Sorotan Cerita: $highlightsCount")
        }.trim()

        val rootScroll = android.widget.ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(8))
        }
        rootScroll.addView(box)

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }
        val ivThumb = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)).apply { rightMargin = dp(12) }
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF1E2D24.toInt())
                setStroke(dp(2), 0xFF34D399.toInt())
            }
            clipToOutline = true
            val savedAvatar = prefs.getString("profile_photo_uri", null)
            val bmp = if (!savedAvatar.isNullOrBlank() && File(savedAvatar).exists()) {
                PostImageHelper.decodeSampledWithExif(savedAvatar, 256, 256)
            } else null
            if (bmp != null) setImageBitmap(bmp) else setImageResource(R.drawable.babakan09)
        }
        val tvTitle = TextView(this).apply {
            text = "Profil & Pengaturan"
            textSize = 19f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(0xFFFFFFFF.toInt())
        }
        headerRow.addView(ivThumb)
        headerRow.addView(tvTitle)
        box.addView(headerRow)

        val tvSummary = TextView(this).apply {
            text = summary
            textSize = 13.5f
            setTextColor(0xFFD1E7DD.toInt())
            setPadding(0, 0, 0, dp(14))
        }
        box.addView(tvSummary)

        val dialog = AlertDialog.Builder(this)
            .setView(rootScroll)
            .setNegativeButton("Tutup", null)
            .create()

        val menuActions = listOf(
            "✏️ Edit Profil (Foto, Nama, @User, Bio, Telepon)" to { showEditProfileSuiteDialog() },
            "🔒 Pengaturan Privasi & Interaksi" to { showPrivacyAndInteractionDialog() },
            "📂 Arsip Postingan / Cerita" to { showArchivedItemsDialog() },
            "⭐ Sorotan Cerita Permanen" to { showStoryHighlightsDialog() },
            "⚙️ Keamanan, Notifikasi & Bantuan/Laporan" to { showAdditionalSettingsDialog() },
            "🚪 Keluar Akun (Logout)" to {
                LocalAuthRepository(this).clearActiveSession()
                AuthNavHelper.openLogin(this)
                finish()
            }
        )

        menuActions.forEach { (label, action) ->
            val btn = Button(this).apply {
                text = label
                isAllCaps = false
                gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
                setTextColor(0xFFFFFFFF.toInt())
                setPadding(dp(14), dp(10), dp(14), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(0xFF1A2A22.toInt())
                    setStroke(dp(1), 0xFF2D4A3A.toInt())
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
                setOnClickListener {
                    dialog.dismiss()
                    action()
                }
            }
            box.addView(btn)
        }

        styleDialog(dialog)
        dialog.show()
    }

    private fun showEditProfileSuiteDialog() {
        val prefs = profilePrefs()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }

        val etName = android.widget.EditText(this).apply {
            hint = "Nama tampilan"
            setText(prefs.getString("display_name", "Warga Babakan 09"))
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9EB0A6.toInt())
        }
        val etHandle = android.widget.EditText(this).apply {
            hint = "Nama pengguna (@...)"
            setText(prefs.getString("username_handle", "@warga_rw09"))
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9EB0A6.toInt())
        }
        val etBio = android.widget.EditText(this).apply {
            hint = "Bio singkat tentang dirimu"
            setText(prefs.getString("user_bio", ""))
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9EB0A6.toInt())
        }
        val etPhone = android.widget.EditText(this).apply {
            hint = "Nomor telepon (info kontak)"
            inputType = android.text.InputType.TYPE_CLASS_PHONE
            setText(prefs.getString("contact_phone", ""))
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9EB0A6.toInt())
        }

        val ivAvatar = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(72), dp(72)).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(8)
            }
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF1E2D24.toInt())
                setStroke(dp(2), 0xFF34D399.toInt())
            }
            clipToOutline = true
            val savedAvatar = prefs.getString("profile_photo_uri", null)
            val bmp = if (!savedAvatar.isNullOrBlank() && File(savedAvatar).exists()) {
                PostImageHelper.decodeSampledWithExif(savedAvatar, 256, 256)
            } else null
            if (bmp != null) setImageBitmap(bmp) else setImageResource(R.drawable.babakan09)
        }
        avatarPreviewImage = ivAvatar
        container.addView(ivAvatar)

        val photoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val btnPickPhoto = android.widget.Button(this).apply {
            text = "Ganti Foto Profil"
            isAllCaps = false
            setOnClickListener {
                runCatching { pickAvatarLauncher.launch("image/*") }
                    .onFailure { Toast.makeText(this@MainActivity, "Galeri tidak tersedia", Toast.LENGTH_SHORT).show() }
            }
        }
        val btnRemovePhoto = android.widget.Button(this).apply {
            text = "Hapus Foto"
            isAllCaps = false
            setOnClickListener {
                val oldPath = prefs.getString("profile_photo_uri", null)
                if (oldPath != null && oldPath.startsWith(filesDir.absolutePath)) {
                    deleteFileIfExists(oldPath)
                }
                prefs.edit().remove("profile_photo_uri").apply()
                ivAvatar.setImageResource(R.drawable.babakan09)
                Toast.makeText(this@MainActivity, "Foto profil dihapus", Toast.LENGTH_SHORT).show()
            }
        }
        photoRow.addView(btnPickPhoto)
        photoRow.addView(btnRemovePhoto)

        container.addView(etName)
        container.addView(etHandle)
        container.addView(etBio)
        container.addView(etPhone)
        container.addView(photoRow)

        val dialog = AlertDialog.Builder(this)
            .setTitle("✏️ Edit Profil")
            .setView(container)
            .setPositiveButton("Simpan") { _, _ ->
                val cleanName = etName.text?.toString()?.trim().orEmpty().ifEmpty { "Warga Babakan 09" }
                var rawHandle = etHandle.text?.toString()?.trim().orEmpty().ifEmpty { "@warga_rw09" }
                if (!rawHandle.startsWith("@")) rawHandle = "@$rawHandle"
                val cleanBio = etBio.text?.toString()?.trim().orEmpty()
                val cleanPhone = etPhone.text?.toString()?.trim().orEmpty()

                prefs.edit()
                    .putString("display_name", cleanName)
                    .putString("username_handle", rawHandle)
                    .putString("user_bio", cleanBio)
                    .putString("contact_phone", cleanPhone)
                    .apply()
                Toast.makeText(this, "Profil diperbarui", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Batal", null)
            .create()
        dialog.setOnDismissListener { avatarPreviewImage = null }
        styleDialog(dialog)
        dialog.show()
    }

    private fun showPrivacyAndInteractionDialog() {
        val prefs = profilePrefs()
        val choices = arrayOf("Semua Warga", "Hanya Warga RW 09 / Pengikut", "Nonaktif")
        val msgIdx = prefs.getInt("allow_message_mode", 0).coerceIn(0, 2)
        val cmtIdx = prefs.getInt("allow_comment_mode", 0).coerceIn(0, 2)
        val mntIdx = prefs.getInt("allow_mention_mode", 0).coerceIn(0, 2)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }
        val swPrivate = android.widget.Switch(this).apply {
            text = "Akun Pribadi (Off = Akun Publik)"
            isChecked = prefs.getBoolean("is_private_account", false)
            setTextColor(0xFFFFFFFF.toInt())
        }
        val tvSummary = TextView(this).apply {
            text = "Pesan: ${choices[msgIdx]}\nKomentar: ${choices[cmtIdx]}\nPenyebutan (@): ${choices[mntIdx]}"
            setTextColor(0xFFD6E4DC.toInt())
            setPadding(0, dp(10), 0, dp(10))
        }
        val btnCycleMsg = android.widget.Button(this).apply {
            text = "Ubah Siapa Bisa Kirim Pesan"
            isAllCaps = false
            setOnClickListener {
                val next = (prefs.getInt("allow_message_mode", 0) + 1) % choices.size
                prefs.edit().putInt("allow_message_mode", next).apply()
                tvSummary.text = "Pesan: ${choices[next]}\nKomentar: ${choices[prefs.getInt("allow_comment_mode", 0).coerceIn(0, 2)]}\nPenyebutan (@): ${choices[prefs.getInt("allow_mention_mode", 0).coerceIn(0, 2)]}"
            }
        }
        val btnCycleCmt = android.widget.Button(this).apply {
            text = "Ubah Siapa Bisa Beri Komentar"
            isAllCaps = false
            setOnClickListener {
                val next = (prefs.getInt("allow_comment_mode", 0) + 1) % choices.size
                prefs.edit().putInt("allow_comment_mode", next).apply()
                tvSummary.text = "Pesan: ${choices[prefs.getInt("allow_message_mode", 0).coerceIn(0, 2)]}\nKomentar: ${choices[next]}\nPenyebutan (@): ${choices[prefs.getInt("allow_mention_mode", 0).coerceIn(0, 2)]}"
            }
        }
        val btnCycleMnt = android.widget.Button(this).apply {
            text = "Ubah Siapa Bisa Menyebut (@)"
            isAllCaps = false
            setOnClickListener {
                val next = (prefs.getInt("allow_mention_mode", 0) + 1) % choices.size
                prefs.edit().putInt("allow_mention_mode", next).apply()
                tvSummary.text = "Pesan: ${choices[prefs.getInt("allow_message_mode", 0).coerceIn(0, 2)]}\nKomentar: ${choices[prefs.getInt("allow_comment_mode", 0).coerceIn(0, 2)]}\nPenyebutan (@): ${choices[next]}"
            }
        }

        container.addView(swPrivate)
        container.addView(tvSummary)
        container.addView(btnCycleMsg)
        container.addView(btnCycleCmt)
        container.addView(btnCycleMnt)

        val dialog = AlertDialog.Builder(this)
            .setTitle("🔒 Pengaturan Privasi & Interaksi")
            .setView(container)
            .setPositiveButton("Simpan") { _, _ ->
                prefs.edit().putBoolean("is_private_account", swPrivate.isChecked).apply()
                Toast.makeText(this, "Pengaturan privasi disimpan", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Tutup", null)
            .create()
        styleDialog(dialog)
        dialog.show()
    }

    private fun showArchivedItemsDialog() {
        val prefs = profilePrefs()
        val set = prefs.getStringSet("archived_items", emptySet()).orEmpty().toMutableSet()
        val input = android.widget.EditText(this).apply {
            hint = "Masukkan judul/ID postingan atau cerita untuk diarsipkan"
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9EB0A6.toInt())
        }
        val listText = if (set.isEmpty()) "Belum ada item di arsip." else set.joinToString("\n• ", prefix = "• ")

        val dialog = AlertDialog.Builder(this)
            .setTitle("📂 Arsip Postingan & Cerita")
            .setMessage(listText)
            .setView(input)
            .setPositiveButton("Arsipkan") { _, _ ->
                val valText = input.text?.toString()?.trim().orEmpty()
                if (valText.isNotEmpty()) {
                    set.add(valText)
                    prefs.edit().putStringSet("archived_items", HashSet(set)).apply()
                    Toast.makeText(this, "Disimpan ke arsip", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Tutup", null)
            .create()
        styleDialog(dialog)
        dialog.show()
    }

    private fun showStoryHighlightsDialog() {
        val prefs = profilePrefs()
        val set = prefs.getStringSet("story_highlights", emptySet()).orEmpty().toMutableSet()
        val input = android.widget.EditText(this).apply {
            hint = "Judul sorotan cerita (misal: Kerja Bakti RW 09)"
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9EB0A6.toInt())
        }
        val listText = if (set.isEmpty()) "Belum ada sorotan cerita." else set.joinToString("\n★ ", prefix = "★ ")

        val dialog = AlertDialog.Builder(this)
            .setTitle("⭐ Sorotan Cerita Permanen")
            .setMessage(listText)
            .setView(input)
            .setPositiveButton("Tambah Sorotan") { _, _ ->
                val valText = input.text?.toString()?.trim().orEmpty()
                if (valText.isNotEmpty()) {
                    set.add(valText)
                    prefs.edit().putStringSet("story_highlights", HashSet(set)).apply()
                    Toast.makeText(this, "Sorotan cerita ditambahkan", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Tutup", null)
            .create()
        styleDialog(dialog)
        dialog.show()
    }

    private fun showAdditionalSettingsDialog() {
        val items = arrayOf(
            "🔑 Keamanan — Ubah Kata Sandi",
            "🔔 Notifikasi — Atur Notifikasi Masuk",
            "🚨 Bantuan & Laporan Masalah"
        )
        val dialog = AlertDialog.Builder(this)
            .setTitle("⚙️ Pengaturan Tambahan")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> showChangePasswordDialog()
                    1 -> showNotificationPreferencesDialog()
                    2 -> showHelpAndReportDialog()
                }
            }
            .setNegativeButton("Tutup", null)
            .create()
        styleDialog(dialog)
        dialog.show()
    }

    private fun showChangePasswordDialog() {
        val prefs = profilePrefs()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }
        val etNewPass = android.widget.EditText(this).apply {
            hint = "Kata sandi baru (min. 6 karakter)"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9EB0A6.toInt())
        }
        val etConfirm = android.widget.EditText(this).apply {
            hint = "Ulangi kata sandi baru"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9EB0A6.toInt())
        }
        container.addView(etNewPass)
        container.addView(etConfirm)

        val dialog = AlertDialog.Builder(this)
            .setTitle("🔑 Keamanan — Ubah Kata Sandi")
            .setView(container)
            .setPositiveButton("Perbarui") { _, _ ->
                val p1 = etNewPass.text?.toString().orEmpty()
                val p2 = etConfirm.text?.toString().orEmpty()
                when {
                    p1.length < 6 -> Toast.makeText(this, "Kata sandi minimal 6 karakter", Toast.LENGTH_SHORT).show()
                    p1 != p2 -> Toast.makeText(this, "Konfirmasi kata sandi tidak sama", Toast.LENGTH_SHORT).show()
                    else -> {
                        com.adiessetiawan.babakan09.auth.SupabaseAuthRepository(this).updatePassword(p1) { res ->
                            runOnUiThread {
                                res.onSuccess {
                                    prefs.edit().putLong("password_updated_at", System.currentTimeMillis()).apply()
                                    Toast.makeText(this, "Kata sandi berhasil diperbarui", Toast.LENGTH_SHORT).show()
                                }.onFailure { err ->
                                    Toast.makeText(this, err.message ?: "Gagal memperbarui kata sandi", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                }
            }
            .setNegativeButton("Batal", null)
            .create()
        styleDialog(dialog)
        dialog.show()
    }

    private fun showNotificationPreferencesDialog() {
        val prefs = profilePrefs()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }
        val swChat = android.widget.Switch(this).apply {
            text = "Notifikasi Pesan & Obrolan"
            isChecked = prefs.getBoolean("notif_chat_enabled", true)
            setTextColor(0xFFFFFFFF.toInt())
        }
        val swSocial = android.widget.Switch(this).apply {
            text = "Notifikasi Suka, Komentar & Sebutan"
            isChecked = prefs.getBoolean("notif_social_enabled", true)
            setTextColor(0xFFFFFFFF.toInt())
        }
        val swRw = android.widget.Switch(this).apply {
            text = "Notifikasi Info & Kegiatan RW 09"
            isChecked = prefs.getBoolean("notif_rw_enabled", true)
            setTextColor(0xFFFFFFFF.toInt())
        }
        container.addView(swChat)
        container.addView(swSocial)
        container.addView(swRw)

        val dialog = AlertDialog.Builder(this)
            .setTitle("🔔 Pengaturan Notifikasi")
            .setView(container)
            .setPositiveButton("Simpan") { _, _ ->
                prefs.edit()
                    .putBoolean("notif_chat_enabled", swChat.isChecked)
                    .putBoolean("notif_social_enabled", swSocial.isChecked)
                    .putBoolean("notif_rw_enabled", swRw.isChecked)
                    .apply()
                Toast.makeText(this, "Preferensi notifikasi disimpan", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Tutup", null)
            .create()
        styleDialog(dialog)
        dialog.show()
    }

    private fun showHelpAndReportDialog() {
        val prefs = profilePrefs()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }
        val etTarget = android.widget.EditText(this).apply {
            hint = "Akun / topik / fitur bermasalah (opsional)"
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9EB0A6.toInt())
        }
        val etDesc = android.widget.EditText(this).apply {
            hint = "Jelaskan kendala atau laporan akun mengganggu..."
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9EB0A6.toInt())
        }
        container.addView(etTarget)
        container.addView(etDesc)

        val dialog = AlertDialog.Builder(this)
            .setTitle("🚨 Bantuan & Laporan Masalah")
            .setView(container)
            .setPositiveButton("Kirim Laporan") { _, _ ->
                val detail = etDesc.text?.toString()?.trim().orEmpty()
                if (detail.isEmpty()) {
                    Toast.makeText(this, "Tulis deskripsi laporan terlebih dahulu", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val target = etTarget.text?.toString()?.trim().orEmpty().ifEmpty { "Umum" }
                val existing = prefs.getStringSet("user_reports", emptySet()).orEmpty().toMutableSet()
                existing.add("[$target] $detail")
                prefs.edit().putStringSet("user_reports", existing).apply()
                Toast.makeText(this, "Laporan masalah terkirim & tercatat", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Batal", null)
            .create()
        styleDialog(dialog)
        dialog.show()
    }

    private fun showProfileDialog() {
        openProfileAndSettingsHub()
        return
    }

    private fun showLegacyProfileDialog() {
        val dialog = BottomSheetDialog(this)
        val allPosts = repo.getPosts(PostCategory.ALL)
        val (userPostCount, userCommentCount) = countUserActivity(allPosts, activeUsername)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.rw_surface))
            setPadding(dp(20), dp(14), dp(20), dp(24))
        }

        val handle = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(4)).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(16)
            }
            setBackgroundColor(getColor(R.color.rw_surface_variant))
        }
        root.addView(handle)

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }

        val initial = activeUsername.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "W"
        val avatar = TextView(this).apply {
            text = initial
            textSize = 20f
            setTextColor(getColor(R.color.rw_on_primary))
            gravity = android.view.Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(52)).apply {
                marginEnd = dp(14)
            }
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(getColor(R.color.rw_primary))
            }
        }
        headerRow.addView(avatar)

        val identityBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val profilePrefs = getSharedPreferences("babakan09_profile", MODE_PRIVATE)
        val userKey = activeUsername.trim().lowercase().ifEmpty { "warga" }

        fun loadDisplayName(): String =
            profilePrefs.getString("display_$userKey", null)?.trim().orEmpty().ifEmpty { "@$activeUsername" }

        fun loadRtInfo(): String =
            profilePrefs.getString("rt_$userKey", null)?.trim().orEmpty().ifEmpty { "RW 09 Babakan" }

        fun loadBioInfo(): String =
            profilePrefs.getString("bio_$userKey", null)?.trim().orEmpty()

        val tvName = TextView(this).apply {
            text = loadDisplayName()
            textSize = 18f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(getColor(R.color.rw_on_surface))
        }

        val tvRegion = TextView(this).apply {
            text = "Warga Terdaftar • ${loadRtInfo()}"
            textSize = 13f
            setTextColor(getColor(R.color.rw_on_surface_variant))
        }

        val tvBio = TextView(this).apply {
            val bioText = loadBioInfo()
            text = if (bioText.isNotEmpty()) bioText else "Belum ada bio warga."
            textSize = 12f
            setTextColor(getColor(R.color.rw_on_surface_variant))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
            }
        }

        val btnEditProfile = com.google.android.material.button.MaterialButton(this).apply {
            text = "Edit Profil"
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
            }
            setOnClickListener {
                val formBox = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(20), dp(14), dp(20), dp(6))
                }
                val textBright = android.graphics.Color.parseColor("#FFFFFF")
                val hintSoft = android.graphics.Color.parseColor("#9EB3A7")
                val lineTint = android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#4D6659"))

                fun styleField(field: EditText, topPad: Int = 0) {
                    field.setTextColor(textBright)
                    field.setHintTextColor(hintSoft)
                    field.backgroundTintList = lineTint
                    field.textSize = 14f
                    field.layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = dp(topPad)
                    }
                }

                val etDisplayName = EditText(this@MainActivity).apply {
                    hint = "Nama panggilan / tampilan"
                    setText(profilePrefs.getString("display_$userKey", "").orEmpty())
                    styleField(this, 0)
                }
                val etRt = EditText(this@MainActivity).apply {
                    hint = "RT / Blok (contoh: RT 02 / Blok Tengah)"
                    setText(profilePrefs.getString("rt_$userKey", "").orEmpty())
                    styleField(this, 10)
                }
                val etBio = EditText(this@MainActivity).apply {
                    hint = "Bio singkat warga"
                    setText(profilePrefs.getString("bio_$userKey", "").orEmpty())
                    styleField(this, 10)
                }
                formBox.addView(etDisplayName)
                formBox.addView(etRt)
                formBox.addView(etBio)

                val editDialog = AlertDialog.Builder(this@MainActivity)
                    .setTitle("Edit Profil Warga")
                    .setView(formBox)
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Simpan") { _, _ ->
                        val cleanDisplay = etDisplayName.text.toString().trim()
                        val cleanRt = etRt.text.toString().trim()
                        val cleanBio = etBio.text.toString().trim()
                        profilePrefs.edit()
                            .putString("display_$userKey", cleanDisplay)
                            .putString("rt_$userKey", cleanRt)
                            .putString("bio_$userKey", cleanBio)
                            .apply()
                        tvName.text = loadDisplayName()
                        tvRegion.text = "Warga Terdaftar • ${loadRtInfo()}"
                        val updatedBio = loadBioInfo()
                        tvBio.text = if (updatedBio.isNotEmpty()) updatedBio else "Belum ada bio warga."
                        Toast.makeText(this@MainActivity, "Profil warga disimpan", Toast.LENGTH_SHORT).show()
                    }
                    .create()
                editDialog.show()
                styleDialog(editDialog, accentPositive = true)
            }
        }

        identityBox.addView(tvName)
        identityBox.addView(tvRegion)
        headerRow.addView(identityBox)
        root.addView(headerRow)
        root.addView(tvBio)
        root.addView(btnEditProfile)

        val statsCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(16)
            }
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(getColor(R.color.rw_surface_variant))
            }
        }

        fun makeStatColumn(valueText: String, labelText: String): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@MainActivity).apply {
                    text = valueText
                    textSize = 16f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(getColor(R.color.rw_primary))
                })
                addView(TextView(this@MainActivity).apply {
                    text = labelText
                    textSize = 12f
                    setTextColor(getColor(R.color.rw_on_surface_variant))
                })
            }
        }

        statsCard.addView(makeStatColumn(userPostCount.toString(), "Postingan"))
        statsCard.addView(makeStatColumn(userCommentCount.toString(), "Komentar"))
        statsCard.addView(makeStatColumn("RW 09", "Lingkungan"))
        root.addView(statsCard)

        val tvFooter = TextView(this).apply {
            text = "Komunitas Digital Babakan 09 • Dikembangkan oleh Adies Setiawan"
            textSize = 12f
            setTextColor(getColor(R.color.rw_on_surface_variant))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(14)
            }
        }
        root.addView(tvFooter)

        val btnLogout = com.google.android.material.button.MaterialButton(this).apply {
            text = "Keluar Akun"
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(16)
            }
            setOnClickListener {
                val confirmDialog = AlertDialog.Builder(this@MainActivity)
                    .setTitle("Keluar Akun")
                    .setMessage("Yakin ingin keluar dari akun @$activeUsername?")
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Ya, Keluar") { _, _ ->
                        dialog.dismiss()
                        AuthNavHelper.openLogin(this@MainActivity)
                    }
                    .create()
                confirmDialog.show()
                styleDialog(confirmDialog, accentPositive = true)
            }
        }
        root.addView(btnLogout)

        dialog.setContentView(root)
        dialog.show()
    }

    private fun buildShareText(post: FeedPost): String =
        "[Babakan 09 - ${post.category.label}] ${post.author}: ${post.body}"

    private data class PostActivityNotif(
        val postId: String,
        val title: String,
        val subtitle: String,
        val meta: String
    )

    private fun collectOwnPostNotifications(): List<PostActivityNotif> {
        val ownPosts = repo.getPosts().filter { isOwnedByCurrentUser(it.author) }
        val result = mutableListOf<PostActivityNotif>()
        for (post in ownPosts) {
            for (comment in post.comments.asReversed()) {
                for (reply in comment.replies.asReversed()) {
                    if (!isOwnedByCurrentUser(reply.author)) {
                        result.add(
                            PostActivityNotif(
                                postId = post.id,
                                title = "${reply.author} membalas komentar",
                                subtitle = reply.text,
                                meta = "${reply.timeAgo} • ${comment.author}"
                            )
                        )
                    }
                }
                if (!isOwnedByCurrentUser(comment.author)) {
                    result.add(
                        PostActivityNotif(
                            postId = post.id,
                            title = "${comment.author} mengomentari postingan Anda",
                            subtitle = comment.text,
                            meta = "${comment.timeAgo} • ${post.body.take(36)}"
                        )
                    )
                }
            }
            if (post.likes > 0) {
                val otherLikes = if (post.likedByMe) maxOf(0, post.likes - 1) else post.likes
                val likeText = when {
                    otherLikes > 0 && post.likedByMe -> "$otherLikes warga lain dan Anda menyukai postingan ini"
                    otherLikes > 0 -> "$otherLikes warga menyukai postingan ini"
                    else -> "Anda menyukai postingan ini"
                }
                result.add(
                    PostActivityNotif(
                        postId = post.id,
                        title = "Aktivitas suka (${post.likes})",
                        subtitle = likeText,
                        meta = post.body.take(45)
                    )
                )
            }
        }
        return result
    }

    private fun updateNotificationBadge() {
        val badge = findViewById<View?>(R.id.viewNotificationBadge)
        if (badge != null) {
            val hasActivity = collectOwnPostNotifications().isNotEmpty()
            badge.visibility = if (hasActivity) View.VISIBLE else View.GONE
        }
        updateChatNavBadge()
    }

    private fun showChatReadReceiptDialog() {
        val enabledNow = chatRepo.isSendReadReceiptsEnabled()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(8))
        }
        val switchView = android.widget.Switch(this).apply {
            text = "Beritahu orang lain saat pesan dibaca"
            isChecked = enabledNow
            setTextColor(android.graphics.Color.parseColor("#E6EFE9"))
            textSize = 14f
        }
        val tvDesc = TextView(this).apply {
            text = "Jika aktif, pesan yang Anda buka akan menampilkan status terbaca bagi pengirim."
            textSize = 12f
            setTextColor(android.graphics.Color.parseColor("#9EB3A7"))
            setPadding(0, dp(8), 0, 0)
        }
        container.addView(switchView)
        container.addView(tvDesc)

        AlertDialog.Builder(this)
            .setTitle("Pengaturan Obrolan")
            .setView(container)
            .setPositiveButton("Simpan") { _, _ ->
                val selected = switchView.isChecked
                chatRepo.setSendReadReceiptsEnabled(selected)
                Toast.makeText(
                    this,
                    if (selected) "Tanda pesan dibaca diaktifkan" else "Tanda pesan dibaca dimatikan",
                    Toast.LENGTH_SHORT
                ).show()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun updateChatNavBadge() {
        val bottomNav = findViewById<BottomNavigationView?>(R.id.bottomNavFeed) ?: return
        val unread = chatRepo.getUnreadIncomingCount(activeUsername)
        val navBadge = bottomNav.getOrCreateBadge(R.id.nav_chat)
        if (unread <= 0) {
            navBadge.isVisible = false
            navBadge.clearNumber()
        } else {
            navBadge.maxCharacterCount = 3
            navBadge.number = unread.coerceAtMost(100)
            navBadge.isVisible = true
        }
    }

    private fun showNotificationsBottomSheet() {
        val dialog = BottomSheetDialog(this)
        val sheetView = layoutInflater.inflate(R.layout.bottom_sheet_comments, null)
        dialog.setContentView(sheetView)

        val tvTitle = sheetView.findViewById<TextView>(R.id.tvSheetTitle)
        val rvList = sheetView.findViewById<RecyclerView>(R.id.rvCommentsSheet)
        val tvEmpty = sheetView.findViewById<TextView>(R.id.tvEmptyCommentsSheet)
        val layoutEmojiBar = sheetView.findViewById<LinearLayout?>(R.id.layoutEmojiBar)
        val tvReplyingBanner = sheetView.findViewById<TextView?>(R.id.tvReplyingBanner)
        val etInput = sheetView.findViewById<EditText?>(R.id.etCommentInput)
        val tvSend = sheetView.findViewById<TextView?>(R.id.tvSendComment)

        tvTitle.text = "Notifikasi Postingan Anda"
        layoutEmojiBar?.visibility = View.GONE
        tvReplyingBanner?.visibility = View.GONE
        etInput?.visibility = View.GONE
        tvSend?.visibility = View.GONE

        val items = collectOwnPostNotifications()
        updateNotificationBadge()

        if (items.isEmpty()) {
            rvList.visibility = View.GONE
            tvEmpty.visibility = View.VISIBLE
            tvEmpty.text = "Belum ada like atau komentar baru pada postingan Anda."
        } else {
            tvEmpty.visibility = View.GONE
            rvList.visibility = View.VISIBLE
            rvList.layoutManager = LinearLayoutManager(this)
            rvList.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                    val itemView = layoutInflater.inflate(R.layout.item_comment_row, parent, false)
                    return object : RecyclerView.ViewHolder(itemView) {}
                }

                override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                    val notif = items[position]
                    holder.itemView.findViewById<TextView?>(R.id.tvCommentAuthor)?.text = notif.title
                    holder.itemView.findViewById<TextView?>(R.id.tvCommentTime)?.text = notif.meta
                    holder.itemView.findViewById<TextView?>(R.id.tvCommentText)?.text = notif.subtitle
                    holder.itemView.findViewById<View?>(R.id.tvReplyAction)?.visibility = View.GONE
                    holder.itemView.findViewById<View?>(R.id.tvTranslateAction)?.visibility = View.GONE
                    holder.itemView.findViewById<View?>(R.id.tvRepliesToggle)?.visibility = View.GONE
                    holder.itemView.findViewById<View?>(R.id.tvRepliesList)?.visibility = View.GONE
                    holder.itemView.findViewById<View?>(R.id.layoutCommentLike)?.visibility = View.GONE
                    holder.itemView.setOnClickListener {
                        dialog.dismiss()
                        showPostDetailDialog(notif.postId)
                    }
                }

                override fun getItemCount(): Int = items.size
            }
        }
        dialog.show()
    }

    private fun isOwnedByCurrentUser(author: String): Boolean =
        resolveActiveDisplayName().isNotBlank() && author.trim().equals(resolveActiveDisplayName().trim(), ignoreCase = true)

    private fun confirmDeletePost(post: FeedPost) {
        if (!isOwnedByCurrentUser(post.author)) {
            Toast.makeText(this, "Hanya postingan Anda yang bisa dihapus", Toast.LENGTH_SHORT).show()
            return
        }
        val confirmDialog = AlertDialog.Builder(this)
            .setTitle("Hapus Postingan")
            .setMessage("Yakin ingin menghapus postingan dari ${post.author}?")
            .setPositiveButton("Hapus") { _, _ ->
                val removed = repo.deletePost(post.id)
                if (removed != null) {
                    val imgPath = removed.imagePath
                    if (!imgPath.isNullOrBlank() && imgPath.startsWith(filesDir.absolutePath)) {
                        deleteFileIfExists(imgPath)
                    }
                    renderPosts(currentFeedCategoryFilter)
                    Toast.makeText(this, "Postingan dihapus", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Batal", null)
            .create()
        confirmDialog.setOnShowListener { styleDialog(confirmDialog) }
        confirmDialog.show()
    }

    private fun confirmDeleteComment(postId: String, comment: FeedComment, onDone: () -> Unit) {
        if (!isOwnedByCurrentUser(comment.author)) {
            Toast.makeText(this, "Hanya komentar Anda yang bisa dihapus", Toast.LENGTH_SHORT).show()
            return
        }
        val confirmDialog = AlertDialog.Builder(this)
            .setTitle("Hapus Komentar")
            .setMessage("Hapus komentar dari ${comment.author}?")
            .setPositiveButton("Hapus") { _, _ ->
                repo.deleteComment(postId, comment.id)
                onDone()
                renderPosts(currentFeedCategoryFilter)
                Toast.makeText(this, "Komentar dihapus", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Batal", null)
            .create()
        confirmDialog.setOnShowListener { styleDialog(confirmDialog) }
        confirmDialog.show()
    }

    private fun showPostMediaOptionsDialog(post: FeedPost) {
        val canDelete = isOwnedByCurrentUser(post.author)
        val photoFile = post.imagePath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
        val options = if (photoFile != null) {
            if (canDelete) {
                arrayOf("Bagikan Foto & Postingan", "Simpan Foto ke Galeri", "Hapus Postingan")
            } else {
                arrayOf("Bagikan Foto & Postingan", "Simpan Foto ke Galeri")
            }
        } else {
            if (canDelete) {
                arrayOf("Bagikan Teks Postingan", "Hapus Postingan")
            } else {
                arrayOf("Bagikan Teks Postingan")
            }
        }

        val isSavedNow = loadBookmarkedPostIds().contains(post.id)
        val bookmarkLabel = if (isSavedNow) "Hapus dari Tersimpan" else "Simpan Postingan"
        val copyLabel = "Salin Teks Postingan"
        val mergedOptions = options + arrayOf(bookmarkLabel, copyLabel)
        val baseCount = options.size

        val dialog = AlertDialog.Builder(this)
            .setTitle("Opsi Postingan")
            .setItems(mergedOptions) { _, which ->
                if (which >= baseCount) {
                    when (which - baseCount) {
                        0 -> {
                            val saved = toggleBookmarkPostId(post.id)
                            Toast.makeText(
                                this,
                                if (saved) "Postingan disimpan ke Tersimpan" else "Dihapus dari Tersimpan",
                                Toast.LENGTH_SHORT
                            ).show()
                            renderPosts(currentFeedCategoryFilter)
                        }
                        1 -> {
                            val cm = getSystemService(android.content.ClipboardManager::class.java)
                            cm?.setPrimaryClip(android.content.ClipData.newPlainText("Postingan RW 09", post.body))
                            Toast.makeText(this, "Teks postingan disalin", Toast.LENGTH_SHORT).show()
                        }
                    }
                    return@setItems
                }
                if (photoFile != null) {
                    when (which) {
                        0 -> sharePostPhoto(post, photoFile)
                        1 -> savePhotoToGallery(photoFile)
                        2 -> if (canDelete) confirmDeletePost(post)
                    }
                } else {
                    when (which) {
                        0 -> {
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, buildShareText(post))
                            }
                            startActivity(Intent.createChooser(shareIntent, "Bagikan kabar RW 09"))
                        }
                        1 -> if (canDelete) confirmDeletePost(post)
                    }
                }
            }
            .setNegativeButton("Tutup", null)
            .create()

        dialog.setOnShowListener { styleDialog(dialog, accentPositive = false) }
        dialog.show()
    }

    private fun sharePostPhoto(post: FeedPost, photoFile: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", photoFile)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/*"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, buildShareText(post))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Bagikan foto postingan"))
        }.onFailure {
            Toast.makeText(this, "Gagal menyiapkan foto untuk dibagikan", Toast.LENGTH_SHORT).show()
        }
    }

    private fun savePhotoToGallery(photoFile: File) {
        val resolver = contentResolver
        Thread {
            val ok = runCatching {
                val fileName = "Babakan09_${System.currentTimeMillis()}.jpg"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Babakan09")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val itemUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
                    resolver.openOutputStream(itemUri)?.use { out ->
                        photoFile.inputStream().use { input -> input.copyTo(out) }
                    } ?: return@runCatching false
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(itemUri, values, null, null)
                    true
                } else {
                    val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Babakan09").apply { mkdirs() }
                    val dest = File(dir, fileName)
                    photoFile.inputStream().use { input -> FileOutputStream(dest).use { out -> input.copyTo(out) } }
                    dest.exists() && dest.length() > 0L
                }
            }.getOrDefault(false)

            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    Toast.makeText(
                        this@MainActivity,
                        if (ok) "Foto tersimpan ke Galeri (Babakan09)" else "Gagal menyimpan foto ke galeri",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }.start()
    }

    private fun updateFilterSubtitle(filter: PostCategory) {
        tvSubtitle.text = when (filter) {
            PostCategory.ALL -> "RW 09 • Semua Kabar (@$activeUsername)"
            PostCategory.ANNOUNCEMENT -> "RW 09 • Pengumuman Penting (@$activeUsername)"
            PostCategory.EVENT -> "RW 09 • Kegiatan Warga (@$activeUsername)"
            PostCategory.MARKET -> "RW 09 • Lapak & UMKM (@$activeUsername)"
        }
    }

    private fun showNewPostDialog() {
        val categories = PostCategory.entries.filter { it != PostCategory.ALL }
        val categoryLabels = categories.map { it.label }.toTypedArray()

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }
        val spinnerAdapter = object : ArrayAdapter<String>(
            this@MainActivity,
            android.R.layout.simple_spinner_item,
            categoryLabels
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent) as TextView
                v.setTextColor(0xFFF3F7F4.toInt())
                v.setPadding(dp(12), dp(10), dp(12), dp(10))
                return v
            }

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getDropDownView(position, convertView, parent) as TextView
                v.setBackgroundColor(0xFF161D19.toInt())
                v.setTextColor(0xFFF3F7F4.toInt())
                v.setPadding(dp(14), dp(12), dp(14), dp(12))
                return v
            }
        }.apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }

        val spinner = Spinner(this).apply {
            adapter = spinnerAdapter
            setBackgroundColor(0xFF1E2722.toInt())
            setPopupBackgroundDrawable(ColorDrawable(0xFF161D19.toInt()))
        }
        val etBody = EditText(this).apply {
            hint = "Tulis kabar, kegiatan, atau info lapak warga..."
            setTextColor(0xFFF3F7F4.toInt())
            setHintTextColor(0xFF9FB2A6.toInt())
            minLines = 3
        }
        val previewImg = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(180)
            ).apply {
                topMargin = dp(10)
            }
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(0xFF1E2722.toInt())
            visibility = View.GONE
        }
        val btnRemovePhoto = Button(this).apply {
            text = "Hapus Foto"
            setTextColor(0xFFF3F7F4.toInt())
            setBackgroundResource(R.drawable.bg_btn_secondary_dark)
            visibility = View.GONE
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6)
            }
            layoutParams = lp
            setOnClickListener {
                clearPendingPhoto(deleteFile = true)
            }
        }
        val btnPickPhoto = Button(this).apply {
            text = "Pilih Foto"
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundResource(R.drawable.bg_btn_secondary_dark)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
            }
            layoutParams = lp
            setOnClickListener {
                pickImageLauncher.launch("image/*")
            }
        }

        dialogPreviewImage = previewImg
        dialogRemovePhotoBtn = btnRemovePhoto
        updateDialogPhotoPreview()

        layout.addView(spinner)
        layout.addView(etBody)
        layout.addView(btnPickPhoto)
        layout.addView(previewImg)
        layout.addView(btnRemovePhoto)

        var postPublished = false
        val dialog = AlertDialog.Builder(this)
            .setTitle("Buat Postingan Warga")
            .setView(layout)
            .setPositiveButton("Posting", null)
            .setNegativeButton("Batal", null)
            .create()
        dialog.setOnDismissListener {
            if (!postPublished) {
                clearPendingPhoto(deleteFile = false)
            }
            if (dialogPreviewImage === previewImg) dialogPreviewImage = null
            if (dialogRemovePhotoBtn === btnRemovePhoto) dialogRemovePhotoBtn = null
        }
        dialog.setOnShowListener {
            styleDialog(dialog)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
                val bodyText = etBody.text.toString().trim()
                if (bodyText.isEmpty()) {
                    Toast.makeText(this, "Isi postingan tidak boleh kosong", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val selectedCat = categories.getOrElse(spinner.selectedItemPosition) { PostCategory.EVENT }
                repo.addPost(
                    author = resolveActiveDisplayName(),
                    category = selectedCat,
                    body = bodyText,
                    imagePath = pendingPhotoPath
                )
                postPublished = true
                pendingPhotoPath = null
                resetFeedToAllAndScrollTop()
                Toast.makeText(this, "Postingan warga diterbitkan", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun resetFeedToAllAndScrollTop() {
        showFeedPage()
        currentFilter = PostCategory.ALL
        updateFilterSubtitle(currentFilter)
        renderPosts(currentFeedCategoryFilter)
        rvPosts.scrollToPosition(0)
    }

    private lateinit var currentFeedCategoryFilter: PostCategory
    private var activeFeedCategory: String = "Semua"
    private var sortFeedByPopular: Boolean = false

    private fun loadBookmarkedPostIds(): MutableSet<String> {
        val prefs = getSharedPreferences("babakan09_feed_bookmarks", MODE_PRIVATE)
        val raw = prefs.getStringSet("bookmarked_ids", emptySet()).orEmpty()
        return raw.toMutableSet()
    }

    private fun toggleBookmarkPostId(postId: String): Boolean {
        if (postId.isBlank()) return false
        val prefs = getSharedPreferences("babakan09_feed_bookmarks", MODE_PRIVATE)
        val set = loadBookmarkedPostIds()
        val nowSaved = if (set.contains(postId)) {
            set.remove(postId)
            false
        } else {
            set.add(postId)
            true
        }
        prefs.edit().putStringSet("bookmarked_ids", set).apply()
        return nowSaved
    }

    private fun attachFeedFilterBarIfNeeded(currentFilter: String = "") {
        if (!::containerFeed.isInitialized) return
        val feedGroup = containerFeed as? android.view.ViewGroup ?: return
        if (feedGroup.findViewWithTag<View>("babakan09_feed_filter_bar") != null) return

        val categories = listOf("Semua", "Info RW", "Kegiatan", "Lapak", "Tersimpan")
        val scroll = android.widget.HorizontalScrollView(this).apply {
            tag = "babakan09_feed_filter_bar"
            isHorizontalScrollBarEnabled = false
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }

        val chipButtons = mutableListOf<android.widget.Button>()
        fun refreshChipStyles() {
            chipButtons.forEach { btn ->
                val selected = btn.text.toString() == activeFeedCategory
                btn.setBackgroundColor(
                    android.graphics.Color.parseColor(if (selected) "#1F6E43" else "#1A241F")
                )
                btn.setTextColor(
                    android.graphics.Color.parseColor(if (selected) "#FFFFFF" else "#B8C9BF")
                )
            }
        }

        categories.forEach { cat ->
            val btn = android.widget.Button(this).apply {
                text = cat
                textSize = 12f
                isAllCaps = false
                setPadding(dp(14), dp(4), dp(14), dp(4))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(34)
                ).apply {
                    rightMargin = dp(8)
                }
                setOnClickListener {
                    activeFeedCategory = cat
                    refreshChipStyles()
                    renderPosts(currentFeedCategoryFilter)
                }
            }
            chipButtons.add(btn)
            row.addView(btn)
        }

        val btnSort = android.widget.Button(this).apply {
            text = if (sortFeedByPopular) "Urut: Populer" else "Urut: Terbaru"
            textSize = 12f
            isAllCaps = false
            setBackgroundColor(android.graphics.Color.parseColor("#24312B"))
            setTextColor(android.graphics.Color.parseColor("#E6EFE9"))
            setPadding(dp(12), dp(4), dp(12), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(34)
            )
            setOnClickListener {
                sortFeedByPopular = !sortFeedByPopular
                text = if (sortFeedByPopular) "Urut: Populer" else "Urut: Terbaru"
                renderPosts(currentFeedCategoryFilter)
            }
        }
        row.addView(btnSort)
        val btnRefresh = android.widget.Button(this).apply {
            text = "↻ Segarkan"
            textSize = 12f
            isAllCaps = false
            setBackgroundColor(android.graphics.Color.parseColor("#183326"))
            setTextColor(android.graphics.Color.parseColor("#9EE8BE"))
            setPadding(dp(12), dp(4), dp(12), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(34)
            ).apply {
                leftMargin = dp(8)
            }
            setOnClickListener {
                Toast.makeText(this@MainActivity, "Memuat postingan & komentar terbaru...", Toast.LENGTH_SHORT).show()
                syncFeedFromRemote {
                    renderPosts(currentFeedCategoryFilter)
                    Toast.makeText(this@MainActivity, "Beranda diperbarui", Toast.LENGTH_SHORT).show()
                }
            }
        }
        row.addView(btnRefresh)
        refreshChipStyles()
        scroll.addView(row)
        feedGroup.addView(scroll, 0)
    }

    private fun syncFeedFromRemote(onSynced: (() -> Unit)? = null) {
        repo.refreshFromRemote(currentFilter) { result ->
            if (result is com.adiessetiawan.babakan09.network.DataResult.Success && !isFinishing && !isDestroyed) {
                runOnUiThread {
                    renderPosts(currentFeedCategoryFilter)
                    onSynced?.invoke()
                }
            }
        }
    }

    private fun renderPosts(filter: PostCategory) {
        currentFeedCategoryFilter = filter
        updateNotificationBadge()
        val keyword = if (::etSearchFeed.isInitialized) etSearchFeed.text?.toString()?.trim()?.lowercase().orEmpty() else ""
        val bookmarks = loadBookmarkedPostIds()
        val filteredList = repo.getPosts(filter).filter { post ->
            val matchesKeyword = keyword.isEmpty() ||
                post.author.lowercase().contains(keyword) ||
                post.body.lowercase().contains(keyword) ||
                post.category.label.lowercase().contains(keyword)
            if (!matchesKeyword) return@filter false

            val catLabel = post.category.label.lowercase()
            val hay = "${post.author} ${post.body} ${post.category.label}".lowercase()
            when (activeFeedCategory) {
                "Semua" -> true
                "Tersimpan" -> post.id.isNotBlank() && bookmarks.contains(post.id)
                "Info RW" -> catLabel.contains("info") || catLabel.contains("rw") ||
                    listOf("rw", "rt", "pengumuman", "warga", "edaran", "rapat").any { hay.contains(it) }
                "Kegiatan" -> catLabel.contains("kegiatan") || catLabel.contains("bakti") ||
                    listOf("kerja bakti", "ronda", "voli", "lomba", "karang taruna", "gotong royong").any { hay.contains(it) }
                "Lapak" -> catLabel.contains("lapak") || catLabel.contains("umkm") ||
                    listOf("nasi", "jualan", "lapak", "pesanan", "harga", "promo", "warung", "toko", "kub").any { hay.contains(it) }
                else -> true
            }
        }
        val latestPosts = if (sortFeedByPopular) {
            filteredList.sortedByDescending { post ->
                val likes = runCatching {
                    (post.javaClass.getMethod("getLikesCount").invoke(post) as? Number)?.toInt()
                        ?: (post.javaClass.getMethod("getLikeCount").invoke(post) as? Number)?.toInt()
                        ?: 0
                }.getOrDefault(0)
                val comments = runCatching {
                    (post.javaClass.getMethod("getCommentsCount").invoke(post) as? Number)?.toInt()
                        ?: (post.javaClass.getMethod("getCommentCount").invoke(post) as? Number)?.toInt()
                        ?: (post.javaClass.getMethod("getComments").invoke(post) as? List<*>)?.size
                        ?: 0
                }.getOrDefault(0)
                likes * 2 + comments
            }
        } else {
            filteredList
        }
        val existingAdapter = rvPosts.adapter as? FeedPostAdapter
        if (existingAdapter == null) {
            rvPosts.adapter = FeedPostAdapter(
                items = latestPosts,
                onLikeClick = { post -> repo.toggleLike(post.id); renderPosts(filter); syncFeedFromRemote() },
                onPostClick = { post -> showPostDetailDialog(post.id) },
                onMoreClick = { post -> showPostMediaOptionsDialog(post) },
                isOwnedPost = ::isOwnedByCurrentUser
            )
        } else {
            existingAdapter.updateItems(latestPosts)
        }
    }

    private fun styleDialog(dialog: AlertDialog, accentPositive: Boolean = true) {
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
                setBackgroundResource(if (accentPositive) R.drawable.bg_btn_primary_green else R.drawable.bg_btn_secondary_dark)
                setPadding(dp(18), dp(8), dp(18), dp(8))
            }
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.apply {
                setTextColor(0xFFC7D8CE.toInt())
                setBackgroundResource(R.drawable.bg_btn_secondary_dark)
                setPadding(dp(16), dp(8), dp(16), dp(8))
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
