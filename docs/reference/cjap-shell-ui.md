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
# CJAP Shell/UI target reference

Status: target design, 2026-11-24.
Applies to: the nbfx platform delivery (CJAP).
Implementation plan: [`../plan/cjap-shell-ui-implementation.md`](../plan/cjap-shell-ui-implementation.md).
Alignment source: [gluonhq/nbfx#104](https://github.com/gluonhq/nbfx/issues/104).

This document is the target reference for the nbfx shell, layout, content, chrome, window,
theming and UI extension APIs. It describes the intended public contracts and declarative
layer model. It is not a claim that the APIs already exist.

## 1. Scope and goals

CJAP lets a product:

- define its identity, icons, version, About data and packaging metadata;
- own its window layout and visible shell;
- use a neutral default shell or provide a custom `ShellFrame`;
- compose menus, toolbars, ribbons, branding bars, status bars and overlays declaratively;
- register actions once and reference them from every surface;
- host arbitrary content, views, editor documents and HUDs;
- float content into standard or custom windows;
- style every surface through themes, brand layers and scoped styles;
- use NBM modules/clusters/kits as the only composition mechanism;
- use only public API/SPI, never T0 implementation packages.

CJAP is the nbfx platform delivery, not a separate specification or runtime.

## 2. #104 alignment and naming

| #104 | CJAP/nbfx target |
|---|---|
| `RegionId` | `PaneRole` |
| `RegionSpec`/region type | `ViewArea` |
| `DockGroupId`/`DockGroupSpec` | same |
| `LayoutSpec`/`LayoutNode` | same |
| `Slot` | `LayoutNode.Slot` |
| `DockPolicy`/`DockRequest`/`DockDecision` | same |
| `Content`/`ContentFactory`/`ContentState` | same |
| `DockHost` | same |
| `DockController` | internal controller behind `WindowManager` |
| `DockWindow` | same |
| `LayoutStore` | `WindowStateStore` |
| `ContentStateStore` | same |
| builder + annotations + XML | same, no DSL |
| static `Docking` | application-scoped `DockRuntime` |

Additional CJAP concepts:

- `ShellRegion` — window chrome slot, separate from content `ViewArea`;
- `ShellChromeProfile` — per-window chrome configuration;
- `OverlayHost` — HUD/palette layers that are not split leaves;
- `Product` — product metadata, not a runtime plugin;
- `ThemeScope` — scoped/embedded styling.

## 3. Conceptual model

```text
Product
  identity/icons/style/theme policy/About
  layoutId + shellId + chromeProfileId

ShellApplication
  ShellRuntime
    ShellContext
    ShellProvider → ShellFrame
      WindowDecoration
      ShellRegion(BRAND)
      ShellRegion(MENUBAR)
      ShellRegion(TOOLBAR)
      ShellRegion(RIBBON)
      ShellRegion(DOCK) → DockRuntime
      ShellRegion(STATUS)
      OverlayHost

DockRuntime
  LayoutSpec
    ViewArea (logical region)
      DockGroup (physical group)
        DockHost (presentation)
          Content

WindowManager
  move/split/float/redock/select

WindowSystem
  load/save/reset/restore

ContentManager
  ContentFactory / ContentState / SourceHandler / DropHandler

ViewManager
  ViewProvider / ViewRegistry / routing

ActionRegistry
  @ActionRegistration + @ActionReference
  resolve(id, Lookup)

NodeModel / ExplorerContext / NodeView

ThemeManager / ThemeScope / platform.design

Workspace / Settings / Diagnostics / Contributions
```

## 4. Module and tier boundaries

### API modules

| Module | Tier | Responsibility |
|---|---|---|
| `api.resources` | M | `ResourceRef` and neutral resource references |
| `api.product` | M | product metadata |
| `api.shell` | T2-FX | shell/frame/context/window/chrome/profiles and embedded-shell contracts |
| `api.layout` | M | layout/area/group/builder/XML/style refs |
| `api.docking` | T2-FX | policy/request/decision contracts (public host/presentation contracts follow CJAP-5) |
| `api.content` | T2-FX | content/id/factory/state/sources/drop/overlay host/transfer vocabulary |
| `api.views` | T2-FX | views/registry/manager/NodeView |
| `api.actions` | T2-FX | commands/registry/references |
| `api.nodes` | M | explorer model |
| `api.editor` | T2-FX | editor document/service |
| `api.theme` | T2-FX | theme metadata, typed tokens, manager/scope/policy contracts (including live observable `HostTheme` and paired policy defaults), declarative `@ThemeRegistration` themes and their annotation processors (`platform.design` follows) |
| `api.workspace` | M | product workspace |
| `api.settings` | M | settings |
| `api.dialogs` | T2-FX | dialogs/notifications/About |
| `api.diagnostics` | M | diagnostics/event model |
| `api.plugins` | T1 | contribution ownership/lifecycle |
| `api.layer` | T1 | typed layer reader/registry |
| `api.status` | T2-FX | status elements/registry/scopes |

### Implementation modules

| Module | Responsibility |
|---|---|
| `platform.shell` | shell runtime/window/focus/composition and embedded composition |
| `platform.shell.default` | neutral default shell and chrome renderers |
| `platform.docking` | dock runtime/hosts/transfer/persistence |
| `platform.content` | content manager/registry/routing |
| `platform.views` | view registry/manager/routing |
| `platform.design` | neutral design system |
| `platform.nodes` | NodeView/property sheet |
| `platform.theme` | theme engine, `ThemeManager`/`ThemeScope` implementation, bundled themes, accent overlays, background cached token snapshots and registered-theme resolution/reapply; no exported package (`NbfxTheme` is internal) |
| `platform.product` | autoload-only build-time product descriptor loading, validation, provider generation and family/variant NBM cluster/kit selection plans (no runtime shell dependency; downstream cluster/kit build validation/template wiring and packaging follow) |
| `platform.workspaces` | workspace implementation |
| `platform.settings` | settings implementation |
| `platform.dialogs` | dialogs/notifications/About |
| `platform.diagnostics` | diagnostics implementation |
| `platform.plugins` | contribution/plugin lifecycle |

API modules never depend on implementation modules. Product modules depend only on API/SPI.

Dependency direction is acyclic:

```text
api.resources (M)       → none
api.product (M)         → api.resources
api.layout (M)          → api.resources, api.layer
api.theme (T2-FX)       → api.resources
api.content (T2-FX)     → api.layout, api.theme, api.resources
api.docking (T2-FX)     → api.layout, api.content
api.views (T2-FX)       → api.layout, api.content, api.theme
api.actions (T2-FX)     → api.layer
api.nodes (M)           → api.resources, api.layer
api.editor (T2-FX)      → api.content, api.layout, api.theme
api.shell (T2-FX)       → product/layout/content/views/actions/theme/docking/resources
api.plugins (T1)        → api.layer, api.resources
```

## 5. Product metadata

### 5.1 Contract

```java
public interface ProductProvider {
    Product product();
}
```

Exactly one `ProductProvider` is allowed per distribution. `ProductProvider.resolve()` uses the
global lookup, and `ProductProvider.resolve(Lookup)` supports explicit composition/test lookups.
Zero providers, multiple providers and a null product are errors. There is no `priority()`,
superseding or class-name selection.

```java
public record Product(
        ProductIdentity identity,
        ProductIcons icons,
        ProductStyle style,
        String themePolicyId,
        String layoutId,
        String shellId,
        String chromeProfilePolicyId,
        List<DesktopAssociation> associations,
        AboutInfo about) {}
```

`Product` is immutable metadata. It does not contain live `ShellProvider` or `LayoutProvider`
objects. Product modules register their public no-argument provider with
`@ServiceProvider(service = ProductProvider.class)`; the composition root resolves it before shell
creation. The provider is normally generated from the product descriptor (§5.7), but the runtime
contract remains a plain `ProductProvider` service.

Identity id/name/version and all four default policy/layout/shell/profile ids are required and
nonblank. `ProductIdentity.name` is localized display text supplied by the provider; it is not a
bundle-key reference. Optional blank text is treated as absent. Website/support URIs must be absolute. All
collection fields are required, defensively copied and preserve order. `ResourceRef` values are not
resolved by this API. A desktop association requires an action id and at least one extension, MIME
type or URI scheme.

The shell resolves zero or one product through the same exactly-one-provider rule. With a product it
publishes the resolved metadata in `ShellContext` before `ShellProvider`/frame creation, uses
`ProductIdentity.name` as the base window title, applies `ProductStyle` stylesheets and root style
classes and loads `ProductIcons.windowIcons()` as the main-window icons. A `ResourceRef` resolves
through the class loader of its named module; a missing module or resource is logged and skipped
rather than aborting startup.

Product metadata owns static window identity when present. `ShellBranding` remains the behavioral
overlay for hooks `Product` has no fields for: a live `titleProperty` (later non-null changes override
the base title; a null change restores it; its initial value is not a startup override), minimum
window width/height, `emptyEditorText` and `dispose`. The shell applies `emptyEditorText` from its
own context lookup (and an embedded shell from its supplied lookup) to the main editor
placeholder, so branding contributed by the shell/product lookup is honored. Without a product the
selected branding also supplies static title, icons, stylesheets and root style classes.

### 5.2 Product identity

```java
public record ProductIdentity(
        String id,
        String name,
        String version,
        String vendor,
        String license,
        URI website,
        String copyright) {}
```

### 5.3 Product icons and style

```java
public record ProductIcons(
        List<ResourceRef> windowIcons,
        ResourceRef aboutLogo,
        List<ResourceRef> installerIcons) {}

public record ProductStyle(
        List<ResourceRef> stylesheets,
        List<ResourceRef> tokenResources,
        List<String> rootStyleClasses) {}
```

The shell currently consumes only `windowIcons()`, `stylesheets()` and `rootStyleClasses()`. The
remaining fields are reserved and forward-carried for their owning subsystems: `aboutLogo` and
`AboutInfo` for About/dialogs (CJAP-6), `tokenResources` for theme tokens (CJAP-3), and
`installerIcons` plus `associations` for installer/packaging integration (CJAP-7).

### 5.4 Theme policy

`ThemePolicy` lives in `api.theme`; `Product` carries its stable id.

```java
public record ThemePolicy(
        String id,
        String defaultTheme,
        ThemeMode mode,
        boolean userSelectable,
        List<String> shippedAccents,
        String alternateDefaultTheme) { // optional; null when absent; 5-arg constructor retained
}
```

A product module registers a public no-argument `ThemePolicyProvider` service with
`@ServiceProvider(service = ThemePolicyProvider.class)`. `ThemePolicyProvider.resolve(id, lookup)`
returns the one matching policy, empty when none matches, and fails on a null provider/policy or
duplicate matches. Policy defaults are validated (atomic non-blank ids, non-null mode, copied
distinct accent ids).

The standalone `ShellApplication` resolves the provider matching `Product.themePolicyId()` from its
shell lookup before creating the main scene; a missing provider fails startup deterministically and
releases the theme installation. Every product declaring `themePolicyId` must ship a matching
`ThemePolicyProvider`; the neutral platform distribution has none. It passes the policy to
`ThemeManager.configure(policy)`: `defaultTheme`, `mode` and the first shipped accent seed a fresh
profile; explicit user selections are preserved when `userSelectable` is true; policy-seeded
defaults are marked separately so later product default changes apply unless the user chose a
value (legacy stored preferences count as user choices); a fixed policy (`userSelectable=false`)
enforces its defaults, clears user-choice markers and rejects theme/mode/accent mutations; accent
selection is limited to `shippedAccents` (empty exposes only `default`). A concrete
`LIGHT`/`DARK` mode requires a `defaultTheme` with that color scheme. An optional
`alternateDefaultTheme` must name an available theme with the opposite color scheme (unknown or
same-scheme alternates are rejected without mutating state). For `SYSTEM`, and when the user
selects a concrete mode, the manager chooses whichever policy default matches the effective color
scheme; when neither matches it falls back to the matching brand palette. While the theme is still
policy-seeded (the user has not explicitly chosen a theme), the manager follows live OS scheme
changes under `SYSTEM` and selects the matching default for a mode change. Unknown
themes/accents, mismatched concrete pairs and invalid alternates fail without mutating state.
`dispose()` clears the active policy. Embedded shells keep host-owned theming and do not configure
the application theme manager from product metadata. The descriptor's `defaults.theme` names the
policy id; paired light/dark defaults are supplied by the product's hand-written
`ThemePolicyProvider`.

### 5.5 Chrome profile policy

`ChromeProfilePolicy` lives in `api.shell`; `Product` carries its stable id.

```java
public record ChromeProfilePolicy(
        String id,
        Map<WindowKind, String> defaultProfiles,
        String fallbackProfile) {}
```

The product defines a default profile per `WindowKind`; explicit `WindowOptions` and content/group
hints override it. A product module registers a public no-argument `ChromeProfilePolicyProvider`
with `@ServiceProvider(service = ChromeProfilePolicyProvider.class)`. The composition root resolves
exactly one provider whose policy id matches `Product.chromeProfilePolicyId()`. A missing product
uses neutral defaults; a product with no matching policy provider, duplicate product providers,
duplicate matching policies and null provider results fail deterministically.

### 5.6 About and associations

```java
public record AboutInfo(
        String description,
        List<String> credits,
        List<ResourceRef> notices,
        URI support) {}

public record DesktopAssociation(
        String extension,
        String mimeType,
        String uriScheme,
        String actionId) {}
```

### 5.7 Build metadata

The single product metadata source is `product.yaml`. `nbfx.platform.product` is a T0 autoload-only
build-time tooling module; `platform.shell` does not depend on it, so the YAML parser is not part of
the shell runtime closure.

- **Descriptor loading** — `ProductDescriptorLoader` parses schema `1` strictly (unknown keys,
  duplicate keys, wrong types and malformed values fail with the descriptor source and key path) and
  constructs validated `Product` values plus optional `ProductFamily`/`ProductVariant` metadata.
  `ProductIdentity.id` must be the product's NetBeans module code-name base (for example
  `com.example.notes`); resource paths are relative to that owning module, and `ResourceRef`
  resolution uses its class loader. Inherited `ResourceRef`s keep the namespace of the block that
  declared them. `version` must be a YAML string; numeric values are rejected with a hint to quote
  them (for example `version: "1.2"`).
