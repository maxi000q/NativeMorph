package com.nativemorph.engine.core

import android.content.Context
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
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

    /** The phone's shared storage folder the player sees inside the machine. */
    fun sharedDir(ctx: Context): File {
        val base = File("/sdcard/NativeMorph/My Files")
        if (canWrite(base)) return base.apply { mkdirs() }
        // no storage permission yet / restricted device: fall back to app dir
        return File(ctx.getExternalFilesDir(null), "My Files").apply { mkdirs() }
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
    fun hasStorageAccess(): Boolean = canWrite(File("/sdcard/NativeMorph"))

    class BootFailed(msg: String) : Exception(msg)

    /**
     * Starts the environment. Returns once the web screen port answers.
     */
    @Synchronized
    fun start(
        ctx: Context,
        envId: String,
        log: (String) -> Unit,
        waitMs: Int = 90_000,
    ) {
        if (runningEnv() == envId) {
            if (waitForPort(webPort(envId), 8_000)) return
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
            "RESOLUTION=1280x720",
            "NM_WEB_PORT=${webPort(envId)}",
            "NM_RAM_MB=${Prefs.envRamMb(ctx, envId)}",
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

        // drain output into the log so a blocked pipe can never stall boot
        Thread {
            try {
                val text = p.inputStream.bufferedReader().readText()
                logFile.writeText(text)
            } catch (e: Exception) {
            }
        }.start()

        log("booting the $envId machine...")
        if (waitForPort(webPort(envId), waitMs)) return

        val died = try {
            p.exitValue()
            true
        } catch (e: IllegalThreadStateException) {
            false
        }
        stop(ctx, envId)
        val tail = try {
            logFile.readLines().takeLast(14).joinToString("\n")
        } catch (e: Exception) {
            ""
        }
        throw BootFailed(
            if (died)
                "the machine exited during boot" +
                    (if (tail.isNotEmpty()) ":\n$tail" else "")
            else
                "the machine did not come up in time" +
                    (if (tail.isNotEmpty()) ":\n$tail" else ""),
        )
    }

    /** Waits until the local web screen port accepts connections. */
    private fun waitForPort(port: Int, timeoutMs: Int): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            try {
                Socket().use { s ->
                    s.connect(InetSocketAddress("127.0.0.1", port), 400)
                }
                return true
            } catch (e: Exception) {
            }
            Thread.sleep(500)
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
                    containsBytes(cmdline, NM_START_SH)
                ) {
                    android.os.Process.killProcess(pid)
                }
            } catch (e: Exception) {
            }
        }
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
