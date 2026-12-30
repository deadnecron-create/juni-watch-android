# Health Connect smartphone read integration

## Scope
- Read-only foreground integration through AndroidX Health Connect Client 1.1.0.
- Reads the last seven local calendar days (adapter allows 1–30 days).
- Requests only STEPS, HEART_RATE, SLEEP, ACTIVE_CALORIES_BURNED, and DISTANCE read permissions.
- No write, background-read, or history permissions.
- No network transmission and no writes to Health Connect.

## Mapping and timelines
- Active calories and distance use Health Connect grouped aggregate queries with one-hour duration buckets.
- Steps, active calories, and distance are read through the same Health Connect grouped aggregate query with one-hour duration buckets. This avoids reconstructing hourly steps from raw intervals and applies the provider's aggregation semantics consistently.
- Raw StepsRecord interval allocation is not used for hourly timelines. Grouped step aggregates are treated as provider-reported hourly values; absent buckets remain absent rather than being filled with synthetic values.
- Daily summaries continue to be produced by the Health Data Engine from raw records, so daily-vs-hourly reconciliation is explicitly checked against device data and may differ if the provider's aggregate and raw-record semantics differ.
- Health Connect may omit empty aggregate buckets. The UI renders 24 hour positions and displays an em dash where the provider supplied no observation; it does not synthesize a zero.
- Heart-rate point samples are assigned to their local wall-clock hour and averaged within that hour.
- Sleep session intervals are clipped to the requested range and split at local hour boundaries. Within a session with stage detail, sleep stages are counted as asleep and the remaining covered time in the session envelope is counted as awake; overlapping sleep-stage intervals are merged before duration calculation. Sessions without stage detail fall back to the full session interval as asleep and do not imply separately observed awake time.
- The initial sleep timeline distinguishes only asleep (blue) and awake (orange) within recorded session boundaries. Time outside a session remains unknown, not awake. This is a temporal interpretation of provider records, not a clinical interpretation.
- Hour buckets are provider observations, not clinical interpretations. The five timelines are shown separately; the UI only exposes the requested contextual associations (steps with calories, distance and heart rate; sleep with heart rate).
- Time grouping uses the device's local zone. Daylight-saving transitions can produce a local day with other than 24 physical one-hour intervals; the first UI presentation has 24 hour labels and should be revisited for zones with DST transitions.

## Permissions and privacy
- The permission button is shown while any requested permission is missing and permission state is refreshed on activity resume, so revocation in Health Connect is reflected when returning to the app.
- Foreground reads only; background reads are out of scope.
- The default historical window is limited to 30 days; history permission is not requested.
- Missing values remain absent; no synthetic readings are generated.
- Availability depends on Android/Health Connect version, installed data providers, device capabilities, and granted permissions.
- Sleep and heart-rate semantics must be validated against real source apps and devices.


## Sleep-stage timeline
- Sleep sessions preserve provider-reported stage segments: awake, light, REM, and deep sleep.
- The UI displays four separate horizontal lanes in that order. Segment width follows elapsed time; adjacent same-stage intervals are merged for rendering only.
- The timeline window is dynamically padded by one hour before the first observed stage and one hour after the last.
- Time labels are adaptive (30-minute ticks for short windows, hourly for medium windows, two-hour ticks for longer windows) and display hour values without minutes.
- Gaps and unsupported/unspecified stages remain unclassified; they are never inferred as awake or assigned a guessed sleep stage.
- Sessions without stage detail are retained as unspecified sleep and are not presented as light, REM, or deep sleep.
