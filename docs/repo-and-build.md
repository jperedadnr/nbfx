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
# nbfx repository and build

How the nbfx clusters are hosted and built: **apache/netbeans as a git submodule**, a small patch
set applied to it, an **own cluster configuration** generated from the submodule, and an **Ant**
harness for a cross-platform build. Companion to [`plan/PLAN.md`](plan/PLAN.md) (the canonical plan).

## 1. Layout

```
nbfx/
├── build.xml                     # the Ant harness (all targets)
├── nbfx.properties               # configurable properties (pin, overlay mode, clusters)
├── nbfx-local.properties         # optional local overrides (not committed)
├── .gitmodules                   # netbeans submodule
├── netbeans/                     # submodule → apache/netbeans @ pinned SHA
├── nbfx-platform/                # AppShell + platform modules and platform APIs
├── nbfx-ide/                     # IDE modules + IDE contributions to the AppShell
├── nbfx-java/                    # Java/JVM usage
├── cluster/
│   ├── nbfx-cluster.properties.fragment          # nb.cluster.nbfx-* + clusters.config.nbfx.list
│   └── nbfx-platform-cluster.properties.fragment # clusters.config.nbfx-platform.list
├── patches/                      # upstream patch set (see §4)
├── check-purity.xml              # guardrails (source/deps/bundled classes/packaging)
├── README.md
└── docs/
    ├── plan/PLAN.md              # the canonical plan (docs/plan/)
    └── repo-and-build.md         # this document
```

The nbfx sources are the single source of truth; the `netbeans/` checkout is consumed read-mostly.
History for the FX modules was migrated from `gluon-netbeans-fx` (`netbeansfx-sep26`); the provenance
is recorded in `nbfx.properties` (`nbfx.source.*`).

## 2. Why a submodule + overlay

Each nbfx module's `build.xml` imports `../../nbbuild/templates/projectized.xml` and its
`arch.xml`/`apichanges.xml` reference `../../nbbuild/...`, so the modules must sit exactly one
directory under a NetBeans source root whose sibling is `nbbuild`.

- Ant's `dirset`/`fileset` **drop patterns containing `..`**, so `nb.cluster.nbfx-platform.dir=../nbfx-platform`
  cannot work.
- A **symlinked** cluster dir *is* discovered, and the `../../nbbuild` import then resolves lexically
  to `netbeans/nbbuild`.

Therefore the harness makes the cluster dirs visible under `netbeans/` by an **overlay**:

- `nbfx.overlay=sync` (default): `<sync>` mirrors `nbfx-platform/`, `nbfx-ide/`, `nbfx-java/` and
  `nbfx-tests/` into `netbeans/`, excluding `build/` and `dist/` (and keeping those of earlier
  per-module builds, so they stay incremental). Cross-platform.
- `nbfx.overlay=symlink`: `netbeans/nbfx-*` are symlinks to the real dirs. Unix-only, fastest dev loop:
  the inner and outer trees are the same files, so edits on either side (an IDE on the outer dirs,
  ScenicView or a per-module build on the inner ones) need no sync and nothing can be lost by an
  overlay. Set it persistently in `nbfx-local.properties` (git-ignored):

      nbfx.overlay=symlink

The overlay paths are written to the submodule's `info/exclude`, so `git status` in the submodule stays
clean; `ant unoverlay` removes them (via `git clean`, which unlinks symlinks rather than following
them). Switching the mode is just `ant overlay` with the other value: a symlink is replaced by a copy
and vice versa.

## 3. Own cluster configuration

`cluster/nbfx-cluster.properties.fragment` holds only the nbfx additions. `ant cluster-config`:

1. restores the pristine submodule `nbbuild/cluster.properties` (so re-runs are idempotent),
2. registers the nbfx cluster dirs in `clusters.config.full.list` (the harness's `ModuleListParser`
   only scans the `FOREST` dirs plus the dirs of clusters listed there — without this the
   `all-<module>` targets for the nbfx clusters are never created),
3. drops `core.windows` from the platform cluster (the pure-JavaFX window-system removal, M9.2/M9.4),
4. appends the fragment (the `nb.cluster.nbfx-*` definitions and `clusters.config.nbfx.list`),
   or the platform fragment for the platform-only deliverable,
5. writes the result to `build/cluster.properties` **and installs it as the submodule's
   `nbbuild/cluster.properties`**, because several harness targets read that path directly
   (`-define-cluster-path` builds `cluster.path` from it; packaging targets too). An external
   `-Dclusters.list.file` alone is not sufficient.

