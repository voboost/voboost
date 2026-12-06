# Free A9 guest seat and mirror memory

`AgentVehicleRestoreSeats.exposesOnlyDrivingSlotAndRestoresTheLoginPanelWhenDisabled` checks the OEM panel across OFF, ON and OFF. `AgentVehicleRestoreSeats.savesAndRestoresGuestSeatAndMirrorPosition` is blocked before the Save action. This source inspection covers Free A9 8155 6.0.3 on 2026-11-28. Runtime behavior and actual cold recall remain open. [Emulator cases](AgentVehicleRestoreSeats.java) · [Agent specification](../../../../../voboost-agents/openspec/specs/agent-vehicle-restore-seats/spec.md)

## Stock save and recall

- Voboost requires a non-null result from `AccountUserManager.getInstance().AccountInfoBean()` with `isGuest == true`. The OEM login panel also appears for an absent bean, empty account name or name `0`. The OEM memory guard calls `VehicleConfigHelper.readOnlineConfigItem(VehicleOnlineState.DSMemory)` and requires `1`. [Guest guard](../../../../../voboost-agents/src/main/java/ru/voboost/agents/AgentGuestAccount.java#L27) · `SeatMemoryManager.java:956` · `SupportUtils.java:64`
- The `memory_mirror` control in `location_view1` invokes the OEM slot-1 save. `SeatMemoryManager.saveSeatPosition(1)` resets `adjustSuccess` and issues `DMS_SET_MEMORY_REQ=1`. A new `DMS_SET_MEMORY_FB=1` reaches the OEM CAN listener and its result handler invokes `saveSeatPositionResult(1)`. The CAN parser reports feedback on change, so a fixture needs a fresh transition from baseline after the stock request. A successful request or UI result message alone cannot establish the write. `MirrorLocationView.java:100` · `MirrorMainView.java:130` · `SeatMemoryManager.java:348` · `SeatMemoryManager.java:595` · `DongfengCanBusComponentImpl.java:7466`
- The OEM result handler samples the eight getters and commits the JSON under `seatPosition01` plus the current guest account suffix in `SaveVehicleData`. The global slot marker is separate from the stored coordinates. Voboost scopes upload suppression to the same manager instance during the confirmed guest slot-1 result. `SeatMemoryManager.java:745` · `SharedPreferencesUtils.java:22` · [Upload hook](../../../../../voboost-agents/src/main/java/ru/voboost/agents/vehicle/restore/seats/VehicleRestoreSeatsAgent.java#L60)
- The explicit OEM `recovery_mirror` action can reach `sendCmd01()`, which reads the local slot, sends its coordinate bundle and issues `DMS_GET_MEMORY_REQ=1`. The known account-update receiver for `com.qinggan.update.vehicle_data` returns early for a guest. The explicit recover action and the controller’s automatic recall after power-down answer different acceptance questions. `MirrorMainView.java:111` · `SeatMemoryManager.java:132` · `SeatMemoryManager.java:635` · `SeatMemoryManager.java:700`

| OEM CAN getter | OEM stored field |
| --- | --- |
| `DRIVE_SEAT_BACK_POSITION` | `driveSeatBackPosition` |
| `DRIVE_SEAT_SLIDE_POSITION` | `driveSeatSlidePosition` |
| `DRIVE_SEAT_HEIGHT_POSITION` | `driveSeatHeightPosition` |
| `DRIVE_SEAT_ANGLE_POSITION` | `driveSeatAnglePosition` |
| `LEFT_VERTICAL_POSITION` | `leftVerticalPosition` |
| `LEFT_HORIZONTAL_POSITION` | `leftHorizontalPosition` |
| `RIGHT_VERTICAL_POSITION` | `rightVerticalPosition` |
| `RIGHT_HORIZONTAL_POSITION` | `rightHorizontalPosition` |

The OEM parser takes all eight coordinates from `DSCU_state1` and takes the slot feedback from `DSCU_state`. The bean rejects all-zero and all-minus-one snapshots and compares positions within three raw units on each axis. `DongfengCanBusComponentImpl.java:5572` · `DongfengCanBusComponentImpl.java:7317` · `SeatMemoryManager.java:1076` · `SeatMirrorBean.java:95`

## Fixture contract

1. Admit the exact OEM panel and guest account guard on the owned disposable machine. Independently observe the current guest bean and `DSMemory=1`. Use a disposable guest slot with an observed pre-save state and bind later observations to the same guest.
2. Apply position A at the controller boundary and independently observe all eight actual CAN getter values with a fresh source. Open the OEM Driving row and tap its `memory_mirror` control. The controller records A only after admitting the OEM slot-1 request, emits the fresh matching feedback and retains A through power loss.
3. Observe the stock write with a read-only projection of slot presence and coordinates. Compare every field with the pre-save CAN observations. Observe the scoped upload boundary locally without sending account data to a cloud service. If testing other slots or accounts as controls, require independent evidence that OEM upload handling remains available in those cases.
4. Move to a distinct measured position B without saving. Use fixture values that differ by more than three raw units on every axis. Record the still-stored A and actual B. Cold-restart both guests in the same owned session with confirmed old-process exit and distinct new identities. Wait for the controller's recall boundary and independently sample all eight axes again. Require the controller to converge to A within the OEM tolerance without an explicit recover tap or a host write of A. Check operator-triggered recall separately if the current OEM control admits it.
5. Retain the action, feedback and readbacks with session ownership, boot and source identity, and ordered observations. A pending action, stale feedback, missing axis, unknown account, unreadable stored record or unverified recall leaves the case incomplete. An available fixture with contrary observations fails the check.

The reviewed Voyemu API exposes host model access, OEM CAN getter observation and a cold Android/QNX restart receipt. Host model reads reflect the test input. The generic read operation selects guest enums via `VehicleState.valueOf`, but the inspected common CAN-model bridge admits only `HUM_VSP_FUNCTION_SW` and `IVI_SOC_MODESET`. The reviewed sources contain no closed seat controller fixture that drives the axis samples, causally returns memory feedback, and retains and recalls slot 1 across a cold restart. The API and profile also provide no observed admission for the exact guest bean, OEM memory flag or guest slot readback needed here. No VM operation or runtime probe was performed to establish those capabilities. The cold restart receipt proves the Android/QNX boundary. Separate controller evidence proves the seat-memory boundary. [Voyemu session API](/Users/vitaly/voyemu/docs/how/api.md#session) · [Voyemu vehicle API](/Users/vitaly/voyemu/docs/how/api.md#profiles-and-vehicle) · [Getter request](/Users/vitaly/voyemu/profiles/common/components/canbus/src/com/qinggan/canbus/service/CanObservationRequest.java#L73) · [CAN-model bridge](/Users/vitaly/voyemu/profiles/common/components/canbus/src/com/qinggan/canbus/service/CanModelBridge.java#L186)

