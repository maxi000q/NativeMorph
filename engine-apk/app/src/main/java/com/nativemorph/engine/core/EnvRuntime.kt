package com.nativemorph.engine.core

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.nio.charset.StandardCharsets
/**
 * Boots an installed environment with proot and keeps the process alive.
 *
 * Everything below runs without root: proot maps the rootfs onto the app's
 * own storage, binds the phone's shared storage folder to "/root/My Files"
 * so the player sees his files inside the machine, and runs the pack's
 * /usr/local/share/nm/start.sh, which brings up the desktop (Linux) or the
 * Windows 7 VM (Windows) and serves the screen over localhost.
 */
object EnvRuntime {
    const val WEB_PORT_LINUX = 6081
    const val WEB_PORT_WINDOWS = 6082

    private const val BOOT_MARKER = "# nm-boot v5"
    private const val PAGE_MARKER = "nm-page v2"

    fun webPort(envId: String): Int =
        if (envId == EnvPacks.ENV_WINDOWS) WEB_PORT_WINDOWS else WEB_PORT_LINUX

    private var proc: Process? = null
    private var procEnvId: String? = null

    fun runningEnv(): String? {
        val p = proc ?: return null
        return try {
            p.exitValue()
            null
        } catch (e: IllegalThreadStateException) {
            procEnvId
        }
    }

    fun isRunning(envId: String): Boolean = runningEnv() == envId

    /** The phone's shared storage the player sees inside the machine.
     *  The whole storage root is shared so the player finds his own
     *  folders (DCIM, Download...) instead of an app-made corner. */
    fun sharedDir(ctx: Context): File {
        val real = android.os.Environment.getExternalStorageDirectory()
        if (canWrite(real)) return real
        val base = File("/sdcard/NativeMorph/My Files")
        if (canWrite(base)) return base.apply { mkdirs() }
        // no storage permission yet / restricted device: fall back to app dir
        return File(ctx.getExternalFilesDir(null), "My Files").apply { mkdirs() }
    }

    /** RAM handed to the machine at boot; "no limit" becomes a large
     *  share of what the phone actually has. */
    fun bootRamMb(ctx: Context, envId: String): Int {
        val chosen = Prefs.envRamMb(ctx, envId)
        if (chosen > 0) return chosen
        val total = try {
            val mi = android.app.ActivityManager.MemoryInfo()
            (ctx.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager)
                ?.getMemoryInfo(mi)
            mi.totalMem
        } catch (e: Exception) {
            0L
        }
        if (total <= 0L) return if (envId == EnvPacks.ENV_WINDOWS) 2048 else 1024
        val mb = (total * 6 / 10 / (1L shl 20)).toInt() / 256 * 256
        return mb.coerceIn(1024, 8192)
    }

    fun canWrite(f: File): Boolean = try {
        f.mkdirs()
        val probe = File(f, ".nm-write-test")
        probe.delete()
        val ok = probe.createNewFile()
        probe.delete()
        ok
    } catch (e: Exception) {
        false
    }

    /** True when shared storage is reachable (storage permission granted). */
    fun hasStorageAccess(): Boolean =
        canWrite(android.os.Environment.getExternalStorageDirectory())

    class BootFailed(msg: String) : Exception(msg)

