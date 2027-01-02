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


import java.util.Collections;
import java.util.IdentityHashMap;
import org.netbeans.api.nbfx.actions.Command;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Logger;

import org.netbeans.api.nbfx.content.DropDecision;
import org.netbeans.api.nbfx.content.DropHandler;
import org.netbeans.api.nbfx.content.DropRequest;
import org.netbeans.api.nbfx.content.DropTargetKind;
import org.netbeans.api.nbfx.content.TransferKind;
import org.netbeans.api.nbfx.content.TransferSource;
import org.netbeans.api.nbfx.editor.ContentManager;
import org.netbeans.api.nbfx.editor.EditorContext;
import org.netbeans.api.nbfx.editor.EditorDocument;
import org.netbeans.api.nbfx.views.PaneKind;
import org.netbeans.api.nbfx.editor.FileTypes;
import org.netbeans.api.nbfx.view.ViewProvider;
import org.netbeans.modules.nbfx.platform.content.DropRouter;
import org.openide.util.lookup.Lookups;
import org.netbeans.modules.nbfx.platform.docking.WindowEnvironment;
import org.netbeans.api.nbfx.layout.DockGroupId;
import org.netbeans.api.nbfx.shell.PaneRole;
import org.netbeans.api.nbfx.shell.ShellChromeProfile;
import org.netbeans.api.nbfx.shell.WindowManager;
import org.netbeans.api.nbfx.shell.WindowPaneHost;
import org.netbeans.api.nbfx.theme.ThemeManager;
import org.netbeans.spi.nbfx.shell.WindowPane;
import org.netbeans.modules.nbfx.platform.docking.DockArea;
import org.netbeans.modules.nbfx.platform.docking.DropTarget;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.Observable;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.ListChangeListener;
import javafx.css.PseudoClass;
import javafx.geometry.Orientation;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.TreeView;
import javafx.scene.control.TreeTableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TableView;
import javafx.scene.control.ListView;
import javafx.scene.control.Control;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.Tooltip;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DataFormat;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Region;
import javafx.scene.control.Tooltip;
import javafx.scene.paint.Color;
import javafx.scene.transform.Transform;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.openide.filesystems.FileObject;
import org.openide.util.Lookup;
import org.openide.util.NbBundle;

/**
 * A {@link TabPane} control with cross-window drag and drop, holding tabs whose content is either a
 * code editor or a view (a project navigator tree, a tool window...). All tab logic lives here:
 * <ul>
 *     <li>tabs can be reordered within their own pane,</li>
 *     <li>tabs can be detached to a new {@link Stage} when dropped outside their window,</li>
 *     <li>tabs can be moved to another existing pane (in any window),</li>
 *     <li>tabs dropped near an edge of a docked pane (or of its whole column) split it, docking a new
 *     pane on that side (see {@link DockArea}),</li>
 *     <li>selecting a tab moves keyboard focus onto its content (editor caret or tree),</li>
 *     <li>selecting an editor tab tracks it as the shared active document,</li>
 *     <li>a pane docked in the main window next to the editor pane carries a <em>Minimize Window
 *     Group</em> button in its header, which minimizes it to the window's sliding sides (see
 *     {@link SlidingArea}).</li>
 * </ul>
 * <p>Visual feedback is provided by {@link TabDropIndicator} (drop target bounds highlighted with a placeholder tab)
 * and {@link TabDragOverlays} (per-screen near-transparent stages catching drops outside the current window).
 * <p>Files dropped on a pane - dragged from a navigator tree or from another application - are
 * opened in an editor tab, wherever in the pane they land.
 */
public final class NbfxTabPane extends TabPane implements WindowPaneHost {

    private static final Logger LOG = Logger.getLogger(NbfxTabPane.class.getName());

    /** Custom drag board data format used to identify internal tab drags. */
    static final DataFormat TAB_DATA_FORMAT = new DataFormat("application/x-nbfx-tab-id");

    private static final boolean MAC =
            System.getProperty("os.name", "").toLowerCase().contains("mac");

    /** Keyboard modifier symbols, matching the platform's menu accelerators. */
    public static final String SYM_SHIFT = MAC ? "\u21E7" : "Shift+";
    public static final String SYM_CMD = MAC ? "\u2318" : "Ctrl+";
    public static final String SYM_OPT = MAC ? "\u2325" : "Alt+";

    /** Key under which each tab stores its {@link EditorDocument} in {@code Tab.getProperties()}. */
    private static final String DOCUMENT_KEY = "nbfx.editorDocument";
    private static final String PRESERVE_CONTENT_ON_HIDE = "nbfx.preserveContentOnHide";
    private static final String FLOATING_WINDOW = "nbfx.floatingWindow";
    private static final String CLOSING_WINDOW = "nbfx.closingWindow";
    private static final String CLOSE_CLEANUP_KEY = "nbfx.closeCleanup";
    private static final String HOST_THEME_KEY = "nbfx.hostThemeRegistration";
    private static final String CLOSING_PANE = "nbfx.closingPane";
    /** Set while a hidden detached pane is populated, so restore does not publish it as active. */
    private static final String ACTIVATION_SUPPRESSED = "nbfx.activationSuppressed";

    /** Key under which a view tab stores its stable {@code ViewProvider} identifier for persistence. */
    private static final String VIEW_ID_KEY = "nbfx.viewId";
    /** Key under which a view tab stores the provider that created it, for dynamic-view cleanup. */
    static final String VIEW_PROVIDER_KEY = "nbfx.viewProvider";
    /** Key marking a tab whose close has already been published once. */
    private static final String TAB_CLOSED_KEY = "nbfx.tabClosed";

    private static final String STYLESHEET = Objects.requireNonNull(
            NbfxTabPane.class.getResource("/org/netbeans/modules/nbfx/platform/shell/styles.css")).toExternalForm();

    /**
     * The URL of the shell stylesheet: tabs, tool bars, sliding sides and the status bar. A host
     * adds it to its scene; the tabs add it to their own scene as well, so hosts that embed a pane
     * alone need no extra step. The styles of the standard controls are not in it: the theme
     * module adds those to every scene.
     *
     * @return the stylesheet URL
     */
    public static String stylesheet() {
        return STYLESHEET;
    }
    private static final String TAB_PANE_CLASS = "nbfx-tab-pane";
    private static final String TAB_HEADER_CLASS = "nbfx-tab-header";
    private static final PseudoClass DOCK_FOCUSED = PseudoClass.getPseudoClass("dock-focused");
    /** Set on the last pane focus entered: the one the user works in, marked by its selected tab. */
    private static final PseudoClass ACTIVE = PseudoClass.getPseudoClass("active");
    /** Set on a pane whose header carries a control button (minimize, dock): the header makes room for it. */
    private static final PseudoClass HEADER_CONTROL = PseudoClass.getPseudoClass("header-control");
    private static final double HEADER_BUTTON_SIZE = 20;
    /** The height of the tab header the stylesheet fixes, which the minimize button is centred in. */
    private static final double TAB_HEADER_HEIGHT = 28;

    private static final double DETACHED_WIDTH = 900;
    private static final double DETACHED_HEIGHT = 650;
    private static final double DETACHED_OFFSET_X = 450;
    private static final double DETACHED_OFFSET_Y = 20;

    /**
     * Maps of drag id and dragged Tab pairs, that are populated on {@code onDragDetected},
     * cleared on {@code onDragDone}.
     * */
    private static final Map<String, Tab> DRAG_REGISTRY = new HashMap<>();
    /** All panes created (main + navigator + every detached window). */
    private static final Set<TabPane> TAB_PANES = new LinkedHashSet<>();

    /** Listeners notified when any pane's selected tab (the active component) changes. */
    private static final List<Runnable> ACTIVE_TAB_LISTENERS = new ArrayList<>();
    /** Listeners notified with the pane whose selection changed, for the shell's active-component bridge. */
    private static final List<Consumer<TabPane>> ACTIVE_PANE_LISTENERS = new ArrayList<>();

    /** Listeners notified when a view tab is attached, moved or closed. */
    private static final List<Runnable> VIEW_TABS_LISTENERS = new ArrayList<>();

    /** Receives view tab open/close so a shell can drive its content lifecycle. */
    interface ViewLifecycle {

        /** A tab for {@code view} was created. */
        void viewOpened(ViewProvider view);

        /** The tab for {@code view} was closed for good. */
        void viewClosed(ViewProvider view);

        /** The window holding the tab for {@code view} was closed with the tab still in it. */
        default void viewWindowClosed(ViewProvider view) {
            viewClosed(view);
        }
    }

    /** Receives editor tab open/close so a shell can drive its content lifecycle. */
    interface EditorLifecycle {

        /** A tab for {@code document} was created. */
        void editorOpened(EditorDocument document);

        /** The tab for {@code document} was closed for good. */
        void editorClosed(EditorDocument document);

        /** The window holding the tab for {@code document} was closed with the tab still in it. */
        default void editorWindowClosed(EditorDocument document) {
            editorClosed(document);
        }
    }

    /** The registered view lifecycles; empty until a shell binds its content manager. */
    private static final List<ViewLifecycle> VIEW_LIFECYCLES = new CopyOnWriteArrayList<>();

    /** The registered editor lifecycles; empty until a shell binds its content manager. */
    private static final List<EditorLifecycle> EDITOR_LIFECYCLES = new CopyOnWriteArrayList<>();

    /** True while a tab-header drag gesture is in progress (between drag-detected and drag-done). */
    private static boolean tabDragInProgress;
    /**
     * Detached panes that became empty while a drag was in progress; their windows are closed only
     * once the drag finishes. Closing a window mid-drag crashes the macOS Cocoa drag manager.
     */
    private static final Set<TabPane> PANES_PENDING_CLOSE = new LinkedHashSet<>();

    /** Whether Shift / Alt was down on the most recent mouse press (read by editor close-button handling). */
    private static boolean lastPressShift;
    private static boolean lastPressAlt;

    /** The application host services the window system needs, or {@code null} if not registered yet. */
    private static WindowEnvironment environment() {
        return Lookup.getDefault().lookup(WindowEnvironment.class);
    }

    /** Whether a navigator reveal is moving focus into the navigator right now. */
    private static boolean revealInProgress() {
        WindowEnvironment environment = environment();
        return environment != null && environment.isNavigatorRevealInProgress();
    }

    static {
        TabDragOverlays.setDropHandler(NbfxTabPane::detachTabToNewWindow);
    }

    private static final AtomicLong GROUP_SEQ = new AtomicLong();
    /** Saved identities reserved before dock shaping, plus every identity allocated in this process. */
    private static final Set<DockGroupId> RESERVED_GROUP_IDS = ConcurrentHashMap.newKeySet();
    /** Identities already assigned to a physical pane; never released, including undo-retained panes. */
    private static final Set<DockGroupId> ALLOCATED_GROUP_IDS = ConcurrentHashMap.newKeySet();

    private PaneRole role;
    private final DockGroupId groupId;
    private PaneKind kind;
    /**
     * The control button at the right end of the header: Minimize Window Group on a view pane in the
     * dock area, Maximize Window / Restore Window on an editor pane in it, Dock on the sliding
     * panel's pane. It is a child of the control laid out here, over the header, as the skin knows
     * nothing of it.
     */
    private final Button headerButton;
    /** What the editor pane shows while it holds no tab: an invitation to open a file; {@code null} on other panes. */
    private final Label placeholder;
    /** Whether this pane held focus when its last tab was removed, before the area disposes it. */
    private boolean focusWhenEmptied;
    /** Set by an embedded shell that installs and removes the component stylesheet on the host scene. */
    private boolean componentStylesheetDeferred;

    /** In the properties of a scene: the pane of that window that last held the focus. */
    private static final Object LAST_FOCUSED_KEY = new Object();
    /** The pane that last held focus, so the persisted layout can restore the active pane and window. */
    private static TabPane lastFocusedPane;
    /** The pane marked {@code :active}; see {@link #updateActivePane()}. */
    private static TabPane activePane;
    /**
     * The pane whose selected tab is the active component for the shell's action-context bridge.
     * It follows selection and clicks, which can precede focus entering the pane.
     */
    private static TabPane componentPane;

    /**
     * The least a docked pane is given, whatever it holds: room for a tab and the buttons of its
     * header, and for a few lines below them. A text or a tree can be laid out in next to
     * nothing, and a pane of one would else be dragged shut.
     */
    static final double LEAST_WIDTH = 150;
    static final double LEAST_HEIGHT = 90;

    /**
     * The least width of the pane: that of the content of the selected tab, and no less than
     * {@link #LEAST_WIDTH}. A {@link TabPane} has none of its own, whatever its tabs hold, and
     * the split pane it is docked in would let its divider be dragged past what the content can
     * be laid out in - which is then cut off at the edge of the pane. The panel a minimized tab
     * slides in to is sized by its own edge, and keeps none.
     */
    @Override
    protected double computeMinWidth(double height) {
        if (role == PaneRole.SLIDE) {
            return super.computeMinWidth(height);
        }
        Node content = selectedContent();
        double header = getSide().isVertical() ? headerSize() : 0;
        // Asked for a height, the content is asked for what is left of it: under the header,
        // when that is above or below it.
        double within = height < 0 ? -1 : Math.max(0, height - snappedTopInset() - snappedBottomInset()
                - (getSide().isHorizontal() ? headerSize() : 0));
        double least = content == null ? 0 : snapSizeX(content.minWidth(within));
        return Math.max(LEAST_WIDTH, snappedLeftInset() + header + least + snappedRightInset());
    }

    /**
     * The least height of the pane: that of the content of the selected tab, under the header of
     * the tabs, and no less than {@link #LEAST_HEIGHT}.
     */
    @Override
    protected double computeMinHeight(double width) {
        if (role == PaneRole.SLIDE) {
            return super.computeMinHeight(width);
        }
        Node content = selectedContent();
        double header = getSide().isHorizontal() ? headerSize() : 0;
        double within = width < 0 ? -1 : Math.max(0, width - snappedLeftInset() - snappedRightInset()
                - (getSide().isVertical() ? headerSize() : 0));
        double least = content == null ? 0 : snapSizeY(content.minHeight(within));
        return Math.max(LEAST_HEIGHT, snappedTopInset() + header + least + snappedBottomInset());
    }

    private Node selectedContent() {
        Tab selected = getSelectionModel().getSelectedItem();
        return selected == null ? null : selected.getContent();
    }

    /**
     * How much of the pane the header of the tabs takes, across the side it is on; none before
     * it is there. The header is that of this pane, a child of it: not one found further down,
     * in a tab that holds tabs of its own - whose header may well be hidden, and be found first.
     * On a side it is turned: its height is then what it takes of the width, as its skin lays
     * it out.
     */
    double headerSize() {
        for (Node child : getChildrenUnmodifiable()) {
            if (child.getStyleClass().contains("tab-header-area")) {
                return getSide().isHorizontal() ? snapSizeY(child.prefHeight(-1)) : snapSizeX(child.prefHeight(-1));
            }
        }
        return 0;
    }

