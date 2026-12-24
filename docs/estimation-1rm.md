# Estimated 1RM: shared definition

The estimated 1RM makes sets with different loads and reps comparable. The Android progression score and the PC lab (`track-desktop`) use the same definition:

- **Epley formula**: `load × (1 + reps / 30)`. A single-rep set is worth its load.
- **1 to 12 reps only.** Beyond that the estimate becomes too inaccurate: the set has no estimated 1RM.
- **Bodyweight exercises**: load = bodyweight recorded in the set + added weight (or − assistance), minimum 0. A set with no recorded bodyweight has no estimated 1RM: the profile's current weight is never used instead.
- **RIR / RPE (pro mode)**: when a set has a RIR (reps in reserve) or an RPE (RIR = 10 − RPE), the reps in reserve are added to the reps done: `load × (1 + (reps + RIR) / 30)`. 100 kg × 5 at RIR 2 counts as 100 kg × 7. Far from failure the perceived margin is unreliable (and RIR = 10 − RPE no longer holds below RPE 6), so **at most 4 reps in reserve are counted** (100 kg × 1 at RIR 8 counts as 100 kg × 5). The 1–12 limit still applies to the reps actually done, and reps + reserve is capped at 12 (50 kg × 12 at RPE 9 counts as 50 kg × 12, not × 13). A set never has both. Sets without RIR/RPE (normal mode) are computed exactly as before.

Implementations: `estimatedOneRepMax` (`app/src/main/java/com/example/gymtracker/ProgressionScore.kt`) and `e1rm` (`track-desktop/src/data.rs`). Both are tested against the same cases: [`e1rm-cases.json`](e1rm-cases.json).

## App records

The Android Records, medals and goals screens show the **performance** of the best set (`calculatePerformance`). It applies Epley with no rep limit, so that an exercise done only in long sets still has a record. RIR / RPE count exactly as above (`countedReps`): 70 kg × 6 at RPE 8 and 70 kg × 8 at RPE 10 both show 88.7 kg, and from 1 to 12 reps the performance of a set equals its estimated 1RM. Above 12 reps the reserve is ignored.

The two values still differ for sets with no estimated 1RM (more than 12 reps, or a bodyweight exercise with no recorded bodyweight): an Android record can therefore come from a set that the PC analysis ignores. Goals in exact mode only look at the reps actually done.

To avoid confusion, the app calls this value **"Performance"** everywhere (records, history, chart, Rewind) and reserves "Estimated 1RM" for the progression score. The ⓘ button on the Records screen explains both calculations and the case of bodyweight exercises (`EstimationMethods.kt`).