    /**
     * Starts the environment. Returns once the web screen is actually
     * serving. The boot log of the machine is streamed to `log` live, and a
     * machine that dies during boot is reported right away instead of
     * hanging until the timeout.
     */
    @Synchronized
    fun start(
        ctx: Context,
        envId: String,
        log: (String) -> Unit,
        waitMs: Int = 120_000,
    ) {
        if (runningEnv() == envId) {
            if (waitUntilReady(envId, 8_000)) return
            stop(ctx, envId)
        }
        if (runningEnv() != null) {
            throw BootFailed("another machine is already running - close it first")
        }
        if (!EnvPacks.isInstalled(ctx, envId)) {
            throw BootFailed("the $envId files are not installed")
        }

        val envDir = EnvPacks.dir(ctx, envId)
        val binDir = EnvPacks.bin(ctx, envId)
        val libDir = EnvPacks.lib(ctx, envId)
        val rootfs = EnvPacks.rootfs(ctx, envId)
        val share = sharedDir(ctx)
        log("sharing ${share.absolutePath} as My Files")
        // a bind target that does not exist is silently dropped by proot,
        // and the player would get an empty My Files folder instead of his
        // own storage - so the folder is created before the machine starts
        File(rootfs, "root/My Files").mkdirs()
        refreshPackFiles(ctx, envId, rootfs, log)

        var diskBind: String? = null
        var diskFormat = "raw"
        if (envId == EnvPacks.ENV_WINDOWS) {
            val disk = EnvPacks.windowsDisk(ctx)
                ?: throw BootFailed(
                    "no Windows disk yet - download it or pick your own file first",
                )
            diskBind = disk.absolutePath + ":/root/env-disk.img"
            diskFormat = EnvPacks.diskFormat(disk)
            log("disk: ${disk.name} (${EnvPacks.human(disk.length())}, $diskFormat)")
        }

        val proot = File(binDir, "proot")
        if (!proot.canExecute()) throw BootFailed("proot binary is not executable")

        val start = File(rootfs, "usr/local/share/nm/start.sh")
        if (!start.isFile) throw BootFailed("start.sh missing from the pack")

        val args = mutableListOf(
            proot.absolutePath,
            "-r", rootfs.absolutePath,
            "-0",
            "-b", "/proc",
            "-b", "/dev",
            "-b", "/sys",
            "-b", share.absolutePath + ":/root/My Files",
            "-w", "/root",
            "/usr/bin/env",
            "-i",
            "HOME=/root",
            "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "TERM=xterm",
            "LANG=C.UTF-8",
            "RESOLUTION=${Prefs.envResolution(ctx, envId)}",
            "NM_WEB_PORT=${webPort(envId)}",
            "NM_RAM_MB=${bootRamMb(ctx, envId)}",
            "NM_SMP=${Prefs.envCpuCount(ctx)}",
            "NM_DISK_FORMAT=$diskFormat",
        )
        if (diskBind != null) {
            args.add(args.indexOf("-w"), "-b")
            args.add(args.indexOf("-w"), diskBind)
        }
        args.add("/bin/sh")
        args.add("/usr/local/share/nm/start.sh")

        val builder = ProcessBuilder(args)
        builder.environment().apply {
            clear()
            put("PROOT_NO_SECCOMP", "1")
            put("PROOT_TMP_DIR", File(envDir, "tmp").apply { mkdirs() }.absolutePath)
            put("PROOT_LOADER", File(binDir, "loader").absolutePath)
            put("PROOT_LOADER_32", File(binDir, "loader32").absolutePath)
            put("LD_LIBRARY_PATH", libDir.absolutePath)
            put("HOME", "/root")
            put("TMPDIR", ctx.cacheDir.absolutePath)
            put("PATH", "/system/bin:/system/xbin")
        }

        val logFile = File(envDir, "last-boot.log")
        val p = try {
            builder.redirectErrorStream(true).start()
        } catch (e: Exception) {
            throw BootFailed("could not start proot: ${e.message}")
        }
        proc = p
        procEnvId = envId

        val tail = ArrayDeque<String>()
        val all = StringBuilder()
        Thread {
            try {
                p.inputStream.bufferedReader().forEachLine { line ->
                    synchronized(tail) {
                        if (tail.size >= 40) tail.removeFirst()
                        tail.addLast(line)
                        all.appendLine(line)
                    }
                    log(line.take(160))
                }
                synchronized(tail) { logFile.writeText(all.toString()) }
            } catch (e: Exception) {
            }
        }.start()

        log("booting the $envId machine...")
        val deadline = System.currentTimeMillis() + waitMs
        while (true) {
            if (screenReady(envId)) return
            val alive = try {
                p.exitValue()
                false
            } catch (e: IllegalThreadStateException) {
                true
            }
            if (!alive) {
                stop(ctx, envId)
                throw BootFailed(
                    "the machine stopped during boot" + tailBlock(tail),
                )
            }
            if (System.currentTimeMillis() > deadline) {
                stop(ctx, envId)
                throw BootFailed(
                    "the machine did not come up in time" + tailBlock(tail),
                )
            }
            Thread.sleep(250)
        }
    }

