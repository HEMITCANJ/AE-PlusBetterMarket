package app.aemu

import android.app.Application
import app.aemu.core.AppLog
import app.aemu.core.Keeper

class AemuApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLog.install(this)
        Keeper.ensureChannel(this)
    }
}
