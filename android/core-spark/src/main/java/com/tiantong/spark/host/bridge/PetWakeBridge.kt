package com.tiantong.spark.host.bridge

import android.content.Context
import com.tiantong.spark.app.config.PetBonusTrigger

interface PetWakeHandler {
    fun collect(context: Context, trigger: PetBonusTrigger, day: String, alive: () -> Boolean): PetWakeResult?
    fun rosterChanged(context: Context)
}

data class PetWakeResult(val message: String, val ok: Boolean, val partial: Boolean = false)

object PetWakeBridge {
    @Volatile var handler: PetWakeHandler? = null
}
