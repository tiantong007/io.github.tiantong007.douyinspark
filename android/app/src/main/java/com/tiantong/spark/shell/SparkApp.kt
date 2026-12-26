package com.tiantong.spark.shell

import android.app.Application
import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.app.provider.ConfigContract

class SparkApp : Application() {

    override fun onCreate() {
        super.onCreate()
        ConfigContract.install(packageName)
        FlavorBridge.installUi()
        ConfigClient.touchHost(this, System.currentTimeMillis())
    }
}
