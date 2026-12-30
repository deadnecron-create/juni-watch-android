# Health Connect smartphone read integration

## Scope
- Read-only foreground integration through AndroidX Health Connect Client 1.1.0.
- Reads the last seven local calendar days (adapter allows 1–30 days).
- Requests only STEPS, HEART_RATE, SLEEP, ACTIVE_CALORIES_BURNED, and DISTANCE read permissions.
- No write, background-read, or history permissions.
- No network transmission and no writes to Health Connect.

## Mapping and timelines
- Active calories and distance use Health Connect grouped aggregate queries with one-hour duration buckets.
- Steps are read as paginated raw StepsRecord intervals. All original records feed the daily Health Data Engine. Hourly timelines include only records no longer than one hour; long records are omitted from hourly charts rather than spread across the day and presented as fabricated activity.
- Overlapping eligible hourly step records are resolved once using a stable record-ID tie-break, preventing double counting inside the timeline. The daily engine independently resolves interval overlaps using its documented source priority and stable ID tie-break.
- Short records crossing an hour boundary are proportionally split by overlap duration. This remains an approximation because Health Connect does not expose individual step timestamps inside a StepsRecord.
- Health Connect may omit empty aggregate buckets. The UI renders 24 hour positions and displays an em dash where the provider supplied no observation; it does not synthesize a zero.
- Heart-rate point samples are assigned to their local wall-clock hour and averaged within that hour.
- Sleep stage/session intervals are clipped to the requested range and split at local hour boundaries. Sessions without stage detail fall back to the session interval and should be treated as an estimate.
- Hour buckets are provider observations, not clinical interpretations. The five timelines are shown separately; the UI only exposes the requested contextual associations (steps with calories, distance and heart rate; sleep with heart rate).
- Time grouping uses the device's local zone. Daylight-saving transitions can produce a local day with other than 24 physical one-hour intervals; the first UI presentation has 24 hour labels and should be revisited for zones with DST transitions.

## Permissions and privacy
- The permission button is shown while any requested permission is missing and permission state is refreshed on activity resume, so revocation in Health Connect is reflected when returning to the app.
- Foreground reads only; background reads are out of scope.
- The default historical window is limited to 30 days; history permission is not requested.
- Missing values remain absent; no synthetic readings are generated.
- Availability depends on Android/Health Connect version, installed data providers, device capabilities, and granted permissions.
- Sleep and heart-rate semantics must be validated against real source apps and devices.
