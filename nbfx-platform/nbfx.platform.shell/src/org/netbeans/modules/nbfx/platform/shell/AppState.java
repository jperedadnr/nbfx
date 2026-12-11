/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.netbeans.modules.nbfx.platform.shell;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.netbeans.api.nbfx.editor.SavedDocument;
import org.netbeans.api.nbfx.shell.PaneRole;
import org.netbeans.modules.nbfx.platform.workspace.DockTree;
import org.netbeans.api.nbfx.views.PaneKind;
import org.netbeans.modules.nbfx.platform.workspace.DockTrees;

import org.netbeans.api.nbfx.editor.EditorSettings;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;
import javafx.geometry.Orientation;
import javafx.geometry.Rectangle2D;
import javafx.geometry.Side;
import javafx.stage.Screen;
import org.openide.util.NbPreferences;

/**
 * Single entry point for persisting and restoring application UI state via
 * {@link NbPreferences} (stored in the platform userdir). All preference access
 * routes through this helper; restore is best-effort and never blocks the app.
 *
 * <p>The split-divider position and other lightweight values are kept in a
 * {@code volatile} snapshot updated by FX-thread listeners, so {@link #save()}
 * can run from any thread (e.g. a JVM shutdown hook) without touching live
 * scene-graph nodes. {@code save()} is idempotent. The main-window geometry is
 * owned by the window system, not by this class.</p>
 */
public final class AppState {

    private static final Logger LOG = Logger.getLogger(AppState.class.getName());

    private static final String WINDOW_X = "window.x";
    private static final String WINDOW_Y = "window.y";
    private static final String WINDOW_WIDTH = "window.width";
    private static final String WINDOW_HEIGHT = "window.height";
    private static final String WINDOW_MAXIMIZED = "window.maximized";
    private static final String TOOLBARS = "toolbars.arrangement";
    private static final String TOOLBARS_HIDDEN = "toolbars.hidden";
    private static final String VIEW_SHOW_LINE_NUMBERS = "view.showLineNumbers";
    private static final String VIEW_SHOW_BREADCRUMBS = "view.showBreadcrumbs";
    /** The default views the user has been shown once; see {@link #getIntroducedViews()}. */
    private static final String VIEWS_INTRODUCED = "views.introduced";
    private static final String LAYOUT_NODE = "layout";

    /**
     * Key under which the whole session's layout is stored inside {@link #LAYOUT_NODE}. The layout
     * spans every open project, since one window holds the tabs of all of them. Legacy per-project
     * keys are hexadecimal hashes, so they can never collide with this name.
     */
    private static final String LAYOUT_SESSION_KEY = "session";

    /** Legacy key of the project-independent layout, read once by the IDE migration. */
    private static final String LAYOUT_LEGACY_GLOBAL_KEY = "global";

    /** Field separator between a pane's attributes and its tabs within a serialized layout line. */
    private static final String FIELD_SEP = "\t";
    /** Field separator between the attributes of a single tab within a serialized pane field. */
    private static final String TAB_SEP = "\r";
    /** Separates a pane's role from how it is minimized, within the first field of its line. */
    private static final String MINIMIZED_SEP = "@";
    /** Separates a pane's role from its kind (an editor pane) within the first field of its line. */
    private static final String KIND_SEP = "#";
    /** Stands for an anchor <em>into</em> a leaf (no side) in a minimized pane's serialized form. */
    private static final String ANCHOR_INTO = "INTO";

    /** Default main-window size used when nothing is persisted. */
    public static final double DEFAULT_WIDTH = 1200;
    public static final double DEFAULT_HEIGHT = 800;

    /** Default detached-window size used when a persisted one is off-screen or invalid. */
    private static final double DEFAULT_DETACHED_WIDTH = 900;
    private static final double DEFAULT_DETACHED_HEIGHT = 650;

    /**
     * The most characters the id and the state of a document that is no file's may take in a
     * layout, which is kept as one preference with the tabs of every pane in it.
     */
    static final int MOST_DOCUMENT_STATE = 1024;

    private final Preferences prefs;

    // Snapshot of the current UI state, kept up to date on the FX thread.
    private volatile String toolbarArrangement = null;
    private volatile String toolbarHidden = null;
    private volatile boolean showLineNumbers = true;
    private volatile boolean showBreadcrumbs = true;
    private final AtomicBoolean saved = new AtomicBoolean();

    /**
     * Stable preferences path, independent of the module that owns this class, so the session
     * survives the code moving between modules (it started in {@code nbfx.launcher} and now lives
     * in {@code nbfx.ui}).
     */
    private static final String PREFS_PATH = "org/netbeans/modules/nbfx/session";
    private static final String TREE_EXPANDED_NODE = "tree.expanded";
    private static final String TREE_SELECTED_NODE = "tree.selected";

    public AppState() {
        this(stablePreferences());
    }

    private static Preferences stablePreferences() {
        return NbPreferences.root().node(PREFS_PATH);
    }

    public AppState(Preferences prefs) {
        this.prefs = prefs;
    }

    // --- Lifecycle wiring ---------------------------------------------------