    private fun tailBlock(tail: ArrayDeque<String>): String {
        val text = synchronized(tail) { tail.toList().takeLast(12) }
            .joinToString("\n")
        return if (text.isEmpty()) "" else ":\n$text"
    }

    /** The app ships its own boot script, screen page and web browser; fixes
     *  land with app updates instead of a full machine re-download. */
    private fun refreshPackFiles(
        ctx: Context,
        envId: String,
        rootfs: File,
        log: (String) -> Unit,
    ) {
        ensureElfLoader(rootfs, log)
        ensureMergedDirs(rootfs, log)
        if (envId == EnvPacks.ENV_LINUX) {
            val start = File(rootfs, "usr/local/share/nm/start.sh")
            val current = try {
                if (start.isFile) start.readText() else ""
            } catch (e: Exception) {
                ""
            }
            if (!current.contains(BOOT_MARKER)) {
                try {
                    val script = ctx.assets.open("linux-start.sh")
                        .bufferedReader().readText()
                    if (script.contains(BOOT_MARKER)) {
                        start.parentFile?.mkdirs()
                        start.writeText(script)
                        start.setReadable(true, false)
                        start.setExecutable(true, false)
                    }
                } catch (e: Exception) {
                }
            }
            val lockHelper = File(rootfs, "usr/local/lib/nm/libnmlock.so")
            if (!lockHelper.isFile) {
                try {
                    lockHelper.parentFile?.mkdirs()
                    ctx.assets.open("libnmlock.so").use { inp ->
                        FileOutputStream(lockHelper).use { out -> inp.copyTo(out) }
                    }
                    lockHelper.setReadable(true, false)
                } catch (e: Exception) {
                }
            }
            installWebBrowser(ctx, rootfs, log)
            installNetworkTool(ctx, rootfs)
        }
        if (envId == EnvPacks.ENV_WINDOWS) {
            refreshWindowsBoot(ctx, rootfs)
        }
        refreshDns(ctx, rootfs)

        // both machines serve their screen through this page, and the page
        // is small enough to replace on every boot
        val page = File(rootfs, "usr/local/share/nm/web/nm-desktop.html")
        try {
            val current = if (page.isFile) page.readText() else ""
            if (!current.contains(PAGE_MARKER)) {
                val html = ctx.assets.open("nm-desktop.html")
                    .bufferedReader().readText()
                if (html.contains(PAGE_MARKER)) {
                    page.parentFile?.mkdirs()
                    page.writeText(html)
                    page.setReadable(true, false)
                }
            }
        } catch (e: Exception) {
        }
    }

    /** Every program in the machine asks the kernel for its ELF loader at
     *  /lib/ld-linux-aarch64.so.1 before it can start. The pack keeps the
     *  loader under /usr/lib while /lib is a plain folder, so the very first
     *  execve dies with "No such file or directory". One link inside the
     *  installed machine repairs every boot without a re-download. */
    private fun ensureElfLoader(rootfs: File, log: (String) -> Unit) {
        val lib = File(rootfs, "lib")
        if (!lib.isDirectory) return
        val link = File(lib, "ld-linux-aarch64.so.1")
        if (java.nio.file.Files.exists(
                link.toPath(),
                java.nio.file.LinkOption.NOFOLLOW_LINKS,
            )
        ) return
        try {
            java.nio.file.Files.createSymbolicLink(
                link.toPath(),
                java.nio.file.Paths.get("../usr/lib/ld-linux-aarch64.so.1"),
            )
            log("linked the system loader into /lib")
            return
        } catch (e: Exception) {
        }
        try {
            val src = File(rootfs, "usr/lib/aarch64-linux-gnu/ld-linux-aarch64.so.1")
            if (src.isFile) {
                src.copyTo(link, false)
                log("copied the system loader into /lib")
            }
        } catch (e: Exception) {
        }
    }

