package org.geckoos

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*

const val BG = 0xFF14261F.toInt()
const val CARD = 0xF021392E.toInt()
const val FG = 0xFFE9F2D8.toInt()
const val ACCENT = 0xFFB7E35F.toInt()

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

fun Context.round(color: Int, radius: Int = 20) =
    GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }

/** Bar background. With a wallpaper, a tiny copy of its lower edge, stretched, gives a soft blur. */
fun Context.frosted(image: Bitmap?): Drawable {
    if (image == null) return ColorDrawable(BG)
    val h = (image.height / 10).coerceAtLeast(1)
    val strip = Bitmap.createBitmap(image, 0, image.height - h, image.width, h)
    val tiny = Bitmap.createScaledBitmap(strip, 16, 2, true)
    return LayerDrawable(arrayOf(BitmapDrawable(resources, tiny), ColorDrawable(0x9914261F.toInt())))
}

fun Context.label(s: String, size: Float = 14f) = TextView(this).apply {
    text = s; textSize = size; setTextColor(FG); gravity = Gravity.CENTER
}

fun Context.iconButton(icon: Int, name: String, action: () -> Unit) = ImageButton(this).apply {
    setImageResource(icon); contentDescription = name
    setBackgroundResource(android.R.color.transparent)
    minimumWidth = dp(48); minimumHeight = dp(48)
    setOnClickListener { action() }
}

fun Context.tile(icon: Int, name: String, action: () -> Unit) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
    background = round(CARD)
    setPadding(dp(8), dp(16), dp(8), dp(16))
    addView(ImageView(context).apply { setImageResource(icon) }, dp(32), dp(32))
    addView(label(name))
    setOnClickListener { action() }
}

/** Equal-width card grid. */
fun Context.grid(columns: Int, items: List<View>) = GridLayout(this).apply {
    columnCount = columns
    for (v in items) addView(v, GridLayout.LayoutParams(
        GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)
    ).apply { width = 0; setMargins(dp(6), dp(6), dp(6), dp(6)) })
}

/** False on old Android, in battery saver, or where the phone maker disabled blur. */
fun Context.canBlur() = Build.VERSION.SDK_INT >= 31 &&
    getSystemService(WindowManager::class.java).isCrossWindowBlurEnabled

fun Activity.sheet(content: View): Dialog = Dialog(this).apply {
    requestWindowFeature(Window.FEATURE_NO_TITLE)
    setContentView(ScrollView(context).apply {
        background = round(if (canBlur()) 0xB314261F.toInt() else BG, 28); setPadding(dp(12), dp(12), dp(12), dp(12)); addView(content)
    })
    show()
    window?.apply {
        setBackgroundDrawable(ColorDrawable(0))
        setGravity(Gravity.BOTTOM)
        setLayout(-1, -2)
        setWindowAnimations(android.R.style.Animation_InputMethod)
        if (Build.VERSION.SDK_INT >= 31 && canBlur()) {
            addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            attributes = attributes.apply { blurBehindRadius = dp(20) }
        }
    }
}