- **Family/variant metadata** — a descriptor may declare one `family` and a non-empty `variants`
  list. Each variant selects existing NBM clusters (`clusters`, non-empty `nb.cluster.*` ids) and
  optional kit modules (`kits`, NBM module code names) and may replace top-level product metadata
  through its `product` mapping. Omitted product fields inherit the base descriptor; present
  fields/sections (`defaults`, `icons`, `style`, `about`, `associations`) replace that whole field,
  with no deep merge. A variant without an explicit `name` uses its effective product name. The
  schema has no module, dependency, feature or pack fields; variants select NBM clusters/kits, not a
  parallel module graph.
- **Provider generation** — `ProductProviderGenerator` emits the public no-argument
  `ProductProvider` implementation for a validated product (the base metadata or a selected
  variant's effective metadata). The generated provider package must be the product module
  code-name base or a subpackage of it, so provider resources resolve through the declared owning
  module. The generated class imports only `api.product`, `api.resources` and
  `org.openide.util.lookup`; product modules never depend on `platform.product` or another T0
  module at compile time.
- **Build tooling** — `ProductDescriptorTool validate <product.yaml>` validates the base product and
  all variants. `ProductDescriptorTool generate <product.yaml> <output.java> <package> <ClassName>
  [--variant <id>]` writes the provider; descriptors with variants require `--variant`, and
  single-product descriptors reject it. `ProductDescriptorTool plan <product.yaml> --variant <id>`
  prints the selected family/variant, effective product id/name/version and comma-separated
  `clusters=`/`kits=` properties for downstream build wiring. Plan values are escaped as Java
  properties (newlines, backslashes, leading spaces and non-ASCII characters round-trip through
  `Properties.load`), and selection errors name the descriptor path. `ant product-validate
  -Dproduct.descriptor=<product.yaml>` and `ant product-generate ...` run the tool on the built
  `platform.product`, `api.product`, `api.resources` and SnakeYAML jars after `ant build`; the
  annotated sample is `nbfx-platform/nbfx.platform.product/sample/product.yaml`, and a test loads
  and validates that sample so it cannot drift from the schema.
- **Runtime composition** — `platform.shell` owns the internal `ProductComposition.resolve(Lookup)`
  with zero/one/duplicate/null-provider semantics and uses it for first-run layout, main profile
  policy and shell presentation.

```yaml
schema: 1
id: com.example.notes
name: Notes
version: "1.2.3"
vendor: Example Corp
license: Apache-2.0
website: https://example.com/notes
copyright: Copyright 2026 Example Corp
defaults:
  theme: notes.theme
  layout: notes.layout
  shell: notes.shell
  chromeProfile: notes.chrome
icons:
  window: [icons/window-32.png, icons/window-64.png]
  aboutLogo: icons/about.svg
  installer: [icons/installer.png]
style:
  stylesheets: [styles/product.css]
  tokenResources: [styles/tokens.json]
  rootStyleClasses: [notes-product]
about:
  description: Notes for teams
  credits: [Example Corp, Contributors]
  notices: [about/NOTICE.txt]
  support: https://example.com/help
associations:
  - extension: notes
    mimeType: text/x-notes
    uriScheme: notes
    actionId: notes.open
family:
  id: notes-family
  name: Notes Family
variants:
  - id: community
    name: Notes Community
    clusters: [nb.cluster.nbfx-platform, nb.cluster.notes]
  - id: pro
    clusters: [nb.cluster.nbfx-platform, nb.cluster.notes]
    kits: [org.example.notes.kit]
    product:
      name: Notes Pro
      version: "1.3.0"
      style:
        stylesheets: [styles/pro.css]
        rootStyleClasses: [notes-product, notes-pro]
```

`schema`, `id`, `name`, `version` and the four `defaults` ids are required; `id` must be a module
code-name base. `icons`, `style`, `about`, `associations`, `family`/`variants` and optional text
fields may be omitted; empty lists and blank optional text normalize to absent/empty values.
`style.rootStyleClasses` entries must be single CSS class tokens. `family` and `variants` are defined
together; variant ids are unique and atomic. `clusters` entries are NBM cluster ids
(`nb.cluster.*`); `kits` entries are NBM module code names; duplicates are rejected. In a variant
`product` block, `style: null`, `icons: null`, `about: null` and `associations: null` clear that
section; `defaults: null` is invalid because the four required default ids cannot be cleared. The
schema deliberately has no module-graph or feature-pack fields: NBM modules, clusters and kits
remain the sole composition model.

A single product metadata source drives:

- runtime `Product`;
- window title/window icons/stylesheet/root style classes today, plus the `ShellBranding` behavioral
  hooks described in §5.1;
- About/diagnostics (reserved metadata for CJAP-6);
- installer name/icon/vendor/version and desktop associations (reserved metadata for CJAP-7);
- default theme/layout/profile and forward-carried theme token resources (theme slice);
- product namespace.

Product family/variant selection and NBM cluster/kit selection are build tooling in this descriptor
and tool boundary, not runtime API (`Product` never carries family/variant data). They select
existing NBM clusters and kit modules and do not introduce a second dependency graph or feature-pack
manifest. Implementing the downstream build template and `nbfx.extra.clusters` wiring that consumes
the plan output remains CJAP-7 work.

## 6. Layout model

### 6.1 `PaneRole`

`PaneRole` is the stable identity of a logical `ViewArea`.

```java
public final class PaneRole {
    public static final PaneRole MAIN = ...;
    public static final PaneRole SIDE = ...;
    public static final PaneRole BOTTOM = ...;
    public static final PaneRole CENTER = ...;

    public static PaneRole of(String value);
    public String value();
}
```

`EDITOR`, `NAVIGATOR`, `OUTPUT` and `PROPERTIES` are consumer-defined area roles, not platform
constants.

`PaneRole` is only a logical-area identity. `DOCKED`, `DETACHED` and `SLIDE` are runtime
group/window states, not area identities, and are removed from this type.

Product roles use namespaced stable ids (`namespace:name`). Persisted layouts refer to roles, not
class names.

### 6.2 `ViewAreaKind`

```java
public final class ViewAreaKind {
    public static final ViewAreaKind MAIN = ...;
    public static final ViewAreaKind SIDE = ...;
    public static final ViewAreaKind BOTTOM = ...;
    public static final ViewAreaKind CANVAS = ...;
    public static final ViewAreaKind TOOL = ...;
    public static final ViewAreaKind CUSTOM = ...;

    public static ViewAreaKind of(String value);
    public String value();
}
```

`ViewAreaKind` supplies default area behaviour. It is distinct from `PaneKind` (group semantics),
`ContentKind` (runtime content) and `ViewKind` (view menu classification).

### 6.3 `ViewArea`

`ViewArea` is the #104 logical region. It contains zero or more `DockGroup`s.

```java
public record ViewArea(
        PaneRole id,
        ViewAreaKind kind,
        String displayName,
        DockLocation defaultLocation,
        double weight,
        PresentationId defaultPresentation,
        Set<ViewAreaCapability> capabilities,
        String policyId,
        AreaStyle style,
        ViewAreaVisibility visibility,
        EmptyAreaPolicy emptyPolicy,
        int order) {}
```

Capabilities include:

```java
CLOSABLE, MOVABLE, REORDERABLE, DETACHABLE,
MINIMIZABLE, MAXIMIZABLE, SPLITTABLE, COLLAPSIBLE,
ACCEPTS_DROPS, ACCEPTS_FILES, SCROLLABLE
```

Visibility:

```java
STARTUP, ON_DEMAND, ALWAYS
```

Empty-state behavior is separate:

```java
public enum EmptyAreaPolicy {
    KEEP,
    HIDE,
    COLLAPSE
}
```

The framework registers neutral defaults. Products register their own areas.

`DockLocation` is a logical routing default (`CENTER`, `START`, `END`, `TOP`, `BOTTOM`). The default
shell maps `START`/`END` to visual left/right according to orientation/RTL. Explicit layout geometry
always wins over area routing defaults.

### 6.4 `DockGroupSpec`

```java
public record DockGroupSpec(
        DockGroupId id,
        PaneRole area,
        PaneKind kind,
        PresentationId presentation,
        ContentCapacity capacity,
        String policyId,
        GroupLifetime lifetime,
        AreaStyle style) {}
```

`PaneKind` remains the closed semantic kind:

```java
public enum PaneKind {
    EDITOR,
    VIEW
}
```

`PresentationId` is an extensible id:

```java
public record PresentationId(String namespace, String name) {
    public static final PresentationId TABBED = ...;
    public static final PresentationId SINGLE = ...;
    public static final PresentationId CANVAS = ...;
    public static final PresentationId OVERLAY = ...;
    public static final PresentationId HEADERLESS = ...;
    public static PresentationId of(String value);
}
```

`ContentCapacity`:

```java
NONE, ONE, MANY
```

`GroupLifetime`:

```java
PERSISTENT, TRANSIENT, PINNED
```

### 6.5 `LayoutSpec` and `LayoutNode`

```java
public record LayoutSpec(
        String id,
        int formatVersion,
        Map<PaneRole, ViewArea> areas,
        Map<DockGroupId, DockGroupSpec> groups,
        LayoutNode root,
        Map<String, String> metadata) {}
```

```java
public sealed interface LayoutNode {
    record Split(SplitOrientation orientation,
                 List<LayoutNode> children,
                 List<Double> dividers) implements LayoutNode {}

    record Group(DockGroupId groupId) implements LayoutNode {}

    record Slot(SlotId id, PaneRole area, DockSide side) implements LayoutNode {}
}
```

Rules:

- layout contains no view/content ids;
- a layout with zero content is valid;
- editor splits create groups in the same area;
- `Slot` materializes a group at runtime;
- validation rejects duplicate ids, missing refs, cycles and invalid dividers.

Validation invariants:

- split children/dividers have matching arity; an N-child split has N-1 strictly increasing divider
  positions, each a fraction in `[0,1]`;
- root is a `Split` or `Group`; a zero-content layout uses an empty `Group`, not null or a `Slot` root;
- every group reference resolves; unreferenced groups are invalid unless transient;
- a group belongs to exactly one area; a `Slot` materializes a group in its declared area;
- area default presentation is inherited unless the group overrides it;
- empty `DockPolicySpec` sets are unrestricted; `DockPolicySpec.allowAll()` is the explicit
  unrestricted default, and a policy that should deny a dimension lists the accepted values.

`LayoutSpec.normalized()` returns an idempotent canonical copy: unreferenced transient groups are
removed, areas are ordered by `order`/id, groups by id, metadata by key, and signed-zero dividers are
canonicalized. Invalid geometry cannot be constructed and is rejected rather than silently clamped.

### 6.6 Authoring

Typed ids use `namespace:name`; built-in constants also accept case-insensitive short and canonical
forms. Plain layout ids such as `product.default` are stable strings, not typed ids.

Canonical builder:

```java
LayoutSpec layout = LayoutBuilder.builder("product.default", 1)
    .area(new ViewArea(PaneRole.of("product:side"), ViewAreaKind.SIDE, "#side",
        DockLocation.START, 0.25d, PresentationId.TABBED, Set.of(),
        "default", AreaStyle.EMPTY, ViewAreaVisibility.STARTUP, EmptyAreaPolicy.KEEP, 0))
    .area(new ViewArea(PaneRole.of("product:editor"), ViewAreaKind.MAIN, "#editor",
        DockLocation.CENTER, 1.0d, PresentationId.TABBED, Set.of(),
        "default", AreaStyle.EMPTY, ViewAreaVisibility.STARTUP, EmptyAreaPolicy.KEEP, 1))
    .group(new DockGroupSpec(DockGroupId.of("product:side.main"), PaneRole.of("product:side"),
        PaneKind.VIEW, PresentationId.TABBED, ContentCapacity.MANY, "default",
        GroupLifetime.PERSISTENT, AreaStyle.EMPTY))
    .group(new DockGroupSpec(DockGroupId.of("product:editor.main"), PaneRole.of("product:editor"),
        PaneKind.VIEW, PresentationId.TABBED, ContentCapacity.MANY, "default",
        GroupLifetime.PERSISTENT, AreaStyle.EMPTY))
    .split(SplitOrientation.HORIZONTAL, List.of(0.25d),
        LayoutNode.group("product:side.main"),
        LayoutNode.group("product:editor.main"))
    .build();
```

Layout XML is standalone application data. It is not itself a folder-style layer registration;
`@LayoutRegistration` embeds a complete document as a generated layer resource:

```xml
<layout id="product.default" version="1">
  <areas>
    <area id="product:explorer" kind="SIDE" displayName="#explorer" presentation="tabbed"
          visibility="startup" capabilities="minimizable closable movable detachable">
      <style>
        <class name="explorer"/>
        <stylesheet module="org.example.product" path="styles/explorer.css"/>
        <themeOverlay module="org.example.theme" path="overlays/dark.css"/>
      </style>
    </area>
    <area id="product:editor" kind="MAIN" displayName="#editor" presentation="tabbed"
          visibility="startup" capabilities="maximizable splittable detachable reorderable"/>
  </areas>
  <groups>
    <group id="product:editor.main" area="product:editor" capacity="many" presentation="tabbed"/>
    <group id="product:explorer.main" area="product:explorer" capacity="many" presentation="tabbed"/>
  </groups>
  <tree>
    <split orientation="horizontal" dividers="0.25">
      <group ref="product:explorer.main"/>
      <group ref="product:editor.main"/>
    </split>
  </tree>
  <metadata>
    <entry key="owner" value="product"/>
  </metadata>
</layout>
```

Required attributes and defaults:

| Element | Required | Defaults |
|---|---|---|
| `layout` | `id`, `version`, `tree` | `areas`, `groups` and `metadata` may be omitted |
| `area` | `id`, `displayName` | `kind=MAIN`, `location=CENTER`, `weight=1.0`, `presentation=tabbed`, empty capabilities, `policyId=default`, `visibility=STARTUP`, `emptyPolicy=KEEP`, flattened declaration index for `order` |
| `group` | `id`, `area` | `kind=VIEW`, `capacity=MANY`, `lifetime=PERSISTENT`; presentation/policy inherit from the area |
| tree `group` | `ref` | none |
| tree `slot` | `id`, `area` | `side=CENTER`; slots are allowed only below the root |
| tree `split` | `dividers`, at least two children | `orientation=HORIZONTAL` |
| `style` | none | optional `class`, `stylesheet` and `themeOverlay` children |
| metadata `entry` | `key`, `value` | `value` may be empty |
| `include` | `path` | allowed only in `areas`/`groups`; maximum nesting 64 |

`LayoutXml.read(InputStream)` and `LayoutXml.write(LayoutSpec, OutputStream)` provide the standard XML
form. The caller owns and closes the main stream. Only format version `1` is currently supported.
Capability lists accept commas or whitespace; enum values and built-in short/canonical ids are
case-insensitive. Product namespaces remain case-sensitive. `displayName` is required so the XML
never invents a user-visible or accessible name from an internal id.

A group that omits `presentation` or `policyId` inherits the owning area's value. The optional
`<style>` child preserves class names, stylesheets and theme overlays for both areas and groups.
`<metadata>` preserves opaque string entries. Output is deterministic: areas are ordered by
`order`/id, groups by id and metadata by key; tree and resource-list order is preserved.

`<include path="..."/>` is allowed inside `<areas>` and `<groups>`. The included document root must
be `<areas>` or `<groups>` respectively. `LayoutXml.read(input, resolver)` resolves includes through
`LayoutXml.IncludeResolver`; the API performs no implicit filesystem, classpath or network access.
Resolver streams are closed by `LayoutXml`, include cycles are rejected, nesting is limited to 64
levels, and the no-resolver overload rejects documents containing includes.

Parsing disables DTDs, external entities, XInclude and external XML resources. Unknown attributes or
elements, duplicate ids, repeated group references, repeated slot ids and invalid values are rejected.
The root must be a `Split` or `Group`. Layout-value diagnostics use XPath-like locations such as
`/layout/areas/area[1]/@weight`; malformed XML is reported as an `IOException`. No custom layout DSL
is introduced.

Declarative registration uses the source-retained `@LayoutRegistration(id, xml)` annotation. `xml` is a
complete self-contained version 1 layout document, and its layout id must equal `id`. Includes are not
allowed in annotation XML. The processor validates the document, resolves `#key` display names
against the annotated package's source `Bundle.properties` at compile time (the generated resource
is not re-localized at runtime), canonicalizes the resource to UTF-8 and writes
`NbFx/Layouts/<id>.xml`; declaration classes are not instantiated. Repeated declarations use
`@LayoutRegistrations`. Duplicate ids within one compilation are errors; across modules the standard
layer merge precedence applies, so products should use globally unique ids.

