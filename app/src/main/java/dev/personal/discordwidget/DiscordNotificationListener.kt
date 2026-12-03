package dev.personal.discordwidget

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.concurrent.Executors

internal const val DISCORD_PACKAGE = "com.discord"

class DiscordNotificationListener : NotificationListenerService() {
    private val worker = Executors.newSingleThreadExecutor()

    override fun onListenerConnected() {
        worker.execute { DiscordWidget.refreshAll(applicationContext) }
    }

    override fun onNotificationPosted(notification: StatusBarNotification) {
        if (notification.packageName != DISCORD_PACKAGE) return
        worker.execute {
            val messages = DiscordNotificationParser.read(notification)
            if (MessageStore.get(applicationContext).add(messages)) {
                DiscordWidget.refreshAll(applicationContext)
            }
        }
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }
}

internal object DiscordNotificationParser {
    private val explicitChannel = Regex("""(?<![\p{L}\p{N}_])#[\p{L}\p{M}\p{N}_-]+""")
    private val channelInParentheses = Regex("""\((#[\p{L}\p{M}\p{N}_-]+)(?:,\s*([^()]+))?\)\s*$""")
    private val separator = Regex("""\s+(?:[›»·|]|>)\s+""")

    @Suppress("DEPRECATION")
    fun read(posted: StatusBarNotification): List<IncomingMessage> {
        val notification = posted.notification
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return emptyList()

        val extras = notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val conversation = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString().orEmpty()
        val channel = findChannel(conversation, subText, title)
        val time = notification.`when`.takeIf { it > 0 } ?: posted.postTime

        val bundledMessages = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        val messages = Notification.MessagingStyle.Message.getMessagesFromBundleArray(bundledMessages)
            .mapNotNull { message ->
                toMessage(
                    posted, channel, message.senderPerson?.name?.toString(),
                    message.text, message.timestamp.takeIf { it > 0 } ?: time
                )
            }
        if (messages.isNotEmpty()) return messages

        val body = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?.takeIf { it.isNotBlank() } ?: extras.getCharSequence(Notification.EXTRA_TEXT)
        val sender = title.substringBefore(" (").trim()
            .takeUnless { it == conversation || explicitChannel.containsMatchIn(it) }
        return listOfNotNull(toMessage(posted, channel, sender, body, time))
    }

    private fun findChannel(vararg labels: String): String {
        // Discord's notification format varies. A channel must be explicit in its metadata.
        for (label in labels) {
            channelInParentheses.find(label)?.let { match ->
                val channel = match.groupValues[1].take(80)
                val server = match.groupValues[2].trim().take(60)
                return if (server.isEmpty()) channel else "$channel · $server"
            }
            val match = explicitChannel.find(label) ?: continue
            val channel = match.value.take(80)
            val sections = label.trim().split(separator, limit = 2)
            if (sections.size == 2 && sections[1].trimStart().startsWith(channel)) {
                return "$channel · ${sections[0].trim().take(60)}"
            }
            if (sections.size == 2 && sections[0] == channel) {
                return "$channel · ${sections[1].trim().take(60)}"
            }
            return channel
        }
        return UNKNOWN_CHANNEL
    }

    private fun toMessage(
        posted: StatusBarNotification,
        channel: String,
        sender: String?,
        body: CharSequence?,
        timestamp: Long
    ): IncomingMessage? {
        val text = body?.toString()?.trim()?.take(800)?.takeIf { it.isNotBlank() } ?: return null
        return IncomingMessage(
            source = posted.key,
            channel = channel,
            sender = sender?.trim()?.take(100).orEmpty(),
            body = text,
            timestamp = timestamp
        )
    }
}