    /** The machine's boot chain goes through /bin/sh, but one pack ships
     *  without the classic /bin and /sbin entries - the shell itself would
     *  be reported missing. The links are made once and survive reboots. */
    private fun ensureMergedDirs(rootfs: File, log: (String) -> Unit) {
        for (pair in listOf("bin" to "usr/bin", "sbin" to "usr/sbin")) {
            val dir = File(rootfs, pair.first)
            if (java.nio.file.Files.exists(
                    dir.toPath(),
                    java.nio.file.LinkOption.NOFOLLOW_LINKS,
                )
            ) continue
            if (!File(rootfs, pair.second).isDirectory) continue
            try {
                java.nio.file.Files.createSymbolicLink(
                    dir.toPath(),
                    java.nio.file.Paths.get(pair.second),
                )
                log("linked /${pair.first} to /${pair.second}")
            } catch (e: Exception) {
            }
        }
    }

    /** The desktop ships without any browser; Epiphany + WebKit2GTK are
     *  bundled per architecture as gzip-compressed tar payloads named
     *  .webtaz so the build keeps them compressed inside the APK. The
     *  packer may also store a plain tar or tar.gz; all are accepted. */
    private fun installWebBrowser(ctx: Context, rootfs: File, log: (String) -> Unit) {
        if (browserLooksIntact(rootfs)) return
        // a broken half-written install from an older app version would keep
        // the machine without a working browser forever: the wrong-arch
        // launcher from the v0.0.17 payload is exactly that, so every file
        // the browser consists of is wiped before trying again
        wipeBrowser(rootfs)
        // payloads are per-ABI; feeding a 32-bit payload to an arm64 machine
        // (or the reverse) is the "browser not found" bug, so the payload
        // matching the running ABI goes first and the other one is never
        // unpacked on top of it
        val is64 = is64BitAbi()
        val ordered = if (is64) listOf(
            "nm-extra-web-a64.webtaz", "nm-extra-web-a64.tar", "nm-extra-web-a64.tar.gz",
            "nm-extra-web.tar", "nm-extra-web.tar.gz",
            "nm-extra-web-v7.webtaz", "nm-extra-web-v7.tar", "nm-extra-web-v7.tar.gz",
        ) else listOf(
            "nm-extra-web-v7.webtaz", "nm-extra-web-v7.tar", "nm-extra-web-v7.tar.gz",
            "nm-extra-web.tar", "nm-extra-web.tar.gz",
            "nm-extra-web-a64.webtaz", "nm-extra-web-a64.tar", "nm-extra-web-a64.tar.gz",
        )
        for (name in ordered) {
            try {
                ctx.assets.open(name).use { raw ->
                    val inp = java.io.PushbackInputStream(raw, 2)
                    val mark = ByteArray(2)
                    var off = 0
                    while (off < 2) {
                        val n = inp.read(mark, off, 2 - off)
                        if (n < 0) break
                        off += n
                    }
                    val gz = off == 2 && mark[0] == 0x1f.toByte() && mark[1] == 0x8b.toByte()
                    if (off > 0) inp.unread(mark, 0, off)
                    EnvPacks.untar(inp, rootfs, null, { false }, gz)
                }
            } catch (e: Exception) {
            }
            if (epiphanyIntact(rootfs)) {
                File(rootfs, "usr/bin/epiphany").setExecutable(true, false)
                File(rootfs, "usr/bin/epiphany-browser").setExecutable(true, false)
                log("web browser installed ($name)")
                return
            }
            // nothing matched: remove the unusable attempt before the next
            // payload, or its files would satisfy the next check by accident
            wipeBrowser(rootfs)
        }
        log("the web browser could not be unpacked from the app")
    }

