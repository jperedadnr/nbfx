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

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javafx.beans.property.SimpleObjectProperty;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.After;
import org.junit.Test;
import org.netbeans.api.nbfx.content.ContentManager;
import org.netbeans.api.nbfx.product.AboutInfo;
import org.netbeans.api.nbfx.product.Product;
import org.netbeans.api.nbfx.product.ProductIdentity;
import org.netbeans.api.nbfx.product.ProductIcons;
import org.netbeans.api.nbfx.product.ProductProvider;
import org.netbeans.api.nbfx.product.ProductStyle;
import org.netbeans.api.nbfx.resources.ResourceRef;
import org.netbeans.api.nbfx.shell.ChromeProfilePolicy;
import org.netbeans.api.nbfx.shell.ChromeProfilePolicyProvider;
import org.netbeans.api.nbfx.shell.DockWindow;
import org.netbeans.api.nbfx.shell.ShellChromeProfile;
import org.netbeans.api.nbfx.shell.ShellContext;
import org.netbeans.api.nbfx.shell.ShellEmbedding;
import org.netbeans.api.nbfx.shell.ShellFrame;
import org.netbeans.api.nbfx.shell.ShellProvider;
import org.netbeans.api.nbfx.shell.ShellRegionContext;
import org.netbeans.api.nbfx.shell.ShellRegionHost;
import org.netbeans.api.nbfx.shell.ShellRegionKind;
import org.netbeans.api.nbfx.shell.ShellRegionSpec;
import org.netbeans.api.nbfx.shell.WindowContent;
import org.netbeans.api.nbfx.shell.WindowContentState;
import org.netbeans.api.nbfx.shell.WindowId;
import org.netbeans.api.nbfx.shell.WindowClosePolicy;
import org.netbeans.api.nbfx.shell.WindowKind;
import org.netbeans.api.nbfx.shell.PaneRole;
import org.netbeans.api.nbfx.shell.WindowManager;
import org.netbeans.api.nbfx.shell.WindowOptions;
import org.netbeans.api.nbfx.theme.HostTheme;
import org.netbeans.api.nbfx.theme.Theme;
import org.netbeans.api.nbfx.theme.ThemeManager;
import org.netbeans.api.nbfx.theme.ThemeMode;
import org.netbeans.api.nbfx.theme.ThemeTokens;
import org.netbeans.api.nbfx.views.PaneKind;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** Embedded shell composition in a host-owned scene without theme or stage takeover. */
public class ShellEmbeddingTest {

    @After
    public void hideWindows() throws InterruptedException {
        JavaFxTestSupport.hideWindows();
    }

    @Test
    public void mountsInHostSceneWithoutInstallingTheme() throws InterruptedException {
        // The windows of a host are themed by the host, or not at all: not by the test support.
        try (JavaFxTestSupport.Unthemed unthemed = JavaFxTestSupport.windowsUnthemed()) {
            mountsInHostScene();
        }
    }

