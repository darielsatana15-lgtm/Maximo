package com.timeline.gameturbo

import android.app.Activity
import android.app.ActivityManager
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

    private val hasWifiDebug = Build.VERSION.SDK_INT >= 30
    private val hasGameMode = Build.VERSION.SDK_INT >= 33

    private lateinit var statusText: TextView
    private lateinit var logText: TextView
    private lateinit var ramLabel: TextView
    private lateinit var turboSwitch: Switch
    private var appButton: Button? = null
    private var wifiSwitch: Switch? = null

    private var selectedPkg: String? = null
    private var fps = 60
    private var scale = 0.5f
    private var gScale = 0.7f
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

        root.addView(title("Rendimiento"))
        ramLabel = label(memText())
        root.addView(ramLabel)
        root.addView(Button(this).apply {
            text = "🧹 Limpiar memoria"
            setOnClickListener { cleanRam() }
        })
        turboSwitch = Switch(this).apply {
            text = "⚡ Modo Turbo (quitar animaciones)"
            setOnClickListener {
                val v = if (isChecked) "0" else "1"
                run("settings put global window_animation_scale $v ; settings put global transition_animation_scale $v ; settings put global animator_duration_scale $v",
                    if (isChecked) "Modo Turbo activado" else "Modo Turbo desactivado")
            }
        }
        root.addView(turboSwitch)
        root.addView(Button(this).apply {
            text = "🛑 Quitar procesos innecesarios"
            setOnClickListener { pickBackgroundApps() }
        })
        root.addView(Button(this).apply {
            text = "Desbloquear todas las apps"
            setOnClickListener {
                run("for p in $(pm list packages -3 | cut -d: -f2); do appops set \$p RUN_IN_BACKGROUND allow; done",
                    "Todas las apps desbloqueadas")
            }
        })

        root.addView(title("Depuración inalámbrica"))
        if (hasWifiDebug) {
            wifiSwitch = Switch(this).apply {
                text = "Activar depuración inalámbrica"
                setOnClickListener {
                    run("settings put global adb_wifi_enabled ${if (isChecked) 1 else 0}",
                        if (isChecked) "Depuración inalámbrica activada" else "Depuración inalámbrica desactivada")
                }
            }
            root.addView(wifiSwitch)
        } else {
            root.addView(label("No disponible: necesita Android 11 o más nuevo."))
        }

        root.addView(title("Resolución de toda la pantalla"))
        val gLabel = label(pct(gScale))
        root.addView(gLabel)
        root.addView(SeekBar(this).apply {
            max = 5
            progress = ((gScale - 0.5f) * 10).toInt()
            setOnSeekBarChangeListener(simpleSeek { p ->
                gScale = 0.5f + p / 10f
                gLabel.text = pct(gScale)
            })
        })
        root.addView(Button(this).apply {
            text = "Aplicar resolución"
            setOnClickListener { applyGlobal() }
        })
        root.addView(Button(this).apply {
            text = "Restablecer resolución normal"
            setOnClickListener { run("wm size reset && wm density reset", "Resolución normal restaurada") }
        })

        root.addView(title("Ajustes por juego (FPS y gráficos)"))
        if (hasGameMode) {
            appButton = Button(this).apply {
                text = "Elegir aplicación"
                setOnClickListener { pickApp() }
            }
            root.addView(appButton)

            val modes = listOf("Estándar" to 1, "Rendimiento" to 2, "Ahorro de batería" to 3)
            root.addView(RadioGroup(this).apply {
                modes.forEach { (name, id) ->
                    addView(RadioButton(this@MainActivity).apply { text = name; this.id = id })
                }
                check(mode)
                setOnCheckedChangeListener { _, id -> mode = id }
            })

            val fpsLabel = label("Límite: $fps FPS")
            root.addView(fpsLabel)
            root.addView(SeekBar(this).apply {
                max = 110
                progress = fps - 30
                setOnSeekBarChangeListener(simpleSeek { p ->
                    fps = 30 + p
                    fpsLabel.text = "Límite: $fps FPS"
                })
            })

            val scaleLabel = label("Calidad del juego: " + pct(scale))
            root.addView(scaleLabel)
            root.addView(SeekBar(this).apply {
                max = 7
                progress = ((scale - 0.3f) * 10).toInt()
                setOnSeekBarChangeListener(simpleSeek { p ->
                    scale = 0.3f + p / 10f
                    scaleLabel.text = "Calidad del juego: " + pct(scale)
                })
            })

            root.addView(Button(this).apply {
                text = "Aplicar y reiniciar juego"
                setOnClickListener { applyGame() }
            })
            root.addView(Button(this).apply {
                text = "Restablecer juego a normal"
                setOnClickListener {
                    val pkg = selectedPkg ?: return@setOnClickListener toast("Primero elige un juego")
                    run("cmd game reset $pkg", "Ajustes del juego restablecidos")
                }
            })
        } else {
            root.addView(label("No disponible: necesita Android 13 o más nuevo. Usa la resolución de toda la pantalla."))
        }

        root.addView(title("Registro"))
        logText = label("Listo. Android ${Build.VERSION.RELEASE}").apply { setTextIsSelectable(true) }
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
            else -> "✅ Shizuku conectado"
        }
        if (shizukuReady()) {
            thread {
                val anim = exec("settings get global animator_duration_scale").trim()
                val wifi = if (wifiSwitch != null) exec("settings get global adb_wifi_enabled").trim() else ""
                runOnUiThread {
                    turboSwitch.isChecked = anim == "0" || anim == "0.0"
                    wifiSwitch?.isChecked = wifi == "1"
                }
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

    private fun memInfo(): ActivityManager.MemoryInfo {
        val mi = ActivityManager.MemoryInfo()
        (getSystemService(ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        return mi
    }

    private fun memText(): String {
        val mi = memInfo()
        return "RAM libre: ${mi.availMem / 1048576} MB de ${mi.totalMem / 1048576} MB"
    }

    private fun cleanRam() {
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

    private fun pickBackgroundApps() {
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

    private fun showStopDialog(apps: List<Pair<String, String>>) {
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

    private fun stopApps(apps: List<Pair<String, String>>, checked: BooleanArray, block: Boolean) {
        val sel = apps.filterIndexed { i, _ -> checked[i] }.map { it.second }
        if (sel.isEmpty()) return toast("No elegiste ninguna app")
        val cmd = sel.joinToString(" ; ") { p ->
            "am force-stop $p" + if (block) " ; appops set $p RUN_IN_BACKGROUND ignore" else ""
        }
        run(cmd, if (block) "${sel.size} apps detenidas y bloqueadas en segundo plano" else "${sel.size} apps detenidas")
        ramLabel.postDelayed({ ramLabel.text = memText() }, 2000)
    }

    private fun applyGlobal() {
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

    private fun pickApp() {
        val pm = packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launcher, 0)
            .map {
                val info = it.activityInfo.applicationInfo
                val isGame = Build.VERSION.SDK_INT >= 26 && info.category == ApplicationInfo.CATEGORY_GAME
                Triple(it.loadLabel(pm).toString(), it.activityInfo.packageName, isGame)
            }
            .distinctBy { it.second }
            .sortedWith(compareBy({ !it.third }, { it.first.lowercase() }))

        val names = apps.map { (if (it.third) "🎮 " else "") + it.first }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Elige la aplicación")
            .setItems(names) { _, i ->
                selectedPkg = apps[i].second
                appButton?.text = names[i]
                if (!apps[i].third) log("Aviso: Android solo aplica estos ajustes a apps marcadas como juego (🎮).")
            }
            .show()
    }

    private fun applyGame() {
        val pkg = selectedPkg ?: return toast("Primero elige un juego")
        val s = String.format(Locale.US, "%.1f", scale)
        run("cmd game set --mode $mode --downscale $s --fps $fps $pkg && am force-stop $pkg",
            "Aplicado: modo $mode, calidad x$s, $fps FPS. Abre el juego de nuevo.")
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
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::cl
