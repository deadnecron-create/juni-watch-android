# Health Data Engine — aggregation policy

This is the current deterministic engineering contract, not a claim that one source is universally more medically accurate.

## Sample semantics
- STEPS, SLEEP_DURATION, ACTIVE_ENERGY, and DISTANCE are interval totals. Values are distributed uniformly across the sample's [startTimeMillis, endTimeMillis) interval.
- HEART_RATE is a point observation at startTimeMillis. Daily average is the arithmetic mean of accepted observations, not time-weighted.
- A zero-length interval record is treated as a point total on its start date. Adapters should provide meaningful intervals when upstream records have them.
- Daily grouping uses the caller-supplied ZoneId.

## Overlap policy
For interval metrics, the processor partitions the timeline at every interval boundary. Each covered segment contributes once. When records overlap, source priority is Health Connect, Wear OS, Phone, then Test. Ties are resolved by sample ID. The winning record contributes a proportional share of its interval value. This conservative policy prevents cross-source double counting; priority is provisional and must be revisited against real adapter semantics and user configuration.

## Provenance
Each daily metric aggregate records contributing sample IDs, source set, and total covered duration in DailyHealthSummary.provenance. Heart-rate observations remain in ProcessingReport.samples.

## Determinism and limitations
- Same input, timezone, and policy produce the same report.
- Duplicate identity is currently (source, sampleId).
- Uniform prorating is an approximation. Upstream cumulative records may need metric-specific adapter conversion before entering this engine.
- Overlap handling is interval-based, not clinical conflict resolution.
