package com.limingdawn.xed.clsp

import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rk.components.SettingsItem
import com.rk.components.compose.preferences.base.PreferenceGroup
import com.rk.extension.ExtensionContext
import com.rk.utils.composableDialog

/** One installer per extension instance, shared by SettingsContent and the LSP manager.
 * Worker callbacks never retain an Activity or write Compose state off the main thread.
 */
internal class NdkSetup(private val context: ExtensionContext, private val store: NdkStore) {
    private val main = Handler(Looper.getMainLooper())
    private var current by mutableStateOf(store.selected())
    private var owned by mutableStateOf(store.ownedInstallations().map { it.name })
    private var releases by mutableStateOf(emptyList<NdkAsset>())
    private var progress by mutableStateOf<String?>(null)
    private var status by mutableStateOf<String?>(null)
    private var canCancel by mutableStateOf(false)
    private var cancelling by mutableStateOf(false)
    @Volatile private var worker: Thread? = null
    @Volatile private var disposed = false

    private fun str(id: Int, vararg args: Any): String = context.resources.getString(id, *args)

    private fun launchMode(selected: AndroidToolchain): String = str(when {
        selected.viaSandbox -> R.string.ndk_mode_sandbox
        selected.viaLinker -> R.string.ndk_mode_linker
        else -> R.string.ndk_mode_native
    })

