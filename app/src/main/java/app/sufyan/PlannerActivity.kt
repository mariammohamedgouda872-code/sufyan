package app.sufyan

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CalendarView
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Calendar

/** التقويم الميلادي + جدول مهام اليوم المختار. المهام بتتحفظ على الموبايل وبتفضل ثابتة. */
class PlannerActivity : Activity() {
    private lateinit var list: LinearLayout
    private lateinit var title: TextView
    private var day: Calendar = Calendar.getInstance()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.setFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE, android.view.WindowManager.LayoutParams.FLAG_SECURE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(getColor(R.color.bg))
            setPadding(dp(16), dp(12), dp(16), dp(12))
            padForSystemBars()
        }
        root.addView(TextView(this).apply {
            text = "التقويم وجدول المهام"
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.ink))
        })
        val cal = CalendarView(this).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setOnDateChangeListener { _, y, m, d ->
                day = Calendar.getInstance().apply { set(y, m, d, 0, 0, 0); set(Calendar.MILLISECOND, 0) }
                refresh()
            }
        }
        root.addView(cal, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(300)))
        title = TextView(this).apply {
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.ink))
            setPadding(0, dp(8), 0, dp(4))
        }
        root.addView(title)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(Button(this).apply {
            text = "＋ أضيفي مهمة لليوم ده"
            setTextColor(Color.WHITE)
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(getColor(R.color.accent)) }
            setOnClickListener { addTask() }
        })
        root.addView(Button(this).apply {
            text = "🕌 روتين الأذكار والقرآن"
            setOnClickListener { routineDialog() }
        })
        setContentView(root)
        refresh()
    }

    private fun range(): Pair<Long, Long> {
        val s = (day.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        return s.timeInMillis to s.timeInMillis + 86400000L
    }

    private fun refresh() {
        val (from, to) = range()
        title.text = "مهام " + Fmt.dateLong(from)
        list.removeAllViews()
        val tasks = TaskStore.all(this).filter { it.at in from until to }.sortedBy { it.at }
        val events = try { CalendarReader.between(this, from, to) } catch (e: Exception) { emptyList() }
        if (tasks.isEmpty() && events.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "مفيش مهام في اليوم ده. اضغطي «أضيفي مهمة»."
                setTextColor(getColor(R.color.muted))
                setPadding(0, dp(8), 0, dp(8))
            })
        }
        tasks.forEach { t ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(getColor(R.color.surface)) }
            }
            row.addView(TextView(this).apply {
                text = Fmt.time(t.at) + "  ·  " + t.title
                textSize = 16f
                setTextColor(if (t.done) getColor(R.color.muted) else getColor(R.color.ink))
                if (t.done) paintFlags = paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (!t.done) row.addView(small("تم") { Actions.done(this, t.id); refresh() })
            row.addView(small("مسح") { Actions.delete(this, t.id); refresh() })
            list.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
        }
        events.forEach { e ->
            list.addView(TextView(this).apply {
                text = "📅 " + Fmt.time(e.start) + "  ·  " + e.title + "  (من تقويم جوجل)"
                setTextColor(getColor(R.color.muted))
                setPadding(dp(12), dp(6), dp(12), dp(6))
            })
        }
    }

    private fun small(t: String, f: () -> Unit) = Button(this).apply {
        text = t
        textSize = 13f
        setOnClickListener { f() }
    }

    private fun routineDialog() {
        AlertDialog.Builder(this)
            .setTitle("روتين الأذكار والقرآن")
            .setMessage("هنحط كل يوم: أذكار الصباح، ورد القرآن، أذكار المساء، أذكار النوم. اختاري ساعة صحيانك وبعدها ساعة نومك.")
            .setPositiveButton("ابدأ") { _, _ ->
                TimePickerDialog(this, { _, h, m ->
                    val w = h * 60 + m
                    TimePickerDialog(this, { _, h2, m2 ->
                        Routine.apply(this, w, h2 * 60 + m2)
                        refresh()
                        android.widget.Toast.makeText(this, "اتظبط الروتين لـ 14 يوم وبيتجدد لوحده.", android.widget.Toast.LENGTH_LONG).show()
                    }, Routine.sleep(this) / 60, Routine.sleep(this) % 60, false).apply { setTitle("بتنامي الساعة كام؟") }.show()
                }, Routine.wake(this) / 60, Routine.wake(this) % 60, false).apply { setTitle("بتصحي الساعة كام؟") }.show()
            }
            .setNeutralButton("ألغي الروتين") { _, _ -> Routine.clear(this); refresh() }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun addTask() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(dp(20), dp(8), dp(20), 0) }
        val name = EditText(this).apply { hint = "المهمة (مثلًا: أخد الدوا)" }
        val daily = CheckBox(this).apply { text = "كرريها كل يوم (30 يوم جاي)" }
        box.addView(name)
        box.addView(daily)
        AlertDialog.Builder(this)
            .setTitle("مهمة جديدة")
            .setView(box)
            .setPositiveButton("التالي") { _, _ ->
                val title = name.text.toString().trim()
                if (title.isEmpty()) return@setPositiveButton
                val now = Calendar.getInstance()
                TimePickerDialog(this, { _, h, m ->
                    val c = (day.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
                    val n = if (daily.isChecked) 30 else 1
                    repeat(n) { i ->
                        val at = c.timeInMillis + i * 86400000L
                        if (at > System.currentTimeMillis()) {
                            val t = Task(kind = "alarm", title = title, at = at)
                            TaskStore.upsert(this, t)
                            Scheduler.schedule(this, t)
                        }
                    }
                    refresh()
                }, now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), false).show()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }
}
