package com.tiantong.spark.app.ui.v2.nav

import android.app.Activity
import android.content.Context
import com.tiantong.spark.app.ui.v2.state.AppState

interface Shell {

    val activity: Activity

    val context: Context

    val state: AppState

    fun go(page: Page)

    fun openEditor(conversationId: String? = null, templateId: String? = null)

    fun sendNow(ids: List<String>)

    fun refreshFromHost()

    fun onSelectionChanged()

    fun rebuild()

    fun say(message: CharSequence)
}