The fragment defines five clusters (dependency direction `nbfx-libs → nbfx-platform → nbfx-ide →
nbfx-java`, plus the test-only `nbfx-qa`) and the lean `clusters.config.nbfx.list`. APIs live in the
cluster of their domain; there is no `nbfx-api` cluster.

```
nb.cluster.nbfx-libs.dir=nbfx-libs           no cluster dependency
nb.cluster.nbfx-platform.dir=nbfx-platform   depends platform, nbfx-libs, ide
nb.cluster.nbfx-ide.dir=nbfx-ide             depends nbfx-platform, ide, java
nb.cluster.nbfx-java.dir=nbfx-java           depends nbfx-ide, java, extide, apisupport
nb.cluster.nbfx-qa.dir=nbfx-tests            depends nbfx-libs; test-only, not in clusters.config.nbfx.list

clusters.config.nbfx.list = platform, nbfx-libs, nbfx-platform, nbfx-ide, nbfx-java,
                            java, ide, extide, apisupport

clusters.config.nbfx-qa.list = nbfx-libs, nbfx-qa
```

`nbfx-qa` is in `clusters.config.full.list` so test dependencies resolve, but not in
`clusters.config.nbfx.list`; `ant build` and the release never include it.

`nbfx-javafx` is created when its first module lands (M3).

The nbfx clusters are reachable as a normal cluster set via `-Dcluster.config=nbfx`; the nbfx
clusters themselves are not added to `clusters.config.java`/`release`. Registering the dirs in
`full.list` means the dev `full` config (`-Dcluster.config=full`) also includes the nbfx clusters.
Because the `core.windows` removal edits the shared `nb.cluster.platform`, any config built from this
repository also drops the Swing window system — this repository builds the pure-FX app, not the stock
Swing IDE. `ant clean` restores the submodule's `cluster.properties`.

## 4. Patch set

Applied to the submodule working tree by `ant patches` (canonical copies in `patches/`). Three
declarations are compile-critical (internal-package access); the rest are build/packaging/launcher
hooks.

| Patch | File | Change |
|---|---|---|
| `0001-friend-core-startup` | `platform/core.startup/nbproject/project.xml` | `<friend>org.netbeans.modules.nbfx.platform.launcher</friend>` (RunLevel SPI) |
| `0002-friend-maven` | `java/maven/nbproject/project.xml` | `<friend>` for `org.netbeans.modules.nbfx.java.maven` and `org.netbeans.modules.nbfx.java.maven.structure` |
| `0003-friend-maven-embedder` | `java/maven.embedder/nbproject/project.xml` | `<friend>` for `org.netbeans.modules.nbfx.java.maven` and `org.netbeans.modules.nbfx.java.maven.structure` |
| `0010-launcher-clusters` | `nb/ide.launcher/netbeans.clusters` | add `nbfx-libs`, `nbfx-platform`, `nbfx-ide`, `nbfx-java` |
| `0011-tryme-clusters` | `nbbuild/build.xml` | `tryme` passes `--clusters` from `clusters.config.nbfx.list` + JMS flags |
| `0012-ignored-binaries` | `nbbuild/antsrc/…/extlibs/ignored-binaries` | allow the bundled JavaFX jars **and native libs** |
| `0013-rat-exclusions` | `nbbuild/rat-exclusions.txt` | exclude the nbfx dirs from Rat |
| `0020-javadoc` (optional) | `nbbuild/build.properties`, `nbbuild/javadoctools/*` | `com.gluonhq.*` javadoc entries |
| `0030-test-output` | `nbbuild/templates/common.xml` | `test.show.output` (default `true`, as upstream): whether a unit test's output is shown as it is printed, besides after its suite |

Patch hygiene: the submodule is pinned; `ant patches` applies with `git apply --3way` and stamps the
revision. `ant patches-check` verifies every patch still applies, and `ant update-upstream` bumps the
revision and re-applies. `-Dforce.patches=true` forces re-application.

The patches are LF and must stay byte-exact (`.gitattributes`: `*.patch -text`); `git apply` matches
their context lines literally. After changing a patch that is already applied locally, reset the
submodule before the next build (`git -C netbeans reset --hard`): `-patches-apply` cannot move an
already-patched file from the old to the new version of a patch and leaves it unmerged.

## 5. Build commands

```sh
ant bootstrap      # submodule + patches + cluster config + overlay
ant build          # build the 'nbfx' cluster config
ant test           # run every module's unit tests (after `ant build`)
ant run            # launch the FX app on the lean cluster set
ant check-purity   # source/deps/bundled-class/packaging guardrails
ant update-upstream -Dnbfx.submodule.commit=<sha>
ant clean
```

