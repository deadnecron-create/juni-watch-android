# Health Connect smartphone read integration

## Scope
- Read-only foreground integration through AndroidX Health Connect Client 1.1.0.
- Reads the last seven local calendar days (adapter allows 1–30 days).
- Requests only STEPS, HEART_RATE, SLEEP, ACTIVE_CALORIES_BURNED, and DISTANCE read permissions.
- No write, background-read, or history permissions.
- No network transmission and no writes to Health Connect.

## Mapping
- Steps, active calories, and distance use per-day Health Connect aggregate queries. This delegates supported activity deduplication to Health Connect.
- Sleep duration uses explicit sleeping/light/deep/REM stage intervals when provided; sessions without stage detail fall back to the session interval and should be treated as an estimate.
- Heart rate is read as individual point samples and normalized to bpm.
- All samples are tagged HEALTH_CONNECT and passed through HealthDataProcessor.

## Privacy and limitations
- Permissions are checked before each read and may be revoked by the user.
- Foreground reads only; background reads are out of scope.
- The default historical window is limited to 30 days; history permission is not requested.
- Missing values remain absent; no synthetic readings are generated.
- Availability depends on Android/Health Connect version, installed data providers, device capabilities, and granted permissions.
- Sleep and heart-rate semantics must be validated against real source apps and devices.