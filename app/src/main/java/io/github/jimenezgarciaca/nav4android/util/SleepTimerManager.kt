package io.github.jimenezgarciaca.nav4android.util

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Player
import io.github.jimenezgarciaca.nav4android.App

/**
 * Singleton that manages a sleep timer countdown.
 *
 * Rotation survival: the timer survives fragment recreation (e.g. rotation) because it lives in a
 * singleton. Callers reconnect their tick/expiry logic by calling [setTickListener] on resume and
 * clearing it on stop.
 *
 * Process-death survival: [startTimer] and [startEndOfTrack] persist their state to
 * [SharedPreferences] via [App.getInstance]. When Android kills the process and the singleton is
 * re-created, the constructor restores whatever was saved and, for a countdown timer, resumes the
 * in-process tick loop from the correct wall-clock end time.
 *
 * End-of-track mode: [startEndOfTrack] arms a one-shot stop. Once armed, [armEndOfTrackFadePoller]
 * polls playback position and triggers a fade-out when the track is about to end.
 *
 * Fade-out: [startFadeOutThenPause] and [armEndOfTrackFadePoller] live here (not in
 * BaseMediaService) so that all sleep-timer logic is consolidated in one place and
 * BaseMediaService stays free of auxiliary sleep-timer state.
 */
class SleepTimerManager private constructor() {

    fun interface TickListener {
        /**
         * Called on the main thread every second while a countdown is active (expired=false), once
         * more when the countdown reaches zero (expired=true), and once when end-of-track fires
         * (expired=true).
         */
        fun onTick(expired: Boolean)
    }

    /**
     * Listener registered by BaseMediaService to drive the fade-out and pause actions from the
     * service process. Receives the same expired signal as [TickListener] but is kept separate so
     * UI concerns (tick label refresh) and playback actions (fade, pause) are decoupled.
     */
    interface ServiceActionListener {
        /** Called every second for countdown updates, and with expired=true when the timer fires. */
        fun onTick(expired: Boolean)

        /**
         * Called immediately when end-of-track mode is armed, so the service can call
         * [armEndOfTrackFadePoller] against the live player.
         */
        fun onEndOfTrackArmed()
    }

    private val handler = Handler(Looper.getMainLooper())
    private var scheduledTick: Runnable? = null

    /** Set to true to abort an in-progress fade (e.g. track transition fired early). */
    @Volatile
    private var abortCurrentFade = false

    private var endOfTrackPoller: Runnable? = null

    private var endTimeMs = 0L
    private var active = false
    private var endOfTrack = false

    private var tickListener: TickListener? = null
    private var serviceActionListener: ServiceActionListener? = null

    init {
        restoreFromPreferences()
    }

    // -------------------------------------------------------------------------
    // Public API
    // -------------------------------------------------------------------------

    /** Start (or restart) the timer for the given number of minutes. */
    fun startTimer(minutes: Int) {
        cancelInternal(false)
        endOfTrack = false
        endTimeMs = System.currentTimeMillis() + minutes.toLong() * 60 * 1000
        active = true
        persistState()
        scheduleNextTick()
    }

    /** Arm "stop after this song" mode. */
    fun startEndOfTrack() {
        cancelInternal(false)
        endOfTrack = true
        active = true
        endTimeMs = 0
        persistState()
        // Notify immediately so the UI can reflect the active state.
        tickListener?.onTick(false)
        serviceActionListener?.onEndOfTrackArmed()
    }

    /**
     * Cancel the timer and notify the listener so the UI resets.
     * Safe to call even when no timer is running.
     */
    fun cancelTimer() {
        cancelInternal(true)
    }

    /** Whether a countdown or end-of-track timer is currently armed. */
    val isActive: Boolean
        get() = active

    /** Whether the active timer is in end-of-track (not countdown) mode. */
    val isEndOfTrack: Boolean
        get() = endOfTrack

    /**
     * Remaining countdown time formatted as "MM:SS".
     * Returns an empty string when inactive or in end-of-track mode.
     */
    val remainingFormatted: String
        get() {
            if (!active || endOfTrack) return ""
            val ms = remainingMs()
            val minutes = ms / 60_000
            val seconds = (ms % 60_000) / 1000
            return String.format("%d:%02d", minutes, seconds)
        }

    /**
     * Attach or detach the service-side action listener.
     * Pass null when the service is destroyed.
     */
    fun setServiceActionListener(listener: ServiceActionListener?) {
        serviceActionListener = listener
    }

    /**
     * Attach a listener that receives ticks and the expiry event.
     * Pass null to disconnect (do this in onStop to avoid leaks).
     * Immediately fires [TickListener.onTick] with the current state so the UI can sync right away.
     */
    fun setTickListener(listener: TickListener?) {
        tickListener = listener
        listener?.onTick(false)
    }

    // -------------------------------------------------------------------------
    // Fade-out and end-of-track polling
    // -------------------------------------------------------------------------

    /**
     * Gradually lowers the player volume to zero over [FADE_DURATION_MS], then pauses and restores
     * full volume. Respects [abortCurrentFade].
     */
    fun startFadeOutThenPause(player: Player) {
        val stepMs = FADE_DURATION_MS / FADE_STEPS
        val decrement = 1f / FADE_STEPS
        var volume = 1f

        abortCurrentFade = false

        val fadeStep = object : Runnable {
            override fun run() {
                if (abortCurrentFade) {
                    player.volume = 1f
                    return
                }
                volume = maxOf(0f, volume - decrement)
                player.volume = volume
                if (volume > 0f) {
                    handler.postDelayed(this, stepMs)
                } else {
                    // Fade complete — cancel the timer and pause.
                    cancelTimer()
                    player.pause()
                    handler.postDelayed({ player.volume = 1f }, 300)
                }
            }
        }
        handler.post(fadeStep)
    }

