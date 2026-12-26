package com.tiantong.spark.shell

import com.tiantong.spark.app.ui.v2.nav.Page
import com.tiantong.spark.app.ui.v2.nav.PageFactoryRegistry
import com.tiantong.spark.app.ui.v2.screen.PetScreen

object FlavorBridge {
    fun installUi() {
        PageFactoryRegistry.register(Page.PET) { PetScreen(it) }
    }
}