    /** Told when the selected tab is given other content. */
    private final ChangeListener<Node> contentReplaced = (observable, was, now) -> {
        watchContent();
        contentSizeChanged();
    };

    /**
     * What the skin shows the content of the selected tab in, and the least size that content
     * had when it was last asked. The skin lays that out by itself: what the content asks for
     * from there down is not told to the pane, whose least size would stay what it was.
     */
    private Parent contentHolder;
    private double contentMinWidth = -1;
    private double contentMinHeight = -1;
    /** Whether the content is to be asked its least size again, in a step that is on its way. */
    private boolean contentCheckPending;
    private final ChangeListener<Boolean> contentToLayOut = (observable, was, now) -> {
        if (now && !contentCheckPending) {
            // Not here and now: this is told from inside the request for a layout, which may
            // come while the window is being laid out, and of content that is half put together
            // - a view adding its parts, whose skins and styles are still to come. Measuring it
            // then, and asking the pane and what holds it to lay out again from in there, is
            // done once what is going on is over: in a step of its own.
            contentCheckPending = true;
            Platform.runLater(() -> {
                try {
                    contentMayNeedOtherRoom();
                } finally {
                    // Whatever became of it: the next request is not taken for one on its way.
                    contentCheckPending = false;
                }
            });
        }
    };

    /** Follows the layout of what holds the content of the selected tab, once the skin has it there. */
    private void watchContent() {
        Node content = selectedContent();
        // In no window, it follows nothing: see what is done when it is taken out of one.
        Parent holder = getScene() == null || content == null || content.getParent() == this ? null
                : content.getParent();
        if (holder != contentHolder) {
            if (contentHolder != null) {
                contentHolder.needsLayoutProperty().removeListener(contentToLayOut);
            }
            contentHolder = holder;
            if (holder != null) {
                holder.needsLayoutProperty().addListener(contentToLayOut);
            }
        }
    }

    /**
     * Lets go of what holds the content: for a pane out of its window, which would be kept by
     * what it listened to once it is discarded. Back in one, it follows again as it is laid out.
     */
    private void unwatchContent() {
        if (contentHolder != null) {
            contentHolder.needsLayoutProperty().removeListener(contentToLayOut);
            contentHolder = null;
        }
    }

    /**
     * The content is laid out again: if it needs another room at its least, the pane says so.
     * Asked as it is laid out: content whose least width depends on its height is asked for
     * the height it has, and the other way round - asked for no size in particular, it may
     * answer the same while what it needs where it is has changed.
     */
    private void contentMayNeedOtherRoom() {
        Node content = selectedContent();
        if (content == null || role == PaneRole.SLIDE || getScene() == null) {
            return;
        }
        Orientation bias = content.getContentBias();
        double width = content.minWidth(bias == Orientation.VERTICAL ? content.getLayoutBounds().getHeight() : -1);
        double height = content.minHeight(bias == Orientation.HORIZONTAL ? content.getLayoutBounds().getWidth() : -1);
        if (width != contentMinWidth || height != contentMinHeight) {
            contentMinWidth = width;
            contentMinHeight = height;
            contentSizeChanged();
        }
    }

    /** What the pane holds needs another room by now: who lays the pane out asks again how small it gets. */
    private void contentSizeChanged() {
        requestLayout();
        if (getParent() != null) {
            getParent().requestLayout();
        }
    }

    /** Creates a detached-window pane; see {@link #NbfxTabPane(PaneRole)}. */
    public NbfxTabPane() {
        this(PaneRole.DETACHED);
    }

    /** Creates a new pane of the kind its role implies: the editor pane an editor pane, any other a view pane. */
    public NbfxTabPane(PaneRole role) {
        this(role, role.defaultKind());
    }

    /** Creates a new pane with cross-pane drag and drop features and focus/active-document wiring. */
    public NbfxTabPane(PaneRole role, PaneKind kind) {
        this(role, kind, groupIdFor(role));
    }

    /** Creates a restored dynamic pane with an already-resolved physical identity. */
    NbfxTabPane(PaneRole role, PaneKind kind, DockGroupId groupId) {
        this.role = Objects.requireNonNull(role);
        this.groupId = Objects.requireNonNull(groupId);
        if (role == PaneRole.DETACHED || role == PaneRole.DOCKED) {
            if (isLiveGroupId(groupId)) {
                throw new IllegalStateException("Dock group is already live: " + groupId);
            }
            RESERVED_GROUP_IDS.add(groupId);
            advanceGroupSequence(groupId);
        }
        ALLOCATED_GROUP_IDS.add(groupId);
        this.kind = Objects.requireNonNull(kind);
        setTabClosingPolicy(TabPane.TabClosingPolicy.ALL_TABS);
        getStyleClass().add(TAB_PANE_CLASS);
        attachStylesheetWhenAttached(this);
        trackFocus(this);
        TAB_PANES.add(this);
        if (componentPane == null) {
            setComponentPane(this);
        }
        notifyViewTabsChanged();
        if (role != PaneRole.SLIDE) {
            // Nothing is dropped on the sliding panel: a tab or file landing there would be lost
            // with the panel. Its own tab is still dragged out through its header.
            addTabPaneDragHandlers(this);
        }
        wireEditorContext(this);
        // How small the pane gets is how small what its selected tab shows gets: asked for anew
        // when another tab is selected, so that a divider gives way to one that needs more room.
        getSelectionModel().selectedItemProperty().addListener((observable, was, now) -> {
            // Another tab, or the one selected given other content: measured by what is shown.
            if (was != null) {
                was.contentProperty().removeListener(contentReplaced);
            }
            if (now != null) {
                now.contentProperty().addListener(contentReplaced);
            }
            watchContent();
            contentSizeChanged();
        });
        sceneProperty().addListener((observable, was, now) -> {
            if (now == null) {
                unwatchContent();
            }
        });
        // Record modifier keys on every press so a close-button click (which fires onCloseRequest
        // right after) can tell a plain click from Shift+click / Alt+click.
        addEventFilter(MouseEvent.MOUSE_PRESSED, e -> {
            lastPressShift = e.isShiftDown();
            lastPressAlt = e.isAltDown();
            // A click anywhere in a pane makes it the active component, even when its only tab is
            // already selected and focus does not move. Notify only when the pane actually changed,
            // so clicks in the already-active pane do not rebuild the menus on every press.
            if (setComponentPane(this)) {
                notifyActiveTabChanged();
                notifyActivePaneChanged(this);
            }
        });
        headerButton = SlidingArea.iconButton("minimize", "");
        headerButton.setOnAction(e -> headerButtonPressed());
        headerButton.getStyleClass().add("nbfx-header-button");
        headerButton.setManaged(false);
        headerButton.setVisible(false);
        getChildren().add(headerButton);
        // The skin adds its nodes after this one; the button must stay above the header they draw.
        skinProperty().subscribe(skin -> {
            if (skin != null) {
                headerButton.toFront();
            }
        });
        // Whether the pane sits in the area changes with its parent: docked into a split, taken out
        // of it (minimized, detached, disposed), or made the area's only pane.
        parentProperty().subscribe(parent -> updateHeaderButton());
        // The permanent panes join the area's split before the area is published: check again
        // once the pane is in a scene.
        sceneProperty().subscribe(scene -> updateHeaderButton());
        if (role.isMain()) {
            String placeholderText = NbBundle.getMessage(NbfxTabPane.class,
                    "Tab.editor.placeholder");
            placeholder = new Label(placeholderText);
            placeholder.getStyleClass().add("nbfx-editor-placeholder");
            placeholder.setAlignment(Pos.CENTER);
            placeholder.setWrapText(true);
            placeholder.setManaged(false);
            placeholder.setMouseTransparent(true);
            getChildren().add(placeholder);
        } else {
            placeholder = null;
        }
        // An editor pane without tabs has nothing to maximize, and the editor pane then shows its placeholder.
        getTabs().addListener((ListChangeListener<Tab>) change -> {
            updateHeaderButton();
            notifyViewTabsChanged();
        });
        updateHeaderButton();
    }

    /**
     * Applies the shell selected branding's empty-editor text, or the platform default when
     * {@code text} is null/blank. The shell supplies branding from its own context lookup, so a
     * product or custom shell lookup is honored rather than the global lookup.
     */
    void applyEmptyEditorText(String text) {
        if (placeholder == null) {
            return;
        }
        placeholder.setText(text == null || text.isBlank()
                ? NbBundle.getMessage(NbfxTabPane.class, "Tab.editor.placeholder") : text);
    }

    /** The kind of this pane; see {@link PaneKind}. */
    public PaneKind getKind() {
        return kind;
    }

    /** Makes this pane an editor or a view pane; its header button follows. */
    public void setKind(PaneKind kind) {
        this.kind = Objects.requireNonNull(kind);
        updateHeaderButton();
    }

    @Override
    public PaneRole role() {
        return role;
    }

    /** Reclassifies a docked pane when it floats without changing its group identity. */
    void markFloating() {
        if (role == PaneRole.DOCKED) {
            role = PaneRole.DETACHED;
            updateHeaderButton();
        }
    }

    /** Reclassifies a detached pane after whole-pane redock without changing its group identity. */
    void markDocked() {
        if (role == PaneRole.DETACHED) {
            role = PaneRole.DOCKED;
            updateHeaderButton();
        }
    }

    /** The stable dock group identity of this pane. */
    public DockGroupId groupId() {
        return groupId;
    }

    @Override
    public TabPane pane() {
        return this;
    }

