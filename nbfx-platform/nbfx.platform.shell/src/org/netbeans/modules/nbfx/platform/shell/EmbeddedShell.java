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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.application.Platform;
import javafx.util.Subscription;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.Scene;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Pane;
import org.netbeans.api.nbfx.content.Content;
import org.netbeans.api.nbfx.content.ContentManager;
import org.netbeans.api.nbfx.docking.DockPolicy;
import org.netbeans.api.nbfx.layout.DockGroupId;
import org.netbeans.api.nbfx.product.Product;
import org.netbeans.api.nbfx.shell.ActiveWindowContext;
import org.netbeans.api.nbfx.shell.PaneRole;
import org.netbeans.api.nbfx.shell.SessionWindowState;
import org.netbeans.api.nbfx.shell.ShellBranding;
import org.netbeans.api.nbfx.shell.ShellContext;
import org.netbeans.api.nbfx.shell.ShellEmbedding;
import org.netbeans.api.nbfx.shell.ShellFrame;
import org.netbeans.api.nbfx.shell.ShellProfileSelection;
import org.netbeans.api.nbfx.shell.ShellProvider;
import org.netbeans.api.nbfx.shell.WindowKind;
import org.netbeans.api.nbfx.shell.WindowManager;
import org.netbeans.api.nbfx.shell.WindowPaneHost;
import org.netbeans.api.nbfx.theme.HostTheme;
import org.netbeans.api.nbfx.theme.Theme;
import org.netbeans.api.nbfx.theme.ThemeManager;
import org.netbeans.api.nbfx.view.ActiveComponentContext;
import org.netbeans.api.nbfx.views.PaneKind;
import org.netbeans.modules.nbfx.platform.content.DefaultContentManager;
import org.netbeans.modules.nbfx.platform.docking.DockArea;
import org.netbeans.spi.nbfx.shell.WindowPane;
import org.netbeans.spi.nbfx.shell.WindowPaneContext;
import org.netbeans.spi.nbfx.shell.WindowPaneProvider;
import org.openide.util.Lookup;
import org.openide.util.lookup.AbstractLookup;
import org.openide.util.lookup.InstanceContent;
import org.openide.util.lookup.ProxyLookup;

/**
 * Embedded shell implementation: the same composition as the standalone shell, mounted as a node
 * in a host-owned scene without a stage, scene or theme installation.
 */
final class EmbeddedShell implements ShellEmbedding {

    private static final Logger LOG = Logger.getLogger(EmbeddedShell.class.getName());

    private final Lookup lookup;
    private final InstanceContent services = new InstanceContent();
    private Lookup contextLookup;
    private ContentManager contentManager;
    private DefaultWindowManager windowManager;
    private ShellContentLifecycles contentLifecycles;
    private Product product;
    private ShellContext context;
    private ShellProfileSelection profileSelection;
    private ShellToolBars toolBars;
    private DefaultShellRegionHost regionHost;
    private ShellFrame frame;
    private BorderPane root;
    private DockRuntime dockRuntime;
    private DockArea<TabPane> dockArea;
    private SlidingArea slidingArea;
    private final Map<String, NbfxTabPane> panes = new LinkedHashMap<>();
    private NbfxTabPane mainPane;
    private final Map<WindowPaneHost, WindowPaneProvider> paneProviders = new LinkedHashMap<>();
    private FocusController focusController = new FocusController();
    private Consumer<TabPane> activeGroupListener;
    private Consumer<TabPane> activeComponentListener;
    private ActiveComponentContext activeComponents;
    private Subscription sceneSubscription = Subscription.EMPTY;
    private Subscription focusSubscription = Subscription.EMPTY;
    private Subscription hostSceneSubscription = Subscription.EMPTY;
    private final Set<Scene> insertedStylesheetScenes = new LinkedHashSet<>();
    private HostThemeSupport hostThemeSupport;
    private List<String> stylesheets = List.of();
    private boolean closed;

    EmbeddedShell(Lookup lookup) {
        this.lookup = Objects.requireNonNull(lookup, "lookup");
        requireFxThread("Shell embedding");
        if (Docking.runtime() != null) {
            throw new IllegalStateException("An active shell runtime is already open");
        }
        try {
            initialize();
        } catch (RuntimeException | Error ex) {
            rollback();
            throw ex;
        }
    }

