package jp.showyou.nfcapdutool

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.*
import kotlin.math.roundToInt

/** A source-pixel crop rectangle, shared by the overlay and the final pure transform. */
data class ImageEditSpec(val mode: Int, val crop: ImageTransform.Crop,
    val quantization: PaletteQuantizer.Mode = PaletteQuantizer.Mode.OFF)

class ImageEditorDialog(
    private val activity: Activity,
    private val source: OriginalImage,
    private val previous: ImageEditSpec?,
    private val apply: (DemoImage.Raster, ImageEditSpec, Bitmap) -> Unit,
    private val dismissed: () -> Unit
) {
    fun show(): AlertDialog {
        fun dp(value: Int) = (value * activity.resources.displayMetrics.density).roundToInt()
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        val scroll = ScrollView(activity).apply { addView(column); isSaveEnabled = false }
        fun text(value: String) = TextView(activity).apply {
            text = value; setPadding(0, dp(4), 0, dp(4)); isSaveEnabled = false; column.addView(this)
        }
        text(activity.getString(R.string.editor_dimensions, source.width, source.height))
        text(activity.getString(R.string.editor_instructions))
        var mode = previous?.mode ?: 0
        val modes = RadioGroup(activity).apply {
            isSaveEnabled = false; isSaveFromParentEnabled = false; column.addView(this)
        }
        val ids = intArrayOf(R.id.edit_crop, R.id.edit_fit, R.id.edit_stretch)
        val labels = intArrayOf(R.string.editor_crop, R.string.editor_fit, R.string.editor_stretch)
        for (i in ids.indices) modes.addView(RadioButton(activity).apply {
            id = ids[i]; setText(labels[i]); isSaveEnabled = false
        })
        modes.check(ids[mode])
        val cropView = CropSelectionView(activity, source).apply {
            contentDescription = activity.getString(R.string.editor_crop_accessibility)
            column.addView(this, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(220)))
        }
        previous?.let { cropView.setRegion(it.crop) }
        val cropInfo = text("")
        val zoom = SeekBar(activity).apply {
            max = 700; isSaveEnabled = false
            progress = (minOf(source.width, source.height) * 100 / cropView.region.size - 100).coerceIn(0, 700)
            column.addView(this)
        }
        val reset = Button(activity).apply { setText(R.string.editor_reset); column.addView(this) }
        val preview = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = activity.getString(R.string.editor_preview)
            column.addView(this, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(140)))
        }
        // New originals always start OFF. Re-editing restores only this image's explicit choice.
        val reduce = CheckBox(activity).apply {
            setText(R.string.quantization_enable); isSaveEnabled = false
            isChecked = previous?.quantization?.let { it != PaletteQuantizer.Mode.OFF } ?: false
            column.addView(this)
        }
        val dither = CheckBox(activity).apply {
            setText(R.string.quantization_enable_dither); isSaveEnabled = false
            isChecked = previous?.quantization == PaletteQuantizer.Mode.FLOYD_STEINBERG
            column.addView(this)
        }
        text(activity.getString(R.string.quantization_help))
        val quantizationInfo = text("")
        fun selectedQuantization(): PaletteQuantizer.Mode = when {
            !reduce.isChecked -> PaletteQuantizer.Mode.OFF
            dither.isChecked -> PaletteQuantizer.Mode.FLOYD_STEINBERG
            else -> PaletteQuantizer.Mode.NEAREST
        }
        fun result(): DemoImage.Raster = source.render(mode, cropView.region, selectedQuantization())
        val errorText = text("")
        var currentDialog: AlertDialog? = null
        var candidate: DemoImage.Raster? = null
        var candidateSpec: ImageEditSpec? = null
        var candidateBitmap: Bitmap? = null
        fun failPreview(message: String) {
            candidate = null; candidateSpec = null; candidateBitmap = null
            preview.setImageDrawable(null)
            errorText.text = message
            currentDialog?.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = false
        }
        fun refresh() {
            try {
            val region = cropView.region
            dither.isEnabled = reduce.isChecked
            quantizationInfo.setText(when (selectedQuantization()) {
                PaletteQuantizer.Mode.OFF -> R.string.quantization_off
                PaletteQuantizer.Mode.NEAREST -> R.string.quantization_nearest
                PaletteQuantizer.Mode.FLOYD_STEINBERG -> R.string.quantization_dither
            })
            cropInfo.text = activity.getString(R.string.editor_region, region.left, region.top, region.size)
            zoom.isEnabled = mode == 0
            reset.isEnabled = mode == 0
            cropView.cropEnabled = mode == 0
            val image = result()
            val bitmap = Bitmap.createBitmap(image.argb(), 240, 240, Bitmap.Config.ARGB_8888)
            preview.setImageBitmap(bitmap)
            candidate = image
            candidateSpec = ImageEditSpec(mode, region, selectedQuantization())
            candidateBitmap = bitmap
            errorText.text = ""
            currentDialog?.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = true
            } catch (_: OutOfMemoryError) {
                failPreview(activity.getString(R.string.editor_preview_memory_error))
            } catch (error: LocalImagePixels.Rejected) {
                failPreview(error.reason.userMessage)
            } catch (_: IllegalArgumentException) {
                failPreview(activity.getString(R.string.editor_preview_error))
            }
        }
        reduce.setOnCheckedChangeListener { _, _ -> refresh() }
        dither.setOnCheckedChangeListener { _, _ -> refresh() }
        cropView.changed = { refresh() }
        zoom.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) cropView.setZoom(progress + 100)
            }
            override fun onStartTrackingTouch(bar: SeekBar?) { }
            override fun onStopTrackingTouch(bar: SeekBar?) { }
        })
        reset.setOnClickListener {
            zoom.progress = 0
            cropView.setRegion(source.centeredCrop())
        }
        modes.setOnCheckedChangeListener { _, checked ->
            mode = ids.indexOf(checked).coerceAtLeast(0); refresh()
        }
        refresh()
        return AlertDialog.Builder(activity)
            .setTitle(R.string.editor_title)
            .setView(scroll)
            .setNegativeButton(R.string.editor_cancel, null)
            .setPositiveButton(R.string.editor_apply, null)
            .create().also { dialog ->
                currentDialog = dialog
                dialog.setOnDismissListener { currentDialog = null; dismissed() }
                dialog.show()
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).apply {
                    isEnabled = candidate != null
                    setOnClickListener {
                        val image = candidate
                        val spec = candidateSpec
                        val bitmap = candidateBitmap
                        if (image != null && spec != null && bitmap != null) {
                            try {
                                // Reuse the exact successful preview; no transform/allocation on acceptance.
                                apply(image, spec, bitmap)
                                dialog.dismiss()
                            } catch (_: OutOfMemoryError) {
                                failPreview(activity.getString(R.string.editor_preview_memory_error))
                            } catch (_: IllegalArgumentException) {
                                failPreview(activity.getString(R.string.editor_preview_error))
                            }
                        }
                    }
                }
            }
    }
}

