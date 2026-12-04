package org.codeaurora.snapcam

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.*
import android.hardware.camera2.params.MeteringRectangle
import android.media.ImageReader
import android.media.MediaActionSound
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.MediaStore
import android.util.Range
import android.util.Size
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.LinkedList
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity(), SensorEventListener {

    enum class CameraMode { PHOTO, VIDEO, PRO, MACRO }
    enum class ProParam { ISO, SHUTTER, FOCUS, WB }

    private lateinit var settings: CameraSettings

    // Viewfinder & Overlays
    private lateinit var textureView: TextureView
    private lateinit var transitionOverlay: ImageView
    private lateinit var cameraOverlay: CameraOverlayView
    private lateinit var shutterFlashView: View
    private lateinit var countdownText: TextView
    private lateinit var liveCaptureBadge: TextView

    // Top Quick Bar
    private lateinit var btnFlash: TextView
    private lateinit var btnLivePhoto: TextView
    private lateinit var btnHdr: TextView
    private lateinit var btnTimer: TextView
    private lateinit var btnVideoBadge: TextView
    private lateinit var btnOpenSettings: TextView
    private lateinit var activeSensorBadge: TextView
    private lateinit var recordTimer: TextView

    // EV & Pro Controls
    private lateinit var evLabel: TextView
    private lateinit var evSlider: SeekBar
    private lateinit var proManualPanel: LinearLayout
    private lateinit var btnProIso: TextView
    private lateinit var btnProShutter: TextView
    private lateinit var btnProFocus: TextView
    private lateinit var btnProWb: TextView
    private lateinit var proParamSlider: SeekBar

    // Zoom & Modes & Shutter
    private lateinit var zoomLabel: TextView
    private lateinit var btnLens06: TextView
    private lateinit var btnLens10: TextView
    private lateinit var btnLens20: TextView
    private lateinit var btnLensMacro: TextView
    private lateinit var zoomSlider: SeekBar
    private lateinit var modePhoto: TextView
    private lateinit var modeVideo: TextView
    private lateinit var modePro: TextView
    private lateinit var modeMacro: TextView
    private lateinit var btnGalleryThumb: ImageView
    private lateinit var btnShutter: View
    private lateinit var btnSecondaryAction: TextView

    // Full Settings Modal
    private lateinit var settingsModalOverlay: FrameLayout
    private lateinit var btnCloseSettings: TextView
    private lateinit var setVideoRes: TextView
    private lateinit var setVideoFps: TextView
    private lateinit var setVideoBitrate: TextView
    private lateinit var setVideoCodec: TextView
    private lateinit var setEis: TextView
    private lateinit var setLivePhoto: TextView
    private lateinit var setGridMode: TextView
    private lateinit var setLeveler: TextView
    private lateinit var setShutterSound: TextView
    private lateinit var setMirrorSelfie: TextView
    private lateinit var setMainCamId: TextView
    private lateinit var setUwCamId: TextView
    private lateinit var setMacroCamId: TextView
    private lateinit var bridgeFactorLabel: TextView
    private lateinit var bridgeFactorSlider: SeekBar
    private lateinit var detectedCameraIdsInfo: TextView

    // Camera2 Core
    private lateinit var cameraManager: CameraManager
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private lateinit var captureRequestBuilder: CaptureRequest.Builder
    private var imageReader: ImageReader? = null

    private var backgroundThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null
    private val uiHandler = Handler(Looper.getMainLooper())

    private var activeCameraId: String = "1"
    private var isFrontCamera = false
    private var currentMode = CameraMode.PHOTO

    // Seamless Transition State
    @Volatile private var isSwitchingLens = false
    @Volatile private var framesAfterSwitch = 0
    private var switchStartZoom = 1.0f
    private var currentDisplayZoom = 1.0f
    private var pendingTargetZoom: Float? = null
    private var zoomAnimator: ValueAnimator? = null
    private lateinit var scaleGestureDetector: ScaleGestureDetector

    // Pro Manual Values
    private var activeProParam = ProParam.ISO
    private var manualIso: Int? = null
    private var manualExposureNs: Long? = null
    private var manualFocusDist: Float? = null
    private var manualAwbMode: Int = CaptureRequest.CONTROL_AWB_MODE_AUTO
    private var currentEvStep: Int = 0

    // Video Recording
    private var isRecording = false
    private var mediaRecorder: MediaRecorder? = null
    private var persistentVideoSurface: Surface? = null
    private var recordStartTimeMs: Long = 0L
    private var activeVideoSize = Size(1920, 1080)

    // Live Photo Ring Buffer
    private val liveFrameBuffer = LinkedList<ByteArray>()
    private var lastLiveBufferCaptureMs = 0L

    // Sensors & Sound
    private lateinit var sensorManager: SensorManager
    private var accelerometer: Sensor? = null
    private var actionSound: MediaActionSound? = null
    private var lastSavedMediaUri: Uri? = null
    private var activeCountDownTimer: CountDownTimer? = null

    private val timerRunnable = object : Runnable {
        override fun run() {
            if (isRecording) {
                val elapsedSec = (System.currentTimeMillis() - recordStartTimeMs) / 1000
                val min = elapsedSec / 60
                val sec = elapsedSec % 60
                recordTimer.text = String.format(Locale.US, "%02d:%02d", min, sec)
                uiHandler.postDelayed(this, 500)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        settings = CameraSettings(this)
        cameraManager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        actionSound = MediaActionSound().apply {
            load(MediaActionSound.SHUTTER_CLICK)
            load(MediaActionSound.START_VIDEO_RECORDING)
            load(MediaActionSound.STOP_VIDEO_RECORDING)
        }

        bindViews()
        probeAllHardwareSensors()
        activeCameraId = settings.mainCameraId
        syncUiFromSettings()
        setupControls()

        if (!hasRequiredPermissions()) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO),
                101
            )
        }
    }

    private fun bindViews() {
        textureView = findViewById(R.id.textureView)
        transitionOverlay = findViewById(R.id.transitionOverlay)
        cameraOverlay = findViewById(R.id.cameraOverlay)
        shutterFlashView = findViewById(R.id.shutterFlashView)
        countdownText = findViewById(R.id.countdownText)
        liveCaptureBadge = findViewById(R.id.liveCaptureBadge)

        btnFlash = findViewById(R.id.btnFlash)
        btnLivePhoto = findViewById(R.id.btnLivePhoto)
        btnHdr = findViewById(R.id.btnHdr)
        btnTimer = findViewById(R.id.btnTimer)
        btnVideoBadge = findViewById(R.id.btnVideoBadge)
        btnOpenSettings = findViewById(R.id.btnOpenSettings)
        activeSensorBadge = findViewById(R.id.activeSensorBadge)
        recordTimer = findViewById(R.id.recordTimer)

        evLabel = findViewById(R.id.evLabel)
        evSlider = findViewById(R.id.evSlider)
        proManualPanel = findViewById(R.id.proManualPanel)
        btnProIso = findViewById(R.id.btnProIso)
        btnProShutter = findViewById(R.id.btnProShutter)
        btnProFocus = findViewById(R.id.btnProFocus)
        btnProWb = findViewById(R.id.btnProWb)
        proParamSlider = findViewById(R.id.proParamSlider)

        zoomLabel = findViewById(R.id.zoomLabel)
        btnLens06 = findViewById(R.id.btnLens06)
        btnLens10 = findViewById(R.id.btnLens10)
        btnLens20 = findViewById(R.id.btnLens20)
        btnLensMacro = findViewById(R.id.btnLensMacro)
        zoomSlider = findViewById(R.id.zoomSlider)
        modePhoto = findViewById(R.id.modePhoto)
        modeVideo = findViewById(R.id.modeVideo)
        modePro = findViewById(R.id.modePro)
        modeMacro = findViewById(R.id.modeMacro)
        btnGalleryThumb = findViewById(R.id.btnGalleryThumb)
        btnShutter = findViewById(R.id.btnShutter)
        btnSecondaryAction = findViewById(R.id.btnSecondaryAction)

        settingsModalOverlay = findViewById(R.id.settingsModalOverlay)
        btnCloseSettings = findViewById(R.id.btnCloseSettings)
        setVideoRes = findViewById(R.id.setVideoRes)
        setVideoFps = findViewById(R.id.setVideoFps)
        setVideoBitrate = findViewById(R.id.setVideoBitrate)
        setVideoCodec = findViewById(R.id.setVideoCodec)
        setEis = findViewById(R.id.setEis)
        setLivePhoto = findViewById(R.id.setLivePhoto)
        setGridMode = findViewById(R.id.setGridMode)
        setLeveler = findViewById(R.id.setLeveler)
        setShutterSound = findViewById(R.id.setShutterSound)
        setMirrorSelfie = findViewById(R.id.setMirrorSelfie)
        setMainCamId = findViewById(R.id.setMainCamId)
        setUwCamId = findViewById(R.id.setUwCamId)
        setMacroCamId = findViewById(R.id.setMacroCamId)
        bridgeFactorLabel = findViewById(R.id.bridgeFactorLabel)
        bridgeFactorSlider = findViewById(R.id.bridgeFactorSlider)
        detectedCameraIdsInfo = findViewById(R.id.detectedCameraIdsInfo)
    }

    private fun hasRequiredPermissions(): Boolean {
        val cam = ActivityCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val mic = ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        return cam && mic
    }

    private fun probeAllHardwareSensors() {
        val candidateIds = LinkedHashSet<String>()
        candidateIds.addAll(cameraManager.cameraIdList)
        listOf("0", "1", "2", "3", "4", "20", "21").forEach { candidateIds.add(it) }

        val infoList = mutableListOf<String>()
        for (id in candidateIds) {
            try {
                val chars = cameraManager.getCameraCharacteristics(id)
                val facing = when (chars.get(CameraCharacteristics.LENS_FACING)) {
                    CameraCharacteristics.LENS_FACING_BACK -> "Back"
                    CameraCharacteristics.LENS_FACING_FRONT -> "Front"
                    else -> "Ext"
                }
                val focal = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 0f
                infoList.add("ID $id ($facing, ${String.format(Locale.US, "%.2fmm", focal)})")
            } catch (_: Exception) {
            }
        }
        detectedCameraIdsInfo.text = "Sensor terdeteksi: ${infoList.joinToString(" | ")}"
    }

    private fun syncUiFromSettings() {
        // Top Bar
        val flashLabels = listOf("⚡ OFF", "⚡ AUTO", "⚡ ON", "🔦 TORCH")
        btnFlash.text = flashLabels[settings.flashMode.coerceIn(0, 3)]
        btnFlash.setBackgroundResource(if (settings.flashMode > 0) R.drawable.bg_chip_active else R.drawable.bg_chip)
        btnFlash.setTextColor(if (settings.flashMode > 0) 0xFFFFD700.toInt() else 0xFFFFFFFF.toInt())

        btnLivePhoto.text = if (settings.livePhotoEnabled) "◉ LIVE ON" else "◉ LIVE"
        btnLivePhoto.setBackgroundResource(if (settings.livePhotoEnabled) R.drawable.bg_chip_active else R.drawable.bg_chip)
        btnLivePhoto.setTextColor(if (settings.livePhotoEnabled) 0xFFFFD700.toInt() else 0xFFFFFFFF.toInt())

        btnHdr.text = if (settings.hdrQualityEnabled) "HDR ON" else "HDR OFF"
        btnHdr.setBackgroundResource(if (settings.hdrQualityEnabled) R.drawable.bg_chip_active else R.drawable.bg_chip)
        btnHdr.setTextColor(if (settings.hdrQualityEnabled) 0xFFFFD700.toInt() else 0xFFFFFFFF.toInt())

        btnTimer.text = "⏱ ${settings.timerSeconds}s"
        btnTimer.setBackgroundResource(if (settings.timerSeconds > 0) R.drawable.bg_chip_active else R.drawable.bg_chip)
        btnTimer.setTextColor(if (settings.timerSeconds > 0) 0xFFFFD700.toInt() else 0xFFFFFFFF.toInt())

        btnVideoBadge.text = "${settings.videoResolution}${settings.videoFps}"
        btnVideoBadge.setTextColor(if (settings.videoFps >= 60) 0xFF4CD964.toInt() else 0xFFFFD700.toInt())

        // Overlay
        cameraOverlay.gridMode = settings.gridMode
        cameraOverlay.showLeveler = settings.levelerEnabled

        // Settings Modal Labels
        setVideoRes.text = "Resolusi: ${settings.videoResolution}"
        setVideoFps.text = "FPS: ${settings.videoFps} FPS"
        setVideoFps.setTextColor(if (settings.videoFps >= 60) 0xFF4CD964.toInt() else 0xFFFFFFFF.toInt())
        setVideoBitrate.text = "Bitrate: ${settings.videoBitrateMbps} Mbps"
        setVideoCodec.text = "Codec: ${settings.videoCodec}"
        setEis.text = "EIS Stabilizer: ${if (settings.eisEnabled) "ON" else "OFF"}"
        setLivePhoto.text = "Live Photo: ${if (settings.livePhotoEnabled) "ON" else "OFF"}"

        val gridNames = listOf("OFF", "3x3", "Golden", "Crosshair")
        setGridMode.text = "Grid: ${gridNames[settings.gridMode.coerceIn(0, 3)]}"
        setLeveler.text = "Leveler Gyro: ${if (settings.levelerEnabled) "ON" else "OFF"}"
        setShutterSound.text = "Suara Shutter: ${if (settings.shutterSoundEnabled) "ON" else "OFF"}"
        setMirrorSelfie.text = "Mirror Selfie: ${if (settings.mirrorSelfie) "ON" else "OFF"}"

        setMainCamId.text = "Main (1x): ID ${settings.mainCameraId}"
        setUwCamId.text = "UW (0.6x): ID ${settings.ultrawideCameraId}"
        setMacroCamId.text = "Macro: ID ${settings.macroCameraId}"

        bridgeFactorLabel.text = String.format(Locale.US, "Kalibrasi FoV Bridge 0.6x → 1x: %.2fx", settings.uwBridgeFactor)
        bridgeFactorSlider.progress = (((settings.uwBridgeFactor - 1.50f) / 0.40f) * 40f).roundToInt().coerceIn(0, 40)

        updateSensorBadgeText()
    }

    private fun updateSensorBadgeText() {
        val role = when {
            isFrontCamera -> "FRONT"
            activeCameraId == settings.ultrawideCameraId -> "ULTRAWIDE 0.6x"
            activeCameraId == settings.macroCameraId -> "MACRO"
            activeCameraId == settings.mainCameraId -> "MAIN 1x"
            else -> "LENS"
        }
        activeSensorBadge.text = "$role (ID $activeCameraId)"
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupControls() {
        // 1. Pinch-to-Zoom & Tap-to-Focus on Viewfinder
        scaleGestureDetector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (isFrontCamera || activeCameraId == settings.macroCameraId) return false
                zoomAnimator?.cancel()
                val nextZoom = (currentDisplayZoom * detector.scaleFactor).coerceIn(0.60f, 4.00f)
                setZoomDirectly(nextZoom)
                return true
            }
        })

        var touchDownX = 0f
        var touchDownY = 0f
        var touchDownTime = 0L

        textureView.setOnTouchListener { _, event ->
            scaleGestureDetector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    touchDownX = event.x
                    touchDownY = event.y
                    touchDownTime = System.currentTimeMillis()
                }
                MotionEvent.ACTION_UP -> {
                    val dt = System.currentTimeMillis() - touchDownTime
                    val dx = kotlin.math.abs(event.x - touchDownX)
                    val dy = kotlin.math.abs(event.y - touchDownY)
                    if (!scaleGestureDetector.isInProgress && dt < 260L && dx < 20f && dy < 20f) {
                        cameraOverlay.showFocusRing(event.x, event.y)
                        triggerTapToFocus(event.x, event.y)
                    }
                }
            }
            true
        }

        // 2. Smooth Zoom Slider (0..1000)
        zoomSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val targetZoom = if (progress < 340) {
                    0.60f + (progress / 340f) * 0.40f
                } else {
                    1.00f + ((progress - 340) / 660f) * 3.00f
                }
                currentDisplayZoom = targetZoom
                zoomLabel.text = String.format(Locale.US, "%.2fx", targetZoom)
                updateLensButtonsHighlight(targetZoom)
                handleSeamlessZoom(targetZoom)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                zoomAnimator?.cancel()
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // 3. Lens Pills (0.6x | 1x | 2x | Macro)
        btnLens06.setOnClickListener {
            isFrontCamera = false
            if (currentMode == CameraMode.MACRO) switchMode(CameraMode.PHOTO)
            animateZoomTo(0.60f)
        }

        btnLens10.setOnClickListener {
            isFrontCamera = false
            if (currentMode == CameraMode.MACRO) switchMode(CameraMode.PHOTO)
            if (activeCameraId == settings.macroCameraId) {
                switchToSpecificCamera(settings.mainCameraId, 1.00f)
            } else {
                animateZoomTo(1.00f)
            }
        }

        btnLens20.setOnClickListener {
            isFrontCamera = false
            if (currentMode == CameraMode.MACRO) switchMode(CameraMode.PHOTO)
            if (activeCameraId == settings.macroCameraId) {
                switchToSpecificCamera(settings.mainCameraId, 2.00f)
            } else {
                animateZoomTo(2.00f)
            }
        }

        btnLensMacro.setOnClickListener {
            switchMode(CameraMode.MACRO)
        }

        // 4. Mode Switcher (PHOTO | VIDEO | PRO | MACRO)
        modePhoto.setOnClickListener { switchMode(CameraMode.PHOTO) }
        modeVideo.setOnClickListener { switchMode(CameraMode.VIDEO) }
        modePro.setOnClickListener { switchMode(CameraMode.PRO) }
        modeMacro.setOnClickListener { switchMode(CameraMode.MACRO) }

        // 5. EV Compensation Slider (-12..+12)
        evSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                currentEvStep = progress - 12
                evLabel.text = if (currentEvStep > 0) "EV +$currentEvStep" else "EV $currentEvStep"
                applyLiveCameraParams()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // 6. Pro Manual Controls
        btnProIso.setOnClickListener { selectProParam(ProParam.ISO) }
        btnProShutter.setOnClickListener { selectProParam(ProParam.SHUTTER) }
        btnProFocus.setOnClickListener { selectProParam(ProParam.FOCUS) }
        btnProWb.setOnClickListener { selectProParam(ProParam.WB) }

        proParamSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                updateProParamValue(progress)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // 7. Shutter & Secondary Action & Gallery
        btnShutter.setOnClickListener {
            if (!hasRequiredPermissions()) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO),
                    101
                )
                return@setOnClickListener
            }
            if (currentMode == CameraMode.VIDEO) {
                if (isRecording) stopVideoRecording() else startVideoRecording()
            } else {
                handlePhotoCaptureWithTimer()
            }
        }

        btnSecondaryAction.setOnClickListener {
            if (isRecording) {
                // Capture photo snapshot while recording video!
                captureStillPhoto(isBurst = false)
            } else {
                // Flip Front / Rear Camera
                isFrontCamera = !isFrontCamera
                val targetId = if (isFrontCamera) settings.frontCameraId else settings.mainCameraId
                currentDisplayZoom = 1.0f
                zoomSlider.progress = 340
                switchToSpecificCamera(targetId, 1.0f)
            }
        }

        btnGalleryThumb.setOnClickListener {
            val uri = lastSavedMediaUri
            val intent = if (uri != null) {
                Intent(Intent.ACTION_VIEW, uri).apply { addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            } else {
                Intent(Intent.ACTION_VIEW, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
            }
            try {
                startActivity(intent)
            } catch (_: Exception) {
                Toast.makeText(this, "Buka Galeri HP untuk melihat hasil foto/video", Toast.LENGTH_SHORT).show()
            }
        }

        // 8. Top Quick Bar Toggles
        btnFlash.setOnClickListener {
            settings.flashMode = (settings.flashMode + 1) % 4
            syncUiFromSettings()
            applyLiveCameraParams()
        }

        btnLivePhoto.setOnClickListener {
            settings.livePhotoEnabled = !settings.livePhotoEnabled
            syncUiFromSettings()
            Toast.makeText(
                this,
                if (settings.livePhotoEnabled) "Live Photo Aktif (Foto + Klip Gerak)" else "Live Photo Nonaktif",
                Toast.LENGTH_SHORT
            ).show()
        }

        btnHdr.setOnClickListener {
            settings.hdrQualityEnabled = !settings.hdrQualityEnabled
            syncUiFromSettings()
            applyLiveCameraParams()
        }

        btnTimer.setOnClickListener {
            settings.timerSeconds = when (settings.timerSeconds) {
                0 -> 3
                3 -> 5
                5 -> 10
                else -> 0
            }
            syncUiFromSettings()
        }

        btnVideoBadge.setOnClickListener {
            // Quick cycle 1080p60 -> 1080p30 -> 720p60
            if (settings.videoResolution == "1080p" && settings.videoFps == 60) {
                settings.videoFps = 30
            } else if (settings.videoResolution == "1080p" && settings.videoFps == 30) {
                settings.videoResolution = "720p"
                settings.videoFps = 60
            } else {
                settings.videoResolution = "1080p"
                settings.videoFps = 60
            }
            syncUiFromSettings()
            reopenCurrentCamera()
        }

        // 9. Settings Modal Listeners
        btnOpenSettings.setOnClickListener {
            syncUiFromSettings()
            settingsModalOverlay.visibility = View.VISIBLE
        }

        btnCloseSettings.setOnClickListener {
            settingsModalOverlay.visibility = View.GONE
            reopenCurrentCamera()
        }

        setVideoRes.setOnClickListener {
            settings.videoResolution = when (settings.videoResolution) {
                "1080p" -> "4K"
                "4K" -> "720p"
                else -> "1080p"
            }
            syncUiFromSettings()
        }

        setVideoFps.setOnClickListener {
            settings.videoFps = when (settings.videoFps) {
                60 -> 30
                30 -> 24
                else -> 60
            }
            syncUiFromSettings()
        }

        setVideoBitrate.setOnClickListener {
            settings.videoBitrateMbps = when (settings.videoBitrateMbps) {
                12 -> 24
                24 -> 40
                else -> 12
            }
            syncUiFromSettings()
        }

        setVideoCodec.setOnClickListener {
            settings.videoCodec = if (settings.videoCodec == "H264") "HEVC" else "H264"
            syncUiFromSettings()
        }

        setEis.setOnClickListener {
            settings.eisEnabled = !settings.eisEnabled
            syncUiFromSettings()
        }

        setLivePhoto.setOnClickListener {
            settings.livePhotoEnabled = !settings.livePhotoEnabled
            syncUiFromSettings()
        }

        setGridMode.setOnClickListener {
            settings.gridMode = (settings.gridMode + 1) % 4
            syncUiFromSettings()
        }

        setLeveler.setOnClickListener {
            settings.levelerEnabled = !settings.levelerEnabled
            syncUiFromSettings()
        }

        setShutterSound.setOnClickListener {
            settings.shutterSoundEnabled = !settings.shutterSoundEnabled
            syncUiFromSettings()
        }

        setMirrorSelfie.setOnClickListener {
            settings.mirrorSelfie = !settings.mirrorSelfie
            syncUiFromSettings()
        }

        setMainCamId.setOnClickListener {
            settings.mainCameraId = cycleCameraId(settings.mainCameraId)
            if (!isFrontCamera && activeCameraId != settings.ultrawideCameraId && activeCameraId != settings.macroCameraId) {
                activeCameraId = settings.mainCameraId
            }
            syncUiFromSettings()
        }

        setUwCamId.setOnClickListener {
            settings.ultrawideCameraId = cycleCameraId(settings.ultrawideCameraId)
            syncUiFromSettings()
        }

        setMacroCamId.setOnClickListener {
            settings.macroCameraId = cycleCameraId(settings.macroCameraId)
            syncUiFromSettings()
        }

        bridgeFactorSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val factor = 1.50f + (progress / 40f) * 0.40f
                settings.uwBridgeFactor = factor
                bridgeFactorLabel.text = String.format(Locale.US, "Kalibrasi FoV Bridge 0.6x → 1x: %.2fx", factor)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun cycleCameraId(current: String): String {
        val ids = listOf("0", "1", "2", "3", "4")
        val idx = ids.indexOf(current)
        return ids[(idx + 1) % ids.size]
    }

    private fun switchMode(newMode: CameraMode) {
        if (isRecording) {
            Toast.makeText(this, "Hentikan rekaman dulu sebelum ganti mode", Toast.LENGTH_SHORT).show()
            return
        }
        currentMode = newMode
        isFrontCamera = false

        val gold = 0xFFFFD700.toInt()
        val gray = 0xFFAAAAAA.toInt()
        modePhoto.setTextColor(if (newMode == CameraMode.PHOTO) gold else gray)
        modeVideo.setTextColor(if (newMode == CameraMode.VIDEO) gold else gray)
        modePro.setTextColor(if (newMode == CameraMode.PRO) gold else gray)
        modeMacro.setTextColor(if (newMode == CameraMode.MACRO) gold else gray)

        proManualPanel.visibility = if (newMode == CameraMode.PRO) View.VISIBLE else View.GONE
        btnShutter.setBackgroundResource(
            if (newMode == CameraMode.VIDEO) R.drawable.bg_record_idle else R.drawable.bg_shutter_photo
        )

        if (newMode == CameraMode.MACRO) {
            currentDisplayZoom = 1.0f
            zoomSlider.progress = 340
            updateLensButtonsHighlight(1.0f, forceMacro = true)
            switchToSpecificCamera(settings.macroCameraId, 1.0f)
        } else {
            // Reset Pro manual overrides when leaving Pro mode
            if (newMode != CameraMode.PRO) {
                manualIso = null
                manualExposureNs = null
                manualFocusDist = null
                manualAwbMode = CaptureRequest.CONTROL_AWB_MODE_AUTO
            }
            if (activeCameraId == settings.macroCameraId) {
                currentDisplayZoom = 1.0f
                zoomSlider.progress = 340
                switchToSpecificCamera(settings.mainCameraId, 1.0f)
            } else {
                reopenCurrentCamera()
            }
        }
    }

    private fun selectProParam(param: ProParam) {
        activeProParam = param
        btnProIso.setBackgroundResource(if (param == ProParam.ISO) R.drawable.bg_chip_active else R.drawable.bg_chip)
        btnProShutter.setBackgroundResource(if (param == ProParam.SHUTTER) R.drawable.bg_chip_active else R.drawable.bg_chip)
        btnProFocus.setBackgroundResource(if (param == ProParam.FOCUS) R.drawable.bg_chip_active else R.drawable.bg_chip)
        btnProWb.setBackgroundResource(if (param == ProParam.WB) R.drawable.bg_chip_active else R.drawable.bg_chip)
    }

    private fun updateProParamValue(progress: Int) {
        when (activeProParam) {
            ProParam.ISO -> {
                if (progress == 0) {
                    manualIso = null
                    btnProIso.text = "ISO
AUTO"
                } else {
                    val isos = listOf(100, 160, 200, 320, 400, 640, 800, 1250, 1600, 3200)
                    val chosen = isos[((progress - 1) * isos.size / 100).coerceIn(0, isos.size - 1)]
                    manualIso = chosen
                    btnProIso.text = "ISO
$chosen"
                }
            }
            ProParam.SHUTTER -> {
                if (progress == 0) {
                    manualExposureNs = null
                    btnProShutter.text = "S
AUTO"
                } else {
                    val speeds = listOf(
                        "1/1000" to 1_000_000L,
                        "1/500" to 2_000_000L,
                        "1/250" to 4_000_000L,
                        "1/125" to 8_000_000L,
                        "1/60" to 16_666_666L,
                        "1/30" to 33_333_333L,
                        "1/15" to 66_666_666L,
                        "1/8" to 125_000_000L,
                        "1/4" to 250_000_000L,
                        "1s" to 1_000_000_000L
                    )
                    val pair = speeds[((progress - 1) * speeds.size / 100).coerceIn(0, speeds.size - 1)]
                    manualExposureNs = pair.second
                    btnProShutter.text = "S
${pair.first}"
                }
            }
            ProParam.FOCUS -> {
                if (progress == 0) {
                    manualFocusDist = null
                    btnProFocus.text = "MF
AUTO"
                } else {
                    val chars = cameraManager.getCameraCharacteristics(activeCameraId)
                    val minFocus = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 10f
                    // progress 1 = Macro close-up (minFocus), progress 100 = Infinity (0.0f)
                    val dist = minFocus * (1f - (progress / 100f))
                    manualFocusDist = dist
                    btnProFocus.text = String.format(Locale.US, "MF
%.1f", dist)
                }
            }
            ProParam.WB -> {
                val modes = listOf(
                    "AUTO" to CaptureRequest.CONTROL_AWB_MODE_AUTO,
                    "SUN" to CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT,
                    "CLOUD" to CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT,
                    "TUNG" to CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT,
                    "FLUO" to CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT
                )
                val pair = modes[(progress * modes.size / 101).coerceIn(0, modes.size - 1)]
                manualAwbMode = pair.second
                btnProWb.text = "WB
${pair.first}"
            }
        }
        applyLiveCameraParams()
    }

    private fun setZoomDirectly(targetZoom: Float) {
        val progress = if (targetZoom < 1.0f) {
            (((targetZoom - 0.60f) / 0.40f) * 340f).toInt().coerceIn(0, 339)
        } else {
            (340f + ((targetZoom - 1.00f) / 3.00f) * 660f).toInt().coerceIn(340, 1000)
        }
        zoomSlider.progress = progress
    }

    private fun animateZoomTo(targetZoom: Float) {
        zoomAnimator?.cancel()
        val startZoom = currentDisplayZoom
        zoomAnimator = ValueAnimator.ofFloat(startZoom, targetZoom).apply {
            duration = 280L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                setZoomDirectly(anim.animatedValue as Float)
            }
            start()
        }
    }

    private fun updateLensButtonsHighlight(zoom: Float, forceMacro: Boolean = false) {
        val activeBg = R.drawable.bg_lens_pill_active
        val idleBg = R.drawable.bg_lens_pill
        val gold = 0xFFFFD700.toInt()
        val white = 0xFFFFFFFF.toInt()

        val isMacro = forceMacro || activeCameraId == settings.macroCameraId
        btnLensMacro.setBackgroundResource(if (isMacro) activeBg else idleBg)
        btnLensMacro.setTextColor(if (isMacro) gold else white)

        btnLens06.setBackgroundResource(if (!isMacro && zoom < 0.99f) activeBg else idleBg)
        btnLens06.setTextColor(if (!isMacro && zoom < 0.99f) gold else white)

        btnLens10.setBackgroundResource(if (!isMacro && zoom in 0.99f..1.85f) activeBg else idleBg)
        btnLens10.setTextColor(if (!isMacro && zoom in 0.99f..1.85f) gold else white)

        btnLens20.setBackgroundResource(if (!isMacro && zoom > 1.85f) activeBg else idleBg)
        btnLens20.setTextColor(if (!isMacro && zoom > 1.85f) gold else white)
    }

    private fun handleSeamlessZoom(targetZoom: Float) {
        if (isFrontCamera || activeCameraId == settings.macroCameraId) return

        // Jika sensor sedang dalam proses transisi, simpan target terbaru & skalakan overlay secara real-time
        if (isSwitchingLens) {
            pendingTargetZoom = targetZoom
            if (transitionOverlay.visibility == View.VISIBLE && switchStartZoom > 0f) {
                val dynamicScale = (targetZoom / switchStartZoom).coerceIn(0.65f, 1.65f)
                transitionOverlay.scaleX = dynamicScale
                transitionOverlay.scaleY = dynamicScale
            }
            return
        }

        val uwId = settings.ultrawideCameraId
        val mainId = settings.mainCameraId

        // Hysteresis tipis (1.00x naik / 0.985x turun) mencegah sensor bolak-balik saat jari diam di batas 1x
        val wantUltrawide = if (activeCameraId == uwId) {
            targetZoom < 1.00f
        } else {
            targetZoom < 0.985f
        }

        if (wantUltrawide) {
            val sensorZoom = 1.0f + ((targetZoom - 0.60f) / 0.40f) * (settings.uwBridgeFactor - 1.0f)
            if (activeCameraId != uwId) {
                switchToSpecificCamera(uwId, sensorZoom)
            } else {
                applyDigitalCrop(sensorZoom)
            }
        } else {
            val sensorZoom = targetZoom.coerceAtLeast(1.0f)
            if (activeCameraId != mainId) {
                switchToSpecificCamera(mainId, sensorZoom)
            } else {
                applyDigitalCrop(sensorZoom)
            }
        }
    }

    private fun switchToSpecificCamera(newCameraId: String, initialSensorZoom: Float) {
        isSwitchingLens = true
        framesAfterSwitch = 0
        switchStartZoom = currentDisplayZoom
        pendingTargetZoom = null

        // Ambil snapshot layar persis sebelum sensor ditutup (scaleType=centerCrop menjaga rasio 1:1)
        val snapshot = textureView.bitmap
        if (snapshot != null) {
            transitionOverlay.scaleX = 1.0f
            transitionOverlay.scaleY = 1.0f
            transitionOverlay.setImageBitmap(snapshot)
            transitionOverlay.alpha = 1.0f
            transitionOverlay.visibility = View.VISIBLE
        }

        activeCameraId = newCameraId
        updateSensorBadgeText()
        updateLensButtonsHighlight(currentDisplayZoom)

        // Jalankan penutupan & pembukaan sensor di background thread agar UI tidak patah
        backgroundHandler?.post {
            closeCameraOnly()
            openCameraOnBackground(initialSensorZoom)
        }
    }

    private fun reopenCurrentCamera() {
        val sensorZoom = computeSensorZoomForDisplay(currentDisplayZoom)
        backgroundHandler?.post {
            closeCameraOnly()
            openCameraOnBackground(sensorZoom)
        }
    }

    private fun computeSensorZoomForDisplay(displayZoom: Float): Float {
        return if (activeCameraId == settings.ultrawideCameraId) {
            1.0f + ((displayZoom - 0.60f) / 0.40f) * (settings.uwBridgeFactor - 1.0f)
        } else {
            displayZoom.coerceAtLeast(1.0f)
        }
    }

    private fun applyDigitalCrop(zoomRatio: Float) {
        val session = captureSession ?: return
        try {
            val chars = cameraManager.getCameraCharacteristics(activeCameraId)
            val activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return
            val maxZoom = chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 4.0f
            val clampedZoom = zoomRatio.coerceIn(1.0f, maxZoom)

            val centerX = activeArray.width() / 2
            val centerY = activeArray.height() / 2
            val deltaX = (0.5f * activeArray.width() / clampedZoom).toInt()
            val deltaY = (0.5f * activeArray.height() / clampedZoom).toInt()

            captureRequestBuilder.set(
                CaptureRequest.SCALER_CROP_REGION,
                Rect(centerX - deltaX, centerY - deltaY, centerX + deltaX, centerY + deltaY)
            )
            session.setRepeatingRequest(captureRequestBuilder.build(), null, backgroundHandler)
        } catch (_: Exception) {
        }
    }

    private fun triggerTapToFocus(tapX: Float, tapY: Float) {
        val session = captureSession ?: return
        try {
            val chars = cameraManager.getCameraCharacteristics(activeCameraId)
            val activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return

            val normX = (tapY / textureView.height.coerceAtLeast(1)).coerceIn(0f, 1f)
            val normY = (1f - (tapX / textureView.width.coerceAtLeast(1))).coerceIn(0f, 1f)

            val cx = (normX * activeArray.width()).toInt()
            val cy = (normY * activeArray.height()).toInt()
            val halfW = (activeArray.width() * 0.08f).toInt()
            val halfH = (activeArray.height() * 0.08f).toInt()

            val meteringRect = MeteringRectangle(
                (cx - halfW).coerceAtLeast(0),
                (cy - halfH).coerceAtLeast(0),
                (halfW * 2).coerceAtMost(activeArray.width()),
                (halfH * 2).coerceAtMost(activeArray.height()),
                MeteringRectangle.METERING_WEIGHT_MAX - 1
            )

            captureRequestBuilder.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(meteringRect))
            captureRequestBuilder.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(meteringRect))
            captureRequestBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
            captureRequestBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)

            session.capture(captureRequestBuilder.build(), null, backgroundHandler)
            captureRequestBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_IDLE)
            session.setRepeatingRequest(captureRequestBuilder.build(), null, backgroundHandler)
        } catch (_: Exception) {
        }
    }

    private fun applyLiveCameraParams() {
        val session = captureSession ?: return
        try {
            configureRequestBuilder(captureRequestBuilder)
            session.setRepeatingRequest(captureRequestBuilder.build(), null, backgroundHandler)
        } catch (_: Exception) {
        }
    }

    private fun configureRequestBuilder(builder: CaptureRequest.Builder) {
        // 1. Stabilization (EIS)
        if (settings.eisEnabled && !isFrontCamera) {
            builder.set(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON
            )
        } else {
            builder.set(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF
            )
        }

        // 2. HDR / Edge / Noise Reduction Quality
        if (settings.hdrQualityEnabled) {
            builder.set(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_HIGH_QUALITY)
            builder.set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY)
        } else {
            builder.set(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_FAST)
            builder.set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_FAST)
        }

        // 3. Flash / Torch
        when (settings.flashMode) {
            0 -> { // OFF
                builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF)
            }
            1 -> { // AUTO
                builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH)
                builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF)
            }
            2 -> { // ON
                builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH)
                builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF)
            }
            3 -> { // TORCH
                builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH)
            }
        }

        // 4. EV Exposure Compensation
        builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, currentEvStep)

        // 5. Pro Manual ISO & Shutter Speed
        if (currentMode == CameraMode.PRO && (manualIso != null || manualExposureNs != null)) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, manualIso ?: 200)
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, manualExposureNs ?: 16_666_666L)
        }

        // 6. Manual Focus vs Continuous AF
        if (currentMode == CameraMode.PRO && manualFocusDist != null) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, manualFocusDist)
        } else {
            builder.set(
                CaptureRequest.CONTROL_AF_MODE,
                if (currentMode == CameraMode.VIDEO) CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                else CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
            )
        }

        // 7. White Balance
        builder.set(CaptureRequest.CONTROL_AWB_MODE, manualAwbMode)

        // 8. Target FPS Range (supports 60fps when selected)
        if (currentMode == CameraMode.VIDEO) {
            val bestFpsRange = findBestFpsRange(settings.videoFps)
            if (bestFpsRange != null) {
                builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, bestFpsRange)
            }
        }
    }

    private fun findBestFpsRange(desiredFps: Int): Range<Int>? {
        return try {
            val chars = cameraManager.getCameraCharacteristics(activeCameraId)
            val ranges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: return null
            ranges.firstOrNull { it.lower == desiredFps && it.upper == desiredFps }
                ?: ranges.filter { it.upper >= desiredFps }.maxByOrNull { it.lower }
                ?: ranges.maxByOrNull { it.upper }
        } catch (_: Exception) {
            null
        }
    }

    private fun chooseSupportedVideoSize(): Size {
        val target = when (settings.videoResolution) {
            "4K" -> Size(3840, 2160)
            "720p" -> Size(1280, 720)
            else -> Size(1920, 1080)
        }
        return try {
            val chars = cameraManager.getCameraCharacteristics(activeCameraId)
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val sizes = map?.getOutputSizes(MediaRecorder::class.java) ?: return Size(1920, 1080)
            sizes.firstOrNull { it.width == target.width && it.height == target.height }
                ?: sizes.firstOrNull { it.width == 1920 && it.height == 1080 }
                ?: sizes.first()
        } catch (_: Exception) {
            Size(1920, 1080)
        }
    }

    private fun chooseLargestPhotoSize(): Size {
        return try {
            val chars = cameraManager.getCameraCharacteristics(activeCameraId)
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val sizes = map?.getOutputSizes(ImageFormat.JPEG) ?: return Size(1920, 1080)
            sizes.maxByOrNull { it.width * it.height } ?: Size(1920, 1080)
        } catch (_: Exception) {
            Size(1920, 1080)
        }
    }

    private fun configureTransform(viewWidth: Int, viewHeight: Int) {
        if (viewWidth == 0 || viewHeight == 0) return
        val previewWidth = 1920f
        val previewHeight = 1080f

        val scaleX = viewWidth.toFloat() / previewHeight
        val scaleY = viewHeight.toFloat() / previewWidth
        val maxScale = maxOf(scaleX, scaleY)

        val matrix = Matrix()
        matrix.setScale(
            maxScale / scaleX,
            maxScale / scaleY,
            viewWidth / 2f,
            viewHeight / 2f
        )
        textureView.setTransform(matrix)
    }

    @SuppressLint("MissingPermission")
    private fun openCameraOnBackground(initialZoom: Float = 1.0f) {
        if (!hasRequiredPermissions()) {
            isSwitchingLens = false
            return
        }
        try {
            cameraManager.openCamera(activeCameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    createCameraSession(initialZoom)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    cameraDevice = null
                    isSwitchingLens = false
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    cameraDevice = null
                    isSwitchingLens = false
                    uiHandler.post {
                        Toast.makeText(this@MainActivity, "Sensor ID $activeCameraId error ($error)", Toast.LENGTH_SHORT).show()
                    }
                }
            }, backgroundHandler)
        } catch (e: Exception) {
            isSwitchingLens = false
            uiHandler.post {
                Toast.makeText(this, "Gagal buka kamera ID $activeCameraId", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun createCameraSession(initialZoom: Float) {
        val camera = cameraDevice ?: return
        val texture = textureView.surfaceTexture ?: return
        texture.setDefaultBufferSize(1920, 1080)
        uiHandler.post { configureTransform(textureView.width, textureView.height) }

        val previewSurface = Surface(texture)
        val targets = mutableListOf(previewSurface)

        // Setup Still JPEG ImageReader for Photo / Live Photo / Video Snapshot
        imageReader?.close()
        val photoSize = chooseLargestPhotoSize()
        imageReader = ImageReader.newInstance(photoSize.width, photoSize.height, ImageFormat.JPEG, 2).apply {
            setOnImageAvailableListener({ reader ->
                val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                val buffer: ByteBuffer = image.planes[0].buffer
                val bytes = ByteArray(buffer.remaining())
                buffer.get(bytes)
                image.close()
                saveJpegToMediaStore(bytes)
            }, backgroundHandler)
        }
        imageReader?.surface?.let { targets.add(it) }

        // Setup Persistent Video Surface if recording
        val recSurface = persistentVideoSurface
        if (isRecording && recSurface != null && recSurface.isValid) {
            targets.add(recSurface)
        }

        val template = if (currentMode == CameraMode.VIDEO || isRecording) {
            CameraDevice.TEMPLATE_RECORD
        } else {
            CameraDevice.TEMPLATE_PREVIEW
        }

        captureRequestBuilder = camera.createCaptureRequest(template)
        for (surface in targets) {
            if (surface != imageReader?.surface) {
                captureRequestBuilder.addTarget(surface)
            }
        }

        configureRequestBuilder(captureRequestBuilder)

        @Suppress("DEPRECATION")
        camera.createCaptureSession(targets, object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                captureSession = session
                applyDigitalCrop(initialZoom)
            }

            override fun onConfigureFailed(session: CameraCaptureSession) {
                isSwitchingLens = false
                uiHandler.post {
                    if (settings.videoFps >= 60) {
                        settings.videoFps = 30
                        syncUiFromSettings()
                        Toast.makeText(this@MainActivity, "Lensa ini hanya support 30fps, otomatis disesuaikan", Toast.LENGTH_SHORT).show()
                        reopenCurrentCamera()
                    }
                }
            }
        }, backgroundHandler)
    }

    // Called every time a real live frame from the active sensor hits the TextureView
    private fun onLiveFrameRendered() {
        // 1. Complete seamless cross-fade ONLY after 2 real frames from the new lens are rendered!
        if (isSwitchingLens) {
            framesAfterSwitch++
            if (framesAfterSwitch >= 2) {
                isSwitchingLens = false
                val pending = pendingTargetZoom
                pendingTargetZoom = null

                if (transitionOverlay.visibility == View.VISIBLE) {
                    transitionOverlay.animate()
                        .alpha(0f)
                        .scaleX(1.0f)
                        .scaleY(1.0f)
                        .setDuration(160L)
                        .setInterpolator(DecelerateInterpolator())
                        .withEndAction {
                            transitionOverlay.visibility = View.GONE
                        }
                        .start()
                }

                if (pending != null) {
                    handleSeamlessZoom(pending)
                }
            }
        }

        // 2. Maintain lightweight ring buffer for Live Photo
        if (settings.livePhotoEnabled && currentMode != CameraMode.VIDEO && !isRecording) {
            val now = System.currentTimeMillis()
            if (now - lastLiveBufferCaptureMs >= 80L) {
                lastLiveBufferCaptureMs = now
                val bmp = textureView.getBitmap(540, 960)
                if (bmp != null) {
                    backgroundHandler?.post {
                        val out = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.JPEG, 75, out)
                        bmp.recycle()
                        synchronized(liveFrameBuffer) {
                            if (liveFrameBuffer.size >= 22) liveFrameBuffer.removeFirst()
                            liveFrameBuffer.addLast(out.toByteArray())
                        }
                    }
                }
            }
        }
    }

    private fun handlePhotoCaptureWithTimer() {
        val delaySec = settings.timerSeconds
        if (delaySec <= 0) {
            captureStillPhoto(isBurst = false)
            return
        }
        activeCountDownTimer?.cancel()
        countdownText.visibility = View.VISIBLE
        activeCountDownTimer = object : CountDownTimer(delaySec * 1000L, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                countdownText.text = "${(millisUntilFinished / 1000L) + 1}"
            }
            override fun onFinish() {
                countdownText.visibility = View.GONE
                captureStillPhoto(isBurst = false)
            }
        }.start()
    }

    private fun captureStillPhoto(isBurst: Boolean) {
        val camera = cameraDevice ?: return
        val session = captureSession ?: return
        val readerSurface = imageReader?.surface ?: return

        try {
            if (settings.shutterSoundEnabled) {
                actionSound?.play(MediaActionSound.SHUTTER_CLICK)
            }

            // Screen shutter blink animation
            uiHandler.post {
                shutterFlashView.visibility = View.VISIBLE
                shutterFlashView.alpha = 0.85f
                shutterFlashView.animate()
                    .alpha(0f)
                    .setDuration(140L)
                    .withEndAction { shutterFlashView.visibility = View.GONE }
                    .start()
            }

            val captureBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
            captureBuilder.addTarget(readerSurface)
            configureRequestBuilder(captureBuilder)

            val currentCrop = captureRequestBuilder.get(CaptureRequest.SCALER_CROP_REGION)
            if (currentCrop != null) {
                captureBuilder.set(CaptureRequest.SCALER_CROP_REGION, currentCrop)
            }

            val orientation = if (isFrontCamera) 270 else 90
            captureBuilder.set(CaptureRequest.JPEG_ORIENTATION, orientation)

            session.capture(captureBuilder.build(), null, backgroundHandler)

            // If Live Photo is ON, export the buffered motion clip too
            if (settings.livePhotoEnabled && !isRecording) {
                exportLivePhotoMotionClip()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal memotret: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun saveJpegToMediaStore(jpegBytes: ByteArray) {
        try {
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "IMG_FLUXCAM_$timestamp.jpg"

            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/FluxCam")
                }
            }

            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(jpegBytes)
            }
            lastSavedMediaUri = uri

            // Update gallery thumbnail preview
            val thumbBmp = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, BitmapFactory.Options().apply {
                inSampleSize = 16
            })
            uiHandler.post {
                if (thumbBmp != null) btnGalleryThumb.setImageBitmap(thumbBmp)
            }
        } catch (_: Exception) {
        }
    }

    private fun exportLivePhotoMotionClip() {
        val framesSnapshot: List<ByteArray>
        synchronized(liveFrameBuffer) {
            framesSnapshot = ArrayList(liveFrameBuffer)
        }
        if (framesSnapshot.size < 5) return

        uiHandler.post {
            liveCaptureBadge.visibility = View.VISIBLE
            uiHandler.postDelayed({ liveCaptureBadge.visibility = View.GONE }, 1200L)
        }

        backgroundHandler?.post {
            try {
                val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val fileName = "LIVE_FLUXCAM_$timestamp.mp4"
                val tempFile = File(cacheDir, fileName)

                val width = 540
                val height = 960
                val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
                    setInteger(MediaFormat.KEY_FRAME_RATE, 15)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                }

                val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                val inputSurface = encoder.createInputSurface()
                encoder.start()

                val muxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                var trackIndex = -1
                var muxerStarted = false
                val bufferInfo = MediaCodec.BufferInfo()

                for ((index, jpeg) in framesSnapshot.withIndex()) {
                    val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: continue
                    val canvas = inputSurface.lockCanvas(null)
                    canvas.drawBitmap(bmp, null, Rect(0, 0, width, height), null)
                    inputSurface.unlockCanvasAndPost(canvas)
                    bmp.recycle()

                    while (true) {
                        val outIdx = encoder.dequeueOutputBuffer(bufferInfo, 5000L)
                        if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            trackIndex = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        } else if (outIdx >= 0) {
                            val encodedData = encoder.getOutputBuffer(outIdx)
                            if (encodedData != null && bufferInfo.size > 0 && muxerStarted) {
                                bufferInfo.presentationTimeUs = index * 66_666L
                                muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                        } else {
                            break
                        }
                    }
                }

                encoder.signalEndOfInputStream()
                encoder.stop()
                encoder.release()
                if (muxerStarted) {
                    muxer.stop()
                }
                muxer.release()

                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/FluxCam")
                    }
                }
                val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        tempFile.inputStream().use { input -> input.copyTo(out) }
                    }
                }
                tempFile.delete()
            } catch (_: Exception) {
            }
        }
    }

    private fun startVideoRecording() {
        try {
            activeVideoSize = chooseSupportedVideoSize()
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "VID_FLUXCAM_${settings.videoResolution}${settings.videoFps}_$timestamp.mp4"

            val pSurface = MediaCodec.createPersistentInputSurface()
            persistentVideoSurface = pSurface

            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(this)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }

            val encoder = if (settings.videoCodec == "HEVC") {
                MediaRecorder.VideoEncoder.HEVC
            } else {
                MediaRecorder.VideoEncoder.H264
            }

            recorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setVideoSource(MediaRecorder.VideoSource.SURFACE)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setVideoEncoder(encoder)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setVideoEncodingBitRate(settings.videoBitrateMbps * 1_000_000)
                setVideoFrameRate(settings.videoFps)
                setVideoSize(activeVideoSize.width, activeVideoSize.height)
                setAudioEncodingBitRate(192_000)
                setAudioSamplingRate(48000)
                setOrientationHint(if (isFrontCamera) 270 else 90)
                setInputSurface(pSurface)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                        put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/FluxCam")
                    }
                    val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    lastSavedMediaUri = uri
                    val pfd = uri?.let { contentResolver.openFileDescriptor(it, "w") }
                    if (pfd != null) setOutputFile(pfd.fileDescriptor)
                } else {
                    val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "FluxCam")
                    if (!dir.exists()) dir.mkdirs()
                    setOutputFile(File(dir, fileName).absolutePath)
                }

                prepare()
                start()
            }

            if (settings.shutterSoundEnabled) {
                actionSound?.play(MediaActionSound.START_VIDEO_RECORDING)
            }

            mediaRecorder = recorder
            isRecording = true
            recordStartTimeMs = System.currentTimeMillis()

            val sensorZoom = computeSensorZoomForDisplay(currentDisplayZoom)
            backgroundHandler?.post {
                captureSession?.close()
                captureSession = null
                createCameraSession(sensorZoom)
            }

            btnShutter.setBackgroundResource(R.drawable.bg_record_active)
            btnSecondaryAction.text = "📷"
            recordTimer.visibility = View.VISIBLE
            uiHandler.post(timerRunnable)

        } catch (e: Exception) {
            isRecording = false
            Toast.makeText(this, "Gagal mulai rekam (${settings.videoResolution} ${settings.videoFps}fps): ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun stopVideoRecording() {
        isRecording = false
        uiHandler.removeCallbacks(timerRunnable)
        recordTimer.visibility = View.GONE
        btnShutter.setBackgroundResource(R.drawable.bg_record_idle)
        btnSecondaryAction.text = "⇄"

        if (settings.shutterSoundEnabled) {
            actionSound?.play(MediaActionSound.STOP_VIDEO_RECORDING)
        }

        try {
            mediaRecorder?.stop()
        } catch (_: Exception) {
        } finally {
            mediaRecorder?.release()
            mediaRecorder = null
        }

        persistentVideoSurface?.release()
        persistentVideoSurface = null

        val sensorZoom = computeSensorZoomForDisplay(currentDisplayZoom)
        backgroundHandler?.post {
            captureSession?.close()
            captureSession = null
            createCameraSession(sensorZoom)
        }

        Toast.makeText(this, "Video tersimpan di DCIM/FluxCam", Toast.LENGTH_SHORT).show()
    }

    private fun closeCameraOnly() {
        try {
            captureSession?.close()
        } catch (_: Exception) {
        }
        captureSession = null

        try {
            cameraDevice?.close()
        } catch (_: Exception) {
        }
        cameraDevice = null
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type == Sensor.TYPE_ACCELEROMETER) {
            val x = event.values[0]
            val y = event.values[1]
            val angle = Math.toDegrees(atan2(x.toDouble(), y.toDouble())).toFloat()
            cameraOverlay.rollDegrees = angle
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onResume() {
        super.onResume()
        backgroundThread = HandlerThread("FluxCamBackground").also { it.start() }
        backgroundHandler = Handler(backgroundThread!!.looper)

        accelerometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }

        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                configureTransform(width, height)
                backgroundHandler?.post { openCameraOnBackground(computeSensorZoomForDisplay(currentDisplayZoom)) }
            }
            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                configureTransform(width, height)
            }
            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean = true
            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
                onLiveFrameRendered()
            }
        }

        if (textureView.isAvailable) {
            configureTransform(textureView.width, textureView.height)
            backgroundHandler?.post { openCameraOnBackground(computeSensorZoomForDisplay(currentDisplayZoom)) }
        }
    }

    override fun onPause() {
        activeCountDownTimer?.cancel()
        sensorManager.unregisterListener(this)
        if (isRecording) {
            stopVideoRecording()
        }
        closeCameraOnly()
        imageReader?.close()
        imageReader = null
        backgroundThread?.quitSafely()
        backgroundThread?.join()
        backgroundThread = null
        backgroundHandler = null
        super.onPause()
    }

    override fun onDestroy() {
        actionSound?.release()
        super.onDestroy()
    }
}
