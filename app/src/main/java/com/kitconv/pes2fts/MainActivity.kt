package com.kitconv.pes2fts

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.graphics.*
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.widget.*

class MainActivity : Activity() {
    private var result: Bitmap? = null
    private lateinit var preview: ImageView
    private lateinit var save: Button
    private lateinit var status: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 48, 32, 32); gravity = Gravity.CENTER_HORIZONTAL }
        val pick = Button(this).apply { text = "Elegir kit PES 2021 (PNG)" ; setOnClickListener { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), 1) } }
        save = Button(this).apply { text = "Guardar kit FTS 15"; isEnabled = false; setOnClickListener { save() } }
        status = TextView(this)
        preview = ImageView(this).apply {
            // checkerboard so the transparent background is visible
            val cb = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply { setPixel(0, 0, 0xFFFFFFFF.toInt()); setPixel(1, 1, 0xFFFFFFFF.toInt()); setPixel(1, 0, 0xFFCCCCCC.toInt()); setPixel(0, 1, 0xFFCCCCCC.toInt()) }
            background = android.graphics.drawable.BitmapDrawable(resources, Bitmap.createScaledBitmap(cb, 32, 32, false)).apply { setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
            adjustViewBounds = true
        }
        root.addView(pick); root.addView(save); root.addView(status); root.addView(preview, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        val uri: Uri = data?.data ?: return
        if (req != 1 || res != RESULT_OK) return
        Thread {
            try {
                val pes = contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }
                val tpl = assets.open("fts_template.png").use { BitmapFactory.decodeStream(it) }
                val out = KitConverter.convert(pes, tpl)
                runOnUiThread { result = out; preview.setImageBitmap(out); save.isEnabled = true; status.text = "Listo (512x512)" }
            } catch (e: Exception) { runOnUiThread { status.text = "Error: ${e.message}" } }
        }.start()
    }

    private fun save() {
        val bmp = result ?: return
        val v = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "fts15_kit_${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/FTS15Kits")
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)
        if (uri == null) { status.text = "No se pudo guardar"; return }
        contentResolver.openOutputStream(uri)!!.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        status.text = "Guardado en Pictures/FTS15Kits"
    }
}
