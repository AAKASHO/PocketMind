package com.akash.pocketmind.coredatabase

import android.content.Context
import androidx.room.Room

fun androidDatabase(context: Context, name: String = "pocketmind.db"): PocketMindDatabase {
    val app = context.applicationContext
    return Room.databaseBuilder<PocketMindDatabase>(app, app.getDatabasePath(name).absolutePath).configure()
}
