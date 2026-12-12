package jp.showyou.nfcapdutool

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.TagLostException
import android.nfc.tech.IsoDep
import android.nfc.tech.NfcA
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.graphics.Typeface
import android.text.InputType
import android.view.View
import android.view.WindowInsets
import android.widget.*
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class MainActivity : Activity(), NfcAdapter.ReaderCallback {
    private companion object { const val IMPORT_PNG_REQUEST = 101; var sharedTraffic: TrafficLog? = null }
    private lateinit var traffic: TrafficLog
    private lateinit var statusView: TextView
    private lateinit var infoView: TextView
    private lateinit var resultView: TextView
    private lateinit var logView: TextView
    private lateinit var command: EditText
    private lateinit var timeout: EditText
    private lateinit var send: Button
    private lateinit var transfer: Button
    private lateinit var imagePreview: ImageView
    private lateinit var imageProgress: TextView
    private lateinit var imageChoices: RadioGroup
    private var selectedImage = DemoImage.Kind.PORTRAIT
    private var localRaster: DemoImage.Raster? = null
    private var localSource: OriginalImage? = null
    private var pendingOriginal: OriginalImage? = null
    private var drainingPendingImage = false
    private var localEditSpec: ImageEditSpec? = null
    private var imageEditing = false
    private var adoptingEditorImage = false
    private var transferConfirmDialog: android.app.AlertDialog? = null
    private var imageEditorDialog: android.app.AlertDialog? = null
    private lateinit var editImage: Button
    private var useLocalImage = false
    private var imageRevision = 0L
    private var localImageSerial = 0
    private var imagePickerPending = false
    private var imageLoading = false
    private lateinit var chooseImage: Button
    private lateinit var localImageStatus: TextView
    private lateinit var imageSummary: TextView
    private val imageWorker = Executors.newSingleThreadExecutor()
    private val imageLoadGeneration = AtomicLong(0)
    private val imageReadLock = Any()
    private var activeImageStream: java.io.InputStream? = null
    @Volatile private var imageTransferActive = false
    private lateinit var uidExport: CheckBox
    private var adapter: NfcAdapter? = null
    private val worker = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean(false)
    private val generation = AtomicLong(0)
    private val sessionLock = Any()
    @Volatile private var connecting: IsoDep? = null
    private var logPage = 0
    @Volatile private var resumed = false
    @Volatile private var connection: IsoDep? = null
    private var pendingExport: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        traffic = synchronized(MainActivity::class.java) {
            sharedTraffic ?: TrafficLog(File(filesDir, "traffic.log")).also { sharedTraffic = it }
        }
        adapter = NfcAdapter.getDefaultAdapter(this)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 16, 24, 24)
        }
        val scroll = ScrollView(this).apply { addView(column) }
        scroll.setOnApplyWindowInsetsListener { _, insets ->
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                scroll.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                scroll.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        fun label(text: String): TextView = TextView(this).apply {
            this.text = text; textSize = 15f; setPadding(0, 12, 0, 8)
            setTextIsSelectable(true); isSaveEnabled = false
            column.addView(this)
        }
        fun button(text: String, action: () -> Unit): Button = Button(this).apply {
            this.text = text; setOnClickListener { action() }; column.addView(this)
        }
        label("irotag 0.8.1").textSize = 22f
        label("任意コマンドは対象の状態を書き換える場合があります。所有・許可されたタグだけで使用してください。検出・プリセット選択では送信しません。")
        statusView = label("未接続")
        button("NFC設定を開く") { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
        infoView = label("タグをかざすと取得できた情報を表示します。")
        label("Einky 1.54インチ6色：画像転送PoC（実験）").textSize = 19f
        label("240×240・6色候補専用。現在の表示を書き換える可能性があります。位置を保ち、終了まで画面を開いてください。画像選択・タグ検出だけでは送信しません。")
        chooseImage = button("端末のPNGを選ぶ") { chooseLocalImage() }
        editImage = button(getString(R.string.editor_reopen)) { localSource?.let { showImageEditor(it, localEditSpec) } }
        localImageStatus = label(getString(R.string.editor_input_conditions))
        label(getString(R.string.local_image_palette))
        imageChoices = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL; isSaveEnabled = false; isSaveFromParentEnabled = false; column.addView(this) }
        val imageIds = intArrayOf(R.id.image_icon, R.id.image_calibration, R.id.image_portrait)
        DemoImage.Kind.entries.forEachIndexed { index, kind ->
            imageChoices.addView(RadioButton(this).apply { id = imageIds[index]; text = kind.label; isSaveEnabled = false })
        }
        imageChoices.addView(RadioButton(this).apply { id = R.id.image_local; text = getString(R.string.local_image_not_loaded); isEnabled = false; isSaveEnabled = false })
        imageChoices.check(R.id.image_portrait)
        imagePreview = ImageView(this).apply {
            adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER
            val side = (240 * resources.displayMetrics.density).toInt()
            column.addView(this, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, side))
        }
        imageSummary = label("")
        refreshImagePreview()
        imageChoices.setOnCheckedChangeListener { _, checked ->
            if (checked == R.id.image_local && localRaster == null) {
                useLocalImage = false
                selectedImage = DemoImage.Kind.PORTRAIT
                localImageStatus.text = getString(R.string.local_image_recreated)
                imageChoices.check(R.id.image_portrait)
                return@setOnCheckedChangeListener
            }
            useLocalImage = checked == R.id.image_local
            if (!useLocalImage) selectedImage = when (checked) {
                R.id.image_portrait -> DemoImage.Kind.PORTRAIT
                R.id.image_calibration -> DemoImage.Kind.CALIBRATION
                else -> DemoImage.Kind.ICON
            }
            imageRevision++
            if (!adoptingEditorImage) refreshImagePreview()
        }
        label("添付イラストは元画像の彩度を1.8倍にしてから6色へ減色した版です。承認済みプレビューと同一画素で、部位別の色補正はありません。向き・通信手順は変更していません。端末PNGは編集画面で切り抜き・リサイズしてから採用します。減色は初期OFFで、必要な画像だけONにできます。ディザも任意です。彩度調整はしません。転送ログから画像を復元できるため、公開に注意してください。")
        transfer = button("選んだ画像を転送する（確認画面へ）") { confirmImageTransfer() }
        button("画像転送を中断・切断") { invalidateConnection("ユーザーが実験転送を中断・切断") }
        imageProgress = label("画像転送: 未実行。画像の選択だけでは送信しません。")
        label("任意APDU解析（画像転送とは別操作）")
        command = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            hint = "00 D1 00 00 00"; minLines = 2; isSaveEnabled = false
            setText(savedInstanceState?.getString("command") ?: "")
            column.addView(this)
        }
        button("Get Device Information (Experimental) を入力") {
            command.setText(R.string.experimental_command)
            Toast.makeText(this, "対象との互換性は未確認です。送信は別操作です。", Toast.LENGTH_LONG).show()
        }
        label("ISO-DEPタイムアウト ms（1〜120000、既定10000）")
        timeout = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER; isSaveEnabled = false
            setText(savedInstanceState?.getString("timeout") ?: "10000"); column.addView(this)
        }
        send = button("APDUを送信") { sendCommand() }
        button("切断（再検出には一度タグを離してください）") {
            invalidateConnection("ユーザー操作で切断")
        }
        resultView = label("応答: 未送信")
        label("通信ログ（端末内・最大1 MiB。古い項目から削除）")
        uidExport = CheckBox(this).apply {
            text = getString(R.string.include_uid)
            isChecked = false; isSaveEnabled = false; column.addView(this)
        }
        button("ログをコピー") {
            try {
                val clipboard = getSystemService(ClipboardManager::class.java)
                val clip = ClipData.newPlainText("NFC APDU log", traffic.text(uidExport.isChecked))
                if (android.os.Build.VERSION.SDK_INT >= 33) {
                    clip.description.extras = android.os.PersistableBundle().apply {
                        putBoolean("android.content.extra.IS_SENSITIVE", true)
                    }
                }
                clipboard.setPrimaryClip(clip)
                Toast.makeText(this, "コピーしました。クリップボードは他のアプリへ渡せます。", Toast.LENGTH_LONG).show()
            } catch (e: RuntimeException) { showError("コピー失敗。ファイルへエクスポートしてください: ${e.javaClass.simpleName}") }
        }
        button("ログをテキストファイルへエクスポート") {
            pendingExport = traffic.text(uidExport.isChecked)
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type = "text/plain"
                    putExtra(Intent.EXTRA_TITLE, "nfc-apdu-log.txt")
                    putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                }, 100)
            } catch (e: RuntimeException) { pendingExport = null; showError("保存先を開けません: ${e.javaClass.simpleName}") }
        }
        button("ログをクリア（UID・応答表示も消去）") {
            android.app.AlertDialog.Builder(this).setMessage("保存済みログと現在の表示を消去しますか？外部へコピー・保存した分は消せません。")
                .setNegativeButton("キャンセル", null).setPositiveButton("消去") { _, _ ->
                    synchronized(sessionLock) {
                        invalidateConnection("ログ消去に伴い切断", record = false)
                        traffic.clear()
                    }
                    logPage = 0; infoView.text = "表示を消去しました。"; resultView.text = "応答: 未送信"; renderLog()
                }.show()
        }
        label("画面ログは32000文字単位です。過去/新しいページで全履歴を閲覧できます。")
        button("ログ：過去のページ") { logPage++; renderLog() }
        button("ログ：新しいページ") { logPage = (logPage - 1).coerceAtLeast(0); renderLog() }
        logView = label("").apply { typeface = Typeface.MONOSPACE; textSize = 12f }
        setContentView(scroll)
        renderLog(); updateState()
    }

    private fun currentRaster(): DemoImage.Raster =
        if (useLocalImage) checkNotNull(localRaster) { "端末画像が選択されていません" }
        else DemoImage.create(selectedImage)

    private fun currentImageLabel(): String =
        if (useLocalImage) getString(R.string.local_image_label, localImageSerial) else selectedImage.label

    private fun refreshImagePreview() {
        val raster = currentRaster()
        imagePreview.setImageBitmap(android.graphics.Bitmap.createBitmap(raster.argb(),
            DemoImage.WIDTH, DemoImage.HEIGHT, android.graphics.Bitmap.Config.ARGB_8888))
        val description = getString(R.string.local_image_summary, currentImageLabel())
        imagePreview.contentDescription = description
        imageSummary.text = description
    }

    private fun chooseLocalImage() {
        if (!resumed || busy.get() || imageLoading || imagePickerPending || imageEditing) return
        imagePickerPending = true
        updateState()
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/png"
                putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, IMPORT_PNG_REQUEST)
        } catch (_: RuntimeException) {
            imagePickerPending = false
            localImageStatus.text = getString(R.string.local_image_picker_unavailable)
            updateState()
        }
    }

    private fun receiveLocalImage(resultCode: Int, data: Intent?) {
        val expected = imagePickerPending
        imagePickerPending = false
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) {
            localImageStatus.text = getString(R.string.local_image_cancelled)
            updateState(); return
        }
        if (!expected) {
            localImageStatus.text = getString(R.string.local_image_recreated)
            updateState(); return
        }
        if (uri.scheme != "content") {
            localImageStatus.text = getString(R.string.local_image_provider_unsupported)
            updateState(); return
        }
        if (busy.get() || imageLoading || imageEditing) {
            localImageStatus.text = getString(R.string.local_image_processing)
            updateState(); return
        }
        imageLoading = true
        val loadToken = imageLoadGeneration.incrementAndGet()
        localImageStatus.text = getString(R.string.local_image_loading)
        updateState()
        imageWorker.execute {
            try {
                val stream = contentResolver.openInputStream(uri) ?: throw IOException("画像を開けません")
                val loaded = stream.use { input ->
                    synchronized(imageReadLock) {
                        if (isDestroyed || loadToken != imageLoadGeneration.get()) throw IOException("取込み中止")
                        activeImageStream = input
                    }
                    try { LocalPngLoader.loadOriginal(input) }
                    finally { synchronized(imageReadLock) { if (activeImageStream === input) activeImageStream = null } }
                }
                runOnUiThread {
                    if (!isDestroyed && !isFinishing && loadToken == imageLoadGeneration.get()) {
                        imageLoading = false
                        pendingOriginal = loaded
                        localImageStatus.text = getString(R.string.editor_waiting_foreground)
                        updateState()
                    }
                }
            } catch (error: Exception) {
                val message = if (error is LocalImagePixels.Rejected) error.reason.userMessage
                    else getString(R.string.local_image_read_error)
                runOnUiThread {
                    if (!isDestroyed && !isFinishing && loadToken == imageLoadGeneration.get()) {
                        imageLoading = false
                        localImageStatus.text = getString(R.string.local_image_error, message)
                        updateState()
                    }
                }
            }
        }
    }

    /** False only for a transient gate; true means opened or explicitly reported opening failure. */
    private fun showImageEditor(source: OriginalImage, previous: ImageEditSpec?): Boolean {
        if (!resumed || isDestroyed || isFinishing || busy.get() || imageLoading || imagePickerPending || imageEditing) {
            localImageStatus.text = getString(R.string.local_image_processing)
            updateState(); return false
        }
        imageEditing = true
        var adopted = false
        updateState()
        try {
            imageEditorDialog = ImageEditorDialog(this, source, previous,
                apply = { raster, spec, bitmap ->
                    val serial = localImageSerial + 1
                    val label = getString(R.string.local_image_label, serial)
                    val description = getString(R.string.local_image_summary, label)
                    val choiceText = getString(R.string.local_image_choice, serial)
                    val loadedText = getString(R.string.local_image_loaded) + " " + getString(when (spec.quantization) {
                        PaletteQuantizer.Mode.OFF -> R.string.quantization_off
                        PaletteQuantizer.Mode.NEAREST -> R.string.quantization_nearest
                        PaletteQuantizer.Mode.FLOYD_STEINBERG -> R.string.quantization_dither
                    })
                    // Stage the expensive bitmap before committing the source and selection.
                    imagePreview.setImageBitmap(bitmap)
                    imagePreview.contentDescription = description
                    imageSummary.text = description
                    localSource = source
                    localEditSpec = spec
                    localRaster = raster
                    localImageSerial = serial
                    imageRevision++
                    useLocalImage = true
                    imageChoices.findViewById<RadioButton>(R.id.image_local).text = choiceText
                    adoptingEditorImage = true
                    try { imageChoices.check(R.id.image_local) }
                    finally { adoptingEditorImage = false }
                    localImageStatus.text = loadedText
                    adopted = true
                },
                dismissed = {
                    imageEditorDialog = null
                    imageEditing = false
                    if (!adopted) localImageStatus.text = getString(R.string.editor_cancelled)
                    updateState()
                }).show()
        } catch (_: RuntimeException) {
            imageEditing = false
            localImageStatus.text = getString(R.string.local_image_error, getString(R.string.editor_open_error))
            updateState()
        } catch (_: OutOfMemoryError) {
            imageEditing = false
            localImageStatus.text = getString(R.string.local_image_error, LocalImagePixels.Reason.MEMORY.userMessage)
            updateState()
        }
        return true
    }

    /** Called after state changes, including NFC worker completion. Never consume on a transient gate. */
    private fun drainPendingImage() {
        if (drainingPendingImage || !resumed || isDestroyed || isFinishing || busy.get() ||
            imageLoading || imagePickerPending || imageEditing) return
        val source = pendingOriginal ?: return
        drainingPendingImage = true
        try {
            if (showImageEditor(source, null)) pendingOriginal = null
        } finally { drainingPendingImage = false }
    }

    override fun onResume() {
        super.onResume(); resumed = true
        traffic.onPersistenceResult = { runOnUiThread { if (!isDestroyed && resumed) renderLog() } }
        if (adapter?.isEnabled == true) {
            try {
                adapter?.enableReaderMode(this, this,
                    NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
                        NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK or NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS,
                    Bundle().apply { putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 250) })
            } catch (e: RuntimeException) { showError("Reader Mode開始失敗: ${e.javaClass.simpleName}") }
        }
        updateState()
    }
    override fun onPause() {
        resumed = false
        transferConfirmDialog?.dismiss()
        traffic.onPersistenceResult = null
        try { adapter?.disableReaderMode(this) }
        catch (e: RuntimeException) { traffic.append("Reader Mode停止エラー: ${e.javaClass.simpleName}") }
        finally {
            invalidateConnection("画面を離れたため切断（保存先選択時を含む）")
            super.onPause()
        }
    }
    override fun onDestroy() {
        pendingOriginal = null
        transferConfirmDialog?.dismiss()
        imageEditorDialog?.dismiss()
        imageLoadGeneration.incrementAndGet()
        val stream = synchronized(imageReadLock) { activeImageStream.also { activeImageStream = null } }
        imageWorker.shutdownNow()
        if (stream != null) Thread({ try { stream.close() } catch (_: IOException) { } }, "image-close").start()
        worker.shutdownNow(); super.onDestroy()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("command", command.text.toString())
        outState.putString("timeout", timeout.text.toString())
        super.onSaveInstanceState(outState)
    }
    private fun invalidateConnection(reason: String, record: Boolean = true) {
        if (imageTransferActive && ::imageProgress.isInitialized) {
            imageProgress.text = "転送を中断・切断しました。既に送った書込み・更新は取り消せません。実表示は未確認です。"
        }
        val old = synchronized(sessionLock) {
            generation.incrementAndGet()
            val list = listOfNotNull(connection, connecting).distinct()
            connection = null; connecting = null
            if (record) traffic.append("DISCONNECTED: $reason")
            list
        }
        if (old.isNotEmpty()) Thread({ old.forEach { try { it.close() } catch (_: IOException) { } } }, "nfc-close").start()
        updateState(); renderLog()
    }
    private fun appendCurrent(token: Long, message: String, privateUid: Boolean = false): Boolean =
        synchronized(sessionLock) {
            if (!resumed || generation.get() != token) false
            else { traffic.append(message, privateUid); true }
        }
    private fun updateState() {
        if (!::statusView.isInitialized) return
        statusView.text = when {
            adapter == null -> "NFC非対応端末"
            adapter?.isEnabled != true -> "NFC OFF（設定で有効化してください）"
            busy.get() -> "通信処理中（重複送信不可）"
            connection?.isConnected == true -> "ISO-DEP接続中（離脱・通信断は次回通信時に判定）"
            else -> "未接続：画面を開いたままタグをかざしてください"
        }
        send.isEnabled = resumed && !busy.get() && connection?.isConnected == true
        transfer.isEnabled = send.isEnabled && !imageLoading && !imagePickerPending && !imageEditing
        chooseImage.isEnabled = resumed && !busy.get() && !imageLoading && !imagePickerPending && !imageEditing
        editImage.isEnabled = chooseImage.isEnabled && localSource != null
        for (i in 0 until imageChoices.childCount) {
            val choice = imageChoices.getChildAt(i)
            choice.isEnabled = !busy.get() && !imageLoading && !imagePickerPending && !imageEditing &&
                (choice.id != R.id.image_local || localRaster != null)
        }
        if (resumed && busy.get()) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        drainPendingImage()
    }
    private fun renderLog() {
        if (!::logView.isInitialized) return
        val text = traffic.text(true)
        val pages = ((text.length - 1).coerceAtLeast(0) / 32000) + 1
        logPage = logPage.coerceIn(0, pages - 1)
        val end = (text.length - logPage * 32000).coerceAtLeast(0)
        val start = (end - 32000).coerceAtLeast(0)
        val display = buildString {
            traffic.persistenceError?.let { appendLine(it) }
            appendLine("ページ ${logPage + 1}/$pages（1が最新）")
            append(text.substring(start, end))
        }
        logView.text = display
    }
    private fun showError(message: String) {
        resultView.text = message
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
    private fun publish(token: Long, action: () -> Unit) {
        runOnUiThread { if (!isDestroyed && resumed && generation.get() == token) action() }
    }
    override fun onTagDiscovered(tag: Tag) {
        if (!resumed || !busy.compareAndSet(false, true)) return
        val token = synchronized(sessionLock) {
            if (!resumed) { busy.set(false); return }
            generation.incrementAndGet()
        }
        worker.execute {
            var candidate: IsoDep? = null
            try {
                if (!resumed || token != generation.get()) return@execute
                connection?.close(); connection = null
                candidate = IsoDep.get(tag)
                val nfcA = NfcA.get(tag)
                val deviceInfo = buildString {
                    appendLine("UID: ${Apdu.hex(tag.id)}")
                    appendLine("Technology List: ${tag.techList.joinToString()}")
                    appendLine("ATQA: ${nfcA?.atqa?.let { Apdu.hex(it) } ?: "取得不可（NfcAなし）"}")
                    appendLine("SAK: ${nfcA?.sak?.let { "%02X".format(it.toInt() and 255) } ?: "取得不可（NfcAなし）"}")
                    appendLine("ISO-DEP: ${candidate != null}")
                    appendLine("Historical Bytes: ${candidate?.historicalBytes?.let { Apdu.hex(it).ifEmpty { "空（0バイト）" } } ?: "取得不可"}")
                    appendLine("Higher Layer Response (NfcB): ${candidate?.hiLayerResponse?.let { Apdu.hex(it) } ?: "取得不可"}")
                    appendLine("ATS全文 / IC製造元 / IC型番: 取得不可（標準APIから推測しません）")
                    appendLine("Maximum Transceive Length: ${candidate?.maxTransceiveLength ?: "取得不可"}")
                    append("Extended Length APDU: ${candidate?.isExtendedLengthApduSupported ?: "取得不可"}")
                }
                appendCurrent(token, "NFC Tag detected")
                appendCurrent(token, "UID: ${Apdu.hex(tag.id)}", privateUid = true)
                appendCurrent(token, deviceInfo.lines().drop(1).joinToString("\n"))
                publish(token) { infoView.text = deviceInfo }
                synchronized(sessionLock) {
                    if (!resumed || token != generation.get()) return@execute
                    connecting = candidate
                }
                if (candidate != null) {
                    if (!resumed || token != generation.get()) { candidate.close(); return@execute }
                    candidate.connect()
                }
                if (!resumed || token != generation.get()) { candidate?.close(); return@execute }
                val accepted = synchronized(sessionLock) {
                    if (!resumed || token != generation.get()) false
                    else { connection = candidate; connecting = null; true }
                }
                if (!accepted) { candidate?.close(); return@execute }
                appendCurrent(token, if (candidate != null) "CONNECTED: ISO-DEP" else "ISO-DEP非対応：送信不可")
            } catch (e: Exception) {
                try { candidate?.close() } catch (_: IOException) { }
                synchronized(sessionLock) { if (token == generation.get()) { connection = null; connecting = null } }
                appendCurrent(token, "接続エラー: ${e.javaClass.simpleName}: ${e.message}")
                publish(token) { showError("接続エラー: ${e.javaClass.simpleName}。タグを離して再検出してください。") }
            } finally {
                busy.set(false)
                runOnUiThread { if (!isDestroyed) { updateState(); renderLog() } }
            }
        }
    }
    private fun confirmImageTransfer() {
        try {
            prepareImageTransferConfirmation()
        } catch (_: OutOfMemoryError) {
            transferConfirmDialog?.dismiss()
            transferConfirmDialog = null
            showError(getString(R.string.transfer_confirm_memory_error))
        }
    }

    private fun prepareImageTransferConfirmation() {
        val dep = connection
        if (dep == null || !dep.isConnected || busy.get()) { showError("ISO-DEP未接続、または通信中です"); return }
        val token = generation.get()
        if (imageLoading || imagePickerPending || imageEditing) { showError("画像の選択・取込みが完了してから操作してください"); return }
        val revision = imageRevision
        val imageLabel = currentImageLabel()
        val raster = DemoImage.Raster(currentRaster().colorIds.copyOf())
        transferConfirmDialog?.dismiss()
        transferConfirmDialog = android.app.AlertDialog.Builder(this)
            .setTitle("実験的な画像書込み")
            .setMessage("${imageLabel}を転送します。\n\n現在の表示が置き換わる可能性があり、元画像の読出し・バックアップ・復元機能はありません。0.5.0の内蔵画像は実機で動作確認済みですが、選んだ端末PNGの表示は未確認です。失敗や表示乱れもあり得ます。転送ログには画像を復元可能なデータが端末内へ保存されます。共有・公開に注意してください。\n\n所有しているEinky 1.54インチ6色機でのみ試してください。かざした位置を保ち、終了または停止まで画面を開いたままにしてください。\n\n情報応答が既知の候補と異なれば書込み前に停止します。中断は既に送った書込み・更新を取り消せません。")
            .setNegativeButton("キャンセル", null)
            .setPositiveButton("転送を実行") { _, _ ->
                if (!resumed || generation.get() != token || connection !== dep || !dep.isConnected ||
                    imageRevision != revision || imageLoading || imagePickerPending || imageEditing) {
                    showError("確認中に接続・画像が変わりました。現在のプレビューを確認してもう一度操作してください。")
                } else startImageTransfer(dep, token, raster, imageLabel)
            }.create().also { dialog ->
                dialog.setOnDismissListener { if (transferConfirmDialog === dialog) transferConfirmDialog = null }
                dialog.show()
            }
    }
    private fun startImageTransfer(dep: IsoDep, token: Long, raster: DemoImage.Raster, imageLabel: String) {
        val timeoutMs = try { Apdu.timeout(timeout.text.toString()) }
        catch (e: IllegalArgumentException) { showError("入力エラー: ${e.message}"); return }
        if (dep.maxTransceiveLength < 257) { showError("このPoCには送信上限257byte以上の端末が必要です"); return }
        if (!busy.compareAndSet(false, true)) return
        imageTransferActive = true
        imageProgress.text = "実験転送を開始します。位置を保ってください。"
        updateState()
        worker.execute {
            try {
                check(resumed && token == generation.get() && connection === dep) { "接続が変わりました" }
                dep.timeout = timeoutMs
                appendCurrent(token, "IMAGE POC START: ${imageLabel}; profile=240x240/6-color/4bpp; confirmed raster snapshot")
                EinkyTransfer().run(raster.colorIds,
                    exchange = { bytes ->
                        check(resumed && token == generation.get() && connection === dep) { "操作を中断しました" }
                        if (!appendCurrent(token, "TX: ${Apdu.hex(bytes)} | length=${bytes.size} bytes"))
                            throw IOException("接続セッションが無効です")
                        val start = SystemClock.elapsedRealtimeNanos()
                        val rx = dep.transceive(bytes)
                        check(resumed && token == generation.get() && connection === dep) { "操作を中断しました" }
                        val elapsed = (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0
                        val rxText = if (bytes.contentEquals(EinkyProtocol.INFO_COMMAND))
                            "[機器情報応答は識別子保護のため生バイト列を記録しません]" else Apdu.hex(rx)
                        appendCurrent(token, "RX: $rxText | length=${rx.size} bytes | Duration: ${"%.3f".format(java.util.Locale.ROOT,elapsed)} ms\n${Apdu.status(rx)}")
                        rx
                    },
                    cancelled = { !resumed || token != generation.get() || connection !== dep || Thread.currentThread().isInterrupted },
                    progress = { message ->
                        appendCurrent(token, "IMAGE POC: $message")
                        publish(token) { imageProgress.text = message }
                    },
                    beforeExchange = { remaining -> dep.timeout = minOf(timeoutMs.toLong(), remaining).coerceAtLeast(1).toInt() }
                )
                publish(token) {
                    imageProgress.text = "更新待ち終了候補。実画面で色・向き・全体を確認してください。"
                    resultView.text = "通信手順は終了候補です。表示成功は未判定。実物の写真とログで確認してください。"
                }
            } catch (e: Exception) {
                val safeError = if (e is TagLostException) "タグ離脱。給電位置を保てませんでした" else EinkyProtocol.safeError(e)
                val detail = "IMAGE POC STOP: $safeError. 自動再試行しません。既送信の効果は取り消せません。"
                appendCurrent(token, detail)
                synchronized(sessionLock) { if (token == generation.get()) { connection = null; connecting = null } }
                try { dep.close() } catch (_: IOException) { }
                publish(token) {
                    imageProgress.text = getString(R.string.poc_stop, safeError)
                    resultView.text = detail
                }
            } finally {
                imageTransferActive = false; busy.set(false)
                runOnUiThread { if (!isDestroyed) { updateState(); renderLog() } }
            }
        }
    }

    private fun sendCommand() {
        val bytes: ByteArray
        val timeoutMs: Int
        try { bytes = Apdu.parse(command.text.toString()); timeoutMs = Apdu.timeout(timeout.text.toString()) }
        catch (e: IllegalArgumentException) { showError("入力エラー: ${e.message}"); return }
        val dep = connection
        if (dep == null || !dep.isConnected) { showError("ISO-DEP未接続です"); return }
        if (bytes.size > dep.maxTransceiveLength) { showError("送信長 ${bytes.size} bytes は端末の上限 ${dep.maxTransceiveLength} bytes を超えます"); return }
        if (!busy.compareAndSet(false, true)) return
        val token = generation.get()
        updateState()
        worker.execute {
            var started = 0L
            try {
                check(resumed && token == generation.get()) { "接続が変更されました。再送信操作が必要です" }
                dep.timeout = timeoutMs
                if (!appendCurrent(token, "TX: ${Apdu.hex(bytes)} | length=${bytes.size} bytes | timeout=$timeoutMs ms")) return@execute
                started = SystemClock.elapsedRealtimeNanos()
                val response = dep.transceive(bytes)
                val duration = (SystemClock.elapsedRealtimeNanos() - started) / 1_000_000.0
                val detail = "RX: ${Apdu.hex(response)}\n応答長: ${response.size} bytes\nDuration: ${"%.3f".format(java.util.Locale.ROOT, duration)} ms\n${Apdu.status(response)}"
                appendCurrent(token, detail)
                publish(token) { resultView.text = getString(R.string.tx_result, Apdu.hex(bytes), detail) }
            } catch (e: Exception) {
                val elapsed = if (started == 0L) "未送信" else "${(SystemClock.elapsedRealtimeNanos() - started) / 1_000_000} ms"
                val detail = "ERROR: ${if (e is TagLostException) "タグ離脱" else e.javaClass.simpleName}: ${e.message} | Duration: $elapsed"
                appendCurrent(token, detail)
                synchronized(sessionLock) { if (token == generation.get()) { connection = null; connecting = null } }
                try { dep.close() } catch (_: IOException) { }
                publish(token) { resultView.text = getString(R.string.tx_error, Apdu.hex(bytes), detail) }
            } finally {
                busy.set(false)
                runOnUiThread { if (!isDestroyed) { updateState(); renderLog() } }
            }
        }
    }
    @Deprecated("Platform Activity result API used to avoid an extra runtime dependency")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == IMPORT_PNG_REQUEST) { receiveLocalImage(resultCode, data); return }
        if (requestCode != 100) return
        val snapshot = pendingExport; pendingExport = null
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        if (snapshot == null) { showError("画面の再生成で保存が中止されました。再度エクスポートしてください。"); return }
        worker.execute {
            try {
                val stream = contentResolver.openOutputStream(uri, "wt") ?: throw IOException("保存先を開けません")
                stream.bufferedWriter(Charsets.UTF_8).use { it.write(snapshot) }
                runOnUiThread { if (!isDestroyed) Toast.makeText(this, "ログを保存しました", Toast.LENGTH_LONG).show() }
            } catch (e: Exception) {
                runOnUiThread { if (!isDestroyed) showError("保存失敗: ${e.javaClass.simpleName}: ${e.message}") }
            }
        }
    }
}