    private void initialize() {
        contentManager = new DefaultContentManager();
        services.add(contentManager);
        windowManager = new DefaultWindowManager(contentManager,
                () -> lookup.lookupAll(DockPolicy.class),
                () -> null, null, () -> contextLookup, CloseConfirmation::confirmClose,
                false, false);
        services.add(windowManager);
        product = ProductComposition.resolve(lookup).orElse(null);
        if (product != null) {
            services.add(product);
        }
        services.add(this);
        contextLookup = new ProxyLookup(new AbstractLookup(services), lookup);
        contentLifecycles = new ShellContentLifecycles(contentManager);
        contentLifecycles.bindView();
        contentLifecycles.bindEditor();

        WindowComposition composition = WindowCompositionResolver.resolve(contextLookup, product);
        WindowPaneContext paneContext = new WindowPaneContext(contextLookup, composition.panes(),
                null, (pane, ctx) -> new NbfxTabPane(pane.role(), pane.kind()));
        instantiatePanes(composition, paneContext);
        if (panes.isEmpty()) {
            throw new IllegalStateException("The shell has no primary pane");
        }
        mainPane = panes.get(PaneRole.MAIN.name());
        if (mainPane == null) {
            mainPane = panes.values().iterator().next();
        }
        dockArea = Docking.create(composition, panes, false);
        dockRuntime = Docking.runtime();
        dockRuntime.setWindowManager(windowManager);
        slidingArea = Docking.slides();
        slidingArea.deferComponentStylesheetToOwner();

        profileSelection = ShellApplication.selectMainProfile(contextLookup, null, product);
        services.add(profileSelection.profile());
        context = new ShellContext(contextLookup);
        ShellBranding branding = ShellBranding.select(contextLookup).orElse(null);
        if (mainPane != null) {
            mainPane.applyEmptyEditorText(branding == null ? null : branding.emptyEditorText());
        }
        toolBars = new ShellToolBars(context);
        services.add(toolBars.container());
        regionHost = new DefaultShellRegionHost(context, slidingArea,
                DefaultShellFrame.renderers(context, toolBars));
        services.add(regionHost);
        List<ShellProvider> frameProviders = List.copyOf(contextLookup.lookupAll(ShellProvider.class));
        if (frameProviders.size() > 1) {
            throw new IllegalStateException("Exactly one ShellProvider is allowed; found "
                    + frameProviders.size());
        }
        Node frameRoot;
        if (!frameProviders.isEmpty()) {
            frame = frameProviders.get(0).create(context, context.profile());
            if (frame == null) {
                throw new IllegalStateException("ShellProvider returned null");
            }
            frameRoot = Objects.requireNonNull(frame.root(), "ShellFrame root");
            if (frameRoot.getParent() != null) {
                throw new IllegalStateException("ShellFrame root must be unparented");
            }
            if (frame.regions() != regionHost) {
                throw new IllegalStateException("ShellFrame must use the runtime ShellRegionHost");
            }
        } else {
            frame = new DefaultShellFrame(context, regionHost);
            frameRoot = Objects.requireNonNull(frame.root(), "ShellFrame root");
        }
        try {
            frame.setDockRoot(slidingArea);
            if (slidingArea.getParent() == null || !isWithin(slidingArea, frameRoot)
                    || !regionHost.isDockMounted(slidingArea)) {
                throw new IllegalStateException("ShellFrame did not mount the runtime DOCK root");
            }
            root = new BorderPane(frameRoot);
            if (product != null) {
                ProductAppearance.applyRoot(product, root);
            }
            applyHostTheme();
        } catch (RuntimeException | Error ex) {
            ShellFrame failedFrame = frame;
            frame = null;
            if (failedFrame != null) {
                try {
                    failedFrame.close();
                } catch (RuntimeException closeFailure) {
                    LOG.log(Level.WARNING, "Cannot close failed embedded shell frame", closeFailure);
                }
            }
            DefaultShellRegionHost failedHost = regionHost;
            regionHost = null;
            if (failedHost != null) {
                try {
                    failedHost.close();
                } catch (RuntimeException closeFailure) {
                    LOG.log(Level.WARNING, "Cannot close failed embedded region host", closeFailure);
                }
            }
            throw ex;
        }

        ActiveWindowContext activeWindowContext = contextLookup.lookup(ActiveWindowContext.class);
        if (activeWindowContext instanceof ActiveWindowContextService activeWindowService) {
            focusController = new FocusController(activeWindowService);
            focusController.publishCurrentState();
        }
        windowManager.setFocusController(focusController);
        windowManager.refreshWindowList();
        List<String> ownedStylesheets = new ArrayList<>();
        ownedStylesheets.add(NbfxTabPane.stylesheet());
        ownedStylesheets.addAll(ProductAppearance.productStylesheets(product, lookup));
        stylesheets = List.copyOf(ownedStylesheets);
        hostSceneSubscription = root.sceneProperty().subscribe(scene -> {
            if (scene != null) {
                installComponentStylesheet(scene);
            }
        });
        installFocusAndActionContext();
        dockRuntime.completeStartupLayout();
    }

