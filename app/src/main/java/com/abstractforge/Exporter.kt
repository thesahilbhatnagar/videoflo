package com.abstractforge

import android.content.ContentValues
import android.content.Context
import android.media.*
import android.net.Uri
import android.opengl.*
import android.os.PowerManager
import android.provider.MediaStore
import android.view.Surface

class TooHot : Exception("Device is too hot")

private class Egl(surface: Surface) {
    private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val context: EGLContext
    private val target: EGLSurface
    init {
        val v = IntArray(2)
        check(EGL14.eglInitialize(display, v, 0, v, 1)) { "EGL initialization failed" }
        val configs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        val attrs = intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR, 0x3142 /* recordable */, 1, EGL14.EGL_NONE)
        check(EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, n, 0) && n[0] > 0) { "No EGL config" }
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        target = EGL14.eglCreateWindowSurface(display, configs[0], surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(display, target, target, context)) { "EGL make current failed" }
    }
    fun swap(ns: Long) {
        EGLExt.eglPresentationTimeANDROID(display, target, ns)
        check(EGL14.eglSwapBuffers(display, target)) { "EGL swap failed" }
    }
    fun release() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, target)
        EGL14.eglDestroyContext(display, context)
    }
}

object Exporter {
    fun size(aspect: Int, short: Int): Pair<Int, Int> {
        val long = short * 16 / 9 / 16 * 16
        return when (aspect) { 0 -> short to long; 1 -> long to short; else -> short to short }
    }

    /** Blocking; call off the main thread. */
    fun export(ctx: Context, p: Params, w: Int, h: Int, fps: Int, seconds: Int, name: String,
               cancelled: () -> Boolean, progress: (Float) -> Unit): Uri {
        val power = ctx.getSystemService(PowerManager::class.java)
        val resolver = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/AbstractForge/")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Cannot create video file")
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var surface: Surface? = null
        var egl: Egl? = null
        var success = false
        try {
            resolver.openFileDescriptor(uri, "rw")!!.use { fd ->
                val format = MediaFormat.createVideoFormat("video/avc", w, h).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    setInteger(MediaFormat.KEY_BIT_RATE, (w * h * fps * 0.18f).toInt())
                    setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                }
                val c = MediaCodec.createEncoderByType("video/avc").also { codec = it }
                c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                val s = c.createInputSurface().also { surface = it }
                c.start()
                val g = Egl(s).also { egl = it }
                val scene = Scene()
                val m = MediaMuxer(fd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }
                val info = MediaCodec.BufferInfo()
                var track = -1
                fun drain(end: Boolean) {
                    var idle = 0
                    while (true) {
                        val i = c.dequeueOutputBuffer(info, 10_000)
                        if (i == MediaCodec.INFO_TRY_AGAIN_LATER) {
                            if (!end) return
                            check(++idle < 500) { "Encoder timed out" }
                        } else if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            track = m.addTrack(c.outputFormat)
                            m.start()
                        } else if (i >= 0) {
                            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                            if (info.size > 0) m.writeSampleData(track, c.getOutputBuffer(i)!!, info)
                            c.releaseOutputBuffer(i, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                        }
                    }
                }
                val total = fps * seconds
                for (f in 0 until total) {
                    if (cancelled()) error("Export cancelled")
                    if (power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) throw TooHot()
                    drain(false)
                    scene.draw(p, w, h, f.toFloat() / fps)
                    g.swap(f * 1_000_000_000L / fps)
                    if (f % 5 == 0) progress(f.toFloat() / total)
                }
                c.signalEndOfInputStream()
                drain(true)
                m.stop()
                success = true
            }
        } finally {
            runCatching { egl?.release() }
            runCatching { codec?.release() }
            runCatching { surface?.release() }
            runCatching { muxer?.release() }
            if (!success) resolver.delete(uri, null, null)
        }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        return uri
    }
}
