package dev.personal.discordwidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.format.DateFormat
import android.util.TypedValue
import android.widget.RemoteViews
import java.util.Date

class DiscordWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) update(context, manager, id)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context, manager: AppWidgetManager, id: Int, options: Bundle
    ) {
        update(context, manager, id)
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        SettingsStore(context).remove(ids)
    }

    companion object {
        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, DiscordWidget::class.java))
            for (id in ids) update(context, manager, id)
        }

        @Synchronized
        fun update(context: Context, manager: AppWidgetManager, id: Int) {
            val store = SettingsStore(context)
            val settings = store.read(id)
            val messages = MessageStore.get(context).recent(settings.channel, store.hiddenChannels)
            val width = manager.getAppWidgetOptions(id)
                .getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 180)
            val timeFormat = DateFormat.getTimeFormat(context)
            val collection = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true)

            val launchIntent = context.packageManager.getLaunchIntentForPackage(DISCORD_PACKAGE)
            val metadataSize = (settings.bodySizeSp - 3).coerceAtLeast(11).toFloat()
            for (message in messages) {
                val row = RemoteViews(context.packageName, R.layout.message_row)
                val sender = message.sender.ifBlank { context.getString(R.string.unknown_sender) }
                val byline = if (settings.channel == ALL_CHANNELS) {
                    val channelName = context.channelLabel(message.channel)
                    SpannableString("$channelName · $sender").apply {
                        setSpan(RelativeSizeSpan(1.18f), 0, channelName.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                } else {
                    sender
                }
                row.setTextViewText(R.id.byline, byline)
                row.setTextViewText(R.id.time, timeFormat.format(Date(message.timestamp)))
                row.setTextViewText(R.id.body, message.body)
                row.setTextViewTextSize(R.id.body, TypedValue.COMPLEX_UNIT_SP, settings.bodySizeSp.toFloat())
                row.setTextViewTextSize(R.id.byline, TypedValue.COMPLEX_UNIT_SP, metadataSize)
                row.setTextViewTextSize(R.id.time, TypedValue.COMPLEX_UNIT_SP, metadataSize)
                row.setInt(R.id.body, "setMaxLines", if (width < 160) 1 else 4)
                if (launchIntent != null) row.setOnClickFillInIntent(R.id.message_row, Intent())
                collection.addItem(message.id, row)
            }

            val views = RemoteViews(context.packageName, R.layout.widget)
            views.setInt(R.id.surface, "setImageAlpha", settings.backgroundAlpha)
            views.setTextViewText(R.id.channel, context.getString(R.string.channel_dropdown, context.channelLabel(settings.channel)))
            views.setRemoteAdapter(R.id.messages, collection.build())
            if (launchIntent != null) {
                val openDiscord = PendingIntent.getActivity(context, 0, launchIntent, PendingIntent.FLAG_IMMUTABLE)
                views.setPendingIntentTemplate(R.id.messages, openDiscord)
            }
            views.setEmptyView(R.id.messages, R.id.empty)
            views.setTextViewText(
                R.id.empty,
                context.getString(if (context.hasNotificationAccess()) R.string.no_messages else R.string.access_required)
            )
            views.setOnClickPendingIntent(R.id.channel, settingsIntent(context, id, SettingsActivity.PICK_CHANNEL))
            views.setOnClickPendingIntent(R.id.settings, settingsIntent(context, id, AppWidgetManager.ACTION_APPWIDGET_CONFIGURE))
            manager.updateAppWidget(id, views)
        }

        private fun settingsIntent(context: Context, id: Int, action: String): PendingIntent {
            val intent = Intent(context, SettingsActivity::class.java)
                .setAction(action)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            return PendingIntent.getActivity(
                context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
