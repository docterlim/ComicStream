package com.comicstream.app

import android.app.Application
import com.comicstream.app.data.local.AppStorage

class ComicStreamApp : Application() {
    lateinit var storage: AppStorage
        private set

    override fun onCreate() {
        super.onCreate()
        storage = AppStorage(this)
    }
}
