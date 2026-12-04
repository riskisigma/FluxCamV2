package org.codeaurora.snapcam

import android.content.Context
import android.content.SharedPreferences

class CameraSettings(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("fluxcam_pro_prefs", Context.MODE_PRIVATE)

    // Default ID sesuai hardware POCO M6 Pro / Redmi Note 13 Pro 4G:
    // Main = 1, Ultrawide (0.6x) = 2, Macro = 3, Front = 0
    var mainCameraId: String
        get() = prefs.getString("main_cam_id", "1") ?: "1"
        set(value) = prefs.edit().putString("main_cam_id", value).apply()

    var ultrawideCameraId: String
        get() = prefs.getString("uw_cam_id", "2") ?: "2"
        set(value) = prefs.edit().putString("uw_cam_id", value).apply()

    var macroCameraId: String
        get() = prefs.getString("macro_cam_id", "3") ?: "3"
        set(value) = prefs.edit().putString("macro_cam_id", value).apply()

    var frontCameraId: String
        get() = prefs.getString("front_cam_id", "0") ?: "0"
        set(value) = prefs.edit().putString("front_cam_id", value).apply()

    // Faktor crop ultrawide agar FoV menyamai lensa utama 1.0x
    var uwBridgeFactor: Float
        get() = prefs.getFloat("uw_bridge_factor", 1.66f)
        set(value) = prefs.edit().putFloat("uw_bridge_factor", value).apply()

    // Video settings
    var videoResolution: String // "720p", "1080p", "4K"
        get() = prefs.getString("video_res", "1080p") ?: "1080p"
        set(value) = prefs.edit().putString("video_res", value).apply()

    var videoFps: Int // 24, 30, 60
        get() = prefs.getInt("video_fps", 60)
        set(value) = prefs.edit().putInt("video_fps", value).apply()

    var videoBitrateMbps: Int // 12, 24, 40
        get() = prefs.getInt("video_bitrate", 24)
        set(value) = prefs.edit().putInt("video_bitrate", value).apply()

    var videoCodec: String // "H264", "HEVC"
        get() = prefs.getString("video_codec", "H264") ?: "H264"
        set(value) = prefs.edit().putString("video_codec", value).apply()

    var eisEnabled: Boolean
        get() = prefs.getBoolean("eis_enabled", true)
        set(value) = prefs.edit().putBoolean("eis_enabled", value).apply()

    // Photo & Assist settings
    var livePhotoEnabled: Boolean
        get() = prefs.getBoolean("live_photo", false)
        set(value) = prefs.edit().putBoolean("live_photo", value).apply()

    var hdrQualityEnabled: Boolean
        get() = prefs.getBoolean("hdr_quality", true)
        set(value) = prefs.edit().putBoolean("hdr_quality", value).apply()

    var gridMode: Int // 0=Off, 1=3x3, 2=Golden, 3=Crosshair
        get() = prefs.getInt("grid_mode", 1)
        set(value) = prefs.edit().putInt("grid_mode", value).apply()

    var levelerEnabled: Boolean
        get() = prefs.getBoolean("leveler_enabled", true)
        set(value) = prefs.edit().putBoolean("leveler_enabled", value).apply()

    var shutterSoundEnabled: Boolean
        get() = prefs.getBoolean("shutter_sound", true)
        set(value) = prefs.edit().putBoolean("shutter_sound", value).apply()

    var mirrorSelfie: Boolean
        get() = prefs.getBoolean("mirror_selfie", true)
        set(value) = prefs.edit().putBoolean("mirror_selfie", value).apply()

    var timerSeconds: Int // 0, 3, 5, 10
        get() = prefs.getInt("timer_sec", 0)
        set(value) = prefs.edit().putInt("timer_sec", value).apply()

    var flashMode: Int // 0=Off, 1=Auto, 2=On, 3=Torch
        get() = prefs.getInt("flash_mode", 0)
        set(value) = prefs.edit().putInt("flash_mode", value).apply()
}