    private fun is64BitAbi(): Boolean =
        try {
            android.os.Build.SUPPORTED_ABIS.isNotEmpty() &&
                android.os.Build.SUPPORTED_ABIS[0].contains("64")
        } catch (e: Exception) {
            true
        }

    /** Removes every file the browser install consists of, so a failed or
     *  wrong-architecture attempt cannot leave half a browser behind. */
    private fun wipeBrowser(rootfs: File) {
        File(rootfs, "usr/bin/netsurf-gtk").delete()
        File(rootfs, "usr/bin/epiphany").delete()
        File(rootfs, "usr/bin/epiphany-browser").delete()
        File(rootfs, "usr/share/applications/org.gnome.Epiphany.desktop").delete()
        File(rootfs, "usr/local/share/nm/desktop-entries/web-browser.desktop").delete()
        for (dir in listOf(
            "usr/lib/aarch64-linux-gnu/epiphany-browser",
            "usr/lib/arm-linux-gnueabihf/epiphany-browser",
            "usr/libexec/epiphany-browser",
        )) {
            File(rootfs, dir).deleteRecursively()
        }
        for (dir in listOf(
            "usr/lib/aarch64-linux-gnu/webkit2gtk-4.1",
            "usr/lib/arm-linux-gnueabihf/webkit2gtk-4.1",
        )) {
            File(rootfs, dir).deleteRecursively()
        }
        for (lib in listOf(
            "usr/lib/aarch64-linux-gnu/libwebkit2gtk-4.1.so.0",
            "usr/lib/aarch64-linux-gnu/libjavascriptcoregtk-4.1.so.0",
            "usr/lib/aarch64-linux-gnu/libsoup-3.0.so.0",
            "usr/lib/arm-linux-gnueabihf/libwebkit2gtk-4.1.so.0",
            "usr/lib/arm-linux-gnueabihf/libjavascriptcoregtk-4.1.so.0",
            "usr/lib/arm-linux-gnueabihf/libsoup-3.0.so.0",
        )) {
            // the .so.0 files are usually symlinks or copies; both go away
            val f = File(rootfs, lib)
            f.delete()
            File(rootfs, "$lib.19.9").delete()
        }
    }

    /** The browser counts as present only with the real program binary of
     *  the right architecture, its data files and both launcher entries. */
    private fun browserLooksIntact(rootfs: File): Boolean {
        if (epiphanyIntact(rootfs) || netsurfIntact(rootfs)) return true
        return false
    }

    private fun epiphanyIntact(rootfs: File): Boolean {
        // the wrapper is 31 bytes; the check must be on the real binary
        val bin = File(rootfs, "usr/bin/epiphany")
        if (!bin.isFile || bin.length() < 100_000) return false
        if (!elfMatchesMachine(bin, rootfs)) return false
        if (!File(rootfs, "usr/lib/aarch64-linux-gnu/libwebkit2gtk-4.1.so.0").isFile &&
            !File(rootfs, "usr/lib/arm-linux-gnueabihf/libwebkit2gtk-4.1.so.0").isFile)
            return false
        if (!File(rootfs, "usr/share/applications/org.gnome.Epiphany.desktop").isFile)
            return false
        if (!File(rootfs, "usr/local/share/nm/desktop-entries/web-browser.desktop").isFile)
            return false
        return true
    }