/** Small nearest-neighbour display bitmap; never allocates a full-size source ARGB copy. */
// Constructed only by this dialog; never inflated from XML.
@android.annotation.SuppressLint("ViewConstructor")
private class CropSelectionView(context: Context, private val source: OriginalImage) : View(context) {
    var changed: (() -> Unit)? = null
    var cropEnabled = true
        set(value) { field = value; invalidate() }
    var region = source.centeredCrop()
        private set
    private val paint = Paint().apply { isFilterBitmap = false }
    private val imageRect = RectF()
    private val thumbnail: Bitmap
    private var scale = 1f
    private var imageLeft = 0f
    private var imageTop = 0f
    private var downX = 0f
    private var downY = 0f
    private var downRegion = region

    init {
        isFocusable = true; isClickable = true; isSaveEnabled = false
        val factor = minOf(1.0, 640.0 / maxOf(source.width, source.height))
        val tw = maxOf(1, (source.width * factor).roundToInt())
        val th = maxOf(1, (source.height * factor).roundToInt())
        val pixels = IntArray(tw * th) { i ->
            val x = ((2L * (i % tw) + 1) * source.width / (2L * tw)).toInt().coerceAtMost(source.width - 1)
            val y = ((2L * (i / tw) + 1) * source.height / (2L * th)).toInt().coerceAtMost(source.height - 1)
            source.argb[y * source.width + x]
        }
        thumbnail = Bitmap.createBitmap(pixels, tw, th, Bitmap.Config.ARGB_8888)
    }

