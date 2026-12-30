package com.tiantong.spark.app.alarm

internal enum class WakeKind {
    DAILY, RETRY, TEST, CATCH_UP, PET, PET_LAST;
    val pet get() = this == PET || this == PET_LAST
}
internal enum class WakePhase { WAITING, PROBING, IM_TIMEOUT, READY, SENDING, DONE, PARTIAL, FAILED, SKIPPED }
internal enum class WakeAction { WAIT, RESTART, DEFER, FINISH }

internal data class DeviceState(val locked: Boolean, val interactive: Boolean) {
    val label: String get() = when {
        !locked -> if (interactive) "已解锁" else "息屏未锁定"
        interactive -> "亮屏锁定"
        else -> "息屏锁定"
    }
}

internal object WakePolicy {
    const val NO_REPLY = 20_000L
    const val IM_TIMEOUT = 75_000L
    const val RETRY_DELAY = 5 * 60_000L

    fun active(enabled: Boolean, hour: Int) = enabled && hour in 0..23

    fun jobId(kind: WakeKind) = when (kind) {
        WakeKind.DAILY, WakeKind.CATCH_UP -> 0x5A21
        WakeKind.RETRY -> 0x5A22
        WakeKind.TEST -> 0x5A23
        WakeKind.PET -> 0x5A24
        WakeKind.PET_LAST -> 0x5A25
    }

    fun allowSending(kind: WakeKind, enabled: Boolean, hour: Int, inWindow: Boolean, retryEnabled: Boolean) =
        !kind.pet && kind != WakeKind.TEST && active(enabled, hour) && inWindow && (kind != WakeKind.RETRY || retryEnabled)

    fun canRestart(mode: String, kind: WakeKind, locked: Boolean, tookOver: Boolean, used: Boolean) =
        mode in setOf("auto", "root", "enhanced") && kind != WakeKind.TEST && locked && !tookOver && !used

    fun decide(phase: WakePhase, elapsed: Long, restart: Boolean): WakeAction = when (phase) {
        WakePhase.DONE, WakePhase.PARTIAL, WakePhase.FAILED, WakePhase.SKIPPED -> WakeAction.FINISH
        WakePhase.IM_TIMEOUT -> if (restart) WakeAction.RESTART else WakeAction.DEFER
        WakePhase.SENDING, WakePhase.READY -> WakeAction.WAIT
        WakePhase.WAITING, WakePhase.PROBING -> when {
            elapsed < (if (phase == WakePhase.WAITING) NO_REPLY else IM_TIMEOUT) -> WakeAction.WAIT
            restart -> WakeAction.RESTART
            else -> WakeAction.DEFER
        }
    }

    fun mayClose(launched: Boolean, tookOver: Boolean, locked: Boolean, action: String, finished: Boolean) =
        launched && !tookOver && locked && action != "keep" && finished

    fun canCatchUp(due: Long, now: Long, window: Long, handled: Long, completed: Long): Boolean =
        due > 0 && now > due && now - due <= window && handled < due && completed < due

    fun transition(old: WakePhase, next: WakePhase): Boolean = when (old) {
        WakePhase.WAITING -> next == WakePhase.PROBING || next == WakePhase.SKIPPED
        WakePhase.PROBING -> next in setOf(WakePhase.READY, WakePhase.IM_TIMEOUT, WakePhase.FAILED, WakePhase.SKIPPED)
        WakePhase.READY -> next in setOf(WakePhase.SENDING, WakePhase.DONE, WakePhase.PARTIAL, WakePhase.FAILED, WakePhase.SKIPPED)
        WakePhase.SENDING -> next in setOf(WakePhase.DONE, WakePhase.PARTIAL, WakePhase.FAILED)
        else -> false
    }
}
