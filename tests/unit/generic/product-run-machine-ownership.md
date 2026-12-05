# Machine ownership across emulator reports

The runner uses one private machine lease directory per workspace. All Gradle entry points share it. The report directory selects where a run writes evidence. It cannot authorize another run for the same canonical machine while the shared owner is active or its mutation is unresolved. Separate canonical machines can run concurrently.

The migration command takes an explicit report root, run directory and prepared machine. It takes the shared and legacy machine locks in that order. The legacy `owner.json` and the exact run's `run.json` must identify the same run and contain valid states. After an interrupted local write, migration preserves the legacy owner's state. A matching owner can be imported once or observed again after an interrupted caller. A different shared owner, a foreign run, or an unavailable legacy lock refuses migration. The original records, results and operation journal stay intact. The command rejects test selection options before opening the shared lease directory.

When there is no shared owner, a fresh run checks the selected report's legacy owner under both machine locks. A retained or locked legacy owner blocks the fresh run. Known retained owners in other report directories must be imported before starting a new run on those machines.

Retirement of a failed agent preparation requires a terminal first-install process, the matching failed preparation report, and a verified stop for that session. An optional preceding uninstall must have verified the preparation cleanup for the same device, candidate and session. The next owner must qualify stock Android and QNX again. The failed report and operations remain intact.

`ProductRunTest` verifies contention across report paths, migration with an unknown mutation or interrupted state write, retry and conflict, and refusal to bypass a retained legacy owner. `EmulatorRetestInputsTest` verifies that test selection flags leave the shared lease directory untouched.

