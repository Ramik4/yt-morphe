package app.morphe.patches.youtube.misc.updates

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.resourceXml
import app.morphe.patcher.patch.stringOption
import app.morphe.patcher.util.returnEarly
import app.morphe.patches.shared.misc.settings.preference.ListPreference
import app.morphe.patches.shared.misc.settings.preference.NonInteractivePreference
import app.morphe.patches.shared.misc.settings.preference.PreferenceScreenPreference
import app.morphe.patches.shared.misc.settings.preference.SwitchPreference
import app.morphe.patches.youtube.misc.extension.sharedExtensionPatch
import app.morphe.patches.youtube.misc.settings.PreferenceScreen
import app.morphe.patches.youtube.misc.settings.settingsPatch
import app.morphe.patches.youtube.shared.Constants.COMPATIBILITY_YOUTUBE
import app.morphe.patches.youtube.shared.YouTubeActivityOnCreateFingerprint
import app.morphe.patches.util.resource.ArrayResource
import app.morphe.util.ResourceGroup
import app.morphe.util.copyResources

private const val EXTENSION_CLASS =
    "Lapp/morphe/extension/youtube/patches/updates/UpdateCheckerPatch;"

// The about page of RLX Patches looks up the latest release of the patches and offers the notice of new
// RLX releases, which a build of the mod does not offer: the mod checks for its own builds instead.
private const val RLX_ABOUT_PAGE_CLASS =
    "Lapp/morphe/extension/shared/settings/preference/about/RlxAboutPage;"

private const val PREFERENCE_CLASS =
    "app.morphe.extension.youtube.settings.preference.UpdateCheckPreference"

// A screen in no section: RLX Patches 2.6.0 and later put it into the About section at the end of the
// settings, above About (earlier: sorted by key, right below "About").
private const val SCREEN_KEY = "morphe_settings_screen_00_updates"

// The update channels. Written into the arrays of the app here: the settings patch does not add the
// arrays of a list preference.
private val CHANNEL_ENTRIES = ArrayResource(
    "morphe_update_channel_entries",
    listOf("@string/morphe_update_channel_entry_all", "@string/morphe_update_channel_entry_stable"),
)
private val CHANNEL_VALUES = ArrayResource("morphe_update_channel_entry_values", listOf("all", "stable"))

private val updateCheckerResourcePatch = resourcePatch {
    execute {
        resourceXml("res/values/arrays.xml").use { arrays ->
            CHANNEL_ENTRIES.serialize(arrays.root)
            CHANNEL_VALUES.serialize(arrays.root)
        }
        copyResources(
            "updates",
            ResourceGroup("drawable", "$SCREEN_KEY.xml", "${SCREEN_KEY}_bold.xml"),
        )
    }
}

@Suppress("unused")
val updateCheckerPatch = bytecodePatch(
    name = "Update checker",
    description = "Adds an option to check for new builds on app startup.",
) {
    dependsOn(
        sharedExtensionPatch,
        settingsPatch,
        updateCheckerResourcePatch,
    )

    compatibleWith(COMPATIBILITY_YOUTUBE)

    val updateUrl by stringOption(
        key = "updateUrl",
        default = "",
        title = "Update URL",
        description = "URL of the JSON file with the latest build. Leave empty to not check.",
    )

    val stableUpdateUrl by stringOption(
        key = "stableUpdateUrl",
        default = "",
        title = "Stable update URL",
        description = "URL of the JSON file with the latest stable build. Leave empty to offer no update channel.",
    )

    val changelogs by stringOption(
        key = "changelogs",
        default = "",
        title = "Notes of this build",
        description = "The notes of this build as JSON ({\"en\": \"...\"}), shown when it is the latest build.",
    )

    val buildNumber by stringOption(
        key = "buildNumber",
        default = "0",
        title = "Build number",
        description = "Build number of this APK. A newer build has a higher number.",
    ) { it != null && it.matches(Regex("^\\d+$")) }

    val versionInfo by stringOption(
        key = "versionInfo",
        default = "",
        title = "Version text",
        description = "Text shown in the settings for the installed build.",
    )

    execute {
        val url = updateUrl.orEmpty().trim()
        if (url.isEmpty()) return@execute

        val preferences = listOfNotNull(
            SwitchPreference("morphe_update_check", summary = true),
            // Every release, or stable builds only.
            // The constructor with array resources passes its arguments in the wrong order (the class name
            // of the preference becomes the array name, and the settings screen stays empty): the arrays are
            // written by the resource patch and named here.
            if (stableUpdateUrl.isNullOrBlank()) null else ListPreference(
                key = "morphe_update_channel",
                entriesKey = CHANNEL_ENTRIES.name,
                entryValuesKey = CHANNEL_VALUES.name,
            ),
            NonInteractivePreference(
                key = "morphe_update_check_now",
                tag = PREFERENCE_CLASS,
                selectable = true,
            ),
        )
        PreferenceScreen.Screen(
            key = SCREEN_KEY,
            summaryKey = null,
            icon = "@drawable/$SCREEN_KEY",
            iconBold = "@drawable/${SCREEN_KEY}_bold",
            layout = "@layout/preference_with_icon",
            sorting = PreferenceScreenPreference.Sorting.UNSORTED,
        ).addPreferences(*preferences.toTypedArray())

        val extension = mutableClassDefBy(EXTENSION_CLASS)
        // The value becomes a smali string: quotes, backslashes and line breaks (the notes) are escaped.
        fun replace(name: String, value: String) =
            (extension.methods.firstOrNull { it.name == name }
                ?: throw PatchException("Method $name not found")).returnEarly(
                value.replace("\\", "\\\\").replace("\"", "\\\"")
                    .replace("\r", "").replace("\n", "\\n")
            )

        replace("updateUrl", url)
        replace("stableUpdateUrl", stableUpdateUrl.orEmpty().trim())
        replace("currentChangelogs", changelogs.orEmpty())
        replace("currentBuild", buildNumber!!)
        replace("versionInfo", versionInfo.orEmpty())

        mutableClassDefByOrNull(RLX_ABOUT_PAGE_CLASS)?.methods
            ?.firstOrNull { it.name == "fetchLatestVersion" }
            ?.returnEarly()
        mutableClassDefByOrNull(RLX_ABOUT_PAGE_CLASS)?.methods
            ?.firstOrNull { it.name == "offersUpdateNotice" }
            ?.returnEarly(false)

        YouTubeActivityOnCreateFingerprint.method.addInstruction(
            0,
            "invoke-static/range { p0 .. p0 }, $EXTENSION_CLASS->onActivityCreated(Landroid/app/Activity;)V",
        )
    }
}