    /** Applies a host-owned theme to the embedded root and its own windows; the host scene stays untouched. */
    private void applyHostTheme() {
        HostTheme hostTheme = contextLookup.lookup(HostTheme.class);
        if (hostTheme == null) {
            return;
        }
        ThemeManager manager = contextLookup.lookup(ThemeManager.class);
        if (manager == null) {
            manager = Lookup.getDefault().lookup(ThemeManager.class);
        }
        if (manager == null) {
            throw new IllegalStateException(
                    "HostTheme requires a ThemeManager service; none is available");
        }
        HostThemeSupport support = new HostThemeSupport(hostTheme, manager);
        hostThemeSupport = support;
        support.start();
        dockRuntime.setHostThemeSupport(support);
        support.register(root);
    }

    private void instantiatePanes(WindowComposition composition, WindowPaneContext paneContext) {
        List<WindowPaneProvider> providers = new ArrayList<>(
                paneContext.lookup().lookupAll(WindowPaneProvider.class));
        providers.sort(java.util.Comparator.comparingInt(WindowPaneProvider::priority).reversed());
        for (WindowPane pane : composition.panes()) {
            PaneRole declared = pane.role();
            WindowPaneHost host = null;
            if (declared.isMain() || pane.kind() == PaneKind.EDITOR) {
                host = new NbfxTabPane(declared.isMain() ? PaneRole.MAIN : declared, pane.kind());
            } else {
                for (WindowPaneProvider provider : providers) {
                    host = provider.createPane(pane, paneContext);
                    if (host != null) {
                        paneProviders.put(host, provider);
                        break;
                    }
                }
                if (host == null) {
                    host = new NbfxTabPane(declared, pane.kind());
                }
            }
            NbfxTabPane instance = host instanceof NbfxTabPane nbfx ? nbfx : null;
            if (instance == null || !declared.equals(instance.role())) {
                LOG.warning("Pane provider returned "
                        + (instance == null ? "an unsupported host" : "role " + instance.role())
                        + " for declared pane " + pane.id() + "; using a default pane");
                WindowPaneProvider provider = paneProviders.remove(host);
                if (provider != null) {
                    provider.disposePane(host);
                }
                instance = new NbfxTabPane(declared, pane.kind());
            }
            instance.deferComponentStylesheetToOwner();
            panes.put(declared.name(), instance);
        }
    }

    private void installComponentStylesheet(Scene scene) {
        if (!scene.getStylesheets().contains(NbfxTabPane.stylesheet())) {
            // Put the component sheet before any host theme, so host rules still win.
            scene.getStylesheets().add(0, NbfxTabPane.stylesheet());
            insertedStylesheetScenes.add(scene);
        }
    }

    private void installFocusAndActionContext() {
        activeGroupListener = pane -> {
            TabPane target = pane != null ? pane : NbfxTabPane.componentPane();
            DockGroupId group = target instanceof NbfxTabPane nbfx ? nbfx.groupId() : null;
            focusController.paneFocused(group, SessionWindowState.MAIN_ID);
        };
        NbfxTabPane.addActivePaneListener(activeGroupListener);
        activeComponents = contextLookup.lookup(ActiveComponentContext.class);
        if (activeComponents != null) {
            activeComponentListener = pane -> {
                ActiveComponents.publish(activeComponents, pane);
                activateContent(pane);
            };
            NbfxTabPane.addActivePaneListener(activeComponentListener);
            ActiveComponents.publish(activeComponents, NbfxTabPane.componentPane());
        }
        sceneSubscription = root.sceneProperty().subscribe(scene -> {
            focusSubscription.unsubscribe();
            focusSubscription = Subscription.EMPTY;
            if (scene != null) {
                focusSubscription = scene.focusOwnerProperty().subscribe(owner -> {
                    if (owner != null && slidingArea != null && isWithin(owner, slidingArea)
                            && activeComponents != null) {
                        ActiveComponents.publish(activeComponents, NbfxTabPane.focusedPane());
                    }
                });
            }
        });
    }

    private void activateContent(TabPane pane) {
        Tab tab = pane == null ? null : pane.getSelectionModel().getSelectedItem();
        if (tab == null) {
            return;
        }
        NbfxTabPane.contentIdForTab(tab).ifPresent(contentManager::activate);
    }

    @Override
    public Node root() {
        return root;
    }

    @Override
    public ShellContext context() {
        return context;
    }

