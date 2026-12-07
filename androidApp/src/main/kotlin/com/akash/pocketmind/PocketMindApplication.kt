package com.akash.pocketmind

import android.app.Application
import com.akash.pocketmind.sharedapp.startPocketMind

class PocketMindApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        startPocketMind(this)
    }
}