    /**
     * Restores the persisted tool-bar arrangement onto the container and starts
     * tracking further user reorderings into the snapshot.
     */
    public void initToolbars(ToolBarContainer toolBars) {
        String stored = get(TOOLBARS, null);
        if (stored != null) {
            toolBars.applyArrangement(stored);
        }
        String hidden = get(TOOLBARS_HIDDEN, null);
        if (hidden != null) {
            toolBars.applyHiddenToolBarIds(hidden);
        }
        toolbarArrangement = toolBars.getArrangement();
        toolbarHidden = toolBars.getHiddenToolBarIds();
        toolBars.setOnArrangementChanged(() -> toolbarArrangement = toolBars.getArrangement());
        toolBars.setOnVisibilityChanged(() -> toolbarHidden = toolBars.getHiddenToolBarIds());
    }

    /**
     * Restores the persisted View settings into the shared {@link EditorSettings} (before editors
     * are opened, so they pick up the stored value) and starts tracking further changes into the
     * snapshot. A {@code null} settings instance (none registered) is ignored.
     */
    public void initViewSettings(EditorSettings settings) {
        if (settings == null) {
            return;
        }
        settings.showLineNumbers().set(getBoolean(VIEW_SHOW_LINE_NUMBERS, true));
        showLineNumbers = settings.showLineNumbers().get();
        settings.showLineNumbers().subscribe(nv -> showLineNumbers = nv);
        settings.showBreadcrumbs().set(getBoolean(VIEW_SHOW_BREADCRUMBS, true));
        showBreadcrumbs = settings.showBreadcrumbs().get();
        settings.showBreadcrumbs().subscribe(nv -> showBreadcrumbs = nv);
    }

    /**
     * Registers a JVM shutdown hook that persists the snapshot as a safety net
     * for exit paths that bypass the regular lifecycle.
     */
    public void installShutdownHook() {
        Runtime.getRuntime().addShutdownHook(new Thread(this::save, "nbfx-state-save"));
    }

    /** Persists the current snapshot. Idempotent and safe to call off the FX thread. */
    public void save() {
        if (!saved.compareAndSet(false, true)) {
            return;
        }
        try {
            if (toolbarArrangement != null) {
                prefs.put(TOOLBARS, toolbarArrangement);
            }
            if (toolbarHidden != null) {
                prefs.put(TOOLBARS_HIDDEN, toolbarHidden);
            }
            prefs.putBoolean(VIEW_SHOW_LINE_NUMBERS, showLineNumbers);
            prefs.putBoolean(VIEW_SHOW_BREADCRUMBS, showBreadcrumbs);
            flush();
        } catch (RuntimeException ex) {
            LOG.log(Level.WARNING, "Failed to persist application state", ex);
        }
    }

    // --- Main window bounds (legacy) ----------------------------------------

    /**
     * The main-window geometry as the session store used to keep it. Ownership has moved to the
     * window system ({@code WindowState} persisted by {@code ViewStateStore}); this is read once,
     * by the shell's {@code WindowSink}, to migrate users whose geometry still lives here.
     *
     * @return the stored bounds, with the default size when none was ever written
     */
    public WindowBounds persistedWindowBounds() {
        double width = getDouble(WINDOW_WIDTH, DEFAULT_WIDTH);
        double height = getDouble(WINDOW_HEIGHT, DEFAULT_HEIGHT);
        if (width <= 0 || height <= 0) {
            width = DEFAULT_WIDTH;
            height = DEFAULT_HEIGHT;
        }
        return new WindowBounds(getDouble(WINDOW_X, Double.NaN), getDouble(WINDOW_Y, Double.NaN),
                width, height, prefs.getBoolean(WINDOW_MAXIMIZED, false));
    }

    /** A main-window geometry snapshot: position ({@code NaN} when unknown), size and maximized flag. */
    public record WindowBounds(double x, double y, double width, double height, boolean maximized) {}

    /**
     * The ids of the views registered to open at start-up that have already been introduced: docked
     * once at their default location. A default view added by a newer version is missing from a
     * persisted layout exactly like one the user closed, so this records which is which: a view not
     * listed here has never been offered and is docked once, then listed.
     */
    public Set<String> getIntroducedViews() {
        String raw = get(VIEWS_INTRODUCED, "");
        Set<String> ids = new LinkedHashSet<>();
        for (String id : raw.split("\n")) {
            if (!id.isBlank()) {
                ids.add(id);
            }
        }
        return ids;
    }

    /** Records {@code ids} as introduced (see {@link #getIntroducedViews()}); persisted immediately. */
    public void setIntroducedViews(Set<String> ids) {
        if (ids == null || ids.isEmpty()) {
            prefs.remove(VIEWS_INTRODUCED);
        } else {
            prefs.put(VIEWS_INTRODUCED, String.join("\n", ids));
        }
        flush();
    }

    // --- helpers ------------------------------------------------------------

    private double getDouble(String key, double def) {
        try {
            return prefs.getDouble(key, def);
        } catch (RuntimeException ex) {
            return def;
        }
    }

    private String get(String key, String def) {
        try {
            return prefs.get(key, def);
        } catch (RuntimeException ex) {
            return def;
        }
    }