Equivalent low-level form (what `ant build` runs in the submodule):

```sh
cd netbeans/nbbuild
ant -Dcluster.config=nbfx -Dclusters.list.file="$PWD/../../build/cluster.properties" build
```

`ant help` lists all targets; `ant print-config` prints the effective configuration.

### 3.1 Deliverables

`ant build`/`ant test` build and test the IDE deliverable (all four nbfx clusters).
`ant platform-build`/`ant platform-test` build and test the platform-only deliverable: they use
`clusters.config.nbfx-platform.list` from
`cluster/nbfx-platform-cluster.properties.fragment` (upstream `platform`, `nbfx-libs`,
`nbfx-platform` and the upstream `ide` cluster required by `platform.editor`), keep their generated
configuration in `build/cluster-platform.properties`, and run `PlatformDeliveryGuard`, which rejects
an `nbfx-ide`/`nbfx-java` cluster or module in that delivery.

`ant appshell-conformance` builds the platform-only deliverable and runs the AppShell conformance
fixture in `platform.shell`. The fixture asserts that no nbfx IDE class is loadable and exercises the
landed platform services; it grows with the W3 services.

Any property can be overridden with `-Dname=value` (e.g. `-Dnbfx.overlay=symlink`).

`ant test` runs the `test-unit` target of every module under `nbfx-*/*`; modules without
`test/unit/src` are a no-op. It expects an existing distribution (`ant build` once) and uses the same
headless test properties as the module tests. All modules run even after a failure; `TestResults` then
checks every module's JUnit XML and fails once at the end, so CI can upload the complete result set.
Narrow the run for the local loop with `-Dtest.modules=nbfx-platform/*` or
`-Dtest.modules=nbfx-ide/*`. What a test prints is in the log once, after its suite; to see it as it is
printed - to follow a test that hangs - add `-Dtest.show.output=true`, and it is there twice. Windows
shown by a test that uses `JavaFxTestSupport` have the theme, as those of the application; a scene
laid out without a window takes it with `JavaFxTestSupport.themed(scene)`. The IDE's headless scenario is part of this suite (it lives in `ide.workbench`; the launcher is now in
the platform). `ant platform-test` runs the platform modules only; `ant appshell-conformance` runs the
platform-only fixture separately.

`build` and `run` depend on `bootstrap`, so they re-run the overlay first: edits in the outer
`nbfx-*` cluster directories are synced into `netbeans/` automatically on
every build. `run` does not depend on `build`: it launches whatever is in the dist.

### Windows

A fresh clone needs nothing configured: `-submodule-init` clones the submodule with
`core.longpaths=true` (NetBeans has test fixtures beyond the 260-character path limit),
`core.autocrlf=false` and `core.eol=lf` (upstream pins `eol=lf` for Java and properties files but not
for XML, and the patch set matches LF context), and persists the three in the submodule's config; the
outer `.gitattributes` keeps `patches/*.patch` unconverted. The committed overlay default (`sync`) copies
the clusters into the submodule.

A clone made before these settings existed is fixed once, from the repository root:

```bat
git config core.autocrlf false
del patches\*.patch
git checkout -- patches
git -C netbeans config core.longpaths true
git -C netbeans config core.autocrlf false
git -C netbeans config core.eol lf
git -C netbeans rm --cached -r -q .
git -C netbeans reset --hard -q
ant bootstrap
```