`LayoutRegistry.discover()` returns all valid registered layouts ordered by id, and
`LayoutRegistry.find(id)` returns one. Discovery is stateless, performs no implicit I/O beyond the
configured layer, skips malformed or id-mismatched resources with a log warning, and preserves the
same immutable `LayoutSpec` equality as the builder and XML paths.

Standalone neutral area metadata uses `@ViewAreaRegistration` and `@ViewAreaRegistrations`. The
annotation mirrors the scalar `ViewArea` contract, canonicalizes `PaneRole`/`ViewAreaKind`/
`PresentationId` values, validates `#key` names and writes `NbFx/LayoutAreas/<canonical-role>`.
`LayoutRegistry.areas()` and `findArea(id)` reconstruct immutable areas with `AreaStyle.EMPTY`; styled
areas and complete trees use `@LayoutRegistration`.

Standalone physical-group metadata uses `@DockGroupRegistration` and `@DockGroupRegistrations`.
Ids and owning areas are canonicalized, explicit presentation/policy overrides are preserved, and
empty overrides inherit from the resolved area. The processor writes `NbFx/DockGroups/<id>`;
`LayoutRegistry.groups()` and `findGroup(id)` reconstruct immutable `DockGroupSpec` values with
`AreaStyle.EMPTY`. An owning area may come from another module; unresolved areas are skipped with a
log warning. Area, group and layout catalogs are independent and are not implicitly merged.

### 6.6 Runtime layout bridge

`platform.shell` registers the neutral layout `default` with `@LayoutRegistration`: areas
`nbfx:explorer` (side, weight 0.3) and `nbfx:editor` (main, weight 1.0), persistent groups, and a
horizontal split with explicit divider 0.3. Its areas intentionally omit capabilities so matched
declared panes keep theirs and otherwise `PaneCapabilities` supplies the neutral defaults from one
source. `WindowCompositionResolver` is the runtime selection point:

- when a `ProductProvider` is present, `Product.layoutId()` selects the layout from `LayoutRegistry`;
  zero product providers use `default`, and more than one product provider fails startup;
- a missing product layout logs a warning and falls back to the neutral `default` layout;
- the new `LayoutSpec` path is authoritative. A legacy `NbFx/WindowLayouts` tree (including a
  product-defined legacy `default`) and legacy area-weight divider are read only when no layout
  resolves or the selected layout cannot compose; they do not override the resolved neutral or
  product layout. The neutral layout's explicit 0.3 divider is authoritative over an overridden
  `nbfx:explorer` area weight; a product needing another split supplies its own layout id and
  `LayoutSpec`;
- public `resolve()` uses the global lookup; `ShellApplication` passes its shell lookup so product
  providers registered there are visible before composition.

`LayoutComposition` adapts a `LayoutSpec` to the legacy runtime composition:

- every layout area becomes a permanent `WindowPane`. Explicit matching is one-to-one and
  rank-ordered across all areas (a stronger match on a later area is never lost to an earlier weaker
  match): canonical hosted area id, then namespace-safe pane id (encoded full area id, or a short
  name only in the built-in `nbfx` namespace), then legacy hosted-area alias, then built-in kind
  fallbacks `MAIN`/`editor`, `SIDE`/`explorer` and `BOTTOM`/`output`. Incompatible pane kinds never
  match: editor areas only match editor panes and non-editor areas never claim `MAIN`; a product
  local name such as `product:main` does not claim the built-in editor pane;
- an unmatched area synthesizes a view pane with a deterministic `\w+` legacy role derived from the
  full area id (upper-cased, non-word characters as `_`, numeric suffix on collision), positioned by
  the area's layout order. Matched panes keep their declared hosted legacy area and declared
  position; layout display name, empty policy and capabilities apply (empty area capabilities
  inherit declared pane capabilities). Declared panes that no area covers are retained and sorted
  with the others by declared position, preserving legacy custom panes and `defaultViewRole`
  ordering. Only `MAIN` may be an editor pane, so another main area or an editor group outside
  `MAIN` rejects the layout and triggers the legacy fallback;
- the first group of an area maps to its permanent leaf; additional groups in the same area and
  runtime slots map to `DOCKED` startup placeholders, and explicit split dividers are used verbatim.
  Placeholders are scaffolding only: empty leaves are dropped when `completeStartupLayout()` runs,
  while populated docked leaves survive. The legacy runtime still has one permanent pane per area,
  so richer split-group and slot-side geometry awaits the docking runtime migration;
- `PaneCapabilities` prefers the running composition's declared capabilities over a fresh registry
  read.

## 7. Docking policy and transfer

### 7.1 Policy specification and evaluation

`DockPolicySpec` is immutable `org.netbeans.api.nbfx.docking` data; `DockPlacement` and `TransferMode`
are neutral `api.content` values shared by docking and drop handlers. Target areas are
`org.netbeans.api.nbfx.layout.PaneRole` logical area identities:

```java
public record DockPolicySpec(
        Set<ContentKind> acceptedKinds,
        Set<PaneRole> acceptedAreas,
        Set<DockPlacement> placements,
        Set<TransferMode> modes,
        boolean allowCrossArea,
        boolean allowFloat) {}
```

The executable SPI lives in `api.docking`:

```java
public record DockRequest(
        ContentId content,
        DockGroupId sourceGroup,
        PaneRole targetArea,
        DockGroupId targetGroup,
        ContentId targetContent,
        DockPlacement placement,
        TransferMode mode,
        Set<DockModifier> modifiers) {}

public record DockDecision(
        boolean allowed,
        DockPlacement placement,
        String reasonKey) {}

@FunctionalInterface
public interface DockPolicy {
    DockDecision evaluate(DockRequest request);
}
```

Built-in policies are composed from small predicates. `DockPolicy.fromSpec(spec, contentKinds,
groupAreas)` executes declarative specifications with injectable identity resolvers. Empty sets are
unrestricted; rejections use `dock.policy.kind`, `dock.policy.area`, `dock.policy.placement`,
`dock.policy.mode`, `dock.policy.cross-area` or `dock.policy.float`, evaluated in that order.

Area checks use logical `api.layout.PaneRole` ids end to end. Every runtime gesture route sends
the mapped layout area: pointer and keyboard edge drops call `DockRoles.layoutRole(MAIN)`,
group/content moves map the target pane role, and redock/restore map the resolved destination
area. With the neutral layout `MAIN` maps to `nbfx:editor` and `NAVIGATOR` to `nbfx:explorer`;
the isolated legacy fallback maps `MAIN` to `nbfx:main` and `NAVIGATOR` to `nbfx:side`.

A non-empty `acceptedAreas` set is checked for non-floating placements against
`DockRequest.targetArea()`, or the target group's resolved area when no explicit area is given. A
floating or transient docked target group has no logical area in the current runtime, so a
non-empty `acceptedAreas` rejects a non-floating request aimed at it with `dock.policy.area`;
`FLOAT`/`NEW_WINDOW` placements skip the area check and are governed by `allowFloat`. The
`allowCrossArea=false` check compares the target area with the source group's resolved area; an
unresolved source area (for example a floating group) does not trigger the cross-area rejection,
and structural validation in the window manager remains authoritative for missing identities.

### 7.2 Placements

```java
INTO_GROUP, BEFORE, AFTER, TAB_STRIP,
SPLIT_LEFT, SPLIT_RIGHT, SPLIT_TOP, SPLIT_BOTTOM,
EDGE_LEFT, EDGE_RIGHT, EDGE_TOP, EDGE_BOTTOM,
FLOAT, NEW_WINDOW
```

`BEFORE` and `AFTER` use `DockRequest.targetContent` as the relative tab target in the target group;
missing, foreign-group, and self targets are rejected with `dock.target.missing`. `FLOAT` uses the
shell's default floating-window options; `NEW_WINDOW` remains unsupported until its distinct
semantics are defined.

### 7.3 Hosts

The public host/presentation contract below remains a CJAP-5 follow-up; the current
`platform.docking` module still carries the internal `DockArea` pane-lifecycle `DockHost` SPI.

```java
public interface DockHost {
    Node node();
    ContentCapacity capacity();
    List<Content> content();          // unmodifiable snapshot
    void add(Content content, int index);
    Content remove(Content content);  // detach only; does not close/dispose
    ObservableValue<Boolean> empty();
    HostState state();                // EMPTY, LOADING, MISSING, ERROR
    void dispose();                   // detach content; release host resources only
}
```

Hosts do not know other hosts. Transfer is performed by the dock controller behind
`WindowManager`. `ContentManager` owns content close/dispose; host disposal never silently destroys
content.

### 7.4 `WindowManager`

`WindowManager` remains the public operation surface:

```java
public interface WindowManager {
    List<DockGroupId> groups();
    Optional<DockGroupId> primary(PaneRole area);

    DockDecision canDock(DockRequest request);
    DockResult dock(DockRequest request);

    boolean canUndo();
    void undo();
    boolean canRedo();
    void redo();

    void attach(ContentId content, DockGroupId group, int index);
    void move(ContentId content, DockGroupId target, int index);
    void moveGroup(DockGroupId source, DockGroupId target, int index);
    void select(ContentId content);
    void closeGroup(DockGroupId group);

    DockWindow floatContent(ContentId content, WindowOptions options);
    DockWindow floatGroup(DockGroupId group, WindowOptions options);
    DockWindow createCustomWindow(WindowId id, WindowOptions options, WindowContent content);
    DockResult redock(DockWindow window, DockRequest request);

    List<DockWindow> windows();
}
```

Public operations use content/group handles. The runtime enumerates the main window first, then
live floating windows, then live custom product windows. `Tab` and `WindowPaneHost` are not target API types.
`moveGroup` is ignored when any tab lacks a stable content identity or the source group's lifecycle
cannot be restored on undo.

## 8. Windows and chrome profiles

### 8.1 `WindowKind`

```java
public enum WindowKind {
    MAIN,
    FLOATING,
    CUSTOM
}
```

- `MAIN`: primary shell window.
- `FLOATING`: detached dock group/content, redockable.
- `CUSTOM`: product-defined window content/frame.

### 8.2 `DockWindow`

`DockWindow`, `WindowKind`, `WindowOptions` and `WindowContent` are `api.shell` contracts.

```java
public interface DockWindow {
    WindowId id();
    default String title() { return id().value(); }
    WindowKind kind();
    Window window();
    LayoutNode layout();
    WindowContent content();
    void show();
    void hide();
    void close();
    WindowState state();
}
```

A `CUSTOM` window may have no `LayoutNode`; its `WindowContent` owns the scene graph. `show()`
brings the window to the front and requests focus.

```java
public record WindowId(String namespace, String name) {}

public record WindowContentState(
        WindowId windowId,
        LayoutNode layout,
        Map<String, String> payload) {}
```

`WindowContentState.payload` is opaque to the shell and owned by the content implementation.

C3-3i adds a separate live custom-window descriptor for visibility and remembered bounds. A product
may recreate its `WindowContent` and call `WindowManager.createCustomWindow` with the same `WindowId`;
the shell applies persisted visibility before the first show and restores geometry only when both the
saved and current `WindowOptions.rememberBounds()` values are true. Closed custom windows are pruned at
capture and removed immediately on explicit close. Legacy bounds alone never resurrect a window.