    private boolean getBoolean(String key, boolean def) {
        try {
            return prefs.getBoolean(key, def);
        } catch (RuntimeException ex) {
            return def;
        }
    }

    /**
     * Whether a window at {@code (x, y)} of size {@code w x h} intersects some screen's visual
     * bounds. Used to drop a stored position that is no longer on any attached screen.
     */
    public static boolean isVisibleOnAnyScreen(double x, double y, double w, double h) {
        Rectangle2D window = new Rectangle2D(x, y, Math.max(1, w), Math.max(1, h));
        for (Screen screen : Screen.getScreens()) {
            if (screen.getVisualBounds().intersects(window)) {
                return true;
            }
        }
        return false;
    }

    private void flush() {
        try {
            prefs.flush();
        } catch (Exception ex) {
            LOG.log(Level.WARNING, "Could not flush preferences", ex);
        }
    }

    private static String expansionKey(String projectPath) {
        return Integer.toHexString(projectPath.hashCode());
    }

    /** Removes the persisted navigator tree state of {@code projectPath}. */
    public void clearProjectState(String projectPath) {
        if (projectPath == null) {
            return;
        }
        String key = expansionKey(projectPath);
        prefs.node(TREE_EXPANDED_NODE).remove(key);
        prefs.node(TREE_SELECTED_NODE).remove(key);
        flush();
    }

    /** The persisted expanded-node identifiers of {@code projectPath}. */
    public List<String> getExpandedNodes(String projectPath) {
        String[] lines = projectLines(TREE_EXPANDED_NODE, projectPath, 1);
        List<String> list = new ArrayList<>();
        for (int i = 1; i < lines.length; i++) {
            if (!lines[i].isBlank()) {
                list.add(lines[i]);
            }
        }
        return list;
    }

    /** Persists the expanded-node identifiers of {@code projectPath}. */
    public void setExpandedNodes(String projectPath, List<String> nodes) {
        if (projectPath == null) {
            return;
        }
        Preferences node = prefs.node(TREE_EXPANDED_NODE);
        String key = expansionKey(projectPath);
        if (nodes == null || nodes.isEmpty()) {
            node.remove(key);
        } else {
            node.put(key, projectPath + "\n" + String.join("\n", nodes));
        }
        flush();
    }

    /** The persisted selected-node identifier of {@code projectPath}, or {@code null}. */
    public String getSelectedNode(String projectPath) {
        String[] lines = projectLines(TREE_SELECTED_NODE, projectPath, 2);
        return lines.length < 2 || lines[1].isBlank() ? null : lines[1];
    }

    /** Persists the selected-node identifier of {@code projectPath}. */
    public void setSelectedNode(String projectPath, String nodeId) {
        if (projectPath == null) {
            return;
        }
        Preferences node = prefs.node(TREE_SELECTED_NODE);
        String key = expansionKey(projectPath);
        if (nodeId == null || nodeId.isBlank()) {
            node.remove(key);
        } else {
            node.put(key, projectPath + "\n" + nodeId);
        }
        flush();
    }

    private String[] projectLines(String childNode, String projectPath, int minLines) {
        if (projectPath == null) {
            return new String[0];
        }
        String raw = prefs.node(childNode).get(expansionKey(projectPath), "");
        if (raw.isBlank()) {
            return new String[0];
        }
        String[] lines = raw.split("\n", -1);
        if (lines.length < minLines || !projectPath.equals(lines[0])) {
            return new String[0];
        }
        return lines;
    }

    // --- Window layout (panes + their tabs) ---------------------------------

    /** The kind of content a persisted tab holds. */
    public enum TabKind { EDITOR, VIEW, DOCUMENT }

    /**
     * A persisted tab. For {@link TabKind#EDITOR} the {@code id} is an absolute file path and the
     * scroll/caret fields are meaningful; for {@link TabKind#VIEW} the {@code id} is the view
     * provider identifier and the remaining fields are unused; for {@link TabKind#DOCUMENT} - a
     * document that is the editor of no file - the {@code id} is its saved state as
     * {@link TabEntry#document} writes it, and the remaining fields are unused.
     */
    public record TabEntry(TabKind kind, String id, int topParagraph, int caretParagraph, int caretColumn,
                           SplitEntry split, String element) {

        /**
         * What marks, in a saved tab, the id of the element it showed: the last of its fields,
         * and none where the tab had no elements to pick from.
         */
        static final String ELEMENT_MARK = "@";

        /** An entry without a split. */
        public TabEntry(TabKind kind, String id, int topParagraph, int caretParagraph, int caretColumn) {
            this(kind, id, topParagraph, caretParagraph, caretColumn, null);
        }

        /** An entry of a tab that has no elements to pick from. */
        public TabEntry(TabKind kind, String id, int topParagraph, int caretParagraph, int caretColumn,
                SplitEntry split) {
            this(kind, id, topParagraph, caretParagraph, caretColumn, split, null);
        }

        /** This entry, of a tab that showed the element of {@code id}; {@code null} for a tab with none. */
        TabEntry showing(String id) {
            // Kept only as it can be written and read back: an id as they are registered.
            String kept = id != null && id.matches("[\\w.$-]+") ? id : null;
            return new TabEntry(kind, this.id, topParagraph, caretParagraph, caretColumn, split, kept);
        }

        static TabEntry view(String providerId) {
            return new TabEntry(TabKind.VIEW, providerId, 0, 0, 0);
        }

        /**
         * The entry of a document saved as {@code saved}: the id of its restorer, a colon, and its
         * state in Base64, as the state may hold the characters that separate the fields.
         */
        static TabEntry document(SavedDocument saved) {
            return new TabEntry(TabKind.DOCUMENT, saved.restorerId() + ":" + Base64.getUrlEncoder()
                    .withoutPadding().encodeToString(saved.state().getBytes(StandardCharsets.UTF_8)), 0, 0, 0);
        }

        /** What a {@link TabKind#DOCUMENT} entry was saved from, or {@code null} when it cannot be read. */
        SavedDocument saved() {
            int colon = id.indexOf(':');
            if (kind != TabKind.DOCUMENT || colon <= 0) {
                return null;
            }
            try {
                return new SavedDocument(id.substring(0, colon),
                        new String(Base64.getUrlDecoder().decode(id.substring(colon + 1)), StandardCharsets.UTF_8));
            } catch (IllegalArgumentException ex) {
                return null;
            }
        }
    }

