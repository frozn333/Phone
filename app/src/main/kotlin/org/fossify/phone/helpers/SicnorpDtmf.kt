package org.fossify.phone.helpers

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telecom.Call
import android.telecom.VideoProfile
import org.fossify.phone.extensions.audioManager
import org.fossify.phone.extensions.getStateCompat

/**
 * Answers a ringing call with the microphone muted, waits for it to become active,
 * plays random DTMF tones for [TOTAL_DURATION_MS] and hangs up.
 * Runs independently of any activity and cleans up if the call ends early.
 */
object SicnorpDtmf {
    private const val TOTAL_DURATION_MS = 5000L
    private const val TONE_LENGTH_MS = 200L
    private const val TONE_GAP_MS = 80L
    private const val TONES = "0123456789*#"

    private val handler = Handler(Looper.getMainLooper())
    private var call: Call? = null
    private var isToneOn = false
    private var didMute = false
    private var isSequenceScheduled = false
    private val TOKEN_TONES = Any()

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            when (state) {
                Call.STATE_ACTIVE -> startTones()
                Call.STATE_DISCONNECTING, Call.STATE_DISCONNECTED -> cleanup()
            }
        }
    }

    fun start(target: Call) {
        if (call != null || target.getStateCompat() != Call.STATE_RINGING) {
            return
        }

        call = target
        target.registerCallback(callback)
        target.answer(VideoProfile.STATE_AUDIO_ONLY)
        setMuted(true)
    }

    private fun startTones() {
        val current = call ?: return
        if (isSequenceScheduled) {
            return
        }

        isSequenceScheduled = true

        // schedule the whole sequence up front, every message shares one token so cleanup() can drop them all
        val cycleMs = TONE_LENGTH_MS + TONE_GAP_MS
        var offset = 0L
        while (offset + TONE_LENGTH_MS <= TOTAL_DURATION_MS) {
            val tone = TONES.random()
            handler.postAtTime({ playTone(current, tone) }, TOKEN_TONES, now() + offset)
            handler.postAtTime({ stopTone(current) }, TOKEN_TONES, now() + offset + TONE_LENGTH_MS)
            offset += cycleMs
        }

        handler.postAtTime({ hangUp(current) }, TOKEN_TONES, now() + TOTAL_DURATION_MS)
    }

    private fun now() = SystemClock.uptimeMillis()

    private fun playTone(target: Call, tone: Char) {
        isToneOn = true
        target.playDtmfTone(tone)
    }

    private fun stopTone(target: Call) {
        isToneOn = false
        target.stopDtmfTone()
    }

    private fun hangUp(target: Call) {
        stopToneIfPlaying()
        target.disconnect()
        cleanup()
    }

    private fun stopToneIfPlaying() {
        val current = call ?: return
        if (isToneOn) {
            try {
                current.stopDtmfTone()
            } catch (ignored: Exception) {
            }
            isToneOn = false
        }
    }

    private fun cleanup() {
        val current = call ?: return
        handler.removeCallbacksAndMessages(TOKEN_TONES)
        stopToneIfPlaying()
        current.unregisterCallback(callback)
        call = null
        isSequenceScheduled = false
        setMuted(false)
    }

    private fun setMuted(mute: Boolean) {
        val service = CallManager.inCallService ?: return
        if (!mute && !didMute) {
            return
        }

        didMute = mute
        try {
            service.audioManager.isMicrophoneMute = mute
            service.setMuted(mute)
        } catch (ignored: Exception) {
        }
    }

}
