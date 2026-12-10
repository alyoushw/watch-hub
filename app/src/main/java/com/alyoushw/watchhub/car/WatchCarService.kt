package com.alyoushw.watchhub.car

import android.content.Intent
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator

/**
 * Watch Hub on the car screen (Android Auto). Installed from outside the Play Store, so every Android Auto host is
 * accepted; the owner turns on «unknown sources» in Android Auto's developer settings once. The car screen shows
 * Android Auto's own list templates, and the video plays on the full-screen surface Android Auto gives a map app.
 */
class WatchCarService : CarAppService() {
    override fun createHostValidator(): HostValidator = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR

    override fun onCreateSession(): Session = object : Session() {
        override fun onCreateScreen(intent: Intent): Screen = CarSurfaceScreen(carContext)
    }
}
