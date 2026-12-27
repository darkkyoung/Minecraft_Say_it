# Say It! — pre-release QA (.14)

Target: Minecraft 26.4 and 26.4.1 with their respective Fabric versions and Java 25. This is a development candidate on voice-kws-real; do not publish a stable release until the checks below pass.

## Scope and changes

- Client UI/recognition: retain the existing model, grammar, preprocessing and short-word strategy; no claim of improved acoustic accuracy without live audio. Stop audio capture/preparation when the server disables the session.
- Networking: reject requests from inactive sessions, unauthorized users and clients without the session payload. Per-connection burst of 12 erase packets, refill one per four server ticks; server-global burst of 32 and refill one per tick. These limits bound request-processing work (including invalid IDs and item-only requests); they may drop excessively fast input. No audio crosses the network. Existing payload group/ID/byte bounds remain in force.
- Inventory: resolve the union of registry targets and scan only the requesting player's inventory once per voice packet instead of once per group (up to eight scans before). Actual removed types are still returned in the guide.
- Block sweep: global 4ms cooperative slice, per-sweep read/write limits, round-robin rotation without copying the entire active map, deadline rechecked immediately after each successful mutation. Vanilla block mutation can itself exceed a deadline; this is not a hard real-time bound. No synchronous new chunk generation in sweeps.
- Lifecycle: stop clears the countdown, death during countdown resets on respawn, permission loss and spectator switches close the session and clear requests/restart prompts/tickets, shutdown restores temporary modes. Death during relocation releases search tickets without forgetting the original game mode; another living player can search while a player remains on the death screen.
- Existing gameplay rules: world owner or game administrator only; session/options/inventory/respawn are per-player. The world itself is shared, and time reset (when enabled) affects everybody. Existing independent installer/release and FILAMENT integration workflows are unchanged.

## Automated gates

- Unit: request flood, player-specific rate limits, server-global rate limit, counter wrap/reset, existing session/recognition/HUD tests.
- Dedicated real server GameTest: two mock server player identities and inventories, independent settings/restart; two simultaneous 16-cube sweeps (8,192 blocks) with shared time budget, range boundaries, elapsed slice measurements; existing 48-cube dense deletion (110,592 blocks), waterlogging, protection and block boundaries.
- Real graphical client integrated-server test: existing Korean dictionary/delete roundtrip, UI and drop lifetime, test effects, restart/respawn and new packet burst/recovery and countdown-cancel tests.
- Real graphical client connected to a localhost dedicated server: non-admin denial, OP authorization, privilege revocation and re-OP, disconnect during countdown, reconnect without stale session.
- Windows installer and IntelliJ preparation workflow.

## Remaining manual gates before stable release

1. Two actual computers/accounts with the same version of the mod on a dedicated server: two authorized players speak independently; exercise overlapping ranges, simultaneous inventory deletion, death/restart, disconnect/rejoin and admin permission loss. Confirm a normal non-admin cannot delete. Test the world time with resetTime both on and off.
2. Compare frame time (median and p95), server MSPT, process RSS and microphone-to-delete latency against the previous version with the same world, settings and microphone. Record idle, continuous speech, unrelated speech, dense 64-cube with/without drops, and overlapping users. Server sweep timings in CI are not client FPS or microphone latency.
3. Record real Korean short-word trials, especially 흙, with ordinary speech and background noise, and both false positives and misses. Do not promote a new recognizer on synthetic transcripts alone.
4. Smoke-test installer with a clean user profile, then release only after these gates have been reviewed. Use a disposable world: deletion cannot be undone.
