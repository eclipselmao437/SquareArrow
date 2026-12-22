package com.squarearrow.ui

import android.app.Activity
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import com.squarearrow.R
import com.squarearrow.settings.AppSettings
import com.squarearrow.settings.ArrowColorPreset
import com.squarearrow.settings.ArrowStyle
import com.squarearrow.settings.BoardThemePreset
import com.squarearrow.settings.SettingsStore

/**
 * Binds Arrow Appearance controls (live preview, color presets, width, opacity, tip size, reset)
 * so MainActivity remains concise and maintainable.
 */
class ArrowStyleControlsBinder(
    private val activity: Activity,
    private val settingsStore: SettingsStore,
    private val onStyleChanged: (ArrowStyle, Boolean) -> Unit,
) {
    private lateinit var previewView: ArrowPreviewView
    private lateinit var widthSeekBar: SeekBar
    private lateinit var widthValueText: TextView
    private lateinit var opacitySeekBar: SeekBar
    private lateinit var opacityValueText: TextView
    private lateinit var headSizeSeekBar: SeekBar
    private lateinit var headSizeValueText: TextView

    fun bind() {
        previewView = activity.findViewById(R.id.arrowPreviewView)
        widthSeekBar = activity.findViewById(R.id.arrowWidthSeekBar)
        widthValueText = activity.findViewById(R.id.arrowWidthValueText)
        opacitySeekBar = activity.findViewById(R.id.arrowOpacitySeekBar)
        opacityValueText = activity.findViewById(R.id.arrowOpacityValueText)
        headSizeSeekBar = activity.findViewById(R.id.arrowHeadSizeSeekBar)
        headSizeValueText = activity.findViewById(R.id.arrowHeadSizeValueText)

        bindColorButtons()
        bindWidthSlider()
        bindOpacitySlider()
        bindHeadSizeSlider()
        activity.findViewById<Button>(R.id.resetArrowStyleBtn).setOnClickListener {
            val updated = settingsStore.update {
                it.copy(
                    arrowColorKey = ArrowColorPreset.AMBER.key,
                    arrowWidthPercent = AppSettings.DEFAULT_ARROW_WIDTH_PERCENT,
                    arrowOpacityPercent = AppSettings.DEFAULT_ARROW_OPACITY_PERCENT,
                    arrowHeadSizePercent = AppSettings.DEFAULT_ARROW_HEAD_SIZE_PERCENT,
                )
            }
            sync(updated)
            onStyleChanged(updated.arrowStyle, true)
        }
    }

    fun sync(settings: AppSettings) {
        val style = settings.arrowStyle
        previewView.boardTheme = settings.boardThemePreset
        previewView.arrowStyle = style
        updateColorHighlights(style.colorPreset)

        widthSeekBar.progress = ((style.widthPercent - AppSettings.MIN_ARROW_WIDTH_PERCENT) / STEP_PERCENT)
            .coerceIn(0, widthSeekBar.max)
        widthValueText.text = "${style.widthPercent}%"

        opacitySeekBar.progress = ((style.opacityPercent - AppSettings.MIN_ARROW_OPACITY_PERCENT) / STEP_PERCENT)
            .coerceIn(0, opacitySeekBar.max)
        opacityValueText.text = "${style.opacityPercent}%"

        headSizeSeekBar.progress = ((style.headSizePercent - AppSettings.MIN_ARROW_HEAD_SIZE_PERCENT) / STEP_PERCENT)
            .coerceIn(0, headSizeSeekBar.max)
        headSizeValueText.text = "${style.headSizePercent}%"
    }

    fun updateThemePreview(theme: BoardThemePreset) {
        previewView.boardTheme = theme
    }

    private fun bindColorButtons() {
        val colorButtons = listOf(
            R.id.colorAmberBtn to ArrowColorPreset.AMBER,
            R.id.colorEmeraldBtn to ArrowColorPreset.EMERALD,
            R.id.colorCyanBtn to ArrowColorPreset.CYAN,
            R.id.colorCrimsonBtn to ArrowColorPreset.CRIMSON,
        )
        for ((id, preset) in colorButtons) {
            activity.findViewById<Button>(id).setOnClickListener {
                val updated = settingsStore.update { it.copy(arrowColorKey = preset.key) }
                previewView.arrowStyle = updated.arrowStyle
                updateColorHighlights(preset)
                onStyleChanged(updated.arrowStyle, true)
            }
        }
    }

    private fun bindWidthSlider() {
        widthSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val pct = (AppSettings.MIN_ARROW_WIDTH_PERCENT + progress * STEP_PERCENT)
                    .coerceIn(AppSettings.MIN_ARROW_WIDTH_PERCENT, AppSettings.MAX_ARROW_WIDTH_PERCENT)
                widthValueText.text = "$pct%"
                if (fromUser) {
                    val updated = settingsStore.update { it.copy(arrowWidthPercent = pct) }
                    previewView.arrowStyle = updated.arrowStyle
                    onStyleChanged(updated.arrowStyle, false)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                onStyleChanged(settingsStore.load().arrowStyle, true)
            }
        })
    }

    private fun bindOpacitySlider() {
        opacitySeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val pct = (AppSettings.MIN_ARROW_OPACITY_PERCENT + progress * STEP_PERCENT)
                    .coerceIn(AppSettings.MIN_ARROW_OPACITY_PERCENT, AppSettings.MAX_ARROW_OPACITY_PERCENT)
                opacityValueText.text = "$pct%"
                if (fromUser) {
                    val updated = settingsStore.update { it.copy(arrowOpacityPercent = pct) }
                    previewView.arrowStyle = updated.arrowStyle
                    onStyleChanged(updated.arrowStyle, false)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                onStyleChanged(settingsStore.load().arrowStyle, true)
            }
        })
    }

    private fun bindHeadSizeSlider() {
        headSizeSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val pct = (AppSettings.MIN_ARROW_HEAD_SIZE_PERCENT + progress * STEP_PERCENT)
                    .coerceIn(AppSettings.MIN_ARROW_HEAD_SIZE_PERCENT, AppSettings.MAX_ARROW_HEAD_SIZE_PERCENT)
                headSizeValueText.text = "$pct%"
                if (fromUser) {
                    val updated = settingsStore.update { it.copy(arrowHeadSizePercent = pct) }
                    previewView.arrowStyle = updated.arrowStyle
                    onStyleChanged(updated.arrowStyle, false)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                onStyleChanged(settingsStore.load().arrowStyle, true)
            }
        })
    }

    private fun updateColorHighlights(selected: ArrowColorPreset) {
        val map = listOf(
            R.id.colorAmberBtn to ArrowColorPreset.AMBER,
            R.id.colorEmeraldBtn to ArrowColorPreset.EMERALD,
            R.id.colorCyanBtn to ArrowColorPreset.CYAN,
            R.id.colorCrimsonBtn to ArrowColorPreset.CRIMSON,
        )
        for ((id, preset) in map) {
            activity.findViewById<Button>(id).alpha = if (preset == selected) 1.0f else 0.55f
        }
    }

    private companion object {
        const val STEP_PERCENT = 5
    }
}
