package com.timeline.gameturbo

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.widget.*
import rikka.shizuku.Shizuku
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private lateinit var statusText: TextView
    private lateinit var logText: TextView
    private lateinit var appButton: Button
    private lateinit var wifiSwitch: Switch

    private var selectedPkg: String? = null
    private var fps = 60
    private var scale = 0.5f
    private var mode = 2

    private val permListener = Shizuku.OnRequestPermissionResultListener { _, _ ->
        runOnUiThread { refreshStatus() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Shizuku.addRequestPermissionResultListener(permListener)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 64)
        }

        root.addView(title("GAME TURBO", 26f, Color.parseColor("#FF003C")))
        statusText = label("")
        root.addView(statusText)
        root.addView(Button(this).apply {
            text = "Conectar con Shizuku"
            setOnClickListener { requestShizuku() }
        })

        root.addView(title("Depuración inalámbrica"))
        wifiSwitch = Switch(this).apply {
            text = "Activar depuración inalámbrica"
            setOnClickListener {
                run("settings put global adb_wifi_enabled ${if (isChecked) 1 else 0}",
                    if (isChecked) "Depuración inalámbrica activada" else "Depuración inalámbrica desactivada")
            }
        }
        root.addView(wifiSwitch)

        root.addView(title("Juego"))
        appButton = Button(this).apply {
            text = "Elegir aplicación"
            setOnClickListener { pickApp() }
        }
        root.addView(appButton)

        root.addView(title("Modo"))
        val modes = listOf("Estándar" to 1, "Rendimiento" to 2, "Ahorro de batería" to 3)
        root.addView(RadioGroup(this).apply {
            modes.forEach { (name, id) ->
                addView(RadioButton(this@MainActivity).apply { text = name; this.id = id })
            }
            check(mode)
            setOnCheckedChangeListener { _, id -> mode = id }
        })

        root.addView(title("Límite de FPS"))
        val fpsLabel = label("$fps FPS")
        root.addView(fpsLabel)
        root.addView(SeekBar(this).apply {
            max = 110
            progress = fps - 30
            setOnSeekBarChangeListener(simpleSeek { p ->
                fps = 30 + p
                fpsLabel.text = "$fps FPS"
            })
        })

        root.addView(title("Calidad gráfica (resolución)"))
        val scaleLabel = label(scaleText())
        root.addView(scaleLabel)
        root.addView(SeekBar(this).apply {
            max = 7
            progress = ((scale - 0.3f) * 10).toInt()
            setOnSeekBarChangeListener(simpleSeek { p ->
                scale = 0.3f + p / 10f
                scaleLabel.text = scaleText()
            })
        })

        root.addView(Button(this).apply {
            text = "Aplicar y reiniciar juego"
            setOnClickListener { applySettings() }
        })
        root.addView(Button(this).apply {
            text = "Restablecer juego a normal"
            setOnClickListener {
                val pkg = selectedPkg ?: return@setOnClickListener toast("Primero elige un juego")
                run("cmd game reset $pkg", "Ajustes del juego restablecidos")
            }
        })

        root.addView(title("Registro"))
        logText = label("Listo.").apply { setTextIsSelectable(true) }
        root.addView(logText)

        setContentView(ScrollView(this).apply { addView(root) })
        refreshStatus()
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permListener)
        super.onDestroy()
    }

    private fun shizukuReady(): Boolean =
        try { Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }
        catch (e: Exception) { false }

    private fun refreshStatus() {
        val running = try { Shizuku.pingBinder() } catch (e: Exception) { false }
        statusText.text = when {
            !running -> "⚠ Shizuku no está activo. Ábrelo e inícialo primero."
            !shizukuReady() -> "⚠ Falta dar permiso de Shizuku."
            else -> "✅ Shizuku conectado (Android ${Build.VERSION.RELEASE})"
        }
        if (shizukuReady()) {
            thread {
                val v = exec("settings get global adb_wifi_enabled").trim()
                runOnUiThread { wifiSwitch.isChecked = v == "1" }
            }
        }
    }

    private fun requestShizuku() {
        try {
            if (!Shizuku.pingBinder()) return toast("Abre Shizuku e inícialo primero")
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) refreshStatus()
            else Shizuku.requestPermission(100)
        } catch (e: Exception) {
            toast("Shizuku no disponible: ${e.message}")
        }
    }

    private fun pickApp() {
        val pm = packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launcher, 0)
            .map {
                val info = it.activityInfo.applicationInfo
                val isGame = info.category == ApplicationInfo.CATEGORY_GAME
                Triple(it.loadLabel(pm).toString(), it.activityInfo.packageName, isGame)
            }
            .distinctBy { it.second }
            .sortedWith(compareBy({ !it.third }, { it.first.lowercase() }))

        val names = apps.map { (if (it.third) "🎮 " else "") + it.first }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Elige la aplicación")
            .setItems(names) { _, i ->
                selectedPkg = apps[i].second
                appButton.text = names[i]
                if (!apps[i].third) log("Aviso: Android solo aplica estos ajustes a apps marcadas como juego (🎮).")
            }
            .show()
    }

    private fun applySettings() {
        val pkg = selectedPkg ?: return toast("Primero elige un juego")
        val s = String.format(Locale.US, "%.1f", scale)
        run("cmd game set --mode $mode --downscale $s --fps $fps $pkg && am force-stop $pkg",
            "Aplicado a $pkg: modo $mode, resolución x$s, $fps FPS. Abre el juego de nuevo.")
    }

    private fun run(cmd: String, okMsg: String) {
        if (!shizukuReady()) return toast("Conecta Shizuku primero")
        thread {
            val out = exec(cmd)
            runOnUiThread { log(if (out.isBlank()) "✅ $okMsg" else "$okMsg\n$out") }
        }
    }

    private fun exec(cmd: String): String = try {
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

    private fun scaleText() = when {
        scale >= 0.95f -> "100% (normal)"
        scale <= 0.35f -> "${(scale * 100).toInt()}% (tipo cartón, muy borroso)"
        else -> "${(scale * 100).toInt()}%"
    }

    private fun title(t: String, size: Float = 18f, color: Int = Color.parseColor("#00F0FF")) =
        TextView(this).apply { text = t; textSize = size; setTextColor(color); setPadding(0, 40, 0, 12) }

    private fun label(t: String) = TextView(this).apply { text = t; textSize = 15f }

    private fun log(msg: String) { logText.text = msg }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun simpleSeek(onChange: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) = onChange(p)
        override fun onStartTrackingTouch(s: SeekBar?) {}
        override fun onStopTrackingTouch(s: SeekBar?) {}
    }
}
