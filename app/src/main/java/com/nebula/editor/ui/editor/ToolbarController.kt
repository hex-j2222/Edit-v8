package com.nebula.editor.ui.editor

import android.app.AlertDialog
import android.net.Uri
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.nebula.editor.R
import com.nebula.editor.databinding.ActivityEditorBinding
import com.nebula.editor.model.*
import com.nebula.editor.service.AudioRecordService
import com.nebula.editor.util.FileUtil
import com.nebula.editor.util.MediaUtil
import com.nebula.editor.util.YoutubeDLHelper
import com.nebula.editor.viewmodel.EditorViewModel
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.UUID

/**
 * Handles all toolbar button actions above the timeline.
 */
class ToolbarController(
    private val activity: EditorActivity,
    private val binding: ActivityEditorBinding,
    private val viewModel: EditorViewModel,
) {
    private val context = activity

    private val audioPicker = activity.registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> uri?.let { importAudio(it) } }

    private val studioPicker = activity.registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> uri?.let { extractAudioFromVideo(it) } }

    init {
        // Init YoutubeDL only on supported versions
        if (YoutubeDLHelper.isSupported()) {
            YoutubeDLHelper.init(context)
        }
        setup()
    }

    private fun setup() {
        binding.btnToolRatio.setOnClickListener     { showRatioDialog() }
        binding.btnToolCrop.setOnClickListener      { showCropOptions() }
        binding.btnToolRotate.setOnClickListener    { showFlipRotateDialog() }
        binding.btnToolAddAudio.setOnClickListener  { showAddAudioDialog() }
        binding.btnToolSplit.setOnClickListener     { viewModel.splitClipAtPlayhead() }
        binding.btnToolReverse.setOnClickListener   { reverseSelected() }
        binding.btnToolBackground.setOnClickListener{ showBackgroundDialog() }
        binding.btnToolReplace.setOnClickListener   { showReplaceDialog() }
        binding.btnToolDuplicate.setOnClickListener { duplicateSelected() }
        binding.btnToolCopy.setOnClickListener      { copySelected() }
        binding.btnToolFreeze.setOnClickListener    {
            viewModel.selectedClipId.value?.let { viewModel.freezeFrame(it) }
        }
        binding.btnToolPip.setOnClickListener       { showPipDialog() }
        binding.btnToolStickers.setOnClickListener  { showStickersPanel() }
        binding.btnToolSpeed.setOnClickListener     { showSpeedDialog() }
    }

    // ── Aspect Ratio ──────────────────────────────────────────

    private fun showRatioDialog() {
        val ratios = AspectRatio.entries.map { it.label }.toTypedArray()
        AlertDialog.Builder(context)
            .setTitle(context.getString(R.string.aspect_ratio))
            .setItems(ratios) { _, which ->
                val ratio = AspectRatio.entries[which]
                if (ratio == AspectRatio.CUSTOM) showCustomRatioDialog()
                else viewModel.setAspectRatio(ratio)
            }
            .show()
    }

    private fun showCustomRatioDialog() {
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(48, 24, 48, 0)
        }
        val etW = EditText(context).apply {
            hint = "Width"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        val etH = EditText(context).apply {
            hint = "Height"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        layout.addView(etW)
        layout.addView(TextView(context).apply { text = " × " })
        layout.addView(etH)

        AlertDialog.Builder(context)
            .setTitle(context.getString(R.string.custom_ratio))
            .setView(layout)
            .setPositiveButton("OK") { _, _ ->
                val w = etW.text.toString().toIntOrNull() ?: 1080
                val h = etH.text.toString().toIntOrNull() ?: 1920
                viewModel.setAspectRatio(AspectRatio.CUSTOM, w, h)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ── Crop ──────────────────────────────────────────────────

    private fun showCropOptions() {
        val clipId = viewModel.selectedClipId.value ?: run {
            Toast.makeText(context, context.getString(R.string.select_clip_first), Toast.LENGTH_SHORT).show()
            return
        }
        binding.cropOverlay.visibility = View.VISIBLE
        binding.cropOverlay.setClipId(clipId, viewModel) {
            binding.cropOverlay.visibility = View.GONE
        }
    }

    // ── Flip / Rotate ─────────────────────────────────────────

    private fun showFlipRotateDialog() {
        val clipId = viewModel.selectedClipId.value ?: return
        val options = arrayOf(
            context.getString(R.string.flip_horizontal),
            context.getString(R.string.flip_vertical),
            context.getString(R.string.rotate_90_cw),
            context.getString(R.string.rotate_90_ccw),
            context.getString(R.string.rotate_180),
        )
        AlertDialog.Builder(context)
            .setTitle(context.getString(R.string.flip_rotate))
            .setItems(options) { _, which ->
                Timber.d("Flip/Rotate option $which selected for clip $clipId")
                // Full implementation applies transform via viewModel
            }
            .show()
    }

    // ── Add Audio ─────────────────────────────────────────────

    private fun showAddAudioDialog() {
        val options = mutableListOf(
            context.getString(R.string.record_mic),
            context.getString(R.string.import_audio),
            context.getString(R.string.import_from_video),
        )
        // Only show URL option if YoutubeDL is supported
        if (YoutubeDLHelper.isSupported()) {
            options.add(context.getString(R.string.add_link))
        }
        options.add(context.getString(R.string.recent_audio))

        AlertDialog.Builder(context)
            .setTitle(context.getString(R.string.add_audio))
            .setItems(options.toTypedArray()) { _, which ->
                when {
                    which == 0 -> startMicRecording()
                    which == 1 -> audioPicker.launch("audio/*")
                    which == 2 -> studioPicker.launch("video/*")
                    which == 3 && YoutubeDLHelper.isSupported() -> showUrlAudioDialog()
                    else -> showRecentAudioDialog()
                }
            }
            .show()
    }

    private fun startMicRecording() {
        val outPath = "${context.cacheDir}/rec_${System.currentTimeMillis()}.m4a"
        AudioRecordService.start(context, outPath)
        binding.recordingIndicator.visibility = View.VISIBLE
        binding.btnStopRecord.setOnClickListener {
            AudioRecordService.stop(context)
            binding.recordingIndicator.visibility = View.GONE
        }
    }

    private fun importAudio(uri: Uri) {
        val path = FileUtil.getPathFromUri(context, uri) ?: return
        addAudioClip(path)
    }

    private fun extractAudioFromVideo(uri: Uri) {
        val path    = FileUtil.getPathFromUri(context, uri) ?: return
        val outPath = "${context.cacheDir}/extracted_${System.currentTimeMillis()}.m4a"
        val cmd     = "-i \"$path\" -vn -acodec copy -y \"$outPath\""
        com.arthenica.ffmpegkit.FFmpegKit.executeAsync(cmd) { session ->
            if (com.arthenica.ffmpegkit.ReturnCode.isSuccess(session.returnCode)) {
                activity.runOnUiThread { addAudioClip(outPath) }
            } else {
                Timber.e("Audio extraction failed")
            }
        }
    }

    private fun showUrlAudioDialog() {
        val et = EditText(context).apply { hint = "https://..." }
        AlertDialog.Builder(context)
            .setTitle(context.getString(R.string.add_link))
            .setView(et)
            .setPositiveButton("Download") { _, _ ->
                val url = et.text.toString().trim()
                if (url.isNotEmpty()) downloadAudioFromUrl(url)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun downloadAudioFromUrl(url: String) {
        val outPath = "${context.cacheDir}/dl_${System.currentTimeMillis()}.m4a"
        Toast.makeText(context, "Downloading…", Toast.LENGTH_SHORT).show()

        YoutubeDLHelper.download(
            context = context,
            url = url,
            outputPath = outPath,
            onSuccess = { path ->
                activity.runOnUiThread { addAudioClip(path) }
            },
            onError = { error ->
                activity.runOnUiThread {
                    Toast.makeText(context, context.getString(R.string.download_failed), Toast.LENGTH_SHORT).show()
                    Timber.e("Download failed: $error")
                }
            }
        )
    }

    private fun showRecentAudioDialog() {
        Toast.makeText(context, "Recent audio — coming soon", Toast.LENGTH_SHORT).show()
    }

    private fun addAudioClip(path: String) {
        val trackId = viewModel.project.value?.tracks
            ?.firstOrNull { it.type == TrackType.AUDIO }?.id ?: return
        val playhead   = viewModel.playheadMs.value
        val durationMs = MediaUtil.getAudioDurationMs(path)
        viewModel.addClip(trackId, TimelineClip(
            id          = UUID.randomUUID().toString(),
            trackId     = trackId,
            type        = TrackType.AUDIO,
            sourcePath  = path,
            startTimeMs = playhead,
            endTimeMs   = playhead + durationMs,
        ))
    }

    // ── Reverse ───────────────────────────────────────────────

    private fun reverseSelected() {
        val id = viewModel.selectedClipId.value ?: run {
            Toast.makeText(context, context.getString(R.string.select_clip_first), Toast.LENGTH_SHORT).show()
            return
        }
        viewModel.reverseClip(id)
    }

    // ── Background ────────────────────────────────────────────

    private fun showBackgroundDialog() {
        BackgroundDialog.show(activity.supportFragmentManager, viewModel)
    }

    // ── Replace ───────────────────────────────────────────────

    private fun showReplaceDialog() {
        val clip = viewModel.getSelectedClip() ?: return
        val mime = if (clip.type == TrackType.AUDIO) "audio/*" else "video/*"
        activity.registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            uri ?: return@registerForActivityResult
            val path = FileUtil.getPathFromUri(context, uri) ?: return@registerForActivityResult
            Toast.makeText(context, "Replace: $path", Toast.LENGTH_SHORT).show()
        }.launch(mime)
    }

    // ── Duplicate / Copy ──────────────────────────────────────

    private fun duplicateSelected() {
        viewModel.selectedClipId.value?.let { viewModel.duplicateClip(it) }
    }

    private fun copySelected() {
        viewModel.selectedClipId.value?.let { viewModel.duplicateClip(it) }
    }

    // ── PiP ───────────────────────────────────────────────────

    private fun showPipDialog() {
        activity.registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            uri ?: return@registerForActivityResult
            val path       = FileUtil.getPathFromUri(context, uri) ?: return@registerForActivityResult
            val durationMs = MediaUtil.getDurationMs(context, uri)
            val playhead   = viewModel.playheadMs.value

            viewModel.addTrack(TrackType.PIP)
            val pipTrackId = viewModel.project.value?.tracks?.lastOrNull()?.id ?: return@registerForActivityResult
            viewModel.addClip(pipTrackId, TimelineClip(
                id          = UUID.randomUUID().toString(),
                trackId     = pipTrackId,
                type        = TrackType.PIP,
                sourcePath  = path,
                startTimeMs = playhead,
                endTimeMs   = playhead + durationMs,
            ))
        }.launch("video/*")
    }

    // ── Stickers ──────────────────────────────────────────────

    private fun showStickersPanel() {
        StickersBottomSheet.show(activity.supportFragmentManager) { stickerPath ->
            viewModel.addTrack(TrackType.STICKER)
            val stickerTrack = viewModel.project.value?.tracks?.lastOrNull() ?: return@show
            val playhead     = viewModel.playheadMs.value
            viewModel.addClip(stickerTrack.id, TimelineClip(
                id          = UUID.randomUUID().toString(),
                trackId     = stickerTrack.id,
                type        = TrackType.STICKER,
                sourcePath  = stickerPath,
                startTimeMs = playhead,
                endTimeMs   = playhead + 5000L,
            ))
        }
    }

    // ── Speed ─────────────────────────────────────────────────

    private fun showSpeedDialog() {
        val clipId = viewModel.selectedClipId.value ?: run {
            Toast.makeText(context, context.getString(R.string.select_clip_first), Toast.LENGTH_SHORT).show()
            return
        }
        SpeedControlDialog.show(activity.supportFragmentManager, clipId, viewModel)
    }
}