    /**
     * The split of a persisted editor tab (see {@link org.netbeans.modules.nbfx.platform.shell.EditorSplit}):
     * its orientation and the scroll/caret of the editor in its second half.
     */
    public record SplitEntry(Orientation orientation, int topParagraph, int caretParagraph, int caretColumn) {
    }

    /**
     * A persisted pane: its {@link org.netbeans.api.nbfx.shell.PaneRole role},
     * its bounds (only meaningful, and only valid, for a detached pane), its tabs in order, the
     * index of the selected one ({@code -1} when the pane is empty) and, for a pane minimized to a
     * sliding side of the main window, how it is {@linkplain Minimized minimized} ({@code null} for
     * a pane that is showing or detached).
     * <p>
     * Tabs of both kinds may appear in any pane, since the user can drag them freely between panes.
     */
    public record PaneLayout(PaneRole role, double x, double y, double width, double height,
                      List<TabEntry> tabs, int activeIndex, Minimized minimized, PaneKind kind) {

        public PaneLayout {
            kind = kind != null ? kind : defaultKind(role);
        }

        /** A pane that is showing, or detached: not minimized; of the kind its role implies. */
        public PaneLayout(PaneRole role, double x, double y, double width, double height,
                          List<TabEntry> tabs, int activeIndex) {
            this(role, x, y, width, height, tabs, activeIndex, null, null);
        }

        /** A pane of the kind its role implies. */
        public PaneLayout(PaneRole role, double x, double y, double width, double height,
                          List<TabEntry> tabs, int activeIndex, Minimized minimized) {
            this(role, x, y, width, height, tabs, activeIndex, minimized, null);
        }

        /** The kind a pane of {@code role} is unless the layout says otherwise: the editor pane an editor pane. */
        static PaneKind defaultKind(PaneRole role) {
            return role.defaultKind();
        }

        /** This pane of {@code kind} (an editor group split off the editor pane, say). */
        public PaneLayout withKind(PaneKind kind) {
            return new PaneLayout(role, x, y, width, height, tabs, activeIndex, minimized, kind);
        }

        /**
         * How a pane is minimized to a sliding side (see
         * {@link org.netbeans.modules.nbfx.platform.shell.SlidingArea}): the {@code side} it slides from,
         * its slide-in {@code size} (a width for the left and right sides, a height for the bottom),
         * and where it goes back when restored - next to the dock area's leaf at {@code anchorIndex}
         * (its depth-first index in the layout's {@link Layout#dock() tree}; the neighbour it went
         * back next to being the smallest split from that leaf to the one at {@code anchorFar}, the
         * same leaf for a single pane) or next to the minimized pane at {@code anchorPane} (its index
         * in the layout's {@link Layout#panes() panes}), one of the two being {@link #NO_ANCHOR} - on
         * {@code anchorSide}, or into it when the side is {@code null}, with {@code anchorShare} of
         * its space.
         */
        public record Minimized(Side side, double size, int anchorIndex, Side anchorSide, double anchorShare,
                                int anchorPane, int anchorFar) {

            /** The anchor index of a pane that has nowhere in particular to go back to. */
            public static final int NO_ANCHOR = -1;

            public Minimized {
                Objects.requireNonNull(side, "side");
            }

            /** A state anchored at a leaf of the tree, or nowhere. */
            public Minimized(Side side, double size, int anchorIndex, Side anchorSide, double anchorShare) {
                this(side, size, anchorIndex, anchorSide, anchorShare, NO_ANCHOR, NO_ANCHOR);
            }

            /** A state anchored at a leaf of the tree or next to a minimized pane. */
            public Minimized(Side side, double size, int anchorIndex, Side anchorSide, double anchorShare,
                             int anchorPane) {
                this(side, size, anchorIndex, anchorSide, anchorShare, anchorPane, NO_ANCHOR);
            }

            /** Whether the pane goes back at a leaf of the tree, or next to another minimized pane. */
            public boolean hasAnchor() {
                return anchorIndex >= 0 || anchorPane >= 0;
            }

            /** This state anchored at the leaves {@code index}..{@code far} and the minimized pane {@code pane} ({@link #NO_ANCHOR}: not). */
            Minimized withAnchor(int index, int far, int pane) {
                boolean anchored = index >= 0 || pane >= 0;
                return new Minimized(side, size, index, anchored ? anchorSide : null, anchorShare, pane,
                        index >= 0 ? far : NO_ANCHOR);
            }
        }

        static PaneLayout docked(PaneRole role, List<TabEntry> tabs, int activeIndex) {
            return new PaneLayout(role, Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                    tabs, activeIndex);
        }

        /** Whether the pane is minimized to a sliding side. */
        public boolean isMinimized() {
            return minimized != null;
        }

        /** This pane minimized as {@code state} says ({@code null} for showing). */
        public PaneLayout withMinimized(Minimized state) {
            return new PaneLayout(role, x, y, width, height, tabs, activeIndex, state, kind);
        }

        /** This pane with its editor tabs removed, and {@code activeIndex} adjusted accordingly. */
        PaneLayout withoutEditors() {
            List<TabEntry> kept = new ArrayList<>();
            int active = -1;
            for (int i = 0; i < tabs.size(); i++) {
                if (tabs.get(i).kind() == TabKind.VIEW) {
                    if (i == activeIndex) {
                        active = kept.size();
                    }
                    kept.add(tabs.get(i));
                }
            }
            return new PaneLayout(role, x, y, width, height, kept,
                    active >= 0 ? active : (kept.isEmpty() ? -1 : 0), minimized, kind);
        }
    }

