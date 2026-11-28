package com.limingdawn.xed.clangd

import android.app.Activity
import android.app.AlertDialog
import android.os.Build
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.atomic.AtomicBoolean

internal object NdkSetup {
    private val busy = AtomicBoolean(false)

    fun show(activity: Activity, store: NdkStore) {
        val current = store.selected()
        AlertDialog.Builder(activity)
            .setTitle("NDK toolchain / NDK 工具链")
            .setMessage(current?.let { "${it.root.path}\n${it.target}" } ?: "Select an existing NDK or download one from HomuHomu833/android-ndk-custom.")
            .setItems(arrayOf("Use existing NDK / 使用已有 NDK", "Download NDK / 下载 NDK", "Clean NDK / 清理 NDK")) { _, which ->
                when (which) {
                    0 -> existing(activity, store)
                    1 -> online(activity, store)
                    else -> clean(activity, store)
                }
            }
            .setNegativeButton("Cancel", null).show()
    }

    fun clean(activity: Activity, store: NdkStore) {
        if (busy.get()) { message(activity, "Busy", "Another NDK operation is running."); return }
        val versions = store.ownedInstallations().joinToString("\n") { it.name }.ifEmpty { "(none)" }
        AlertDialog.Builder(activity).setTitle("Clean NDK / 清理 NDK")
            .setMessage("Disconnect the language server and delete NDKs installed online by this extension:\n$versions\n\nManually supplied NDKs and unmarked older folders will NOT be deleted. Close and reopen project files afterwards.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clean / 清理") { _, _ ->
                task(activity, "Cleaning NDK…", { _ -> store.clean() }) { count ->
                    message(activity, "Cleanup complete", "Removed $count online NDK installation(s). Existing external NDK files were retained.")
                }
            }.show()
    }

    private fun targetField(activity: Activity, store: NdkStore) =
        EditText(activity).apply {
            hint = "Android target (ABI + API)"
            setSingleLine()
            setText(store.selected()?.target ?: "aarch64-linux-android24")
        }

    private fun existing(activity: Activity, store: NdkStore) {
        val path = EditText(activity).apply {
            hint = "NDK root / toolchains/llvm/prebuilt/…"
            setSingleLine()
            setText(store.selected()?.root?.path.orEmpty())
        }
        val target = targetField(activity, store)
        val fields = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 16, 32, 8)
            addView(path)
            addView(target)
        }
        AlertDialog.Builder(activity).setTitle("Existing NDK").setView(fields)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Validate & use") { _, _ ->
                val root = store.resolvePath(path.text.toString().trim())
                val triple = target.text.toString().trim()
                task(activity, "Checking clangd…", { _ -> store.select(root, triple) }) { selected ->
                    message(activity, "NDK ready", "${selected.root.path}\n${selected.target}\nClose and reopen Xed to use the selected NDK.")
                }
            }.show()
    }

    fun online(activity: Activity, store: NdkStore) {
        if (!Build.SUPPORTED_ABIS.contains("arm64-v8a")) {
            AlertDialog.Builder(activity).setTitle("NDK / 工具链")
                .setMessage("Online installation currently supports Android ARM64 hosts only.")
                .setPositiveButton("Use existing NDK / 自定义路径") { _, _ -> existing(activity, store) }
                .setNegativeButton("Cancel", null).show()
            return
        }
        task(activity, "Loading NDK versions…", { _ -> runCatching { NdkDownload.releases() } }) { result ->
            val releases = result.getOrElse {
                AlertDialog.Builder(activity).setTitle("Unable to load NDK versions")
                    .setMessage(it.message ?: "Network error")
                    .setNeutralButton("Use existing NDK / 自定义路径") { _, _ -> existing(activity, store) }
                    .setPositiveButton("Retry") { _, _ -> online(activity, store) }
                    .setNegativeButton("Cancel", null).show()
                return@task
            }
            if (releases.isEmpty()) {
                AlertDialog.Builder(activity).setTitle("No verified NDK versions")
                    .setMessage("No stable ARM64 Android archives with SHA-256 were found.")
                    .setPositiveButton("Use existing NDK / 自定义路径") { _, _ -> existing(activity, store) }
                    .setNegativeButton("Cancel", null).show()
                return@task
            }
            val installed = store.ownedInstallations().map { it.name }.toSet()
            val labels = releases.mapIndexed { index, asset ->
                val state = when {
                    "android-ndk-${asset.version}" in installed -> " • Installed"
                    index == 0 -> " • Recommended"
                    else -> ""
                }
                "${asset.version}  •  ${asset.size / 1048576} MiB$state"
            }.toTypedArray()
            var selected = 0
            AlertDialog.Builder(activity)
                .setTitle("Select NDK version / 选择 NDK 版本")
                .setSingleChoiceItems(labels, selected) { _, which -> selected = which }
                .setNeutralButton("Custom path / 自定义路径") { _, _ -> existing(activity, store) }
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Install / 安装") { _, _ -> confirmOnline(activity, store, releases[selected]) }
                .show()
        }
    }

    private fun confirmOnline(activity: Activity, store: NdkStore, asset: NdkAsset) {
        val target = targetField(activity, store)
        AlertDialog.Builder(activity).setTitle("Install ${asset.version}")
            .setMessage("HomuHomu833/android-ndk-custom\n${asset.name}\n${asset.size / 1048576} MiB. Existing NDKs will be retained.")
            .setView(target).setNegativeButton("Cancel", null)
            .setPositiveButton("Download & install") { _, _ ->
                val triple = target.text.toString().trim()
                if (!AndroidToolchain.TARGET.matches(triple)) {
                    message(activity, "Invalid target", "Enter an ABI and API level, e.g. aarch64-linux-android24")
                    return@setPositiveButton
                }
                task(activity, "Downloading…", { progress -> NdkDownload.install(asset, store, triple, progress) }) { selected ->
                    message(activity, "NDK ready", "${selected.root.path}\n${selected.target}\nClose and reopen Xed to use the new toolchain.")
                }
            }.show()
    }

    private fun message(activity: Activity, title: String, text: String) {
        if (!activity.isFinishing && !activity.isDestroyed)
            AlertDialog.Builder(activity).setTitle(title).setMessage(text).setPositiveButton("OK", null).show()
    }

    private fun <T> task(activity: Activity, title: String, action: ((String) -> Unit) -> T, complete: (T) -> Unit) {
        if (!busy.compareAndSet(false, true)) { message(activity, "Busy", "Another NDK operation is running."); return }
        val status = TextView(activity).apply { text = title; setPadding(40, 32, 40, 32) }
        val dialog = AlertDialog.Builder(activity).setTitle("NDK toolchain").setView(status).setCancelable(false).create()
        dialog.show()
        Thread {
            val result = runCatching { action { progress -> activity.runOnUiThread {
                if (!activity.isDestroyed) status.text = progress
            } } }
            busy.set(false)
            activity.runOnUiThread {
                if (!activity.isFinishing && !activity.isDestroyed) {
                    dialog.dismiss()
                    result.fold(complete) { message(activity, "NDK setup failed", it.message ?: it.javaClass.simpleName) }
                }
            }
        }.start()
    }
}
