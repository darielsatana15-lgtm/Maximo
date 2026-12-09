package com.timeline.gameturbo

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.graphics.Color
import android.widget.*
import rikka.shizuku.Shizuku
import kotlin.concurrent.thread

open class Base : Activity() {

    lateinit var logText: TextView
    lateinit var ramLabel: TextView
    var gScale = 0.7f

    fun shizukuReady(): Boolean =
        try { Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }
        catch (e: Exception) { false }

    fun run(cmd: String, okMsg: String) {
        if (!shizukuReady()) return toast("Conecta Shizuku primero")
        thread {
            val out = exec(cmd)
            runOnUiThread { log(if (out.isBlank()) "✅ $okMsg" else "$okMsg\n$out") }
        }
    }

    fun exec(cmd: String): String = try {
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
        m.isAccessible = true
        val p = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
        val out = p.inputStream.bufferedReader().readText() + p.errorStream.bufferedReader().readText()
        p.waitFor()
        out
    } catch (e: Exception) {
        "Error: ${e.cause?.message ?: e.message}"
    }

    fun memInfo(): ActivityManager.MemoryInfo {
        val mi = ActivityManager.MemoryInfo()
        (getSystemService(ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        return mi
    }

    fun memText(): String {
        val mi = memInfo()
        return "RAM libre: ${mi.availMem / 1048576} MB de ${mi.totalMem / 1048576} MB"
    }

    fun cleanRam() {
        if (!shizukuReady()) return toast("Conecta Shizuku primero")
        val before = memInfo().availMem
        log("🧹 Limpiando memoria...")
        thread {
            exec("am kill-all")
            Thread.sleep(1500)
            val freed = ((memInfo().availMem - before) / 1048576).coerceAtLeast(0)
            runOnUiThread {
                ramLabel.text = memText()
                log("✅ Memoria limpiada: $freed MB liberados")
            }
        }
    }

    fun pickBackgroundApps() {
        if (!shizukuReady()) return toast("Conecta Shizuku primero")
        thread {
            val skip = setOf(packageName, "moe.shizuku.privileged.api")
            val pm = packageManager
            val apps = exec("pm list packages -3").lines()
                .map { it.removePrefix("package:").trim() }
                .filter { it.isNotEmpty() && it !in skip }
                .map { p ->
                    val name = try { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() } catch (e: Exception) { p }
                    name to p
                }
                .sortedBy { it.first.lowercase() }
            runOnUiThread { showStopDialog(apps) }
        }
    }

    fun showStopDialog(apps: List<Pair<String, String>>) {
        if (apps.isEmpty()) return log("No encontré apps para detener.")
        val checked = BooleanArray(apps.size)
        AlertDialog.Builder(this)
            .setTitle("Elige las apps a detener")
            .setMultiChoiceItems(apps.map { it.first }.toTypedArray(), checked) { _, i, v -> checked[i] = v }
            .setPositiveButton("Detener") { _, _ -> stopApps(apps, checked, false) }
            .setNeutralButton("Detener y bloquear") { _, _ -> stopApps(apps, checked, true) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    fun stopApps(apps: List<Pair<String, String>>, checked: BooleanArray, block: Boolean) {
        val sel = apps.filterIndexed { i, _ -> checked[i] }.map { it.second }
        if (sel.isEmpty()) return toast("No elegiste ninguna app")
        val cmd = sel.joinToString(" ; ") { p ->
            "am force-stop $p" + if (block) " ; appops set $p RUN_IN_BACKGROUND ignore" else ""
        }
        run(cmd, if (block) "${sel.size} apps detenidas y bloqueadas" else "${sel.size} apps detenidas")
        ramLabel.postDelayed({ ramLabel.text = memText() }, 2000)
    }

    fun applyGlobal() {
        if (!shizukuReady()) return toast("Conecta Shizuku primero")
        thread {
            val size = Regex("Physical size: (\\d+)x(\\d+)").find(exec("wm size"))
            val dens = Regex("Physical density: (\\d+)").find(exec("wm density"))
            if (size == null || dens == null) {
                runOnUiThread { log("No pude leer la pantalla del teléfono.") }
                return@thread
            }
            val w = (size.groupValues[1].toInt() * gScale).toInt() / 2 * 2
            val h = (size.groupValues[2].toInt() * gScale).toInt() / 2 * 2
            val d = (dens.groupValues[1].toInt() * gScale).toInt()
            val out = exec("wm size ${w}x$h && wm density $d")
            runOnUiThread { log(if (out.isBlank()) "✅ Resolución cambiada a ${w}x$h" else out) }
        }
    }

    fun pct(v: Float) = when {
        v >= 0.95f -> "100% (normal)"
        v <= 0.55f -> "${(v * 100).toInt()}% (tipo cartón, borroso)"
        else -> "${(v * 100).toInt()}%"
    }

    fun title(t: String, size: Float = 18f, color: Int = Color.parseColor("#00F0FF")) =
        TextView(this).apply { text = t; textSize = size; setTextColor(color); setPadding(0, 40, 0, 12) }

    fun label(t: String) = TextView(this).apply { text = t; textSize = 15f }

    fun log(msg: String) { logText.text = msg }

    fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    fun simpleSeek(onChange: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) = onChange(p)
        override fun onStartTrackingTouch(s: SeekBar?) {}
        override fun onStopTrackingTouch(s: SeekBar?) {}
    }
}