    /**
     * The full window layout: every pane - the dock area's in the depth-first order of its
     * {@link DockTree}, then any permanent pane hidden for being empty or minimized, then the
     * minimized docked panes and the detached panes - the index into {@code panes} of the pane that
     * held focus ({@code -1} when unknown), the shape of the dock area ({@code null} when
     * unknown, in which case the docked panes are stacked), and the index of the pane that was
     * maximized ({@code -1} for none). The tree's leaves are matched to the docked panes by
     * {@link #leafPanes(DockTree)}; a minimized pane is not in the tree. The layout is the one the
     * window shows with nothing maximized: the maximized pane is maximized again once it is applied.
     */
    public record Layout(List<PaneLayout> panes, int focusedIndex, DockTree dock, int maximizedIndex) {

        static final Layout EMPTY = new Layout(List.of(), -1);

        public Layout {
            panes = List.copyOf(panes);
        }

        public Layout(List<PaneLayout> panes, int focusedIndex) {
            this(panes, focusedIndex, null);
        }

        public Layout(List<PaneLayout> panes, int focusedIndex, DockTree dock) {
            this(panes, focusedIndex, dock, -1);
        }

        /** The pane that was maximized, or {@code null} when none was. */
        PaneLayout maximizedPane() {
            return maximizedIndex >= 0 && maximizedIndex < panes.size() ? panes.get(maximizedIndex) : null;
        }

        Layout(List<PaneLayout> panes) {
            this(panes, -1);
        }

        /** The panes of the dock area (neither detached nor minimized), in the order they were persisted. */
        public List<PaneLayout> dockedPanes() {
            return panes.stream()
                    .filter(pane -> pane.role() != PaneRole.DETACHED && !pane.isMinimized())
                    .toList();
        }

        /**
         * The pane each leaf of {@code tree} stands for, in the tree's depth-first order: a permanent
         * leaf's pane is the one playing its role, the docked leaves take the {@code DOCKED} panes in
         * order. Returns {@code null} when the tree does not fit these panes: a permanent leaf with no
         * pane, or a different number of docked leaves and panes.
         */
        public List<PaneLayout> leafPanes(DockTree tree) {
            List<PaneLayout> docked = dockedPanes();
            List<PaneLayout> spare = new ArrayList<>(
                    docked.stream().filter(pane -> pane.role() == PaneRole.DOCKED).toList());
            List<PaneLayout> result = new ArrayList<>();
            for (DockTree.Leaf leaf : tree.leaves()) {
                PaneLayout pane;
                if (leaf.isPrimary()) {
                    pane = docked.stream().filter(p -> p.role().name().equals(leaf.primary())).findFirst().orElse(null);
                } else {
                    pane = spare.isEmpty() ? null : spare.removeFirst();
                }
                if (pane == null) {
                    return null;
                }
                result.add(pane);
            }
            return spare.isEmpty() ? result : null;
        }

        public boolean isEmpty() {
            return panes.isEmpty();
        }

        /** The pane whose window had focus, or {@code null} when that is unknown. */
        PaneLayout focusedPane() {
            return focusedIndex >= 0 && focusedIndex < panes.size() ? panes.get(focusedIndex) : null;
        }

