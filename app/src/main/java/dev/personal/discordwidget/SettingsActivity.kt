package dev.personal.discordwidget

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

class SettingsActivity : Activity() {
    private val settingsStore by lazy { SettingsStore(this) }
    private val messages by lazy { MessageStore.get(this) }
    private val widgetManager by lazy { AppWidgetManager.getInstance(this) }

    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private var draft = WidgetSettings()
    private lateinit var content: LinearLayout
    private lateinit var accessStatus: TextView
    private lateinit var accessButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        if (intent.action == PICK_CHANNEL) setTheme(R.style.ChannelPickerTheme)
        super.onCreate(savedInstanceState)
        widgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID
        )
        setResult(RESULT_CANCELED, resultIntent())

        if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID &&
            widgetManager.getAppWidgetInfo(widgetId)?.provider != ComponentName(this, DiscordWidget::class.java)
        ) {
            finish()
            return
        }

        if (intent.action == PICK_CHANNEL && widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            showChannelPicker(settingsStore.read(widgetId).channel, finishOnDismiss = true) { channel ->
                applySettings(settingsStore.read(widgetId).copy(channel = channel))
            }
            return
        }

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(28), dp(24), dp(28))
        }
        setContentView(ScrollView(this).apply { addView(content) })
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            showHome()
        } else {
            val previous = settingsStore.read(widgetId)
            draft = if (savedInstanceState == null) previous else WidgetSettings(
                savedInstanceState.getString("channel", previous.channel),
                savedInstanceState.getInt("transparency", previous.transparency),
                savedInstanceState.getInt("body_size", previous.bodySizeSp)
            )
            showWidgetSettings()
        }
    }

    override fun onResume() {
        super.onResume()
        if (!::accessStatus.isInitialized) return
        val allowed = hasNotificationAccess()
        accessStatus.setText(if (allowed) R.string.access_enabled else R.string.access_disabled)
        accessButton.visibility = if (allowed) View.GONE else View.VISIBLE
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("channel", draft.channel)
        outState.putInt("transparency", draft.transparency)
        outState.putInt("body_size", draft.bodySizeSp)
        super.onSaveInstanceState(outState)
    }

    private fun showHome() {
        heading(R.string.app_name)
        content.addView(hint(R.string.home_help))
        addAccessControls()
        addButton(R.string.visible_channels) { showVisibilitySettings() }
        addButton(R.string.clear_messages) {
            AlertDialog.Builder(this)
                .setMessage(R.string.clear_confirmation)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.clear) { _, _ ->
                    messages.clear()
                    DiscordWidget.refreshAll(this)
                }
                .show()
        }
    }

    private fun showWidgetSettings() {
        heading(R.string.widget_settings)
        val channel = Button(this).apply {
            text = getString(R.string.channel_dropdown, channelLabel(draft.channel))
            isAllCaps = false
        }
        channel.setOnClickListener {
            showChannelPicker(draft.channel) { selected ->
                draft = draft.copy(channel = selected)
                channel.text = getString(R.string.channel_dropdown, channelLabel(selected))
            }
        }
        content.addView(channel)

        val preview = TextView(this).apply {
            setText(R.string.preview_message)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setShadowLayer(3f, 0f, 0f, Color.BLACK)
            background = getDrawable(R.drawable.widget_background)?.mutate()
        }

        addSlider(R.string.opacity, 0..100, draft.transparency) { transparency ->
            draft = draft.copy(transparency = transparency)
            preview.background?.alpha = draft.backgroundAlpha
        }
        addSlider(R.string.body_size, BODY_SIZE_RANGE_SP, draft.bodySizeSp) { size ->
            draft = draft.copy(bodySizeSp = size)
            preview.textSize = size.toFloat()
        }
        content.addView(hint(R.string.preview))
        content.addView(preview)
        addButton(R.string.save_widget) { applySettings(draft) }
        addAccessControls()
    }

    private fun addSlider(label: Int, range: IntRange, value: Int, onChange: (Int) -> Unit) {
        val slider = SeekBar(this).apply {
            id = View.generateViewId()
            max = range.last - range.first
            progress = value - range.first
        }
        val valueLabel = hint(label).apply { labelFor = slider.id }
        content.addView(valueLabel)
        content.addView(slider)

        fun update(value: Int) {
            valueLabel.text = getString(label, value)
            onChange(value)
        }

        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                update(range.first + progress)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
        })
        update(value)
    }

    private fun showChannelPicker(
        selected: String,
        finishOnDismiss: Boolean = false,
        onSelected: (String) -> Unit
    ) {
        val available = messages.channels().filterNot { it in settingsStore.hiddenChannels }
        val channels = listOf(ALL_CHANNELS) + available
        AlertDialog.Builder(this)
            .setTitle(R.string.choose_channel)
            .setSingleChoiceItems(channels.map(::channelLabel).toTypedArray(), channels.indexOf(selected)) { dialog, index ->
                onSelected(channels[index])
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
            .apply {
                if (finishOnDismiss) setOnDismissListener { finish() }
                show()
            }
    }

    private fun showVisibilitySettings() {
        val original = settingsStore.hiddenChannels
        val channels = (messages.channels() + original).distinct().sorted()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.visible_channels)
        if (channels.isEmpty()) {
            dialog.setMessage(R.string.no_channels).setPositiveButton(android.R.string.ok, null).show()
            return
        }

        val hidden = original.toMutableSet()
        dialog
            .setMultiChoiceItems(
                channels.map(::channelLabel).toTypedArray(),
                BooleanArray(channels.size) { channels[it] !in original }
            ) { _, index, checked ->
                if (checked) hidden.remove(channels[index]) else hidden.add(channels[index])
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                settingsStore.hiddenChannels = hidden
                DiscordWidget.refreshAll(this)
            }
            .show()
    }

    private fun heading(label: Int) {
        content.addView(TextView(this).apply {
            setText(label)
            textSize = 28f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 0, 0, dp(12))
            isAccessibilityHeading = true
        })
    }

    private fun hint(label: Int) = TextView(this).apply {
        setText(label)
        textSize = 14f
        setTextColor(Color.rgb(204, 207, 223))
        setPadding(0, dp(12), 0, dp(8))
    }

    private fun addAccessControls() {
        accessStatus = hint(R.string.access_disabled)
        content.addView(accessStatus)
        accessButton = addButton(R.string.open_access) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }

    private fun addButton(label: Int, onClick: () -> Unit) = Button(this).apply {
        setText(label)
        isAllCaps = false
        setOnClickListener { onClick() }
        content.addView(this)
    }

    private fun resultIntent() = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)

    private fun applySettings(settings: WidgetSettings) {
        settingsStore.write(widgetId, settings)
        DiscordWidget.update(this, widgetManager, widgetId)
        setResult(RESULT_OK, resultIntent())
        finish()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        internal const val PICK_CHANNEL = "dev.personal.discordwidget.PICK_CHANNEL"
    }
}