    @Override
    public List<String> stylesheets() {
        return stylesheets;
    }

    @Override
    public void close() {
        requireFxThread("Shell embedding close");
        if (closed) {
            return;
        }
        closed = true;
        cleanup();
    }

    private void rollback() {
        closed = true;
        cleanup();
        services.set(List.of(), null);
    }

    private void cleanup() {
        sceneSubscription.unsubscribe();
        sceneSubscription = Subscription.EMPTY;
        focusSubscription.unsubscribe();
        focusSubscription = Subscription.EMPTY;
        hostSceneSubscription.unsubscribe();
        hostSceneSubscription = Subscription.EMPTY;
        if (hostThemeSupport != null) {
            try {
                hostThemeSupport.close();
            } catch (RuntimeException ex) {
                LOG.log(Level.WARNING, "Cannot close embedded host theme scopes", ex);
            }
            hostThemeSupport = null;
        }
        if (dockRuntime != null) {
            dockRuntime.setHostThemeSupport(null);
        }
        if (activeGroupListener != null) {
            NbfxTabPane.removeActivePaneListener(activeGroupListener);
            activeGroupListener = null;
        }
        if (activeComponentListener != null) {
            NbfxTabPane.removeActivePaneListener(activeComponentListener);
            activeComponentListener = null;
        }
        if (contentLifecycles != null) {
            contentLifecycles.unbind();
        }
        if (windowManager != null) {
            try {
                for (var window : List.copyOf(windowManager.windows())) {
                    if (window.kind() != WindowKind.MAIN) {
                        window.dispose();
                    }
                }
            } catch (RuntimeException ex) {
                LOG.log(Level.WARNING, "Cannot close embedded shell windows", ex);
            }
        }
        if (contentManager != null) {
            for (Content open : List.copyOf(contentManager.openContent())) {
                try {
                    contentManager.close(open);
                } catch (RuntimeException ex) {
                    LOG.log(Level.WARNING, "Cannot close embedded content " + open.id(), ex);
                }
            }
        }
        focusController.reset();
        if (frame != null) {
            try {
                frame.close();
            } catch (RuntimeException ex) {
                LOG.log(Level.WARNING, "Cannot close embedded shell frame", ex);
            }
            frame = null;
        }
        if (regionHost != null) {
            try {
                regionHost.close();
            } catch (RuntimeException ex) {
                LOG.log(Level.WARNING, "Cannot close embedded region host", ex);
            }
            regionHost = null;
        }
        if (toolBars != null) {
            try {
                toolBars.dispose();
            } catch (RuntimeException ex) {
                LOG.log(Level.WARNING, "Cannot dispose embedded tool bars", ex);
            }
            toolBars = null;
        }
        Set<TabPane> toUnregister = new LinkedHashSet<>(panes.values());
        if (dockArea != null) {
            toUnregister.addAll(dockArea.leaves());
        }
        for (TabPane pane : toUnregister) {
            try {
                NbfxTabPane.unregister(pane);
            } catch (RuntimeException ex) {
                LOG.log(Level.WARNING, "Cannot unregister embedded pane", ex);
            }
        }
        panes.clear();
        for (Map.Entry<WindowPaneHost, WindowPaneProvider> entry : paneProviders.entrySet()) {
            try {
                entry.getValue().disposePane(entry.getKey());
            } catch (RuntimeException ex) {
                LOG.log(Level.WARNING, "Cannot dispose embedded pane " + entry.getKey(), ex);
            }
        }
        paneProviders.clear();
        if (dockRuntime != null) {
            Docking.clear(dockRuntime);
            try {
                dockRuntime.dispose();
            } catch (RuntimeException ex) {
                LOG.log(Level.WARNING, "Cannot dispose embedded dock runtime", ex);
            }
            dockRuntime = null;
        }
        for (Scene scene : insertedStylesheetScenes) {
            scene.getStylesheets().remove(NbfxTabPane.stylesheet());
        }
        insertedStylesheetScenes.clear();
        if (root != null) {
            if (root.getParent() instanceof Pane parent) {
                parent.getChildren().remove(root);
            } else if (root.getParent() instanceof Group parent) {
                parent.getChildren().remove(root);
            }
            root.getChildren().clear();
        }
        context = null;
    }

    private static boolean isWithin(Node node, Node ancestor) {
        for (Node current = node; current != null; current = current.getParent()) {
            if (current == ancestor) {
                return true;
            }
        }
        return false;
    }

    private static void requireFxThread(String operation) {
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException(operation + " requires the JavaFX Application Thread");
        }
    }
}