    private static DockGroupId groupIdFor(PaneRole role) {
        String id = role.name().toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9._-]", "-");
        if (id.isBlank()) {
            id = "group";
        }
        if (PaneRole.DETACHED.equals(role) || PaneRole.DOCKED.equals(role)) {
            String prefix = PaneRole.DETACHED.equals(role) ? "detached" : "docked";
            while (true) {
                DockGroupId candidate = DockGroupId.of(
                        "nbfx:" + prefix + "." + nextGroupSequence());
                if (!RESERVED_GROUP_IDS.contains(candidate) && !isLiveGroupId(candidate)) {
                    RESERVED_GROUP_IDS.add(candidate);
                    ALLOCATED_GROUP_IDS.add(candidate);
                    return candidate;
                }
            }
        }
        return DockGroupId.of("nbfx:" + id);
    }

    /** Reserves a persisted detached identity before replacement dock panes are created. */
    static void reserveDetachedGroupId(DockGroupId groupId) {
        if (groupId != null) {
            RESERVED_GROUP_IDS.add(groupId);
            advanceGroupSequence(groupId);
        }
    }

    /** Adopts an unused saved identity once; legacy, duplicate or colliding ids get a fresh one. */
    static DockGroupId resolveDetachedGroupId(DockGroupId stored) {
        if (stored != null && !ALLOCATED_GROUP_IDS.contains(stored) && !isLiveGroupId(stored)) {
            reserveDetachedGroupId(stored);
            ALLOCATED_GROUP_IDS.add(stored);
            return stored;
        }
        return groupIdFor(PaneRole.DETACHED);
    }

    private static boolean isLiveGroupId(DockGroupId groupId) {
        return isLiveGroupId(groupId, null);
    }

    private static boolean isLiveGroupId(DockGroupId groupId, NbfxTabPane except) {
        for (TabPane pane : TAB_PANES) {
            if (pane instanceof NbfxTabPane nbfx && nbfx != except && nbfx.groupId.equals(groupId)) {
                return true;
            }
        }
        return false;
    }

    private static long nextGroupSequence() {
        while (true) {
            long current = GROUP_SEQ.get();
            long next = current <= 0 || current == Long.MAX_VALUE ? 1 : current + 1;
            if (GROUP_SEQ.compareAndSet(current, next)) {
                return next;
            }
        }
    }

    private static void advanceGroupSequence(DockGroupId groupId) {
        if (!"nbfx".equals(groupId.namespace())) {
            return;
        }
        int dot = groupId.name().lastIndexOf('.');
        if (dot < 0 || dot == groupId.name().length() - 1) {
            return;
        }
        try {
            long value = Long.parseLong(groupId.name().substring(dot + 1));
            if (value > 0 && value != Long.MAX_VALUE) {
                GROUP_SEQ.accumulateAndGet(value, Math::max);
            }
        } catch (NumberFormatException ex) {
            // Product identities need not use the generated numeric suffix.
        }
    }

    /** The kind of {@code pane}: a view pane unless it is an {@code NbfxTabPane} that says otherwise. */
    public static PaneKind kindOf(TabPane pane) {
        return pane instanceof NbfxTabPane nbfx ? nbfx.kind : PaneKind.VIEW;
    }

    /** The header button's action: Dock, Minimize Window Group, or Maximize / Restore Window. */
    private void headerButtonPressed() {
        SlidingArea slides = Docking.slides();
        if (slides == null) {
            return;
        }
        if (role == PaneRole.SLIDE) {
            slides.dock(getSelectionModel().getSelectedItem());
        } else if (kind == PaneKind.VIEW
                && PaneCapabilities.supports(this,
                        org.netbeans.api.nbfx.layout.ViewAreaCapability.MINIMIZABLE)) {
            slides.minimize(this);
        } else if (PaneCapabilities.supports(this,
                org.netbeans.api.nbfx.layout.ViewAreaCapability.MAXIMIZABLE)) {
            slides.toggleMaximize(getSelectionModel().getSelectedItem());
        }
    }

    /**
     * Shows the header button and gives it its role: Dock, always, on the sliding panel's pane;
     * Minimize Window Group on a view pane while it is in the dock area and is not the editor pane;
     * Maximize Window on an editor pane in the area, Restore Window on the maximized one.
     */
    private void updateHeaderButton() {
        DockArea<TabPane> area = Docking.area();
        boolean inArea = area != null && area.contains(this);
        String glyph;
        String tooltip;
        boolean shown;
        if (role == PaneRole.SLIDE) {
            glyph = "restore";
            tooltip = "SlidePanel.dock.tooltip";
            shown = true;
        } else if (kind == PaneKind.VIEW
                && PaneCapabilities.supports(this,
                        org.netbeans.api.nbfx.layout.ViewAreaCapability.MINIMIZABLE)) {
            glyph = "minimize";
            tooltip = "Tab.minimizeGroup.tooltip";
            shown = inArea && this != area.mainPane();
        } else if (PaneCapabilities.supports(this,
                org.netbeans.api.nbfx.layout.ViewAreaCapability.MAXIMIZABLE)) {
            boolean maximized = inArea && area.isMaximized() && area.maximizedPane() == this;
            glyph = maximized ? "restore" : "maximize";
            tooltip = maximized ? "Tab.restoreWindow.tooltip" : "Tab.maximize.tooltip";
            shown = inArea && !getTabs().isEmpty();
        } else {
            glyph = "maximize";
            tooltip = "Tab.maximize.tooltip";
            shown = false;
        }
        if (placeholder != null) {
            placeholder.setVisible(getTabs().isEmpty());
        }
        if (headerButton.getGraphic() instanceof Region icon) {
            icon.getStyleClass().removeAll("minimize", "maximize", "restore");
            icon.getStyleClass().add(glyph);
        }
        Tooltip tip = headerButton.getTooltip();
        if (tip != null) {
            tip.setText(NbBundle.getMessage(NbfxTabPane.class, tooltip));
        }
        pseudoClassStateChanged(HEADER_CONTROL, shown);
        headerButton.setVisible(shown);
    }

    /** Refreshes every pane's header button, after a pane was maximized or restored. */
    static void refreshHeaderButtons() {
        for (TabPane pane : TAB_PANES) {
            if (pane instanceof NbfxTabPane nbfx) {
                nbfx.updateHeaderButton();
            }
        }
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        // The skin is there by now, and the content of the selected tab where it shows it.
        watchContent();
        if (placeholder != null && placeholder.isVisible()) {
            placeholder.resizeRelocate(0, 0, getWidth(), getHeight());
            placeholder.toFront();
        }
        if (headerButton.isVisible()) {
            double x = getWidth() - snappedRightInset() - HEADER_BUTTON_SIZE - 4;
            double y = snappedTopInset() + (TAB_HEADER_HEIGHT - HEADER_BUTTON_SIZE) / 2;
            headerButton.resizeRelocate(snapPositionX(x), snapPositionY(y), HEADER_BUTTON_SIZE, HEADER_BUTTON_SIZE);
        }
    }

    /** Whether a tab header is being dragged right now (between drag-detected and drag-done). */
    static boolean isTabDragInProgress() {
        return tabDragInProgress;
    }

    /** Whether {@code pane} is minimized to a sliding side of the main window. */
    static boolean isMinimized(TabPane pane) {
        SlidingArea slides = Docking.slides();
        return slides != null && slides.isMinimized(pane);
    }

    /** Returns an optional with the {@code tab} that holds the {@code fileObject}, or empty if not found. */
    public static Optional<Tab> findTab(FileObject fileObject) {
        for (TabPane tabPane : TAB_PANES) {
            for (Tab tab : tabPane.getTabs()) {
                if (Objects.requireNonNull(fileObject).equals(tab.getUserData())) {
                    return Optional.of(tab);
                }
            }
        }
        return Optional.empty();
    }

    /** The tab of {@code document} in any pane (main or detached), or empty if it is not open. */
    public static Optional<Tab> findTab(EditorDocument document) {
        for (TabPane tabPane : TAB_PANES) {
            for (Tab tab : tabPane.getTabs()) {
                if (documentOf(tab) == document || standsIn(tab, document)) {
                    return Optional.of(tab);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Whether {@code document} is what stands for the document of {@code tab} while one of its
     * elements other than the Source is shown ({@link MultiViewTab}): the active document then.
     */
    private static boolean standsIn(Tab tab, EditorDocument document) {
        MultiViewTab elements = MultiViewTab.of(tab);
        return elements != null && elements.standsFor(document);
    }

    /**
     * The pane a newly opened editor joins: the pane of the active document, so files keep opening
     * where the user is editing (as in NetBeans, where a file opens in the active editor mode);
     * failing that, {@code mainPane} - unless it is hidden for being empty, in which case the first
     * docked pane holding an editor, so the editors are not split over a reappearing pane.
     */
    public static TabPane editorHome(TabPane mainPane, EditorContext context) {
        return editorHome(mainPane, context, false);
    }

    /**
     * Where an editor docks back into the main window from a detached one: as {@link #editorHome},
     * but never a detached pane - the active document is the very tab being docked, and its pane is
     * where it is leaving.
     */
    public static TabPane editorDockHome(TabPane mainPane, EditorContext context) {
        return editorHome(mainPane, context, true);
    }

    private static TabPane editorHome(TabPane mainPane, EditorContext context, boolean dockedOnly) {
        EditorDocument active = context == null ? null : context.getActiveDocument();
        if (active != null) {
            Optional<Tab> tab = findTab(active);
            TabPane pane = tab.map(Tab::getTabPane).orElse(null);
            // A minimized pane, the panel its tab slides in to, or a pane set aside by a maximized
            // one is no place to open files in: as in NetBeans, they go to the editor area showing.
            DockArea<TabPane> area = Docking.area();
            boolean showing = roleOf(pane) == PaneRole.DETACHED ? !dockedOnly : area == null || area.contains(pane);
            if (pane != null && TAB_PANES.contains(pane) && !isMinimized(pane) && roleOf(pane) != PaneRole.SLIDE
                    && showing) {
                return pane;
            }
        }
        DockArea<TabPane> area = Docking.area();
        if (area != null && !area.contains(mainPane)) {
            for (TabPane pane : area.leaves()) {
                if (roleOf(pane) == PaneRole.DOCKED && !documentsOf(pane).isEmpty()) {
                    return pane;
                }
            }
        }
        return mainPane;
    }

    /**
     * Selects the given {@code tab}, moves its window to the front and focuses its content. The
     * focus is requested explicitly: when the tab is already the selected one of its pane (a file
     * reopened from the navigator while it shows in another pane), selecting it fires no selection
     * change, so nothing else would move the caret there. A tab of a minimized pane slides in.
     */
    public static void selectTabAndMoveToFront(Tab tab) {
        if (tab == null) {
            return;
        }
        if (Platform.isFxApplicationThread()) {
            selectTabAndMoveToFrontNow(tab);
        } else {
            Platform.runLater(() -> selectTabAndMoveToFrontNow(tab));
        }
    }

    private static void selectTabAndMoveToFrontNow(Tab tab) {
        if (tab.getTabPane() == null) {
            return;
        }
        selectTabAndMoveToFront(tab.getTabPane(), tab);
        focusDocument(tab);
    }

    /** Selects a tab after a non-activating move without publishing focus or active-component changes. */
    static void selectTabWithoutActivation(Tab tab) {
        TabPane pane = tab == null ? null : tab.getTabPane();
        if (pane == null) {
            return;
        }
        boolean suppressed = activationSuppressed(pane);
        pane.getProperties().put(ACTIVATION_SUPPRESSED, Boolean.TRUE);
        try {
            pane.getSelectionModel().select(tab);
        } finally {
            restoreActivationSuppression(pane, suppressed);
        }
    }

    /** The title shown in {@code tab}'s header: its label graphic's text, or its plain text. */
    public static String titleOf(Tab tab) {
        return tab.getGraphic() instanceof Label label ? label.getText() : tab.getText();
    }

    /** Associates an {@link EditorDocument} with a {@code tab}. */
    public static void setDocument(Tab tab, EditorDocument document) {
        tab.getProperties().put(DOCUMENT_KEY, document);
    }

    /** Returns the {@link EditorDocument} associated with {@code tab}, or {@code null} if none. */
    public static EditorDocument documentOf(Tab tab) {
        return tab == null ? null : (EditorDocument) tab.getProperties().get(DOCUMENT_KEY);
    }

    /**
     * The document of {@code tab} that is (or last was) focused: the second half of a split editor
     * while that half is focused, else the tab's own document; {@code null} for a tab without one.
     * For a tab that shows an element other than its Source, what stands for its document then:
     * the editor is out of sight, and is not what is acted on.
     */
    public static EditorDocument focusedDocumentOf(Tab tab) {
        MultiViewTab elements = MultiViewTab.of(tab);
        EditorDocument standIn = elements == null ? null : elements.elementDocument();
        return standIn != null ? standIn : EditorSplit.focusedDocumentOf(tab);
    }

    /**
     * The element {@code tab} shows has changed: when the tab is the active component, it is
     * published again, as the tab with that element.
     */
    static void elementSelected(Tab tab) {
        TabPane pane = tab.getTabPane();
        if (pane != null && pane == componentPane && pane.getSelectionModel().getSelectedItem() == tab) {
            notifyActiveTabChanged();
            notifyActivePaneChanged(pane);
        }
    }

    /** Associates a stable view provider id with {@code tab} (for order/selection persistence). */
    public static void setViewId(Tab tab, String id) {
        tab.getProperties().put(VIEW_ID_KEY, id);
    }

    /** Returns the view provider id associated with {@code tab}, or {@code null} if none. */
    public static String viewId(Tab tab) {
        return tab == null ? null : (String) tab.getProperties().get(VIEW_ID_KEY);
    }

    /** Requests focus on {@code tabPane}'s selected tab content (editor caret or tree), if any. */
    public static void focusSelectedTab(TabPane tabPane) {
        if (tabPane != null) {
            focusDocument(tabPane.getSelectionModel().getSelectedItem());
        }
    }

    /**
     * Restores the default docking layout: moves every tab out of the detached windows and the docked
     * panes back into its home pane - {@code homeOf} decides which - which empties and closes the
     * detached windows, and removes the docked panes, via the existing pane listeners.
     *
     * @param homeOf the pane each tab belongs in by default; a tab it maps to {@code null} is left alone
     */
    public static void redockAll(Function<Tab, TabPane> homeOf) {
        for (TabPane pane : List.copyOf(TAB_PANES)) {
            if (roleOf(pane).isPermanent()) {
                continue;
            }
            for (Tab tab : List.copyOf(pane.getTabs())) {
                TabPane home = homeOf.apply(tab);
                if (home != null) {
                    pane.getTabs().remove(tab);
                    attachTab(home, tab);
                }
            }
        }
    }

    /** Adds {@code tab} to {@code tabPane} (at the end) and sets its drag handlers up. */
    public static void attachTab(TabPane tabPane, Tab tab) {
        attachTabAtIndex(tabPane, tab, -1);
    }

    /** Adds {@code tab} to {@code tabPane} at {@code index}, selects it and makes it draggable. */
    public static void attachTabAt(TabPane tabPane, Tab tab, int index) {
        attachTabAtIndex(tabPane, tab, Math.clamp(index, 0, tabPane.getTabs().size()));
    }

    /**
     * Handles a modifier click on an editor tab's close button, invoked from its close-request handler:
     * Shift closes all documents, Alt/Option closes the other documents. Returns {@code true} (having
     * consumed {@code event} to cancel the single-tab close) when a modifier action was taken.
     */
    public static boolean handleEditorCloseModifiers(javafx.event.Event event, EditorDocument document) {
        if (lastPressShift) {
            event.consume();
            DocumentCloser.closeAllDocuments();
            return true;
        }
        if (lastPressAlt) {
            event.consume();
            DocumentCloser.closeOtherDocuments(document);
            return true;
        }
        return false;
    }

    /**
     * Installs {@code text} as the tooltip of {@code tab}'s close button. The button is a skin node
     * built lazily once the tab's header is shown, so installation waits until the tab's graphic is
     * attached to a scene and then retries over a few pulses until the button node exists.
     */
    public static void installCloseButtonTooltip(Tab tab, String text) {
        Node graphic = tab.getGraphic();
        if (graphic == null) {
            return;
        }
        if (graphic.getScene() != null) {
            doInstallCloseButtonTooltip(tab, text);
        }
        // The tab may not be in a scene yet (created before its pane is shown), and its graphic
        // re-enters a scene whenever the tab is moved to another window; (re)install each time.
        graphic.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                doInstallCloseButtonTooltip(tab, text);
            }
        });
    }

    /**
     * Installs {@code text} as the tooltip of {@code tab}'s label (graphic) only, so it does not
     * cover the close button, which carries its own tooltip.
     */
    public static void installTabLabelTooltip(Tab tab, String text) {
        Node graphic = tab.getGraphic();
        if (graphic != null) {
            Tooltip.install(graphic, new Tooltip(text));
        }
    }

    private static void doInstallCloseButtonTooltip(Tab tab, String text) {
        Node button = closeButtonFor(tab);
        if (button != null) {
            Tooltip.install(button, new Tooltip(text));
            return;
        }
        if (tab.getGraphic() == null || tab.getGraphic().getScene() == null) {
            return;
        }
        Platform.runLater(() -> doInstallCloseButtonTooltip(tab, text));
    }

    /** Finds the {@code .tab-close-button} node belonging to {@code tab}'s header, or {@code null}. */
    private static Node closeButtonFor(Tab tab) {
        Node graphic = tab.getGraphic();
        if (graphic == null) {
            return null;
        }
        for (Node n = graphic.getParent(); n != null; n = n.getParent()) {
            if (n.getStyleClass().contains("tab")) {
                return n.lookup(".tab-close-button");
            }
        }
        return null;
    }

    /**
     * Closes every editor tab in every pane (main and detached), leaving navigator (non-editor)
     * tabs in place. Removing the tabs unregisters their documents and lets detached windows close
     * once emptied, via the existing pane listeners.
     */
    public static void closeAllTabs() {
        closeTabs(document -> true);
    }

    /**
     * Closes the editor tabs whose document matches {@code filter}, in every pane (main and
     * detached), leaving navigator (non-editor) tabs in place. Removing the tabs unregisters their
     * documents and lets detached windows close once emptied, via the existing pane listeners.
     */
    public static void closeTabs(Predicate<EditorDocument> filter) {
        // Known as being closed from now on: a document opened again before they are gone is
        // given a tab of its own, not one that is about to go.
        List<Tab> closing = new ArrayList<>();
        for (TabPane tabPane : TAB_PANES) {
            for (Tab tab : tabPane.getTabs()) {
                EditorDocument document = documentOf(tab);
                if (document != null && filter.test(document)) {
                    closing.add(tab);
                }
            }
        }
        CLOSING.addAll(closing);
        Platform.runLater(() -> {
            try {
                for (TabPane tabPane : List.copyOf(TAB_PANES)) {
                    tabPane.getTabs().removeIf(tab -> {
                        EditorDocument document = documentOf(tab);
                        return closing.contains(tab) || document != null && filter.test(document);
                    });
                }
            } finally {
                CLOSING.removeAll(closing);
            }
        });
    }

    /** Every open editor document, in pane and tab order. */
    public static List<EditorDocument> allDocuments() {
        List<EditorDocument> documents = new ArrayList<>();
        for (TabPane tabPane : TAB_PANES) {
            documents.addAll(documentsOf(tabPane));
        }
        return documents;
    }

    /**
     * Closes a single {@code tab} by removing it from its pane. The pane listeners then unregister
     * its document and close the owning detached window if it becomes empty.
     */
    public static void closeTab(Tab tab) {
        CLOSING.add(tab);
        Platform.runLater(() -> {
            try {
                TabPane pane = tab.getTabPane();
                if (pane != null) {
                    pane.getTabs().remove(tab);
                }
            } finally {
                CLOSING.remove(tab);
            }
        });
    }

    /** Returns an optional with the dragged tab encoded in {@code db}, or empty if none/unknown. */
    static Optional<Tab> draggedTab(Dragboard db) {
        if (db == null || !db.hasContent(TAB_DATA_FORMAT)) {
            return Optional.empty();
        }
        return Optional.of(DRAG_REGISTRY.get((String) db.getContent(TAB_DATA_FORMAT)));
    }

    private static void wireEditorContext(TabPane tabPane) {
        // The sliding panel's pane does not activate or focus what it shows on selection: a tab
        // hovered in from a sliding side is only looked at, and is activated by being clicked in
        // (the focus tracking below). Its tabs are still unregistered when closed.
        if (roleOf(tabPane) != PaneRole.SLIDE) {
            wireSelectionAndFocus(tabPane);
        }
        // Unregister documents whose tab has been closed (removed from every pane).
        tabPane.getTabs().addListener((ListChangeListener<Tab>) change -> {
            while (change.next()) {
                if (change.wasRemoved()) {
                    List<Tab> removed = List.copyOf(change.getRemoved());
                    // Defer: a move/reorder removes then re-adds the tab within the same pulse.
                    Platform.runLater(() -> removed.forEach(NbfxTabPane::unregisterIfClosed));
                }
            }
            if (tabPane instanceof NbfxTabPane nbfx) {
                nbfx.captureFocusWhenEmptied();
            }
        });
    }

    private static void wireSelectionAndFocus(TabPane tabPane) {
        // The active component (and, for an editor, the active document) is published by the shell
        // from the focused pane's selected tab; a navigator tab keeps the last editor active.
        tabPane.getSelectionModel().selectedItemProperty().addListener((obs, oldTab, selectedTab) -> {
            if (activationSuppressed(tabPane)
                    || Boolean.TRUE.equals(tabPane.getProperties().get(CLOSING_PANE))) {
                return;
            }
            setComponentPane(tabPane);
            notifyActiveTabChanged();
            notifyActivePaneChanged(tabPane);
            focusDocument(selectedTab);
        });
        tabPane.focusedProperty().subscribe(focused -> {
            if (Boolean.TRUE.equals(focused) && !activationSuppressed(tabPane)) {
                Tab selectedTab = tabPane.getSelectionModel().getSelectedItem();
                setComponentPane(tabPane);
                focusDocument(selectedTab, true);
            }
        });
        // Also follow window focus: selecting the already-selected tab fires no selection event,
        // so without this the active document would go stale when switching between windows.
        tabPane.sceneProperty()
                .flatMap(Scene::windowProperty)
                .flatMap(Window::focusedProperty)
                .subscribe(focused -> {
                    // Every pane of the window gets this callback: only one of them speaks for
                    // it. Each saying that it is the active one, the last that subscribed would
                    // be, wherever the keyboard is, and the Window menu would check its view.
                    if (Boolean.TRUE.equals(focused) && !activationSuppressed(tabPane)
                            && speaksForItsWindow(tabPane)) {
                        Tab selectedTab = tabPane.getSelectionModel().getSelectedItem();
                        setComponentPane(tabPane);
                        notifyActiveTabChanged();
                        notifyActivePaneChanged(tabPane);
                        // The keyboard is given back where the window has it. A scene keeps its
                        // focus owner while its window is not focused, and that owner may have
                        // been asked for meanwhile: a view chosen from the menu bar of macOS,
                        // which takes the focus from the window for a moment. The pane that had
                        // the keyboard before is not to take it back then. Nor is a pane to take
                        // it from what is in none of them: a field of a tool bar.
                        Scene scene = tabPane.getScene();
                        if (!revealInProgress() && (holdsFocusOwner(tabPane) || scene.getFocusOwner() == null)) {
                            focusDocument(selectedTab, scene.getFocusOwner() != null);
                        }
                    }
                });
    }

    /**
     * Whether {@code tabPane} is the pane that says what is active in its window when that is
     * focused again: the one that holds its focus owner; with the keyboard in none of them, the
     * last of this window that had it; and the first of them when none had.
     */
    private static boolean speaksForItsWindow(TabPane tabPane) {
        Scene scene = tabPane.getScene();
        if (scene == null) {
            return false;
        }
        TabPane first = null;
        for (TabPane pane : TAB_PANES) {
            if (pane.getScene() != scene) {
                continue;
            }
            if (holdsFocusOwner(pane)) {
                return pane == tabPane;
            }
            if (first == null) {
                first = pane;
            }
        }
        Object last = scene.getProperties().get(LAST_FOCUSED_KEY);
        if (last instanceof TabPane pane && pane.getScene() == scene && TAB_PANES.contains(pane)) {
            return pane == tabPane;
        }
        return first == tabPane;

    }

    private static boolean activationSuppressed(TabPane pane) {
        return Boolean.TRUE.equals(pane.getProperties().get(ACTIVATION_SUPPRESSED));
    }

    static void setActiveDocument(EditorDocument document) {
        EditorContext context = editorContext();
        if (context != null) {
            context.setActiveDocument(document);
        }
    }

    /**
     * Registers a listener invoked when any pane's selected tab changes - a view or an editor
     * becoming the active component - so the shell can publish the active component to the global
     * action context, in this window or a detached one.
     *
     * @param listener the listener to add
     */
    public static void addActiveTabListener(Runnable listener) {
        if (listener != null) {
            ACTIVE_TAB_LISTENERS.add(listener);
        }
    }

    /**
     * Registers a listener invoked with the pane whose selection/focus changed. The shell uses this to
     * publish that pane's selected tab as the active component without resolving {@link #focusedPane()}
     * too early (a tab selection fires before focus enters the new pane).
     *
     * @param listener the listener to add
     */
    public static void addActivePaneListener(Consumer<TabPane> listener) {
        if (listener != null) {
            ACTIVE_PANE_LISTENERS.add(listener);
        }
    }

    /**
     * Removes a listener added with {@link #addActivePaneListener(Consumer)}.
     *
     * @param listener the listener to remove
     * @since 1.7
     */
    public static void removeActivePaneListener(Consumer<TabPane> listener) {
        if (listener != null) {
            ACTIVE_PANE_LISTENERS.remove(listener);
        }
    }

    /** The pane whose selected tab is currently the active component, or {@code null}. */
    static TabPane componentPane() {
        return componentPane;
    }

    private static boolean setComponentPane(TabPane pane) {
        if (componentPane == pane) {
            return false;
        }
        componentPane = pane;
        return true;
    }

    /** Notifies the active-tab listeners; called after a pane's selection (or window focus) changed. */
    private static void notifyActiveTabChanged() {
        for (Runnable listener : List.copyOf(ACTIVE_TAB_LISTENERS)) {
            listener.run();
        }
    }

    private static void notifyActivePaneChanged(TabPane pane) {
        for (Consumer<TabPane> listener : List.copyOf(ACTIVE_PANE_LISTENERS)) {
            listener.accept(pane);
        }
    }

    /**
     * Registers a listener invoked when a view tab is attached, moved or closed - the set of open
     * views changed. The shell uses this to keep an open-view menu current.
     *
     * @param listener the listener to add
     * @since 1.7
     */
    public static void addViewTabsListener(Runnable listener) {
        if (listener != null) {
            VIEW_TABS_LISTENERS.add(listener);
        }
    }

    /**
     * Removes a listener added with {@link #addViewTabsListener(Runnable)}.
     *
     * @param listener the listener to remove
     * @since 1.7
     */
    public static void removeViewTabsListener(Runnable listener) {
        if (listener != null) {
            VIEW_TABS_LISTENERS.remove(listener);
        }
    }

    /** Registers a view open/close lifecycle; the shell binds its content manager here. */
    static void addViewLifecycle(ViewLifecycle lifecycle) {
        if (lifecycle != null) {
            VIEW_LIFECYCLES.add(lifecycle);
        }
    }

    /** Removes a lifecycle added with {@link #addViewLifecycle(ViewLifecycle)}. */
    static void removeViewLifecycle(ViewLifecycle lifecycle) {
        VIEW_LIFECYCLES.remove(lifecycle);
    }

    /** Publishes that a tab for {@code view} was created. */
    static void notifyViewOpened(ViewProvider view) {
        for (ViewLifecycle lifecycle : VIEW_LIFECYCLES) {
            lifecycle.viewOpened(view);
        }
    }

    /**
     * Publishes that the tab for {@code view} was closed for good.
     *
     * @return whether a lifecycle handled the close, so the caller can fall back to
     *         {@link ViewProvider#viewClosed()} when none did
     */
    private static boolean notifyViewClosed(ViewProvider view) {
        if (VIEW_LIFECYCLES.isEmpty()) {
            return false;
        }
        for (ViewLifecycle lifecycle : VIEW_LIFECYCLES) {
            lifecycle.viewClosed(view);
        }
        return true;
    }

    private static void notifyViewWindowClosed(ViewProvider view) {
        if (VIEW_LIFECYCLES.isEmpty()) {
            view.viewClosed();
            return;
        }
        for (ViewLifecycle lifecycle : VIEW_LIFECYCLES) {
            lifecycle.viewWindowClosed(view);
        }
    }

    /** Registers an editor open/close lifecycle; the shell binds its content manager here. */
    static void addEditorLifecycle(EditorLifecycle lifecycle) {
        if (lifecycle != null) {
            EDITOR_LIFECYCLES.add(lifecycle);
        }
    }

    /** Removes a lifecycle added with {@link #addEditorLifecycle(EditorLifecycle)}. */
    static void removeEditorLifecycle(EditorLifecycle lifecycle) {
        EDITOR_LIFECYCLES.remove(lifecycle);
    }

    /** Publishes that a tab for {@code document} was created. */
    static void notifyEditorOpened(EditorDocument document) {
        for (EditorLifecycle lifecycle : EDITOR_LIFECYCLES) {
            lifecycle.editorOpened(document);
        }
    }

    /**
     * Publishes that the tab for {@code document} was closed for good.
     *
     * @return whether a lifecycle handled the close, so the caller can fall back to
     *         {@link EditorContext#unregister(EditorDocument)} when none did
     */
    static boolean notifyEditorClosed(EditorDocument document) {
        if (EDITOR_LIFECYCLES.isEmpty()) {
            return false;
        }
        for (EditorLifecycle lifecycle : EDITOR_LIFECYCLES) {
            lifecycle.editorClosed(document);
        }
        return true;
    }

    /** Releases the content of a document whose window is gone; no reuse is possible. */
    static void releaseEditorContent(EditorDocument document) {
        if (EDITOR_LIFECYCLES.isEmpty()) {
            EditorContext context = editorContext();
            if (context != null) {
                context.unregister(document);
            }
            return;
        }
        for (EditorLifecycle lifecycle : EDITOR_LIFECYCLES) {
            lifecycle.editorWindowClosed(document);
        }
    }

    /** Notifies the view-tab listeners; called after a tab is attached, moved or closed. */
    private static void notifyViewTabsChanged() {
        for (Runnable listener : List.copyOf(VIEW_TABS_LISTENERS)) {
            listener.run();
        }
    }

    /**
     * Moves keyboard focus onto the selected tab's content so it is ready for input: an editor tab
     * focuses its caret via the {@link EditorDocument}; any other tab (e.g. a navigator tree) focuses
     * its content node directly. It is done in a later turn of the JavaFX thread, and of two that
     * are asked for, the last one has the keyboard.
     */
    public static void focusDocument(Tab tab) {
        focusDocument(tab, false);
    }

    /**
     * @param passedOn whether the pane of {@code tab} has the keyboard, and only passes it on to
     *        what it shows: not done when another has got it by the turn of this
     */
    private static void focusDocument(Tab tab, boolean passedOn) {
        if (tab == null) {
            return;
        }
        EditorDocument document = focusedDocumentOf(tab);
        if (document != null) {
            Platform.runLater(() -> {
                if (!passedOn || !keyboardIsElsewhere(tab.getTabPane())) {
                    document.requestFocus();
                }
            });
            return;
        }
        Node content = tab.getContent();
        if (content == null) {
            return;
        }
        TabPane pane = tab.getTabPane();
        if (content.isFocusTraversable()) {
            if (content.isFocusWithin()) {
                return;
            }
            Platform.runLater(() -> {
                if (!content.isFocusWithin() && !(passedOn && keyboardIsElsewhere(pane))) {
                    content.requestFocus();
                }
            });
        } else if (pane != null && !pane.isFocusWithin()) {
            // A view root is usually a plain layout container. The keyboard goes to what the
            // view shows - its tree, its table, its text - and not to the pane, with that one
            // Tab away; to the pane for a view that has nothing to take it. Only when focus is
            // outside the pane: queueing another request from the pane's own focus-gain listener
            // would let two panes steal focus from each other on every pulse.
            Platform.runLater(() -> {
                if (!pane.isFocusWithin() && !(passedOn && keyboardIsElsewhere(pane))) {
                    Node target = pane.getScene() == null ? null : keyboardTargetOf(content);
                    (target == null ? pane : target).requestFocus();
                }
            });
        }
    }

    /** Whether something in the window of {@code pane} has the keyboard, and nothing in the pane. */
    private static boolean keyboardIsElsewhere(TabPane pane) {
        Node owner = pane == null || pane.getScene() == null ? null : pane.getScene().getFocusOwner();
        return owner != null && !isWithin(owner, pane);
    }

    /**
     * What takes the keyboard in a view whose root does not: its first tree, table, list or text
     * area, which is what the view is for and what its keys act on; without one, the first thing
     * in it that takes the keyboard, a field or a button. {@code null} with nothing that does.
     */
    static Node keyboardTargetOf(Node content) {
        // What a control is made of is there once its skin is: before the first layout too.
        content.applyCss();
        Node[] found = new Node[2];
        findKeyboardTarget(content, found);
        return found[0] != null ? found[0] : found[1];
    }

    /** Depth first, in the order of the scene graph: {@code found[0]} the main one, {@code found[1]} the first of any. */
    private static void findKeyboardTarget(Node node, Node[] found) {
        if (found[0] != null || !node.isVisible() || node.isDisabled()) {
            return;
        }
        if (node.isFocusTraversable()) {
            if (node instanceof TreeView || node instanceof TableView || node instanceof TreeTableView
                    || node instanceof ListView || node instanceof TextArea) {
                found[0] = node;
                return;
            }
            if (found[1] == null) {
                found[1] = node;
            }
            // What is in a control is its own: the cells of a list, the field of a combo box.
            if (node instanceof Control) {
                return;
            }
        }
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                findKeyboardTarget(child, found);
            }
        }
    }

    private static void unregisterIfClosed(Tab tab) {
        if (isTabAttached(tab) || Boolean.TRUE.equals(tab.getProperties().get(TAB_CLOSED_KEY))) {
            return;
        }
        tab.getProperties().put(TAB_CLOSED_KEY, Boolean.TRUE);
        String viewId = viewId(tab);
        boolean notified = false;
        if (viewId != null) {
            for (ViewProvider view : Lookup.getDefault().lookupAll(ViewProvider.class)) {
                if (viewId.equals(view.getId())) {
                    closed(view);
                    notified = true;
                }
            }
        }
        if (!notified && tab.getProperties().get(VIEW_PROVIDER_KEY) instanceof ViewProvider dynamic) {
            closed(dynamic);
        }
        EditorSplit.dispose(tab);
        // The elements of the tab are closed before its document is let go of: they are views of it.
        MultiViewTab.dispose(tab);
        EditorDocument document = documentOf(tab);
        if (document != null && !notifyEditorClosed(document)) {
            EditorContext context = editorContext();
            // Not one that is shown again by now, or about to be: a document that keeps one tab
            // for what it shows is opened again with the tab it had just closed, and letting go
            // of it here would dispose of what that tab then shows.
            if (context != null && !isShown(document) && !ARRIVING.contains(document)) {
                context.unregister(document);
            }
        }
    }

    /**
     * The documents that are on their way to a tab of a pane: asked to be opened, and attached
     * in a later step. Kept here, with the panes and their tabs, which are of the whole
     * application: whoever opens a document, the tab it had is let go of here. FX thread.
     */
    private static final Set<EditorDocument> ARRIVING = Collections.newSetFromMap(new IdentityHashMap<>());

    /**
     * Tells that {@code document} is on its way to a tab, or that it is there, or will not be.
     * While it is on its way, the tab it had before, closed meanwhile, does not take it along.
     *
     * @return whether that changed what is known: {@code false} for one told as on its way
     *         that was so already, by whoever told it first
     */
    static boolean arriving(EditorDocument document, boolean onItsWay) {
        return onItsWay ? ARRIVING.add(document) : ARRIVING.remove(document);
    }

    /** Whether the document still has a tab, or is about to get one back. */
    static boolean isShownOrArriving(EditorDocument document) {
        return isShown(document) || ARRIVING.contains(document);
    }

    /**
     * The tabs that were asked to be closed and are taken out of their pane in a later step:
     * still in it until then, and no longer where their document is to be shown.
     */
    private static final Set<Tab> CLOSING = Collections.newSetFromMap(new IdentityHashMap<>());

    /** Whether {@code tab} was asked to be closed, and is still in its pane until the step that takes it out. */
    static boolean isClosing(Tab tab) {
        return CLOSING.contains(tab);
    }

    /** Whether a tab that is in a pane shows {@code document}. */
    private static boolean isShown(EditorDocument document) {
        for (TabPane tabPane : TAB_PANES) {
            for (Tab tab : tabPane.getTabs()) {
                if (documentOf(tab) == document) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Publishes a view close through the bound lifecycle, or closes the view directly if none. */
    private static void closed(ViewProvider view) {
        if (!notifyViewClosed(view)) {
            view.viewClosed();
        }
    }

    private static boolean isTabAttached(Tab tab) {
        for (TabPane tabPane : TAB_PANES) {
            if (tabPane.getTabs().contains(tab)) {
                return true;
            }
        }
        return false;
    }

    private static EditorContext editorContext() {
        return Lookup.getDefault().lookup(EditorContext.class);
    }

    /**
     * Tab-drag handlers are event <em>filters</em>: the pane's content (an editor accepting text
     * drops, a tree accepting files) must not swallow the gesture, since the split zones lie over it.
     */
    private static void addTabPaneDragHandlers(TabPane tabPane) {
        addFileDropHandlers(tabPane);
        tabPane.addEventFilter(DragEvent.DRAG_OVER, e -> {
            draggedTab(e.getDragboard()).ifPresent(dragged -> {
                e.acceptTransferModes(TransferMode.MOVE);
                DropTarget target = dropTargetOf(tabPane, dragged, e);
                if (target == null) {
                    TabDropIndicator.show(tabPane, e.getX(), dragged);
                } else {
                    TabDropIndicator.showSplit(tabPane, target);
                }
                e.consume();
            });
        });
        tabPane.setOnDragExited(e -> {
            TabDropIndicator.hide(tabPane);
            e.consume();
        });
        tabPane.addEventFilter(DragEvent.DRAG_DROPPED, e -> {
            boolean success = draggedTab(e.getDragboard()).map(dragged -> {
                DropTarget<TabPane> target = dropTargetOf(tabPane, dragged, e);
                int dropIndex = target == null ? TabDropIndicator.getDropIndex(tabPane, e.getX()) : -1;
                boolean applied = applyTabDrop(tabPane, dragged, target, dropIndex);
                if (applied) {
                    Docking.logLayout(target == null ? "dropping a tab on a pane" : "dropping a tab on a dock edge");
                }
                return applied;
            }).orElse(false);
            e.setDropCompleted(success);
            TabDropIndicator.hide(tabPane);
            e.consume();
        });
    }

    /**
     * Where {@code event} would dock {@code dragged} in a new pane next to {@code tabPane} or along
     * the dock area (see {@link DockArea#dropTargetAt}), or {@code null} where it would join the
     * pane's tabs: everywhere on a detached pane, which is not split, and for a pane's only tab dragged
     * within its own pane, which has nowhere new to go.
     */
    private static DropTarget<TabPane> dropTargetOf(TabPane tabPane, Tab dragged, DragEvent event) {
        DockArea<TabPane> area = Docking.area();
        if (area == null || !area.contains(tabPane)
                || (dragged.getTabPane() == tabPane && tabPane.getTabs().size() == 1)) {
            return null;
        }
        return area.dropTargetAt(tabPane, event.getSceneX(), event.getSceneY());
    }

    /**
     * Docks {@code tab} at {@code target} in the application's area, moving it out of the pane that
     * holds it into a new pane - or, when it is the only tab of a pane of the area, moving that pane
     * itself there, so a permanent pane keeps its place in the tree (rather than hiding while a
     * docked pane takes over) and a docked one is not rebuilt.
     *
     * @return the pane now holding the tab
     */
    static TabPane dock(Tab tab, DropTarget<TabPane> target) {
        DockArea<TabPane> area = Docking.area();
        area.hideDropLine();
        TabPane source = tab.getTabPane();
        if (source != null && area.contains(source) && source.getTabs().size() == 1) {
            area.relocate(source, target);
            return source;
        }
        if (source != null) {
            source.getTabs().remove(tab);
        }
        TabPane created = area.split(target);
        moveTab(created, tab, 0);
        return created;
    }

    /**
     * Accepts files dropped on {@code tabPane} - dragged from a navigator tree or from outside the
     * application - and opens them in an editor tab, as a double-click or Open would.
     * <p>
     * These are event <em>filters</em>, so the whole pane is a drop target (tab headers, the empty
     * header area and the editor content alike) and the editor cannot swallow the gesture first.
     * Drops aimed at a node handling files itself (a navigator tree, which imports them into the
     * folder they land on) are left alone.
     */
    private static void addFileDropHandlers(TabPane tabPane) {
        tabPane.addEventFilter(DragEvent.DRAG_OVER, e -> {
            DropRoute routed = tryRouteExternalDrop(tabPane, e);
            if (routed.resolved() != null) {
                e.acceptTransferModes(toFxTransferMode(routed.resolved().decision().effect()));
                showRoutedDropHighlight(tabPane, routed.resolved());
                e.consume();
                return;
            }
            if (openableFilesOf(e, tabPane).isEmpty()) {
                return;
            }
            e.acceptTransferModes(TransferMode.COPY);
            TabDropIndicator.showHighlight(tabPane);
            e.consume();
        });
        tabPane.addEventFilter(DragEvent.DRAG_EXITED_TARGET, e -> {
            // DRAG_EXITED never reaches the pane (its skin's children are the picked targets), and
            // this fires whenever the gesture leaves one of them - including when it ends. The next
            // DRAG_OVER, delivered in the same pulse while the gesture is still over the pane,
            // highlights it again, so moving across the pane does not flicker.
            Dragboard db = e.getDragboard();
            if (!draggedTab(db).isPresent()
                    && (FileDragAndDrop.hasFiles(db) || db.hasUrl() || db.hasString()
                        || e.getGestureSource() instanceof Node)) {
                TabDropIndicator.hide(tabPane);
            }
        });
        tabPane.addEventFilter(DragEvent.DRAG_DROPPED, e -> {
            DropRoute routed = tryRouteExternalDrop(tabPane, e);
            if (routed.resolved() != null) {
                DropRouter.ResolvedDrop drop = routed.resolved();
                drop.handler().perform(drop.request(), drop.decision());
                DropAccessibility.accepted(tabPane);
                TabDropIndicator.hide(tabPane);
                e.setDropCompleted(true);
                e.consume();
                return;
            }
            List<FileObject> files = openableFilesOf(e, tabPane);
            if (files.isEmpty()) {
                if (routed.external()) {
                    DropAccessibility.rejected(tabPane, routed.rejection().reasonKey());
                }
                return;
            }
            ContentManager contentManager = Lookup.getDefault().lookup(ContentManager.class);
            if (contentManager != null) {
                files.forEach(file -> openFileInto(tabPane, file, contentManager));
                DropAccessibility.accepted(tabPane);
            } else {
                DropAccessibility.rejected(tabPane, "drop.open.failed");
            }
            TabDropIndicator.hide(tabPane);
            e.setDropCompleted(contentManager != null);
            e.consume();
        });
    }

    static record DropRoute(DropRouter.ResolvedDrop resolved, DropDecision rejection, boolean external) {
    }

    private static DropRoute tryRouteExternalDrop(TabPane tabPane, DragEvent event) {
        return routeExternalDrop(tabPane, ExternalDrop.from(tabPane, event), DropRouter.discover());
    }

    static DropRoute routeExternalDrop(TabPane tabPane, ExternalDrop drop, List<DropHandler> handlers) {
        if (drop.withinDropTarget() || drop.tabDrag()) {
            return new DropRoute(null, null, false);
        }
        List<org.netbeans.api.nbfx.content.DropTarget> targets = dropTargetsFor(tabPane, drop.pickedNode());
        if (targets.isEmpty()) {
            return new DropRoute(null, DropDecision.reject("drop.no-handler"), drop.hasPayload());
        }
        javafx.geometry.Point2D location = drop.location();
        org.netbeans.api.nbfx.content.TransferMode requested = org.netbeans.api.nbfx.content.TransferMode.COPY;
        if (handlers == null || handlers.isEmpty()) {
            return new DropRoute(null, DropDecision.reject("drop.no-handler"), drop.hasPayload());
        }
        DropDecision firstRejection = null;
        boolean attempted = false;
        if (!drop.files().isEmpty()) {
            attempted = true;
            DropRouter.Resolution resolution = DropRouter.resolveDetailed(
                    transferSource(TransferKind.FILES, Lookups.fixed(drop.files().toArray(new Object[0]))),
                    targets, location, requested, Lookup.EMPTY, handlers);
            if (resolution.accepted()) {
                return new DropRoute(resolution.resolved(), null, true);
            }
            firstRejection = resolution.rejection();
        }
        if (drop.url() != null && !drop.url().isBlank()) {
            attempted = true;
            DropRouter.Resolution resolution = DropRouter.resolveDetailed(
                    transferSource(TransferKind.URIS, Lookups.fixed(drop.url())),
                    targets, location, requested, Lookup.EMPTY, handlers);
            if (resolution.accepted()) {
                return new DropRoute(resolution.resolved(), null, true);
            }
            if (firstRejection == null) {
                firstRejection = resolution.rejection();
            }
        }
        if (drop.text() != null && !drop.text().isEmpty()) {
            attempted = true;
            DropRouter.Resolution resolution = DropRouter.resolveDetailed(
                    transferSource(TransferKind.TEXT, Lookups.fixed(drop.text())),
                    targets, location, requested, Lookup.EMPTY, handlers);
            if (resolution.accepted()) {
                return new DropRoute(resolution.resolved(), null, true);
            }
            if (firstRejection == null) {
                firstRejection = resolution.rejection();
            }
        }
        if (drop.gestureSource() != null && !drop.tabDrag()) {
            attempted = true;
            java.util.List<Object> payload = new java.util.ArrayList<>();
            payload.add(drop.gestureSource());
            if (drop.url() != null && !drop.url().isBlank()) {
                payload.add(drop.url());
            }
            if (drop.text() != null && !drop.text().isEmpty()) {
                payload.add(drop.text());
            }
            DropRouter.Resolution resolution = DropRouter.resolveDetailed(
                    transferSource(TransferKind.NODES, Lookups.fixed(payload.toArray(new Object[0]))),
                    targets, location, requested, Lookup.EMPTY, handlers);
            if (resolution.accepted()) {
                return new DropRoute(resolution.resolved(), null, true);
            }
            if (firstRejection == null) {
                firstRejection = resolution.rejection();
            }
        }
        return new DropRoute(null, firstRejection == null
                ? DropDecision.reject("drop.no-handler") : firstRejection, attempted);
    }

    private static void showRoutedDropHighlight(TabPane tabPane, DropRouter.ResolvedDrop routed) {
        if (routed.request().target().kind().equals(DropTargetKind.CONTENT) && tabPane instanceof NbfxTabPane nbfx) {
            String contentId = routed.request().target().id();
            for (Tab tab : nbfx.getTabs()) {
                if (tab.getStyleClass().contains(TabDropIndicator.PLACEHOLDER_TAB_CLASS)) {
                    continue;
                }
                Optional<org.netbeans.api.nbfx.content.ContentId> id = contentIdForTab(tab);
                if (id.isPresent() && id.get().value().equals(contentId)) {
                    TabDropIndicator.showContentTarget(tabPane, tab);
                    return;
                }
            }
        }
        TabDropIndicator.showHighlight(tabPane);
    }

    private static TransferSource transferSource(TransferKind kind, Lookup data) {
        return new TransferSource() {
            @Override
            public TransferKind kind() {
                return kind;
            }

            @Override
            public Lookup data() {
                return data;
            }
        };
    }

    private static List<org.netbeans.api.nbfx.content.DropTarget> dropTargetsFor(TabPane tabPane, Node pickedNode) {
        if (!(tabPane instanceof NbfxTabPane nbfx)) {
            return List.of();
        }
        List<org.netbeans.api.nbfx.content.DropTarget> targets = new ArrayList<>();
        tabAt(nbfx, pickedNode).flatMap(NbfxTabPane::contentIdForTab).ifPresent(id ->
                targets.add(new org.netbeans.api.nbfx.content.DropTarget(DropTargetKind.CONTENT, id.value())));
        targets.add(new org.netbeans.api.nbfx.content.DropTarget(DropTargetKind.GROUP, nbfx.groupId().value()));
        targets.add(new org.netbeans.api.nbfx.content.DropTarget(DropTargetKind.AREA, nbfx.role().name()));
        return List.copyOf(targets);
    }

    private static Optional<Tab> tabAt(NbfxTabPane tabPane, Node picked) {
        return TabDropIndicator.tabAt(tabPane, picked);
    }

    static Optional<org.netbeans.api.nbfx.content.ContentId> contentIdForTab(Tab tab) {
        String viewId = viewId(tab);
        if (viewId != null && !viewId.isBlank()) {
            return Optional.of(org.netbeans.api.nbfx.views.ViewContent.contentId(viewId));
        }
        EditorDocument doc = documentOf(tab);
        // EditorContent owns the stable per-document identity. Do not resolve it through the global
        // lookup: the shell's content manager is per-shell and is not published there.
        return doc == null ? Optional.empty() : Optional.of(new EditorContent(doc).id());
    }

    private static TransferMode[] toFxTransferMode(org.netbeans.api.nbfx.content.TransferMode mode) {
        if (mode == org.netbeans.api.nbfx.content.TransferMode.MOVE) {
            return new TransferMode[]{TransferMode.MOVE};
        }
        if (mode == org.netbeans.api.nbfx.content.TransferMode.LINK) {
            return new TransferMode[]{TransferMode.LINK};
        }
        return new TransferMode[]{TransferMode.COPY};
    }

    /**
     * Opens {@code file} in {@code tabPane}: a file already open anywhere is simply revealed, while
     * a newly opened one - which {@link ContentManager} always adds to the main pane - is moved into
     * the pane it was dropped on, once its tab has been created (on a later pulse).
     */
    private static void openFileInto(TabPane tabPane, FileObject file, ContentManager contentManager) {
        boolean open = findTab(file).isPresent();
        contentManager.openFile(file, null);
        if (open) {
            return;
        }
        Platform.runLater(() -> findTab(file).ifPresent(tab -> {
            if (tab.getTabPane() != tabPane) {
              moveTab(tabPane, tab, tabPane.getTabs().size());
                selectTabAndMoveToFront(tabPane, tab);
            }
        }));
    }

    /**
     * The files carried by {@code event} that can be opened in an editor, or an empty list when it
     * carries none, when none of them is openable (a folder or a binary file), or when the drop is
     * aimed at a node that handles files itself. The pane keeps the last resolution, since it asks
     * for it on every drag-over event.
     */
    private static List<FileObject> openableFilesOf(DragEvent event, TabPane tabPane) {
        if (!FileDragAndDrop.hasFiles(event.getDragboard())
                || FileDragAndDrop.isWithinDropTarget(event.getTarget())) {
            return List.of();
        }
        return FileDragAndDrop.filesFrom(event.getDragboard(), tabPane).stream()
                .filter(FileTypes::isOpenable)
                .toList();
    }

    static boolean applyTabDrop(TabPane tabPane, Tab dragged, DropTarget<TabPane> target, int dropIndex) {
        return target == null ? applyJoinDrop(tabPane, dragged, dropIndex) : applySplitDrop(dragged, target);
    }

    private static boolean applyJoinDrop(TabPane tabPane, Tab dragged, int dropIndex) {
        WindowManager manager = Docking.windowManager();
        Optional<org.netbeans.api.nbfx.content.ContentId> content = contentIdForTab(dragged);
        if (manager != null && content.isPresent() && tabPane instanceof NbfxTabPane targetPane) {
            int index = Math.clamp(dropIndex, 0, tabPane.getTabs().size());
            if (dragged.getTabPane() == tabPane) {
                int currentIndex = tabPane.getTabs().indexOf(dragged);
                if (currentIndex == index) {
                    manager.select(content.get());
                    return true;
                }
                if (currentIndex >= 0 && currentIndex < index) {
                    index--;
                }
            }
            manager.attach(content.get(), targetPane.groupId(), index);
            return true;
        }
        applyDrop(tabPane, dragged, dropIndex);
        return true;
    }

    private static boolean applySplitDrop(Tab dragged, DropTarget<TabPane> target) {
        WindowManager manager = Docking.windowManager();
        Optional<org.netbeans.api.nbfx.content.ContentId> content = contentIdForTab(dragged);
        if (manager != null && content.isPresent() && dragged.getTabPane() instanceof NbfxTabPane source
                && (target.pane() == null || target.pane() instanceof NbfxTabPane)) {
            org.netbeans.api.nbfx.content.DockPlacement placement = dockPlacement(target);
            DockGroupId targetGroup = target.pane() instanceof NbfxTabPane nbfx ? nbfx.groupId() : null;
            org.netbeans.api.nbfx.layout.PaneRole targetArea = target.isArea()
                    ? DockRoles.layoutRole(PaneRole.MAIN) : null;
            org.netbeans.api.nbfx.docking.DockResult result = manager.dock(
                    new org.netbeans.api.nbfx.docking.DockRequest(content.get(), source.groupId(),
                            targetArea, targetGroup, placement,
                            org.netbeans.api.nbfx.content.TransferMode.MOVE, Set.of()));
            if (!result.decision().allowed()) {
                return false;
            }
            manager.select(content.get());
            return true;
        }
        selectTabAndMoveToFront(dock(dragged, target), dragged);
        return true;
    }

    private static org.netbeans.api.nbfx.content.DockPlacement dockPlacement(DropTarget<TabPane> target) {
        Side side = target.side();
        return switch (side) {
            case LEFT -> target.isArea() ? org.netbeans.api.nbfx.content.DockPlacement.EDGE_LEFT
                    : org.netbeans.api.nbfx.content.DockPlacement.SPLIT_LEFT;
            case RIGHT -> target.isArea() ? org.netbeans.api.nbfx.content.DockPlacement.EDGE_RIGHT
                    : org.netbeans.api.nbfx.content.DockPlacement.SPLIT_RIGHT;
            case TOP -> target.isArea() ? org.netbeans.api.nbfx.content.DockPlacement.EDGE_TOP
                    : org.netbeans.api.nbfx.content.DockPlacement.SPLIT_TOP;
            case BOTTOM -> target.isArea() ? org.netbeans.api.nbfx.content.DockPlacement.EDGE_BOTTOM
                    : org.netbeans.api.nbfx.content.DockPlacement.SPLIT_BOTTOM;
        };
    }

    private static void applyDrop(TabPane tabPane, Tab dragged, int dropIndex) {
        TabPane source = dragged.getTabPane();
        if (source == tabPane) {
            // reorder within the same TabPane
            int currentIndex = tabPane.getTabs().indexOf(dragged);
            if (currentIndex >= 0 && currentIndex != dropIndex) {
                tabPane.getTabs().remove(currentIndex);
                int newIndex = currentIndex < dropIndex ? dropIndex - 1 : dropIndex;
                newIndex = Math.clamp(newIndex, 0, tabPane.getTabs().size());
                tabPane.getTabs().add(newIndex, dragged);
            }
            tabPane.getSelectionModel().select(dragged);
        } else {
            // move from another TabPane
            if (source != null) {
                source.getTabs().remove(dragged);
            }
            int newIndex = Math.clamp(dropIndex, 0, tabPane.getTabs().size());
            attachTabAtIndex(tabPane, dragged, newIndex);
        }
    }

    private static void attachTabAtIndex(TabPane tabPane, Tab tab, int index) {
        if (index < 0) {
            tabPane.getTabs().add(tab);
        } else {
            tabPane.getTabs().add(index, tab);
        }
        selectTabAndMoveToFront(tabPane, tab);
        addTabDragHandlers(tab);
    }

    private static void selectTabAndMoveToFront(TabPane tabPane, Tab tab) {
        SlidingArea slides = Docking.slides();
        if (slides != null && (slides.isMinimized(Objects.requireNonNull(tabPane)) || slides.isSlid(tab))) {
            // The pane is not showing: the tab slides in from its side instead (or stays slid in).
            slides.slideIn(Objects.requireNonNull(tab));
            return;
        }
        if (slides != null && slides.isSetAside(tabPane)) {
            // The pane is behind a maximized one: showing a tab of it ends the maximized state.
            slides.restoreMaximized();
        }
        Objects.requireNonNull(tabPane).getSelectionModel().select(Objects.requireNonNull(tab));
        if (tabPane.getScene() != null && tabPane.getScene().getWindow() instanceof Stage stage) {
            WindowActivation.show(stage);
        }
    }

    private static void addTabDragHandlers(Tab tab) {
        if (!(tab.getGraphic() instanceof Label label)) {
            return;
        }
        if (!label.getStyleClass().contains(TAB_HEADER_CLASS)) {
            label.getStyleClass().add(TAB_HEADER_CLASS);
        }
        // Double-clicking a tab maximizes it, or restores the layout when it is the maximized one.
        label.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2) {
                SlidingArea slides = Docking.slides();
                if (slides != null) {
                    slides.toggleMaximize(tab);
                    e.consume();
                }
            }
        });

        label.setOnDragDetected(e -> {
            String id = UUID.randomUUID().toString();
            DRAG_REGISTRY.put(id, tab);
            tabDragInProgress = true;

            TabDragOverlays.showAll();

            Dragboard db = label.startDragAndDrop(TransferMode.MOVE);
            ClipboardContent cc = new ClipboardContent();
            cc.put(TAB_DATA_FORMAT, id);
            cc.putString(label.getText() == null ? "" : label.getText());
            db.setContent(cc);

            WritableImage dragImage = snapshotTab(tab);
            if (dragImage != null) {
                db.setDragView(dragImage, 0, 0);
            }
            e.consume();
        });

        label.setOnDragDone(e -> {
            tabDragInProgress = false;
            TabDragOverlays.hideAll();
            TabDropIndicator.hideAll(TAB_PANES);
            DRAG_REGISTRY.entrySet().removeIf(entry -> entry.getValue() == tab);
            flushPendingStageCloses();
            e.consume();
        });
    }

    private static WritableImage snapshotTab(Tab tab) {
        Node content = Objects.requireNonNull(tab).getContent();
        if (content == null || content.getScene() == null || content.getScene().getWindow() == null) {
            return null;
        }
        Bounds bounds = content.getLayoutBounds();
        if (bounds.getWidth() <= 0 || bounds.getHeight() <= 0) {
            return null;
        }

        SnapshotParameters params = new SnapshotParameters();
        params.setFill(Color.TRANSPARENT);
        double scale = content.getScene().getWindow().getOutputScaleY();
        params.setTransform(Transform.scale(scale, scale));

        WritableImage contentImage = content.snapshot(params, null);
        WritableImage labelImage = (tab.getGraphic() instanceof Label label) ?
                label.snapshot(params, null) : null;

        // Build a temporary TabPane with one Tab whose graphic + content are the snapshots above.
        TabPane tempPane = new TabPane();
        Tab tempTab = new Tab();
        if (labelImage != null) {
            tempTab.setGraphic(scaledImageView(labelImage, scale));
        }
        tempTab.setContent(scaledImageView(contentImage, scale));
        tempPane.getTabs().add(tempTab);

        // The Scene is required so the TabPane gets laid out before being snapshotted.
        new Scene(tempPane);
        tempPane.applyCss();
        tempPane.layout();
        return tempPane.snapshot(params, null);
    }

    private static ImageView scaledImageView(WritableImage image, double scale) {
        ImageView imageView = new ImageView(image);
        imageView.setFitWidth(image.getWidth() / scale);
        imageView.setFitHeight(image.getHeight() / scale);
        return imageView;
    }

    private static boolean detachTabToNewWindow(Tab tab, Point2D screenLocation) {
        return detachTabToWindowAt(tab, screenLocation.getX() - DETACHED_OFFSET_X,
                screenLocation.getY() - DETACHED_OFFSET_Y);
    }

    /** Moves {@code tab} into a new detached window whose top-left corner is at screen {@code (x, y)}. */
    static boolean detachTabToWindowAt(Tab tab, double x, double y) {
        if (tab == null || !PaneCapabilities.supports(tab.getTabPane(),
                org.netbeans.api.nbfx.layout.ViewAreaCapability.DETACHABLE)) {
            return false;
        }
        Optional<org.netbeans.api.nbfx.content.ContentId> content = contentIdForTab(tab);
        WindowManager manager = Docking.windowManager();
        if (manager instanceof DefaultWindowManager defaultManager && content.isPresent()) {
            return defaultManager.floatContentAtForGesture(content.get(), x, y) != null;
        }
        floatTab(tab, x, y, DETACHED_WIDTH, DETACHED_HEIGHT);
        return true;
    }

    /**
     * Moves {@code tab} into a new detached pane and shows it in a window. The pane keeps the
     * source pane's kind (or editor kind for an editor document), so editor chrome and close
     * behavior remain correct after floating.
     *
     * @return the detached pane now holding {@code tab}
     */
    static NbfxTabPane floatTab(Tab tab, double x, double y, double width, double height) {
        return floatTab(tab, x, y, width, height, _ -> { });
    }

    /**
     * Moves {@code tab} into a new detached pane and configures its window before showing it.
     *
     * @param configure stage configuration, such as owner, title and resizability
     * @return the detached pane now holding {@code tab}
     */
    static NbfxTabPane floatTab(Tab tab, double x, double y, double width, double height,
            java.util.function.Consumer<Stage> configure) {
        return floatTab(tab, x, y, width, height, null, configure);
    }

    static NbfxTabPane floatTab(Tab tab, double x, double y, double width, double height,
            ShellChromeProfile profile, java.util.function.Consumer<Stage> configure) {
        Objects.requireNonNull(tab, "tab");
        Objects.requireNonNull(configure, "configure");
        LOG.info(() -> "Detaching tab [" + titleOf(tab) + "] to a new window");
        TabPane source = tab.getTabPane();
        PaneKind kind = documentOf(tab) != null ? PaneKind.EDITOR : kindOf(source);
        NbfxTabPane newPane = new NbfxTabPane(PaneRole.DETACHED, kind);
        if (source != null) {
            source.getTabs().remove(tab);
        }
        attachTab(newPane, tab);
        showDetachedPane(newPane, x, y, width, height, profile, configure);
        return newPane;
    }

    /** Moves {@code tabs} into a new detached pane and configures its window before showing it. */
    static NbfxTabPane floatTabs(List<Tab> tabs, Tab activeTab,
            double x, double y, double width, double height,
            java.util.function.Consumer<Stage> configure) {
        Objects.requireNonNull(tabs, "tabs");
        Objects.requireNonNull(configure, "configure");
        if (tabs.isEmpty()) {
            throw new IllegalArgumentException("No tabs to float");
        }
        PaneKind kind = tabs.stream().anyMatch(tab -> documentOf(tab) != null)
                ? PaneKind.EDITOR : kindOf(tabs.getFirst().getTabPane());
        NbfxTabPane newPane = new NbfxTabPane(PaneRole.DETACHED, kind);
        for (Tab tab : tabs) {
            TabPane source = tab.getTabPane();
            if (source != null) {
                source.getTabs().remove(tab);
            }
            attachTab(newPane, tab);
        }
        if (activeTab != null) {
            newPane.getSelectionModel().select(activeTab);
        }
        showDetachedPane(newPane, x, y, width, height, configure);
        return newPane;
    }

    /**
     * Shows an already-drained or newly created detached {@code pane} in a window. Callers floating
     * an existing docked pane must detach it from its {@code DockArea} first.
     */
    static void showDetachedPane(NbfxTabPane pane, double x, double y, double width, double height) {
        showDetachedPane(pane, x, y, width, height, _ -> { });
    }

    /**
     * Shows an already-drained or newly created detached {@code pane} in a window, applying
     * {@code configure} before the window is shown. Callers floating an existing docked pane must
     * detach it from its {@code DockArea} first.
     */
    static void showDetachedPane(NbfxTabPane pane, double x, double y, double width, double height,
            java.util.function.Consumer<Stage> configure) {
        showDetachedPane(pane, x, y, width, height, null, configure);
    }

    static void showDetachedPane(NbfxTabPane pane, double x, double y, double width, double height,
            ShellChromeProfile profile, java.util.function.Consumer<Stage> configure) {
        Objects.requireNonNull(pane, "pane");
        Objects.requireNonNull(configure, "configure");
        if (stageOf(pane) != null) {
            throw new IllegalArgumentException("Pane is already in a window");
        }
        Stage stage = createDetachedStage(pane, x, y, width, height, profile);
        configure.accept(stage);
        stage.show();
    }

    /**
     * Closes the detached window showing {@code pane}. When {@code preserveContent} is true, window
     * resources are released without unregistering the pane or its documents, for redock flows that
     * have already moved the pane or its tabs back into the main window.
     */
    static boolean isFloatingPane(TabPane pane) {
        Stage stage = stageOf(pane);
        DockArea<TabPane> area = Docking.area();
        return stage != null && Boolean.TRUE.equals(stage.getProperties().get(FLOATING_WINDOW))
                && (area == null || !area.contains(pane));
    }

    static boolean isClosingWindow(Stage stage) {
        return stage != null && Boolean.TRUE.equals(stage.getProperties().get(CLOSING_WINDOW));
    }

    static void closeFloatingPane(NbfxTabPane pane, boolean preserveContent) {
        closeFloatingPane(pane, preserveContent, true);
    }

    static void closeFloatingPane(NbfxTabPane pane, boolean preserveContent, boolean showIfHidden) {
        Stage stage = stageOf(pane);
        if (!isFloatingPane(pane)) {
            return;
        }
        if (preserveContent) {
            stage.getProperties().put(PRESERVE_CONTENT_ON_HIDE, Boolean.TRUE);
        }
        // Programmatic close has already run the manager's policy/confirmation path.
        stage.setOnCloseRequest(null);
        stage.getProperties().put(CLOSING_WINDOW, Boolean.TRUE);
        if (!stage.isShowing() && !showIfHidden
                && stage.getProperties().get(CLOSE_CLEANUP_KEY) instanceof Runnable cleanup) {
            cleanup.run();
            stage.close();
        } else {
            // A Stage that is already hidden does not emit WINDOW_HIDDEN when closed. Re-show it
            // synchronously so close cleanup and public-handle invalidation always run.
            if (!stage.isShowing()) {
                stage.show();
            }
            stage.close();
        }
        if (stage.getScene() != null) {
            stage.setScene(null);
        }
    }

    /**
     * Recreates a detached window at the given bounds holding {@code tabs} (moved out of their
     * current panes, in order), selecting {@code activeTab}.
     */
    public static TabPane openDetachedWindow(List<Tab> tabs, Tab activeTab,
                                      double x, double y, double width, double height) {
        return openDetachedWindow(tabs, activeTab, x, y, width, height, _ -> { });
    }

    /** Creates a detached window, running manager adoption/configuration before the first show. */
    static TabPane openDetachedWindow(List<Tab> tabs, Tab activeTab,
            double x, double y, double width, double height, Consumer<NbfxTabPane> beforeShow) {
        return openDetachedWindow(tabs, activeTab, x, y, width, height, null, true, beforeShow);
    }

    static TabPane openDetachedWindow(List<Tab> tabs, Tab activeTab,
            double x, double y, double width, double height,
            ShellChromeProfile profile, Consumer<NbfxTabPane> beforeShow) {
        return openDetachedWindow(tabs, activeTab, x, y, width, height, profile, true, beforeShow);
    }

    /**
     * Creates and configures a detached window, showing it only when {@code visible}. Hidden restore
     * populates and adopts the pane without publishing its selection as the active component.
     */
    static TabPane openDetachedWindow(List<Tab> tabs, Tab activeTab,
            double x, double y, double width, double height,
            ShellChromeProfile profile, boolean visible, Consumer<NbfxTabPane> beforeShow) {
        return openDetachedWindow(tabs, activeTab, x, y, width, height, profile, null, visible, beforeShow);
    }

    /** Restores a detached pane with its resolved persistent group identity. */
    static TabPane openDetachedWindow(List<Tab> tabs, Tab activeTab,
            double x, double y, double width, double height,
            ShellChromeProfile profile, DockGroupId groupId, boolean visible,
            Consumer<NbfxTabPane> beforeShow) {
        if (tabs == null || tabs.isEmpty()) {
            return null;
        }
        Objects.requireNonNull(beforeShow, "beforeShow");
        NbfxTabPane newPane = groupId == null ? new NbfxTabPane()
                : new NbfxTabPane(PaneRole.DETACHED, PaneKind.VIEW, groupId);
        if (!visible) {
            newPane.getProperties().put(ACTIVATION_SUPPRESSED, Boolean.TRUE);
        }
        try {
            for (Tab tab : tabs) {
                TabPane source = tab.getTabPane();
                if (source != null) {
                    source.getTabs().remove(tab);
                }
                attachTab(newPane, tab);
            }
            Stage stage = createDetachedStage(newPane, x, y, width, height, profile);
            if (activeTab != null) {
                newPane.getSelectionModel().select(activeTab);
            }
            beforeShow.accept(newPane);
            if (visible) {
                stage.show();
            }
            return newPane;
        } finally {
            newPane.getProperties().remove(ACTIVATION_SUPPRESSED);
        }
    }

    /** Creates (but does not show) a detached {@link Stage} wrapping {@code newPane} at the bounds. */
    private static Stage createDetachedStage(TabPane newPane,
                                             double x, double y, double width, double height,
                                             ShellChromeProfile profile) {
        Stage stage = new Stage();
        stage.getProperties().put(FLOATING_WINDOW, Boolean.TRUE);
        newPane.getSelectionModel().selectedItemProperty().subscribe(newTab -> {
            if (newTab == null) {
                return;
            }
            stage.setTitle(newTab.getUserData() instanceof FileObject fo ? fo.getNameExt() : titleOf(newTab));
        });

        BorderPane root = new BorderPane(newPane);
        List<Command> scopedCommands = new ArrayList<>();
        Region bars = null;
        WindowEnvironment environment = environment();
        if (environment != null) {
            ObservableValue<EditorDocument> activeDocument =
                    newPane.getSelectionModel().selectedItemProperty().map(NbfxTabPane::documentOf);
            bars = environment.createDetachedBars(activeDocument, scopedCommands, profile);
            if (bars != null) {
                root.setTop(bars);
            }
        }

        Scene detachedScene = new Scene(root, width, height);
        detachedScene.getStylesheets().add(STYLESHEET);
        stage.setScene(detachedScene);
        // A hidden restored window is never laid out by the toolkit; size the stage itself so
        // capture and restore agree and a visible=false window keeps its geometry.
        stage.setWidth(width);
        stage.setHeight(height);
        // Shift+Cmd+1 / Shift+Cmd+2 reveal this window's selected editor file in the main navigator.
      installNavigatorRevealShortcut(root.getScene(), () -> {
            EditorDocument document = documentOf(newPane.getSelectionModel().getSelectedItem());
            return document == null ? null : document.getFileObject();
        });
      installProjectSwitchShortcut(root.getScene());
        stage.setX(x);
        stage.setY(y);
        stage.setOnCloseRequest(event -> {
            if (!CloseConfirmation.confirmClose(documentsOf(newPane))) {
                event.consume();
                stage.getProperties().remove(CLOSING_WINDOW);
            } else {
                stage.getProperties().put(CLOSING_WINDOW, Boolean.TRUE);
            }
        });
        stage.focusedProperty().subscribe(focused ->
                newPane.pseudoClassStateChanged(DOCK_FOCUSED, focused));
        registerCloseOnLastTabRemoved(newPane, stage, scopedCommands, bars);
        HostThemeSupport.Registration hostTheme = Docking.registerHostTheme(root, stage);
        if (hostTheme != null) {
            stage.getProperties().put(HOST_THEME_KEY, hostTheme);
        }
        return stage;
    }

    /** The pane {@code tab} belongs in by default, or {@code null} if unknown. */
    static TabPane homeOf(Tab tab) {
        WindowEnvironment environment = environment();
        return environment == null ? null : environment.homeOf(tab);
    }

    /** Reveals {@code file} in the navigator view at {@code index} (0 = Projects, 1 = Files), if the host supports it. */
    static void revealInNavigator(FileObject file, int index) {
        WindowEnvironment environment = environment();
        if (environment != null) {
            environment.revealInNavigator(file, index);
        }
    }

    /**
     * Installs the Next/Previous Project shortcut ({@code Shortcut+Alt+Right/Left}) on {@code scene}.
     * <p>
     * It is a filter rather than a menu accelerator because the accelerator only fires for events
     * the focused control leaves alone: the navigator tree claims the arrow keys, so from the tree
     * the menu accelerator never ran. Filtering means the shortcut behaves the same wherever the
     * focus is, in the main window and in the detached editor windows alike.
     */
    public static void installProjectSwitchShortcut(Scene scene) {
        scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            WindowEnvironment environment = environment();
            if (environment == null
                    || !event.isShortcutDown() || !event.isAltDown() || event.isShiftDown()) {
                return;
            }
            if (event.getCode() == KeyCode.RIGHT) {
                if (!environment.selectNextProject()) {
                    return;
                }
            } else if (event.getCode() == KeyCode.LEFT) {
                if (!environment.selectPreviousProject()) {
                    return;
                }
            } else {
                return;
            }
            event.consume();
        });
    }

    /**
     * Installs the Shift+Cmd/Ctrl+1 / +2 shortcut on {@code scene} to reveal a file in the Logical /
     * Physical navigator view. The file is taken from {@code fileSupplier} (the active editor of the
     * window owning the scene), so the same handler serves both the main window and detached windows.
     * A capturing filter is used so the shortcut fires even when the editor or tree has focus.
     */
    public static void installNavigatorRevealShortcut(Scene scene, Supplier<FileObject> fileSupplier) {
        scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            int index = event.getCode() == KeyCode.DIGIT1 ? 0 : event.getCode() == KeyCode.DIGIT2 ? 1 : -1;
            if (index < 0 || !event.isShortcutDown() || !event.isShiftDown() || event.isAltDown()) {
                return;
            }
            FileObject file = fileSupplier.get();
            WindowEnvironment environment = environment();
            if (file != null && environment != null && environment.revealInNavigator(file, index)) {
                event.consume();
            }
        });
    }

    /** All TabPanes tracked by this class (main pane first, then every detached window's pane). */
    public static List<TabPane> tabPanes() {
        return List.copyOf(TAB_PANES);
    }

    /**
     * The role of {@code pane}. Panes not created by this class are reported as
     * {@link PaneRole#DETACHED}, which cannot happen today (every pane is an {@code NbfxTabPane}).
     */
    public static PaneRole roleOf(TabPane pane) {
        return pane instanceof NbfxTabPane nbfx ? nbfx.role : PaneRole.DETACHED;
    }

    /** The single pane playing {@code role}, or {@code null} if it does not exist (yet). */
    public static TabPane paneWithRole(PaneRole role) {
        for (TabPane pane : TAB_PANES) {
            if (role.equals(roleOf(pane))) {
                return pane;
            }
        }
        return null;
    }

    /**
     * Every pane in layout order: the dock area's panes in the depth-first order of its
     * {@link DockArea#leaves()}, then any permanent pane hidden for being empty or minimized, then
     * the minimized docked panes and the detached panes in creation order. Layout persistence relies
     * on this order for docked panes and legacy detached layouts; current detached panes also persist
     * their stable group identity.
     */
    public static List<TabPane> panesByRole() {
        List<TabPane> panes = new ArrayList<>();
        DockArea<TabPane> area = Docking.area();
        if (area != null) {
            panes.addAll(area.leaves());
        }
        WindowComposition composition = Docking.composition();
        List<WindowPane> registeredPanes = composition != null
                ? composition.panes()
                : WindowPaneRegistry.discover();
        for (WindowPane registered : registeredPanes) {
            TabPane pane = paneWithRole(registered.role());
            if (pane != null && !panes.contains(pane)) {
                panes.add(pane);
            }
        }
        for (TabPane pane : TAB_PANES) {
            if (!panes.contains(pane)) {
                panes.add(pane);
            }
        }
        return panes;
    }

    /** Returns the view tab whose provider id is {@code viewId}, searching every pane. */
    public static Optional<Tab> findViewTab(String viewId) {
        for (TabPane pane : TAB_PANES) {
            for (Tab tab : pane.getTabs()) {
                if (Objects.requireNonNull(viewId).equals(viewId(tab))) {
                    return Optional.of(tab);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Returns the {@link ViewProvider} whose id is stored on {@code tab}, or {@code null} when
     * {@code tab} is an editor tab (or its view is no longer registered).
     */
    public static ViewProvider viewOf(Tab tab) {
        if (tab == null) {
            return null;
        }
        if (tab.getProperties().get(VIEW_PROVIDER_KEY) instanceof ViewProvider view) {
            return view;
        }
        String viewId = viewId(tab);
        if (viewId == null) {
            return null;
        }
        for (ViewProvider candidate : Lookup.getDefault().lookupAll(ViewProvider.class)) {
            if (viewId.equals(candidate.getId())) {
                return candidate;
            }
        }
        return null;
    }

    /** Re-registers a previously unregistered pane, preserving its identity and wired lifecycle. */
    static void register(NbfxTabPane pane) {
        if ((pane.role() == PaneRole.DETACHED || pane.role() == PaneRole.DOCKED)
                && isLiveGroupId(pane.groupId(), pane)) {
            throw new IllegalStateException("Dock group is already live: " + pane.groupId());
        }
        if (TAB_PANES.add(pane) && componentPane == null) {
            setComponentPane(pane);
        }
        notifyViewTabsChanged();
    }

    /**
     * Forgets a pane that is gone from the scene graph (a docked pane removed once emptied), so it is
     * no longer searched, persisted or restored focus to.
     */
    private void captureFocusWhenEmptied() {
        if (!getTabs().isEmpty()) {
            focusWhenEmptied = false;
            return;
        }
        Stage stage = stageOf(this);
        boolean showing = stage != null ? stage.isShowing() : roleOf(this) != PaneRole.DETACHED;
        focusWhenEmptied = showing && (isFocusWithin() || componentPane == this
                || FocusState.FOCUSED_PANE.get() == this);
    }

    static void unregister(TabPane pane) {
        boolean hadFocus = pane instanceof NbfxTabPane nbfx
                ? nbfx.focusWhenEmptied || isShowingPane(pane) && (pane.isFocusWithin()
                        || componentPane == pane || FocusState.FOCUSED_PANE.get() == pane)
                : false;
        if (pane instanceof NbfxTabPane nbfx) {
            nbfx.focusWhenEmptied = false;
            DockArea<TabPane> dockArea = Docking.area();
            if (dockArea != null && !dockArea.contains(nbfx) && !dockArea.isMinimized(nbfx)) {
                dockArea.forget(nbfx);
            }
        }
        TAB_PANES.remove(pane);
        PANES_PENDING_CLOSE.remove(pane);
        if (lastFocusedPane == pane) {
            lastFocusedPane = null;
        }
        if (activePane == pane) {
            activePane = null;
        }
        if (FocusState.FOCUSED_PANE.get() == pane) {
            FocusState.FOCUSED_PANE.set(null);
        }
        if (componentPane == pane) {
            TabPane fallback = focusFallback(pane);
            setComponentPane(fallback);
            if (hadFocus) {
                notifyActiveTabChanged();
                notifyActivePaneChanged(fallback);
                if (fallback != null) {
                    focusFallbackPane(fallback);
                }
            }
        }
        notifyViewTabsChanged();
    }

    private static boolean isShowingPane(TabPane pane) {
        Stage stage = stageOf(pane);
        return stage != null ? stage.isShowing() : roleOf(pane) != PaneRole.DETACHED;
    }

    /** The best remaining pane: content-bearing first, then component/last-focused, then MAIN. */
    private static TabPane focusFallback(TabPane removed) {
        List<TabPane> visible = TAB_PANES.stream()
                .filter(pane -> pane != removed && isShowingPane(pane)).toList();
        List<TabPane> candidates = visible.isEmpty() ? TAB_PANES.stream()
                .filter(pane -> pane != removed).toList() : visible;
        List<TabPane> withContent = candidates.stream()
                .filter(pane -> pane.getSelectionModel().getSelectedItem() != null).toList();
        List<TabPane> pool = withContent.isEmpty() ? candidates : withContent;
        for (TabPane preferred : new TabPane[]{componentPane, lastFocusedPane}) {
            if (preferred != null && preferred != removed && pool.contains(preferred)) {
                return preferred;
            }
        }
        for (TabPane pane : pool) {
            if (roleOf(pane) == PaneRole.MAIN) {
                return pane;
            }
        }
        return pool.isEmpty() ? null : pool.getFirst();
    }

    private static void focusFallbackPane(TabPane pane) {
        if (pane.getSelectionModel().getSelectedItem() != null) {
            focusSelectedTab(pane);
        } else {
            Platform.runLater(() -> {
                if (TAB_PANES.contains(pane) && pane.getScene() != null) {
                    pane.requestFocus();
                }
            });
        }
    }

    /**
     * Moves {@code tab} to position {@code index} of {@code target}, removing it from whichever pane
     * currently holds it. Unlike {@link #attachTab} this neither selects the tab nor fronts its
     * window, so a layout can be rebuilt without stealing focus.
     */
    public static void moveTab(TabPane target, Tab tab, int index) {
        TabPane source = tab.getTabPane();
        if (source != null) {
            source.getTabs().remove(tab);
        }
        target.getTabs().add(Math.clamp(index, 0, target.getTabs().size()), tab);
        addTabDragHandlers(tab);
    }

    /** Moves a tab without publishing intermediate source/destination selection or focus changes. */
    static void moveTabWithoutActivation(TabPane target, Tab tab, int index) {
        TabPane source = tab.getTabPane();
        boolean sourceSuppressed = source != null && activationSuppressed(source);
        boolean targetSuppressed = activationSuppressed(target);
        if (source != null) {
            source.getProperties().put(ACTIVATION_SUPPRESSED, Boolean.TRUE);
        }
        if (target != source) {
            target.getProperties().put(ACTIVATION_SUPPRESSED, Boolean.TRUE);
        }
        try {
            moveTab(target, tab, index);
        } finally {
            restoreActivationSuppression(source, sourceSuppressed);
            restoreActivationSuppression(target, targetSuppressed);
        }
    }

    private static void restoreActivationSuppression(TabPane pane, boolean suppressed) {
        if (pane == null) {
            return;
        }
        if (suppressed) {
            pane.getProperties().put(ACTIVATION_SUPPRESSED, Boolean.TRUE);
        } else {
            pane.getProperties().remove(ACTIVATION_SUPPRESSED);
        }
    }

    /** Returns the {@link Stage} showing {@code pane}, or {@code null} if it is not in a Stage. */
    public static Stage stageOf(TabPane pane) {
        if (pane != null && pane.getScene() != null
                && pane.getScene().getWindow() instanceof Stage stage) {
            return stage;
        }
        return null;
    }

    /** Returns the {@link EditorDocument}s held by the tabs of {@code tabPane}, in order. */
    public static List<EditorDocument> documentsOf(TabPane tabPane) {
        List<EditorDocument> documents = new ArrayList<>();
        for (Tab tab : tabPane.getTabs()) {
            EditorDocument document = documentOf(tab);
            if (document != null) {
                documents.add(document);
            }
        }
        return documents;
    }

    private static void registerCloseOnLastTabRemoved(TabPane newPane, Stage stage,
            List<Command> scopedCommands, Region bars) {
        Objects.requireNonNull(newPane).getTabs().addListener((ListChangeListener<Tab>) _ -> {
            if (newPane.getTabs().isEmpty()) {
                // Check again, after the next pulse, whether the pane is still empty (it could have
                // been a reordering gesture where removed tabs were added back again).
                Platform.runLater(() -> closeDetachedStageIfEmpty(newPane));
            }
        });
        Runnable cleanup = () -> {
            boolean closing = Boolean.TRUE.equals(stage.getProperties().get(CLOSING_WINDOW));
            stage.getProperties().remove(CLOSING_WINDOW);
            if (!closing) {
                Object hostTheme = stage.getProperties().remove(HOST_THEME_KEY);
                if (hostTheme instanceof HostThemeSupport.Registration registration) {
                    registration.close();
                }
                return;
            }
            boolean preserveContent = Boolean.TRUE.equals(
                    stage.getProperties().get(PRESERVE_CONTENT_ON_HIDE));
            stage.getProperties().remove(PRESERVE_CONTENT_ON_HIDE);
            TabPane componentBefore = componentPane;
            List<Tab> closingTabs = List.of();
            if (!preserveContent) {
                closingTabs = List.copyOf(newPane.getTabs());
                newPane.getProperties().put(CLOSING_PANE, Boolean.TRUE);
                newPane.getTabs().clear();
                newPane.getProperties().remove(CLOSING_PANE);
                DockArea<TabPane> area = Docking.area();
                boolean primary = area != null && area.isPrimary(newPane);
                if (!primary) {
                    unregister(newPane);
                } else {
                    area.releaseDetached(newPane);
                }
            }
            // This window's scoped commands observe documents that outlive it, so detach them.
            scopedCommands.forEach(Command::dispose);
            scopedCommands.clear();
            if (bars instanceof DisposableChrome chrome) {
                chrome.dispose();
            }
            // Use the same idempotent tab-close lifecycle as closing a tab in a pane. Redock flows
            // preserve content after moving the tabs, so only real window close publishes closes.
            closingTabs.forEach(NbfxTabPane::unregisterIfClosed);
            if (!preserveContent) {
                TabPane restored = componentBefore != newPane && TAB_PANES.contains(componentBefore)
                        ? componentBefore : componentPane;
                boolean changed = setComponentPane(restored);
                if (componentBefore == newPane || changed) {
                    notifyActiveTabChanged();
                    notifyActivePaneChanged(restored);
                }
            }
            Object hostTheme = stage.getProperties().remove(HOST_THEME_KEY);
            if (hostTheme instanceof HostThemeSupport.Registration registration) {
                registration.close();
            }
        };
        stage.getProperties().put(CLOSE_CLEANUP_KEY, cleanup);
        stage.setOnHidden(_ -> cleanup.run());
    }

    /**
     * Closes the detached window owning {@code pane} if the pane is (still) empty. While a tab drag
     * is in progress the close is deferred until the drag finishes, because destroying a window's
     * native view during a drag session crashes the macOS Cocoa drag manager (SIGSEGV).
     */
    private static void closeDetachedStageIfEmpty(TabPane pane) {
        if (!pane.getTabs().isEmpty()) {
            PANES_PENDING_CLOSE.remove(pane);
            return;
        }
        Window window = pane.getScene() != null ? pane.getScene().getWindow() : null;
        if (!(window instanceof Stage stage)) {
            return;
        }
        if (tabDragInProgress) {
            PANES_PENDING_CLOSE.add(pane);
        } else if (pane instanceof NbfxTabPane nbfx
                && Docking.windowManager() instanceof DefaultWindowManager manager
                && manager.closeEmptyFloatingWindow(nbfx)) {
            PANES_PENDING_CLOSE.remove(pane);
        } else if (pane instanceof NbfxTabPane nbfx) {
            PANES_PENDING_CLOSE.remove(pane);
            // A never-shown Stage emits no WINDOW_HIDDEN when closed. Run the same explicit
            // no-show cleanup used by programmatic window close.
            closeFloatingPane(nbfx, false, false);
        } else {
            PANES_PENDING_CLOSE.remove(pane);
            stage.getProperties().put(CLOSING_WINDOW, Boolean.TRUE);
            stage.close();
        }
    }

    /** Closes windows of panes that emptied during a drag, once the drag has fully finished. */
    private static void flushPendingStageCloses() {
        if (PANES_PENDING_CLOSE.isEmpty()) {
            return;
        }
        List<TabPane> panes = List.copyOf(PANES_PENDING_CLOSE);
        PANES_PENDING_CLOSE.clear();
        // Defer one more pulse so the native drag session is fully torn down before closing windows.
        Platform.runLater(() -> panes.forEach(NbfxTabPane::closeDetachedStageIfEmpty));
    }

    /**
     * Records {@code tabPane} as the last focused one whenever focus enters it or any of its
     * content, so the layout can be persisted with the pane that was active - and the window that
     * held it - and restore both. The pane's selected editor becomes the active document as well:
     * clicking into an editor moves the focus without selecting anything, yet the user is now
     * working there, and files opened next should join that pane.
     */
    private static void trackFocus(TabPane tabPane) {
        tabPane.focusWithinProperty().subscribe(focused -> {
            if (focused && !activationSuppressed(tabPane)) {
                lastFocusedPane = tabPane;
                if (tabPane.getScene() != null) {
                    tabPane.getScene().getProperties().put(LAST_FOCUSED_KEY, tabPane);
                }
                setComponentPane(tabPane);
                notifyActiveTabChanged();
                notifyActivePaneChanged(tabPane);
                LOG.fine(() -> "Focus entered the " + roleOf(tabPane) + " pane");
            }
        });
        tabPane.sceneProperty().flatMap(Scene::focusOwnerProperty).subscribe(owner -> updateActivePane());
        tabPane.sceneProperty().flatMap(Scene::windowProperty).flatMap(Window::focusedProperty)
                .subscribe(focused -> updateActivePane());
    }

    /**
     * Marks the pane holding the focus owner of a focused window as {@code :active}, clearing the
     * previous one. The scene's focus owner is read once focus settled, so the marker does not
     * depend on the order in which the panes' {@code focusWithin} flags flip; while focus is
     * outside every pane (a tool bar, a menu, a dialog) the last marked pane keeps the marker.
     */
    private static void updateActivePane() {
        TabPane owner = null;
        for (TabPane pane : TAB_PANES) {
            if (holdsFocusOwner(pane)) {
                Window window = pane.getScene().getWindow();
                if (window != null && window.isFocused()) {
                    owner = pane;
                    break;
                }
            }
        }
        FocusState.FOCUSED_PANE.set(owner);
        if (owner == null || owner == activePane) {
            return;
        }
        if (activePane != null) {
            activePane.pseudoClassStateChanged(ACTIVE, false);
        }
        activePane = owner;
        owner.pseudoClassStateChanged(ACTIVE, true);
    }

    /** Whether {@code pane} was the last one to hold focus. */
    static boolean isLastFocused(TabPane pane) {
        return pane != null && pane == lastFocusedPane;
    }

    /**
     * The pane that holds the keyboard focus, for persisting the layout.
     * <p>
     * Read from the live scene graph rather than from {@link #lastFocusedPane}: a scene keeps its
     * focus owner while its window is deactivated, so it still tells where the caret was even though
     * every pane reports {@code focusWithin == false} by then. Panes of a focused window win over
     * panes of a background one; {@link #lastFocusedPane} only breaks ties between windows that are
     * all deactivated (the state during shutdown on some platforms).
     */
    public static TabPane focusedPane() {
        TabPane owner = null;
        for (TabPane pane : TAB_PANES) {
            if (!holdsFocusOwner(pane)) {
                continue;
            }
            Window window = pane.getScene().getWindow();
            if (window != null && window.isFocused()) {
                return pane;
            }
            if (owner == null) {
                owner = pane;
            }
        }
        if (holdsFocusOwner(lastFocusedPane)) {
            return lastFocusedPane;
        }
        return owner != null ? owner : lastFocusedPane;
    }

    /** Whether {@code pane}'s scene currently points its focus owner at the pane or its content. */
    private static boolean holdsFocusOwner(TabPane pane) {
        if (pane == null || !TAB_PANES.contains(pane)) {
            return false;
        }
        Scene scene = pane.getScene();
        return scene != null && isWithin(scene.getFocusOwner(), pane);
    }

    private static boolean isWithin(Node node, Node ancestor) {
        for (Node current = node; current != null; current = current.getParent()) {
            if (current == ancestor) {
                return true;
            }
        }
        return false;
    }

    /** Per-pane focus state, logged when persisting the layout to explain the pane that was picked. */
    public static String describeFocus() {
        StringBuilder text = new StringBuilder("last focused = ")
                .append(lastFocusedPane == null ? "none" : roleOf(lastFocusedPane));
        for (TabPane pane : TAB_PANES) {
            Scene scene = pane.getScene();
            Window window = scene == null ? null : scene.getWindow();
            Node focusOwner = scene == null ? null : scene.getFocusOwner();
            text.append("; ").append(roleOf(pane))
                    .append(": focusWithin=").append(pane.isFocusWithin())
                    .append(", ownsFocusOwner=").append(isWithin(focusOwner, pane))
                    .append(", windowFocused=").append(window != null && window.isFocused())
                    .append(", focusOwner=")
                    .append(focusOwner == null ? "none" : focusOwner.getClass().getSimpleName());
        }
        return text.toString();
    }

    /**
     * Leaves {@link #stylesheet()} installation and removal to the embedding that mounts this pane
     * in a host scene, so it removes only a sheet it inserted itself.
     */
    void deferComponentStylesheetToOwner() {
        componentStylesheetDeferred = true;
    }

    private static void attachStylesheetWhenAttached(TabPane tabPane) {
        tabPane.sceneProperty().addListener(new InvalidationListener() {
            @Override
            public void invalidated(Observable observable) {
                Scene scene = tabPane.getScene();
                if (scene != null) {
                    if (!isComponentStylesheetDeferred(tabPane)
                            && !scene.getStylesheets().contains(STYLESHEET)) {
                        // Put the component sheet before any host theme, so host rules still win.
                        scene.getStylesheets().add(0, STYLESHEET);
                    }
                    if (Docking.appliesTheme()) {
                        ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
                        if (manager == null) {
                            throw new IllegalStateException(
                                    "ThemeManager service is required to theme pane scenes");
                        }
                        manager.attach(scene);
                    }
                    tabPane.sceneProperty().removeListener(this);
                }
            }
        });
    }

    private static boolean isComponentStylesheetDeferred(TabPane tabPane) {
        return tabPane instanceof NbfxTabPane pane && pane.componentStylesheetDeferred;
    }
}