        /**
         * This layout reduced to what can be applied before any project has loaded: editor tabs
         * (whose files belong to the projects being reopened) are dropped, and detached, bottom or
         * minimized panes left without any tab are dropped with them.
         */
        Layout withoutEditors() {
            List<PaneLayout> kept = new ArrayList<>();
            Set<PaneLayout> dropped = Collections.newSetFromMap(new IdentityHashMap<>());
            int focused = -1;
            int maximized = -1;
            for (int i = 0; i < panes.size(); i++) {
                PaneLayout stripped = panes.get(i).withoutEditors();
                if (stripped.tabs().isEmpty() && !stripped.role().isPermanent()) {
                    dropped.add(panes.get(i));
                    continue;
                }
                // Dropping panes shifts the positions the focus and maximized indexes refer to.
                if (i == focusedIndex) {
                    focused = kept.size();
                }
                if (i == maximizedIndex) {
                    maximized = kept.size();
                }
                kept.add(stripped);
            }
            // A dropped docked pane leaves the area's tree as well, and the leaves after it move up,
            // as do the panes of the list: the anchors of the minimized panes follow, or are forgotten
            // with a dropped leaf or pane.
            DockTree pruned = null;
            List<PaneLayout> leafPanes = dock == null ? null : leafPanes(dock);
            if (leafPanes != null) {
                pruned = dock.retainLeaves(i -> !dropped.contains(leafPanes.get(i)));
            }
            for (int i = 0; i < kept.size(); i++) {
                PaneLayout pane = kept.get(i);
                if (!pane.isMinimized() || !pane.minimized().hasAnchor()) {
                    continue;
                }
                int leaf = pane.minimized().anchorIndex();
                int remappedLeaf = remapLeaf(leaf, leafPanes, dropped);
                int remappedFar = remapLeaf(pane.minimized().anchorFar(), leafPanes, dropped);
                int anchorPane = pane.minimized().anchorPane();
                int remappedPane = PaneLayout.Minimized.NO_ANCHOR;
                if (anchorPane >= 0 && anchorPane < panes.size() && !dropped.contains(panes.get(anchorPane))) {
                    remappedPane = 0;
                    for (int j = 0; j < anchorPane; j++) {
                        if (!dropped.contains(panes.get(j))) {
                            remappedPane++;
                        }
                    }
                }
                kept.set(i, pane.withMinimized(pane.minimized().withAnchor(remappedLeaf, remappedFar, remappedPane)));
            }
            return new Layout(kept, focused, pruned, maximized);
        }

        /** {@code leaf}'s index among the leaves that are not {@code dropped}, or {@link PaneLayout.Minimized#NO_ANCHOR}. */
        private static int remapLeaf(int leaf, List<PaneLayout> leafPanes, Set<PaneLayout> dropped) {
            if (leaf < 0 || leafPanes == null || leaf >= leafPanes.size() || dropped.contains(leafPanes.get(leaf))) {
                return PaneLayout.Minimized.NO_ANCHOR;
            }
            int remapped = 0;
            for (int j = 0; j < leaf; j++) {
                if (!dropped.contains(leafPanes.get(j))) {
                    remapped++;
                }
            }
            return remapped;
        }
    }

    /**
     * The layout of the whole session - every pane, its tabs and the windows they live in, across
     * all the projects that were open - or {@link Layout#EMPTY} when none is stored.
     */
    Layout getSessionLayout() {
        return readLayout(LAYOUT_SESSION_KEY, "");
    }

    /** Persists the layout of the whole session. */
    void setSessionLayout(Layout layout) {
        writeLayout(LAYOUT_SESSION_KEY, "", layout);
    }

    /** Whether a session layout has already been written. */
    public boolean hasSessionLayout() {
        return !prefs.node(LAYOUT_NODE).get(LAYOUT_SESSION_KEY, "").isBlank();
    }

    /** Whether any legacy per-project layout is still stored. */
    public boolean hasLegacyLayouts() {
        try {
            return prefs.node(LAYOUT_NODE).keys().length > 0;
        } catch (BackingStoreException ex) {
            return false;
        }
    }

    /** Reads the legacy layout of {@code projectPath}, falling back to the global legacy layout. */
    public Layout readLegacyLayout(String projectPath) {
        Layout layout = projectPath == null ? Layout.EMPTY
                : readLayout(expansionKey(projectPath), projectPath);
        return layout.isEmpty() ? readLayout(LAYOUT_LEGACY_GLOBAL_KEY, "") : layout;
    }

    /** Removes the legacy layout keys. */
    public void clearLegacyLayouts() {
        try {
            Preferences node = prefs.node(LAYOUT_NODE);
            for (String key : node.keys()) {
                node.remove(key);
            }
        } catch (BackingStoreException ex) {
            LOG.log(Level.WARNING, "Could not clear legacy layouts", ex);
        }
    }

    /** Installs the migrated session layout and persists it. */
    public void migrateSessionLayout(Layout layout) {
        setSessionLayout(layout);
    }

