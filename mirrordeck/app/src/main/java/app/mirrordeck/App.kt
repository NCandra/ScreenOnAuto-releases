package app.mirrordeck

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Diary.init(this)
        Mirror.init(this)
    }
}
