package com.roohu.pcbox

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.io.InputStream
import java.net.URL
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

class MainActivity : Activity() {

    private lateinit var out: TextView
    private lateinit var scroll: ScrollView
    private val buttons = mutableListOf<Button>()

    // Ubuntu 22.04 for ARM64 (glibc system, needed by Box64 and Wine)
    private val rootfsUrl =
        "https://cdimage.ubuntu.com/ubuntu-base/releases/22.04/release/ubuntu-base-22.04.5-base-arm64.tar.gz"

    private val root get() = File(filesDir, "rootfs")
    private val marker get() = File(root, ".pcbox_installed_v2")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 48, 32, 32)
        }
        out = TextView(this).apply { textSize = 13f; setTextIsSelectable(true) }

        fun addButton(label: String, action: () -> Unit) {
            val b = Button(this).apply {
                text = label
                setOnClickListener {
                    setButtons(false)
                    Thread {
                        try { action() } catch (e: Exception) { log("ERROR: ${e.message}") }
                        log("--- done ---")
                        runOnUiThread { setButtons(true) }
                    }.start()
                }
            }
            buttons.add(b)
            layout.addView(b)
        }

        addButton("1. Install Linux + Box64 + Wine") { install() }
        addButton("2. Test Linux") { testLinux() }
        addButton("3. Test Box64 (run x86_64 program)") { testBox64() }
        addButton("4. Test Wine (version)") { testWineVersion() }
        addButton("5. Test Wine (run Windows cmd)") { testWineCmd() }
        addButton("Delete Linux (reinstall)") { deleteLinux() }

        val copy = Button(this).apply {
            text = "Copy log"
            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("log", out.text))
            }
        }
        layout.addView(copy)
        layout.addView(out)

        scroll = ScrollView(this).apply { addView(layout) }
        setContentView(scroll)
    }

    private fun setButtons(on: Boolean) = buttons.forEach { it.isEnabled = on }

    private fun log(s: String) = runOnUiThread {
        out.append(s + "\n")
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    // ---------- install ----------

    private fun untar(input: InputStream, dest: File) {
        dest.mkdirs()
        val p = ProcessBuilder("/system/bin/tar", "-xf", "-", "-C", dest.absolutePath)
            .redirectErrorStream(true).start()
        val feeder = Thread {
            try {
                GZIPInputStream(input, 65536).use { gz ->
                    p.outputStream.use { o -> gz.copyTo(o, 65536) }
                }
            } catch (_: Exception) {}
        }
        feeder.start()
        val txt = p.inputStream.bufferedReader().readText()
        p.waitFor()
        feeder.join()
        if (txt.isNotBlank()) log("tar: " + txt.take(300))
    }

    private fun copyAsset(name: String, dest: File) {
        dest.parentFile?.mkdirs()
        assets.open(name).use { i -> dest.outputStream().use { o -> i.copyTo(o, 65536) } }
    }

    private fun install() {
        if (marker.exists()) { log("Already installed."); return }
        val proot = File(applicationInfo.nativeLibraryDir, "libproot.so")
        log("proot found: ${proot.exists()}")

        if (!File(root, "usr/bin/bash").exists()) {
            log("Downloading Ubuntu Linux (about 30 MB)...")
            untar(URL(rootfsUrl).openStream(), root)
            if (!File(root, "usr/bin/bash").exists()) { log("Unpack failed."); return }
            log("Linux unpacked.")
        }

        log("Installing Box64...")
        val box = File(root, "usr/local/bin/box64")
        copyAsset("box64", box)
        box.setExecutable(true, false)

        log("Installing x86_64 libraries...")
        untar(assets.open("x64libs.tar.gz"), root)

        log("Installing Wine (big, please wait)...")
        untar(assets.open("wine.tar.gz"), File(root, "opt"))

        File(root, "tmp").mkdirs()
        marker.writeText("ok")
        log("Install finished. Now press the test buttons 2, 3, 4, 5.")
    }

    private fun deleteLinux() {
        log("Deleting...")
        val p = ProcessBuilder("/system/bin/rm", "-rf", root.absolutePath)
            .redirectErrorStream(true).start()
        p.waitFor()
        log("Deleted. Press button 1 to install again.")
    }

    // ---------- run inside Linux ----------

    private fun guest(cmd: String, timeoutSec: Long = 300): Int {
        if (!marker.exists()) { log("Press button 1 first."); return -1 }
        val libDir = applicationInfo.nativeLibraryDir
        val tmp = File(filesDir, "tmp").apply { mkdirs() }
        val args = listOf(
            File(libDir, "libproot.so").absolutePath,
            "--link2symlink", "-0", "--kill-on-exit",
            "-r", root.absolutePath,
            "-b", "/dev", "-b", "/proc", "-b", "/sys",
            "-w", "/root",
            "/usr/bin/env", "-i",
            "HOME=/root", "TERM=xterm", "LANG=C",
            "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "BOX64_LOG=0",
            "BOX64_LD_LIBRARY_PATH=/opt/wine/lib/x86_64-linux-gnu:/opt/wine/lib",
            "BOX64_PATH=/opt/wine/bin",
            "WINEPREFIX=/root/.wine", "WINEARCH=win64", "WINEDEBUG=-all",
            "/bin/bash", "-c", cmd
        )
        val pb = ProcessBuilder(args).redirectErrorStream(true)
        pb.environment().apply {
            put("PROOT_LOADER", File(libDir, "libloader.so").absolutePath)
            put("PROOT_TMP_DIR", tmp.absolutePath)
            put("PROOT_NO_SECCOMP", "1")
        }
        val p = pb.start()
        val reader = Thread {
            try { p.inputStream.bufferedReader().forEachLine { log(it) } } catch (_: Exception) {}
        }
        reader.start()
        if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) {
            log("TIMEOUT after $timeoutSec seconds. Stopping.")
            p.destroyForcibly()
            return -2
        }
        reader.join(2000)
        log("Exit code: ${p.exitValue()}")
        return p.exitValue()
    }

    private val wineFind = "W=/opt/wine/bin/wine64; [ -x \$W ] || W=/opt/wine/bin/wine; "

    private fun testLinux() {
        guest("uname -a; head -n 3 /etc/os-release")
    }

    private fun testBox64() {
        guest(
            "box64 --version; echo; echo 'Running an x86_64 (PC) program:'; " +
            "box64 /usr/local/share/x64test/uname -a"
        )
        log("If you see x86_64 above, Box64 works.")
    }

    private fun testWineVersion() {
        guest(wineFind + "box64 \$W --version", 300)
    }

    private fun testWineCmd() {
        log("First run makes the Windows folder. It can take 2 to 10 minutes. Please wait.")
        guest(wineFind + "box64 \$W cmd /c echo Hello from Windows", 900)
    }
}
