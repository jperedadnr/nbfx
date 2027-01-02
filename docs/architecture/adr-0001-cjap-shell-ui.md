<!--

    Licensed to the Apache Software Foundation (ASF) under one
    or more contributor license agreements.  See the NOTICE file
    distributed with this work for additional information
    regarding copyright ownership.  The ASF licenses this file
    to you under the Apache License, Version 2.0 (the
    "License"); you may not use this file except in compliance
    with the License.  You may obtain a copy of the License at

      http://www.apache.org/licenses/LICENSE-2.0

    Unless required by applicable law or agreed to in writing,
    software distributed under the License is distributed on an
    "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
    KIND, either express or implied.  See the License for the
    specific language governing permissions and limitations
    under the License.

-->
# ADR 0001 — CJAP shell and UI architecture

Status: accepted for implementation, 2026-11-24.  
Scope: nbfx platform delivery (CJAP).  
References: [gluonhq/nbfx#104](https://github.com/gluonhq/nbfx/issues/104),
[`../plan/cjap-shell-ui-implementation.md`](../plan/cjap-shell-ui-implementation.md),
[`../reference/cjap-shell-ui.md`](../reference/cjap-shell-ui.md).

## Context

The current shell/layout API is implementation-led: fixed pane roles, view areas, a static docking
singleton, shell branding/chrome providers and text-editor-centric content. It cannot express a
product-owned layout, custom shell, generic content, HUD overlays or reusable chrome declarations
without exposing T0 implementation types.

Issue #104 proposes a region/group/content/policy model. CJAP adopts that model with nbfx naming and
adds a declarative shell-chrome layer above it.

## Decision

### 1. CJAP is the nbfx platform delivery

CJAP is not a separate specification, runtime or product. Its APIs are nbfx APIs shipped in nbfx
modules and releases.

### 2. Product owns layout and shell

The product supplies:

- `Product` metadata;
- a default `LayoutSpec`;
- a `ShellProvider`/`ShellFrame` or the neutral default shell;
- theme/brand/style;
- window chrome profiles.

The framework supplies neutral defaults only.

### 3. #104 model with nbfx names

- `PaneRole` is the stable logical area identity.
- `ViewArea` is the logical region containing zero or more physical groups.
- `DockGroupSpec` describes a physical tabbed/single/canvas/overlay group.
- `LayoutSpec`/`LayoutNode` are pure Java and content-free.
- `DockPolicy` decides transfers; `WindowManager` performs public operations.
- `DockRuntime` is application-scoped; static `Docking` is removed.
- `WindowStateStore` and `ContentStateStore` are separate persistence owners.

### 4. Existing names are reused

Keep `ShellApplication`, `ShellContext`, `ShellWindow`, `WindowManager`, `WindowSystem`,
`WindowState`, `AreaState`, `ViewProvider`, `ViewManager`, `ContentManager`, `EditorDocument`,
`EditorService`, `ActionRegistry`, `ActionContext` and `ViewKind`.

Delete rather than adapt:

- `ShellBranding`;
- `ShellChromeProvider`;
- `WindowPane*`;
- `ViewLocation`;
- public `Docking`/`AppState`/`SessionRestorer`;
- public static `NbfxTheme`;
- duplicate `view` package;
- editor-specific context-menu contributors.

### 5. Shell chrome is declarative

`NbFx/ShellRegions` declares:

- region slots (`BRAND`, `MENUBAR`, `TOOLBAR`, `RIBBON`, `DOCK`, `STATUS`, `OVERLAY`);
- node contributions;
- action references;
- nested menu/ribbon folders;
- profiles, order and style metadata.

`NbFx/ShellProfiles` selects chrome per window.

The `DOCK` region mounts `DockRuntime`. It is mandatory for the default shell and is not an ordinary
contribution region.

### 6. Actions are registered once and placed many times

`@ActionRegistration` owns behaviour under `NbFx/Actions`.

`@ActionReference(path = ...)` owns placement in any menu, toolbar, ribbon, shell region, context
menu or palette. The same command is resolved through `ActionRegistry.resolve(id, Lookup)`.

### 7. Windows and overlays are separate models

`WindowKind` is `MAIN`, `FLOATING` or `CUSTOM`.

- `FLOATING` is a redockable detached group/content window.
- `CUSTOM` is product-defined `WindowContent`/frame.
- `OverlayHost` models HUD/palette layers that are not split leaves.

### 8. Theme, brand and design system are layered

- component token defaults;
- active theme;
- product brand/style;
- area/group style;
- content style;
- plugin scoped style.

`ThemeManager`, `ThemeTokens` and `ThemeScope` replace public static theme state. `platform.design`
is a neutral internal component kit that products may use, restyle or replace.

### 9. NBM is the only composition model

No feature packs, pack manifest, pack registry or pack installer. NBM modules, clusters and kit
modules define composition and installation.

### 10. No new loader dependency

No nbfx UI/API imports `DataObject`, `DataNode` or `openide.loaders`. The platform retains the bridge
for NetBeans core/NBM compatibility. A loader-free distribution is a separate project.

### 20. Review resolution: acyclic module graph

The target dependency direction is:

```text
api.resources (M)       → none
api.product (M)         → api.resources
api.layout (M)          → api.resources, api.layer (T1)
api.theme (T2-FX)       → api.resources, JavaFX
api.content (T2-FX)     → api.layout, api.theme, api.resources
api.docking (T2-FX)     → api.layout, api.content
api.views (T2-FX)       → api.layout, api.content, api.theme, api.nodes
api.actions (T2-FX)     → api.layer, JavaFX
api.nodes (M)           → api.resources, api.layer
api.editor (T2-FX)      → api.content, api.layout, api.theme
api.shell (T2-FX)       → api.product, api.layout, api.content, api.views,
                          api.actions, api.theme, api.docking, api.resources
api.plugins (T1)        → api.layer, api.resources
```

`ResourceRef` lives in `api.resources`. `AreaStyle` lives in `api.layout` and references
`ResourceRef`. `ContentStyleContext`, `OverlayHost`, `ContentId`, `DockPlacement` and `TransferMode` live in
`api.content`. `DockPolicySpec`, `DockRequest` and `DockDecision` live in `api.docking`.
`WindowKind`, `WindowOptions`, `DockWindow`, `ShellChromeProfile` and `ChromeProfilePolicy` live in
`api.shell`. `ThemePolicy` lives in `api.theme`; `Product` carries policy ids as neutral strings.
`api.plugins` is T1, not a mixed tier.

### 21. Review resolution: layout schema

- `PaneRole` is only a stable logical-area identity. `DOCKED`, `DETACHED` and `SLIDE` are not area
  identities; they are runtime group/window states and are removed from `PaneRole`.
- Platform defaults are neutral: `PaneRole.MAIN/SIDE/BOTTOM/CENTER` and
  `ViewAreaKind.MAIN/SIDE/BOTTOM/CANVAS/TOOL/CUSTOM`. `EDITOR`, `NAVIGATOR`, `OUTPUT` and
  `PROPERTIES` are consumer registrations, not platform ontology.
- `ViewArea` gains `ViewAreaKind`, default `PresentationId`, capabilities, policy id, `AreaStyle`,
  visibility and order. `DockGroupSpec` may override presentation/policy and carries group lifetime.
- `DockPolicySpec` is immutable data in `api.docking` (accepted kinds/areas/placements/modes). The
  executable `DockPolicy` SPI evaluates a `DockRequest` against the resolved spec.
- `LayoutSpec` contains no executable policy and no content instances.
- `defaultLocation`/`weight` are routing defaults only; the explicit layout tree/dividers win.
- Public records defensively copy all collections.
- Typed ids use one namespaced string form (`namespace:name`) with built-in short forms. Plain
  layout ids such as `product.default` are stable strings, not typed ids.

### 22. Review resolution: persistence ownership

- `WindowState` is one window: layout/groups/content order/active content/geometry/profile.
- `SessionState` is all windows plus the active window.
- `WindowStateStore` owns `SessionState`; `ContentStateStore` owns only per-content payloads keyed by
  `ContentId`/instance key. It does not own order or window placement.
- `DockWindow.state()` returns `WindowState`; the session-level `WindowSystem.snapshot()` contract that
  returns `SessionState` remains the final wiring step.
- Persistence implementation follows the neutral content-id/state contract; C1-3 is resequenced.
- C4-1 lands the content vocabulary and lifecycle in `api.content` (`ContentId`, `ContentKind`,
  `ContentState`, `Content`, `ContentFactory`, `ContentRequirements`, `ContentManager`) and the
  per-application `DefaultContentManager` in `platform.content`. The per-content persistence owner
  `ContentStateStore` stores only opaque payloads keyed by `ContentId` and instance key; ordering and
  placement stay with the window state. Content sources, drop handling and overlays remain
  C4-3/C6-2; the manager accepts ready-made content until then.
- C4-3 lands the neutral transfer vocabulary in `api.content`: `TransferKind`, `TransferMode`,
  `DockPlacement`, `TransferSource`, `DropTargetKind`, `DropTarget`, `DropRequest`, `DropDecision`
  and `DropHandler`. Routing, registration and drag/drop UI integration follow; an accepted decision
  is authoritative and every rejection carries a reason key.

### 23. Review resolution: runtime ownership and public handles

- One `ShellRuntime` per product application instance owns one `DockRuntime`, `WindowSystem`,
  `ContentManager`, `ViewManager`, `ThemeManager` and focus controller.
- `DockRuntime` is application-scoped and coordinates all MAIN/FLOATING/CUSTOM windows.
- `WindowManager` public operations use `ContentId`/`DockGroupId`, not `Tab`/`WindowPaneHost`.
- `ShellWindow` exposes `Window`, `Parent`, `WindowManager` and `WindowSystem`; it has no `mainPane()`
  and no T0 `DockRuntime` type.
- `DockHost.content()` is read-only. `remove` detaches without disposal; `dispose` detaches host
  content and releases host resources. `ContentManager` owns content close/dispose.
- C3-1 makes `DockRuntime` the per-shell owner of the dock area, slides, composition and
  pane/location lookups, and has `ShellApplication` create, use and dispose it. The legacy static
  `Docking` facade delegates to the most recent runtime until the T8.2 migration removes it, so
  existing readers keep working while runtimes become instance-scoped and testable in isolation.
- C4-2b has `ShellApplication` own one `DefaultContentManager` and publish it in the shell lookup,
  so views, editors and products resolve the same per-shell lifecycle. C4-2c binds view tab
  open/close to it through `ViewContent`; C4-2d does the same for editor documents through an
  internal `EditorContent` adapter. A close without an open content falls back to the view's own
  `viewClosed()` or to editor context unregister. Editor split-clone cleanup stays tab-owned;
  extracting the manager into a `ShellRuntime` and programmatic tab-close via manager follow.
- Product navigator integration uses `NbfxTabPane` view-tab helpers for view-specific tab
  lookup/attach/select operations; it must not call removed tab/pane methods on `WindowManager`.
  This keeps the public manager content/group-based and prevents product build/load regressions
  such as the missing Projects view.
- C3-2a evolves `WindowManager` to the CJAP content/group identity surface (`groups`,
  `primary(PaneRole)`, `groupOf`, `select`, `move`, `attach` on `ContentId`/`DockGroupId`) and
  removes tab/pane handle operations from the public API. NbfxTabPane carries a stable group id;
  DefaultWindowManager resolves content through the per-shell ContentManager.
- C3-2b adds `DockRequest`/`DockDecision`/`DockResult`/`DockModifier` and
  `WindowManager.canDock`/`dock`. The initial implementation accepts INTO_GROUP/TAB_STRIP into
  existing groups and rejects missing content/target or unsupported placements with reason keys;
  split, float, redock, group close/undo and window enumeration remain for later C3 slices. The
  types live in `api.shell` for now to avoid a PaneRole dependency cycle; the target module map
  still places docking contracts in `api.docking`.
- C3-2c adds `DockPolicy` in `api.shell`; `DefaultWindowManager.canDock` consults registered
  policies after structural validation. The first rejection wins; an allowing policy may refine
  the effective decision. Policy discovery currently uses `Lookup.getDefault()` through the
  manager's default constructor. `DockPolicy.allOf`/`anyOf` provide deterministic composition
  (first rejection for all-of, first allowance or first rejection for any-of); richer declarative
  predicates and `api.docking` placement remain follow-ups.
- C3-2d extends `DefaultWindowManager.canDock`/`dock` to SPLIT_LEFT/RIGHT/TOP/BOTTOM and
  EDGE_LEFT/RIGHT/TOP/BOTTOM via `DockArea.split`/`relocate`. Single-tab sources in the area are
  relocated for edge moves or splits beside a different pane; splitting a pane relative to itself
  falls back to remove+split to create a new group.
- C3-2f adds an optional `DockRequest.targetContent` and implements BEFORE/AFTER relative to that
  content in the target group. Missing, foreign-group, or self targets reject with
  `dock.target.missing`; same-pane index adjustment keeps before/after semantics correct when the
  source already precedes the target. Structural validation is centralized and re-run after policy
  placement refinement. FLOAT, NEW_WINDOW, group close/split lifecycle, redock, and undo-per-gesture
  remain follow-ups.
- C3-2g adds `DockArea.detach`/`dockDetached` lifecycle primitives for future float/redock:
  detaching preserves pane identity/content and returns its former anchor; re-docking accepts a
  requested pane/area target and re-establishes emptiness tracking. The main pane, the only pane,
  contained/minimized/set-aside panes, and invalid targets are rejected. The private tree-removal
  helper is renamed `detachNode` so internal collapse/relocate paths keep their original semantics.
- C3-2h adds shell-side floating lifecycle helpers: `NbfxTabPane.floatTab` creates a detached pane
  with the source/editor kind, `showDetachedPane` rejects double-showing, and `closeFloatingPane`
  can preserve pane/document registration for redock while still releasing detached chrome.
  Normal close keeps the existing unregister/close-confirmation behavior. Public `DockWindow`
  contracts and `WindowManager` float/redock operations follow separately.
- C3-2i proves package-private `DefaultWindowManager` float/redock runtime semantics with a
  `FloatingWindow` handle: float content or a non-main group, enumerate live windows, redock all
  tabs into a group (including relative placement) or reattach the whole pane at a split/edge.
  Owner/mismatch validation, stage cleanup, primary-pane retention, and focus restoration are
  covered. `WindowOptions` geometry, owner, modality, title and resizability are applied; icon,
  chrome profile/decoration and bounds persistence remain for the public multi-window slice.
- C3-2j gives every runtime `DOCKED` pane a sequenced `nbfx:docked.N` identity, matching detached
  panes. Previously all docked panes shared `nbfx:docked`, so `paneForGroup` and content/group
  operations selected the first match and multi-group docking was ambiguous. Permanent role-based
  identities remain stable.
- C3-2k exposes `WindowId`, `WindowContentState`, `WindowContent` and `DockWindow`, and adds
  `WindowManager.floatContent/floatGroup/redock/windows` over the proven runtime. Floating handles
  preserve pane/content identity and expose layout, selected-content lookup, opaque content state
  and view/geometry snapshots. `windows()` currently enumerates live floating windows; main/custom
  enumeration remains for C3-3. Plain hide is separated from close cleanup so hidden windows keep
  their content and remain redockable.
- C3-2l routes `DockPlacement.FLOAT` through `WindowManager.canDock/dock` using default floating
  options and returns the resulting floating group. Structural validation requires docked content;
  policies still run and may reject/refine. `NEW_WINDOW` remains unsupported until its distinct
  window semantics are defined.
- C3-2m applies `WindowOptions.decoration` and `icon` before a floating stage is shown. Icons use
  the non-initializing rendering classloader; a module-system lookup was rejected because it can
  start module installation on the FX thread. Missing/invalid resources log and keep the default
  icon instead of preventing the window from opening.
- C3-2n adds a main-window `DockWindow` adapter and makes `WindowManager.windows()` return the main
  window first, then floating windows. The adapter converts the live `DockTree` into `LayoutNode`
  groups using the now-unique physical group ids, exposes the active component lookup, and snapshots
  per-pane view tabs plus main geometry. Custom product windows remain for the multi-window slice.
- C3-2o feeds `ShellApplication.snapshot()` into the main-window adapter, so `DockWindow.state()`
  combines live pane/view state with the shell's restored geometry, maximized flag and chrome
  profile instead of reporting stage geometry and a false/null default.
- C3-2p adds `WindowManager.createCustomWindow` for product-owned `WindowContent`. Custom windows
  have no `LayoutNode`, use the requested id/options/profile, participate in `windows()`, and close
  their content host exactly once. Plain hide keeps them live; close removes them and prevents
  re-showing. Duplicate live ids and already-attached content roots are rejected.
- C3-2q exposes `WindowManager.closeGroup(DockGroupId)` by delegating to the existing context-menu
  close-group lifecycle. Editor confirmation, view close, deferred tab removal and empty-pane
  cleanup therefore stay identical between pointer and programmatic operations.
- C3-2r honors `WindowOptions.rememberBounds` for custom windows through the existing
  preferences-backed `AppState`. Bounds save on hide/close, restore by stable `WindowId`, override
  constructor defaults, and are clamped to visible screens. Floating editor/view windows continue
  to use the existing detached-pane layout persistence.
- C3-2s adds `WindowClosePolicy` to `WindowOptions`: HIDE keeps a window/content live, REDOCK moves
  floating tabs to their home or main pane before closing the stage, and CLOSE_CONTENT preserves
  the existing close lifecycle. A compatibility constructor keeps CLOSE_CONTENT as the source
  default. Custom windows reject REDOCK and support HIDE/CLOSE_CONTENT.
- C3-2t makes keyboard move mode cancel when its window loses focus, in addition to Escape and
  mouse press. Focus listeners are removed on every end path so a cancelled mover cannot keep
  intercepting input or retaining the window; cancellation never mutates layout.
- C3-2u adds immutable `DockPolicySpec` and `DockPolicy.fromSpec` for declarative kind, area,
  placement, mode, cross-area and float predicates. Identity resolvers are injected, keeping the
  API independent of concrete managers; empty sets are unrestricted and rejections carry stable
  reason keys.
- C3-2v standardizes `DockWindow.show()` as show + to-front + focus request for main, floating and
  custom windows through one helper, so programmatic window activation matches user expectations.
- C3-2w adds bounded `WindowManager` undo/redo for programmatic move/attach/dock gestures. Each
  successful operation records source/tab order and selection; split/edge redo re-executes the
  request so removed target groups are recreated. Non-main single-pane relocations and
  float/redock/custom/close operations invalidate history rather than recording partial edits.
- C3-2x installs the shell `WindowManager` on `DockRuntime` and routes confirmed keyboard tab
  moves through it, producing one undo edit per Enter gesture. Keyboard pane moves and runtimes
  without a manager retain the direct layout path; policy rejection is authoritative and does not
  fall back to an unrecorded move.
- C3-2y adds `WindowManager.moveGroup` and records all tab locations as one edit. Keyboard pane
  joins use it, so one Enter gesture and one Undo restore the whole group. Split/relocation and
  detached-pane moves remain direct until their layout inverse is defined.
- C3-2z routes pointer tab joins/reorders and split/edge drops through the installed
  `WindowManager`, producing one undo edit per successful drop. Same-position drops are no-ops;
  policy-rejected splits fail the drop instead of falling back to an unrecorded layout mutation.
  Pointer float/detach remains on the existing path.
- C3-2aa makes programmatic `floatContent` (including FLOAT dock requests) undoable when the
  source group survives. Undo moves the tab back to its source index; redo floats it again with
  the same options. Whole-group float, pointer detach and redock still invalidate history until
  their pane/window inverse is represented explicitly.
- C3-2ab routes pointer/context-menu tab detach through a package-private recorded float entry
  point, preserving screen coordinates and default window options while gaining the same undo
  edit. Unresolved content or runtimes without a manager retain direct detach; whole-group float
  and redock remain history-invalidating.
- C3-2ac adds `DockArea.reattach(pane, anchor)` and uses it as the inverse of whole-group float.
  Group float now records one custom edit: undo closes the floating stage without closing content
  and restores the exact former split position/share; redo detaches and floats the same pane
  again. Redock remains history-invalidating.
- C3-2ad routes context-menu/pointer whole-group float through a package-private manager entry
  point, preserving pane screen bounds and reusing the same pane instead of rebuilding a detached
  pane. Unresolved groups or runtimes without a manager retain the legacy direct path.
- C3-2ae records split/edge redock as a custom edit. Undo detaches the same pane and restores its
  floating stage geometry/options; redo finds the current floating handle and reapplies the same
  dock request. Group-placement redock still invalidates history until tab reconstruction is
  represented explicitly.
- C3-2af extends that inverse to group-placement redock: the edit retains the original floating
  pane and tab instances, re-registers the pane on undo, moves the tabs back in original order,
  recreates its stage at the prior geometry, and reuses the same request for redo. Closed/missing
  tabs make the edit inapplicable rather than partially restoring it.
- C3-2ag adds `DockArea.currentAnchor` and records non-main pane split/relocation as a custom edit.
  Keyboard pane moves use the manager when possible; undo detaches the pane from its new location
  and reattaches it at the captured original anchor, while redo repeats the relocation. Main-pane
  and detached-pane moves keep the direct path.
- C3-2ah routes context-menu New/Collapse Document Tab Group through `WindowManager`: new-group
  issues a `SPLIT_RIGHT` dock request, while collapse preflights every tab with `canDock` and then
  performs one `moveGroup`. Policy rejection is atomic and never falls back to a direct mutation;
  missing manager/content identity retains the legacy path. Editor tabs resolve their stable
  `EditorContent` id directly instead of depending on a global content-manager lookup.
- C3-2ah review resolution: `moveGroup` records reversible custom edits for docked, minimized and
  floating source panes, including tabs on loan to the sliding panel. Identity-less or otherwise
  non-restorable sources are ignored rather than mutated without undo. `DockArea.reattach` re-arms
  empty-pane cleanup, so redo after a restored pane releases it normally. Applicability uses
  floating state rather than Stage presence, allowing panes in the main window. Split/edge edits
  retain separate undo/redo selection so redo reactivates the moved content without disturbing the
  prior selection on undo. A second review pass classifies dock requests by their policy-resolved
  placement: genuine single-pane relocations invalidate history, while policy-refined group joins
  and split operations that empty a disposable source record the source inverse. Group-move gesture
  results distinguish unavailable identity from a consumed non-restorable rejection, and minimized
  undo restores the recorded sliding side/size plus the active lent tab. Final review resolution:
  custom dock redo uses the same source-state checks as group redo; FLOAT from a disposable source
  captures that inverse too; root-only layouts restore their original pane after deferred disposal;
  redo moves only the captured tab membership; and hidden floating stages run close cleanup without
  being re-shown.
- C3-3a consumes the persisted MAIN-window `WindowState.profileId` through a narrow validated store
  read before profile publication and frame/provider creation. Startup precedence is explicit profile,
  valid startup hint, valid restored profile, product default/fallback, then neutral fallback. Unknown
  ids fall through; malformed persisted tokens are ignored and logged. This closes the C2-6c
  MAIN-profile startup loop without claiming complete multi-window/session restoration.
- C3-3b adopts recreated detached session panes into `DefaultWindowManager` as floating windows.
  Restore preserves tabs, selection, bounds and pane kind, then registers a neutral `CLOSE_CONTENT`
  handle without policy re-evaluation or undo edits. Public handle close uses the normal unsaved-editor
  confirmation exactly once, including hidden windows, and publishes normal view/editor close lifecycles
  plus the surviving active-component context. Whole-pane float/redock normalizes the pane role in
  both directions; capture classifies floating/minimized/docked panes by location, preventing tab loss
  after redock or minimize.
  Legacy detached editor layouts infer editor kind, and invalid/extreme bounds are clamped to finite
  on-screen geometry. Per-window profile/decoration/option persistence and the versioned all-window
  session schema remain follow-up work.
- C3-3c resolves effective FLOATING/CUSTOM `WindowOptions` once at creation through the shared
  runtime product-policy/content-hint adapter. The selected profile and decoration are applied before
  the first stage show and retained by the window handle, so `WindowState.profileId()` reports the
  effective profile. Restored detached windows use the same pre-show callback. This slice covers
  stage decoration and profile metadata only; detached menu/toolbar composition and persisted
  per-window profile/options remain follow-up work.
- C3-3d passes the effective profile into detached-stage creation before bars are built. The window
  environment publishes it in the per-window service lookup, and IDE detached chrome intersects it
  with the legacy reduced menu/toolbar predicates while carrying the selected profile id for static
  action filtering. Raw/manager-less detached paths retain the legacy fallback. Detached region
  mounting, custom-window chrome and per-window option persistence remain separate work.
- C3-3e persists detached `profileId`, decoration, close policy and resizability in an optional
  marked pane field. Capture reads the manager's retained effective options; restore treats a valid
  declarative profile id as explicit ahead of content hints/policy and falls back per field for
  malformed or unknown values. Legacy lines remain readable; title stays content-derived, while
  icon/owner/modality are not persisted and use runtime defaults. Undecorated floating stages receive
  minimal drag, close and conditional resize chrome. Content activation re-shows hidden floating
  stages, providing in-session recovery for `HIDE`. Visibility persistence, original redock anchors,
  custom windows and the all-window schema are unchanged.
- C3-3f appends detached visibility to the optional `WINDOW_OPTIONS` field. Missing or malformed
  values read as visible, preserving legacy and C3-3e layouts. Capture records `Stage.isShowing()`,
  using neutral metadata for manager-less panes. Manager-backed hidden restore configures and adopts
  the stage without showing it or publishing its selection as active; a hidden persisted focus target
  falls back to MAIN, and the restore callback reports that pane's actual document after focus
  resolves. Manager-less stages have no public window handle; content/Open Views activation remains
  their recovery path. Empty hidden windows use explicit no-show cleanup so chrome is disposed and
  manager handles are invalidated without relying on `WINDOW_HIDDEN`. Original redock anchors, custom
  windows/visibility, public option/state visibility and the versioned all-window schema are unchanged.
- C3-3g appends an optional whole-group redock anchor to the marked detached options field. Capture
  translates the live `DockArea.Anchor` into depth-first indices of the persisted pruned dock tree;
  single-content floats and manager-less panes have no anchor. Startup pruning remaps or forgets those
  indices. Restore resolves them only after the exact recorded tree has been rebuilt, and adopts the
  floating pane with the resulting live anchor plus the tree shape and identity-ordered leaf snapshot;
  later structural mutations invalidate it. `REDOCK` close reattaches that same pane at its original
  side/share, including while hidden; without a usable anchor it retains the per-tab
  home/main fallback. Explicit `WindowManager.redock` remains request-driven, restore creates no undo
  edit, and redock success no longer depends on Stage visibility. Custom windows, anchors into
  minimized panes, persisted undo history and the all-window schema remain unchanged.
- C3-3h persists detached `DockGroupId` in a marked `GROUP_ID` field after window options. Capture
  writes the physical pane identity; legacy/malformed values allocate a fresh id. Saved ids are
  reserved before dock shaping, generated ids skip reserved/allocated values, and the first usable
  occurrence wins while live-primary collisions and duplicates receive fresh ids. Allocated ids are
  never reassigned during the process, including while a pane is unregistered for undo. Restore uses
  the same manager-backed and manager-less pre-show path, and `WindowId` preserves the group namespace.
  Docked/minimized identities, permanent-role float identity, custom/global window-id arbitration,
  persisted undo and the all-window schema remain unchanged.
- C3-3i persists live custom-window visibility and remembered bounds separately from legacy bounds.
  Session capture writes descriptors only for live `CustomWindow` handles and prunes closed ids;
  explicit close removes the descriptor immediately. When the product recreates the same `WindowId`
  through `createCustomWindow`, the manager applies saved visibility before first show and uses saved
  geometry only when both the persisted and current options remember bounds. Product content and all
  other options remain caller-owned. Hidden stages receive explicit finite dimensions before capture.
  Automatic content factories, opaque payload restoration and the all-window schema remain unchanged.
- C3-3j adds `CustomWindowProvider`/`CustomWindowRestoration` for product-owned content recreation.
  Capture extends live descriptors with opaque `WindowContentState.payload` and persists only live state
  (visibility, bounds, remembered-bounds flag and payload/layout chunk counts); title, decoration,
  profile, close policy and resizability remain product-owned and are no longer written. Legacy
  descriptors carrying those fields still load but their persisted values are ignored. Restore selects
  exactly one provider per stable id, skips missing/ambiguous providers and already-live ids, applies
  persisted bounds and visibility over the provider's current options, and shows visible windows without
  explicit activation after pane focus resolution. Unresolved ids retain their descriptors across
  capture, payloads and bounds use fixed-length hashed keys, persisted monotonic generations switch
  chunk sets only after complete writes, failed content saves preserve the last good payload, strict
  snapshot read failure prevents pruning, and post-provider failures close content/stages. Detached
  `WINDOW_OPTIONS` fields written by a newer schema are preserved verbatim across layout saves instead
  of being downgraded to `v1`.
- C3-3k adds registry-independent `LayoutXml.readNode`/`writeNode` for `LayoutNode` snapshots and
  persists custom `WindowContentState.layout` as a generation-matched sidecar. Capture stores the
  layout returned by `saveState()`; restore passes it unchanged to `CustomWindowProvider`. Malformed
  or oversized layout is dropped while preserving the rest of the descriptor. The shell does not
  interpret or apply custom layout; the versioned all-window schema remains unchanged.
- C3-4a starts the versioned all-window schema: `SessionState`/`SessionWindowState` in `api.shell`
  carry every window's stable id, kind and `WindowState` plus the active id without JavaFX types.
  `ViewStateStore` writes schema 2 session entries behind a completion marker and last schema flip,
  migrates the legacy single-window snapshot once as the canonical MAIN entry, retains the old keys
  as backup, preserves unknown future schemas without rewriting, and falls back deterministically on
  corruption, duplicates or a missing active id. The window system populates MAIN now; detached and
  custom entries move into the session in a follow-up slice.
- C3-4b adds `WindowSink.snapshotSession()` as the write-side session seam. The default wraps the
  existing main snapshot as the canonical MAIN entry, so current shells stay compatible. The window
  system persists the reported session, retains loaded non-MAIN entries the shell does not report yet,
  treats a previously reported window's absence as closed, treats an empty first report as a no-op,
  and retains a loaded non-MAIN active id for the default MAIN shape. Detached and custom restoration
  still uses the shell sidecars.
- C3-4c extends the shell's write side: `ShellApplication.snapshotSession()` reports every live
  `DockWindow` from `WindowManager.windows()` as MAIN, FLOATING or CUSTOM with its own `WindowState`.
  The focused window is active, falling back to the last active window and then MAIN (superseded by
  C3-5a's stage-focus tracking). Reserved,
  duplicate or non-canonical ids are filtered and a missing MAIN entry is synthesized, so product id
  collisions cannot abort save/quit. The session is layout/geometry-level; payloads, visibility and
  custom content stay in the sidecars, and restoring detached/custom entries from the session remains
  the next read-side slice. At that point a window restored and then closed before the first save
  could remain in the session copy; the C3-4g baseline supersedes that limitation.
- C3-4d extends `SessionWindowState` with the safe per-window options: visibility, title, decoration,
  close policy, resizability and remembered bounds. The shell fills them from the live floating and
  custom windows; schema 2 persists them with product-default fallbacks for older entries. Icons,
  owners and modality stay product-owned. Content payloads and custom content remain sidecar-owned
  until the read-side migration.
- C3-4e starts the read side for custom windows: `SessionRestorer` passes the versioned session to
  `DefaultWindowManager.restoreCustomWindows`, which lets a CUSTOM entry override visibility, geometry,
  profile, title, decoration, close policy, resizability and remembered bounds. The sidecar keeps the
  content payload and layout, and a missing entry falls back to the sidecar descriptor unchanged.
- C3-4f extends the read side to detached floating panes: `SessionRestorer` maps a FLOATING entry to
  its `DockGroupId`, overrides pane geometry and profile/decoration/close-policy/resizability/visibility
  before creation, and keeps the sidecar tabs, redock anchor and content. A missing entry keeps the
  sidecar values; a pre-options entry keeps the sidecar visibility/options while finite session
  geometry still applies.
- C3-4g captures a post-restore session baseline through the shell, so a restored window that the user
  closes before the first regular save is treated as closed instead of remaining in the session as a
  not-yet-reported entry.
- C3-5a adds the shell `FocusController`: real stage focus selects the active window, MAIN is the
  fallback when the active window hides or closes, and the component pane selects the active group
  (precise focus-within-window ordering for split groups remains future work). `ShellApplication` wires MAIN; `DefaultWindowManager` wires floating and custom stages.
  Session saves read the active window from the controller instead of sampling focus at save time.
  Keyboard focus and the global `ActiveComponentContext` behavior remain unchanged.
- C3-5b adds `ActiveComponent.LookupComponent` and publishes it when a custom window gains focus, so
  product-owned custom content drives the global action context like an editor or view. The global
  context keeps the last selection-bearing component when the custom lookup is empty.
- C3-5c adds keyboard/command equivalents for the existing pane operations: `ActionIds.MAXIMIZE_PANE`
  toggles the focused pane and `ActionIds.MINIMIZE_PANE` minimizes the focused group to its sliding
  side. Both reuse `SlidingArea` and no-op when the focused pane is not eligible.
- C3-5d routes those operations through `ViewAreaCapability`: a declared `WindowPane` supplies the
  pane's capability set, with neutral role/kind defaults when none is declared. Commands, context
  menu and the pane header share the same policy, so a denied maximize/minimize is disabled or hidden.
- C3-5f routes detach and group close through the same capabilities: `DETACHABLE` gates float/detach
  in the tab and Configure Window menus and drag-out detach, and `CLOSABLE` gates closing a whole
  group from those menus. The MAIN pane can detach individual tabs or float its group as tabs in a new
  window without detaching the main pane itself. Individual tab close and global document commands
  stay content actions, and dock/redock remains allowed so a detached pane can always return home.
- C3-5e adds `ActionIds.RESTORE_MINIMIZED` (Shortcut+Alt+U): it restores user-minimized groups
  last-minimized first without moving keyboard focus, is enabled only while such a group exists, and
  restores a maximized pane first. Persisted side/size/anchor data places groups correctly after a
  restart.
- C3-5g tightens slid-in focus: closing the slid-in tab of a minimized group returns focus to the
  previous pane (or MAIN) instead of leaving it on the hidden panel.
- C3-5i captures focus intent when a pane loses its last tab and uses it during unregistration: a
  focused docked pane's removal republishes the active component/group and moves focus to the
  component or last-focused remaining pane, then MAIN. Hidden detached teardown does not publish or
  steal focus, preserving the hidden-window restore behavior.
- C3-5j preserves move selection: moving content that was selected keeps it selected in the target
  group (including redo), while moving an unselected tab leaves the target's current selection. The
  content instance and lookup are unchanged because only the tab moves.
- C3-5k makes undo symmetric: undoing a selected move re-selects the content back in the source group,
  mirroring redo's target selection, and leaves unselected moves untouched. Undo/redo may reveal the
  content's window, unlike the non-activating move itself.
- C3-5l publishes the focus policy: `ActiveWindowContext` (api.shell 1.25) exposes the active
  `WindowId` and `DockGroupId` as observables through a service, fed by the shell `FocusController`.
  Products get window-scoped context without depending on shell internals.
- C3-5m puts the active `WindowId`/`DockGroupId` into the global action context alongside the
  selection-bearing content lookup, republishing on focus changes. Window-scoped commands can match
  them without looking up shell services themselves.
- C3-5n adds `ActionIds.CLOSE_WINDOW`: enabled only for a detached/custom active window, it closes
  that window through its configured close policy and never touches MAIN.
- C3-5o adds `ActionIds.HIDE_WINDOW` beside it, hiding the active detached/custom window without
  closing its content; both share the same guarded window lookup. C3-5p adds Shortcut+Shift+F4 for
  close; Hide Window has no accelerator, avoiding Replace in Projects.
- C3-5q adds window cycling: `ActiveWindowContext.openWindows()` publishes a read-only MAIN-first
  live-window list, updated as detached/custom windows appear and close; Next/Previous Window
  commands wrap through the showing windows, show the chosen window and are disabled with fewer
  than two showing windows.
- C3-5r adds the Window-menu window list as a dynamic section: one radio item per live window with
  its `DockWindow.title()`, marking and activating the current window; it follows the open-window
  list, active-window and each stage's title observables and disposes its listeners with the menu,
  so labels follow in-place title changes as well as window/focus changes.
- C3-5t adds `ActionIds.CLOSE_OTHER_WINDOWS`: enabled when a non-MAIN window other than the active
  one exists, it closes those windows through their close policies and never touches MAIN.
- C4-3c adds `DropRouter` in `platform.content` as the first routing/discovery primitive:
  handlers are discovered from `Lookup.getDefault()` and the `NbFx/DropHandlers` layer path;
  `resolve(...)` tries caller-supplied targets in priority order, returning the first handler
  whose target/source kind matches and whose evaluation is accepted. NbfxTabPane external-drag
  handlers now consult DropRouter for FILES/URIS/TEXT/NODES sources and CONTENT/GROUP/AREA
  targets (CONTENT resolved conservatively from the tab header under the cursor) before the
  legacy file-open fallback. NODES adaptation is conservative (intra-app Node gesture source,
  not a tab drag) and only tried after FILES/URIS/TEXT. Existing behavior is preserved when
  no handler accepts.
  `@DropRegistration`/`@DropRegistrations` write handler instances with target/source metadata
  to `NbFx/DropHandlers`; richer node payload adaptation and Escape-cancel semantics remain
  follow-up slices. CONTENT-target drags highlight the specific tab header; GROUP/AREA drags retain
  pane highlight.
- C4-3d adds `DropRouter.resolveDetailed`, preserving the first rejection without re-evaluating
  handlers, and accessible drop-result announcements through JavaFX accessible-text change
  notifications. Handler acceptance, legacy file-open success, rejection/no-handler, and missing
  content-host outcomes are announced; internal tab drags and navigator-owned drop targets stay
  silent.
- C4-3e extracts a neutral `ExternalDrop` payload from JavaFX `DragEvent` before routing. FILES,
  URIS, TEXT and NODES branches are directly unit-tested without internal `Dragboard` APIs.
  `FileDragAndDrop.localFilesFrom` now feeds routing for both native file lists and the private
  internal-navigator format, fixing internal file drags that previously reached only the legacy
  fallback.
- C1-R1 adds the runtime layout bridge. `PlatformLayout` registers the neutral `default` layout
  (`nbfx:explorer`/`nbfx:editor`, horizontal split 0.3, no duplicated capabilities), and
  `WindowCompositionResolver` selects the product `Product.layoutId()` layout from
  `LayoutRegistry` ahead of the neutral default and the legacy `NbFx/WindowLayouts` fallback. The
  new `LayoutSpec` path is authoritative: a product-defined legacy `default` or overridden explorer
  weight does not replace the neutral layout or its explicit divider; legacy trees are read only
  when no layout resolves or composes. `ShellApplication` passes its shell lookup so product
  providers are visible; duplicate product providers fail, while a missing product layout logs a
  warning and falls back to the neutral layout. `LayoutComposition` matches areas to declared panes
  with rank-ordered one-to-one matching across all areas (canonical hosted id, namespace-safe pane
  id, legacy area alias, then built-in kind fallback); pane kinds must agree, so non-editor areas
  never claim `MAIN` and product local names do not cross namespaces. It synthesizes deterministic
  unique `\w+` roles for product areas, retains uncovered declared panes sorted by position,
  preserves declared hosted areas and positions while applying layout display/empty policy/
  capabilities, and accepts only `MAIN` as an editor pane. Additional groups per area and slots
  become `DOCKED` startup placeholders that are dropped when still empty at startup completion
  (populated ones survive), and composition failures fall back to the legacy tree/weights with a
  warning. `PaneCapabilities` prefers the running composition's pane declarations and defaults cover
  a neutral layout without duplicated capabilities.

### 24. Review resolution: custom-shell composition contract

A custom shell is not just an arbitrary root. `ShellFrame` exposes:

- `root()`;
- `setDockRoot(Node)`;
- `ShellRegionHost regions()`;
- `close()`.

`OverlayHost overlays()` is added in C6-2 when `api.content` exists; C2-5 does not expose a placeholder
in the wrong module.

`ShellRegionHost` lets a custom frame discover, render, update and dispose declarative regions.
A shell presenting dockable content must mount the `DOCK` region or provide an equivalent public
`DockHost` adapter. `ShellRuntime` supplies region/focus lifecycle now and overlay lifecycle when
C6-2 lands, so custom shells do not reimplement default-shell behavior.

### 25. Review resolution: multiwindow and focus state machines

- Floating detaches a group/content without changing content ownership. An empty source group is
  removed or retained by `ViewArea`/product policy.
- `WindowClosePolicy` is explicit: `REDOCK`, `CLOSE_CONTENT` or `HIDE`. The compatibility/default
  floating-window policy is `CLOSE_CONTENT`; main-window close requests close/redock for all owned
  windows and may be vetoed by dirty content.
- Closing an owner window applies the same policy to owned floating/custom windows.
- Focus has three separate facts: OS-window activation, logical selection and keyboard focus.
  `FocusController` publishes window/group/content context and restores focus after float/redock/
  close/overlay dismissal.
- Transient interactive UI supplies a temporary Lookup override; menus use a context snapshot.

### 26. Review resolution: overlays and drag/drop

- `ShellRegionKind.OVERLAY`, `PresentationId.OVERLAY` and `OverlayHost` are distinct: window overlay
  slot, dockable overlay presentation, and anchored HUD layers.
- Overlay input modes are normative: `PASS_THROUGH` is non-focusable/mouse-transparent; `HUD` is
  informational/non-focusable; `INTERACTIVE` participates in focus/action context. Invalid
  focus/input combinations are rejected.
- Overlays follow their anchor across move/float/redock and are disposed with the owner.
- Internal content/group drags over dock affordances use `DockPolicy`; external/domain drags use
  `DropHandler`. `DropHandler.perform` receives the accepted `DropDecision`.
- Drop coordinates are local to the target root. Escape cancels and restores source/focus.
- Move/split/float/redock have keyboard/command equivalents.

### 17.1 Layout validation invariants

- Split children/dividers have matching arity; an N-child split has N-1 strictly increasing divider
  positions, each a fraction in `[0,1]`.
- A root is a `Split` or `Group`; a zero-content layout is represented by an empty `Group`, not a
  null or `Slot` root.
- Every group reference resolves and occurs once; unreferenced groups are invalid unless marked
  transient. Slot ids are unique within the tree.
- A group belongs to exactly one area; a `Slot` materializes a group in its declared area.
- `ViewArea.defaultPresentation` is inherited by groups unless overridden.
- Empty `DockPolicySpec` sets are unrestricted; a restricted dimension lists its accepted values.
- Group lifetime is `PERSISTENT`, `TRANSIENT` or `PINNED`; transient empty groups are normalized away.

### 27. Review resolution: compatibility and sequencing

This ADR deliberately supersedes #104's public-API compatibility recommendation: nbfx-owned APIs
may break, and old public APIs are deleted after consumer migration. Persisted session formats are
still migrated once with backup and deterministic fallback.

C0-2 creates the target module skeleton only. Existing API snapshots/signatures are reset in the
domain PR that deletes the old API, not before the replacement exists.

The existing `DockArea` interaction implementation is adapted as the first runtime host; its
split/minimize/maximize/drop behavior and tests are preserved.

### 28. Review resolution: chrome-profile composition

- `NbFx/ShellProfiles` contains immutable metadata only; it does not instantiate profile classes.
- `ShellProfileSpec` carries a stable id, optional `WindowKind`/decoration, a region allow-list and
  the system-menu-bar flag. `ShellProfileHint` is the neutral content/group lookup capability.
- `ChromeProfilePolicy` supplies product defaults by window kind and a fallback id. `Product` carries
  only the policy id, not executable shell state. `ChromeProfilePolicyProvider` exposes policies via
  NBM service lookup; exactly one provider must match a present product's id, while no product uses
  neutral defaults.
- `ShellProfileResolver` is pure and returns the selected profile plus effective decoration. Its
  precedence is explicit profile object, content/group hint, product default, policy fallback and
  neutral fallback. Unknown hint/policy ids fall through; duplicate declared ids and a missing
  neutral profile fail. Explicit legacy predicate profiles remain authoritative.
- Region metadata and profile allow-lists are intersected. Neutral region slots have no profile
  restriction so product-defined profiles can reuse them, including the runtime-owned `DOCK`.
- Existing `ShellChromeProfile` predicates remain valid. Their default id is `main`, and the new
  region predicate defaults to inclusive, so C2-6a is source-compatible.
- C2-6b publishes the selected main profile before provider/frame creation, applies the effective
  native/undecorated style before showing, and makes menu/toolbar/shell-region action reads
  profile-aware. Ambiguous multiple explicit profiles/hints fail. Null/blank profile
  queries mean all profiles; absent MIME/language/context dimensions still exclude restricted refs.
- C2-6c adds an optional `WindowState.profileId` with a source-compatible constructor and a
  missing/blank-key fallback in the state store, so a session round-trips the id. C3-3a now selects
  a valid persisted MAIN profile before frame creation; complete per-window/multi-window restoration
  remains C3-3.

### 29. Review resolution: docking policy area mapping

- PR #308 review: policy evaluation saw two different target area ids for the same editor pane
  because pointer/keyboard area-edge drops sent literal layout `PaneRole.MAIN` (`nbfx:main`) while
  moves, redock and restore used `DockRoles.layoutRole(...)`. With the neutral layout `MAIN` maps
  to `nbfx:editor`, so `acceptedAreas={MAIN}` rejected editor group moves, `acceptedAreas=
  {nbfx:editor}` rejected edge drops, and `allowCrossArea=false` treated an editor edge move as
  cross-area.
- Review fix: `NbfxTabPane.applySplitDrop` and `TabMover.moveTabWithManager` now route area-edge
  requests through `DockRoles.layoutRole(org.netbeans.api.nbfx.shell.PaneRole.MAIN)`. All runtime
  docking gesture routes therefore agree on logical layout area ids; the isolated legacy fallback
  still maps `MAIN` to `nbfx:main`/`NAVIGATOR` to `nbfx:side`.
- Policy semantics are documented and pinned: `DockPolicySpec.acceptedAreas` is checked only for
  non-floating placements against the explicit target area or the target group's resolved area; a
  floating or transient docked target group has no logical area in the current runtime and is
  rejected with `dock.policy.area` by a non-empty set, while `FLOAT`/`NEW_WINDOW` skip the area
  check and are governed by `allowFloat`. An unresolved source group does not trigger the
  cross-area rejection; structural validation remains authoritative. Rejections evaluate in the
  order kind, area, placement, mode, cross-area, float.
- Tests: `WindowManagerTest` now exercises a real neutral layout composition and policy (not the
  manual role resolver): pointer and keyboard edge drops, group moves, cross-area rejection, and
  redock accept/reject under `acceptedAreas={nbfx:editor}` and `{PaneRole.MAIN}` with
  `allowCrossArea` both enabled and disabled. `DockPolicyTest` covers area-less target groups and
  floating area-check bypass. The API module notes that its current policy/request vocabulary is
  toolkit-free; its T2-FX tier records the docking/UI contracts for CJAP-5.
- Release/upgrade note: `api.shell` 1.28→1.29 is binary incompatible (docking types moved to
  `api.docking`), so downstream modules must recompile. The runtime module rename
  `platform.workspace`→`platform.docking` can leave a stale
  `org-netbeans-modules-nbfx-platform-workspace.jar` beside the renamed jar; do a clean build or remove
  the stale jar when upgrading an existing cluster.

### 30. Review resolution: product descriptor and composition

- `product.yaml` is the single metadata source for runtime identity, title/icon/style, About,
  associations and packaging metadata. `product.yaml` does not describe modules, clusters or kits.
- The descriptor parser is strict and versioned (`schema: 1`); a typo must fail with source and key
  path rather than silently falling back. Unknown sections are rejected so schema extensions are
  explicit.
- Product modules keep API/SPI-only compile dependencies through generated providers; the internal
  descriptor loader/generator are build-time code in `platform.product`, while runtime
  `ProductComposition` lives in `platform.shell` so the shell runtime does not depend on SnakeYAML.
- Runtime product resolution is zero-or-one for the neutral/product-native split; duplicate or null
  providers fail before shell creation. The resolved metadata is published as `Product` in the
  shell lookup and `ShellContext.product()` before any frame provider runs.
- Product metadata owns static window identity when present: title, window icons, stylesheets and
  root style classes. Missing modules or resources warn and skip; they do not prevent startup.
  `ShellBranding` remains the behavioral overlay for live title, minimum size, empty-editor text
  and disposal; without a product it also supplies static identity. Token resources,
  About/diagnostics, installer icons, associations and secondary-window product defaults are
  forward-carried reserved fields for their owning slices (CJAP-3/CJAP-6/CJAP-7).
- The generated provider carries `@ServiceProvider` and the product module must declare its normal
  runtime lookup dependency; no priority, superseding or class-name selection is added.
- Family and variant metadata are build-time only: `Product` and runtime lookup contain no variant
  graph. A family declares one or more variants; each variant selects existing NBM clusters and
  optional kit modules and may override top-level product metadata. Omitted fields inherit the base;
  present fields/sections replace the base as a whole (no deep merge), and a variant without an
  explicit display name uses its effective product name. The schema rejects module/dependency/
  feature/pack keys so variants cannot become a parallel dependency graph or feature-pack manifest.
  `ProductDescriptorTool plan` emits the selected cluster/kit sets for downstream builds with
  property-escaped values, path-qualified selection errors and validated single/usage paths;
  overriding a variant `id` scopes only overridden resources to the new owner while inherited
  resources keep the base owner. Actual `nbfx.extra.clusters`/template wiring and kit closure
  validation remain CJAP-7.

### 31. Review resolution: lookup-scoped actions

- `api.actions` 2.9 removes the editor-document-specific `ActionRegistry.createScoped(String,
  ObservableValue<EditorDocument>)` and `CommandsProvider.createScoped(...)` APIs. Scoped command
  views are resolved only through `ActionRegistry.resolve(id, Lookup)` and
  `Command.forContext(Lookup)`; a window or clicked-node context is represented by a changing
  `Lookup`, so no action API names an editor document. The removal is binary incompatible for
  downstream providers and registry implementers; they must delete the overrides and expose
  context-bound commands through `forContext`.
- Editor active-document commands (`ActiveDocumentCommand`) now implement `forContext(Lookup)`,
  observing the document in that lookup and rebinding enablement/`selectedProperty` as the lookup
  or document changes. Shell close-document commands resolve their target from the lookup document;
  `FindUsagesCommand`, `GoToCommand` and `InspectMembersCommand` are context-sensitive commands
  bound to `EditorDocument`/context types. `SourceElement` and `IdeShellCommandResolver` build
  changing `ProxyLookup` contexts from their active-document observables and dispose only scoped
  views they own; canonical commands are never disposed. The obsolete `ScopedLayerCommand` is
  removed and detached-window scoped-command ownership stays with the existing sink.
- Review fix: layer-registered commands follow the global `ActionContext` unless they override
  `Command.scopesToActiveDocument()` to return `true`; the old `ScopedLayerCommand` document
  binding is not retained by default. `Command.scopesToActiveDocument()` opts document-bound
  commands (editor active-document commands, Find Usages, GoTo/Inspect, close-document) into a
  `ProxyLookup` that
  puts the window document first with the global `ActionContext` as fallback. Focus-driven commands
  (Build/Clean/Rebuild/Test/Run/Javadoc, Debug File) keep the default `false` and resolve against
  the global `ActionContext`, so with editor A active and project B selected in the focused Projects
  tree Build still targets B, matching `main`; with no editor the tree selection is used. A null
  window scope keeps canonical commands instead of binding them to an empty lookup.
- Review fix: nested `Command.forContext` on a `ContextSensitiveCommand` scoped view binds a new
  view over the inner lookup with the outer context as fallback, and `DispatchingCommand.forContext`
  forwards to both delegates and owns only the contextual children it created; region actions
  therefore honor their region lookup. `SourceElement` returns `null` when resolution yielded only
  the canonical command and no document-scoped view, so its direct-action fallback remains.
- UX/architecture review: clicked or window selection drives enablement and execution rather than
  the global selection; lookups without a required document yield disabled views; lookup listeners
  and dynamic scopes are released on dispose/close; toggle state follows the context document
  through a disposable listener (not an unmanaged `flatMap` binding) and detaches when the bound
  command is disposed; `forContext` removes its lookup listener if constructing the bound view
  fails; bound shell close commands dispose idempotently; and canonical/provider override
  precedence is preserved.
- Tests cover context-bound editor commands using the lookup document rather than the global
  command, lookup changes updating enablement and toggle state, source toolbar target changes and
  owned-view disposal, detached resolver caching/disposal plus resolver scope-following,
  document-bound scope taking precedence with global fallback when no document exists, focus-driven
  commands following live global selection while an editor is active, null-scope canonical
  resolution, nested scoped views, shell close commands resolving from context, and layer/provider
  resolution. The layer-backed `NodeContextMenuBuilder` wiring and removal of old
  `FileContextMenuContributor`/`ElementContextMenuContributor` APIs remain T5.4.

### 32. Review resolution: theme foundation

- `api.theme` is the public contract owner; the old public package in `platform.theme` moves there
  without split packages, and `platform.theme` keeps only its implementation package plus the
  legacy `NbfxTheme` engine facade (internalized in C6-3; no public package is exported by
  `platform.theme` since 1.2). The API module is toolkit-facing T2-FX, depends on `api.resources`
  and JavaFX plus `api.layer`/`org.openide.filesystems`/`org.openide.util` for its build-time
  annotation processors, and owns no engine state, CSS parsing or file I/O. Its
  `@ThemeTokenRegistration` and `@ThemeRegistration` processors live with their annotations in
  `api.theme`, so consumers depending only on `api.theme` generate their `NbFx/ThemeTokens` and
  `NbFx/Themes` layer entries.
- One stateful engine remains: `DefaultThemeManager` wraps the existing theme engine's preferences,
  bundled/user theme discovery, OS color-scheme following and window/scene application; legacy
  static changes fire an internal change event so the observable `Theme` stays in sync. Public
  mode/theme/accent changes and scope mutation are FX-thread-only and fail unknown ids
  deterministically. Scene application preserves token-default ordering and keeps the active accent
  overlay immediately after the theme sheet when both are available.
- Typed tokens are resolved snapshots over all registered component token stylesheets, then the
  theme, then the active accent overlay, with alias following and bounded cycle protection; token
  ids are CSS property names and typed accessors return empty for missing/unparseable values.
  Malformed CSS declarations without a value are logged and skipped instead of making
  `Theme.tokens()` throw, and remaining blank values are omitted; `length()` accepts unitless or
  case-insensitive `px` numeric lengths but rejects `d` suffixes and exponent notation; immutable
  token equality is symmetric with foreign implementations. `Theme.stylesheets()` lists the theme
  plus active accent overlay in application order; scopes prepend the common control stylesheet
  and component token defaults.
- Accent overlays are separate light/dark CSS resources under `platform.theme` selected by the
  effective theme mode, placed after the theme and before brand/content sheets. They define the
  whole accent token family and are checked for WCAG AA contrast in every bundled theme; the dark
  purple accent text was lightened during review to keep AA on canvas/hover surfaces.
- Bundled theme CSS and the template match `.root, .nbfx-theme-scope`; token-provider docs and
  user overlays follow the same selector so scoped subtrees get their values. Scopes add that class
  only temporarily and remove exactly the stylesheets/classes they added, so host scenes are never
  mutated and pre-existing entries stay. Scopes include the common control stylesheet so stock
  controls are styled inside a host that did not install the global theme, reject off-FX mutation,
  and must be closed; manager-following scopes subscribe through a weak invalidation listener so an
  unreferenced scope cannot be pinned by the manager or keep being restyled.
- UX review fixes: host-owned stylesheets/classes are preserved by scopes; unknown theme/accent ids
  report available choices; token parsing failures and blank declarations return empty/skip rather
  than throwing; accent changes reapply through the engine and update observable themes/scopes
  live; scopes follow manager changes through a weak listener and are idempotent on close; the
  registration processor moved with its annotation; public API members carry `@since 1.0`.
- Known follow-up kept explicit: `platform.design` has not started. C6-3 migrated production call
  sites off the legacy static facade and internalized `NbfxTheme` (section 39); `HostTheme` wiring
  landed in section 38; product `themePolicyId` wiring landed in section 40; declarative
  `@ThemeRegistration` themes landed in section 41.

### 33. Review resolution: product composition follow-ups

- Product/`ShellBranding` ownership is explicit: `Product` owns static window identity (base title,
  window icons, stylesheets, root style classes); the selected `ShellBranding` still supplies the
  behavioral hooks (`titleProperty`, minimum width/height, `emptyEditorText`, `dispose`) in both
  product and no-product paths. The initial title is the product name (or `branding.title()`
  without a product); later non-null `titleProperty` changes override it and a null change restores
  the base title, while the observable's initial value is not applied as a startup override. Tests
  cover product-only, branding-only and both, including initial-value, null and clearing changes.
- `ProductComposition` moved from `platform.product` to `platform.shell`; `platform.shell` no
  longer depends on `platform.product` or SnakeYAML. `platform.product` is build-time T0 tooling
  (`tier=T0`) with no friend package; the shell test asserts the YAML/tooling classes are absent
  from the shell runtime classpath.
- `ResourceRef` resolution uses the owning `ModuleInfo` class loader. The descriptor loader
  requires `ProductIdentity.id` to be a NetBeans module code-name base and uses it as the resource
  module; missing/disabled modules and missing paths warn and skip. Tests resolve the same path
  through two different modules and cover missing module, disabled module and missing path.
- `ProductDescriptorTool` is wired into `ant product-validate` and `ant product-generate` on the
  built module jars, and the annotated sample is
  `nbfx-platform/nbfx.platform.product/sample/product.yaml`; docs state the classpath and the
  post-`ant build` prerequisite. Numeric `version` values fail with a quoting hint.
- Descriptor fields without a current consumer (`aboutLogo`, `about`, `tokenResources`,
  `installerIcons`, `associations`) are documented as reserved/forward-carried with their owning
  slices, and the reference no longer claims About icons are applied today.
- Follow-up fixes: embedded shells apply `ShellBranding.emptyEditorText()` from their supplied
  lookup to the main pane placeholder (and `ContentManagerService` applies the default lookup
  branding for its standalone main pane); `platform.product` is autoload-only build tooling so
  SnakeYAML is not loaded in
  the runtime shell; the provider generator requires its package to be in the product module
  code-name namespace; `emptyEditorText` is selected from the shell context lookup and applied to
  the main editor placeholder; `ProductIdentity`/`ResourceRef`/`WindowOptions` document module
  ownership; invalid variant family ids report `$.family.id`; and the sample descriptor is loaded
  and validated by a test.

### 34. Review resolution: embedded shell mode

- `ShellEmbedding` is a host-owned mount, not a second shell runtime: the host keeps its stage,
  scene and theme, mounts `root()`, and calls `close()` on the JavaFX Application Thread. The
  platform factory is resolved once from the global lookup; the supplied composition lookup is
  explicit and can layer overrides over `Lookup.getDefault()`.
- The embedded shell reuses the full composition path (product metadata, layout, panes, custom or
  neutral frame, profile/policy, regions, toolbars, actions, content/window managers) and publishes
  the per-shell context. It has no `Stage`/`Scene`/`ShellWindow`, so pane-provider contexts expose
  no shell window and no window title/icons are set; product identity/style and stylesheets remain
  available through `ShellContext.product()` and `ShellEmbedding.stylesheets()`.
- Theme neutrality is enforced in the shell's own paths: the active docking runtime records whether
  panes apply the NBFX theme (embedded false), `NbfxTabPane` only adds its component stylesheet when
  theme-neutral; embedded primary panes defer component-stylesheet installation and removal to
  `EmbeddedShell` (which inserts it before a host theme and tracks the scenes it inserted into),
  custom windows use the manager's theme policy, and shell dialogs skip theme attachment through the
  manager. Embedded mode never creates an app-owned scene, so it must not install global theme
  listeners or change a host scene's color scheme; editor, output and popup/dialog components
  migrated in section 39 use `ThemeManager.attachIfInstalled` and stay theme-neutral in embedded
  hosts.
- No session or process lifecycle is taken over: embedded open/close does not read/write `AppState`,
  restore/save sessions, register a shutdown hook, publish `ShellWindowProvider`, dispatch global
  `@OnUiReady`, install the application menu or call `Platform.exit`/`LifecycleManager.exit`.
  `close()` is idempotent, detaches the root from a `Pane`/`Group` parent, removes the component
  stylesheet from the host scene, disposes frame/regions/toolbars/windows/content/provider panes and
  clears the active runtime. The one active shell runtime per JVM constraint is enforced when
  opening an embedded shell (a second open fails with `IllegalStateException`), and runtime
  disposal clears the active slot so reopening after close works. A future per-instance
  static-free docking registry will lift the constraint in C8.
- Review fixes: embedded startup completes the runtime startup layout so empty docked placeholders
  collapse; embedded close calls `DockWindow.dispose()` so HIDE-policy custom windows and their
  content are released; the embedded window manager omits the MAIN window rather than exposing the
  host stage as closable/hideable; a failed frame setup clears its fields before rollback so frame
  and region host are closed once. `ShellEmbedding.close()` documentation states that open content
  is discarded without confirmation and `context()` returns null afterwards; without a product the
  embedded path does not consult `ShellBranding` identity hooks beyond the behavioral
  `emptyEditorText()` applied from its lookup.
- UX review fixes: component stylesheet precedes host sheets so host themes win; product stylesheet
  resolution is cached and missing resources warn/skip; `ShellEmbedding` exposes the stylesheet list
  for hosts that want explicit ordering; close clears static listener/runtime/platform state and
  removes the component stylesheet only from host scenes into which the embedded shell inserted it,
  including a scene from which the host detached the root before close, while retaining a
  host-owned copy; repeated host open/close cycles do not leak; custom windows and dialogs follow
  the same theme-neutral policy as the host root.

### 35. Review resolution: content sources and source routing

- `api.content` 1.7 adds the neutral `ContentSource` record (`TransferKind` plus a data `Lookup`,
  with `of(kind, Lookup)`/`of(kind, Object...)` factories) and `SourceHandler` (`sourceKinds()`,
  default `priority()` and `canHandle()`, `open()` returning one or more `Content`s). Base content
  remains file-optional: sources travel through lookup data (files, URIs, text, multi-file,
  content/nodes or product-defined kinds) rather than requiring a `FileObject`.
- `ContentManager.open(ContentSource)` is an additive default entry (source-compatible for custom
  managers); `platform.content.DefaultContentManager` overrides it. `SourceRouter` in
  `platform.content` discovers `SourceHandler` services from the global lookup, orders them by
  priority then implementation class, filters by source kind and `canHandle`, and stops at the
  first matching handler. The handler must return a non-empty, non-null list; null/empty results,
  throwing `priority()`/`sourceKinds()` and a null `sourceKinds()` set fail deterministically
  without fallback. The manager opens every returned content in order, activates the first result
  even if another content was active, and on a duplicate id reuses the open instance while
  disposing the newly created candidate; a cleanup failure is logged without failing the opened
  content; no matching handler throws `ContentCreationException` naming the source kind.
- Review fixes: avoid type-specific file dependencies in the base API; make handler ordering
  deterministic by priority then implementation class; validate returned lists/nulls/duplicate ids
  so a bad handler cannot partially open content; wrap runtime handler failures in
  `ContentCreationException` with handler/source context; reject null varargs source data; keep
  existing custom `ContentManager` implementations compiling; and route multi-file/multi-result
  sources through one contract instead of opening only the first content. The standalone slice
  numbers `api.content` 1.7 from the current `main` floor.
- Tests cover source factories/lookup data including null rejection, handler defaults,
  file/URI/text/node/multi-file/system routing, priority/predicate/class-name ordering,
  unknown/empty/invalid/runtime-failing handlers, multi-content opening and `MockLookup` service
  discovery. Editor/file-open call-site migration and `Document`/`EditorProvider` integration remain
  follow-up T4 work.

### 36. Review resolution: toolkit-free explorer model

- `api.nodes` 1.1 adds the M-tier explorer model: `NodeModel extends Lookup.Provider` (id, display
  name, optional `ResourceRef` icon, child model and typed lookup), `ChildrenModel` (immutable
  children snapshot plus change listeners and a shared empty model), functional `ChildFactory` and
  immutable `ExplorerContext` (ordered selection copy, merged lookup and nullable focus owner).
  The module depends only on `api.resources` and `org.openide.util.lookup`; there is no JavaFX,
  `Action[]`, `DataObject` or `DataNode` type.
- Defaults keep simple nodes concise: icon is `null`, children is `ChildrenModel.empty()` and the
  lookup is `Lookup.EMPTY`. `SimpleNodeModel` and `SimpleChildrenModel` give headless products/tests
  ready implementations; `SimpleNodeModel` maps null children/lookup to empty and rejects null or
  blank ids/names (NPE vs IAE). `SimpleChildrenModel` rejects null nodes, returns immutable
  snapshots, is thread-safe for snapshots, notifies only on actual list changes on the calling
  thread and isolates/logs a failing listener so remaining observers still run. `ExplorerContext`
  rejects null selection/lookup/selected nodes and null or duplicate selected ids, and exposes
  `empty()`.
- UX/architecture review: keep the model toolkit-free and headless so structure/navigator models
  can be tested without starting JavaFX; publish selections as one immutable context instead of an
  `Action[]`; validate unique selected node ids so one logical node cannot appear twice in a
  selection; keep IDs and display names validated for simple nodes; document simple-node
  null/empty normalization and listener thread/exception behaviour; and keep the public surface
  small (no renderer or context-menu types in this slice). `NodeView`, scoped action/context-menu
  wiring and explorer consumers remain follow-up T5 work.
- Tests cover leaf defaults, simple node metadata/lookup/null-blank validation, child snapshot
  immutability, single notification per change, listener removal/null rejection and failing-listener
  isolation, functional child-factory tree traversal and `ExplorerContext`
  copying/null/duplicate-id validation/emptiness.
- Follow-up fixes: `NodeModel` exposes metadata change listeners, `SimpleNodeModel` supports mutable
  display name/icon and the lazy `withFactory` consumer of `ChildFactory`; `ChildrenModel` documents
  non-blocking snapshots and cross-thread listeners; `SimpleChildrenModel` rejects duplicate ids and
  copies input defensively.

### 37. Review resolution: default NodeView renderer

- `api.views` 1.14 adds the T2-FX `NodeView` contract (`Kind` tree/list/tree-table/table, `node()`,
  `setRoot()`, `selection()`, `setContextMenuBuilder()`, idempotent `dispose()`),
  `NodeContextMenuBuilder` (returns fresh items for an `ExplorerContext`) and the
  `NodeViewFactory` platform service contract (`defaultFactory()` resolves the service). The
  module depends on `api.nodes` 1.1.
- `platform.nodes` registers `DefaultNodeViewFactory` as a `NodeViewFactory` service and implements
  `DefaultNodeView` over `TreeView`, `ListView`, `TreeTableView` and `TableView`: icon/name cells
  (with themed `ResourceRef` icons and graceful missing-resource handling), multiple selection,
  `ExplorerContext` with merged selected/focus lookups, lazy tree/tree-table expansion with
  `ChildrenModel` subscriptions and child refresh, context-menu builder hook, accessible control
  and cell names and FX-thread enforcement. `setRoot(null)` and `dispose()` release subscriptions.
- UX/architecture review fixes: tree/tree-table selection models select `TreeItem` rather than
  `NodeModel` (mapped back to node values for `ExplorerContext`); the focus owner comes from each
  control's focus model (with focus-model listeners), not merely the first selected node;
  list/table selection is preserved across child-model refreshes like tree/tree-table; child
  listeners are detached on dispose/root replacement and stale listeners ignore updates;
  table/tree-table use one named display column; `ResourceRef` icons resolve through the owning
  module's class loader (and missing module/resource/dark icons are skipped/logged at fine level
  instead of breaking cells); a failing context-menu builder is logged and yields an empty menu;
  dispose clears selection state; and the renderer is discovered through the public service so
  product code never imports `platform.nodes`.
- Tests cover the API contract/service discovery, all four kinds, hierarchy expansion, multiple
  selection, focus-owner tracking, merged lookup publication, child-model refresh/detachment and
  list/table selection preservation, context-menu population/failure, module icon resolution/dark
  fallback, and FX-thread enforcement. Custom cells, badges, DnD, inline rename,
  grouping/filter/sort and the layer-backed context-menu migration remain T5 follow-up.
- Follow-up fixes: `NodeView.selectionProperty()` and `setActivationHandler` expose observable
  selection and Enter/double-click activation; `dispose()` clears roots/items and guards late
  expansion or metadata callbacks; node metadata refreshes are coalesced off FX, resolved icons are
  cached including missing dark variants, and controls carry kind-specific accessible roles/names.
- Activation follow-up: double-click activates only on a non-empty cell body (not headers, scroll
  bars, empty space or the tree disclosure arrow), Enter is consumed only when a node is activated,
  and the selection property compares selected nodes/focus owner before publishing so merged
  lookup identity does not trigger spurious changes. Non-FX child/structural notifications coalesce
  per item; `SimpleNodeModel.withFactory` calls the factory under a dedicated lock and documents
  that visible-child expandability checks may realize child factories; new `api.nodes` 1.2 members
  declare `@since 1.2`.

### 38. Review resolution: embedded host theme scopes

- Manager-active scopes and explicit host scopes are distinct contract modes: `createScope(root)`
  follows the manager's observable active theme; `createScope(root, theme)` is an independent
  host-owned scope that changes only via `ThemeScope.setTheme` and never listens to global theme
  changes. Both enforce FX-thread mutation, add common controls + component token defaults +
  theme/accent only on their `Parent`, preserve host stylesheets/classes and close idempotently.
- `EmbeddedShell` consumes `HostTheme` from the supplied lookup by applying an explicit scope to the
  embedded root; it never looks up a host theme from the host scene, never writes host scene
  stylesheets or properties, and closes the scope on `close()`/rollback. A null host theme or a
  missing `ThemeManager` service fails construction before an active runtime is left behind.
- Custom `Theme` implementations may declare `ResourceRef`s owned by other modules; built-in theme
  resources use the owning theme class loader, user overlays use the documented `nbfx.themes`
  pseudo-module, and other references resolve through the owning module's `ModuleInfo` class loader
  (no system/context class loader fallback). Missing module/resources are logged and skipped by the
  scope rather than throwing at apply time. Theme scopes precompute stylesheet URLs and tokens
  before mutating the root, so a bad theme cannot leave a partially applied scope.
- UX review: hosts publishing `HostTheme` get correctly themed stock controls and tokens inside the
  embedded root while keeping their own scene theme untouched; absent `HostTheme` remains neutral
  and lets the host style the scene or returned stylesheets itself. At this revision the host theme
  was a snapshot and only the embedded root was scoped; section 42 adds observable
  `HostTheme.themeProperty()` and live host-theme scopes for custom/floating windows, detached
  stages, shell dialogs and popups. `api.theme` is 1.1 with `createScope(Parent, Theme)` documented
  as `@since 1.1` in `apichanges.xml`; dependents requiring the explicit scope declare the 1.1
  floor.
### 39. Review resolution: theme call-site migration and internalized runtime

- `ThemeManager` separates application-wide installation from scene/dialog attachment:
  `install()`/`dispose()`/`isInstalled()` own OS-scheme and window-following lifecycle, while
  `attach(Window)`, `attach(Scene)` and `attach(DialogPane)` apply the active theme to a given
  target and track live changes. `attach(Scene)` never installs application-wide following;
  `attachIfInstalled` is a no-op for optional components when no application theme is installed,
  keeping embedded hosts neutral. `dispose()` releases application-wide listeners, window/dialog
  attachment listeners and tracked scenes. Attaching the same window or dialog pane again is
  idempotent and re-applies the current theme without registering a second listener.
- `SCENE_THEME_PROPERTY` is the public scene-property signal for components that cache resolved CSS
  colors. `CodeEditor` and `ConsolePane` listen to it; completion/breadcrumb popups, `CodeEditor`
  attach, and `ProjectProblemsUi` use `attachIfInstalled`; `ShellApplication` is the sole owner of
  `install`/`dispose` for standalone windows and shell dialogs/custom windows/panes attach via the
  manager; the internal View > Theme menu uses the manager for mode, theme and accent selection.
  The embedded shell continues to use explicit `HostTheme` scopes and never calls install.
  Components no longer self-install the theme: applications using editor/output/dialog modules
  without the standalone shell must install a manager or provide a host scope, documented in the
  release notes and `apichanges.xml`. Optional popup components own separate scenes and are not
  covered by the embedded root host scope at this revision; section 42 adds embedded host-theme
  popup scopes.
- `platform.theme` 1.2 removes its implementation package from `<public-packages>`; consumers
  declare `api.theme` as their compile API dependency and keep `platform.theme` 1.2 as runtime
  implementation (the module's service and bundled resources). `NbfxTheme`, `ThemeTokenRegistry`
  and `ThemeMenuFactory` are internal implementation; `NbfxTheme.apply(Scene)` no longer implicitly
  installs global listeners. Existing internal theme-engine tests remain package tests and
  `ThemeManager` tests cover lifecycle, idempotent attachment, neutral hooks and listener cleanup.
  `api.theme` is 1.2 with `@since 1.2` on the lifecycle/signal/attachment additions and an
  `apichanges.xml` entry; modules using them declare the 1.2 floor.
- Review fixes: `ShellApplication.start` unbinds lifecycles (and disposes theme installation after
  install) when manager lookup/install or `prepare()` fails. UX review: standalone
  shell/editor/output/dialog flows keep live theme updates and dialog theming; embedded hosts and
  their editor/popup/dialog children no longer install or mutate a host theme. In embedded mode
  without a `HostTheme` or explicit stylesheet, component CSS tokens remain intentionally
  unresolved until the host supplies its theme. Disposing the manager leaves later scenes and
  detached dialog/window replacements untouched so shutdown does not re-theme host or closing
  windows.


### 40. Review resolution: product theme policy wiring

- `ThemeManager.configure(ThemePolicy)` validates the default theme against available themes,
  each shipped accent against built-in accent schemes, and a concrete `LIGHT`/`DARK` mode against
  the default theme's color scheme before changing policy or selection state; invalid policies fail
  with actionable `IllegalArgumentException` without mutating the active theme, accents or
  `policy()`. With `SYSTEM` the OS selects light/dark and the configured default theme is used when
  its scheme matches the OS, otherwise the matching brand palette is used; section 42 adds an
  optional paired `alternateDefaultTheme` and live OS-scheme following while the theme remains
  policy-seeded. `policy()` exposes the active policy; `dispose()` clears it so a stopped
  standalone shell does not leak policy into a later embedded or neutral shell in the same JVM.
- Fresh profiles take `defaultTheme`, `mode` and the first shipped accent (an empty shipped-accent
  list exposes only `default`). Explicit user selections are preserved when `userSelectable` is
  true, while selections no longer allowed by the policy fall back to policy defaults. Policy
  defaults are written with internal selection markers distinguishing them from user choices, so
  a later product default change applies unless the user explicitly chose a value; legacy stored
  preferences without markers still count as user choices. Fixed policies (`userSelectable=false`)
  force defaults and clear user-choice markers, and reject theme, mode and accent mutations with
  `IllegalStateException`; accents outside `shippedAccents` are rejected deterministically even
  when selection is allowed. Accent changes reapply through the engine without marking the mode as
  a user choice.
- `WindowThemePolicy` resolves exactly one `ThemePolicyProvider` matching
  `Product.themePolicyId()` from the shell lookup; a missing provider fails with the policy id.
  `ShellApplication` configures the manager before creating the main scene and releases lifecycle
  bindings and theme installation if product resolution or policy configuration fails. Every
  product declaring `themePolicyId` must ship a matching `ThemePolicyProvider` (documented in the
  reference); embedded shells do not configure the application manager because the host owns the
  theme.
- UX review: fixed product policies expose current selections with disabled View > Theme menu
  controls (including the accent submenu) instead of throwing on click; accent menus list only
  shipped accents; mismatched default-theme/mode pairs are rejected instead of silently showing a
  different palette; fresh policy defaults remain updatable across product releases without losing
  explicit user choices. Tests cover fresh-profile seeding, policy-default updates, preserving
  selectable user choices, legacy stored choices, fixed-policy enforcement, invalid-policy
  no-mutation (including mismatched mode), off-FX rejection, menu disabling/filtering, SYSTEM
  palette selection, policy clearing on dispose, startup wiring, missing-provider failure cleanup
  and missing-provider determinism.
- `api.theme` is 1.3 with `configure`/`policy` documented as `@since 1.3` in `apichanges.xml`;
  dependents requiring product policy configuration declare the 1.3 floor.


### 41. Review resolution: declarative theme registration

- `api.theme` 1.4 adds source-retained repeatable `@ThemeRegistration`/`ThemeRegistrations` on
  types (`id`, optional literal `displayName`, concrete `mode` defaulting to `LIGHT`, and
  class-relative `stylesheet`) and `api.layer` 1.13 adds `LayerPaths.THEMES`. The annotation
  processor lives with the annotations in `api.theme` (not `platform.theme`), validates ids
  (file-safe atomic tokens; slash, backslash, control, whitespace, comma and forbidden filename
  characters rejected; `template` rejected as reserved), class-relative stylesheet paths
  (trimmed, no leading slash, backslash, control/forbidden characters or empty/`.`/`..` segments)
  and that the stylesheet exists on the compilation classpath, concrete `LIGHT`/`DARK` mode
  (`SYSTEM` fails compilation), single-line literal display names (no bundle-key lookup) and
  duplicate ids per compilation, and writes `NbFx/Themes/<id>` with `owner`, `stylesheet`, `mode`
  and trimmed `displayName`. Duplicate ids across modules are not detected: the processor runs
  per compilation and the merged layer keeps one `NbFx/Themes/<id>`, so layer order decides.
- The internal `ThemeRegistry` reads layer entries, resolves the owner class and class-relative
  stylesheet, caches results until `NbFx/Themes` changes, sorts by id, and skips malformed
  metadata/wrong attribute types, invalid ids/paths/modes/display names, missing classes or
  resources, reserved `template` and bundled-id collisions with warnings without breaking
  startup or menus. `ThemeRegistrationSupport` mirrors the validation rules for runtime entries;
  the `api.theme` processor keeps its own copy because it cannot depend on `platform.theme`.
- Registered themes integrate at every engine boundary: `NbfxTheme.themes()` includes them;
  `displayName()` uses registered or derived readable names; `colorScheme()` uses declared mode
  after brand overrides (before user sidecars); `ThemeResources.themeRef/resolve/themeUrl`
  resolve classpath and `nbfx.registered-themes` pseudo-module references; token snapshots read
  registered CSS plus accent overlays; `isThemeSheet` recognizes registered sheets and the URL
  previously recorded on the scene, so switching removes stale sheets and removing a selected
  registered theme cleans its sheet on the next reapply/switch even after the registry forgets
  it; `ThemeManager` selection/policies, `ThemeScope`, embedded host scopes and the View > Theme
  menu work unchanged. A user overlay with the same id in `nbfx-themes` replaces only the
  stylesheet while registered mode/name remain authoritative. Section 42 makes registry
  invalidation clear token caches and reapply immediately, and adds a parity test over the
  processor and runtime validators.
- UX review: invalid, missing or colliding registrations cannot break discovery, menu rendering or
  startup; blank display names derive readable labels; selecting a registered theme switches to
  its declared concrete mode; fixed product policies disable menu controls and reject mutations
  while accepting a registered default theme; deleting the selected registered theme's layer
  entry and reapplying removes its stale sheet and applies the bundled fallback. Tests cover
  annotation contract and defaults, processor output/discoverability/validation, runtime registry
  defensive skipping and caching, cache invalidation, selected-theme removal recovery, and live
  manager/token/scope/policy integration. `api.theme` is 1.4 with `@since 1.4` on the annotation
  types and an `apichanges.xml` entry; `api.layer` is 1.13 with `THEMES` (`@since 1.13`) documented;
  dependents requiring registered themes declare the 1.4/1.13 floors.


### 42. Review resolution: theme runtime, live host scopes and token robustness

- `HostTheme` adds a default `themeProperty()` observable (a constant property holding `theme()`
  for existing snapshot hosts) and `api.theme` becomes 1.5 with the `@since 1.5` tag,
  `apichanges.xml` entry and dependent floors raised to 1.5 in `platform.theme` and
  `platform.shell`. `HostThemeSupport` in `platform.shell` tracks each registered scope, applies
  the current host theme through the explicit `ThemeScope` factory, and on property changes
  updates every live scope through `ThemeScope.setTheme`. `EmbeddedShell` registers its root and
  installs the support into the active `DockRuntime`; custom windows, detached `NbfxTabPane`
  stages and shell dialogs register through the `Docking` hook and release their scopes on
  hide/dispose (reapplying on show). Popup windows are watched through `Window.getWindows()`
  and scoped only when their owner window is an embedded shell window or their owner node lies
  inside a shell-scoped root; hiding removes the popup scope. The host scene stylesheets and
  properties remain untouched, and close/rollback releases all scopes and listeners.
- Theme tokens are parsed and cached in a background `CompletableFuture` keyed by theme id,
  accent scheme, dark flag and the current token stylesheet list; `DefaultTheme` prefetches and
  reads the cache without loading CSS on the FX thread. A daemon `WatchService` on the user
  `nbfx-themes` folder clears the cache when an overlay `.css` or sidecar `.properties` changes;
  theme/token layer invalidation also clears derived token caches. `ThemeRegistry.invalidateAll()`
  additionally reapplies the active theme (`NbfxTheme.reapply`) on the FX thread, deferring with
  `Platform.runLater` when called off the FX thread and ignoring an absent toolkit, so a removed
  selected registered theme loses its stale stylesheet immediately and a new registration enters
  live scenes; the registration recovery test no longer calls `reapply()` manually.
- `ThemePolicy` gains an optional `alternateDefaultTheme` record component for the opposite color
  scheme while retaining the 5-argument constructor. `ThemeManager.configure` validates that an
  alternate exists, differs from the default and has the opposite scheme before mutating state;
  `SYSTEM` and explicit mode selection pick the policy default matching the effective scheme, and
  while the user has not explicitly chosen a theme the manager follows live OS scheme changes
  through the platform scheme property (with an internal test override shared by `NbfxTheme`).
  Invalid policies remain no-mutation, fixed policies still enforce defaults, and legacy/current
  explicit user theme choices are preserved.
- `ThemeRegistrationSupport` documents that the `api.theme` processor retains its own validator
  copy; `ThemeRegistrationParityTest` in `platform.theme` loads the processor validators and
  asserts identical decisions for shared valid/invalid id, stylesheet-path and display-name
  vectors (including nulls and control characters). Tests cover live host theme propagation to
  root/custom/dialog/detached/popup scopes and their close/reopen lifecycle, edited user-theme
  token invalidation through the watcher, background token loading/cache reuse, paired policy
  defaults across OS scheme and mode changes without marking user choices, visible immediate
  registered-theme recovery, and validator parity. Reference, implementation plan, PLAN rows,
  `api.theme`/`platform.theme` `apichanges.xml` and figures are updated; `platform.theme` is 1.4
  as the internal runtime and API snapshot top-level types are unchanged.
- Runtime review follow-ups: only the active theme is prefetched by the manager (`themes()` lists
  without parsing every theme); `Theme.tokens()` documents that its first cold-cache access may
  wait for the background parse while later accesses are cached; failed parse futures are evicted
  so the next access retries; live scopes subscribe weakly to token invalidation and reapply the
  current theme when a user theme file changes; and off-FX `ThemeRegistry` invalidation coalesces
  burst reapply requests into one FX-thread reapply.


## Consequences

- Public API breaks are accepted and coordinated by domain.
- Old APIs are deleted after consumer migration, not deprecated indefinitely.
- Persisted session data may be migrated once; public compatibility APIs are not retained.
- The default shell becomes a reference implementation, not a subclassing framework.
- Shell, layout, content, theme and extension state are per application instance.
- Implementation starts with pure model/layer contracts before UI runtime changes.

## UX invariants

- product-native appearance is supported without T0 imports;
- keyboard/focus/action behaviour is consistent across default and custom shells;
- every drag/drop/split/float operation has a keyboard/command alternative;
- HUD input never steals map/content gestures unless explicitly interactive;
- empty and first-run layouts are useful;
- all user-visible strings are bundle keys;
- a11y, RTL, high contrast and reduced motion are designed with the interaction model.

## Open questions

- exact `ViewArea` type/template model;
- whether `PaneKind` remains a closed enum;
- final `WindowStateStore` naming;
- `NodeView` module placement;
- cross-window content routing ownership.

These do not block the pure layout/model first slice.