    private void mountsInHostScene() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            assertNotNull("ThemeManager service", manager);
            manager.dispose();
            assertFalse("test starts with no application theme installed", manager.isInstalled());
            StackPane hostRoot = new StackPane();
            Scene hostScene = new Scene(hostRoot, 800, 600);
            String hostTheme = NbfxTabPane.class.getResource("dialogs.css").toExternalForm();
            hostScene.getStylesheets().add(hostTheme);
            ShellEmbedding embedding = ShellEmbedding.open();
            boolean closed = false;
            try {
                assertFalse("embedded open must not install the application theme",
                        manager.isInstalled());
                assertNotNull(embedding.root());
                assertNull("embedded root starts unparented", embedding.root().getParent());
                ShellContext context = embedding.context();
                assertNotNull(context);
                assertNotNull(context.lookup().lookup(ContentManager.class));
                assertNotNull(context.lookup().lookup(WindowManager.class));
                assertNotNull(context.lookup().lookup(ShellRegionHost.class));
                assertEquals("main", context.profile().id());
                assertSame(context.profile(),
                        context.lookup().lookup(ShellChromeProfile.class));
                assertSame(embedding,
                        context.lookup().lookup(ShellEmbedding.class));
                assertNull("neutral host has no product", context.product());
                assertEquals(List.of(NbfxTabPane.stylesheet()), embedding.stylesheets());

                hostRoot.getChildren().add(embedding.root());
                assertSame(hostScene, embedding.root().getScene());
                List<String> sheets = hostScene.getStylesheets();
                assertTrue(sheets.contains(NbfxTabPane.stylesheet()));
                assertTrue(sheets.contains(hostTheme));
                assertTrue("component stylesheet precedes host theme",
                        sheets.indexOf(NbfxTabPane.stylesheet()) < sheets.indexOf(hostTheme));
                assertNull("embedded shell must not install the NBFX theme",
                        hostScene.getProperties().get(ThemeManager.SCENE_THEME_PROPERTY));
                assertFalse("embedded shell must not apply NBFX theme stylesheets",
                        sheets.stream().anyMatch(sheet ->
                                sheet.contains("/themes/") || sheet.contains("impl/controls.css")
                                        || sheet.contains("defaults.css")));

                DockWindow custom = context.lookup().lookup(WindowManager.class)
                        .createCustomWindow(WindowId.of("product:window.embedded"),
                                new WindowOptions(WindowKind.CUSTOM, null, "Embedded", null, null,
                                        false, 320, 200, true, false, null),
                                new Content(WindowId.of("product:window.embedded")));
                assertNotNull(custom.window());
                Scene customScene = custom.window().getScene();
                assertTrue(customScene.getStylesheets().contains(NbfxTabPane.stylesheet()));
                assertNull("embedded custom windows use the host theme",
                        customScene.getProperties().get(ThemeManager.SCENE_THEME_PROPERTY));
                custom.close();

                assertThrows(IllegalStateException.class, ShellEmbedding::open);
                DockWindow hidden = context.lookup().lookup(WindowManager.class)
                        .createCustomWindow(WindowId.of("product:window.hidden"),
                                new WindowOptions(WindowKind.CUSTOM, null, "Hidden", null, null,
                                        false, 320, 200, true, false, null, WindowClosePolicy.HIDE),
                                new Content(WindowId.of("product:window.hidden")));
                javafx.stage.Stage hiddenStage = (javafx.stage.Stage) hidden.window();
                assertTrue("HIDE custom window starts showing", hiddenStage.isShowing());

                embedding.close();
                closed = true;
                assertFalse("embedded close must not install the application theme",
                        manager.isInstalled());
                assertNull("close detaches the root", embedding.root().getParent());
                assertTrue(hostRoot.getChildren().isEmpty());
                assertFalse("close disposes HIDE custom windows", hiddenStage.isShowing());
                assertNull("close clears the context", embedding.context());
                assertEquals("close removes the component stylesheet from the host scene",
                        List.of(hostTheme), hostScene.getStylesheets());
                assertNull("close clears the active runtime", Docking.runtime());
                embedding.close();
                ShellEmbedding reopened = ShellEmbedding.open();
                reopened.close();
                assertNull("reopen after close leaves no runtime", Docking.runtime());
            } finally {
                if (!closed) {
                    embedding.close();
                }
            }
            return null;
        });
    }

    @Test
    public void closeRemovesInsertedStylesheetAfterRootDetached() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            StackPane hostRoot = new StackPane();
            Scene hostScene = new Scene(hostRoot, 500, 400);
            String hostTheme = NbfxTabPane.class.getResource("dialogs.css").toExternalForm();
            hostScene.getStylesheets().add(hostTheme);
            ShellEmbedding embedding = ShellEmbedding.open();
            boolean closed = false;
            try {
                hostRoot.getChildren().add(embedding.root());
                assertTrue(hostScene.getStylesheets().contains(NbfxTabPane.stylesheet()));
                hostRoot.getChildren().remove(embedding.root());
                assertNull(embedding.root().getScene());

                embedding.close();
                closed = true;
                assertEquals("close removes the sheet inserted into the former host scene",
                        List.of(hostTheme), hostScene.getStylesheets());
                assertNull(Docking.runtime());
            } finally {
                if (!closed) {
                    embedding.close();
                }
            }
            return null;
        });
    }

    @Test
    public void closeKeepsHostOwnedComponentStylesheet() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            StackPane hostRoot = new StackPane();
            Scene hostScene = new Scene(hostRoot, 500, 400);
            String hostTheme = NbfxTabPane.class.getResource("dialogs.css").toExternalForm();
            ShellEmbedding embedding = ShellEmbedding.open();
            boolean closed = false;
            try {
                String componentSheet = embedding.stylesheets().get(0);
                hostScene.getStylesheets().add(componentSheet);
                hostScene.getStylesheets().add(hostTheme);
                hostRoot.getChildren().add(embedding.root());
                assertEquals(List.of(componentSheet, hostTheme), hostScene.getStylesheets());

                embedding.close();
                closed = true;
                assertEquals("close keeps a component sheet the host added itself",
                        List.of(componentSheet, hostTheme), hostScene.getStylesheets());
                assertNull(Docking.runtime());
            } finally {
                if (!closed) {
                    embedding.close();
                }
            }
            return null;
        });
    }

    @Test
    public void embeddedWindowManagerNeverExposesHostStage() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            Stage hostStage = new Stage();
            StackPane hostRoot = new StackPane();
            Scene hostScene = new Scene(hostRoot, 500, 400);
            String hostTheme = NbfxTabPane.class.getResource("dialogs.css").toExternalForm();
            hostScene.getStylesheets().add(hostTheme);
            hostStage.setScene(hostScene);
            hostStage.show();
            ShellEmbedding embedding = ShellEmbedding.open();
            boolean closed = false;
            try {
                hostRoot.getChildren().add(embedding.root());
                WindowManager windows = embedding.context().lookup().lookup(WindowManager.class);
                assertTrue("window manager exposes no MAIN/host-stage handle",
                        windows.windows().stream().noneMatch(window ->
                                window.kind() == WindowKind.MAIN
                                        || window.window() == hostStage));
                embedding.close();
                closed = true;
                assertTrue("closing the embedding leaves the host stage showing",
                        hostStage.isShowing());
                assertNull("close clears context()", embedding.context());
            } finally {
                if (!closed) {
                    embedding.close();
                }
                hostStage.close();
            }
            return null;
        });
    }

    @Test
    public void customFrameAndProductComposeInEmbeddedMode() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            AtomicInteger created = new AtomicInteger();
            AtomicInteger closed = new AtomicInteger();
            AtomicReference<ShellContext> received = new AtomicReference<>();
            ShellProvider provider = (context, profile) -> {
                created.incrementAndGet();
                received.set(context);
                return new Frame(context, closed);
            };
            Product product = product();
            ChromeProfilePolicy policy = new ChromeProfilePolicy("product:chrome",
                    Map.of(WindowKind.MAIN, "presentation"), "main");
            ShellEmbedding embedding = ShellEmbedding.open(Lookups.fixed(
                    provider, (ProductProvider) () -> product,
                    (ChromeProfilePolicyProvider) () -> policy,
                    new TestModuleInfo(MODULE, ShellEmbeddingTest.class.getClassLoader())));
            boolean done = false;
            try {
                assertEquals(1, created.get());
                ShellContext context = embedding.context();
                assertSame(context, received.get());
                assertSame(product, context.product());
                assertSame(product, context.lookup().lookup(Product.class));
                assertEquals("presentation", context.profile().id());
                assertNotNull(context.lookup().lookup(ShellRegionHost.class));
                assertNotNull(context.lookup().lookup(ToolBarContainer.class));
                assertNotNull(context.lookup().lookup(WindowManager.class));
                assertNotNull(context.lookup().lookup(ContentManager.class));
                BorderPane root = (BorderPane) embedding.root();
                assertTrue(root.getStyleClass().contains("embedded-product"));
                assertTrue(embedding.stylesheets().contains(NbfxTabPane.stylesheet()));
                assertTrue(embedding.stylesheets().stream()
                        .anyMatch(sheet -> sheet.endsWith("dialogs.css")));

                embedding.close();
                done = true;
                assertEquals(1, closed.get());
                assertNull(Docking.runtime());
                embedding.close();
                assertEquals(1, closed.get());
            } finally {
                if (!done) {
                    embedding.close();
                }
            }
            return null;
        });
    }

    @Test
    public void hostThemeIsScopedToEmbeddedRootWithoutTouchingHostScene()
            throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            assertNotNull("ThemeManager service", manager);
            Theme dark = manager.themes().stream().filter(theme -> "dark".equals(theme.id()))
                    .findFirst().orElseThrow();
            HostTheme hostTheme = () -> dark;
            StackPane hostRoot = new StackPane();
            Scene hostScene = new Scene(hostRoot, 640, 480);
            String hostSheet = "file:/host/host-theme.css";
            hostScene.getStylesheets().add(hostSheet);
            List<String> hostSheets = List.copyOf(hostScene.getStylesheets());

            ShellEmbedding embedding = ShellEmbedding.open(Lookups.fixed(hostTheme));
            boolean closed = false;
            try {
                assertSame(hostTheme, embedding.context().lookup().lookup(HostTheme.class));
                Parent root = (Parent) embedding.root();
                assertTrue("host theme is applied as a scope",
                        root.getStyleClass().contains("nbfx-theme-scope"));
                String controlsUrl = resource(
                        "org/netbeans/modules/nbfx/platform/theme/impl/controls.css");
                String darkUrl = themeStylesheet(dark);
                assertTrue(root.getStylesheets().contains(controlsUrl));
                assertTrue(root.getStylesheets().contains(darkUrl));
                assertTrue(root.getStylesheets().contains(resource(
                        "org/netbeans/modules/nbfx/platform/theme/impl/defaults.css")));
                assertEquals("host scene stylesheets untouched",
                        hostSheets, hostScene.getStylesheets());
                assertNull("embedded shell must not theme the host scene",
                        hostScene.getProperties().get(ThemeManager.SCENE_THEME_PROPERTY));

                hostRoot.getChildren().add(embedding.root());
                assertFalse("host theme stays scoped, not on the scene",
                        hostScene.getStylesheets().contains(darkUrl));
                embedding.close();
                closed = true;
                assertFalse("scope class removed on close",
                        root.getStyleClass().contains("nbfx-theme-scope"));
                assertFalse(root.getStylesheets().contains(darkUrl));
                assertFalse(root.getStylesheets().contains(controlsUrl));
                assertNull(Docking.runtime());
            } finally {
                if (!closed) {
                    embedding.close();
                }
            }
            return null;
        });
    }

    @Test
    public void liveHostThemeUpdatesRootAndCustomWindowScopes() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            assertNotNull(manager);
            Theme dark = manager.themes().stream().filter(theme -> "dark".equals(theme.id()))
                    .findFirst().orElseThrow();
            Theme light = manager.themes().stream().filter(theme -> "light".equals(theme.id()))
                    .findFirst().orElseThrow();
            SimpleObjectProperty<Theme> property = new SimpleObjectProperty<>(dark);
            HostTheme hostTheme = new HostTheme() {
                @Override
                public Theme theme() {
                    return property.get();
                }

                @Override
                public SimpleObjectProperty<Theme> themeProperty() {
                    return property;
                }
            };
            StackPane hostRoot = new StackPane();
            Scene hostScene = new Scene(hostRoot, 640, 480);
            String hostSheet = "file:/host/host-theme.css";
            hostScene.getStylesheets().add(hostSheet);
            String controls = resource(
                    "org/netbeans/modules/nbfx/platform/theme/impl/controls.css");
            String darkSheet = themeStylesheet(dark);
            String lightSheet = themeStylesheet(light);

            ShellEmbedding embedding = ShellEmbedding.open(Lookups.fixed(hostTheme));
            boolean closed = false;
            try {
                hostRoot.getChildren().add(embedding.root());
                Parent root = (Parent) embedding.root();
                assertTrue(root.getStyleClass().contains("nbfx-theme-scope"));
                assertTrue(root.getStylesheets().contains(controls));
                assertTrue(root.getStylesheets().contains(darkSheet));

                WindowManager windows = embedding.context().lookup().lookup(WindowManager.class);
                DockWindow custom = windows.createCustomWindow(WindowId.of("product:window.live"),
                        new WindowOptions(WindowKind.CUSTOM, null, "Live", null, null,
                                false, 320, 200, true, false, null),
                        new Content(WindowId.of("product:window.live")));
                Scene customScene = custom.window().getScene();
                Parent customRoot = customScene.getRoot();
                assertTrue("custom window gets the host theme",
                        customRoot.getStyleClass().contains("nbfx-theme-scope"));
                assertTrue(customRoot.getStylesheets().contains(controls));
                assertTrue(customRoot.getStylesheets().contains(darkSheet));

                property.set(light);
                assertFalse("root drops the old host theme sheet",
                        root.getStylesheets().contains(darkSheet));
                assertTrue(root.getStylesheets().contains(lightSheet));
                assertFalse("custom window follows the live host theme",
                        customRoot.getStylesheets().contains(darkSheet));
                assertTrue(customRoot.getStylesheets().contains(lightSheet));
                assertEquals("host scene untouched", List.of(NbfxTabPane.stylesheet(), hostSheet),
                        hostScene.getStylesheets());

                DockWindow hidden = windows.createCustomWindow(
                        WindowId.of("product:window.hide-theme"),
                        new WindowOptions(WindowKind.CUSTOM, null, "HideTheme", null, null,
                                false, 320, 200, true, false, null, WindowClosePolicy.HIDE),
                        new Content(WindowId.of("product:window.hide-theme")));
                Parent hiddenRoot = hidden.window().getScene().getRoot();
                assertTrue(hiddenRoot.getStylesheets().contains(lightSheet));
                hidden.hide();
                assertFalse("hiding a custom window closes its host theme scope",
                        hiddenRoot.getStylesheets().contains(lightSheet));
                assertFalse(hiddenRoot.getStyleClass().contains("nbfx-theme-scope"));
                hidden.show();
                assertTrue("showing again reapplies the current host theme",
                        hiddenRoot.getStylesheets().contains(lightSheet));

                property.set(dark);
                assertTrue(customRoot.getStylesheets().contains(darkSheet));
                embedding.close();
                closed = true;
                assertFalse("closing the embedding closes root scope",
                        root.getStyleClass().contains("nbfx-theme-scope"));
                assertFalse("closing the embedding closes custom window scope",
                        customRoot.getStyleClass().contains("nbfx-theme-scope"));
                assertFalse(root.getStylesheets().contains(darkSheet));
            } finally {
                if (!closed) {
                    embedding.close();
                }
            }
            return null;
        });
    }

    @Test
    public void liveHostThemeScopesDetachedStagesDialogsAndPopups() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            assertNotNull(manager);
            Theme dark = manager.themes().stream().filter(theme -> "dark".equals(theme.id()))
                    .findFirst().orElseThrow();
            Theme light = manager.themes().stream().filter(theme -> "light".equals(theme.id()))
                    .findFirst().orElseThrow();
            SimpleObjectProperty<Theme> property = new SimpleObjectProperty<>(dark);
            HostTheme hostTheme = new HostTheme() {
                @Override
                public Theme theme() {
                    return property.get();
                }

                @Override
                public SimpleObjectProperty<Theme> themeProperty() {
                    return property;
                }
            };
            String controls = resource(
                    "org/netbeans/modules/nbfx/platform/theme/impl/controls.css");
            String darkSheet = themeStylesheet(dark);
            String lightSheet = themeStylesheet(light);

            Stage hostStage = new Stage();
            StackPane hostRoot = new StackPane();
            Scene hostScene = new Scene(hostRoot, 640, 480);
            hostStage.setScene(hostScene);
            hostStage.show();
            ShellEmbedding embedding = ShellEmbedding.open(Lookups.fixed(hostTheme));
            boolean closed = false;
            try {
                hostRoot.getChildren().add(embedding.root());
                Parent root = (Parent) embedding.root();

                NbfxTabPane floating = new NbfxTabPane(PaneRole.DETACHED, PaneKind.VIEW);
                NbfxTabPane.showDetachedPane(floating, 80, 80, 360, 240);
                Stage detached = NbfxTabPane.stageOf(floating);
                assertNotNull("detached stage exists", detached);
                Parent detachedRoot = detached.getScene().getRoot();
                assertTrue("detached stage gets the shell component sheet",
                        detached.getScene().getStylesheets().contains(NbfxTabPane.stylesheet()));
                assertTrue("detached stage gets the host theme",
                        detachedRoot.getStylesheets().contains(darkSheet));
                assertTrue(detachedRoot.getStylesheets().contains(controls));
                assertTrue(detachedRoot.getStyleClass().contains("nbfx-theme-scope"));

                Dialog<String> dialog = new Dialog<>();
                ShellDialogSupport.install(dialog, "Host Dialog");
                DialogPane pane = dialog.getDialogPane();
                dialog.show();
                assertTrue("dialog pane gets the host theme",
                        pane.getStylesheets().contains(darkSheet));
                assertTrue(pane.getStyleClass().contains("nbfx-theme-scope"));

                ContextMenu menu = new ContextMenu(new MenuItem("Host Item"));
                menu.show(root, Side.BOTTOM, 10, 10);
                Scene popupScene = menu.getScene();
                assertNotNull("popup scene exists", popupScene);
                Parent popupRoot = popupScene.getRoot();
                assertNotNull("popup root exists", popupRoot);
                assertTrue("popup gets the host theme",
                        popupRoot.getStylesheets().contains(darkSheet));
                assertTrue(popupRoot.getStylesheets().contains(controls));
                assertTrue(popupRoot.getStyleClass().contains("nbfx-theme-scope"));
                assertFalse("host scene is not themed",
                        hostScene.getStylesheets().contains(darkSheet));

                property.set(light);
                assertTrue("detached stage follows live host theme",
                        detachedRoot.getStylesheets().contains(lightSheet));
                assertFalse(detachedRoot.getStylesheets().contains(darkSheet));
                assertTrue("dialog follows live host theme",
                        pane.getStylesheets().contains(lightSheet));
                assertFalse(pane.getStylesheets().contains(darkSheet));
                assertTrue("popup follows live host theme",
                        popupRoot.getStylesheets().contains(lightSheet));
                assertFalse(popupRoot.getStylesheets().contains(darkSheet));

                menu.hide();
                assertFalse("hiding popup closes its scope",
                        popupRoot.getStyleClass().contains("nbfx-theme-scope"));
                assertFalse(popupRoot.getStylesheets().contains(lightSheet));
                dialog.close();
                javafx.stage.Window dialogWindow = pane.getScene() == null ? null
                        : pane.getScene().getWindow();
                if (dialogWindow != null && dialogWindow.isShowing()) {
                    dialogWindow.hide();
                }
                assertFalse("hiding dialog closes its scope",
                        pane.getStyleClass().contains("nbfx-theme-scope"));
                assertFalse(pane.getStylesheets().contains(lightSheet));
                NbfxTabPane.closeFloatingPane(floating, false);
                assertFalse("closing detached window closes its scope",
                        detachedRoot.getStyleClass().contains("nbfx-theme-scope"));
                assertFalse(detachedRoot.getStylesheets().contains(lightSheet));
                embedding.close();
                closed = true;
            } finally {
                if (!closed) {
                    embedding.close();
                }
                hostStage.close();
            }
            return null;
        });
    }

    @Test
    public void embeddedMainPaneUsesBrandingEmptyEditorTextFromItsLookup()
            throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            RecordingBranding branding = new RecordingBranding(
                    "Brand App", "Brand Title", "Brand Title");
            ShellEmbedding embedding = ShellEmbedding.open(Lookups.fixed(branding));
            boolean closed = false;
            try {
                Node mainPane = NbfxTabPane.paneWithRole(PaneRole.MAIN);
                assertNotNull("main pane", mainPane);
                Label placeholder = placeholderIn(mainPane);
                assertNotNull("main pane placeholder", placeholder);
                assertEquals("Open a note", placeholder.getText());
                embedding.close();
                closed = true;
            } finally {
                if (!closed) {
                    embedding.close();
                }
            }
            return null;
        });
    }

    @Test
    public void customHostThemeResolvesItsModuleStylesheet() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            Theme custom = new Theme() {
                @Override
                public String id() {
                    return "host-custom";
                }

                @Override
                public String displayName() {
                    return "Host Custom";
                }

                @Override
                public ThemeMode mode() {
                    return ThemeMode.DARK;
                }

                @Override
                public String accentScheme() {
                    return "default";
                }

                @Override
                public List<ResourceRef> stylesheets() {
                    return List.of(ResourceRef.of(
                            "org.netbeans.modules.nbfx.platform.theme",
                            "org/netbeans/modules/nbfx/platform/theme/themes/light.css"));
                }

                @Override
                public ThemeTokens tokens() {
                    return ThemeTokens.empty();
                }
            };
            ShellEmbedding embedding = ShellEmbedding.open(
                    Lookups.fixed((HostTheme) () -> custom));
            boolean closed = false;
            try {
                Parent root = (Parent) embedding.root();
                String customSheet = resource(
                        "org/netbeans/modules/nbfx/platform/theme/themes/light.css");
                assertTrue("custom theme resource resolves on the embedded root",
                        root.getStylesheets().contains(customSheet));
                assertFalse("built-in theme is not forced over the host theme",
                        root.getStylesheets().contains(resource(
                                "org/netbeans/modules/nbfx/platform/theme/themes/dark.css")));
                embedding.close();
                closed = true;
                assertFalse(root.getStylesheets().contains(customSheet));
            } finally {
                if (!closed) {
                    embedding.close();
                }
            }
            return null;
        });
    }

    @Test
    public void invalidHostThemeFailsCleanly() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            HostTheme invalid = () -> null;
            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> ShellEmbedding.open(Lookups.fixed(invalid)));
            assertTrue(failure.getMessage().contains("HostTheme"));
            assertNull("failed open leaves no active runtime", Docking.runtime());
            return null;
        });
    }

    @Test
    public void openAndCloseRequireTheFxThread() throws InterruptedException {
        assertThrows(IllegalStateException.class,
                () -> ShellEmbedding.open(Lookup.getDefault()));
        AtomicReference<ShellEmbedding> opened = new AtomicReference<>();
        JavaFxTestSupport.onFx(() -> {
            opened.set(ShellEmbedding.open());
            return null;
        });
        assertThrows(IllegalStateException.class, () -> opened.get().close());
        JavaFxTestSupport.onFx(() -> {
            opened.get().close();
            return null;
        });
    }

    private static final String MODULE = "org.netbeans.modules.nbfx.platform.shell";

    private static String themeStylesheet(Theme theme) {
        return resource(theme.stylesheets().get(0).path());
    }

    private static Label placeholderIn(Node node) {
        if (node instanceof Label label
                && node.getStyleClass().contains("nbfx-editor-placeholder")) {
            return label;
        }
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                Label found = placeholderIn(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static String resource(String path) {
        java.net.URL url = ShellEmbeddingTest.class.getClassLoader().getResource(path);
        assertNotNull("resource " + path, url);
        return url.toExternalForm();
    }

    private static Product product() {
        return new Product(
                new ProductIdentity(MODULE, "Example App", "1.0", null, null, null, null),
                new ProductIcons(List.of(), null, List.of()),
                new ProductStyle(
                        List.of(ResourceRef.of(MODULE,
                                "org/netbeans/modules/nbfx/platform/shell/dialogs.css")),
                        List.of(), List.of("embedded-product")),
                "theme.default", "default", "shell.default", "product:chrome",
                List.of(), new AboutInfo("", List.of(), List.of(), null));
    }

    private static final class Frame implements ShellFrame {

        private final ShellContext context;
        private final ShellRegionHost host;
        private final StackPane root = new StackPane();
        private final AtomicInteger closed;
        private ShellRegionSpec dock;
        private Node dockNode;

        private Frame(ShellContext context, AtomicInteger closed) {
            this.context = context;
            this.host = context.lookup().lookup(ShellRegionHost.class);
            this.closed = closed;
            root.getChildren().add(new Label(context.product().identity().name()));
        }

        @Override
        public Node root() {
            return root;
        }

        @Override
        public void setDockRoot(Node dockRoot) {
            dock = host.regions(context.profile()).stream()
                    .filter(region -> region.kind().equals(ShellRegionKind.DOCK))
                    .findFirst().orElseThrow();
            dockNode = host.mount(dock, new ShellRegionContext(context));
            root.getChildren().add(dockNode);
        }

        @Override
        public ShellRegionHost regions() {
            return host;
        }

        @Override
        public void close() {
            if (dock != null && dockNode != null) {
                host.dispose(dock, dockNode);
                root.getChildren().remove(dockNode);
                dock = null;
                dockNode = null;
            }
            closed.incrementAndGet();
        }
    }

    private static final class Content implements WindowContent {

        private final WindowId id;
        private final StackPane root = new StackPane(new Label("custom"));

        private Content(WindowId id) {
            this.id = id;
        }

        @Override
        public Node root() {
            return root;
        }

        @Override
        public Lookup lookup() {
            return Lookup.EMPTY;
        }

        @Override
        public WindowContentState saveState() {
            return WindowContentState.empty(id, null);
        }
    }
}