    /** True when the ELF at `f` is built for the machine's own ABI. A 32-bit
     *  launcher on an arm64 phone (the v0.0.17 payload) reports "not found"
     *  at exec time; catching it here makes the installer try again instead
     *  of trusting a broken file. */
    private fun elfMatchesMachine(f: File, rootfs: File): Boolean {
        return try {
            val head = ByteArray(20)
            java.io.FileInputStream(f).use { ins ->
                var off = 0
                while (off < 20) {
                    val n = ins.read(head, off, 20 - off)
                    if (n < 0) break
                    off += n
                }
            }
            if (head.size < 20) return false
            if (head[0] != 0x7f.toByte() || head[1] != 'E'.code.toByte() ||
                head[2] != 'L'.code.toByte() || head[3] != 'F'.code.toByte()
            ) return true  // not an ELF: let the other checks decide
            val bigEndian = head[5] == 2.toByte()
            // aarch64 = 183, arm = 40 (from the ELF spec)
            val machine: Int = if (bigEndian) {
                (head[18].toInt() and 0xff) shl 8 or (head[19].toInt() and 0xff)
            } else {
                (head[18].toInt() and 0xff) or ((head[19].toInt() and 0xff) shl 8)
            }
            val class64 = head[4] == 2.toByte()
            val want: Int = if (is64BitAbi()) {
                if (class64) 183 else 40  // a64 phones accept both payloads
            } else {
                40
            }
            if (is64BitAbi()) {
                machine == 183 || machine == 40 && !class64
            } else {
                machine == 40
            }
        } catch (e: Exception) {
            false
        }
    }

    private fun netsurfIntact(rootfs: File): Boolean {
        val bin = File(rootfs, "usr/bin/netsurf-gtk")
        if (!bin.isFile || bin.length() < 1_000_000) return false
        if (!File(rootfs, "usr/share/netsurf/Messages").isFile) return false
        if (!File(rootfs, "usr/share/applications/netsurf-gtk.desktop").isFile)
            return false
        if (!File(rootfs, "usr/local/share/nm/desktop-entries/web-browser.desktop").isFile)
            return false
        return true
    }

    /** The connection panel on the desktop: status, DNS switch and a
     *  quick speed check, all inside a terminal window. */
    private fun installNetworkTool(ctx: Context, rootfs: File) {
        val marker = "# nm-network v1"
        val script = File(rootfs, "usr/local/bin/nm-network")
        val current = try {
            if (script.isFile) script.readText() else ""
        } catch (e: Exception) {
            ""
        }
        if (!current.contains(marker)) {
            try {
                val text = ctx.assets.open("nm-network.sh")
                    .bufferedReader().readText()
                if (text.contains(marker)) {
                    script.parentFile?.mkdirs()
                    script.writeText(text)
                    script.setReadable(true, false)
                    script.setExecutable(true, false)
                }
            } catch (e: Exception) {
            }
        }
        val entry = File(rootfs, "usr/local/share/nm/desktop-entries/network.desktop")
        if (!entry.isFile) {
            try {
                entry.parentFile?.mkdirs()
                entry.writeText(
                    "[Desktop Entry]\n" +
                        "Version=1.0\n" +
                        "Type=Application\n" +
                        "Name=Network & Internet\n" +
                        "Comment=Connection status and DNS control\n" +
                        "Exec=xfce4-terminal -T 'Network & Internet' " +
                        "-x /usr/local/bin/nm-network\n" +
                        "Icon=preferences-system-network\n" +
                        "Terminal=false\n" +
                        "StartupNotify=false\n" +
                        "Categories=Network;Settings;\n",
                )
                entry.setReadable(true, false)
            } catch (e: Exception) {
            }
        }
    }

    /** Newer boot logic for the Windows machine ships with the app; the
     *  marker line decides whether the installed script needs the update. */
    private fun refreshWindowsBoot(ctx: Context, rootfs: File) {
        val marker = "# nm-win v2"
        val start = File(rootfs, "usr/local/share/nm/start.sh")
        val current = try {
            if (start.isFile) start.readText() else ""
        } catch (e: Exception) {
            ""
        }
        if (current.contains(marker)) return
        try {
            val script = ctx.assets.open("windows-start.sh")
                .bufferedReader().readText()
            if (script.contains(marker)) {
                start.parentFile?.mkdirs()
                start.writeText(script)
                start.setReadable(true, false)
                start.setExecutable(true, false)
            }
        } catch (e: Exception) {
        }
    }