    fun show(activity: Activity, cleanupOnly: Boolean = false) {
        if (disposed || activity.isFinishing || activity.isDestroyed) return
        composableDialog(activity = activity) { dialog ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 16.dp)) {
                Content(cleanupOnly = cleanupOnly)
                TextButton(onClick = { dialog?.dismiss() }, modifier = Modifier.align(Alignment.End)) {
                    Text(str(R.string.ndk_close))
                }
            }
        }
    }

    @Composable
    fun Content(cleanupOnly: Boolean = false) {
        val running = progress != null
        var path by remember { mutableStateOf(current?.root?.path.orEmpty()) }
        var target by remember { mutableStateOf(current?.target ?: "aarch64-linux-android24") }
        var chosenVersion by remember { mutableStateOf<String?>(null) }
        var confirmCleanup by remember { mutableStateOf(false) }
        var logText by remember { mutableStateOf<String?>(null) }

        PreferenceGroup(heading = str(R.string.ndk_toolchain), showDividers = false) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val selected = current
                Text(if (selected == null) str(R.string.ndk_not_configured) else
                    str(R.string.ndk_selected, selected.root.path, selected.target, launchMode(selected)))
                progress?.let {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(it)
                    if (canCancel) {
                        TextButton(enabled = !cancelling, onClick = { cancel() }) {
                            Text(str(R.string.ndk_cancel))
                        }
                    }
                }
                status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }

        if (!cleanupOnly) {
            PreferenceGroup(heading = str(R.string.ndk_target), showDividers = false) {
                OutlinedTextField(
                    value = target, onValueChange = { target = it }, enabled = !running,
                    singleLine = true, label = { Text(str(R.string.ndk_target_label)) },
                    modifier = Modifier.fillMaxWidth().padding(16.dp)
                )
            }
            PreferenceGroup(heading = str(R.string.ndk_existing), showDividers = false) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = path, onValueChange = { path = it }, enabled = !running,
                        singleLine = true, label = { Text(str(R.string.ndk_path)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(enabled = !running && path.isNotBlank(), onClick = {
                        val triple = target.trim()
                        val root = path.trim()
                        if (validateTarget(triple)) task(R.string.ndk_checking, action = { _ ->
                            store.select(store.resolvePath(root), triple)
                        }) { ready(it) }
                    }) { Text(str(R.string.ndk_validate)) }
                }
            }
            PreferenceGroup(heading = str(R.string.ndk_online), showDividers = false) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!Build.SUPPORTED_ABIS.contains("arm64-v8a")) {
                        Text(str(R.string.ndk_arm64_only))
                    } else {
                        Button(enabled = !running, onClick = {
                            task(R.string.ndk_loading, cancellable = true, action = { _ -> NdkDownload.releases() }) {
                                releases = it
                                chosenVersion = it.firstOrNull()?.version
                                status = if (it.isEmpty()) str(R.string.ndk_no_versions) else null
                            }
                        }) { Text(str(R.string.ndk_load_versions)) }
                        val selectedAsset = releases.firstOrNull { it.version == chosenVersion } ?: releases.firstOrNull()
                        releases.forEachIndexed { index, asset ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(
                                    selected = selectedAsset == asset,
                                    enabled = !running,
                                    onClick = { chosenVersion = asset.version }
                                )
                                val label = when {
                                    "android-ndk-${asset.version}" in owned ->
                                        str(R.string.ndk_version_installed, asset.version, asset.size / 1048576)
                                    index == 0 -> str(R.string.ndk_version_recommended, asset.version, asset.size / 1048576)
                                    else -> str(R.string.ndk_version, asset.version, asset.size / 1048576)
                                }
                                Text(label)
                            }
                        }
                        if (selectedAsset != null) {
                            Text(str(R.string.ndk_download_source))
                            Button(enabled = !running, onClick = {
                                val triple = target.trim()
                                if (validateTarget(triple)) task(R.string.ndk_downloading, cancellable = true, action = { report ->
                                    NdkDownload.install(selectedAsset, store, triple, report)
                                }) { ready(it) }
                            }) { Text(str(R.string.ndk_install)) }
                        }
                    }
                }
            }
        }

        PreferenceGroup(heading = str(R.string.ndk_maintenance)) {
            SettingsItem(label = str(R.string.ndk_clean), showSwitch = false, isEnabled = !running,
                onClick = { confirmCleanup = true })
            SettingsItem(label = str(R.string.ndk_log), showSwitch = false, isEnabled = !running,
                onClick = { logText = if (logText == null) store.lastInstallStatus().ifBlank { str(R.string.ndk_no_log) } else null })
            logText?.let { Text(it, Modifier.padding(16.dp)) }
        }
        if (confirmCleanup) {
            AlertDialog(
                onDismissRequest = { confirmCleanup = false },
                title = { Text(str(R.string.ndk_clean)) },
                text = { Text(str(R.string.ndk_clean_confirm,
                    owned.joinToString("\n").ifBlank { str(R.string.ndk_none) })) },
                dismissButton = { TextButton(onClick = { confirmCleanup = false }) { Text(str(R.string.ndk_cancel)) } },
                confirmButton = {
                    TextButton(onClick = {
                        confirmCleanup = false
                        task(R.string.ndk_cleaning, action = { _ -> store.clean() }) {
                            status = str(R.string.ndk_cleaned, it)
                        }
                    }) { Text(str(R.string.ndk_clean)) }
                }
            )
        }
    }

    private fun validateTarget(value: String): Boolean {
        if (AndroidToolchain.TARGET.matches(value)) return true
        status = str(R.string.ndk_invalid_target)
        return false
    }

    private fun ready(selected: AndroidToolchain) {
        status = str(R.string.ndk_ready, selected.root.path, selected.target, launchMode(selected))
    }

    private fun cancel() {
        if (!canCancel || cancelling) return
        cancelling = true
        progress = str(R.string.ndk_cancelling)
        worker?.interrupt()
    }

    fun dispose() {
        disposed = true
        worker?.interrupt()
    }

    /** The worker stays busy until it really exits (including cancellation cleanup). */
    private fun <T> task(
        title: Int,
        cancellable: Boolean = false,
        action: ((NdkProgress) -> Unit) -> T,
        complete: (T) -> Unit
    ) {
        if (disposed || worker != null) return
        progress = str(title)
        status = null
        canCancel = cancellable
        cancelling = false
        val operation = Thread {
            val result = runCatching {
                action { event ->
                    main.post { if (!disposed && !cancelling) progress = str(event.resource, *event.args.toTypedArray()) }
                }
            }
            // Snapshot after all store I/O, before delivering the completion to UI.
            val selection = store.selected()
            val installations = store.ownedInstallations().map { it.name }
            main.post {
                worker = null
                if (!disposed) {
                    current = selection
                    owned = installations
                    progress = null
                    canCancel = false
                    if (cancelling) {
                        status = str(R.string.ndk_cancelled)
                    } else {
                        result.fold(complete) { e ->
                            status = str(R.string.ndk_failed, e.javaClass.simpleName, e.message.orEmpty())
                            context.logError(e.stackTraceToString())
                        }
                    }
                    cancelling = false
                }
            }
        }.apply { name = "xed-ndk-operation" }
        worker = operation
        try {
            operation.start()
        } catch (e: Exception) {
            worker = null
            progress = null
            canCancel = false
            status = str(R.string.ndk_failed, e.javaClass.simpleName, e.message.orEmpty())
        }
    }
}
