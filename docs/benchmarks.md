# Benchmarks

Only numbers measured with the app's Benchmark screen (method `bench-prompt-v1`, design §9) on a
named device go here, pasted from the screen's CSV export with the date. Nothing is estimated.

## Android: Unisoc T7250 (25028PC03I), Android 15

Not measured yet (week-1 gate, plan T5). Steps:
1. Connect the phone, install the debug app, download Qwen2.5 0.5B Q4_0 / Q4_K_M and 1.5B Q4_0 / Q4_K_M on the Models screen.
2. Benchmark screen → pick a model → **Thread sweep** (1, 2, 4, 6, 8; 3 runs each). Phone unplugged, screen on.
3. Export CSV and paste it below with the date and battery temperature note.
4. Decide defaults (BUILD-NOTES): default model, quant, threads.

## iOS: owner's iPhone

Not measured yet (plan T8, needs Xcode).
