package io.github.wuttttta.maptimeline

import android.app.Application
import android.preference.PreferenceManager
import org.osmdroid.config.Configuration

class MapTimelineApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // osmdroid requires a user agent (tile servers block the default one) and a cache location.
        Configuration.getInstance().load(this, PreferenceManager.getDefaultSharedPreferences(this))
        Configuration.getInstance().userAgentValue = packageName
    }
}