C3-3j adds `CustomWindowProvider` and `CustomWindowRestoration` for automatic content recreation. The
product registers one provider per stable `WindowId`; the shell passes the opaque saved
`WindowContentState.payload` and receives fresh unattached content plus current options. The provider's
current options own title, decoration, close policy, profile and resizability; persisted state supplies
bounds and visibility. An explicit `createCustomWindow` always shows the window. Icon, owner and modality
remain product-owned. Exactly one provider must support an id. Missing or ambiguous
providers skip that window, and a product-created live window wins over automatic restore. Visible custom
windows are shown without explicit front/focus requests, while hidden windows are never shown. Missing,
ambiguous or failed restores keep their descriptors for a later launch; only explicit close or a
successful live replacement prunes them.

### 8.3 `WindowContent`

```java
public interface WindowContent extends AutoCloseable {
    Node root();
    Lookup lookup();
    WindowContentState saveState();
}
```

### 8.4 `WindowOptions`

```java
public record WindowOptions(
        WindowKind kind,
        ShellChromeProfile profile,
        String title,
        ResourceRef icon,
        Window owner,
        boolean modal,
        double width,
        double height,
        boolean resizable,
        boolean rememberBounds,
        WindowDecoration decoration,
        WindowClosePolicy closePolicy) {}

public enum WindowClosePolicy {
    HIDE,
    REDOCK,
    CLOSE_CONTENT
}
```

`REDOCK` is valid for floating shell windows. Custom product windows support `HIDE` and
`CLOSE_CONTENT`. An `icon` `ResourceRef` requires an installed, enabled owning module; a missing or
disabled module is logged and the icon is skipped.

### 8.5 Chrome profiles

`ShellChromeProfile` selects shell regions and entries per window. Existing predicate-based profiles
remain valid: `id()` defaults to `main` and `includeRegion(...)` defaults to `true`.

Declarative profile:

```java
public record ShellProfileSpec(
        String id,
        WindowKind windowKind,
        Set<ShellRegionId> regions,
        WindowDecoration decoration,
        boolean systemMenuBar) implements ShellChromeProfile {}
```

```xml
<folder name="floating-editor">
    <attr name="windowKind" stringvalue="FLOATING"/>
    <attr name="regions" stringvalue="nbfx:toolbar,nbfx:dock,nbfx:status,nbfx:overlay"/>
    <attr name="decoration" stringvalue="NATIVE"/>
    <attr name="systemMenuBar" boolvalue="true"/>
</folder>
```

Profiles live under `NbFx/ShellProfiles`. `@ShellProfileRegistration` is repeatable and generates the
same folder schema; its region values accept built-in short forms and canonicalize them. Profile ids
are case-sensitive atomic tokens. A profile folder id must additionally be file-safe. `windowKind`
and `decoration` are optional enum values; `systemMenuBar` defaults to `true`. A missing/empty `regions`
attribute adds no profile-level restriction. Present-but-wrong-typed or invalid attributes make only
that profile malformed; discovery logs and skips it without affecting other profiles.

Region applicability is intersected in two steps: `ShellRegionRegistry.forProfile(id)` applies the
region's own `profiles` metadata, then `ShellRegionHost.regions(profile)` applies
`ShellProfileSpec.includeRegion(...)`. An empty allow-list does not hide regions. Neutral built-in
slots therefore have empty region profile sets and can be reused by product-defined profiles; each
neutral profile narrows those slots with its own allow-list. `DOCK` remains runtime-owned.

Default profiles:

- `main`: brand/menu/toolbar/dock/status/overlay;
- `floating-editor`: toolbar/dock/status/overlay;
- `floating-tool`: toolbar/dock/status/overlay;
- `presentation`: dock/overlay only, undecorated;
- product-defined profiles.

`ShellProfileHint(profileId)` is the neutral lookup capability for content/group defaults.
`ChromeProfilePolicy` carries immutable product defaults by `WindowKind` plus a fallback profile id;
`Product.chromeProfilePolicyId()` names that policy without embedding live shell objects in product
metadata. `ChromeProfilePolicyProvider` exposes immutable policies through NBM service lookup.

`ShellProfileResolver` is pure and returns `ShellProfileSelection(profile, decoration)`. Selection
precedence is:

1. explicit `WindowOptions.profile` (an authoritative profile object, including legacy predicates);
2. content/group `ShellProfileHint`;
3. product default for `WindowKind`;
4. policy fallback;
5. platform neutral fallback (`main`, `floating-editor` or `presentation`).

Unknown hint/policy ids fall through to the next source. Duplicate declared profile ids and a missing
neutral fallback fail. `WindowOptions.decoration()` overrides the selected `ShellProfileSpec`
decoration; otherwise a legacy profile uses `NATIVE`.

C2-6b publishes the selected main-window profile in `ShellContext.lookup()` before provider/frame
creation and applies `NATIVE`/`UNDECORATED` before the stage is shown. At most one explicit profile
and one hint may be present in the startup lookup; ambiguous lookup composition fails. The legacy
subclass chrome path is unchanged. Menu/toolbar builders use `ActionLayerReader.readForProfile`; shell-region action reads
merge the selected profile into `ActionContextMetadata`. Null/blank profile queries mean all profiles,
while missing MIME/language/context values still exclude references restricted on those dimensions.

C2-6c adds optional `WindowState.profileId` round-trip. C3-3a consumes a valid persisted MAIN-window
profile before frame/provider creation, between a valid startup hint and product policy. Explicit
profiles and valid hints remain authoritative; unknown ids fall through and malformed persisted tokens
are ignored. State round-trip and MAIN-profile startup selection do not imply complete multi-window
restore.

C3-3b adopts recreated detached session panes into `DefaultWindowManager`. Restored floating windows
preserve tabs, selection, bounds and pane kind, and appear in `WindowManager.windows()`. Restoration
itself creates no undo edit and does not re-run dock policy; later hide/show/close/redock operations use
the normal manager lifecycle, and redock remains undoable. Options-less legacy restore defaults to
`CLOSE_CONTENT`, resizable, and normal profile resolution. C3-3c resolves the effective
FLOATING/CUSTOM profile and decoration before the first show and retains the profile id in
`WindowState`; restored detached windows use the same pre-show path.
C3-3d also delivers the effective profile to detached menu/toolbar creation before the stage is shown.
IDE detached chrome intersects it with the legacy reduced predicates and uses the selected profile id
for declarative static-action filtering. C3-3e persists detached profile id, decoration, close policy
and resizability; a valid persisted declarative profile wins over content hints, while malformed or
unknown values fall back per field: invalid close policy becomes `CLOSE_CONTENT`, invalid resizability
becomes `true`, and an unknown profile uses normal hint/policy resolution. Title stays content-derived;
icon, owner and modality are not persisted and use runtime defaults. Undecorated floating stages get
minimal drag, close and conditional resize chrome. Content activation re-shows hidden floating stages
for in-session `HIDE` recovery.

C3-3f appends visibility to the marked detached options field. Capture stores `Stage.isShowing()`;
missing or malformed visibility reads as visible, so legacy layouts and C3-3e options keep their
previous behavior. Manager-less detached panes receive neutral option metadata with their actual
visibility. Manager-backed restore configures and adopts hidden stages without calling `show()` and
suppresses their selection activation during construction. These windows remain enumerated by
`WindowManager` and recover through content/Open Views activation or `DockWindow.show()`. Manager-less
restore creates a raw hidden stage without a `DockWindow`; content/tab/Open Views activation remains
its recovery path. If the persisted focus index names a hidden stage, focus falls back to MAIN, and
`restoreSession` reports MAIN's actual selected document after the layout is applied. The later
C3-3/C3-4 slices below add custom-window chrome/visibility, public `WindowOptions`/`WindowState`
visibility and the versioned all-window session schema.

C3-3g optionally appends a whole-group redock anchor to the marked detached options field. Its near/far
leaf indices refer to the persisted, pruned dock tree, not live pane identities. Capture uses the
manager's retained `DockArea.Anchor`; single-content floats and manager-less panes have none. Startup
editor pruning remaps surviving indices and forgets anchors whose target leaves disappear. Restore
resolves an anchor only after the exact recorded tree has been rebuilt; invalid or replaced trees use
no anchor. The live handle also retains the tree shape and identity-ordered leaves, so later structural
moves invalidate the anchor. `WindowClosePolicy.REDOCK` reattaches the same pane/group at its original
side and share, without showing a hidden stage, confirming dirty content, or publishing content-close
lifecycles. If no anchor is usable, content returns to its normal home or MAIN. Explicit
`WindowManager.redock` continues to honor its requested target and policy. Automatic custom-window
restoration is added by C3-3j; anchors into minimized panes and persisted undo history remain follow-up work.

C3-3h appends `GROUP_ID\rnamespace:name` after detached window options. Capture writes the physical
`DockGroupId`; legacy or malformed identities allocate a fresh id. Startup and full restore reserve all
saved detached ids before dock shaping, generated ids skip reserved/allocated values, and the first
usable occurrence wins. Duplicate saved ids and collisions with live permanent panes receive fresh ids
without losing tabs, options, anchors or visibility. Ids remain reserved for the process lifetime, even
while undo retains an unregistered pane. Manager-backed and manager-less restore use the same resolved
id, and floating `DockWindow.id()` derives `namespace:window.name` from it. Docked/minimized identities,
permanent-role float identity and global custom/window-id arbitration remain follow-up work; the versioned
all-window schema is added by C3-4 below.

C3-3i stores custom-window visibility and remembered bounds in live-window descriptors keyed by the
stable `WindowId`, separate from legacy bounds. Capture includes only live handles; explicit close
removes the descriptor, and the next capture prunes any stale entry. A product-recreated window adopts
saved visibility without being shown when hidden, and saved geometry only when both saved and current
options remember bounds. Missing or structurally invalid descriptors fall back to normal visible
creation and legacy bounds; a valid descriptor with malformed visibility defaults to shown while
retaining its other fields.

C3-3j extends the descriptor with opaque content payload. Old six-, twelve- and thirteen-field descriptors
remain readable, though their option fields are ignored; current descriptors persist only visibility,
bounds, the remembered-bounds flag and payload/layout chunk counts, because title, decoration, close
policy, profile and resizability are owned by the product's current options. Capture reads
`WindowContent.saveState()`; payload encoding preserves empty and arbitrary strings and uses fixed-length
hashed keys with persisted monotonic generations below preference limits. Bounds use the same hashed
identity with legacy-read fallback. A failed save preserves the last good payload, strict descriptor read
failure prevents capture from pruning stored windows, and oversized payloads keep current metadata.
Invalid legacy custom `REDOCK` metadata reads as absent and the provider's close policy applies.
Custom-window descriptors and detached `WINDOW_OPTIONS` carry a `v1` schema token; descriptors or options
written by a newer schema are preserved untouched and are not rewritten or downgraded to `v1` on the next
save. Restore asks the single supporting `CustomWindowProvider` for fresh content/current options,
applies persisted bounds and visibility, and creates the stage without activation. Missing, ambiguous or failed restores
preserve their descriptors; already-live product ids win.

C3-3k persists `WindowContentState.layout` as a generation-matched sidecar using the standalone
`LayoutXml` node codec. The codec is registry-independent: it preserves namespaced ids, validates split
geometry, bounds input/output bytes, depth and node count, and rejects a slot root, but it does not
resolve groups or areas. Malformed or oversized layout is ignored while the rest of the descriptor
remains restorable; a failed encode keeps the last good layout, and an unusable remembered layout is
dropped instead of written unreachable. Payload and layout are best-effort and may be independently
stale or absent when handed to the provider. The shell passes the layout through unchanged and does
not interpret it. The versioned all-window schema is added by C3-4 below.

## 9. Shell frame and declarative chrome

### 9.1 `ShellProvider` and `ShellFrame`

```java
public interface ShellProvider {
    ShellFrame create(ShellContext context, ShellChromeProfile profile);
}

public interface ShellFrame extends AutoCloseable {
    Node root();
    void setDockRoot(Node dockRoot);
    ShellRegionHost regions();
}

public interface ShellRegionHost {
    List<ShellRegionSpec> regions(ShellChromeProfile profile);
    Node mount(ShellRegionSpec region, ShellRegionContext context);
    void update(ShellRegionSpec region, Node mounted);
    void dispose(ShellRegionSpec region, Node mounted);
}
```

Region hosts keep a stable wrapper Node across updates, apply style/visibility metadata, create fresh
contribution Nodes on the JavaFX Application Thread, reject null/parented results, isolate failures,
and dispose renderer/contribution/scoped-action resources idempotently. Empty overlay layers do not
pick up pointer bounds. Any region whose kind is `DOCK` mounts the exact runtime dock root, applies
its style/visibility metadata and never loads ordinary contributions. Region wrappers expose semantic
accessible names and menu/toolbar roles.

`ShellApplication` is the default composition root. Products do not subclass it; they provide a
`ShellProvider` or use the default. Zero providers select the neutral default frame, one selects the
product frame, and more than one fails before frame creation; there is no priority or silent fallback.
The runtime region host is published in `ShellContext.lookup()` before provider creation, and a custom
frame must return that same host and mount the exact runtime dock node beneath its stable, unparented
root. The default/custom paths share toolbar persistence and View-menu toolbar controls. Existing
IDE/test subclasses retain the legacy chrome hooks until C8 migration. C2-5 lands this frame contract
without `overlays()`;
`ShellFrame.overlays()` is added in C6-2 together with `OverlayHost` in `api.content`, so no
placeholder is exposed in the wrong module.

### 9.2 `ShellContext`

```java
public record ShellContext(Lookup lookup) {
    public Product product();          // resolved product, or null on the neutral path
    public ShellWindow window();
    public ActionRegistry actions();
    public ActionContext actionContext();
    public ShellChromeProfile profile();
    public Command command(String id);
    public Node icon(Command command, double size);
}
```

`ShellContext` stays lookup-backed so contributions can add services without growing the record
surface. The shell publishes the resolved `Product` in that lookup before provider/frame creation,
so `context.product()` and `context.lookup().lookup(Product.class)` return the same immutable
instance. All optional services have explicit defaults or `null`/`Optional` access; no deprecated
overloads.

### 9.3 `ShellWindow`

```java
public interface ShellWindow {
    Window window();
    Parent root();
    WindowManager windowManager();
    WindowSystem windowSystem();
}
```

The facade does not expose `BorderPane`, `TabPane` or concrete shell implementation types.

