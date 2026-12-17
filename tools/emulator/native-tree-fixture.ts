export const fence = { sessionId: "a".repeat(32), pid: 123, bootId: "aaaaaaaa-1111-2222-3333-444444444444", profile: "free-09" };
export function migrated(v: any): any {
 v=structuredClone(v);
 v.format="voyemu.ui.v1";v.source="android.ui";
 // test_api.cpp publishes top-level ready, while a complete screen publishes ok.
 v.status=v.complete?"ready":"partial";
 v.started_uptime_ms=String(v.started_uptime_ms);v.completed_uptime_ms=String(v.completed_uptime_ms);
 v.host_interval={clock_domain:"host.steady",clock_id:v.session_id,start_ns:String(v.host_interval_us[0]*1000),end_ns:String(v.host_interval_us[1]*1000)};
 delete v.host_interval_us;
 v.screens=v.surfaces;delete v.surfaces;
 for(const screen of v.screens) {
  screen.width=1920; screen.height=720;
  // Historical wire used actionable for the AX candidate, not dispatch authority.
  for(const node of screen.nodes) { node.actionable_candidate=node.actionable; node.actionable=false; node.occlusion="unknown"; node.touchability="unknown"; }
  screen.screen=screen.surface==="media_primary"?"primary":"secondary";screen.sdk_display_id=screen.screen==="primary"?0:1;delete screen.surface;
  for(const row of [...screen.windows,...screen.nodes])for(const key of ["bounds","clipped_bounds"])if(Array.isArray(row[key])){const [x,y,r,b]=row[key];row[key]={x,y,width:r-x,height:b-y};}
 }
 return v;
}
export function fixture(): any {
  const node = { id: "1", parent: null, window_id: 7, package: "oem.settings", resource_id: "oem.settings:id/root", class: "android.widget.FrameLayout", text: "设置", description: "", text_redacted: false, bounds: [0, 0, 1920, 720], clipped_bounds: [0, 0, 1920, 720], visible: true, enabled: true, clickable: false, checkable: false, checked: false, selected: false, scrollable: false, focused: false, actionable: false, identity_scope: "this_observation_only", actionable_basis: "node_state_and_viewport_only" };
  return migrated({ format: "voyemu.ui-tree.v1", source: "guest_accessibility", profile: fence.profile, session_id: fence.sessionId, android_pid: 123, boot_id: fence.bootId, observer_pid: 456, observation_id: "cccccccc-1111-2222-3333-444444444444", started_uptime_ms: 100, completed_uptime_ms: 120, host_interval_us: [1000, 22000], complete: true, atomic_ui_state: false, surfaces: [{ surface: "media_primary", display_id: 0, status: "ok", complete: true, unavailable_windows: [], scope: "api28_default_display", atomic_ui_state: false, windows: [{ id: 7, type: 1, layer: 3, active: true, input_focused: true, accessibility_focused: false, title: "Settings", bounds: [0, 0, 1920, 720], package: "oem.settings", component: null, identity_basis: "accessibility_window_id_and_metadata" }], nodes: [node, { ...node, id: "2", parent: "1", bounds: [-10, 10, 100, 50], clipped_bounds: [0, 10, 100, 50], text: "Русский", description: "Language", resource_id: "oem.settings:id/radio", class: "android.widget.RadioButton", clickable: true, actionable: true, checkable: true, checked: true, selected: true }] }] });
}

export function uiWire(tree: any = fixture()) {
  const { screens, profile, session_id, status, complete, atomic_ui_state, format, started_uptime_ms, completed_uptime_ms, ...metadata } = tree;
  return { format: "voyemu.session.ui.v1", profile, session_id, status, complete, atomic_ui_state, cluster: null,
    multimedia: [{ ...screens[0], ...metadata, source_timestamp_ms: completed_uptime_ms }, null] };
}
