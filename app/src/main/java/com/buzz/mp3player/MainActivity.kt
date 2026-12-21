package com.buzz.mp3player

import android.content.Intent
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.util.Log
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var folderPathText: TextView
    private lateinit var trackList: RecyclerView
    private lateinit var emptyState: View
    private lateinit var trackAdapter: TrackAdapter
    private lateinit var nowPlayingText: TextView
    private lateinit var playStateText: TextView
    private lateinit var playStateDot: View
    private lateinit var trackPositionText: TextView
    private lateinit var timeElapsedText: TextView
    private lateinit var timeTotalText: TextView
    private lateinit var trackCountText: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var playPauseBtn: ImageButton
    private lateinit var prevBtn: ImageButton
    private lateinit var nextBtn: ImageButton
    private lateinit var rewindBtn: View
    private lateinit var forwardBtn: View
    private lateinit var locateCurrentBtn: View
    private lateinit var playModeBtn: View
    private lateinit var playModeText: TextView
    private lateinit var recentFoldersBtn: View
    private lateinit var pickFolderBtn: View
    private lateinit var gainMinusBtn: TextView
    private lateinit var gainPlusBtn: TextView
    private lateinit var gainResetBtn: View
    private lateinit var gainValueText: TextView
    private lateinit var gainHintText: TextView
    private lateinit var gainWarningBanner: View

    /** 倍速档位与对应控件，顺序即界面从左到右的顺序。
     *  增删档位时同步 PlaybackStore.SUPPORTED_SPEEDS（合法值白名单） */
    private val speedOptions = listOf(
        1.0f to R.id.speedChip1,
        1.25f to R.id.speedChip125,
        1.5f to R.id.speedChip15,
        2.0f to R.id.speedChip2,
        3.0f to R.id.speedChip3
    )
    private val speedButtons = mutableListOf<TextView>()

    private var folderKey: String? = null
    private var currentFiles: List<File> = emptyList()
    private var currentIndex: Int = -1
    private var savedPositionMs: Int = 0
    private var currentDurationMs: Int = 0
    private var isPlaying: Boolean = false
    private var seekBarTracking: Boolean = false
    private var playMode: Int = PlaybackStore.PLAY_MODE_SEQUENTIAL

    private val REQUEST_ALL_FILES = 1001
    private val SKIP_BACK_MS = 15_000
    private val SKIP_FORWARD_MS = 30_000
    private val SAFE_GAIN_WARN_DB = 6

    private val updateHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private val updateRunnable = object : Runnable {
        override fun run() {
            if (isPlaying && PlaybackService.isActive && PlaybackService.hasLivePosition && !seekBarTracking && currentIndex >= 0 && currentIndex < currentFiles.size) {
                val pos = PlaybackService.currentPosition
                val dur = PlaybackService.duration
                if (dur > 0) {
                    currentDurationMs = dur
                    seekBar.max = dur
                    seekBar.progress = pos
                    timeElapsedText.text = formatTime(pos)
                    timeTotalText.text = formatTime(dur)
                    nowPlayingText.text = currentFiles[currentIndex].name
                } else {
                    nowPlayingText.text = currentFiles[currentIndex].name
                }
                // 进度写盘只由 PlaybackService 负责，这里只刷新界面
            }
            updateHandler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // Android 15 (targetSdk 35) 强制 edge-to-edge，statusBarColor 已废弃无效，
        // 状态栏背后露出的是根布局的浅色背景。界面没有 values-night、恒为浅色，
        // 因此显式要求系统把状态栏图标画成深色，否则夜间模式下会白底白图标。
        WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = true

        folderPathText = findViewById(R.id.folderPathText)
        trackList = findViewById(R.id.trackList)
        emptyState = findViewById(R.id.emptyState)
        nowPlayingText = findViewById(R.id.nowPlayingText)
        playStateText = findViewById(R.id.playStateText)
        playStateDot = findViewById(R.id.playStateDot)
        trackPositionText = findViewById(R.id.trackPositionText)
        timeElapsedText = findViewById(R.id.timeElapsedText)
        timeTotalText = findViewById(R.id.timeTotalText)
        trackCountText = findViewById(R.id.trackCountText)
        seekBar = findViewById(R.id.seekBar)
        playPauseBtn = findViewById(R.id.playPauseBtn)
        prevBtn = findViewById(R.id.prevBtn)
        nextBtn = findViewById(R.id.nextBtn)
        rewindBtn = findViewById(R.id.rewindBtn)
        forwardBtn = findViewById(R.id.forwardBtn)
        locateCurrentBtn = findViewById(R.id.locateCurrentBtn)
        playModeBtn = findViewById(R.id.playModeBtn)
        playModeText = findViewById(R.id.playModeText)
        recentFoldersBtn = findViewById(R.id.recentFoldersBtn)
        pickFolderBtn = findViewById(R.id.pickFolderBtn)

        // 连续播放模式切换
        playMode = PlaybackStore.getPlayMode()
        applyPlayModeUi(playMode)
        playModeBtn.setOnClickListener {
            playMode = (playMode + 1) % 3
            PlaybackStore.savePlayMode(playMode)
            applyPlayModeUi(playMode)
        }

        // 倍速分段按钮：写入由 PlaybackService 统一负责，界面只负责选中态与读盘恢复
        for ((speed, id) in speedOptions) {
            val chip = findViewById<TextView>(id)
            speedButtons.add(chip)
            chip.setOnClickListener {
                PlaybackService.setSpeed(this@MainActivity, speed)
                applySpeedUi(speed)
            }
        }
        applySpeedUi(PlaybackStore.getSpeed())

        // 音量增益：点一次 ±2dB，点中间数值归零，Service 落盘并实时应用
        gainMinusBtn = findViewById(R.id.gainMinusBtn)
        gainPlusBtn = findViewById(R.id.gainPlusBtn)
        gainResetBtn = findViewById(R.id.gainResetBtn)
        gainValueText = findViewById(R.id.gainValue)
        gainHintText = findViewById(R.id.gainHintText)
        gainWarningBanner = findViewById(R.id.gainWarningBanner)

        gainMinusBtn.setOnClickListener { adjustGain(-PlaybackStore.GAIN_STEP_DB) }
        gainPlusBtn.setOnClickListener { adjustGain(PlaybackStore.GAIN_STEP_DB) }
        gainResetBtn.setOnClickListener {
            if (PlaybackStore.getGain() != 0) {
                PlaybackService.setGain(this, 0)
                applyGainUi(0)
                Toast.makeText(this, "增益已归零", Toast.LENGTH_SHORT).show()
            }
        }
        applyGainUi(PlaybackStore.getGain())

        trackAdapter = TrackAdapter { index -> playTrackAt(index) }
        trackList.layoutManager = LinearLayoutManager(this)
        trackList.adapter = trackAdapter

        pickFolderBtn.setOnClickListener {
            if (!Environment.isExternalStorageManager()) {
                requestAllFilesAccess()
            } else {
                showFolderPicker(Environment.getExternalStorageDirectory())
            }
        }

        recentFoldersBtn.setOnClickListener {
            showRecentFoldersDialog()
        }

        locateCurrentBtn.setOnClickListener {
            if (currentIndex >= 0 && currentIndex < currentFiles.size) {
                trackList.smoothScrollToPosition(currentIndex)
            }
        }

        playPauseBtn.setOnClickListener { togglePlayPause() }
        prevBtn.setOnClickListener { playPrev() }
        nextBtn.setOnClickListener { playNext() }
        rewindBtn.setOnClickListener { skipBy(-SKIP_BACK_MS) }
        forwardBtn.setOnClickListener { skipBy(SKIP_FORWARD_MS) }

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && currentIndex >= 0 && currentIndex < currentFiles.size) {
                    // 拖动过程中就同步续播起点，避免松手事件未到达时位置回退
                    savedPositionMs = progress
                    timeElapsedText.text = formatTime(progress)
                    timeTotalText.text = formatTime(seekBar.max)
                    nowPlayingText.text = currentFiles[currentIndex].name
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) { seekBarTracking = true }
            override fun onStopTrackingTouch(sb: SeekBar?) {
                seekBarTracking = false
                val pos = seekBar.progress
                savedPositionMs = pos
                val fk = folderKey
                if (fk != null && currentIndex >= 0 && currentIndex < currentFiles.size) {
                    PlaybackService.seekTo(this@MainActivity, pos, fk, currentFiles[currentIndex].name)
                }
            }
        })

        PlaybackService.onTrackComplete = {
            when (playMode) {
                PlaybackStore.PLAY_MODE_REPEAT_ONE -> {
                    if (currentIndex >= 0 && currentIndex < currentFiles.size) {
                        playTrackAt(currentIndex, 0)
                    }
                }
                PlaybackStore.PLAY_MODE_STOP_AFTER_CURRENT -> {
                    isPlaying = false
                    savedPositionMs = 0
                    seekBar.progress = 0
                    timeElapsedText.text = "0:00"
                    syncPlayStateUi("播完已暂停")
                    PlaybackService.clearProgress()
                }
                else -> {
                    if (currentIndex < currentFiles.size - 1) {
                        playTrackAt(currentIndex + 1)
                    } else {
                        isPlaying = false
                        syncPlayStateUi("播放完毕")
                        timeElapsedText.text = "0:00"
                        timeTotalText.text = "0:00"
                        PlaybackService.clearProgress()
                    }
                }
            }
        }
        PlaybackService.onTrackError = {
            isPlaying = false
            syncPlayStateUi("播放出错")
            nowPlayingText.text = "播放出错，请重试"
            timeElapsedText.text = "0:00"
            timeTotalText.text = "0:00"
        }
        PlaybackService.onSpeedUnsupported = {
            applySpeedUi(PlaybackStore.getSpeed())
            Toast.makeText(this, "设备不支持该倍速，已恢复 1×", Toast.LENGTH_SHORT).show()
        }
        // 外部暂停（蓝牙断开/锁屏/通知栏）时同步按钮图标与列表状态
        PlaybackService.onPlaybackPaused = {
            isPlaying = false
            syncPlayStateUi()
        }
        updateHandler.post(updateRunnable)

        if (!Environment.isExternalStorageManager()) {
            requestAllFilesAccess()
            updateEmptyStateVisibility()
        } else {
            autoLoadSavedFolder()
        }

        updateRecentFoldersBtnVisibility()
    }

    /** 统一同步播放按钮、状态徽章与列表播放态图标 */
    private fun syncPlayStateUi(customLabel: String? = null) {
        playPauseBtn.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        val label = customLabel ?: when {
            isPlaying -> "正在播放"
            currentIndex >= 0 -> "已暂停"
            else -> "未播放"
        }
        playStateText.text = label
        playStateDot.alpha = if (isPlaying) 1.0f else 0.4f

        trackPositionText.text = if (currentIndex >= 0 && currentFiles.isNotEmpty()) {
            "第 ${currentIndex + 1} / ${currentFiles.size} 首"
        } else {
            ""
        }

        if (trackAdapter.isPlaying != isPlaying || trackAdapter.highlightIndex != currentIndex) {
            trackAdapter.isPlaying = isPlaying
            trackAdapter.highlightIndex = currentIndex
            trackAdapter.notifyDataSetChanged()
        }
    }

    /** 刷新连续播放模式文案 */
    private fun applyPlayModeUi(mode: Int) {
        playModeText.text = when (mode) {
            PlaybackStore.PLAY_MODE_REPEAT_ONE -> "单曲循环"
            PlaybackStore.PLAY_MODE_STOP_AFTER_CURRENT -> "播完暂停"
            else -> "顺序连播"
        }
    }

    /** 控制空状态占位与列表显示 */
    private fun updateEmptyStateVisibility() {
        val empty = currentFiles.isEmpty()
        emptyState.visibility = if (empty) View.VISIBLE else View.GONE
        trackList.visibility = if (empty) View.GONE else View.VISIBLE
        locateCurrentBtn.visibility = if (empty) View.GONE else View.VISIBLE
    }

    /** 快退 / 快进指定毫秒 */
    private fun skipBy(deltaMs: Int) {
        val fk = folderKey
        if (fk == null || currentIndex < 0 || currentIndex >= currentFiles.size) {
            Toast.makeText(this, "请先选择文件夹", Toast.LENGTH_SHORT).show()
            return
        }
        val dur = if (PlaybackService.hasLivePosition && PlaybackService.duration > 0) {
            PlaybackService.duration
        } else {
            currentDurationMs
        }
        val cur = if (PlaybackService.hasLivePosition && PlaybackService.isActive) {
            PlaybackService.currentPosition
        } else {
            savedPositionMs
        }
        val target = (cur + deltaMs).coerceIn(0, if (dur > 0) dur else Int.MAX_VALUE)
        savedPositionMs = target
        if (dur > 0) {
            seekBar.max = dur
            seekBar.progress = target
            timeElapsedText.text = formatTime(target)
            timeTotalText.text = formatTime(dur)
        }
        PlaybackService.seekTo(this, target, fk, currentFiles[currentIndex].name)
    }

    /** 显示或隐藏"最近播放"按钮：有最近文件夹时才显示 */
    private fun updateRecentFoldersBtnVisibility() {
        val recent = PlaybackStore.getRecentFolders()
        recentFoldersBtn.visibility = if (recent.isNotEmpty()) View.VISIBLE else View.GONE
    }

    /** 弹出最近播放过的文件夹列表供用户选择 */
    private fun showRecentFoldersDialog() {
        val recent = PlaybackStore.getRecentFolders()
        if (recent.isEmpty()) {
            Toast.makeText(this, "没有最近播放过的文件夹", Toast.LENGTH_SHORT).show()
            return
        }

        // 过滤掉已不存在或没有MP3的文件夹，并获取显示名
        val validItems = recent.mapNotNull { path ->
            val dir = File(path)
            if (dir.exists() && dir.isDirectory) {
                val mp3Count = dir.listFiles()?.filter {
                    it.name.endsWith(".mp3", ignoreCase = true) && it.isFile
                }?.size ?: 0
                if (mp3Count > 0) {
                    Triple(path, dir.name, mp3Count)
                } else {
                    PlaybackStore.removeRecentFolder(path)
                    null
                }
            } else {
                PlaybackStore.removeRecentFolder(path)
                null
            }
        }

        if (validItems.isEmpty()) {
            updateRecentFoldersBtnVisibility()
            Toast.makeText(this, "没有最近播放过的文件夹", Toast.LENGTH_SHORT).show()
            return
        }

        val displayNames = validItems.map { "${it.second}（${it.third}首）" }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("最近播放过的文件夹")
            .setItems(displayNames) { _, which ->
                loadFolderFromPath(validItems[which].first)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun requestAllFilesAccess() {
        AlertDialog.Builder(this)
            .setTitle("需要文件访问权限")
            .setMessage("为了读取MP3文件，需要授予「所有文件访问」权限。请在设置页面中开启。")
            .setPositiveButton("去设置") { _, _ ->
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:com.buzz.mp3player"))
                startActivityForResult(intent, REQUEST_ALL_FILES)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_ALL_FILES) {
            if (Environment.isExternalStorageManager()) {
                Toast.makeText(this, "权限已授予", Toast.LENGTH_SHORT).show()
                autoLoadSavedFolder()
            } else {
                Toast.makeText(this, "未获得权限，无法读取文件", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun autoLoadSavedFolder() {
        val savedPath = PlaybackStore.getSavedFolderPath()
        if (savedPath != null && savedPath.isNotEmpty()) {
            val dir = File(savedPath)
            if (dir.exists() && dir.isDirectory) {
                loadFolderFromPath(savedPath)
                return
            }
        }
        folderPathText.text = "请选择包含MP3文件的文件夹"
        updateEmptyStateVisibility()
    }

    private fun showFolderPicker(currentDir: File) {
        val dirs = currentDir.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.sortedBy { it.name }
            ?: emptyList()

        val items = mutableListOf<String>()
        if (currentDir.absolutePath != Environment.getExternalStorageDirectory().absolutePath) {
            items.add(".. (上级目录)")
        }
        items.addAll(dirs.map { it.name })

        val title = currentDir.absolutePath

        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(items.toTypedArray()) { _, which ->
                val selectedName = items[which]
                if (selectedName == ".. (上级目录)") {
                    showFolderPicker(currentDir.parentFile ?: currentDir)
                } else {
                    val subDir = dirs.first { it.name == selectedName }
                    showFolderPicker(subDir)
                }
            }
            .setPositiveButton("选择此文件夹") { _, _ ->
                loadFolderFromPath(currentDir.absolutePath)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /** 从文件本身读时长，不依赖播放器的内存状态 */
    private fun getMp3DurationMs(file: File): Int {
        return try {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(file.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toIntOrNull() ?: 0
            retriever.release()
            durationMs
        } catch (e: Exception) {
            0
        }
    }

    private fun getMp3Duration(file: File): String {
        return formatTime(getMp3DurationMs(file))
    }

    private fun loadFolderFromPath(path: String) {
        val dir = File(path)
        val files = dir.listFiles()
            ?.filter { it.name.endsWith(".mp3", ignoreCase = true) && it.isFile }
            ?.sortedBy { it.name }
            ?: emptyList()

        if (files.isEmpty()) {
            Toast.makeText(this, "该文件夹没有MP3文件", Toast.LENGTH_SHORT).show()
            updateEmptyStateVisibility()
            return
        }

        // 由 Service 在内部完成「先按旧 key 保存 → 再换成新 key」，避免写错文件夹
        PlaybackService.switchFolder(this, path)

        folderKey = path
        currentFiles = files
        folderPathText.text = dir.name
        PlaybackStore.saveFolderPath(path)
        PlaybackStore.addRecentFolder(path)
        updateRecentFoldersBtnVisibility()

        val durationMsList = files.map { getMp3DurationMs(it) }
        val durations = durationMsList.map { formatTime(it) }
        val totalMs = durationMsList.sumOf { it.toLong() }

        trackAdapter.updateFiles(
            files.map { it.name },
            files.map { Uri.fromFile(it) },
            durations
        )

        trackCountText.text = "${files.size} 首 · 共 ${formatTotalDuration(totalMs)}"
        updateEmptyStateVisibility()

        val savedFile = PlaybackStore.getSavedFile(path)
        val savedPos = PlaybackStore.getSavedPosition(path)
        Log.i("MainActivity", "loadFolderFromPath: path=$path, savedFile=$savedFile, savedPos=$savedPos")
        currentIndex = -1
        isPlaying = false
        savedPositionMs = 0

        val targetIdx = if (!savedFile.isNullOrEmpty()) {
            val found = files.indexOfFirst { it.name == savedFile }
            if (found >= 0) found else 0
        } else {
            0
        }
        val restorePos = if (!savedFile.isNullOrEmpty() && files[targetIdx].name == savedFile) savedPos else 0

        currentIndex = targetIdx
        savedPositionMs = restorePos
        currentDurationMs = durationMsList[targetIdx]
        nowPlayingText.text = files[targetIdx].name
        seekBar.max = currentDurationMs
        seekBar.progress = restorePos.coerceAtMost(currentDurationMs)
        timeElapsedText.text = formatTime(restorePos)
        timeTotalText.text = durations[targetIdx]
        syncPlayStateUi()
    }

    private fun playTrackAt(index: Int, positionMs: Int = 0) {
        if (index < 0 || index >= currentFiles.size) return
        currentIndex = index
        val file = currentFiles[index]
        val trackName = file.name
        nowPlayingText.text = trackName
        val durMs = getMp3DurationMs(file)
        if (durMs > 0) {
            currentDurationMs = durMs
            seekBar.max = durMs
            seekBar.progress = positionMs.coerceAtMost(durMs)
            timeElapsedText.text = formatTime(positionMs)
            timeTotalText.text = formatTime(durMs)
        }
        PlaybackService.play(this, Uri.fromFile(file), positionMs, trackName)
        isPlaying = true
        syncPlayStateUi()
    }

    private fun togglePlayPause() {
        if (currentIndex < 0) {
            Toast.makeText(this, "请先选择文件夹", Toast.LENGTH_SHORT).show()
            return
        }
        if (isPlaying && PlaybackService.isActive) {
            PlaybackService.pause(this)
            isPlaying = false
            savedPositionMs = PlaybackService.currentPosition
            syncPlayStateUi()
        } else {
            if (PlaybackService.hasLivePosition) {
                PlaybackService.resume(this)
                isPlaying = true
                syncPlayStateUi()
            } else {
                playTrackAt(currentIndex, savedPositionMs)
            }
        }
    }

    private fun playPrev() {
        if (currentIndex > 0) playTrackAt(currentIndex - 1)
        else Toast.makeText(this, "已经是第一首", Toast.LENGTH_SHORT).show()
    }

    private fun playNext() {
        if (currentIndex < currentFiles.size - 1) playTrackAt(currentIndex + 1)
        else Toast.makeText(this, "已经是最后一首", Toast.LENGTH_SHORT).show()
    }

    private fun formatTime(ms: Int): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s)
        else String.format("%d:%02d", m, s)
    }

    private fun formatTotalDuration(totalMs: Long): String {
        val totalMin = (totalMs / 60_000L).coerceAtLeast(0L)
        val h = totalMin / 60L
        val m = totalMin % 60L
        return if (h > 0) "${h}小时${m}分" else "${m}分钟"
    }

    /** 按当前档位刷新 5 个 chip 的选中态。倍速是全局设置，切曲/换文件夹不重置 */
    private fun applySpeedUi(speed: Float) {
        for (i in speedButtons.indices) {
            val selected = kotlin.math.abs(speedOptions[i].first - speed) < 0.01f
            val chip = speedButtons[i]
            chip.setBackgroundResource(
                if (selected) R.drawable.bg_speed_chip_selected else R.drawable.bg_speed_chip_normal
            )
            chip.setTextColor(
                if (selected) Color.parseColor("#FFFFFF")
                else Color.parseColor("#1E4FD6")
            )
            chip.isSelected = selected
        }
    }

    /** 点按 ± 调整增益，交给 Service 落盘+应用，界面只更新数字与提示状态 */
    private fun adjustGain(delta: Int) {
        val current = PlaybackStore.getGain()
        val next = (current + delta).coerceIn(PlaybackStore.GAIN_MIN_DB, PlaybackStore.GAIN_MAX_DB)
        if (next == current) {
            return
        }
        PlaybackService.setGain(this, next)
        applyGainUi(next)
    }

    /** 刷新增益数值、边界禁用态、归零提示和高增益警告条 */
    private fun applyGainUi(db: Int) {
        val text = when {
            db > 0 -> "+$db dB"
            db < 0 -> "−${-db} dB"
            else -> "0 dB"
        }
        gainValueText.text = text

        val atMin = db <= PlaybackStore.GAIN_MIN_DB
        val atMax = db >= PlaybackStore.GAIN_MAX_DB
        gainMinusBtn.isEnabled = !atMin
        gainMinusBtn.alpha = if (atMin) 0.4f else 1.0f
        gainPlusBtn.isEnabled = !atMax
        gainPlusBtn.alpha = if (atMax) 0.4f else 1.0f

        if (db > SAFE_GAIN_WARN_DB) {
            gainWarningBanner.visibility = View.VISIBLE
            gainResetBtn.setBackgroundResource(R.drawable.bg_gain_reset_warning)
            gainValueText.setTextColor(Color.parseColor("#92400E"))
            gainHintText.setTextColor(Color.parseColor("#92400E"))
            gainHintText.text = if (atMax) "已达上限 · 点击归零" else "高增益 · 点击归零"
        } else {
            gainWarningBanner.visibility = View.GONE
            gainResetBtn.setBackgroundResource(R.drawable.bg_speed_chip_normal)
            gainValueText.setTextColor(Color.parseColor("#1E4FD6"))
            gainHintText.setTextColor(Color.parseColor("#4E5268"))
            gainHintText.text = if (atMin) "已达下限 · 点击归零" else "-10 ~ +24dB · 点击归零"
        }
    }

    /**
     * 界面只负责恢复显示，绝不写进度。
     */
    override fun onResume() {
        super.onResume()
        applySpeedUi(PlaybackStore.getSpeed())
        applyGainUi(PlaybackStore.getGain())
        playMode = PlaybackStore.getPlayMode()
        applyPlayModeUi(playMode)

        if (PlaybackService.isActive && PlaybackService.hasLivePosition && currentIndex >= 0 && currentIndex < currentFiles.size) {
            isPlaying = true
            val pos = PlaybackService.currentPosition
            val dur = PlaybackService.duration
            if (dur > 0) {
                currentDurationMs = dur
                seekBar.max = dur
                seekBar.progress = pos
                timeElapsedText.text = formatTime(pos)
                timeTotalText.text = formatTime(dur)
            }
            nowPlayingText.text = currentFiles[currentIndex].name
            syncPlayStateUi()
        } else if (currentIndex >= 0 && currentIndex < currentFiles.size) {
            isPlaying = false
            val savedPos = folderKey?.let { PlaybackStore.getSavedPosition(it) } ?: 0
            savedPositionMs = savedPos
            if (currentDurationMs > 0) {
                seekBar.max = currentDurationMs
                seekBar.progress = savedPos.coerceAtMost(currentDurationMs)
                timeElapsedText.text = formatTime(savedPos)
                timeTotalText.text = formatTime(currentDurationMs)
            }
            nowPlayingText.text = currentFiles[currentIndex].name
            syncPlayStateUi()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        updateHandler.removeCallbacks(updateRunnable)
        PlaybackService.onTrackComplete = null
        PlaybackService.onTrackError = null
        PlaybackService.onSpeedUnsupported = null
        PlaybackService.onPlaybackPaused = null
    }
}
