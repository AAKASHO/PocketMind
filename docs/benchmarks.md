# Benchmarks

Only numbers measured with the app's Benchmark screen (method `bench-prompt-v1`, design §9) on a
named device go here, pasted from the screen's CSV export with the date. Nothing is estimated.

## Android: Xiaomi 22041219PI (POCO M4 5G), MediaTek MT6833, Android 14

Measured 2026-12-11 with the Benchmark screen, method `bench-prompt-v1` (fixed 330-token prompt, 128 generated
tokens, greedy, model reloaded for each of 3 runs, medians shown). App 0.1.0, llama.cpp b13013 (489b744), context 2048,
CPU only (0 GPU layers), 5597 MB RAM. Raw per-run values are in the saved rows' notes.

**Conditions:** the phone was **plugged in over USB and charging** (the screen text says to run unplugged; it was kept
connected so it could be driven over adb). Battery temperature rose from 25.8 to 33.7 °C during the 10 runs
(readings from the battery sensor, not the chip). Single session, so a different order or a cooler start could change
the later runs.

| Model | Threads | Load (ms) | First token (ms) | Prompt (tok/s) | Generation (tok/s) | Peak RSS (MB) | Battery |
|---|---|---|---|---|---|---|---|
| Qwen2.5 0.5B Q4_0 | 1 | 885 | 3836 | 86.0 | 20.2 | 1295 | 25.8 °C |
| Qwen2.5 0.5B Q4_0 | 2 | 902 | 2272 | 145.3 | 20.1 | 1014 | 26.4 °C |
| Qwen2.5 0.5B Q4_0 | 4 | 897 | 2067 | 159.8 | 21.2 | 989 | 27.1 °C |
| Qwen2.5 0.5B Q4_0 | 6 | 906 | 1898 | 174.1 | 19.0 | 1361 | 27.1 °C |
| Qwen2.5 0.5B Q4_0 | 8 | 903 | 2078 | 158.9 | 7.3 | 1039 | 28.1 °C |
| Qwen2.5 1.5B Q4_0 | 1 | 1512 | 12784 | 25.8 | 7.6 | 2215 | 29.0 °C |
| Qwen2.5 1.5B Q4_0 | 2 | 1873 | 7323 | 45.1 | 8.4 | 2302 | 29.7 °C |
| Qwen2.5 1.5B Q4_0 | 4 | 2030 | 6497 | 50.8 | 8.3 | 3032 | 31.4 °C |
| Qwen2.5 1.5B Q4_0 | 6 | 2150 | 5801 | 56.9 | 7.8 | 2664 | 32.2 °C |
| Qwen2.5 1.5B Q4_0 | 8 | 2114 | 6845 | 48.2 | 3.3 | 2876 | 33.7 °C |

**What the table shows (this phone only):**
- Generation speed is about the same from 2 to 6 threads (about 20 tok/s for 0.5B, about 8 tok/s for 1.5B) and drops sharply at 8 threads (7.3 and 3.3 tok/s).
- Prompt processing is fastest at 6 threads for both models. 4 threads is close behind and generates slightly faster, so 4 is a reasonable default.
- The 1.5B model took about 6.5 s to the first token on this prompt at 4 threads, against about 2.1 s for 0.5B.
- Not measured: Q4_K_M quantisations, the Unisoc T7250 phone, an unplugged run, and repeat sessions.

## Android: Unisoc T7250 (25028PC03I)

Not measured yet.

## iOS: owner's iPhone

Not measured yet (plan T8, needs Xcode).