    fun setRegion(value: ImageTransform.Crop) {
        require(value.size > 0 && value.left >= 0 && value.top >= 0 &&
            value.left.toLong() + value.size <= source.width && value.top.toLong() + value.size <= source.height)
        region = value; invalidate(); changed?.invoke()
    }
    fun setZoom(percent: Int) {
        val size = source.centeredCrop(percent).size
        val cx = region.left + region.size / 2.0
        val cy = region.top + region.size / 2.0
        setRegion(ImageTransform.Crop((cx - size / 2.0).roundToInt().coerceIn(0, source.width - size),
            (cy - size / 2.0).roundToInt().coerceIn(0, source.height - size), size))
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.DKGRAY)
        scale = minOf(width.toFloat() / source.width, height.toFloat() / source.height)
        imageLeft = (width - source.width * scale) / 2
        imageTop = (height - source.height * scale) / 2
        paint.style = Paint.Style.FILL; paint.color = Color.WHITE
        imageRect.set(imageLeft, imageTop, imageLeft + source.width * scale, imageTop + source.height * scale)
        canvas.drawBitmap(thumbnail, null, imageRect, paint)
        if (!cropEnabled) return
        val l = imageLeft + region.left * scale
        val t = imageTop + region.top * scale
        val r = l + region.size * scale
        val b = t + region.size * scale
        paint.color = 0x99000000.toInt()
        canvas.drawRect(0f, 0f, width.toFloat(), t, paint)
        canvas.drawRect(0f, b, width.toFloat(), height.toFloat(), paint)
        canvas.drawRect(0f, t, l, b, paint)
        canvas.drawRect(r, t, width.toFloat(), b, paint)
        paint.color = Color.WHITE; paint.style = Paint.Style.STROKE; paint.strokeWidth = 2 * resources.displayMetrics.density
        canvas.drawRect(l, t, r, b, paint)
        paint.style = Paint.Style.FILL
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!cropEnabled || scale <= 0) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downX = event.x; downY = event.y; downRegion = region; return true
            }
            MotionEvent.ACTION_MOVE -> {
                val x = downRegion.left + ((event.x - downX) / scale).roundToInt()
                val y = downRegion.top + ((event.y - downY) / scale).roundToInt()
                setRegion(ImageTransform.Crop(x.coerceIn(0, source.width - region.size),
                    y.coerceIn(0, source.height - region.size), region.size)); return true
            }
            MotionEvent.ACTION_UP -> { parent?.requestDisallowInterceptTouchEvent(false); performClick(); return true }
            MotionEvent.ACTION_CANCEL -> { parent?.requestDisallowInterceptTouchEvent(false); return true }
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!cropEnabled) return super.onKeyDown(keyCode, event)
        val dx = when (keyCode) { KeyEvent.KEYCODE_DPAD_LEFT -> -1; KeyEvent.KEYCODE_DPAD_RIGHT -> 1; else -> 0 }
        val dy = when (keyCode) { KeyEvent.KEYCODE_DPAD_UP -> -1; KeyEvent.KEYCODE_DPAD_DOWN -> 1; else -> 0 }
        if (dx == 0 && dy == 0) return super.onKeyDown(keyCode, event)
        setRegion(ImageTransform.Crop((region.left + dx).coerceIn(0, source.width - region.size),
            (region.top + dy).coerceIn(0, source.height - region.size), region.size)); return true
    }
}