    private Layout readLayout(String key, String guard) {
        String raw = prefs.node(LAYOUT_NODE).get(key, "");
        if (raw.isBlank()) {
            return Layout.EMPTY;
        }
        String[] lines = raw.split("\n", -1);
        if (lines.length < 2) {
            return Layout.EMPTY;
        }
        // Line 0 is the guard (empty for the session layout, the project path for a legacy
        // per-project one) followed by the index of the focused pane and the tree of the dock area.
        // Layouts written before the focus index carry the guard alone; those written before docking
        // carry no tree, and the two per-column trees of an early docking version fail to parse.
        String[] header = lines[0].split(FIELD_SEP, -1);
        if (!guard.equals(header[0])) {
            return Layout.EMPTY;
        }
        List<PaneLayout> panes = new ArrayList<>();
        for (int i = 1; i < lines.length; i++) {
            PaneLayout pane = parsePane(lines[i]);
            if (pane != null) {
                panes.add(pane);
            }
        }
        if (panes.isEmpty()) {
            return Layout.EMPTY;
        }
        int focused = header.length > 1 ? Math.min(parseInt(header, 1), panes.size() - 1) : -1;
        DockTree dock = header.length > 2 ? DockTrees.parse(header[2]) : null;
        int maximized = header.length > 3 ? Math.min(parseInt(header, 3), panes.size() - 1) : -1;
        return new Layout(panes, Math.max(focused, -1), dock, Math.max(maximized, -1));
    }

    private void writeLayout(String key, String guard, Layout layout) {
        Preferences node = prefs.node(LAYOUT_NODE);
        if (layout == null || layout.isEmpty()) {
            node.remove(key);
        } else {
            StringBuilder sb = new StringBuilder(guard)
                    .append(FIELD_SEP).append(layout.focusedIndex())
                    .append(FIELD_SEP).append(layout.dock() == null ? "" : DockTrees.format(layout.dock()))
                    .append(FIELD_SEP).append(layout.maximizedIndex());
            for (PaneLayout pane : layout.panes()) {
                sb.append('\n').append(serialize(pane));
            }
            try {
                node.put(key, sb.toString());
            } catch (IllegalArgumentException ex) {
                // More than a preference holds: the layout kept before stays, and quitting goes on.
                LOG.log(Level.WARNING, "The layout is too long to be kept (" + sb.length() + " characters)", ex);
            }
        }
        flush();
    }

    /**
     * One line per pane: the role - followed by {@code #EDITOR} for a docked editor pane, and, for a
     * minimized pane, by {@code @side@size@anchorLeaf@anchorSide@share@anchorPane@anchorFar} - then
     * the bounds, the active index and the tabs, tab-separated.
     */
    static String serialize(PaneLayout pane) {
        StringBuilder sb = new StringBuilder(pane.role().name());
        if (pane.kind() != PaneLayout.defaultKind(pane.role())) {
            sb.append(KIND_SEP).append(pane.kind().name());
        }
        PaneLayout.Minimized minimized = pane.minimized();
        if (minimized != null) {
            sb.append(MINIMIZED_SEP).append(minimized.side().name())
                    .append(MINIMIZED_SEP).append(minimized.size())
                    .append(MINIMIZED_SEP).append(minimized.anchorIndex())
                    .append(MINIMIZED_SEP).append(minimized.anchorSide() == null ? ANCHOR_INTO : minimized.anchorSide().name())
                    .append(MINIMIZED_SEP).append(minimized.anchorShare())
                    .append(MINIMIZED_SEP).append(minimized.anchorPane())
                    .append(MINIMIZED_SEP).append(minimized.anchorFar());
        }
        sb.append(FIELD_SEP).append(pane.x())
                .append(FIELD_SEP).append(pane.y())
                .append(FIELD_SEP).append(pane.width())
                .append(FIELD_SEP).append(pane.height())
                .append(FIELD_SEP).append(pane.activeIndex());
        for (TabEntry tab : pane.tabs()) {
            sb.append(FIELD_SEP).append(tab.kind().name())
                    .append(TAB_SEP).append(tab.id())
                    .append(TAB_SEP).append(tab.topParagraph())
                    .append(TAB_SEP).append(tab.caretParagraph())
                    .append(TAB_SEP).append(tab.caretColumn());
            if (tab.split() != null) {
                sb.append(TAB_SEP).append(tab.split().orientation().name())
                        .append(TAB_SEP).append(tab.split().topParagraph())
                        .append(TAB_SEP).append(tab.split().caretParagraph())
                        .append(TAB_SEP).append(tab.split().caretColumn());
            }
            if (tab.element() != null) {
                sb.append(TAB_SEP).append(TabEntry.ELEMENT_MARK).append(tab.element());
            }
        }
        return sb.toString();
    }

