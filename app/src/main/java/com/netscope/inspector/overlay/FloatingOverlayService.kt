package com.netscope.inspector.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.netscope.inspector.MainActivity
import com.netscope.inspector.NetScopeApp
import com.netscope.inspector.R
import com.netscope.inspector.analysis.MediaDetector
import com.netscope.inspector.data.TrafficRecord
import com.netscope.inspector.media.DlnaDevice
import com.netscope.inspector.media.MediaActionsHelper
import com.netscope.inspector.media.TvCastManager
import com.netscope.inspector.ui.theme.formatBytes
import com.netscope.inspector.vpn.CaptureVpnService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

class FloatingOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var bubbleView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var bubbleBadgeText: TextView? = null
    private var bubbleRingBg: GradientDrawable? = null

    private var panelView: View? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var vpnStatusLabel: TextView? = null
    private var vpnActionBtn: TextView? = null
    private var mediaListContainer: LinearLayout? = null
    private var mediaCountTitle: TextView? = null

    // TV Cast sub-view inside the panel
    private var castOverlayContainer: LinearLayout? = null
    private var mediaScrollView: ScrollView? = null
    private var activeCastRecord: TrafficRecord? = null

    private var latestMedia: List<TrafficRecord> = emptyList()
    private var isVpnActive: Boolean = false
    private var isExpanded: Boolean = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification())

        val app = application as NetScopeApp
        app.repository.setOverlayRunning(true)

        if (bubbleView == null) {
            createBubbleView()
            observeLiveState()
        }

        return START_STICKY
    }

    private fun observeLiveState() {
        val repo = (application as NetScopeApp).repository

        serviceScope.launch {
            repo.isVpnRunning.collectLatest { running ->
                isVpnActive = running
                updateVpnIndicators()
            }
        }

        serviceScope.launch {
            repo.mediaTraffic.collectLatest { list ->
                latestMedia = list
                updateBubbleBadge(list.size)
                if (isExpanded && activeCastRecord == null) {
                    renderMediaItems()
                }
            }
        }
    }

    private fun createBubbleView() {
        val sizePx = dp(58)
        val root = FrameLayout(this).apply {
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        val ringBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(COLOR_SURFACE)
            setStroke(dp(2), COLOR_SECONDARY)
        }
        bubbleRingBg = ringBg

        val circle = FrameLayout(this).apply {
            background = ringBg
            elevation = dp(8).toFloat()
            layoutParams = FrameLayout.LayoutParams(sizePx, sizePx)
        }

        val icon = ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher_foreground)
            layoutParams = FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER)
        }
        circle.addView(icon)
        root.addView(circle)

        val badge = TextView(this).apply {
            text = "0"
            setTextColor(Color.WHITE)
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(COLOR_DANGER)
            }
            layoutParams = FrameLayout.LayoutParams(dp(20), dp(20), Gravity.TOP or Gravity.END)
        }
        bubbleBadgeText = badge
        root.addView(badge)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(180)
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        root.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) {
                        moved = true
                        params.x = initialX + dx
                        params.y = initialY + dy
                        try {
                            windowManager.updateViewLayout(root, params)
                        } catch (_: Exception) {
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        togglePanel()
                    }
                    true
                }
                else -> false
            }
        }

        bubbleView = root
        bubbleParams = params
        windowManager.addView(root, params)
        updateVpnIndicators()
    }

    private fun togglePanel() {
        if (isExpanded) {
            hidePanel()
        } else {
            showPanel()
        }
    }

    private fun showPanel() {
        if (panelView != null) return
        isExpanded = true
        activeCastRecord = null

        val dm = resources.displayMetrics
        val panelWidth = (dm.widthPixels * 0.92f).toInt()
        val panelMaxHeight = (dm.heightPixels * 0.72f).toInt()

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = GradientDrawable().apply {
                setColor(COLOR_BG)
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), COLOR_BORDER)
            }
            elevation = dp(12).toFloat()
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }

        // 1. Header Row
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val titleTv = TextView(this).apply {
            text = "NetScope • القائمة الطافية"
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
        }
        val statusTv = TextView(this).apply {
            textSize = 11f
        }
        vpnStatusLabel = statusTv
        titleCol.addView(titleTv)
        titleCol.addView(statusTv)
        header.addView(titleCol)

        header.addView(makeSmallPill("تصغير", COLOR_SURFACE_ELEVATED, COLOR_TEXT_PRIMARY) {
            hidePanel()
        })
        header.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(6), 1) })
        header.addView(makeSmallPill("إخفاء", COLOR_DANGER, Color.WHITE) {
            stopSelf()
        })
        card.addView(header)

        card.addView(spacer(10))

        // 2. VPN Toggle + Quick Feature Navigation
        val vpnBtn = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener {
                if (isVpnActive) {
                    val stopIntent = Intent(this@FloatingOverlayService, CaptureVpnService::class.java).apply {
                        action = CaptureVpnService.ACTION_STOP
                    }
                    startService(stopIntent)
                } else {
                    openAppTab(tabIndex = 0, autoStartVpn = true)
                }
            }
        }
        vpnActionBtn = vpnBtn
        card.addView(vpnBtn)

        card.addView(spacer(10))

        // Quick shortcuts to all app features
        val navScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val tabs = listOf(
            0 to "التطبيقات",
            1 to "السجل",
            2 to "الوسائط",
            3 to "التحليل",
            4 to "الإعدادات"
        )
        tabs.forEach { (tabIdx, label) ->
            val chip = makeSmallPill(label, COLOR_SURFACE_ELEVATED, COLOR_SECONDARY) {
                openAppTab(tabIndex = tabIdx, autoStartVpn = false)
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(6)
            }
            chip.layoutParams = lp
            navRow.addView(chip)
        }
        navScroll.addView(navRow)
        card.addView(navScroll)

        card.addView(spacer(12))

        // 3. Media section header
        val mediaHeader = TextView(this).apply {
            text = "الوسائط المكتشفة (${latestMedia.size})"
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
        }
        mediaCountTitle = mediaHeader
        card.addView(mediaHeader)

        card.addView(spacer(6))

        // 4. Scrollable Media List
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (panelMaxHeight * 0.56f).toInt()
            )
        }
        val listLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        }
        scroll.addView(listLayout)
        mediaScrollView = scroll
        mediaListContainer = listLayout
        card.addView(scroll)

        // 5. Inline TV Cast Picker Container (hidden unless user taps Cast)
        val castBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (panelMaxHeight * 0.56f).toInt()
            )
        }
        castOverlayContainer = castBox
        card.addView(castBox)

        val params = WindowManager.LayoutParams(
            panelWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }

        panelView = card
        panelParams = params
        windowManager.addView(card, params)

        updateVpnIndicators()
        renderMediaItems()
    }

    private fun hidePanel() {
        isExpanded = false
        activeCastRecord = null
        panelView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        panelView = null
        mediaListContainer = null
        castOverlayContainer = null
        mediaScrollView = null
        vpnStatusLabel = null
        vpnActionBtn = null
        mediaCountTitle = null
    }

    private fun renderMediaItems() {
        val container = mediaListContainer ?: return
        mediaCountTitle?.text = "الوسائط المكتشفة (${latestMedia.size})"
        container.removeAllViews()

        if (latestMedia.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = "لم يتم اكتشاف فيديوهات أو وسائط بعد.\nشغّل المراقبة وافتح أي تطبيق يحتوي على فيديو أو بث."
                setTextColor(COLOR_TEXT_SECONDARY)
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(28), dp(12), dp(28))
            }
            container.addView(emptyTv)
            return
        }

        latestMedia.take(25).forEach { record ->
            container.addView(createMediaCard(record))
            container.addView(spacer(8))
        }
    }

    private fun createMediaCard(record: TrafficRecord): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(COLOR_SURFACE)
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), COLOR_BORDER)
            }
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val typeBadge = TextView(this).apply {
            text = MediaDetector.arabicLabel(record.mediaType)
            setTextColor(COLOR_PURPLE)
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(6), dp(2), dp(6), dp(2))
            background = GradientDrawable().apply {
                setColor(Color.argb(45, 167, 139, 250))
                cornerRadius = dp(6).toFloat()
            }
        }
        val appInfo = TextView(this).apply {
            text = "  ${record.appName} • ${formatBytes(record.bytesReceived)}"
            setTextColor(COLOR_TEXT_SECONDARY)
            textSize = 11f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        topRow.addView(typeBadge)
        topRow.addView(appInfo)
        card.addView(topRow)

        val urlTv = TextView(this).apply {
            text = record.fullUrl.ifBlank { record.host }
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 11f
            typeface = Typeface.MONOSPACE
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.MIDDLE
            setPadding(0, dp(5), 0, dp(8))
        }
        card.addView(urlTv)

        val actionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        actionsRow.addView(
            makeActionBtn("▶ تشغيل", COLOR_PRIMARY, Color.parseColor("#062016")) {
                hidePanel()
                MediaActionsHelper.playMedia(this, record)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
        )

        actionsRow.addView(
            makeActionBtn("⬇ حفظ", COLOR_SECONDARY, Color.parseColor("#061B2E")) {
                MediaActionsHelper.saveMedia(this, record)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
        )

        actionsRow.addView(
            makeActionBtn("📺 تلفاز", COLOR_WARNING, Color.parseColor("#231700")) {
                openTvCastSubView(record)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )

        card.addView(actionsRow)
        return card
    }

    private fun openTvCastSubView(record: TrafficRecord) {
        activeCastRecord = record
        mediaScrollView?.visibility = View.GONE
        val box = castOverlayContainer ?: return
        box.visibility = View.VISIBLE
        mediaCountTitle?.text = "بث إلى جهاز تلفاز (Smart TV / DLNA)"
        renderTvCastPanel(record, scanning = true, devices = emptyList())

        serviceScope.launch {
            val found = TvCastManager.discoverTvDevices(this@FloatingOverlayService)
            if (activeCastRecord?.id == record.id && isExpanded) {
                renderTvCastPanel(record, scanning = false, devices = found)
            }
        }
    }

    private fun renderTvCastPanel(record: TrafficRecord, scanning: Boolean, devices: List<DlnaDevice>) {
        val box = castOverlayContainer ?: return
        box.removeAllViews()

        val urlPreview = TextView(this).apply {
            text = record.fullUrl.ifBlank { record.host }
            setTextColor(COLOR_TEXT_SECONDARY)
            textSize = 11f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        box.addView(urlPreview)
        box.addView(spacer(8))

        val statusTv = TextView(this).apply {
            text = when {
                scanning -> "جاري البحث عن أجهزة التلفاز على شبكة Wi-Fi..."
                devices.isEmpty() -> "لم يتم العثور على شاشة DLNA مباشرة على نفس الشبكة.\nيمكنك البث عبر إعدادات النظام أو تطبيق بث."
                else -> "اختر جهاز التلفاز لبدء البث فورًا:"
            }
            setTextColor(if (scanning) COLOR_WARNING else COLOR_TEXT_PRIMARY)
            textSize = 12f
        }
        box.addView(statusTv)
        box.addView(spacer(8))

        if (devices.isNotEmpty()) {
            val devScroll = ScrollView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                )
            }
            val devList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            devices.forEach { tv ->
                val tvBtn = makeActionBtn("📺  ${tv.friendlyName}", COLOR_PRIMARY, Color.parseColor("#062016")) {
                    Toast.makeText(this, "جاري إرسال البث إلى ${tv.friendlyName}...", Toast.LENGTH_SHORT).show()
                    serviceScope.launch {
                        val ok = TvCastManager.castToDevice(tv, record.fullUrl, record.appName)
                        Toast.makeText(
                            this@FloatingOverlayService,
                            if (ok) "تم بدء البث على ${tv.friendlyName}" else "تعذّر البث المباشر على ${tv.friendlyName}",
                            Toast.LENGTH_LONG
                        ).show()
                        if (ok) hidePanel()
                    }
                }
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
                devList.addView(tvBtn, lp)
            }
            devScroll.addView(devList)
            box.addView(devScroll)
        } else {
            box.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(1, 0, 1f) })
        }

        // Fallback Cast options & Back button
        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        bottomRow.addView(
            makeActionBtn("إعادة بحث", COLOR_SURFACE_ELEVATED, COLOR_TEXT_PRIMARY) {
                openTvCastSubView(record)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
        )
        bottomRow.addView(
            makeActionBtn("تطبيق بث", COLOR_SECONDARY, Color.parseColor("#061B2E")) {
                hidePanel()
                TvCastManager.shareToCastApp(this, record.fullUrl, MediaActionsHelper.guessMimeType(record))
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
        )
        bottomRow.addView(
            makeActionBtn("بث النظام", COLOR_PURPLE, Color.parseColor("#160A2E")) {
                hidePanel()
                TvCastManager.openSystemCastSettings(this)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        box.addView(bottomRow)

        box.addView(spacer(6))
        box.addView(
            makeActionBtn("← رجوع إلى قائمة الوسائط", COLOR_SURFACE_ELEVATED, COLOR_TEXT_SECONDARY) {
                activeCastRecord = null
                box.visibility = View.GONE
                mediaScrollView?.visibility = View.VISIBLE
                renderMediaItems()
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        )
    }

    private fun openAppTab(tabIndex: Int, autoStartVpn: Boolean) {
        hidePanel()
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(MainActivity.EXTRA_INITIAL_TAB, tabIndex)
            putExtra(MainActivity.EXTRA_AUTO_START_VPN, autoStartVpn)
        }
        startActivity(intent)
    }

    private fun updateVpnIndicators() {
        bubbleRingBg?.setStroke(dp(2), if (isVpnActive) COLOR_PRIMARY else COLOR_SECONDARY)
        vpnStatusLabel?.apply {
            text = if (isVpnActive) "● المراقبة نشطة الآن" else "○ المراقبة متوقفة"
            setTextColor(if (isVpnActive) COLOR_PRIMARY else COLOR_TEXT_SECONDARY)
        }
        vpnActionBtn?.apply {
            text = if (isVpnActive) "إيقاف المراقبة (VPN)" else "بدء المراقبة الآن"
            setTextColor(if (isVpnActive) Color.WHITE else Color.parseColor("#062016"))
            background = GradientDrawable().apply {
                setColor(if (isVpnActive) COLOR_DANGER else COLOR_PRIMARY)
                cornerRadius = dp(10).toFloat()
            }
        }
    }

    private fun updateBubbleBadge(count: Int) {
        bubbleBadgeText?.apply {
            if (count > 0) {
                text = if (count > 99) "99+" else count.toString()
                visibility = View.VISIBLE
            } else {
                visibility = View.GONE
            }
        }
    }

    private fun makeSmallPill(label: String, bgColor: Int, textColor: Int, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(textColor)
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(8).toFloat()
            }
            setOnClickListener { onClick() }
        }
    }

    private fun makeActionBtn(label: String, bgColor: Int, textColor: Int, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(textColor)
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(7), dp(8), dp(7))
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(8).toFloat()
            }
            setOnClickListener { onClick() }
        }
    }

    private fun spacer(heightDp: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(heightDp))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "الأيقونة الطافية NetScope",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this, 2, Intent(this, FloatingOverlayService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("أيقونة NetScope الطافية مفعّلة")
            .setContentText("اضغط على الأيقونة الطافية للوصول السريع للوسائط والميزات")
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "إخفاء الأيقونة", stopIntent)
            .build()
    }

    override fun onDestroy() {
        hidePanel()
        bubbleView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        bubbleView = null
        (application as? NetScopeApp)?.repository?.setOverlayRunning(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.netscope.inspector.START_OVERLAY"
        const val ACTION_STOP = "com.netscope.inspector.STOP_OVERLAY"
        private const val CHANNEL_ID = "netscope_overlay_channel"
        private const val NOTIF_ID = 1002

        private val COLOR_BG = Color.parseColor("#0F1420")
        private val COLOR_SURFACE = Color.parseColor("#171E2E")
        private val COLOR_SURFACE_ELEVATED = Color.parseColor("#1F293D")
        private val COLOR_BORDER = Color.parseColor("#2B3852")
        private val COLOR_PRIMARY = Color.parseColor("#3DDC97")
        private val COLOR_SECONDARY = Color.parseColor("#5AB0FF")
        private val COLOR_WARNING = Color.parseColor("#FFC857")
        private val COLOR_DANGER = Color.parseColor("#FF6B6B")
        private val COLOR_PURPLE = Color.parseColor("#A78BFA")
        private val COLOR_TEXT_PRIMARY = Color.parseColor("#F1F5F9")
        private val COLOR_TEXT_SECONDARY = Color.parseColor("#94A3B8")
    }
}
