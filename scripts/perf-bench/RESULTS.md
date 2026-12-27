# Say It .13 vs .14 benchmark — 2026-12-27/28 KST

- Baseline: `dbb512f10984248ae620dc90caa1a28a63d04bc3`, 0.6.8-voice-lab.13
- Candidate: `518b3cadc3297a41674eda76def9e5ccc3696589`, 0.6.8-voice-lab.14
- [Voice replay run](https://github.com/darkkyoung/Minecraft_Say_it/actions/runs/52125479175) and [game run](https://github.com/darkkyoung/Minecraft_Say_it/actions/runs/52126209786).
- Both game pairs reached PERF_COMPLETE and Gradle BUILD SUCCESSFUL. The game workflow's summary-only shell step failed; raw job logs retained all measurements. The benchmark branch fixes that summary and the first attempt's Fabric API compilation errors. No production branch or release was modified.

## Method

Each MC target ran both commits sequentially (old first) on the same Ubuntu runner, Java 25, Fabric/Loom, Vulkan Mesa llvmpipe software rendering, Xvfb 1920x1080 display, render distance 6, simulation distance 5, VSync off, frame cap 260. Runner CPUs differed between MC targets (26.4 Intel Xeon Platinum 8573C; 26.4.1 AMD EPYC 9V74); compare only within each target. All four runs used a live production Microphone worker with verified hybrid Vosk+SenseVoice and private silent virtual capture. Server is integrated, not a populated dedicated multiplayer server. Each phase samples 200 server ticks. FPS uses HUD render extraction intervals, not a physical display measurement. RSS measures the full Minecraft Java process including native inference, not mod-only RAM. MSPT uses Fabric start/end server tick event duration. Dense was 36,864 gold blocks, 64-cube range, drops off; 20 normal item-only requests and 240 burst item-only requests (empty target inventory). Single run per build, no randomized order or confidence intervals; terrain/GC/driver/cache variation may affect results.

| MC | Phase | FPS | Frame p95 (ms) | RSS avg (MiB) | Mean MSPT | p95 MSPT | Max MSPT | Guides/sent |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 26.4 | idle | 43.84 → 43.26 | 28.78 → 27.52 | 2432.3 → 2381.8 | 1.09 → 1.10 | 1.42 → 1.32 | 1.70 → 1.70 | 0/0 → 0/0 |
| 26.4 | dense | 38.93 → 38.82 | 52.76 → 47.24 | 2484.7 → 2437.8 | 2.06 → 2.01 | 5.18 → 5.17 | 19.23 → 10.42 | 1/1 → 1/1 |
| 26.4 | normal | 35.41 → 39.94 | 35.51 → 35.43 | 2489.9 → 2442.1 | 0.85 → 0.85 | 1.01 → 1.02 | 1.52 → 1.45 | 20/20 → 20/20 |
| 26.4 | burst | 29.95 → 29.83 | 35.46 → 35.70 | 2490.1 → 2441.1 | 0.80 → 0.81 | 0.97 → 0.97 | 1.47 → 2.90 | 240/240 → 34/240 |
| 26.4.1 | idle | 40.09 → 40.50 | 31.25 → 29.55 | 2385.8 → 2510.3 | 1.05 → 1.04 | 1.32 → 1.29 | 1.54 → 1.67 | 0/0 → 0/0 |
| 26.4.1 | dense | 35.94 → 35.03 | 54.65 → 55.68 | 2430.2 → 2563.9 | 2.03 → 2.19 | 5.06 → 5.27 | 9.40 → 10.89 | 1/1 → 1/1 |
| 26.4.1 | normal | 30.53 → 35.14 | 36.51 → 36.14 | 2434.4 → 2572.8 | 0.77 → 0.85 | 0.94 → 1.05 | 1.18 → 1.61 | 20/20 → 20/20 |
| 26.4.1 | burst | 29.13 → 29.22 | 36.37 → 36.29 | 2433.9 → 2573.4 | 0.71 → 0.74 | 0.88 → 0.93 | 1.33 → 1.08 | 240/240 → 34/240 |

All four runs removed exactly 36,864 blocks; completion guide occurred after 4.13 → 4.28s (26.4), 4.53 → 4.93s (26.4.1). All normal requests were accepted; both candidates admitted 34/240, versus 240/240 in the baseline, rejecting 85.8% of abusive bursts. No claim of improved average MSPT under burst is supported by the measurements; the no-target workload is cheap. Memory changes disagree between targets. 26.4 dense max tick dropped 45.8%, but 26.4.1 increased 15.8%; no universal performance improvement established.

## Voice

Same 24 Korean Mimic3 synthetic clips reused within each MC pair, injected into the actual Microphone live worker in real time, no server/delete packet. Only common clips with exact expected selected label count toward the paired end-of-speech-to-result latency. Generated samples differ across MC jobs; no real microphone/audio sample provided. Both versions selected identical raw event sequences and audio offsets within each job. Low exact match counts make this evidence insufficient for general recognition accuracy or latency statistics.

| MC | Exact matches in both | Median ms .13 → .14 | P95 ms .13 → .14 | Selection events .13 → .14 |
|---|---:|---:|---:|---:|
| 26.4 | 2/24 | 337.3 → 336.8 | 349.1 → 348.6 | 8 → 8 |
| 26.4.1 | 1/24 | 328.7 → 328.9 | 328.7 → 328.9 | 6 → 6 |

**Release recommendation:** request throttling works and ordinary behavior was preserved; repeat A/B in randomized order with real GPU, fixed saved world and actual Korean speech, including single syllables, before claiming performance/accuracy gains. Repeated real multiplayer load and drops-on are not covered by this benchmark.
