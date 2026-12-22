package com.cheesus.app

import android.Manifest
import android.content.ContentValues
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.util.Size
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.core.graphics.drawable.toDrawable
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.Lifecycle
import com.cheesus.app.databinding.ActivityMainBinding
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ExecutionException
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

class MainActivity : AppCompatActivity(), RecognitionListener {

    private lateinit var binding: ActivityMainBinding
    private val camera by lazy { LifecycleCameraController(this) }
    private var cameraReady = false

    private var model: Model? = null
    private var recognizer: Recognizer? = null
    private var speechService: SpeechService? = null
    private var currentStatus = R.string.status_loading
    private var isTakingPhoto = false

    private val shutterTrack = buildShutterTrack()

    private val requiredPermissions = arrayOf(
        Manifest.permission.CAMERA,
        Manifest.permission.RECORD_AUDIO
    )

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions.all { it.value }) {
            startApp()
        } else {
            Toast.makeText(this, R.string.permissions_required, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnToggleCamera.setOnClickListener { toggleCamera() }
        binding.btnGallery.setOnClickListener { openGallery() }
        binding.btnLanguage.setOnClickListener { chooseLanguage() }

        if (allPermissionsGranted()) {
            startApp()
        } else {
            permissionLauncher.launch(requiredPermissions)
        }
    }

    // ── Language ──────────────────────────────────────────────────────────────
    // Android restarts the activity in the chosen language, which also switches
    // the trigger word. On Android 13+ this is the same setting as in the system.

    private fun chooseLanguage() {
        val tags = listOf("", "en", "cs", "sk")
        val names = arrayOf(
            getString(R.string.language_phone), "English (CHEESE)", "Čeština (SÝR)", "Slovenčina (SYR)"
        )
        val current = AppCompatDelegate.getApplicationLocales()[0]?.language ?: ""
        AlertDialog.Builder(this)
            .setTitle(R.string.language)
            .setSingleChoiceItems(names, tags.indexOf(current)) { dialog, which ->
                dialog.dismiss()
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tags[which]))
            }
            .show()
    }

    // ── Shutter click (AudioTrack, USAGE_ALARM) ────────────────────────────────
    // Generates PCM audio directly: no files, no TTS, no system sounds.
    // USAGE_ALARM uses the alarm volume channel, which is independent of
    // media volume and plays even when the ringer is silenced.

    private fun buildShutterTrack(): AudioTrack {
        val sampleRate = 44100
        val numSamples = sampleRate * 120 / 1000   // 120 ms
        val pcm = ShortArray(numSamples)
        for (i in 0 until numSamples) {
            val t = i.toDouble() / sampleRate
            val envelope = exp(-t * 30)             // fast exponential decay
            pcm[i] = (Short.MAX_VALUE * 0.8 * sin(2 * PI * 1000.0 * t) * envelope).toInt().toShort()
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(numSamples * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(pcm, 0, numSamples)
        return track
    }

    private fun playShutterSound() {
        // A photo can finish saving after onDestroy has released the track.
        if (shutterTrack.state != AudioTrack.STATE_INITIALIZED) return
        shutterTrack.stop()
        shutterTrack.reloadStaticData()
        shutterTrack.play()
    }

    // ── Permissions ───────────────────────────────────────────────────────────

    private fun allPermissionsGranted() = requiredPermissions.all {
        checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
    }

    private fun startApp() {
        startCamera()
        loadVoskModel()
    }

    // ── Camera ────────────────────────────────────────────────────────────────
    // The controller also handles pinch to zoom, tap to focus and photo rotation.

    private fun startCamera() {
        camera.setEnabledUseCases(CameraController.IMAGE_CAPTURE)
        camera.bindToLifecycle(this)
        binding.previewView.controller = camera
        camera.initializationFuture.addListener({
            try {
                camera.initializationFuture.get()
                cameraReady = true
            } catch (e: ExecutionException) {
                Log.e(TAG, "Camera start failed", e)
                showBriefly(R.string.status_camera_failed)
            }
        }, mainExecutor)
    }

    private fun toggleCamera() {
        try {
            camera.cameraSelector = if (camera.cameraSelector == CameraSelector.DEFAULT_BACK_CAMERA) {
                CameraSelector.DEFAULT_FRONT_CAMERA
            } else {
                CameraSelector.DEFAULT_BACK_CAMERA
            }
        } catch (e: RuntimeException) {
            Log.e(TAG, "Camera switch failed", e)
            showBriefly(R.string.status_camera_failed)
        }
    }

    // ── Gallery ───────────────────────────────────────────────────────────────

    private fun openGallery() {
        val uri = queryLastPhoto(MediaStore.Images.Media.BUCKET_ID)?.let { bucketId ->
            IMAGES_URI.buildUpon().appendQueryParameter("bucketId", bucketId).build()
        } ?: IMAGES_URI
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_gallery_app, Toast.LENGTH_SHORT).show()
        }
    }

    /** One column of the newest CheesUs photo, or null if there is none. */
    private fun queryLastPhoto(column: String): String? =
        contentResolver.query(
            IMAGES_URI,
            arrayOf(column),
            "${MediaStore.Images.Media.BUCKET_DISPLAY_NAME} = ?",
            arrayOf("CheesUs"),
            "${MediaStore.Images.Media._ID} DESC"
        )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }

    /** Shows the newest photo in the gallery row, or the gallery icon if there is none. */
    private fun updateThumbnail() {
        val size = resources.getDimensionPixelSize(R.dimen.thumbnail)
        thread {
            val thumbnail = try {
                queryLastPhoto(MediaStore.Images.Media._ID)?.let { id ->
                    val photo = contentResolver.loadThumbnail(
                        Uri.withAppendedPath(IMAGES_URI, id), Size(size * 2, size * 2), null
                    )
                    ThumbnailUtils.extractThumbnail(photo, size, size).toDrawable(resources)
                }
            } catch (e: IOException) {
                Log.e(TAG, "Thumbnail failed", e)
                null
            }
            runOnUiThread {
                binding.btnGallery.setCompoundDrawablesRelativeWithIntrinsicBounds(
                    null, null, thumbnail ?: getDrawable(R.drawable.ic_gallery), null
                )
            }
        }
    }

    // ── Photo ─────────────────────────────────────────────────────────────────

    private fun takePhoto() {
        if (!cameraReady || isTakingPhoto) return
        isTakingPhoto = true

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis())
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "CHEESUS_$timestamp")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/CheesUs")
        }

        val outputOptions = ImageCapture.OutputFileOptions.Builder(contentResolver, IMAGES_URI, contentValues)
            // Save front camera photos unmirrored; the controller would mirror them.
            .setMetadata(ImageCapture.Metadata().apply { isReversedHorizontal = false })
            .build()

        camera.takePicture(
            outputOptions,
            mainExecutor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onCaptureStarted() {
                    playShutterSound()
                    binding.statusText.setText(R.string.status_cheese)
                }

                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    // Drop the rest of this utterance so one trigger word gives one photo.
                    speechService?.reset()
                    updateThumbnail()
                    showBriefly(R.string.status_cheese) { isTakingPhoto = false }
                }

                override fun onError(e: ImageCaptureException) {
                    Log.e(TAG, "Photo capture failed", e)
                    speechService?.reset()
                    showBriefly(R.string.status_photo_failed) { isTakingPhoto = false }
                }
            }
        )
    }

    // ── Status line ───────────────────────────────────────────────────────────

    /** Sets the status that stays until something changes. */
    private fun setStatus(@StringRes status: Int) {
        currentStatus = status
        binding.statusText.setText(status)
    }

    /** Shows a message for two seconds, then goes back to the current status. */
    private fun showBriefly(@StringRes message: Int, then: () -> Unit = {}) {
        binding.statusText.setText(message)
        binding.root.postDelayed({
            binding.statusText.setText(currentStatus)
            then()
        }, 2000)
    }

    // ── Vosk Voice Recognition ─────────────────────────────────────────────────

    private fun loadVoskModel() {
        StorageService.unpack(
            this,
            "model-en-us",
            "model",
            { model: Model ->
                if (isDestroyed) {
                    model.close()
                    return@unpack
                }
                this.model = model
                recognizer = Recognizer(model, SAMPLE_RATE, "[\"${getString(R.string.trigger_word)}\", \"[unk]\"]")
                // The model may finish loading after the app went to the background.
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) startListening()
            },
            { e: Exception ->
                Log.e(TAG, "Model load failed", e)
                setStatus(R.string.status_model_failed)
            }
        )
    }

    private fun startListening() {
        val recognizer = recognizer ?: return   // model still loading
        try {
            val service = speechService ?: SpeechService(recognizer, SAMPLE_RATE).also { speechService = it }
            service.startListening(this)
            setStatus(R.string.status_listening)
        } catch (e: IOException) {
            onError(e)
        }
    }

    // ── RecognitionListener callbacks (Vosk calls these on the main thread) ───

    override fun onPartialResult(hypothesis: String?) {
        if (hypothesis?.contains(getString(R.string.trigger_word)) == true) takePhoto()
    }

    override fun onResult(hypothesis: String?) = onPartialResult(hypothesis)

    override fun onFinalResult(hypothesis: String?) {}
    override fun onError(e: Exception?) {
        Log.e(TAG, "Recognition error", e)
        setStatus(R.string.status_mic_failed)
    }
    override fun onTimeout() {}

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    // The microphone is only open while the app is visible.
    override fun onStart() {
        super.onStart()
        startListening()
        updateThumbnail()   // photos may have been deleted in the gallery
    }

    override fun onStop() {
        speechService?.stop()
        super.onStop()
    }

    override fun onDestroy() {
        super.onDestroy()
        // Free the voice model, a language change loads it again. onStop has
        // already ended the listening thread, so nothing uses it any more.
        speechService?.shutdown()
        speechService = null
        recognizer?.close()
        recognizer = null
        model?.close()
        model = null
        shutterTrack.release()
    }

    companion object {
        private const val TAG = "CheesUs"
        private const val SAMPLE_RATE = 16000.0f
        private val IMAGES_URI = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    }
}