    /**
     * Polls playback position while end-of-track is armed. Kicks off [startFadeOutThenPause] when
     * [FADE_DURATION_MS] or fewer milliseconds remain on the current track.
     */
    fun armEndOfTrackFadePoller(player: Player) {
        stopEndOfTrackPoller()
        abortCurrentFade = false

        val poller = object : Runnable {
            var fadeStarted = false

            override fun run() {
                if (!isEndOfTrack) return
                if (fadeStarted) return

                val duration = player.duration
                val position = player.currentPosition

                var next = 500L
                if (duration > 0 && duration != C.TIME_UNSET) {
                    val remaining = duration - position
                    if (remaining in 1..FADE_DURATION_MS) {
                        fadeStarted = true
                        startFadeOutThenPause(player)
                        return
                    }
                    // Antes miraba cada 500 ms hasta el final, también en pausa: dos despertares
                    // por segundo durante horas. Ahora espera hasta cerca del fundido (como mucho
                    // 15 s, por si cambia la velocidad o se salta) y, en pausa, cada 5 s.
                    next = if (!player.isPlaying) {
                        5_000L
                    } else {
                        val speed = maxOf(0.25f, player.playbackParameters.speed)
                        val untilFade = ((remaining - FADE_DURATION_MS) / speed).toLong()
                        maxOf(500L, minOf(15_000L, untilFade))
                    }
                }
                handler.postDelayed(this, next)
            }
        }
        endOfTrackPoller = poller
        handler.post(poller)
    }

    /** Cancels any running end-of-track position poller. */
    fun stopEndOfTrackPoller() {
        endOfTrackPoller?.let { handler.removeCallbacks(it) }
        endOfTrackPoller = null
    }

    // -------------------------------------------------------------------------
    // Internal helpers
    // -------------------------------------------------------------------------

    private fun remainingMs(): Long {
        if (!active || endOfTrack) return 0
        return maxOf(0L, endTimeMs - System.currentTimeMillis())
    }

    private fun cancelInternal(notifyListener: Boolean) {
        active = false
        endOfTrack = false
        endTimeMs = 0
        abortCurrentFade = true
        scheduledTick?.let { handler.removeCallbacks(it) }
        scheduledTick = null
        stopEndOfTrackPoller()
        clearPersistedState()
        if (notifyListener) {
            // expired=false: player keeps playing after a manual cancel.
            tickListener?.onTick(false)
        }
    }

    private fun scheduleNextTick() {
        val tick = Runnable {
            if (!active || endOfTrack) return@Runnable

            val remaining = remainingMs()
            if (remaining <= 0) {
                active = false
                scheduledTick = null
                clearPersistedState()
                tickListener?.onTick(true)
                serviceActionListener?.onTick(true)
            } else {
                tickListener?.onTick(false)
                serviceActionListener?.onTick(false)
                scheduleNextTick()
            }
        }
        scheduledTick = tick
        handler.postDelayed(tick, 1000)
    }

    // -------------------------------------------------------------------------
    // Persistence (process-death survival)
    // -------------------------------------------------------------------------

    private fun persistState() {
        val prefs = prefs() ?: return
        prefs.edit()
            .putLong(PREF_END_TIME_MS, endTimeMs)
            .putBoolean(PREF_END_OF_TRACK, endOfTrack)
            .apply()
    }

    private fun clearPersistedState() {
        val prefs = prefs() ?: return
        prefs.edit()
            .remove(PREF_END_TIME_MS)
            .remove(PREF_END_OF_TRACK)
            .apply()
    }

    /**
     * Called once from the constructor. Restores any timer that was active before the process was
     * killed and resumes the countdown if necessary.
     */
    private fun restoreFromPreferences() {
        val prefs = prefs() ?: return

        val savedEndOfTrack = prefs.getBoolean(PREF_END_OF_TRACK, false)
        val savedEndTime = prefs.getLong(PREF_END_TIME_MS, 0)

        if (savedEndOfTrack) {
            // Restore end-of-track mode — no ticking, just re-arm the flag.
            endOfTrack = true
            active = true
        } else if (savedEndTime > System.currentTimeMillis()) {
            // Restore countdown: the end time is still in the future.
            endTimeMs = savedEndTime
            active = true
            scheduleNextTick()
        } else {
            // Stale data (e.g. timer expired while process was dead).
            clearPersistedState()
        }
    }

    private fun prefs(): SharedPreferences? = try {
        App.getInstance().preferences
    } catch (e: Exception) {
        null
    }

    companion object {
        // SharedPreferences keys
        private const val PREF_END_TIME_MS = "sleep_timer_end_time_ms"
        private const val PREF_END_OF_TRACK = "sleep_timer_end_of_track"

        /** Duration of the volume fade-out in milliseconds. */
        private const val FADE_DURATION_MS = 10_000L

        /** Number of discrete volume steps during the fade. */
        private const val FADE_STEPS = 40

        private var instance: SleepTimerManager? = null

        @JvmStatic
        fun getInstance(): SleepTimerManager = instance ?: SleepTimerManager().also { instance = it }
    }
}