### 9.4 Shell regions

`ShellRegion` is chrome, not content layout.

```java
public record ShellRegionId(String namespace, String name) {}
public record ShellRegionKind(String id) {}

public record ShellRegionSpec(
        ShellRegionId id,
        ShellRegionKind kind,
        int position,
        Set<String> profiles,
        AreaStyle style,
        boolean visibleByDefault) {}
```

Built-in ids and kinds:

```text
nbfx:brand, nbfx:menubar, nbfx:toolbar, nbfx:ribbon,
nbfx:dock, nbfx:status, nbfx:overlay
```

Short forms such as `BRAND`/`brand` are accepted case-insensitively. Product-defined ids/kinds are
allowed and require `namespace:name`. The neutral default shell declares reusable `BRAND`, `MENUBAR`,
`TOOLBAR`, `DOCK`, `STATUS` and `OVERLAY` slots with no region-level profile restriction; neutral and
product profiles select them through their allow-lists. `RIBBON` is supported but product opt-in.
`ShellRegionRegistry.discover()`, `find(id)` and
`forProfile(profileId)` return immutable metadata snapshots. Empty profile sets mean all profiles;
non-empty sets match exact case-sensitive atomic ids (no commas or whitespace). `visibleByDefault` is
independent of discovery. Present-but-wrong-typed layer attributes make the region malformed; they do
not silently broaden visibility, profiles or ordering.

### 9.5 Declarative layer

```text
NbFx/ShellRegions/
  nbfx:brand/
  nbfx:menubar/
    File/
  nbfx:toolbar/
    main/
  nbfx:ribbon/
    Home/
      Clipboard/
  nbfx:dock/
  nbfx:status/
  nbfx:overlay/
```

Region metadata:

```xml
<folder name="nbfx:brand">
    <attr name="kind" stringvalue="nbfx:brand"/>
    <attr name="position" intvalue="10"/>
    <attr name="profiles" stringvalue="main"/>
    <attr name="styleClass" stringvalue="acme-brand"/>
    <attr name="visibleByDefault" boolvalue="true"/>
</folder>
```

Node contribution:

```xml
<file name="product.instance"
      instanceClass="org.example.ProductBrandBar"
      position="10"
      profiles="main"/>
```

Action reference:

```xml
<file name="save.ref"
      actionId="save"
      position="20"/>
```

Nested ribbon/menu folders:

```xml
<folder name="nbfx:ribbon">
    <attr name="kind" stringvalue="nbfx:ribbon"/>
    <folder name="Home">
        <folder name="Clipboard">
            <file name="paste.ref" actionId="paste" position="10"/>
        </folder>
    </folder>
</folder>
```

### 9.6 Annotations

```java
@ShellRegionRegistration(
    id = "BRAND",
    kind = "BRAND",
    position = 10,
    profiles = {"main"})
public final class BrandRegionDeclaration {}
```

```java
@ShellContributionRegistration(region = "brand", position = 10, profiles = {"main"})
public final class ProductBrandBar implements ShellContribution {
    @Override public Node create(ShellContext context) { ... }
    @Override public void dispose() { ... }
}
```

The layer owns region/position/profile metadata. The annotation accepts strings so product-defined
kinds do not require a platform constants class. `styleClass` is one CSS class token and maps to the
region's `AreaStyle` class set; richer style resources are authored in layer XML. The contribution does not hardcode placement.

`ShellContributionRegistry.discover()` reads metadata without constructing classes or Nodes.
`discover(region, profileId)` filters by exact atomic profile ids before construction, and
`load(region, profileId)` creates fresh per-shell instances. Returned entries are never cached or shared;
the mount owner must call `ShellContribution.dispose()` when releasing them. `create` returns a fresh,
unparented Node on the JavaFX Application Thread. `DOCK` is runtime-owned and rejects ordinary
contributions. Node mounting, detachment and idempotent host disposal belong to the shell-frame slice.

### 9.7 Region renderers

```java
public interface ShellRegionRenderer {
    ShellRegionKind kind();
    Node render(ShellRegionSpec region, ShellRegionContext context);
}
```

Built-ins:

- menu bar renderer;
- toolbar renderer;
- ribbon renderer;
- status renderer;
- brand/contribution renderer;
- dock renderer, which mounts `DockRuntime.root()`.

The default shell requires exactly one `DOCK` region. A custom shell presenting dockable content must
mount `DOCK` or provide an equivalent public `DockHost` adapter; a custom window with arbitrary
`WindowContent` may omit it.

### 9.8 Embedded mode

A host that already owns a JavaFX stage, scene and theme can embed the composed shell instead of
launching `ShellApplication`:

```java
public interface ShellEmbedding extends AutoCloseable {
    Node root();                       // unparented host-mountable root
    ShellContext context();            // product, profile, regions, toolbars, content/window services
    List<String> stylesheets();        // component sheet + resolved product sheets
    @Override void close();            // idempotent; JavaFX Application Thread
    static ShellEmbedding open();      // Lookup.getDefault() composition lookup
    static ShellEmbedding open(Lookup lookup);
}

@FunctionalInterface
public interface ShellEmbeddingProvider {   // platform-runtime SPI, exactly one
    ShellEmbedding open(Lookup lookup);
}
```

`ShellEmbedding.open(lookup)` resolves one platform `ShellEmbeddingProvider` from the global lookup
and composes the same product, layout, panes, `ShellProvider`/default frame, regions, profile,
toolbars, actions, content manager and window manager as the standalone shell. The supplied lookup
is the complete composition lookup; use a `ProxyLookup` to layer overrides over
`Lookup.getDefault()`. The host mounts `root()` into its own scene graph and keeps ownership of its
stage, scene and theme.

Embedded mode is deliberately stage-, session- and theme-neutral:

- it creates no `Stage` or `Scene` and does not set a window title/icons;
- it never installs or applies the application theme (`ThemeManager.install`/`attach`); panes and
  shell-owned windows add the shell component stylesheet, and without a `HostTheme` shell dialogs
  skip theme application. The embedded shell inserts its component stylesheet before an existing
  host theme so host rules still win, and removes it on close only from scenes where it made that
  insertion: a sheet the host added itself stays, and a scene from which the host detached the root
  before close is still cleaned. Embedded startup completes the runtime startup layout so empty
  docked placeholders collapse;
- when the supplied lookup publishes a `HostTheme`, the embedded shell applies that theme through
  explicit `ThemeScope`s (common controls, component token defaults, theme/accent styles) to the
  embedded root, its custom windows, detached stages, shell dialogs and owned popups; the host
  scene stylesheets/properties stay untouched and every scope closes with its window or embedding.
  `HostTheme.themeProperty()` is observed live: changing the property updates all active scopes via
  `ThemeScope.setTheme`; the default property is a constant snapshot of `theme()`. A null host
  theme fails open cleanly without leaving an active runtime; without a `HostTheme` the host styles
  the scene or the returned stylesheets itself and embedded windows remain neutral. Popups are
  scoped only when their owner window is an embedded shell window or their owner node lies inside a
  shell-scoped root; host popups are never touched;
- `stylesheets()` returns the immutable component + resolved product stylesheets (missing product
  resources are logged and skipped) so the host can add or order them in its own theme;
- it does not use `AppState`, restore or save window sessions, install a shutdown hook, publish
  `ShellWindowProvider`, dispatch global `@OnUiReady` tasks, install the application menu, or call
  `Platform.exit`/`LifecycleManager.exit`;
- product metadata is still resolved and published (`context.product()`), product root style classes
  apply to the embedded root, and the selected chrome profile is published in the context; the
  selected `ShellBranding.emptyEditorText()` is applied to the embedded main pane from the supplied
  lookup, while without a product the other `ShellBranding` identity hooks (title, icons, root
  style classes) are not consulted;
- floating/custom windows created from the embedded shell use the host theme when published
  (releasing it on hide/dispose and reapplying on show) and remain theme-neutral otherwise; the
  host owns closing its own host stage, and the embedded window manager does not expose the MAIN
  window/host stage as a closable or hideable `DockWindow`;
- close is idempotent, requires the JavaFX Application Thread, detaches the root from a
  `Pane`/`Group` parent, removes the component stylesheet from the host scene, disposes embedded
  windows (including HIDE-policy custom windows), closes the frame/regions/toolbars/content,
  disposes provider panes and clears the active runtime; open content is closed without
  confirmation, so the host must confirm unsaved work first, and `context()` returns `null`
  afterwards.

As with the standalone shell, one active shell runtime (full or embedded) is supported per JVM
(the docking/tab registries remain process-wide until the C8 migration); opening another while one
is active throws `IllegalStateException`, and disposal clears the active slot so reopening works.
Embedded `HostTheme` consumption covers the root and the shell's own windows, detached stages,
dialogs and popups through explicit scopes that follow `HostTheme.themeProperty()` live; editor,
output and popup/dialog components also use `ThemeManager.attachIfInstalled` and listen to
`ThemeManager.SCENE_THEME_PROPERTY` so standalone components update live and embedded content stays
neutral without a host theme.

## 10. Actions and reusable registration

### 10.1 Registration vs placement

`@ActionRegistration` defines behaviour once:

```java
@ActionRegistration(id = "save")
public final class SaveCommand implements Command {
    ...
}
```

The processor writes:

```text
NbFx/Actions/save.instance
```

`@ActionReference` defines placement:

```java
@ActionReferences({
    @ActionReference(id = "save", path = "ShellRegions/nbfx:menubar/File"),
    @ActionReference(id = "save", path = "ShellRegions/nbfx:toolbar/main"),
    @ActionReference(id = "save", path = "ShellRegions/nbfx:ribbon/Home/Clipboard"),
    @ActionReference(id = "save", path = "ContextMenus/Editor")
})
```

The same `Command` is reused. No duplicate action registration exists per surface.

### 10.2 Reference metadata

`ActionReference` supports:

- `id`;
- `path`;
- `position`;
- `separatorBefore`;
- `displayName`/bundle key;
- `iconName`;
- `contextType`;
- `languageId`;
- `mimeType`;
- `profiles`;
- presentation hints.

Context queries carry neutral metadata alongside selected objects:

```java
Lookup context = Lookups.fixed(
    selectedNode,
    new ActionContextMetadata("editor", "text/x-java", "java", "main"));
List<ActionRef> refs = ActionLayerReader.readForContext("ShellRegions/nbfx:menubar/File", context);
```

Different filter dimensions are ANDed; profile ids are ORed. A missing context/MIME/language value
excludes restricted references, while a null/blank profile means all profiles. `readForProfile`
filters only profile applicability for menu/toolbar consumers and rejects malformed nonblank query
tokens. Wrong-typed layer attributes or invalid filter tokens make a reference malformed and it is
logged/skipped rather than broadened. Presentation hints use atomic `key=value` entries.
`ContextSensitiveCommand.forContext`
provides a scoped view that follows the supplied lookup; calling `forContext` again on that view
creates a nested view with the new lookup first and the outer context as fallback. Context-aware menu construction uses
`LayerMenuBuilder.buildOwned(...)`; closing that result disposes scoped command views, while legacy
`build(...)` keeps canonical/global-context behavior.

### 10.3 Resolution

```java
Optional<Command> command = actionRegistry.resolve("save", contentLookup);
```

`ActionLayerReader.readForContext(path, Lookup)` reads and filters references for a surface.
`ActionRegistry` loads registered commands through `api.layer`; provider commands remain a
transitional fallback and valid layer registrations override the same provider id. `resolve` binds
through `Command.forContext(Lookup)`: context-free commands keep their canonical instance, while
context-aware commands may return a per-surface view. Editor active-document commands, shell
document commands and `ContextSensitiveCommand` views observe the document or context types in the
supplied lookup; a window or clicked-node context is represented by a changing lookup (for example
a `ProxyLookup` over that document or node), and views remain disabled while the lookup carries no
required document. The IDE window resolver binds commands whose `scopesToActiveDocument()` is true
to the window document first plus the global `ActionContext` fallback; focus-driven commands keep
following the global `ActionContext` (Build/Run still follow the focused Projects selection while
an editor is open). Commands registered through `@ActionRegistration` keep that global default too:
only a command overriding `scopesToActiveDocument()` to return `true` receives the window-document
scope. `DispatchingCommand.forContext` forwards context to both delegates and owns the
contextual children it creates, and region actions rebind against their region lookup. A null
window scope keeps canonical commands. There is no editor-document-specific `createScoped` provider API: callers
resolve against their context lookup and dispose non-canonical views they own (for example
`LayerMenuBuilder.Build`, `SourceElement`, and detached-window chrome teardown); `SourceElement`
uses its direct editor action when resolution yields only the canonical command. Disposing a bound
view removes its lookup listeners (and partial construction cleans up after itself); toggle state
follows the context document and detaches its property listener, and bound shell close commands
dispose idempotently.

### 10.4 Surfaces

The same placement model serves:

- menu bars;
- toolbars;
- ribbons;
- branding bars;
- context menus;
- status actions;
- command palette;
- keyboard map.

## 11. Content and documents

### 11.1 `Content`

```java
public interface Content extends Lookup.Provider, AutoCloseable {
    ContentId id();
    String instanceKey();
    ContentKind kind();
    String title();
    Node node();
    Lookup lookup();
    ContentRequirements requirements();
    boolean canClose();
    void close();
    ContentState saveState();
    void dispose();
}
```

`Content.node()` is stable across moves, theme changes, float/redock and presentation changes.

### 11.2 `ContentFactory`

```java
public interface ContentFactory {
    Content create(ContentState state) throws ContentCreationException;
    ContentState capture(Content content);
}
```

### 11.3 `ContentKind`

Extensible registered id:

```text
editor, view, output, terminal, canvas, product-defined
```

Files and URIs are sources, not content kinds.

### 11.4 `ContentManager`

`ContentManager` remains the public lifecycle/router:

```java
public interface ContentManager {
    default void open(ContentSource source) throws ContentCreationException;
    void open(Content content);
    void close(Content content);
    Optional<Content> find(ContentId id);
    List<Content> openContent();
    ObservableValue<Content> activeContent();
}
```