    /** Parses one serialized pane line, returning {@code null} if it is malformed or unknown. */
    static PaneLayout parsePane(String line) {
        if (line.isBlank()) {
            return null;
        }
        String[] f = line.split(FIELD_SEP, -1);
        if (f.length < 6) {
            return null;
        }
        String[] head = f[0].split(MINIMIZED_SEP, -1);
        String[] roleAndKind = head[0].split(KIND_SEP, -1);
        if (roleAndKind[0].isBlank()) {
            return null;
        }
        String roleName = roleAndKind[0].trim();
        if (!roleName.matches("\\w+")) {
            return null;
        }
        PaneRole role = PaneRole.of(roleName);
        PaneKind kind = roleAndKind.length > 1 ? parseEnum(PaneKind.class, roleAndKind[1]) : null;
        PaneLayout.Minimized minimized = parseMinimized(role, head);
        List<TabEntry> tabs = new ArrayList<>();
        for (int i = 6; i < f.length; i++) {
            TabEntry tab = parseTab(f[i]);
            if (tab != null) {
                tabs.add(tab);
            }
        }
        int active = Math.min(parseInt(f, 5), tabs.size() - 1);
        if (tabs.isEmpty() && !role.isPermanent()) {
            // A detached or docked pane exists only for its tabs; without any it would restore as an
            // empty window or an empty split.
            return null;
        }
        return new PaneLayout(role, parseDouble(f, 1), parseDouble(f, 2),
                parseDouble(f, 3), parseDouble(f, 4), tabs, active, minimized, kind);
    }

    /**
     * The minimized state in the first field of a pane line
     * ({@code ROLE@side@size@anchorLeaf@anchorSide@share@anchorPane}, the anchor fields being
     * optional), or {@code null} for a pane that is not minimized - the editor and detached panes
     * never are.
     */
    private static PaneLayout.Minimized parseMinimized(PaneRole role, String[] head) {
        if (head.length < 3 || role.isMain() || role == PaneRole.DETACHED) {
            return null;
        }
        Side side = parseEnum(Side.class, head[1]);
        if (side == null) {
            return null;
        }
        int leaf = head.length > 3 ? parseInt(head, 3) : PaneLayout.Minimized.NO_ANCHOR;
        int pane = head.length > 6 ? parseInt(head, 6) : PaneLayout.Minimized.NO_ANCHOR;
        int far = head.length > 7 ? parseInt(head, 7) : PaneLayout.Minimized.NO_ANCHOR;
        boolean into = head.length > 4 && ANCHOR_INTO.equals(head[4].trim());
        Side anchorSide = head.length > 4 && !into ? parseEnum(Side.class, head[4]) : null;
        if (anchorSide == null && !into) {
            leaf = PaneLayout.Minimized.NO_ANCHOR;
            pane = PaneLayout.Minimized.NO_ANCHOR;
        }
        boolean anchored = leaf >= 0 || pane >= 0;
        return new PaneLayout.Minimized(side, parseDouble(head, 2), Math.max(leaf, -1),
                anchored ? anchorSide : null, parseDouble(head, 5), Math.max(pane, -1),
                leaf >= 0 ? Math.max(far, -1) : PaneLayout.Minimized.NO_ANCHOR);
    }

    /** Parses one serialized tab field, returning {@code null} if it is malformed or unknown. */
    private static TabEntry parseTab(String field) {
        if (field.isBlank()) {
            return null;
        }
        String[] p = field.split(TAB_SEP, -1);
        // The element the tab showed, where it had some: the last field, told by its mark.
        String element = null;
        if (p.length > 5 && p[p.length - 1].startsWith(TabEntry.ELEMENT_MARK)) {
            element = p[p.length - 1].substring(TabEntry.ELEMENT_MARK.length());
            p = java.util.Arrays.copyOf(p, p.length - 1);
        }
        // Navigator tabs were persisted as NAVIGATOR before views generalised them.
        TabKind kind = p.length < 2 ? null
                : "NAVIGATOR".equals(p[0].trim()) ? TabKind.VIEW : parseEnum(TabKind.class, p[0]);
        if (kind == null || p[1].isBlank()) {
            return null;
        }
        Orientation orientation = p.length > 5 ? parseEnum(Orientation.class, p[5]) : null;
        SplitEntry split = orientation == null ? null
                : new SplitEntry(orientation, parseInt(p, 6), parseInt(p, 7), parseInt(p, 8));
        return new TabEntry(kind, p[1], parseInt(p, 2), parseInt(p, 3), parseInt(p, 4), split).showing(element);
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String name) {
        try {
            return Enum.valueOf(type, name.trim());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static int parseInt(String[] parts, int index) {
        if (index >= parts.length) {
            return 0;
        }
        try {
            return Integer.parseInt(parts[index].trim());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private static double parseDouble(String[] parts, int index) {
        if (index >= parts.length) {
            return Double.NaN;
        }
        try {
            return Double.parseDouble(parts[index].trim());
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }

    // --- Detached-window geometry ------------------------------------------

    /** Returns valid {@code {x, y, width, height}}, centering on the primary screen if off-screen. */
    static double[] clampBounds(double x, double y, double width, double height) {
        double w = width > 0 ? width : DEFAULT_DETACHED_WIDTH;
        double h = height > 0 ? height : DEFAULT_DETACHED_HEIGHT;
        if (Double.isNaN(x) || Double.isNaN(y) || !isVisibleOnAnyScreen(x, y, w, h)) {
            Rectangle2D vb = Screen.getPrimary().getVisualBounds();
            x = vb.getMinX() + (vb.getWidth() - w) / 2;
            y = vb.getMinY() + (vb.getHeight() - h) / 2;
        }
        return new double[]{x, y, w, h};
    }

}
