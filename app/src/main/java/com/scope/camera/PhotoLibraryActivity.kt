package com.scope.camera

import android.content.ContentUris
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity

class PhotoLibraryActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(8, 8, 9))
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val back = TextView(this).apply {
            text = "‹"; textSize = 34f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setOnClickListener { finish() }
        }
        header.addView(back, LinearLayout.LayoutParams(dp(42), dp(48)))
        val title = TextView(this).apply {
            text = "YOUR FRAMES"; textSize = 13f; letterSpacing = .18f
            setTextColor(Color.WHITE); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        val import = TextView(this).apply {
            text = "IMPORT"; textSize = 11f; setTextColor(Color.rgb(255, 218, 61))
            typeface = Typeface.DEFAULT_BOLD; setPadding(dp(12), dp(12), dp(4), dp(12))
            setOnClickListener { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), 41) }
        }
        header.addView(import)
        root.addView(header)

        val scroll = ScrollView(this)
        val grid = GridLayout(this).apply { columnCount = 3; alignmentMode = GridLayout.ALIGN_BOUNDS }
        scroll.addView(grid)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        loadImages(grid)
    }

    private fun loadImages(grid: GridLayout) {
        val projection = arrayOf(MediaStore.Images.Media._ID)
        val selection: String?
        val args: Array<String>?
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            selection = MediaStore.Images.Media.RELATIVE_PATH + " LIKE ?"
            args = arrayOf("Pictures/SCOPE%")
        } else {
            @Suppress("DEPRECATION")
            run {
                selection = MediaStore.Images.Media.DATA + " LIKE ?"
                args = arrayOf("%/Pictures/SCOPE/%")
            }
        }
        val cursor = contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection, selection, args, MediaStore.Images.Media.DATE_ADDED + " DESC"
        )
        var count = 0
        cursor?.use {
            val idColumn = it.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            while (it.moveToNext()) {
                val id = it.getLong(idColumn)
                val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                val image = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setImageURI(uri)
                    setBackgroundColor(Color.rgb(28, 28, 30))
                    setOnClickListener {
                        startActivity(Intent(this@PhotoLibraryActivity, PhotoEditorActivity::class.java)
                            .putExtra(PhotoEditorActivity.EXTRA_URI, uri.toString()))
                    }
                }
                val size = resources.displayMetrics.widthPixels / 3 - dp(5)
                val lp = GridLayout.LayoutParams().apply {
                    width = size; height = size; setMargins(dp(2), dp(2), dp(2), dp(2))
                }
                grid.addView(image, lp)
                count++
            }
        }
        if (count == 0) {
            val empty = TextView(this).apply {
                text = "Your photographs will appear here.\n\nTap IMPORT to edit a photo from your gallery."
                textSize = 14f; setTextColor(0xFFB8B8B8.toInt())
                gravity = Gravity.CENTER; setPadding(dp(20), dp(80), dp(20), dp(40))
            }
            grid.addView(empty, GridLayout.LayoutParams().apply { width = resources.displayMetrics.widthPixels - dp(32); height = dp(240) })
        }
    }

    @Deprecated("Legacy import callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 41 && resultCode == RESULT_OK) {
            data?.data?.let { uri ->
                startActivity(Intent(this, PhotoEditorActivity::class.java)
                    .putExtra(PhotoEditorActivity.EXTRA_URI, uri.toString()))
            }
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