A submodule clone that stopped with `Filename too long` is incomplete and has to go first:
`git submodule deinit -f netbeans`, then delete `netbeans\` and `.git\modules\netbeans`.

Keep the clone in a short folder, such as `C:\nbfx`, to run the tests. A test JVM is started with its
class path on the command line, every entry of it under the folder of the clone, and Windows takes no
command line beyond 32,767 characters. The modules with the longest class paths, `nbfx.java.maven` and
`nbfx.java.maven.structure`, are the first not to start: `nbfx.java.maven` has some 250 entries, and
from a folder of 51 characters its command line is about 38,500. The first suite of such a module then fails with
`Forked Java VM exited abnormally` after no time, and the build log says `Process fork failed`; the
other suites of the module are not run. Nothing else is wrong with those tests.

### Fast loop: one module

`ant build` walks every module of the eight clusters and takes minutes even for a one-line change.
After one full build, rebuild only the module you changed:

```sh
ant module -Dmodule=nbfx-platform/nbfx.platform.progress   # seconds; jar goes to the dist
ant run
```

`-Dmodule.target=` picks another target of the module's own `build.xml` (`clean`, `test`, ...; default
`netbeans`). In sync mode the target mirrors just that module first; in symlink mode nothing is copied.

The target runs the module's `build.xml` through its path under `netbeans/` so that the
`../../nbbuild` import resolves there. Invoking Ant by hand works the same way, but only with that
logical path, e.g. `ant -f netbeans/nbfx-platform/<module>/build.xml netbeans` from the repository
root. A shell `cd` into the symlinked module hands the JVM the physical path (the outer dir), where
`../../nbbuild` does not exist.

## 6. Upstream changes

Because the direct upstream dependency is a moving target, the model is:

- **Pin** the submodule to a tested revision (`nbfx.submodule.commit`).
- **Re-verify** the patch set after a bump (`ant patches-check`); the friend declarations are stable
  insertions, while `0011-tryme-clusters` is the most context-sensitive.
- **Regenerate** the own cluster config at every build (it is never committed), so upstream changes to
  `nbbuild/cluster.properties` are picked up automatically.

`update-upstream` performs: fetch → `reset --hard` (discard the applied patches + generated
`cluster.properties`) → checkout the new revision → drop the patch stamps → tear down the overlay →
`patches-check` → `bootstrap`. Afterwards update `nbfx.submodule.commit` in `nbfx.properties` and the
submodule gitlink, and commit. `submodule` only runs `git submodule update --init` when the submodule
is not yet initialised, so re-running it never clobbers the applied patches.

The nbfx sources themselves now live only in this repository (migrated with history from
`gluon-netbeans-fx`; provenance is recorded in `nbfx.properties`). There is no separate upstream to
sync from — only the `netbeans` submodule pin is updated over time.

## 7. Verification

- `ant bootstrap build` on a clean checkout produces `netbeans/nbbuild/netbeans/nbfx-{platform,ide,java}`.
- `ant test` runs every module's unit tests and the headless scenario remains green.
- `ant run` starts the FX app on the lean set; no `core.windows` jar ships in the nbfx clusters.
- `ant check-purity` reports `0/0/0/0` (sources, deps, bundled classes, packaging).
- Session/Recent Projects survive (preferences paths are unaffected by the layout).

## 8. Releases

Releases follow the Apache procedure as far as a non-ASF project can; the full procedure, and where it
differs from Apache, is in [`RELEASING.md`](../RELEASING.md). The targets live in `release/release.xml`,
imported by `build.xml`:

```sh
ant rat                                              # licence headers (Apache Rat, pinned in nbfx.properties)
ant headers                                          # add the header to new files that lack one (-Ddry.run=true lists them)
ant release -Dnbfx.rc=rc1 -Dnbfx.gpg.key=<fpr>       # release-src + release-bin + release-sign + release-verify
```

Pushing a release tag runs the *Release draft* workflow (checks, draft GitHub release, checklist issue);
*Release verify* checks the files the release manager uploads. Neither builds nor signs a release artefact.

A source release has no `.git`, so `ant bootstrap` fetches the pinned `nbfx.submodule.commit` of
apache/netbeans directly (shallow) instead of initialising the submodule.

## 9. Known constraints

- **Bundled JavaFX runtime.** `nbfx-libs/libs.nbfx.javafx` bundles JavaFX, but
  nothing of it is in git. `ant javafx-fetch` (part of `bootstrap`) downloads the OpenJFX SDK pinned in
  `javafx-sdk.properties` (version + SHA-256 per platform) into `~/.hgexternalcache` and unpacks it into
  the module's git-ignored `release/`: `modules/ext/*.jar`, the natives flat in `modules/lib/`, the
  licence texts in `legal/javafx/`. The platform is the build machine's (macOS aarch64/x64, Windows x64,
  Linux x64), or `-Dnbfx.javafx.platform=<id>`. The `0012` patch keeps these files out of the
  external-binaries licence check. The release zip carries all four platforms: [release-binaries.md](release-binaries.md).
- **`libs.javafx` cluster placement.** Several modules reference
  `../../nbfx-libs/libs.nbfx.javafx/release/modules/lib` via
  `test-unit-sys-prop.java.library.path`, so `libs.javafx` lives in the `nbfx-libs` cluster.
- **Compatibility.** The nbfx sources were forward-ported from the `gluon-netbeans-fx` base; a bump to a
  newer NetBeans revision may require source fixes in addition to patch rebasing.
