# Compact Minimalist

**English** | [Русский](ClusterThemeMinimalistAgent.ru.md) | [Agent catalog](../../../../../../../../../docs-dev/agents-status.md)

Agent: `cluster-theme-minimalist`. Source status: `stable`. Platform: QNX. Off by default.

The Cluster setting is intended for the raised Minimalist theme the user has already selected on compatible Voyah Free clusters. When enabled, it changes how that same theme is drawn: the right side shows the stock compact power and drive-mode block of the lowered Minimalist layout. There is no separate theme, display-ID slot or change to the saved selection. The stock speed ring (drawn by Gauge), the speed readings, the stock speed-limit indicator, driver assistance, navigation and warning layers keep their own controls and are not replaced.

## Native components

The original lowered Point KZB stays read-only. The parser validates its directory and the typed speed, power and drive-mode resources before rewriting the namespaces of an owned in-memory copy. Kanzi can load that private directory alongside the stock project.

The prefab loader prepares only the right block in the active Point resource manager: the two original sibling nodes `power` and `powerMode`. They keep their OEM layout, text and bindings. The speed branch of the same KZB is never acquired: in the raised Minimalist, Gauge draws the speed ring and the stock Point node draws the speed readings, so a second speed branch would overlap the ring. The resource manager borrows the private KZB bytes, so an accepted buffer is retained until the owning process exits. The render owner releases the prepared node references on its UI thread after detaching them.

Before pinning the scene, the module reads the stock display-theme record of its own Point process through the same `Appthemmgr::getTheme` call Point itself uses. Only display ID 1 (the raised Minimalist) is accepted. The lowered Minimalist (display ID 4) and every other theme are refused before anything visible changes; neither the panel position nor the theme is written.

The right block is applied while the stock Point builds the raised root: the Voboost implant interposes `kzuPrefabTemplateInstantiate`, the call through which Point instantiates a theme root, and hands the fresh, still detached root to the module synchronously on the Kanzi UI thread. Point attaches the root only after that call returns, so the edit is inside the tree before its first frame and nothing has to be corrected afterwards. The implant delivers a root only while this setting is enabled in the accepted plan and only for display ID 1: for the lowered Minimalist (display ID 4) the module is not entered and the stock tree is returned untouched. A nested instantiation or empty result bypasses delivery.

A rejected candidate leaves the existing edit intact. For an accepted replacement, restore the old root before adopting the new one. If this fails, report `reload-required` instead of modifying the replacement. When the setting is enabled while the raised theme is already on screen, the Voboost UI dispatcher delivers the plan and the module adopts the attached scene from that frame. No timer and no idle frame is involved.

Attach both compact branches first. Verify that `#point` contains just the original `all` and the two right branches with a live `#point` binding. Save the OEM local `Visible` values of `power` and `power_area` before setting them to `false` via `setProperty`. Kanzi rejects a new source at local precedence, and a lower precedence cannot shadow the local value.

Disable is not the only rollback path. Before applying again the module rechecks the scene and attempts restoration if a binding is lost. The UI thread restores the exact local values, then detaches the compact branches in reverse order regardless of the current display ID. If restoration fails, `RestoreRequired` blocks preparation of another scene. Lowering the panel or changing themes replaces the root in stock code. Each new scene needs a fresh edit list.

Gauge is not modified: its publication is independent of Point, and the module does not present separate publications of two processes as an atomic replacement.

## Verification

From `src/agents`, run `./gradlew :testClusterThemeMinimalistNative` for the host resource, loader and rollback tests. Check rejection of another display ID, handling of the detached root before attachment, exact restoration and refusal of a third additional branch under `#point`. Packaging requires the QNX module. A host fixture cannot establish interception inside the stock `appPrepare`.

## What still needs verification

In Voyemu with QNX, correlate `point` frames with the `cluster-theme-minimalist` log. Record vehicle results separately.

- Raise the panel with Minimalist selected. The first frame must show the compact block without a flash of the original. Check live speed, power and drive mode, the stock ring, speed-limit indicator, navigation and warnings. The lowered layout and other themes stay unchanged
- Enable the setting while raised Minimalist is already visible. Verify application in the current frame and separately check [root replacement](src/agent.cpp) while the theme is active. A rejected root leaves the existing edit intact. Restore the old root before adopting an accepted one. If restoration fails the replacement must remain untouched
- Check [edit order](src/point_scene.cpp): attach and verify both `power` and `powerMode` before hiding stock nodes. On disable or loss of a binding, [rollback](src/layout_transaction.cpp) must restore the exact `Visible` values, then detach the branches in reverse order. Compare with the stock view
- The module must schedule no UI work at idle. After disable and restart, verify the saved theme and that the new scene has no edits
