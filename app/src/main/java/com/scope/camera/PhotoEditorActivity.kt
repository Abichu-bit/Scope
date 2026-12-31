package com.scope.camera

import android.content.ContentValues
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

class PhotoEditorActivity : AppCompatActivity() {
    companion object { const val EXTRA_URI = "photo_uri" }

    private lateinit var photo: ImageView
    private lateinit var photoStage: FrameLayout
    private lateinit var vignetteLayer: VignetteOverlay
    private lateinit var controls: LinearLayout
    private lateinit var tabs: LinearLayout
    private lateinit var bitmap: Bitmap
    private var uri: Uri? = null
    private var selectedLook = "Original"
    private var selectedFrame = "None"
    private var vignette = false
    private var brightness = 0
    private var contrast = 100
    private var activeTab = "Looks"
    private val lookNames = listOf("Original", "Soft", "Honey", "Sienna", "Archive", "Mono")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        uri = intent.getStringExtra(EXTRA_URI)?.let(Uri::parse)
        val source = uri
        if (source == null) { finish(); return }
        bitmap = decodePhoto(source) ?: run {
            Toast.makeText(this, "Couldn't open this photo", Toast.LENGTH_LONG).show()
            finish(); return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(8, 8, 9))
            setPadding(dp(12), dp(5), dp(12), dp(12))
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val back = TextView(this).apply {
            text = "‹"; textSize = 34f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setOnClickListener { finish() }
        }
        header.addView(back, LinearLayout.LayoutParams(dp(42), dp(48)))
        val title = TextView(this).apply {
            text = "D A R K R O O M"; textSize = 11f; setTextColor(0xFFEDEDED.toInt())
            gravity = Gravity.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        val save = TextView(this).apply {
            text = "SAVE"; textSize = 11f; setTextColor(Color.rgb(255, 218, 61))
            typeface = android.graphics.Typeface.DEFAULT_BOLD; setPadding(dp(12), dp(12), dp(4), dp(12))
            setOnClickListener { saveCopy() }
        }
        header.addView(save)
        root.addView(header)

        photoStage = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }
        photo = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageBitmap(bitmap)
            setPadding(dp(9), dp(5), dp(9), dp(5))
        }
        photoStage.addView(photo, FrameLayout.LayoutParams(-1, -1))
        vignetteLayer = VignetteOverlay(this).apply { visibility = View.GONE }
        photoStage.addView(vignetteLayer, FrameLayout.LayoutParams(-1, -1))
        root.addView(photoStage, LinearLayout.LayoutParams(-1, 0, 1f))

        tabs = LinearLayout(this).apply { gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL }
        listOf("Looks", "Adjust", "Effects", "Frames").forEach { name ->
            val tab = TextView(this).apply {
                text = name; textSize = 12f; gravity = Gravity.CENTER
                setTextColor(if (name == activeTab) Color.WHITE else 0xFF999999.toInt())
                setPadding(dp(12), dp(12), dp(12), dp(12))
                setOnClickListener { activeTab = name; refreshControls() }
            }
            tabs.addView(tab, LinearLayout.LayoutParams(0, dp(48), 1f))
        }
        root.addView(tabs)
        val divider = View(this).apply { setBackgroundColor(0x33222222) }
        root.addView(divider, LinearLayout.LayoutParams(-1, dp(1)))
        controls = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        root.addView(controls, LinearLayout.LayoutParams(-1, dp(112)))
        setContentView(root)
        refreshControls()
    }

    private fun decodePhoto(source: Uri): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / sample > 2600 || bounds.outHeight / sample > 2600) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
            contentResolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, options) }
        } catch (_: Exception) { null }
    }

    private fun refreshControls() {
        tabs.childrenColor(activeTab)
        controls.removeAllViews()
        when (activeTab) {
            "Looks" -> horizontalChoices(lookNames, selectedLook) { selectedLook = it; applyPreview() }
            "Adjust" -> {
                addSlider("Light", brightness + 100, 200) { brightness = it - 100; applyPreview() }
                addSlider("Contrast", contrast, 200) { contrast = it; applyPreview() }
            }
            "Effects" -> {
                horizontalChoices(listOf("Clean", "Vignette"), if (vignette) "Vignette" else "Clean") {
                    vignette = it == "Vignette"; applyPreview()
                }
            }
            "Frames" -> horizontalChoices(listOf("None", "White", "Black", "Paper", "Specs"), selectedFrame) {
                selectedFrame = it; applyPreview()
            }
        }
    }

    private fun horizontalChoices(items: List<String>, selected: String, action: (String) -> Unit) {
        val scroller = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        items.forEach { item ->
            val chip = TextView(this).apply {
                text = item; textSize = 12f; gravity = Gravity.CENTER
                setTextColor(if (item == selected) Color.rgb(255, 218, 61) else Color.WHITE)
                background = rounded(if (item == selected) 0x553F3715 else 0x442B2B2B, 22)
                setPadding(dp(15), dp(10), dp(15), dp(10))
                setOnClickListener { action(item); refreshControls() }
            }
            row.addView(chip, LinearLayout.LayoutParams(-2, dp(42)).apply {
                marginStart = dp(4); marginEnd = dp(4)
            })
        }
        scroller.addView(row)
        controls.addView(scroller, LinearLayout.LayoutParams(-1, dp(58)))
    }

    private fun addSlider(name: String, initial: Int, maxValue: Int, changed: (Int) -> Unit) {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), 0, dp(4), 0) }
        val label = TextView(this).apply {
            text = name; textSize = 10f; setTextColor(0xFFBBBBBB.toInt())
        }
        row.addView(label, LinearLayout.LayoutParams(dp(62), -2))
        val seek = SeekBar(this).apply {
            max = maxValue; progress = initial
            progressTintList = android.content.res.ColorStateList.valueOf(Color.rgb(255, 218, 61))
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) changed(progress)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        row.addView(seek, LinearLayout.LayoutParams(0, dp(38), 1f))
        controls.addView(row, LinearLayout.LayoutParams(-1, dp(49)))
    }

    private fun applyPreview() {
        val sat = when (selectedLook) {
            "Mono" -> 0f
            "Archive" -> .72f
            "Soft" -> .82f
            else -> 1f
        }
        val matrix = ColorMatrix().apply { setSaturation(sat) }
        val contrastFactor = contrast / 100f
        val offset = (1f - contrastFactor) * 127f + brightness * 1.65f
        val tonal = ColorMatrix(floatArrayOf(
            contrastFactor,0f,0f,0f,offset,
            0f,contrastFactor,0f,0f,offset,
            0f,0f,contrastFactor,0f,offset,
            0f,0f,0f,1f,0f
        ))
        matrix.postConcat(tonal)
        val warmth = when (selectedLook) { "Honey" -> 1.07f; "Sienna" -> 1.12f; "Archive" -> 1.05f; else -> 1f }
        if (warmth != 1f) matrix.postConcat(ColorMatrix(floatArrayOf(
            warmth,0f,0f,0f,4f, 0f,1f,0f,0f,1f, 0f,0f,.92f,0f,-3f, 0f,0f,0f,1f,0f
        )))
        photo.colorFilter = android.graphics.ColorMatrixColorFilter(matrix)
        photoStage.background = when (selectedFrame) {
            "White", "Specs" -> android.graphics.drawable.ColorDrawable(Color.WHITE)
            "Black" -> android.graphics.drawable.ColorDrawable(Color.BLACK)
            "Paper" -> android.graphics.drawable.ColorDrawable(Color.rgb(222, 213, 193))
            else -> android.graphics.drawable.ColorDrawable(Color.BLACK)
        }
        vignetteLayer.visibility = if (vignette) View.VISIBLE else View.GONE
        vignetteLayer.invalidate()
        photoStage.invalidate()
    }

    private fun saveCopy() {
        try {
            val frameMargin = if (selectedFrame == "None") 0 else max(bitmap.width, bitmap.height) / 18
            val out = Bitmap.createBitmap(bitmap.width + frameMargin * 2,
                bitmap.height + frameMargin * 2 + if (selectedFrame == "Specs") frameMargin else 0,
                Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val bg = when (selectedFrame) {
                "White", "Specs" -> Color.WHITE
                "Paper" -> Color.rgb(222, 213, 193)
                "Black" -> Color.BLACK
                else -> Color.BLACK
            }
            canvas.drawColor(bg)
            val matrix = ColorMatrix().apply {
                setSaturation(when (selectedLook) { "Mono" -> 0f; "Archive" -> .72f; "Soft" -> .82f; else -> 1f })
            }
            val factor = contrast / 100f
            val offset = (1f-factor)*127f + brightness*1.65f
            matrix.postConcat(ColorMatrix(floatArrayOf(
                factor,0f,0f,0f,offset, 0f,factor,0f,0f,offset,
                0f,0f,factor,0f,offset, 0f,0f,0f,1f,0f
            )))
            val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = android.graphics.ColorMatrixColorFilter(matrix)
            }
            val dest = RectF(frameMargin.toFloat(), frameMargin.toFloat(),
                (out.width-frameMargin).toFloat(), (out.height-frameMargin-if(selectedFrame=="Specs")frameMargin else 0).toFloat())
            canvas.drawBitmap(bitmap, null, dest, p)
            if (vignette) {
                val radius = max(out.width, out.height) * .7f
                val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(out.width/2f, out.height/2f, radius,
                        intArrayOf(Color.TRANSPARENT, 0x66000000), floatArrayOf(.55f, 1f), Shader.TileMode.CLAMP)
                }
                canvas.drawRect(dest, shade)
            }
            if (selectedFrame == "Specs") {
                val stamp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(215, 135, 57); textSize = max(18f, out.width*.018f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                }
                canvas.drawText(SimpleDateFormat("yyyy.MM.dd", Locale.US).format(Date()),
                    frameMargin.toFloat(), out.height-frameMargin*.38f, stamp)
            }
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "SCOPE_EDIT_" + System.currentTimeMillis() + ".jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (android.os.Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SCOPE/Edits")
            }
            val target = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Couldn't create output photo")
            contentResolver.openOutputStream(target)?.use { outStream ->
                out.compress(Bitmap.CompressFormat.JPEG, 94, outStream)
            } ?: throw IllegalStateException("Couldn't write photo")
            Toast.makeText(this, "Edited copy saved to Pictures/SCOPE/Edits", Toast.LENGTH_LONG).show()
        } catch (error: Exception) {
            Toast.makeText(this, "Couldn't save: " + (error.localizedMessage ?: "unknown error"), Toast.LENGTH_LONG).show()
        }
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), 0x55FFFFFF)
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun LinearLayout.childrenColor(selected: String) {
        for (index in 0 until childCount) {
            val child = getChildAt(index) as? TextView ?: continue
            val active = child.text.toString() == selected
            child.setTextColor(if (active) Color.WHITE else 0xFF999999.toInt())
            child.background = if (active) rounded(0x553A3A3A, 18) else null
        }
    }

    private class VignetteOverlay(context: android.content.Context) : View(context) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val radius = max(width, height) * .72f
            p.shader = RadialGradient(width/2f, height/2f, radius,
                intArrayOf(Color.TRANSPARENT, 0x66000000), floatArrayOf(.56f, 1f), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
            p.shader = null
        }
    }
}