The default `open(ContentSource)` keeps older custom managers source-compatible; the platform
`platform.content.DefaultContentManager` implements it through `SourceRouter`. A source is opened
into one or more contents (for multi-file or multi-result handlers), all registered with the
manager; the first resulting content is activated even if another content was active. If a
resulting id is already open, the existing content is reused and the handler-created duplicate is
disposed instead of leaking or replacing it; a failure while disposing a duplicate is logged and
does not fail the opened content. A source no handler accepts or a handler that returns no content
reports a `ContentCreationException` with the source kind/handler context.

### 11.5 `EditorDocument` and `EditorService`

`EditorDocument` remains the document/editor contract and extends the content model. File is
optional; text/navigation/preview/state are capabilities.

`EditorService` remains the editor factory/registry. It creates `EditorDocument`s from
`ContentSource` or state.

`EditorPreview`, `OpenSources`, `FileSelectionContext` and `FileTypes` remain useful facades over
the generic model.

### 11.6 ContentSource and SourceHandler

```java
public record ContentSource(TransferKind kind, Lookup data) {
    static ContentSource of(TransferKind kind, Lookup data);
    static ContentSource of(TransferKind kind, Object... data);
}

public interface SourceHandler {
    Set<TransferKind> sourceKinds();
    default int priority() { return 0; }
    default boolean canHandle(ContentSource source) { return true; }
    List<Content> open(ContentSource source) throws ContentCreationException;
}
```

`ContentSource` is a neutral request to open content: `TransferKind` classifies the source
(`FILES`, `URIS`, `TEXT`, `CONTENT`, `NODES` or a product-defined kind) and the lookup carries the
concrete values, so a multi-file source carries every file and base content does not require a
`FileObject`. Conventions for neutral kinds are files/`Path`/`FileObject` in `FILES`, `URI` in
`URIS`, `String` in `TEXT`, content ids/instances in `CONTENT` and node model values in `NODES`;
handlers inspect only the types they understand.

`SourceHandler` is a `Lookup` service with its accepted source kinds, optional priority and
handling predicate. `platform.content.SourceRouter.open(source)` discovers handlers deterministically
(higher priority first, class-name tie-break), consults only handlers whose kinds contain the source
kind and whose `canHandle` accepts it, and stops at the first handler that owns the source. That
handler must return a non-empty list of non-null contents with unique non-null ids; an empty/null,
duplicate or null-id result, a null `sourceKinds()` set, a throwing `priority()`/`sourceKinds()`/
`canHandle()`, a runtime failure or a thrown `ContentCreationException` fails the open without
falling through to another handler and before any content is registered. Runtime failures are
wrapped in `ContentCreationException` naming the handler and source kind. No matching handler
returns empty from the router and makes `ContentManager.open(source)` throw
`ContentCreationException` naming the source kind. Each returned content is opened in order; the
first result is activated, and a duplicate id reuses the already-open content while disposing the
newly created candidate (cleanup failures are logged without failing the open). Handlers currently
run synchronously on the caller's thread and must not block it; background loading and cancellation
remain the next T4 source wiring step. Both standalone and embedded shells publish
`platform.content.DefaultContentManager` as `api.content.ContentManager` in their context lookup,
so source opening uses these same routing, activation and duplicate rules. Tests cover file/URI/text/node routing, priority/predicate/class-name ordering,
multi-file/duplicate opening, invalid results, runtime/checked handler failures and lookup
discovery.

## 12. Views

### 12.1 `ViewProvider`

`ViewProvider` remains the view content factory. It is a specialized content provider.

```java
public interface ViewProvider extends ContentFactory {
    String getId();
    String getTitle();
    default DockLocation getDefaultLocation() { ... }
}
```

### 12.2 `ViewManager`

```java
public interface ViewManager {
    void show(ViewProvider view);
    void show(ViewProvider view, ViewArea area, int position);
    void hide(ViewProvider view);
    boolean isShowing(ViewProvider view);
    List<ViewInfo> openViews();
    Optional<ViewInfo> activeView();
    void activate(String viewId);
    void addOpenViewsListener(Runnable listener);
    void removeOpenViewsListener(Runnable listener);
}
```

### 12.3 `ViewKind`

`ViewKind` remains an open typed id:

```java
ViewKind.NAVIGATOR
ViewKind.PROPERTIES
ViewKind.OUTPUT
ViewKind.TOOL
ViewKind.CUSTOM
ViewKind.of("acme.metrics")
```

It classifies registered views for menus/filters. It does not determine window, pane or
presentation.

Optional metadata registry:

```java
@ViewKindRegistration(id = "acme.metrics", displayName = "#Metrics", position = 500)
```

```java
public record ViewKindInfo(ViewKind kind, String displayName, int position) {}
```

## 13. Nodes and explorer

### 13.1 Model

```java
public interface NodeModel extends Lookup.Provider {
    String id();
    String displayName();
    default ResourceRef icon() { return null; }
    default ChildrenModel children() { return ChildrenModel.empty(); }
    @Override default Lookup getLookup() { return Lookup.EMPTY; }
    default void addChangeListener(Runnable listener) {}
    default void removeChangeListener(Runnable listener) {}
}

public interface ChildrenModel {
    List<NodeModel> children();
    void addChangeListener(Runnable listener);
    void removeChangeListener(Runnable listener);
    static ChildrenModel empty() { ... }
}

@FunctionalInterface
public interface ChildFactory {
    ChildrenModel create(NodeModel parent);
}
```

`ExplorerContext`:

```java
public record ExplorerContext(
        List<NodeModel> selected,
        Lookup mergedLookup,
        NodeModel focusOwner) {
    static ExplorerContext empty();
}
```

`NodeModel` defaults make leaves and lookup-free nodes ergonomic; `children()` returns
`ChildrenModel.empty()` by default and `icon()` may be `null`. Display name/icon changes notify node
listeners on the changing thread; `ChildrenModel.children()` must be a cheap, non-blocking immutable
snapshot, with asynchronous loaders publishing replacement snapshots and listeners allowed from any
thread (consumers marshal to FX). `empty()` is a shared immutable child model. `SimpleNodeModel`
keeps immutable id/children/lookup, supports mutable display name/icon with listener isolation and
provides `withFactory` as the lazy `ChildFactory` consumer; renderers may ask for the children of
visible nodes to decide whether they have children, so factories must return a cheap snapshot
promptly. `SimpleChildrenModel` validates unique child ids, defensively copies input, notifies on
the calling thread and logs failing listeners without stopping the others.
`ExplorerContext` defensively copies its selection, requires non-null selection/lookup with no null
nodes and unique non-null selected node ids, allows a nullable `focusOwner`, and has an `empty()`
value. No `Action[]`, no JavaFX and no `DataObject`/`DataNode`.

### 13.2 `NodeView`

`NodeView` is a T2-FX contract in `api.views`:

```java
public interface NodeView {
    enum Kind { TREE, LIST, TREE_TABLE, TABLE }
    Node node();
    void setRoot(NodeModel root);
    ExplorerContext selection();
    ReadOnlyObjectProperty<ExplorerContext> selectionProperty();
    void setActivationHandler(Consumer<NodeModel> handler);
    void setContextMenuBuilder(NodeContextMenuBuilder builder);
    default void dispose() {}
}

@FunctionalInterface
public interface NodeContextMenuBuilder {
    List<MenuItem> itemsFor(ExplorerContext context);
}

public interface NodeViewFactory {
    NodeView create(NodeView.Kind kind);
    static NodeViewFactory defaultFactory();
}
```

`NodeViewFactory` is the platform service contract; `platform.nodes` registers the default JavaFX
renderer and products obtain it via `NodeViewFactory.defaultFactory()` without importing T0
classes. Tree and tree-table kinds show the root row and lazily materialize/refresh expanded
descendants; list/table kinds show the root's children. All kinds support multiple selection and
preserve selection when child models refresh; the focus owner comes from the control's focus model
when focused. Selection and focused node lookups are published as `ExplorerContext`; `ResourceRef`
icons resolve through the owning module class loader (with optional `_dark` themed drawings and
missing module/resource skip), controls expose kind-specific accessible roles/names, and an
optional `NodeContextMenuBuilder` supplies fresh `MenuItem`s on menu opening (builder failures are
logged and yield an empty menu). `selectionProperty()` publishes selection/focus changes only when
the selected nodes or focus owner actually change, node metadata listeners refresh visible cells
and child/structural updates coalesce from non-FX threads, and an optional activation handler
handles Enter/double-click on a non-empty cell (clicks on headers, scroll bars, empty space or the
tree disclosure arrow and Enter without a target do not activate; Enter is consumed only when
activation happens). Mutations and selection reads run on the JavaFX
Application Thread; `setRoot(null)` detaches subscriptions, `dispose()` is idempotent, clears
root/items/selection and blocks late expansion or updates from resubscribing. The default renderer
provides icon/name cells today; custom cells, badges, DnD, inline rename, grouping/filter/sort and
the layer-backed context-menu migration remain follow-up work.

## 14. Styling and theming

### 14.1 Theme and typed tokens

```java
public interface Theme {
    String id();
    String displayName();
    ThemeMode mode();              // concrete LIGHT/DARK for a resolved theme
    String accentScheme();
    List<ResourceRef> stylesheets(); // theme + active accent overlay, in order
    ThemeTokens tokens();
}

public interface ThemeTokens {
    Map<String, String> values();
    Optional<String> value(String id);
    Optional<Color> color(String id);
    Optional<Double> length(String id);
    Optional<Double> number(String id);
    Optional<String> font(String id);
    static ThemeTokens empty();
    static ThemeTokens of(Map<String, String> values);
}
```

`ThemeTokens` values are already-resolved CSS token definitions (platform/component token defaults,
then the theme, then the active accent overlay); token references such as `-nbfx-accent-text:
-nbfx-accent` are followed when building the snapshot. CSS declarations with a blank value are
logged and skipped instead of failing the snapshot. Typed accessors parse hex/rgb/color names,
unitless or case-insensitive `px` lengths (decimal/sign only; no unit suffix or exponent), finite
numbers and font values, returning empty for missing or unparseable values. Token ids are CSS
property names such as `-nbfx-accent`. `Theme.mode()` reports the effective `LIGHT`/`DARK` mode;
`ThemeMode.SYSTEM` is a manager selection resolved through the OS color scheme. Token-default CSS
and `ThemeTokenProvider` resources must target `.root, .nbfx-theme-scope` so the same values work in
a scene and an embedded scope; the `@ThemeTokenRegistration` processor lives in `api.theme` with
the annotation. Parsed snapshots are cached in the background keyed by theme, accent, mode and the
current token stylesheet list, so scopes and manager refreshes do not reread CSS on the FX thread.
Only the active theme is prefetched by the manager; listing themes does not parse every theme.
`Theme.tokens()` may wait on first access to a cold cache while parsing runs off the FX thread,
and later accesses are cached; failed parses are evicted so a later call retries. A daemon
`WatchService` on the user `nbfx-themes` folder invalidates the cache when an overlay or sidecar
changes; token/theme registration invalidation clears derived snapshots as well, and live scopes
reapply themselves so edited user-theme tokens reach their `tokens()` snapshot.

### 14.2 ThemeManager

```java
public interface ThemeManager {
    String SCENE_THEME_PROPERTY = "nbfx.theme.url";
    ObservableValue<Theme> theme();
    List<Theme> themes();
    List<String> accentSchemes();
    ThemeMode mode();              // configured SYSTEM/LIGHT/DARK selection
    void configure(ThemePolicy policy);
    Optional<ThemePolicy> policy();
    void setTheme(String id);
    void setMode(ThemeMode mode);
    void setAccentScheme(String id);
    void install();
    void dispose();
    boolean isInstalled();
    void attach(Window window);
    void attach(Scene scene);
    void attach(DialogPane dialogPane);
    default void attachIfInstalled(Scene scene);
    default void attachIfInstalled(DialogPane dialogPane);
    ThemeScope createScope(Parent root);
    ThemeScope createScope(Parent root, Theme theme);
}
```

`ThemeManager` is published as a service by `platform.theme`; the implementation module exports no
public package and the legacy `NbfxTheme` engine facade is internal. `configure(ThemePolicy)` applies
a product policy's defaults and selection constraints (policy-seeded values do not become user
choices; mismatched concrete defaultTheme/mode pairs and invalid alternate defaults are rejected;
fixed policies force defaults and reject mutations), selects the policy default matching the OS or
concrete mode, follows live OS scheme changes while the theme remains policy-seeded, `policy()`
reports the active policy and is cleared by `dispose()`, and the
internal View > Theme menu disables selections (including the accent submenu) when the policy is not
user-selectable while exposing only shipped accents. `install()` starts
application-wide theme application (OS color-scheme following and windows shown later),
`dispose()` releases application-wide listeners, window/dialog attachment listeners and tracked
scenes, and `attach`/`attachIfInstalled` apply the active theme to scenes, windows or dialog panes.
`attach(Scene)` never installs application-wide following; repeated `attach(Window)`/`attach(DialogPane)`
calls are idempotent, and `attachIfInstalled` is a no-op when the application theme is not
installed, keeping optional popups and dialogs theme-neutral in embedded hosts.
`SCENE_THEME_PROPERTY` carries the applied theme stylesheet URL on scenes for components that cache
resolved CSS colors (`CodeEditor` and `ConsolePane` listen to it). `createScope(Parent)` follows the
live active theme; `createScope(Parent, Theme)` creates an explicit host-owned scope that does not
follow later manager changes. Its observable active `Theme` follows mode, theme and accent changes,
including legacy `NbfxTheme` notifications and OS scheme changes when the mode is `SYSTEM`.
UI-mutating calls require the JavaFX Application Thread; unknown themes and accents fail with an
actionable `IllegalArgumentException`. `manager.themes()` lists bundled themes, `@ThemeRegistration` themes and user overlay files in
`nbfx-themes`. Built-in themes are `light`, `dark`, `high-contrast` and `solarized-dark`; modules
add themes with `@ThemeRegistration` and users overlay stylesheets in the `nbfx-themes` folder.
Built-in accent schemes are `default` (keep the theme accent), `teal`, `purple` and `amber`, with
light/dark overlays in `platform.theme`. `api.theme` is 1.5 (observable `HostTheme.themeProperty()`
and paired policy defaults, with the 5-arg `ThemePolicy` constructor retained) and dependents using
those additions declare the 1.5 floor; `platform.theme` 1.4 is the internal runtime.

