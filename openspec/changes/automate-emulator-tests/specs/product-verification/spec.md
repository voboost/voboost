## ADDED Requirements

### Requirement: Gradle orchestrates selected emulator tests

The product SHALL provide separate Gradle tasks for preparation, startup, test execution, and shutdown. The combined task SHALL select all implemented emulator tests, a group, or an individual method. Test execution SHALL consume the session supplied by startup and SHALL require preparation to have completed.

#### Scenario: A developer selects emulator coverage

- **WHEN** the combined task receives no filter, a group, or a method filter
- **THEN** it selects all implemented cases, that group, or that method respectively

#### Scenario: A developer runs the stages separately

- **WHEN** preparation and startup succeed for a configured machine
- **THEN** the test task uses that same session, and shutdown releases that session after confirmed cleanup

### Requirement: Release verification separates machine roles

The combined emulator run SHALL use the installer and agent roles from the test machine configuration. It SHALL execute independent lanes concurrently on distinct canonical machine paths and serialize them on one machine. Both lanes SHALL use the same verified read-only candidate mount.

#### Scenario: The two roles resolve to distinct machines

- **WHEN** both roles are selected and resolve to different machines
- **THEN** their test sessions can overlap and consume the same mounted candidate

#### Scenario: The two roles resolve to one machine

- **WHEN** both roles resolve to one machine
- **THEN** the agent lane records its test results first and the installer lane requires independently verified stock state before its first product mutation

### Requirement: Native GUI scenarios retain ordered ownership

The runner SHALL hold at most one unresolved native GUI scope per emulator session. A later scope SHALL require the preceding scope's persisted completion evidence. The runner SHALL retain each completed receipt and reject replay of a previous scope.

#### Scenario: A completed GUI scope is followed by another scenario

- **WHEN** the first GUI scope has a retained completion receipt
- **THEN** the same owned guest accepts a new scope with separate evidence and refuses to replay either scope

#### Scenario: The installer connection drops before installation

- **WHEN** the test interrupts only the packaged GUI's loopback connection to the selected emulator
- **THEN** the GUI shows device discovery with advancement unavailable and reconnects in the same application while an independent observer confirms the same guest boot and stock product state

# Unverified: Live emulator lifecycle and scheduling

## Unverified

### Unverified: Live emulator lifecycle and scheduling

Requirements `Gradle orchestrates selected emulator tests` and `Release verification separates machine roles`, scenarios `A developer selects emulator coverage`, `A developer runs the stages separately`, `The two roles resolve to distinct machines`, and `The two roles resolve to one machine`. Local selection lists the six cases and filters by group and method. The two prepared A9 machines reached independent Android and QNX readiness while sharing one current candidate mount. Both test lanes still require successful runtime coverage. Installer preparation retained an unresolved uninstall, and the PW cases reached their runtime prerequisites but did not pass. A complete same-machine run and successful independent start/test/stop commands after UI recovery also remain open.
