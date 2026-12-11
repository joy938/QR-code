@file:Suppress("DEPRECATION")

package com.joy.qr

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.hardware.Camera
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity(), SurfaceHolder.Callback, Camera.PreviewCallback {

    companion object {
        private const val REQ_CAMERA = 101
        private const val REQ_GALLERY = 102
    }

    private var activeTab = 0 // 0=Scan, 1=Generate, 2=History
    private lateinit var btnTabScan: Button
    private lateinit var btnTabGen: Button
    private lateinit var btnTabHist: Button

    private lateinit var scanView: LinearLayout
    private lateinit var genView: ScrollView
    private lateinit var histView: LinearLayout

    // Scan UI
    private lateinit var surfaceView: SurfaceView
    private lateinit var tvScanResult: TextView
    private lateinit var scanActionsRow: LinearLayout
    private lateinit var btnTorch: Button
    private lateinit var btnOpenScanUrl: Button
    private var lastScannedText: String = ""

    private var camera: Camera? = null
    private var torchOn = false
    private var lastDecodeMs = 0L

    // Generate UI
    private var genModeWifi = false
    private lateinit var btnModeLink: Button
    private lateinit var btnModeWifi: Button
    private lateinit var etInput: EditText
    private lateinit var etWifiPass: EditText
    private lateinit var ivQrPreview: ImageView
    private lateinit var btnSaveQr: Button
    private var currentQrBitmap: Bitmap? = null

    // History UI
    private val historyList = ArrayList<HistoryItem>()
    private lateinit var histListView: ListView
    private val histAdapter = HistoryAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        switchTab(0)
    }

    override fun onResume() {
        super.onResume()
        if (activeTab == 0) startCameraIfPermitted()
    }

    override fun onPause() {
        stopCamera()
        super.onPause()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F172A"))
            setPadding(dp(14), dp(28), dp(14), dp(12))
        }

        // Header
        root.addView(makeText("QR — স্ক্যানার ও মেকার", 20f, "#F8FAFC", bold = true))

        // Top Tabs
        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundBg("#1E293B", 14)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        btnTabScan = makeTabBtn("স্ক্যান") { switchTab(0) }
        btnTabGen = makeTabBtn("তৈরি করুন") { switchTab(1) }
        btnTabHist = makeTabBtn("হিস্ট্রি") { switchTab(2) }
        tabs.addView(btnTabScan, LinearLayout.LayoutParams(0, -2, 1f))
        tabs.addView(btnTabGen, LinearLayout.LayoutParams(0, -2, 1f))
        tabs.addView(btnTabHist, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(tabs, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        val container = FrameLayout(this)

        // ==================== TAB 0: SCAN ====================
        scanView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, 0)
        }

        val camBox = FrameLayout(this).apply {
            background = roundBg("#020617", 16, "#334155")
        }
        surfaceView = SurfaceView(this)
        surfaceView.holder.addCallback(this)
        camBox.addView(surfaceView, FrameLayout.LayoutParams(-1, -1))

        val guideBox = View(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                setStroke(dp(3), Color.parseColor("#10B981"))
                cornerRadius = dp(14).toFloat()
            }
        }
        camBox.addView(guideBox, FrameLayout.LayoutParams(dp(200), dp(200), Gravity.CENTER))
        scanView.addView(camBox, LinearLayout.LayoutParams(-1, 0, 1f))

        val camCtrlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        btnTorch = makeBtn("🔦 ফ্ল্যাশ", "#1E293B") { toggleTorch() }
        val btnGalleryScan = makeBtn("🖼 গ্যালারি থেকে স্ক্যান", "#1E293B") {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
            }
            startActivityForResult(i, REQ_GALLERY)
        }
        camCtrlRow.addView(btnTorch, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
        camCtrlRow.addView(btnGalleryScan, LinearLayout.LayoutParams(0, -2, 1.4f))
        scanView.addView(camCtrlRow)

        // Result Card
        val resCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg("#1E293B", 14, "#334155")
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        tvScanResult = makeText("ক্যামেরার সামনে QR কোড বা বারকোড ধরুন", 13.5f, "#94A3B8")
        resCard.addView(tvScanResult)

        scanActionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setPadding(0, dp(8), 0, 0)
        }
        val btnCopyScan = makeBtn("কপি", "#334155") { copyText(lastScannedText) }
        btnOpenScanUrl = makeBtn("লিংক খুলুন", "#059669") { openUrl(lastScannedText) }
        val btnShareScan = makeBtn("শেয়ার", "#0284C7") { shareText(lastScannedText) }
        scanActionsRow.addView(btnCopyScan, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
        scanActionsRow.addView(btnOpenScanUrl, LinearLayout.LayoutParams(0, -2, 1.2f).apply { rightMargin = dp(6) })
        scanActionsRow.addView(btnShareScan, LinearLayout.LayoutParams(0, -2, 1f))
        resCard.addView(scanActionsRow)
        scanView.addView(resCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        // ==================== TAB 1: GENERATE ====================
        genView = ScrollView(this).apply { visibility = View.GONE }
        val genCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, dp(12))
        }

        val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnModeLink = makeBtn("লিংক / টেক্সট", "#059669") { setGenMode(false) }
        btnModeWifi = makeBtn("Wi-Fi QR", "#1E293B") { setGenMode(true) }
        modeRow.addView(btnModeLink, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
        modeRow.addView(btnModeWifi, LinearLayout.LayoutParams(0, -2, 1f))
        genCol.addView(modeRow)

        etInput = EditText(this).apply {
            hint = "লিংক বা যেকোনো লেখা দিন..."
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
            background = roundBg("#1E293B", 14, "#334155")
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        genCol.addView(etInput, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        etWifiPass = EditText(this).apply {
            hint = "Wi-Fi পাসওয়ার্ড দিন"
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
            background = roundBg("#1E293B", 14, "#334155")
            setPadding(dp(14), dp(12), dp(14), dp(12))
            visibility = View.GONE
        }
        genCol.addView(etWifiPass, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        val btnMakeQr = makeBtn("QR কোড তৈরি করুন", "#059669") { createQr() }
        genCol.addView(btnMakeQr, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(10) })

        ivQrPreview = ImageView(this).apply {
            visibility = View.GONE
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = roundBg("#FFFFFF", 16)
        }
        genCol.addView(ivQrPreview, LinearLayout.LayoutParams(dp(230), dp(230)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(14)
        })

        btnSaveQr = makeBtn("গ্যালারিতে সেভ করুন (PNG)", "#0284C7") {
            val bmp = currentQrBitmap ?: return@makeBtn
            try {
                val path = QrHelper.saveBitmapToGallery(this, bmp)
                Toast.makeText(this, "সেভ হয়েছে: $path", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(this, "সেভ করা যায়নি", Toast.LENGTH_SHORT).show()
            }
        }
        btnSaveQr.visibility = View.GONE
        genCol.addView(btnSaveQr, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(10) })
        genView.addView(genCol)

        // ==================== TAB 2: HISTORY ====================
        histView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(12), 0, 0)
        }
        val histTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        histTop.addView(makeText("সাম্প্রতিক স্ক্যান ও তৈরি", 14f, "#94A3B8"), LinearLayout.LayoutParams(0, -2, 1f))
        val btnClearHist = makeBtn("সব মুছুন", "#7F1D1D") {
            HistoryStore.clear(this)
            reloadHistory()
        }
        histTop.addView(btnClearHist)
        histView.addView(histTop)

        val tvEmptyHist = makeText("এখনো কোনো হিস্ট্রি নেই", 14f, "#64748B").apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(40), 0, dp(40))
        }
        histListView = ListView(this).apply {
            divider = null
            selector = ColorDrawable(Color.TRANSPARENT)
            adapter = histAdapter
            emptyView = tvEmptyHist
            setPadding(0, dp(10), 0, 0)
        }
        histView.addView(histListView, LinearLayout.LayoutParams(-1, 0, 1f))
        histView.addView(tvEmptyHist)

        container.addView(scanView, FrameLayout.LayoutParams(-1, -1))
        container.addView(genView, FrameLayout.LayoutParams(-1, -1))
        container.addView(histView, FrameLayout.LayoutParams(-1, -1))
        root.addView(container, LinearLayout.LayoutParams(-1, 0, 1f))

        setContentView(root)
    }

    private fun switchTab(tab: Int) {
        activeTab = tab
        scanView.visibility = if (tab == 0) View.VISIBLE else View.GONE
        genView.visibility = if (tab == 1) View.VISIBLE else View.GONE
        histView.visibility = if (tab == 2) View.VISIBLE else View.GONE

        btnTabScan.background = roundBg(if (tab == 0) "#059669" else "#1E293B", 10)
        btnTabGen.background = roundBg(if (tab == 1) "#059669" else "#1E293B", 10)
        btnTabHist.background = roundBg(if (tab == 2) "#059669" else "#1E293B", 10)

        if (tab == 0) {
            startCameraIfPermitted()
        } else {
            stopCamera()
        }
        if (tab == 2) reloadHistory()
    }

    private fun setGenMode(wifi: Boolean) {
        genModeWifi = wifi
        btnModeLink.background = roundBg(if (!wifi) "#059669" else "#1E293B", 10)
        btnModeWifi.background = roundBg(if (wifi) "#059669" else "#1E293B", 10)
        etInput.hint = if (wifi) "Wi-Fi এর নাম (SSID) লিখুন" else "লিংক বা যেকোনো লেখা দিন..."
        etWifiPass.visibility = if (wifi) View.VISIBLE else View.GONE
    }

    private fun createQr() {
        val raw = etInput.text.toString().trim()
        if (raw.isEmpty()) {
            Toast.makeText(this, "আগে কিছু লিখুন", Toast.LENGTH_SHORT).show()
            return
        }
        val payload = if (genModeWifi) {
            val pass = etWifiPass.text.toString()
            "WIFI:T:WPA;S:$raw;P:$pass;;"
        } else {
            raw
        }
        try {
            val bmp = QrHelper.generateQr(payload, 512)
            currentQrBitmap = bmp
            ivQrPreview.setImageBitmap(bmp)
            ivQrPreview.visibility = View.VISIBLE
            btnSaveQr.visibility = View.VISIBLE
            HistoryStore.add(this, HistoryItem(payload, "তৈরি", "QR_CODE", System.currentTimeMillis()))
        } catch (e: Exception) {
            Toast.makeText(this, "QR তৈরি করা যায়নি", Toast.LENGTH_SHORT).show()
        }
    }

    private fun reloadHistory() {
        historyList.clear()
        historyList.addAll(HistoryStore.load(this))
        histAdapter.notifyDataSetChanged()
    }

    private fun startCameraIfPermitted() {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            openCamera()
        } else {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_CAMERA)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_CAMERA && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            openCamera()
        }
    }

    private fun openCamera() {
        if (camera != null) return
        try {
            camera = Camera.open()
            val cam = camera ?: return
            cam.setDisplayOrientation(90)
            val params = cam.parameters
            if (params.supportedFocusModes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) {
                params.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
                cam.parameters = params
            }
            cam.setPreviewDisplay(surfaceView.holder)
            cam.setPreviewCallback(this)
            cam.startPreview()
        } catch (_: Exception) {
        }
    }

    private fun stopCamera() {
        try {
            torchOn = false
            camera?.setPreviewCallback(null)
            camera?.stopPreview()
            camera?.release()
        } catch (_: Exception) {
        }
        camera = null
    }

    private fun toggleTorch() {
        val cam = camera ?: return
        try {
            val params = cam.parameters
            val modes = params.supportedFlashModes ?: return
            if (!torchOn && modes.contains(Camera.Parameters.FLASH_MODE_TORCH)) {
                params.flashMode = Camera.Parameters.FLASH_MODE_TORCH
                torchOn = true
                btnTorch.text = "🔦 বন্ধ"
            } else {
                params.flashMode = Camera.Parameters.FLASH_MODE_OFF
                torchOn = false
                btnTorch.text = "🔦 ফ্ল্যাশ"
            }
            cam.parameters = params
        } catch (_: Exception) {
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        if (activeTab == 0) startCameraIfPermitted()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (camera != null) {
            try {
                camera?.setPreviewDisplay(holder)
            } catch (_: Exception) {
            }
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        stopCamera()
    }

    override fun onPreviewFrame(data: ByteArray?, cam: Camera?) {
        if (data == null || cam == null) return
        val now = System.currentTimeMillis()
        if (now - lastDecodeMs < 350L) return
        lastDecodeMs = now

        val size = cam.parameters.previewSize ?: return
        val result = QrHelper.decodeYuv(data, size.width, size.height)
        if (result != null) {
            onCodeDetected(result.first, result.second)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_GALLERY && resultCode == RESULT_OK && data?.data != null) {
            try {
                val bmp = contentResolver.openInputStream(data.data!!)?.use { BitmapFactory.decodeStream(it) }
                if (bmp != null) {
                    val res = QrHelper.decodeBitmap(bmp)
                    bmp.recycle()
                    if (res != null) {
                        onCodeDetected(res.first, res.second)
                    } else {
                        Toast.makeText(this, "ছবিতে কোনো QR বা বারকোড পাওয়া যায়নি", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (_: Exception) {
                Toast.makeText(this, "ছবি পড়া যায়নি", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun onCodeDetected(text: String, format: String) {
        if (text == lastScannedText) return
        lastScannedText = text
        HistoryStore.add(this, HistoryItem(text, "স্ক্যান", format, System.currentTimeMillis()))
        runOnUiThread {
            tvScanResult.text = "[$format]\n$text"
            tvScanResult.setTextColor(Color.parseColor("#34D399"))
            scanActionsRow.visibility = View.VISIBLE
            val isUrl = text.startsWith("http://") || text.startsWith("https://")
            btnOpenScanUrl.visibility = if (isUrl) View.VISIBLE else View.GONE
        }
    }

    private fun copyText(txt: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("QR", txt))
        Toast.makeText(this, "কপি হয়েছে!", Toast.LENGTH_SHORT).show()
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
        }
    }

    private fun shareText(txt: String) {
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, txt)
        }
        startActivity(Intent.createChooser(i, "শেয়ার করুন"))
    }

    private fun makeTabBtn(txt: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = txt
            textSize = 13f
            isAllCaps = false
            setTextColor(Color.WHITE)
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setOnClickListener { onClick() }
        }
    }

    private fun makeBtn(txt: String, bg: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = txt
            textSize = 13f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundBg(bg, 12)
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(dp(12), dp(9), dp(12), dp(9))
            setOnClickListener { onClick() }
        }
    }

    private fun makeText(txt: String, size: Float, colorHex: String, bold: Boolean = false): TextView {
        return TextView(this).apply {
            text = txt
            textSize = size
            setTextColor(Color.parseColor(colorHex))
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
    }

    private fun roundBg(colorHex: String, radiusDp: Int, strokeHex: String? = null): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(colorHex))
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeHex != null) setStroke(dp(1), Color.parseColor(strokeHex))
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private inner class HistoryAdapter : BaseAdapter() {
        override fun getCount(): Int = historyList.size
        override fun getItem(position: Int): Any = historyList[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val h = historyList[position]
            val wrap = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, 0, dp(8))
            }
            val card = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = roundBg("#1E293B", 12, "#334155")
            }
            val timeStr = SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()).format(Date(h.time))
            card.addView(makeText("${h.type} · ${h.format} · $timeStr", 11f, "#34D399"))
            card.addView(
                makeText(h.text, 13.5f, "#F1F5F9").apply {
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
            )
            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(6), 0, 0)
            }
            row.addView(makeBtn("কপি", "#334155") { copyText(h.text) })
            if (h.text.startsWith("http://") || h.text.startsWith("https://")) {
                row.addView(
                    makeBtn("খুলুন", "#059669") { openUrl(h.text) },
                    LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) }
                )
            }
            card.addView(row)
            wrap.addView(card)
            return wrap
        }
    }
}