### 14.3 Declarative theme registration

```java
@Retention(RetentionPolicy.SOURCE)
@Target(ElementType.TYPE)
@Repeatable(ThemeRegistrations.class)
public @interface ThemeRegistration {
    String id();
    String displayName() default "";
    ThemeMode mode() default ThemeMode.LIGHT;
    String stylesheet();
}
```

`@ThemeRegistration` declares a concrete CSS theme; `ThemeRegistrations` is its repeatable
container. The annotation processor lives in `api.theme` with the annotations, validates the
declaration, and writes `NbFx/Themes/<id>` (`LayerPaths.THEMES`, `api.layer` 1.13) with `owner`,
`stylesheet`, `mode` and `displayName` attributes. Ids are file-safe atomic tokens (no
slash/backslash, control/whitespace/comma or forbidden filename characters); duplicate ids in one
compilation and the reserved `template` id fail compilation. Duplicate ids across two modules are
not detected at compile time (the processor runs per module and the merged layer keeps one
`NbFx/Themes/<id>`, so layer order decides); modules must coordinate ids. `stylesheet` is a
trimmed class-relative CSS path with no leading slash, backslash, control/forbidden characters or
empty/`.`/`..` segments, and it must exist on the compilation classpath (a missing resource fails
compilation). `mode` is concrete (`LIGHT` or `DARK`, default `LIGHT`); `SYSTEM` is rejected
because a registered theme is one stylesheet. `displayName` is a single-line literal only (no
bundle-key lookup or localization); blank derives a readable name from the id.

`ThemeRegistry` resolves stylesheets relative to the annotated class, caches declarations until
`NbFx/Themes` changes, and merges them with bundled themes and user overlays. Registered themes
participate wherever built-in themes do: `NbfxTheme.themes()`, `ThemeManager.themes()`/`setTheme()`,
typed token snapshots (component defaults, then registered stylesheet, then active accent overlay),
scene/window/dialog application, `ThemeScope`, and `ThemePolicy` defaults and validation. Their
declared mode determines the scene `ColorScheme`; selecting one sets that concrete mode. A file
with the same id in the `nbfx-themes` folder overlays the stylesheet while registered mode and
display name remain authoritative; brand `theme.scheme.<id>` stays the highest-priority mode
override. A declaration with invalid metadata, an unresolvable owner class or stylesheet, the
reserved `template` id, or an id colliding with a bundled theme is skipped with a warning, so one
bad registration cannot break startup or the theme menu. The applied scene records its theme URL,
so if a selected registered theme's layer entry disappears, the next reapply/theme switch
recognizes and removes its stale sheet before applying the bundled fallback. Registry invalidation
also clears cached token snapshots and reapplies the active theme on the FX thread (deferring via
`Platform.runLater`, coalescing off-FX bursts into one reapply, and ignoring when no toolkit runs),
so a removed selected registration drops its stale sheet immediately without an explicit reapply
and a newly registered theme enters live scenes and menus. `ThemeRegistrationSupport` and the `api.theme` processor keep separate copies of the
validation rules for module layering; `ThemeRegistrationParityTest` holds both to the same id,
stylesheet-path and display-name decisions.

### 14.4 ThemeScope and HostTheme

```java
public interface ThemeScope extends AutoCloseable {
    Theme theme();
    ThemeTokens tokens();
    void setTheme(Theme theme);
    @Override void close();
}

public interface HostTheme {
    Theme theme();
    default ReadOnlyObjectProperty<Theme> themeProperty() {
        return new ReadOnlyObjectWrapper<>(null, "theme", theme()).getReadOnlyProperty();
    }
}
```

`ThemeScope` applies/removes only its own stylesheets, style class (`nbfx-theme-scope`) and token
set on its `Parent` root. It adds the common control stylesheet first (so stock controls are styled
inside a host that did not install the global theme), then the component token defaults and the
theme/accent stylesheets, never mutates the host scene, follows live manager theme/accent changes
through a weak manager listener, preserves pre-existing host stylesheets/classes, and detaches all
of its own entries idempotently on `close()`. Scopes must be closed when no longer needed
(preferably with try-with-resources): the weak listener prevents an unreferenced scope from being
pinned by the manager, but its root styles remain until `close()`. `setTheme`, `close` and the
manager UI-mutating calls require the JavaFX Application Thread and reject other threads. Bundled
theme CSS, the template and documented user/custom themes use `.root, .nbfx-theme-scope` so the
same tokens apply to scoped subtrees. `HostTheme` is the host-owned theme hook for embedded
content; `EmbeddedShell` resolves it from the supplied lookup and follows `themeProperty()` live
(its default returns a constant property of `theme()` for snapshot hosts). Host theme scopes cover
the embedded root plus the shell's own custom windows, detached stages, shell dialogs and owned
popups, release on hide/dispose and reapply with the current host theme, and update through
`ThemeScope.setTheme` when the property changes without touching host scene styles or properties.
Built-in theme resources resolve
through the owning theme module, user overlays through the documented `nbfx.themes` pseudo-module,
and custom `Theme` resources through the owning module's class loader (no global/context-classloader
fallback). Theme scopes precompute stylesheet URLs and tokens before mutating a root, so a malformed
custom theme cannot leave a partially applied scope.

Production call sites are migrated off the legacy static facade: `ShellApplication` is the sole
`install`/`dispose` owner for standalone shells, shell windows/dialogs/custom windows/panes attach
through `ThemeManager`, while editor/output/popup/dialog components are theme-neutral via
`attachIfInstalled` and `SCENE_THEME_PROPERTY`. Components no longer self-install the theme:
applications using those modules without the standalone shell must install a manager or provide a
host scope; embedded host popups owned by shell surfaces are covered by the host-theme scopes while
host-owned popups stay untouched. The internal View > Theme menu uses the manager for mode, theme
and accent selection.
`NbfxTheme.apply(Scene)` no longer installs global listeners, and `platform.theme` exports no
package (consumers compile against `api.theme` 1.5 and keep `platform.theme` 1.4 as runtime
implementation). Product theme policies, declarative `@ThemeRegistration` themes and the
main/detached/dialog/popup live matrix (including live embedded host scopes) are wired in; remaining
CJAP-3 work is `platform.design`.

### 14.5 Layers

1. component token defaults;
2. active theme;
3. product brand/style;
4. area/group style;
5. content style;
6. plugin scoped style.

### 14.6 AreaStyle and ContentStyleContext

`AreaStyle` is an M-tier `api.layout` value. `ContentStyleContext` is a T2-FX `api.content` value;
`api.theme` does not depend on layout/content.

```java
public record AreaStyle(
        Set<String> styleClasses,
        List<ResourceRef> stylesheets,
        List<ResourceRef> themeOverlays) {}

public record ContentStyleContext(
        ViewArea area,
        DockGroupSpec group,
        ThemeTokens tokens,
        Set<String> styleClasses) {}

public interface StyledContent extends Content {
    void applyStyle(ContentStyleContext context);
}
```

The host calls `applyStyle` on attach, move and theme change. Ordinary JavaFX content uses CSS;
Canvas/3D content reads typed tokens.

## 15. Design system

`platform.design` is an internal neutral component kit:

- buttons, toggles, fields, combo boxes, spinners, check/radio, progress, sliders;
- toolbars, status bars, cards, drawers, collapsible sections, empty states;
- tables, trees, tree-tables, lists;
- dialogs, notifications, About, file chooser;
- tabs, menus, context menus, breadcrumbs;
- density, typography, spacing, radius, focus ring, icon sizing, motion;
- accessibility roles, names, keyboard traversal and contrast.

Products may use it, restyle it or replace it. The public contract is tokens/style classes/a11y,
not concrete platform control classes.

## 16. Status bars

```java
public enum StatusScope {
    WINDOW,
    AREA,
    GROUP,
    CONTENT
}
```

`@StatusRegistration` gains scope/target metadata. `StatusElement` remains the contribution
contract. `StatusBar` remains the renderer.

Multiple hosts are allowed:

- shell window status bar;
- area-local status;
- group-local status;
- content-local status;
- custom-window status.

## 17. Overlays and HUD

```java
public enum OverlayAnchor {
    CONTENT,
    GROUP,
    AREA,
    WINDOW
}

public enum OverlayInputMode {
    PASS_THROUGH,
    HUD,
    INTERACTIVE
}

public record OverlaySpec(
        OverlayId id,
        OverlayAnchor anchor,
        int layer,
        boolean focusable,
        OverlayInputMode inputMode,
        boolean visibleByDefault) {}

public interface OverlayHost {
    void add(OverlaySpec spec, Node node, Lookup lookup);
    void remove(OverlayId id);
    void setVisible(OverlayId id, boolean visible);
}
```

`OverlayContent` is an optional content capability exposing an `OverlayHost`.

Normative mode table:

| Mode | Pointer input | Keyboard focus | Action context | Accessibility |
|---|---|---|---|---|
| `PASS_THROUGH` | ignored by overlay; delivered to content below | none | inherits owner | exposed as informational content when useful |
| `HUD` | overlay may display hover/status but is not interactive | none | inherits owner | informational role/name |
| `INTERACTIVE` | handled by overlay | participates in traversal | overlay Lookup while active | standard interactive roles |

Validation rejects `focusable=true` unless `inputMode=INTERACTIVE`. Descendants of `PASS_THROUGH`
and `HUD` cannot be interactive.

Rules:

- overlays are not split leaves;
- `ShellRegionKind.OVERLAY` is a window-level overlay slot;
- `PresentationId.OVERLAY` is a dockable overlay-group presentation;
- `OverlayHost` is the anchored HUD layer model;
- overlays follow their anchor across move/float/redock;
- closing/moving the owner disposes or reattaches the overlay;
- overlays use `ThemeScope`/typed tokens;
- overlay state persists with its owning content/area/window.

## 18. Drag and drop

### 18.1 Transfer source

```java
public interface TransferSource {
    TransferKind kind();
    Lookup data();
}
```

Kinds: `CONTENT`, `FILES`, `URIS`, `TEXT`, `NODES`, product-defined.

### 18.2 Targets, request and decision

```java
public enum TransferMode {
    MOVE,
    COPY,
    LINK
}

public record DropTarget(DropTargetKind kind, String id) {}

public record DropRequest(
        TransferSource source,
        DropTarget target,
        Point2D location,             // local to target root
        TransferMode requestedMode,
        Lookup context) {}

public record DropDecision(
        boolean allowed,
        TransferMode effect,
        String reasonKey,
        DockPlacement placement) {}
```

### 18.3 Handler

```java
public interface DropHandler {
    DropTarget target();
    Set<TransferKind> sourceKinds();
    DropDecision evaluate(DropRequest request);
    void perform(DropRequest request, DropDecision accepted);
}
```

Registration:

```java
@DropRegistration(target = "map", sources = {"files", "uris", "nodes"})
```

### 18.4 Routing

- Internal content/group drag over tab strips, headers, split handles or window edges uses
  `DockPolicy`/`DockController` before content drop handlers.
- External/domain drags use the topmost target handler in this order: content, overlay, group, area,
  global fallback.
- The accepted `DropDecision` is authoritative; `perform` cannot recompute a different effect.
- Escape cancels without mutation and restores source/focus.
- Multi-select preserves source order.
- Rejection exposes a non-color reason and an accessible announcement.
- Move/split/float/redock have keyboard/command equivalents with explicit target selection.

### 18.5 Normative interaction semantics

#### Multiwindow lifecycle

- Floating detaches a group/content without changing content ownership.
- Empty source groups are removed or retained by explicit area/product policy.
- `WindowClosePolicy.REDOCK` returns a whole group to its original split/share when available,
  otherwise returning content to its normal home or default main area.
- `WindowClosePolicy.CLOSE_CONTENT` requests normal content close and honors dirty vetoes.
- `WindowClosePolicy.HIDE` hides the window without closing/redocking content.
- Main-window close applies the chosen policy to owned floating/custom windows and may be vetoed.
- A `ContentId`/instance key is unique across all windows at runtime.

#### Focus and action context

`FocusController` tracks three independent facts:

1. OS-window activation;
2. logical selection (active group/content);
3. keyboard focus.

The current slice implements window and group tracking: real stage focus selects the active window,
stage hide/close falls back to MAIN and clears the group, and the component pane updated by selection,
click or window activation selects the active group. Products observe the result through the
`ActiveWindowContext` service (`activeWindow()`/`activeGroup()`); the active content stays on
`ActiveComponentContext`. The global action context additionally carries the current `WindowId` and
`DockGroupId`, so window-scoped commands can match without reaching into the shell. Precise focus-within-window ordering for split
groups remains future work. Group tracking is seeded at startup and its listener is removed when the
shell stops. Closing the slid-in tab of a minimized group returns focus to the pane that held it
before the slide, or to MAIN. When a focused docked pane disappears, the shell republishes the active
component and moves focus to the remaining component/last-focused pane, or MAIN; hidden detached
teardown is excluded. Keyboard focus remains the JavaFX focus owner, and `ActiveComponentContext`
publishes the selected editor/view for the global action context. A focused custom window publishes
its content lookup as `ActiveComponent.LookupComponent`, so global actions also follow arbitrary
product content; an empty custom lookup keeps the last selection-bearing context.

Context precedence is:

1. interactive transient UI (palette, menu, overlay);
2. keyboard-focused content/overlay;
3. selected content in the active group;
4. active group/window fallback;
5. application-global context.

Menus use a context snapshot. Float/redock/close/overlay dismissal restores focus deterministically.
Moving the selected content to another group keeps it selected there, and its content instance and
lookup are unchanged. Undo restores the source selection and redo the target selection; unlike the
move itself, undo/redo may reveal that content's window.

#### Minimize, maximize and slide

The existing context-menu/pointer operations also have Window-menu commands and shortcuts:
`ActionIds.MAXIMIZE_PANE` (Shortcut+Shift+M) toggles the focused pane in the main area between
maximized and restored and is disabled for detached panes; `ActionIds.MINIMIZE_PANE`
(Shortcut+Shift+Minus) minimizes the focused view group to its sliding side and is disabled for
MAIN, editor, detached and other non-view panes.

