package com.tungsten.fcl.activity

import android.widget.Toast
import com.tungsten.fcl.setting.DownloadProviders
import com.tungsten.fcl.setting.Profiles
import com.tungsten.fcl.ui.TaskDialog
import com.tungsten.fcl.ui.download.version.VersionInstallInfoPage
import com.tungsten.fcl.util.TaskCancellationAction
import com.tungsten.fclcore.download.LibraryAnalyzer.LibraryType
import com.tungsten.fclcore.game.GameComponentType
import com.tungsten.fclcore.task.Schedulers
import java.io.File

private var installing = false

fun MainActivity.installTouchCraft() {
    if (installing) return
    installing = true
    Toast.makeText(this, "Menyiapkan download...", Toast.LENGTH_SHORT).show()

    val mc = "1.21.11"
    val provider = DownloadProviders.getDownloadProvider()
    val loaders = provider.getVersionList(GameComponentType.fromPatchId(LibraryType.FABRIC.patchId))
    val apis = provider.getVersionList(GameComponentType.fromPatchId(LibraryType.FABRIC_API.patchId))

    loaders.refreshAsync(mc).thenComposeAsync(apis.refreshAsync(mc))
        .whenComplete(Schedulers.androidUIThread()) { _, error ->
            val loader = loaders.getVersions(mc).stream().sorted().findFirst().orElse(null)
            val api = apis.getVersions(mc).stream().sorted().findFirst().orElse(null)
            if (error != null || loader == null || api == null) {
                installing = false
                Toast.makeText(this, "Gagal, cek internet lalu coba lagi", Toast.LENGTH_LONG).show()
            } else {
                val profile = Profiles.getSelectedProfile()
                val builder = profile.getDependency().gameBuilder()
                builder.name("TouchCraft")
                builder.gameVersion(mc)
                builder.version(loader)
                builder.version(api)

                val task = builder.buildAsync()
                    .thenRunAsync<Exception> {
                        profile.repository.refreshVersions()
                        val mods = File(profile.repository.getRunDirectory("TouchCraft"), "mods")
                        mods.mkdirs()
                        assets.open("touchcraft-exit.jar").use { input ->
                            File(mods, "touchcraft-exit.jar").outputStream().use { input.copyTo(it) }
                        }
                        assets.list("mods")?.forEach { name ->
                            assets.open("mods/$name").use { input ->
                                File(mods, name).outputStream().use { input.copyTo(it) }
                            }
                        }
                        val options = File(profile.repository.getRunDirectory("TouchCraft"), "options.txt")
                        if (!options.exists()) {
                            options.writeText(
                                """
                                version:4671
                                renderDistance:5
                                simulationDistance:5
                                entityDistanceScaling:0.75
                                maxFps:60
                                enableVsync:false
                                renderClouds:"false"
                                particles:2
                                entityShadows:false
                                ao:false
                                biomeBlendRadius:0
                                mipmapLevels:0
                                """.trimIndent() + "\n"
                            )
                        }
                    }
                    .whenComplete(Schedulers.androidUIThread()) { e: Exception? ->
                        installing = false
                        if (e == null) {
                            profile.selectedVersion = "TouchCraft"
                            binding.textStart.text = "Ready to Play"
                        } else {
                            VersionInstallInfoPage.alertFailureMessage(this, e) {}
                        }
                    }

                val pane = TaskDialog(this, TaskCancellationAction { dialog ->
                    installing = false
                    dialog.dismiss()
                })
                pane.setTitle("Download TouchCraft")
                val executor = task.executor()
                pane.setExecutor(executor)
                pane.show()
                executor.start()
            }
        }.start()
}
/** Menyamakan mod bawaan APK dengan folder mods, supaya update APK ikut memperbarui mod. */
fun MainActivity.syncTouchCraftMods() {
    runCatching {
        val mods = File(Profiles.getSelectedProfile().repository.getRunDirectory("TouchCraft"), "mods")
        mods.mkdirs()
        val bundled = assets.list("mods").orEmpty().associateBy({ it }, { "mods/$it" }) +
                ("touchcraft-exit.jar" to "touchcraft-exit.jar")
        val record = File(mods, ".touchcraft-mods")
        val old = if (record.exists()) record.readLines() else emptyList()
        // mod lama bawaan launcher dihapus agar tidak dobel
        val prefixes = listOf("sodium-fabric-", "entityculling-fabric-", "ferritecore-", "ImmediatelyFast-Fabric-")
        mods.listFiles().orEmpty().forEach { file ->
            val isOurs = file.name in old || prefixes.any { file.name.startsWith(it) }
            if (isOurs && file.name !in bundled) file.delete()
        }
        bundled.forEach { (name, path) ->
            assets.open(path).use { input -> File(mods, name).outputStream().use { input.copyTo(it) } }
        }
        record.writeText(bundled.keys.joinToString("\n"))
    }.onFailure {
        Toast.makeText(this, "Gagal memperbarui mod", Toast.LENGTH_SHORT).show()
    }
}
