package dev.personal.discordwidget

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context

internal const val DEFAULT_TRANSPARENCY = 20
internal const val DEFAULT_BODY_SIZE_SP = 14
internal val BODY_SIZE_RANGE_SP = 12..22

internal data class WidgetSettings(
    val channel: String = ALL_CHANNELS,
    val transparency: Int = DEFAULT_TRANSPARENCY,
    val bodySizeSp: Int = DEFAULT_BODY_SIZE_SP
) {
    val backgroundAlpha: Int
        get() = (255 * (100 - transparency) + 50) / 100
}

internal class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)

    var hiddenChannels: Set<String>
        get() = prefs.getStringSet("hidden_channels", emptySet()).orEmpty().toSet()
        set(value) { prefs.edit().putStringSet("hidden_channels", value).apply() }

    fun read(id: Int) = WidgetSettings(
        channel = prefs.getString("channel_$id", ALL_CHANNELS) ?: ALL_CHANNELS,
        transparency = prefs.getInt("transparency_$id", DEFAULT_TRANSPARENCY).coerceIn(0, 100),
        bodySizeSp = prefs.getInt("body_size_$id", DEFAULT_BODY_SIZE_SP).coerceIn(BODY_SIZE_RANGE_SP)
    )

    fun write(id: Int, settings: WidgetSettings) {
        prefs.edit()
            .putString("channel_$id", settings.channel)
            .putInt("transparency_$id", settings.transparency)
            .putInt("body_size_$id", settings.bodySizeSp)
            .apply()
    }

    fun remove(ids: IntArray) {
        val editor = prefs.edit()
        for (id in ids) {
            editor.remove("channel_$id").remove("transparency_$id").remove("body_size_$id")
        }
        editor.apply()
    }
}

internal fun Context.channelLabel(channel: String) = when (channel) {
    ALL_CHANNELS -> getString(R.string.all_messages)
    UNKNOWN_CHANNEL -> getString(R.string.unknown_channel)
    else -> channel
}

internal fun Context.hasNotificationAccess(): Boolean =
    getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(
        ComponentName(this, DiscordNotificationListener::class.java)
    )