Both operations, the pane header button and the context menu consult the pane's
`ViewAreaCapability` set. A declared pane (`NbFx/WindowPanes` `capabilities` attribute) supplies the
set for its role; an empty declaration keeps neutral defaults: MAIN/editor panes maximize, detach and
close, docked view panes minimize/maximize/detach/close, detached panes only move/close, and slide
panes only close. A denied `MINIMIZABLE`/`MAXIMIZABLE` hides or disables the corresponding operation.
A denied `DETACHABLE` disables float/detach in the tab and Configure Window menus and blocks
drag-out detach; floating the MAIN pane as a group floats all its tabs into a new window without
detaching the main pane itself. A denied
`CLOSABLE` disables closing a whole group in the tab menus; closing an individual tab and the global
document commands remain content actions.

The Window menu lists the open windows with their display titles and a radio mark on the active one;
choosing an entry shows that window. `ActionIds.NEXT_WINDOW`/`PREVIOUS_WINDOW` cycle through the same
list, MAIN first, wrapping around and showing the chosen window (Shortcut+Alt+Period/Comma); they skip
hidden windows and are disabled while fewer than two windows are showing. `ActionIds.CLOSE_WINDOW` closes the active detached or custom window through its configured close
policy and is disabled for MAIN (Shortcut+Shift+F4). `ActionIds.CLOSE_OTHER_WINDOWS` closes every
detached/custom window except the active one and is disabled when none other exists. `ActionIds.HIDE_WINDOW` hides it without closing
its content and has no keyboard accelerator.

`ActionIds.RESTORE_MINIMIZED` (Shortcut+Alt+U) restores every user-minimized group from the sliding
sides, last-minimized first, without moving keyboard focus. It is disabled while nothing is
user-minimized (panes set aside by maximizing do not count) and restores a maximized pane first.
Group side/size/anchor state is already persisted with the pane layout, so restore-all places groups
correctly after a restart.

#### Empty and recovery states

`HostState` distinguishes `EMPTY`, `LOADING`, `MISSING` and `ERROR`. Empty groups/areas/windows expose
product-owned `EmptyState` contributions with accessible recovery actions. Last-content-close,
minimized-area restore and missing-content recovery return focus to a valid owner.

#### Accessibility, motion, RTL and localization

- Tabs/groups/splitters/float controls/chrome/drop feedback expose role/name/state.
- Selected state and keyboard focus are distinct.
- Menu/ribbon overflow, mnemonics and accelerator conflicts are keyboard accessible.
- Canvas/3D content provides an accessible alternative or semantic overlay.
- Reduced motion disables docking/floating/overlay/drawer animation.
- High contrast uses non-color state cues and validated product/CSS fallbacks.
- `DockSide`/placement values are logical start/end/top/bottom/center; the default shell mirrors
  start/end for RTL.
- Proper names may be raw strings; user-visible copy uses bundle keys or `#key` references.

## 19. Persistence

### 19.1 Stores

- `WindowStateStore`: owns `SessionState` (all windows plus active window);
- `ContentStateStore`: owns only per-content payloads keyed by `ContentId`/instance key;
- `WorkspaceStateStore`: workspace-scoped preferences/layout;
- `Settings`: typed settings.

`ContentStateStore` does not own content order or window placement.

The current `WindowStateStore` implementation is `ViewStateStore`. Its schema 2 persists a
`SessionState` under one `session/windows/<hashed id>` entry per window. The shell reports every live
`DockWindow` (MAIN, FLOATING and CUSTOM) through `WindowSink.snapshotSession()`. The active window is
tracked by `FocusController` from real stage focus, with MAIN as the fallback. Reserved, duplicate or non-canonical
ids are filtered and a missing MAIN entry is synthesized, so a bad product id cannot abort a save.
The session is layout/geometry/options-level: content payloads and custom content remain in the shell
sidecars. On restore, a custom window takes visibility, remembered bounds and geometry from its session
entry, while the provider's current options own title, decoration, close policy, profile and
resizability; the sidecar supplies the content payload and layout. A missing entry falls back to the
sidecar descriptor. An entry written before the options existed keeps the sidecar visibility, and
`REDOCK` is not applied to custom windows. Detached floating panes likewise take geometry and the safe
profile/decoration/close-policy/resizability/visibility options from their session entry while the
sidecar keeps the tabs, redock anchor and content. The window system writes the reported session and
preserves loaded non-MAIN entries it does not receive.

After restoring the layout the shell captures a post-restore session baseline. A window restored and
then closed before the first regular save is therefore treated as closed instead of being preserved as
not-yet-reported.

### 19.2 WindowState and SessionState

`WindowState` is one window and contains:

- areas/groups/tree/dividers;
- content ids/order/active content;
- geometry and profile;
- references to content-state payloads.

`SessionState` contains all `WindowState`s plus the active window id. A non-empty session must contain
exactly one MAIN entry with the canonical `nbfx:window.main` id. Each `SessionWindowState` also carries
the safe per-window options that belong to the window rather than its content: visibility, title,
decoration, close policy, resizability and remembered bounds. The title is the persisted creation
option, not a live tab-derived title. Icons, owners and modality remain product-owned and are not
persisted.

`DockWindow.state()` returns `WindowState`. `WindowSink.snapshotSession()` reports the live
all-window session for persistence; its default wraps `snapshot()` as the canonical MAIN entry, and a
shell owning detached/custom windows overrides it. The window system persists that session and keeps
previously loaded non-MAIN entries the shell does not report yet, so a save does not collapse them to
MAIN-only. Once a window has been reported, a later absence is treated as closed and is not
resurrected. An empty first report is a no-op rather than a wipe, and a loaded non-MAIN active id is
retained while the sink reports only the default MAIN shape. A session-level
`WindowSystem.snapshot()` that returns `SessionState` remains the final read-side wiring step.

No JavaFX types are persisted.

### 19.3 Migration

- old sessions read once;
- backup retained;
- new format written immediately;
- missing content/window/monitor/corruption produces diagnostics and deterministic fallback to the
  normalized product default layout;
- public compatibility APIs are not retained.

A legacy single-window snapshot is wrapped as the canonical MAIN entry and rewritten as schema 2 on
first read while its original keys stay as the backup. The session is written only after all window
entries, the backup and a completion marker, and the schema is flipped last; an interrupted write is
therefore read as incomplete and falls back to the backup instead of masking it.

A corrupt or incomplete session falls back to that backup, then to the defaults. An unknown future
schema is read through the backup only and is never rewritten: reads preserve it and saves refuse to
overwrite it, so newer data survives a downgrade.
Window entries are read in stable identity order; duplicate or unreadable entries are skipped, a
missing active id falls back to MAIN and then the first window, and a non-empty session without a
single unique MAIN invalidates the session rather than resurrecting a partial one.

`SessionState`/`SessionWindowState` live in `api.shell` and contain only ids, kinds, strings, numbers,
booleans and enums; no JavaFX type is persisted.

## 20. Extensions and ownership

`api.plugins` provides:

```java
public interface ContributionOwner extends AutoCloseable {}

public interface Contribution {
    String id();
    ContributionOwner owner();
}

public interface ContributionRegistry {
    void register(Contribution contribution);
    void unregister(ContributionOwner owner);
    void addChangeListener(Runnable listener);
    void removeChangeListener(Runnable listener);
}
```

All chrome/content/action/theme/status/node contributions participate in ownership/invalidation.

Portable libraries may expose ServiceLoader SPIs; adapters bridge them into CJAP contributions.
NBM modules remain the installation/lifecycle mechanism. No feature-pack API exists.

## 21. Build and composition

- NBM modules are the build/install unit.
- Clusters group modules for distribution.
- Kit modules group modules as one plugin-dialog feature.
- Product variants select clusters/kits at build time (`family`/`variants` in `product.yaml`;
  `ProductDescriptorTool plan --variant <id>` resolves the selected sets and effective metadata).
- `product.yaml` drives identity/packaging, not a second module graph; variant metadata selects
  existing clusters/kits and has no module/dependency/feature/pack fields.
- `nbfx.extra.clusters` and fragments support downstream builds.
- Gradle-built libraries are wrapped as NBM library modules when used by an NBM product.
- Classpath/embedded/app-plugin modes are explicit non-NBM modes for libraries and custom shells;
  they get no NBM kit/update semantics. An embedded shell mounts the same composed shell root in a
  host scene through `ShellEmbedding` without owning the host stage, scene, theme or session.

## 22. Threading and lifecycle

- Model/policy/persistence APIs are thread-safe and JavaFX-free where declared.
- UI creation/mutation runs on the JavaFX Application Thread.
- `ShellApplication` owns `ShellRuntime`, `DockRuntime`, `ThemeManager` and registries.
- Each window has its own `ShellContext`, focus scope and theme attachment.
- Contributions/content/hosts/windows are disposed on close/unload.
- Embedded shell open/close run on the JavaFX Application Thread; the host mounts and owns the
  embedded root in its own scene and calls `close()` on the JavaFX Application Thread.
- Layer changes invalidate affected registries and rebuild only affected regions.
- Background source/task work never blocks the FX thread.

## 23. UX and accessibility

- active window → group → content focus is visible;
- every drag/drop/split/float operation has a keyboard/command alternative;
- tabs/groups/content expose accessible roles/names/state;
- all user-visible strings use bundle keys;
- RTL mirrors drop/split affordances;
- high contrast and reduced motion are respected;
- empty/first-run layouts are useful;
- missing content/window/monitor is reported once;
- drop rejection has a reason;
- custom shells retain the same behavior contract.

## 24. Declarative example

```text
NbFx/
  Actions/
    save.instance
    build.instance
  ShellProfiles/
    main/
    floating-editor/
  ShellRegions/
    nbfx:brand/
      product.instance
      open.ref
    nbfx:menubar/
      File/
        save.ref
    nbfx:toolbar/
      main/
        save.ref
        build.ref
    nbfx:ribbon/
      Home/
        Clipboard/
          paste.ref
    nbfx:dock/
      kind=nbfx:dock
    nbfx:status/
      progress.instance
      source-health.instance
    nbfx:overlay/
      palette.dynamic
  LayoutAreas/
    product:side/
  DockGroups/
    product:side.main/
  Layouts/
    product.default.xml
  Views/
    metrics.instance
```

The same `save` action is referenced in menu, toolbar and ribbon. The shell frame arranges the
regions; the dock runtime owns content layout; overlays sit above the appropriate scope.

## 25. Usage scenarios

### 25.1 Live-data cockpit

- dynamic per-target content tabs;
- compact toolbars/status;
- floating instrument windows;
- charts/canvas content;
- source-health diagnostics;
- context-sensitive attach/detach/profile actions.

### 25.2 Architecture/knowledge workbench

- workspace open/recent/reload;
- model tree/checks/inspector;
- document/preview content;
- perspective layouts;
- comparison custom window;
- scoped theme and product chrome.

### 25.3 Document editor/vault

- pinned tabs and recursive split groups;
- per-document state;
- palette/quick open overlays;
- external-change handling;
- plugin contributions/unload;
- product-native shell/theme.

### 25.4 Geospatial/EO workbench

- globe/map canvas content;
- HUD/overlays/drawers/timeline;
- file/URI/node drops;
- typed theme tokens;
- custom presentation windows;
- content-owned render loop and gesture routing.

## 26. Migration map

| Existing API | Target |
|---|---|
| `ShellBranding` | `Product`/`ProductIdentity`/`ProductStyle` |
| `ShellChromeProvider` | `ShellProvider` |
| `ShellChrome` | `ShellFrame` + `ShellContribution`/renderers |
| `WindowPane*` | `ViewArea` + `LayoutSpec` + `DockGroupSpec` |
| `PaneRole` fixed semantics | stable area id, product-defined roles |
| `ViewArea` lightweight record | logical region spec with capabilities/policy/style |
| `WindowManager` | retained and extended |
| `WindowSystem` | retained as layout lifecycle |
| `WindowState`/`AreaState` | retained and evolved |
| `ViewLocation` | deleted; use `DockLocation` |
| `EditorDocument` | retained as content/document contract |
| `EditorService` | retained as editor factory/registry |
| `ContentManager` | retained as generic content manager |
| `ViewProvider`/`ViewManager` | retained |
| `FileContextMenuContributor` | layer refs + `NodeContextMenuBuilder` |
| `ElementContextMenuContributor` | layer refs + `NodeContextMenuBuilder` |
| public `NbfxTheme` | `ThemeManager` |
| public `Docking`/`AppState`/`SessionRestorer` | internal `DockRuntime`/stores |
| duplicate `view` package | unified `views` package |

## 27. API governance

- New CJAP APIs are devel until the reference product and scenarios pass.
- Signature baselines are created early to detect drift.
- Stability is decided by product proof, not by compilation alone.
- Old nbfx APIs are deleted, not deprecated indefinitely.
- `arch.xml`, `apichanges.xml`, sigtests and `check-api` enforce the final surface.
- No T0 implementation type appears in public signatures.

## 28. Open decisions

1. Exact `ViewArea` type/template model: single spec vs separate type registry.
2. Whether `PaneKind` remains closed `EDITOR`/`VIEW` or becomes a typed id.
3. Whether `WindowStateStore` keeps its current name or becomes `LayoutStore`.
5. Whether custom `ShellRegionRenderer`s are layer-registered or service-registered.
6. Whether `NodeView` lives in `api.views` or a new `api.nodes.fx`.
7. Whether `ContentManager` or `WindowManager` owns cross-window content routing.
8. Final migration utility scope for old persisted sessions.

## 29. Definition of the target

The target is complete when:

- a product can define identity/layout/shell/theme/content without T0 imports;
- shell chrome is declarative and actions are reusable;
- MAIN/FLOATING/CUSTOM windows and HUD overlays work;
- content/views/editor/nodes share one lifecycle and action context;
- themes/brand/design system are layered and scoped;
- NBM modules/clusters/kits are the only composition;
- old APIs are gone;
- the reference product and four scenarios pass on the platform-only distribution;
- all guards, a11y and performance gates are green.
