package com.ipvio.stream

import android.content.Context
import android.os.Handler
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink

/**
 * Software audio decoder (FFmpeg): plays audio formats like AC3, E-AC3, DTS or TrueHD even when the device cannot
 * decode them itself – typical with Bluetooth headphones (AirPods), where there is no passthrough output to the receiver.
 * Stays as before if the library is missing or does not match the Media3 version: the test creates the
 * decoder once on trial before it is switched on and catches every error (no crash during playback).
 */
object SoftAudio {
    @Volatile private var checked = false
    @Volatile private var ok = false

    /**
     * The check loads the large FFmpeg library: done once in the background shortly after start ([warmUp]).
     * On a Fire TV it took over 4 s on the main thread when the first player opened (Android "app not responding").
     */
    fun warmUp(ctx: Context) {
        val app = ctx.applicationContext
        Thread({ runCatching { available(app) } }, "SoftAudioCheck").apply { priority = Thread.MIN_PRIORITY }.start()
    }

    /** FFmpeg decoder checked and working (never waits for the check). */
    fun isReady(): Boolean = checked && ok

    @Synchronized
    fun available(ctx: Context): Boolean {
        if (checked) return ok
        ok = try {
            val c = Class.forName("androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer")
                .getConstructor(Handler::class.java, AudioRendererEventListener::class.java, AudioSink::class.java)
            c.newInstance(null, null, DefaultAudioSink.Builder(ctx.applicationContext).build())
            true
        } catch (t: Throwable) {
            false
        }
        checked = true
        return ok
    }

    /** Never waits: until the background check is done the player starts without the extra decoder (device audio). */
    fun factory(ctx: Context): DefaultRenderersFactory =
        // The decoded sound also goes to SpeechTap (automatic subtitle sync, only while a sync is wanted) and IntroTap
        // (intro fingerprint, the first minutes of an episode)
        object : DefaultRenderersFactory(ctx) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): androidx.media3.exoplayer.audio.AudioSink? =
                DecodeForSyncSink(
                    androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioProcessors(arrayOf(androidx.media3.exoplayer.audio.TeeAudioProcessor(AudioTaps)))
                        .build()
                )
        }
            .setExtensionRendererMode(if (checked && ok) DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON else DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
            .setEnableDecoderFallback(true)
}

/**
 * Automatic subtitle sync needs to hear the voices, but Dolby sound passed straight to the TV is never decoded by the
 * app. While [wanted] is on (online subtitles being lined up for this video), the sink says it cannot take Dolby/DTS
 * as is, so the player decodes it itself (device decoder or FFmpeg) and the sound reaches SpeechTap. Applies from the
 * next time the stream opens (adding subtitles reopens it). Only when FFmpeg is there, so every format still plays.
 */
object SyncAudio {
    @Volatile var wanted = false
}

class DecodeForSyncSink(sink: AudioSink) : androidx.media3.exoplayer.audio.ForwardingAudioSink(sink) {
    private fun refuse(format: androidx.media3.common.Format): Boolean =
        SyncAudio.wanted && SoftAudio.isReady() &&
            format.sampleMimeType != androidx.media3.common.MimeTypes.AUDIO_RAW
    override fun supportsFormat(format: androidx.media3.common.Format): Boolean =
        if (refuse(format)) false else super.supportsFormat(format)
    override fun getFormatSupport(format: androidx.media3.common.Format): Int =
        if (refuse(format)) AudioSink.SINK_FORMAT_UNSUPPORTED else super.getFormatSupport(format)
}