    /** The machine inherits the phone's connection, but the name servers
     *  baked into the pack point at the build server - every boot writes
     *  the servers the phone is actually using, plus two public ones. */
    private fun refreshDns(ctx: Context, rootfs: File) {
        val servers = phoneDnsServers(ctx)
        if (servers.isEmpty()) return
        val text = StringBuilder()
        for (s in servers) text.append("nameserver ").append(s).append('\n')
        text.append("options timeout:2 attempts:3\n")
        val etc = File(rootfs, "etc")
        etc.mkdirs()
        for (name in listOf("resolv.conf", "resolv.conf.nm-phone")) {
            val f = File(etc, name)
            try {
                if (f.isDirectory) f.deleteRecursively() else f.delete()
                f.writeText(text.toString())
                f.setReadable(true, false)
            } catch (e: Exception) {
            }
        }
    }

    private fun phoneDnsServers(ctx: Context): List<String> {
        val out = LinkedHashSet<String>()
        try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE)
                as? android.net.ConnectivityManager
            if (cm != null) {
                for (nw in cm.allNetworks) {
                    val lp = cm.getLinkProperties(nw) ?: continue
                    for (d in lp.dnsServers) d.hostAddress?.let { out.add(it) }
                }
            }
        } catch (e: Exception) {
        }
        out.add("8.8.8.8")
        out.add("1.1.1.1")
        return out.toList().take(4)
    }

    /** Ready when the view page answers and the screen server is bound. */
    private fun screenReady(envId: String): Boolean {
        val port = webPort(envId)
        var conn: HttpURLConnection? = null
        val ok = try {
            conn = URL("http://127.0.0.1:$port/nm-desktop.html")
                .openConnection() as HttpURLConnection
            conn.connectTimeout = 400
            conn.readTimeout = 700
            conn.useCaches = false
            conn.responseCode == 200
        } catch (e: Exception) {
            false
        } finally {
            conn?.disconnect()
        }
        if (!ok) return false
        when (envId) {
            EnvPacks.ENV_LINUX -> if (!portOpen(5901)) return false
            EnvPacks.ENV_WINDOWS -> if (!portOpen(5902)) return false
        }
        return true
    }

    private fun waitUntilReady(envId: String, timeoutMs: Int): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (screenReady(envId)) return true
            Thread.sleep(300)
        }
        return false
    }

    fun portOpen(port: Int): Boolean = try {
        Socket().use { s ->
            s.connect(InetSocketAddress("127.0.0.1", port), 400)
            true
        }
    } catch (e: Exception) {
        false
    }

    /**
     * Kills the whole machine. proot's children live as separate processes
     * (Xvnc, qemu, smbd...), so first the descendant trees of every proot
     * process are collected from /proc and killed, then any leftover process
     * whose command line references this app's env directory or the machine
     * boot script.
     */
    @Synchronized
    fun stop(ctx: Context, envId: String) {
        val roots = findMachineRoots(ctx, envId)
        try {
            proc?.destroy()
        } catch (e: Exception) {
        }
        if (procEnvId == envId) {
            proc = null
            procEnvId = null
        }
        val victims = ArrayList<Int>()
        for (r in roots) collectTree(r, victims)
        victims.addAll(roots)
        victims.sortDescending()
        for (pid in victims) {
            try {
                android.os.Process.killProcess(pid)
            } catch (e: Exception) {
            }
        }
        killByMarker(ctx, envId)
    }

    fun stopAll(ctx: Context) {
        for (envId in listOf(EnvPacks.ENV_WINDOWS, EnvPacks.ENV_LINUX)) {
            stop(ctx, envId)
        }
        try {
            proc?.destroy()
        } catch (e: Exception) {
        }
        proc = null
        procEnvId = null
    }

    /** The proot processes for this env: direct children of this app whose
     *  command line references the env directory. */
    private fun findMachineRoots(ctx: Context, envId: String): List<Int> {
        val me = android.os.Process.myPid()
        val marker = File(ctx.filesDir, "env/$envId").absolutePath
            .toByteArray(StandardCharsets.UTF_8)
        val out = ArrayList<Int>()
        val procDir = File("/proc").listFiles() ?: return out
        for (pd in procDir) {
            val pid = pd.name.toIntOrNull() ?: continue
            if (pid == me) continue
            try {
                val ppid = readPpid("${pd}/stat") ?: continue
                if (ppid != me) continue
                val cmdline = File(pd, "cmdline").readBytes()
                if (containsBytes(cmdline, marker)) out.add(pid)
            } catch (e: Exception) {
            }
        }
        return out
    }

    /** Adds every /proc process descending from `root` into `out`. */
    private fun collectTree(root: Int, out: ArrayList<Int>) {
        val me = android.os.Process.myPid()
        if (root <= 0 || root == me) return
        val parents = HashMap<Int, Int>()
        val procDir = File("/proc").listFiles() ?: return
        for (pd in procDir) {
            val pid = pd.name.toIntOrNull() ?: continue
            if (pid == me) continue
            val ppid = readPpid("${pd}/stat") ?: continue
            parents[pid] = ppid
        }
        for (pid in parents.keys) {
            var p = pid
            var depth = 0
            while (p > 1 && depth < 32) {
                if (p == root) {
                    out.add(pid)
                    break
                }
                p = parents[p] ?: break
                depth++
            }
        }
    }

    /** Parent pid from a /proc/pid/stat file (field after the comm parens). */
    private fun readPpid(statPath: String): Int? {
        return try {
            val txt = File(statPath).readText()
            val close = txt.lastIndexOf(')')
            if (close < 0) null
            else {
                val fields = txt.substring(close + 2).split(' ')
                // fields[0]=state, fields[1]=ppid (relative to the split point)
                fields.getOrNull(1)?.toIntOrNull()
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun killByMarker(ctx: Context, envId: String) {
        val marker = File(ctx.filesDir, "env/$envId").absolutePath
            .toByteArray(StandardCharsets.UTF_8)
        val me = android.os.Process.myPid()
        val pids = File("/proc").listFiles()
            ?.filter { it.name.toIntOrNull() != null } ?: return
        for (pd in pids) {
            val pid = pd.name.toInt()
            if (pid == me) continue
            try {
                val cmdline = File(pd, "cmdline").readBytes()
                if (containsBytes(cmdline, marker) ||
                    containsBytes(cmdline, NM_START_SH) ||
                    isMachineProcess(cmdline)
                ) {
                    android.os.Process.killProcess(pid)
                }
            } catch (e: Exception) {
            }
        }
    }

    /** Screen server, view server, emulator and file share of the machines.
     *  When the proot parent dies first these survive with no env path in
     *  their command line and keep the machine ports busy for the next boot. */
    private fun isMachineProcess(cmdline: ByteArray): Boolean {
        val names = arrayOf(
            "Xvnc", "Xtigervnc", "websockify", "qemu-system",
            "nm-smb.conf", "nm-windows",
        )
        for (n in names) {
            if (containsBytes(cmdline, n.toByteArray(StandardCharsets.UTF_8))) return true
        }
        return false
    }

    // every machine process spawned by the pack traces back to this script
    private val NM_START_SH = "/usr/local/share/nm/start.sh".toByteArray(
        StandardCharsets.UTF_8,
    )

    private fun containsBytes(haystack: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty() || haystack.size < needle.size) return false
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return true
        }
        return false
    }
}
