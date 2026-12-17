# Remember seat and mirrors

**English** | [Русский](VehicleRestoreSeatsAgent.ru.md) | [Agent catalog](../../../../../../../../../../../docs-dev/agents-status.md)

Agent: `vehicle-restore-seats`
Status: unstable
Target process: com.qinggan.app.vehicle

## Compatibility

chip = 8155 | nxp
vehicle = free
android = 9 | 11
powertrain = ev | hybrid
market = china | global

Development candidate. Disabled by default.

## User choice

On a supported Free, the agent makes the OEM `1 Driving` memory row available in a confirmed guest session. The user adjusts the seat and mirrors and uses the existing Save control. Signed-in users retain the complete OEM panel.

## OEM input and storage

The probe selects `VehicleCenter` on NXP and `VehicleAir` on 8155. Require the OEM memory capability check, `MirrorMainView.initFirstStatusView()`, stock Save and four panel roles. Restore the previous view before reinitializing. Show slot 1 only after successful stock initialization with both guest status and memory support confirmed. On stop unhook in reverse order and restore the panels on the main thread.

Stock `SeatMemoryManager` owns `seatPosition01` with the current guest account suffix. Suppress `upLoadMirrorState` only inside a guest `saveSeatPositionResult(1)` on the same thread and manager instance. The exception ends with that callback. The agent creates no second record and sends no movement command.

## Restoration and verification

The OEM seat controller retains control of any recall performed at vehicle start. The known Android restore callback is separate and skips the guest branch. Whether the controller itself recalls slot 1 after a complete power-down needs vehicle verification. The host tests cover opening the first row, preserving the stock Save action, signed-in and incomplete panels, and teardown using Android view fixtures.

## What still needs verification

Check the guest memory panel, position storage and cold recall separately. Compare values before and after changing profiles. On teardown the agent restores visibility only where its value is still in effect. The packaged persistence test blocks before saving. It needs a confirmed guest with `DSMemory=1`, controlled input for a disposable slot, `DMS_SET_MEMORY_FB`, independent readings on all eight axes and observation of OEM recall after full power-down. The panel alone proves none of these.
