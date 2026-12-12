package app.sufyan

import android.os.Build
import android.view.View
import android.view.WindowInsets

/** أندرويد 15 وما فوق بيرسم التطبيق تحت شريط الحالة، فبنزوّد padding بنفس مقاس الأشرطة. */
fun View.padForSystemBars() {
    val l = paddingLeft
    val t = paddingTop
    val r = paddingRight
    val b = paddingBottom
    setOnApplyWindowInsetsListener { v, insets ->
        if (Build.VERSION.SDK_INT >= 30) {
            val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
            v.setPadding(l + i.left, t + i.top, r + i.right, b + i.bottom)
        } else {
            @Suppress("DEPRECATION")
            v.setPadding(
                l + insets.systemWindowInsetLeft, t + insets.systemWindowInsetTop,
                r + insets.systemWindowInsetRight, b + insets.systemWindowInsetBottom
            )
        }
        insets
    }
    requestApplyInsets()
}
