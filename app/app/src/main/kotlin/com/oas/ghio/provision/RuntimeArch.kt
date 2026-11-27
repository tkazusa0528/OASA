package com.oas.ghio.provision

import android.os.Build
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Runtime（rootfs）支持的设备 ABI 清单与设备侧解析。
 *
 * 命名与 rootfs 构建脚本写进 BUILD_MANIFEST 的 `rootfs_arch`、CI 矩阵的 job 名、
 * Release 的 `runtimes` 键完全一致：新增架构要同时补 `rootfs/build/build-azurpilot.sh`
 * 的映射表与 `.github/workflows/rootfs.yml` 的矩阵。
 *
 * The set of device ABIs the Runtime (rootfs) supports, plus device-side
 * resolution.
 *
 * Names match `rootfs_arch` in BUILD_MANIFEST, the CI matrix job names, and
 * the `runtimes` keys in the release manifest. Adding an architecture means
 * updating the mapping table in `rootfs/build/build-azurpilot.sh` and the
 * matrix in `.github/workflows/rootfs.yml` at the same time.
 */
object RuntimeArch {
    /** ARM64 设备（rootfs 主架构）/ ARM64 devices (the rootfs's primary arch). */
    const val ARM64 = "arm64-v8a"

    /** x86_64 设备 / x86_64 devices. */
    const val X86_64 = "x86_64"

    /** proot 不做指令翻译，只支持这些架构的原生执行 / proot performs no instruction translation; only these ABIs run natively. */
    val SUPPORTED = listOf(ARM64, X86_64)

    /**
     * 设备首选的受支持 ABI（SUPPORTED_ABIS 自带偏好序）；全不支持时返回 null。
     *
     * The device's first supported ABI (SUPPORTED_ABIS is already in
     * preference order); null when none is supported.
     */
    fun deviceAbi(): String? = Build.SUPPORTED_ABIS.firstOrNull { it in SUPPORTED }

    /**
     * 读取 ELF 头的机器类型，不执行待检测的程序。
     *
     * Reads the ELF machine type without executing the inspected program.
     */
    fun elfAbi(file: java.io.File): String? = runCatching {
        file.inputStream().use { input ->
            val header = ByteArray(20)
            if (input.read(header) != header.size ||
                !header.copyOfRange(0, 4).contentEquals(byteArrayOf(127, 69, 76, 70)) ||
                header[4] != 2.toByte() || header[5] != 1.toByte()
            ) return@use null
            when ((header[18].toInt() and 255) or ((header[19].toInt() and 255) shl 8)) {
                183 -> ARM64
                62 -> X86_64
                else -> null
            }
        }
    }.getOrNull()

    /**
     * 在容器根下解析 Python 链接，防止绝对链接被误当作 Android 主机路径。
     *
     * Resolves Python links beneath the guest root rather than the Android host root.
     */
    fun guestPython(root: java.io.File): java.io.File? = runCatching {
        val base = root.toPath().toAbsolutePath().normalize()
        var path = base.resolve("opt/oas/.venv/bin/python")
        repeat(16) {
            if (!path.normalize().startsWith(base)) return@runCatching null
            if (!java.nio.file.Files.isSymbolicLink(path)) return@runCatching path.toFile()
            val target = java.nio.file.Files.readSymbolicLink(path)
            path = (if (target.isAbsolute) base.resolve(target.toString().removePrefix("/"))
                    else path.parent.resolve(target)).normalize()
        }
        null
    }.getOrNull()

    /**
     * 核对设备、执行器、Python 和容器声明；不一致时返回可展示的诊断。
     *
     * Checks device, executors, Python and manifest, returning a displayable mismatch.
     */
    fun incompatibility(context: android.content.Context, root: java.io.File): String? {
        val desired = deviceAbi()
        val nativeDir = java.io.File(context.applicationInfo.nativeLibraryDir)
        val proot = elfAbi(java.io.File(nativeDir, "libproot.so"))
        val loader = elfAbi(java.io.File(nativeDir, "libproot-loader.so"))
        val python = guestPython(root)?.let(::elfAbi)
        val declared = runCatching {
            val manifest = java.io.File(root, "opt/oas/BUILD_MANIFEST").readText()
            kotlinx.serialization.json.Json.parseToJsonElement(manifest).jsonObject["rootfs_arch"]
                ?.jsonPrimitive?.content ?: ARM64
        }.getOrNull()
        if (desired != null && listOf(proot, loader, python, declared).all { it == desired }) return null
        return context.getString(com.oas.ghio.R.string.runtime_arch_mismatch,
            desired ?: "?", proot ?: "?", loader ?: "?", python ?: "?", declared ?: "?")
    }
}
