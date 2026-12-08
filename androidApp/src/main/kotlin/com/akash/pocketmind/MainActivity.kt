package com.akash.pocketmind

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.akash.pocketmind.sharedapp.App
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (BuildConfig.DEBUG && intent.getBooleanExtra("run_chat_test", false)) {
            lifecycleScope.launch { ChatSmokeTest.run() }
        }
        setContent {
            Scaffold { padding ->
                Box(Modifier.padding(padding)) {
                    App()
                    if (BuildConfig.DEBUG) {
                        var running by remember { mutableStateOf(false) }
                        ExtendedFloatingActionButton(
                            text = { Text(if (running) "Running smoke test…" else "Native smoke test") },
                            icon = {},
                            onClick = {
                                if (!running) {
                                    running = true
                                    lifecycleScope.launch {
                                        SmokeTest.runAll(filesDir)
                                        running = false
                                    }
                                }
                            },
                            modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
                        )
                    }
                }
            }
        }
    }
}
