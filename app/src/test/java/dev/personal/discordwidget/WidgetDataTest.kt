package dev.personal.discordwidget

import android.app.Notification
import android.app.Person
import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Bundle
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import android.widget.ImageView
import android.widget.ListView
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class WidgetDataTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before
    fun clearMessages() {
        MessageStore.get(context).clear()
    }

    @Test
    fun readsExplicitDiscordChannelAndMessageBody() {
        val notification = notification(1) {
            setContentTitle("OpenClaw (#openclaw, 팀)")
            setContentText("작업이 완료됐어요.")
        }
        val message = DiscordNotificationParser.read(notification).single()
        assertEquals("#openclaw · 팀", message.channel)
        assertEquals("OpenClaw", message.sender)
        assertEquals("작업이 완료됐어요.", message.body)
    }

    @Test
    fun doesNotInferChannelFromBodyOrIngestGroupSummary() {
        val notification = notification(2) {
            setContentTitle("Min")
            setContentText("#openclaw 얘기야")
        }
        assertEquals(UNKNOWN_CHANNEL, DiscordNotificationParser.read(notification).single().channel)
        val summary = notification(3) {
            setGroup("discord")
            setGroupSummary(true)
            setContentText("3개 새 메시지")
        }
        assertTrue(DiscordNotificationParser.read(summary).isEmpty())
    }

    @Test
    fun deduplicatesMessagingStyleHistoryAndFiltersNewestMessagesByChannel() {
        val sender = Person.Builder().setName("OpenClaw").build()
        val self = Person.Builder().setName("나").build()
        val openclaw = notification(4) {
            setStyle(
                Notification.MessagingStyle(self)
                    .setGroupConversation(true)
                    .setConversationTitle("서버 › #openclaw")
                    .addMessage("시작했어요.", 1000, sender)
                    .addMessage("완료했어요.", 3000, sender)
            )
        }
        val general = notification(5) {
            setContentTitle("Min (#일반)")
            setContentText("빌드 중")
            setWhen(2000)
        }

        val store = MessageStore.get(context)
        val messages = DiscordNotificationParser.read(openclaw)
        assertTrue(store.add(messages))
        assertFalse(store.add(messages))
        assertTrue(store.add(DiscordNotificationParser.read(general)))

        val recent = store.recent(ALL_CHANNELS, emptySet())
        assertEquals(listOf("완료했어요.", "빌드 중", "시작했어요."), recent.map { it.body })
        assertEquals(listOf("OpenClaw", "OpenClaw"), store.recent("#openclaw · 서버", emptySet()).map { it.sender })
        assertEquals(listOf("빌드 중"), store.recent(ALL_CHANNELS, setOf("#openclaw · 서버")).map { it.body })
    }

    @Test
    fun widgetChannelAndTransparencyAreIndependent() {
        val settings = SettingsStore(context)
        settings.write(41, WidgetSettings("#openclaw", 100))
        settings.write(42, WidgetSettings(ALL_CHANNELS, 0))

        assertEquals(WidgetSettings("#openclaw", 100), settings.read(41))
        assertEquals(0, settings.read(41).backgroundAlpha)
        assertEquals(WidgetSettings(ALL_CHANNELS, 0), settings.read(42))
        assertEquals(255, settings.read(42).backgroundAlpha)

        settings.remove(intArrayOf(41))
        assertEquals(WidgetSettings(), settings.read(41))
        assertEquals(0, settings.read(42).transparency)
    }

    @Test
    fun rendersFilteredRowsAndShortensThemWhenResized() {
        val store = MessageStore.get(context)
        store.add(listOf(
            IncomingMessage("one", "#openclaw", "OpenClaw", "완료했어요.", 1000),
            IncomingMessage("two", "#일반", "Min", "빌드 중", 2000)
        ))
        val manager = AppWidgetManager.getInstance(context)
        val widgetHost = shadowOf(manager)
        widgetHost.setAlwaysRecreateViewsDuringUpdate(true)
        val id = widgetHost.createWidget(DiscordWidget::class.java, R.layout.widget)
        SettingsStore(context).write(id, WidgetSettings("#openclaw", 60))
        DiscordWidget.update(context, manager, id)

        val widget = widgetHost.getViewFor(id)
        assertEquals("#openclaw ▾", widget.findViewById<TextView>(R.id.channel).text.toString())
        assertEquals(102, widget.findViewById<ImageView>(R.id.surface).imageAlpha)
        val list = widget.findViewById<ListView>(R.id.messages)
        assertEquals(1, list.adapter.count)
        val row = list.adapter.getView(0, null, list)
        assertEquals("완료했어요.", row.findViewById<TextView>(R.id.body).text.toString())
        assertEquals(4, row.findViewById<TextView>(R.id.body).maxLines)

        manager.updateAppWidgetOptions(id, Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 120)
        })
        val resized = widgetHost.getViewFor(id).findViewById<ListView>(R.id.messages)
        val resizedRow = resized.adapter.getView(0, null, resized)
        assertEquals(1, resizedRow.findViewById<TextView>(R.id.body).maxLines)
    }

    @Suppress("DEPRECATION")
    private fun notification(id: Int, configure: Notification.Builder.() -> Unit): StatusBarNotification {
        val notification = Notification.Builder(context, "test")
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .apply(configure)
            .build()
        return StatusBarNotification(
            "com.discord", "com.discord", id, null, 1000, 0, 0,
            notification, UserHandle.getUserHandleForUid(1000), 2000
        )
    }
}
