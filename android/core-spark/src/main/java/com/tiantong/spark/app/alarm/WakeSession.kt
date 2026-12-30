package com.tiantong.spark.app.alarm

import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import com.tiantong.spark.app.config.ConfigStore

internal data class WakeSession(val id: Long, val kind: WakeKind) {
    @Volatile var phase = WakePhase.WAITING
        private set
    @Volatile var message = ""
        private set
    @Volatile var changed = SystemClock.elapsedRealtime()
        private set
    val complete get() = phase in setOf(WakePhase.DONE, WakePhase.PARTIAL, WakePhase.FAILED, WakePhase.SKIPPED)

    companion object {
        @Volatile var current: WakeSession? = null
            private set
        private var lastId = 0L
        private var suppressUntil = 0L
        private var petUntil = 0L

        @Synchronized fun begin(kind: WakeKind): WakeSession? {
            if (current != null) return null
            lastId = maxOf(lastId + 1, System.currentTimeMillis())
            return WakeSession(lastId, kind).also { current = it }
        }

        @Synchronized fun restart(old: WakeSession, expected: WakePhase): WakeSession? {
            if (current !== old || old.phase != expected || old.phase !in setOf(WakePhase.WAITING, WakePhase.PROBING, WakePhase.IM_TIMEOUT)) return null
            current = null
            return begin(old.kind)
        }

        @Synchronized fun close(run: WakeSession) {
            if (current !== run) return
            if (run.kind == WakeKind.TEST) suppressUntil = SystemClock.elapsedRealtime() + 30_000L
            if (run.kind.pet) petUntil = SystemClock.elapsedRealtime() + 30_000L
            current = null
        }

        @Synchronized fun exchange(context: Context, phase: String?, extras: Bundle?): Bundle {
            val run = current
            val response = Bundle()
            val petWake = run?.kind?.pet == true || SystemClock.elapsedRealtime() < petUntil
            response.putBoolean("petWake", petWake)
            response.putBoolean("suppress", petWake || SystemClock.elapsedRealtime() < suppressUntil)
            if (run == null) return response
            response.putLong("id", run.id)
            response.putString("kind", run.kind.name)
            if (phase == null) return response
            if (extras?.getLong("id") != run.id) return response
            val next = WakePhase.valueOf(phase)
            if (!WakePolicy.transition(run.phase, next)) return response
            if (next == WakePhase.SENDING) {
                val config = ConfigStore.load(context)
                if (!WakePolicy.allowSending(run.kind, config.enabled, config.alarmHour,
                        config.inSendWindow(), config.retryEnabled)) return response
            }
            run.message = extras.getString("message").orEmpty().take(180)
            run.changed = SystemClock.elapsedRealtime()
            run.phase = next
            response.putBoolean("ok", true)
            return response
        }
    }
}
