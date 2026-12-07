package com.akash.pocketmind.coredatabase

import androidx.room.Room

/** iOS: database file in Application Support (path from IosAppPaths), same bundled SQLite as Android. */
fun iosDatabase(path: String): PocketMindDatabase =
    Room.databaseBuilder<PocketMindDatabase>(name = path, factory = { PocketMindDatabaseConstructor.initialize() }).configure()
