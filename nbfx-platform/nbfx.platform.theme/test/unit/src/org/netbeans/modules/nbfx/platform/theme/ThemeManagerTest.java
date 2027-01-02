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
package org.netbeans.modules.nbfx.platform.theme;

import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.prefs.Preferences;
import java.util.stream.Stream;
import javafx.application.ColorScheme;
import javafx.application.Platform;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.Scene;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Menu;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import org.junit.After;
import org.junit.Test;
import org.netbeans.api.nbfx.layer.LayerPaths;
import org.netbeans.api.nbfx.theme.Theme;
import org.netbeans.api.nbfx.theme.ThemeManager;
import org.netbeans.api.nbfx.theme.ThemeMode;
import org.netbeans.api.nbfx.theme.ThemePolicy;
import org.netbeans.api.nbfx.theme.ThemeScope;
import org.netbeans.api.nbfx.views.DynamicMenu;
import org.netbeans.modules.nbfx.platform.theme.impl.AccentSchemes;
import org.netbeans.modules.nbfx.platform.theme.impl.ThemeResources;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;
import org.openide.util.NbPreferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** ThemeManager, live mode/accent updates, typed tokens and theme scopes. */
public class ThemeManagerTest {

    @After
    public void tearDown() throws InterruptedException {
        NbfxTheme.overridePlatformSchemeForTests(null);
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            if (manager != null && manager.policy().isPresent()) {
                manager.configure(new ThemePolicy("test:open", "light", ThemeMode.SYSTEM, true,
                        List.of("default", "teal", "purple", "amber")));
            }
            NbfxTheme.dispose();
            clearStoredSelection();
            return null;
        });
        JavaFxTestSupport.hideWindows();
    }

    private static void clearStoredSelection() {
        Preferences preferences = NbPreferences.forModule(NbfxTheme.class);
        preferences.remove("theme");
        preferences.remove("themeMode");
        preferences.remove("theme.userSelected");
        preferences.remove("themeMode.userSelected");
        AccentSchemes.clear();
    }

    @Test
    public void registeredThemeParticipatesInDiscoveryLiveApplicationScopesAndPolicies()
            throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            assertNotNull(manager);
            String id = "custom-registered-dark-" + System.nanoTime();
            FileObject entry = registerTheme(id, "Registered Dark", ThemeMode.DARK);
            try {
                URL registeredUrl = ThemeManagerTest.class.getResource("registered-theme.css");
                assertNotNull("registered theme stylesheet", registeredUrl);
                String registered = registeredUrl.toExternalForm();

                assertTrue("registered theme is listed", NbfxTheme.themes().contains(id));
                Theme listed = manager.themes().stream().filter(theme -> id.equals(theme.id()))
                        .findFirst().orElseThrow();
                assertEquals("Registered Dark", listed.displayName());
                assertEquals(ThemeMode.DARK, listed.mode());
                assertNotNull(listed.tokens().color("-nbfx-accent"));
                assertEquals(registered,
                        ThemeResources.resolve(listed.stylesheets().get(0)).toExternalForm());

                manager.setTheme(id);
                Theme active = manager.theme().getValue();
                assertEquals(id, active.id());
                assertEquals("Registered Dark", active.displayName());
                assertEquals(ThemeMode.DARK, active.mode());
                assertEquals(ThemeMode.DARK, manager.mode());
                assertEquals(Color.web("#1A2B3C"), active.tokens().color("-nbfx-accent").orElseThrow());
                assertEquals("#1A2B3C", active.tokens().value("-nbfx-accent-text").orElseThrow());

                Scene scene = new Scene(new StackPane(), 200, 100);
                manager.attach(scene);
                assertTrue(scene.getStylesheets().contains(registered));
                assertEquals(registered,
                        scene.getProperties().get(ThemeManager.SCENE_THEME_PROPERTY));
                assertEquals(ColorScheme.DARK, scene.getPreferences().getColorScheme());

                manager.setTheme("light");
                assertFalse("switching away removes the registered stylesheet",
                        scene.getStylesheets().contains(registered));
                manager.setTheme(id);
                assertTrue(scene.getStylesheets().contains(registered));

                Pane root = new Pane();
                ThemeScope live = manager.createScope(root);
                try {
                    assertEquals(id, live.theme().id());
                    assertTrue(root.getStylesheets().contains(registered));
                    assertEquals(Color.web("#1A2B3C"),
                            live.tokens().color("-nbfx-accent").orElseThrow());
                } finally {
                    live.close();
                }
                assertFalse(root.getStylesheets().contains(registered));

                Pane explicitRoot = new Pane();
                ThemeScope explicit = manager.createScope(explicitRoot, listed);
                try {
                    assertEquals(id, explicit.theme().id());
                    assertTrue(explicitRoot.getStylesheets().contains(registered));
                } finally {
                    explicit.close();
                }
                assertFalse(explicitRoot.getStylesheets().contains(registered));

                clearStoredSelection();
                ThemePolicy fixed = new ThemePolicy("product:registered", id, ThemeMode.DARK,
                        false, List.of("default"));
                manager.configure(fixed);
                assertEquals(id, manager.theme().getValue().id());
                assertEquals("Registered Dark", manager.theme().getValue().displayName());
                assertEquals(ThemeMode.DARK, manager.mode());
                assertThrows(IllegalStateException.class, () -> manager.setTheme("light"));

                manager.configure(new ThemePolicy("test:open", "light", ThemeMode.SYSTEM, true,
                        List.of("default", "teal", "purple", "amber")));
                manager.setTheme(id);
                assertEquals(id, manager.theme().getValue().id());
                assertEquals(ThemeMode.DARK, manager.mode());
            } finally {
                if (entry != null) {
                    try {
                        entry.delete();
                    } catch (IOException ex) {
                        throw new AssertionError(ex);
                    }
                }
            }
            return null;
        });
    }

    @Test
    public void removingSelectedRegisteredThemeReplacesItsSheetOnReapply()
            throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            assertNotNull(manager);
            String id = "custom-removed-dark-" + System.nanoTime();
            FileObject entry = registerTheme(id, "Removed Dark", ThemeMode.DARK);
            try {
                URL registeredUrl = ThemeManagerTest.class.getResource("registered-theme.css");
                assertNotNull("registered theme stylesheet", registeredUrl);
                String registered = registeredUrl.toExternalForm();

                manager.setTheme(id);
                Scene scene = new Scene(new StackPane(), 200, 100);
                manager.attach(scene);
                assertTrue(scene.getStylesheets().contains(registered));
                assertEquals(registered,
                        scene.getProperties().get(ThemeManager.SCENE_THEME_PROPERTY));

                try {
                    entry.delete();
                } catch (IOException ex) {
                    throw new AssertionError(ex);
                }
                entry = null;

                assertFalse("the removed theme sheet is no longer recognized by registry",
                        ThemeRegistry.isStylesheet(registered));
                assertFalse("reapply removes the stale removed-theme sheet",
                        scene.getStylesheets().contains(registered));
                String applied = (String) scene
                        .getProperties().get(ThemeManager.SCENE_THEME_PROPERTY);
                assertNotNull("reapply records the fallback theme", applied);
                assertFalse("scene no longer points at the removed theme", registered.equals(applied));
                assertEquals("the fallback theme is applied once", 1L,
                        scene.getStylesheets().stream().filter(applied::equals).count());
                assertEquals(NbfxTheme.current(),
                        manager.theme().getValue().id());
            } finally {
                if (entry != null) {
                    try {
                        entry.delete();
                    } catch (IOException ex) {
                        throw new AssertionError(ex);
                    }
                }
            }
            return null;
        });
    }

    private static FileObject registerTheme(String id, String displayName, ThemeMode mode) {
        try {
            FileObject folder = FileUtil.createFolder(FileUtil.getConfigRoot(), LayerPaths.THEMES);
            FileObject file = folder.createData(id);
            file.setAttribute("owner", ThemeManagerTest.class.getName());
            file.setAttribute("stylesheet", "registered-theme.css");
            file.setAttribute("mode", mode.name());
            file.setAttribute("displayName", displayName);
            return file;
        } catch (IOException ex) {
            throw new AssertionError(ex);
        }
    }

    @Test
    public void managerExposesThemesTypedTokensAndLiveModeAccent() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            assertNotNull("ThemeManager service", manager);
            assertTrue(manager.themes().stream().map(Theme::id)
                    .toList().containsAll(java.util.List.of(
                            "light", "dark", "solarized-dark", "high-contrast")));
            assertEquals(java.util.List.of("light", "dark", "high-contrast",
                    "solarized-dark"), manager.themes().stream().filter(theme ->
                            !theme.id().startsWith("custom-")).map(Theme::id).toList());
            assertEquals(java.util.List.of("default", "teal", "purple", "amber"),
                    manager.accentSchemes());
            for (Theme theme : manager.themes()) {
                assertNotNull(theme.id(), theme.tokens().color("-nbfx-accent").orElseThrow());
                assertFalse(theme.stylesheets().isEmpty());
            }

            manager.setMode(ThemeMode.LIGHT);
            assertEquals(ThemeMode.LIGHT, manager.mode());
            manager.setTheme("light");
            Theme light = manager.theme().getValue();
            assertNotNull(light);
            assertEquals("light", light.id());
            assertEquals(ThemeMode.LIGHT, light.mode());
            assertEquals("default", light.accentScheme());
            assertEquals("#2775BF", light.tokens().value("-nbfx-accent").orElseThrow());
            assertEquals("token aliases resolve in typed snapshots",
                    light.tokens().value("-nbfx-accent").orElseThrow(),
                    light.tokens().value("-nbfx-accent-text").orElseThrow());

            Scene scene = new Scene(new StackPane(), 300, 200);
            manager.attach(scene);
            URL lightUrl = NbfxTheme.class.getResource("themes/light.css");
            assertTrue(scene.getStylesheets().contains(lightUrl.toExternalForm()));
            assertEquals(ColorScheme.LIGHT, scene.getPreferences().getColorScheme());

            manager.setMode(ThemeMode.DARK);
            Theme dark = manager.theme().getValue();
            assertEquals("dark", dark.id());
            assertEquals(ThemeMode.DARK, dark.mode());
            URL darkUrl = NbfxTheme.class.getResource("themes/dark.css");
            assertTrue(scene.getStylesheets().contains(darkUrl.toExternalForm()));
            assertFalse(scene.getStylesheets().contains(lightUrl.toExternalForm()));
            assertEquals(ColorScheme.DARK, scene.getPreferences().getColorScheme());

            manager.setAccentScheme("teal");
            Theme teal = manager.theme().getValue();
            assertEquals("teal", teal.accentScheme());
            assertEquals("#0F766E", teal.tokens().value("-nbfx-accent").orElseThrow());
            String tealUrl = AccentSchemes.url("teal", true);
            assertNotNull(tealUrl);
            assertTrue(scene.getStylesheets().contains(tealUrl));
            assertEquals("accent overlay follows the active theme stylesheet",
                    scene.getStylesheets().indexOf(darkUrl.toExternalForm()) + 1,
                    scene.getStylesheets().indexOf(tealUrl));
            assertEquals("#5EEAD4", teal.tokens().value("-nbfx-accent-text").orElseThrow());

            manager.setAccentScheme("amber");
            assertTrue(scene.getStylesheets().contains(AccentSchemes.url("amber", true)));
            assertFalse(scene.getStylesheets().contains(tealUrl));
            assertEquals("#FBBF24", manager.theme().getValue().tokens()
                    .value("-nbfx-accent-text").orElseThrow());

            manager.setAccentScheme("default");
            Theme defaults = manager.theme().getValue();
            assertEquals("default", defaults.accentScheme());
            assertFalse(scene.getStylesheets().contains(tealUrl));
            assertEquals(manager.themes().stream().filter(theme -> "dark".equals(theme.id()))
                    .findFirst().orElseThrow().tokens().value("-nbfx-accent"),
                    defaults.tokens().value("-nbfx-accent"));

            assertThrows(IllegalArgumentException.class, () -> manager.setTheme("missing"));
            assertThrows(IllegalArgumentException.class,
                    () -> manager.setAccentScheme("missing"));
            assertThrows(NullPointerException.class, () -> manager.setMode(null));

            Stage stage = new Stage();
            try {
                Scene stageScene = new Scene(new StackPane(), 200, 100);
                stage.setScene(stageScene);
                manager.attach(stage);
                assertTrue(stageScene.getStylesheets().contains(darkUrl.toExternalForm()));
            } finally {
                stage.close();
            }
            return null;
        });
    }

    @Test
    public void installDisposeAndAttachIfInstalledControlApplicationTheming()
            throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            assertNotNull(manager);
            manager.setMode(ThemeMode.LIGHT);
            manager.setTheme("light");
            manager.setAccentScheme("default");
            assertFalse("clean application installation", manager.isInstalled());

            Scene scene = new Scene(new StackPane(), 200, 100);
            manager.attachIfInstalled(scene);
            assertTrue("uninstalled manager leaves scenes untouched",
                    scene.getStylesheets().isEmpty());

            manager.install();
            manager.install();
            assertTrue("install is idempotent", manager.isInstalled());
            manager.attachIfInstalled(scene);
            String lightUrl = NbfxTheme.class.getResource("themes/light.css").toExternalForm();
            assertTrue(scene.getStylesheets().contains(lightUrl));
            assertEquals("scene property announces the applied theme",
                    lightUrl, scene.getProperties().get(ThemeManager.SCENE_THEME_PROPERTY));

            DialogPane pane = new DialogPane();
            Scene dialogScene = new Scene(pane, 200, 100);
            manager.attach(pane);
            assertTrue(dialogScene.getStylesheets().contains(lightUrl));

            manager.dispose();
            manager.dispose();
            assertFalse("dispose is idempotent", manager.isInstalled());
            Scene later = new Scene(new StackPane(), 100, 100);
            manager.attachIfInstalled(later);
            assertTrue("disposed manager leaves later scenes untouched",
                    later.getStylesheets().isEmpty());
            return null;
        });
    }

    @Test
    public void disposeReleasesAttachmentListenersAndAttachIsIdempotent()
            throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            manager.setMode(ThemeMode.LIGHT);
            manager.setTheme("light");
            manager.setAccentScheme("default");
            manager.install();
            String lightUrl = NbfxTheme.class.getResource("themes/light.css").toExternalForm();

            DialogPane pane = new DialogPane();
            manager.attach(pane);
            manager.attach(pane);
            Stage stage = new Stage();
            Scene stageScene = new Scene(new StackPane(), 100, 100);
            stage.setScene(stageScene);
            manager.attach(stage);
            assertTrue(stageScene.getStylesheets().contains(lightUrl));

            manager.dispose();
            Scene dialogScene = new Scene(pane, 100, 100);
            assertFalse("dispose removes dialog attachment listeners",
                    dialogScene.getStylesheets().contains(lightUrl));
            Scene replacement = new Scene(new StackPane(), 100, 100);
            stage.setScene(replacement);
            assertFalse("dispose removes window attachment listeners",
                    replacement.getStylesheets().contains(lightUrl));

            manager.attach(pane);
            assertTrue("explicit attach after dispose re-applies to the dialog scene",
                    dialogScene.getStylesheets().contains(lightUrl));
            manager.dispose();
            stage.close();
            return null;
        });
    }

    @Test
    public void productPolicySeedsFreshProfileAndRestrictsAccents() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            assertNotNull(manager);
            clearStoredSelection();

            ThemePolicy policy = new ThemePolicy("product:theme", "dark", ThemeMode.DARK, true,
                    List.of("teal", "purple"));
            manager.configure(policy);

            assertEquals(Optional.of(policy), manager.policy());
            assertEquals(ThemeMode.DARK, manager.mode());
            assertEquals("dark", manager.theme().getValue().id());
            assertEquals("teal", manager.theme().getValue().accentScheme());
            assertEquals(List.of("teal", "purple"), manager.accentSchemes());

            Scene scene = new Scene(new StackPane(), 200, 100);
            manager.attach(scene);
            String darkUrl = NbfxTheme.class.getResource("themes/dark.css").toExternalForm();
            String tealUrl = AccentSchemes.url("teal", true);
            assertTrue(scene.getStylesheets().contains(darkUrl));
            assertTrue(scene.getStylesheets().contains(tealUrl));
            assertEquals(scene.getStylesheets().indexOf(darkUrl) + 1,
                    scene.getStylesheets().indexOf(tealUrl));

            manager.setAccentScheme("purple");
            assertEquals("purple", manager.theme().getValue().accentScheme());
            assertThrows(IllegalArgumentException.class, () -> manager.setAccentScheme("amber"));
            assertThrows(IllegalArgumentException.class, () -> manager.setAccentScheme("missing"));
            return null;
        });
    }

    @Test
    public void policyDefaultsDoNotBecomeUserSelections() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            assertNotNull(manager);
            clearStoredSelection();

            manager.configure(new ThemePolicy("product:a", "dark", ThemeMode.DARK, true,
                    List.of("teal")));
            assertEquals("dark", manager.theme().getValue().id());
            assertEquals(ThemeMode.DARK, manager.mode());
            assertEquals("teal", manager.theme().getValue().accentScheme());

            // A changed product default applies while the stored values were only defaults.
            manager.configure(new ThemePolicy("product:b", "light", ThemeMode.LIGHT, true,
                    List.of("purple")));
            assertEquals("light", manager.theme().getValue().id());
            assertEquals(ThemeMode.LIGHT, manager.mode());
            assertEquals("purple", manager.theme().getValue().accentScheme());

            manager.setTheme("dark");
            manager.setAccentScheme("purple");
            manager.configure(new ThemePolicy("product:c", "solarized-dark", ThemeMode.DARK, true,
                    List.of("teal", "purple")));
            assertEquals("user theme and accent survive", "dark",
                    manager.theme().getValue().id());
            assertEquals(ThemeMode.DARK, manager.mode());
            assertEquals("purple", manager.theme().getValue().accentScheme());

            manager.setAccentScheme("teal");
            manager.configure(new ThemePolicy("product:d", "solarized-dark", ThemeMode.DARK, true,
                    List.of("amber")));
            assertEquals("dark", manager.theme().getValue().id());
            assertEquals(ThemeMode.DARK, manager.mode());
            assertEquals("disallowed accent falls back to policy default", "amber",
                    manager.theme().getValue().accentScheme());
            manager.configure(new ThemePolicy("product:e", "solarized-dark", ThemeMode.DARK, true,
                    List.of("purple", "teal")));
            assertEquals("disallowed user accent is forgotten", "purple",
                    manager.theme().getValue().accentScheme());

            manager.configure(new ThemePolicy("product:fixed", "high-contrast", ThemeMode.DARK,
                    false, List.of("default")));
            assertEquals("high-contrast", manager.theme().getValue().id());
            assertEquals(ThemeMode.DARK, manager.mode());
            assertEquals("default", manager.theme().getValue().accentScheme());
            manager.configure(new ThemePolicy("product:selectable", "light", ThemeMode.LIGHT,
                    true, List.of("default", "teal")));
            assertEquals("fixed-policy values are not resurrected as user choices", "light",
                    manager.theme().getValue().id());
            assertEquals(ThemeMode.LIGHT, manager.mode());
            assertEquals("default", manager.theme().getValue().accentScheme());
            return null;
        });
    }

    @Test
    public void legacyStoredSelectionCountsAsUserChoice() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            assertNotNull(manager);
            clearStoredSelection();
            Preferences preferences = NbPreferences.forModule(NbfxTheme.class);
            preferences.put("theme", "dark");
            preferences.put("themeMode", ThemeMode.DARK.name());
            preferences.put("accentScheme", "amber");

            manager.configure(new ThemePolicy("product:legacy", "light", ThemeMode.LIGHT, true,
                    List.of("default", "amber")));
            assertEquals("dark", manager.theme().getValue().id());
            assertEquals(ThemeMode.DARK, manager.mode());
            assertEquals("amber", manager.theme().getValue().accentScheme());
            return null;
        });
    }

    @Test
    public void productPolicyPreservesExistingUserSelectionWhenSelectable()
            throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            assertNotNull(manager);
            clearStoredSelection();
            manager.setTheme("light");
            manager.setMode(ThemeMode.LIGHT);
            manager.setAccentScheme("purple");

            manager.configure(new ThemePolicy("product:theme", "dark", ThemeMode.DARK, true,
                    List.of("teal", "purple")));

            assertEquals("light", manager.theme().getValue().id());
            assertEquals(ThemeMode.LIGHT, manager.mode());
            assertEquals("purple", manager.theme().getValue().accentScheme());
            assertEquals(List.of("teal", "purple"), manager.accentSchemes());
            return null;
        });
    }

    @Test
    public void fixedProductPolicyEnforcesDefaultsAndRejectsMutation()
            throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            assertNotNull(manager);
            clearStoredSelection();
            manager.setTheme("light");
            manager.setMode(ThemeMode.LIGHT);
            manager.setAccentScheme("amber");

            ThemePolicy fixed = new ThemePolicy("product:fixed", "dark", ThemeMode.DARK, false,
                    List.of("teal", "purple"));
            manager.configure(fixed);

            assertEquals("dark", manager.theme().getValue().id());
            assertEquals(ThemeMode.DARK, manager.mode());
            assertEquals("teal", manager.theme().getValue().accentScheme());
            assertThrows(IllegalStateException.class, () -> manager.setTheme("light"));
            assertThrows(IllegalStateException.class, () -> manager.setMode(ThemeMode.LIGHT));
            assertThrows(IllegalStateException.class, () -> manager.setAccentScheme("teal"));
            assertThrows(IllegalStateException.class, () -> manager.setAccentScheme("purple"));
            assertThrows(IllegalArgumentException.class, () -> manager.setAccentScheme("amber"));

            ThemePolicy replacement = new ThemePolicy("product:other", "solarized-dark",
                    ThemeMode.DARK, false, List.of("default"));
            manager.configure(replacement);
            assertEquals(Optional.of(replacement), manager.policy());
            assertEquals("solarized-dark", manager.theme().getValue().id());
            assertEquals("default", manager.theme().getValue().accentScheme());
            assertEquals(List.of("default"), manager.accentSchemes());
            return null;
        });
    }

    @Test
    public void invalidProductPolicyFailsWithoutMutatingState() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            assertNotNull(manager);
            clearStoredSelection();
            manager.setTheme("light");
            manager.setMode(ThemeMode.LIGHT);
            manager.setAccentScheme("teal");
            Theme active = manager.theme().getValue();
            Optional<ThemePolicy> policyBefore = manager.policy();

            assertThrows(IllegalArgumentException.class, () -> manager.configure(
                    new ThemePolicy("bad:theme", "missing", ThemeMode.LIGHT, true,
                            List.of("teal"))));
            assertThrows(IllegalArgumentException.class, () -> manager.configure(
                    new ThemePolicy("bad:accent", "light", ThemeMode.LIGHT, true,
                            List.of("missing"))));
            assertThrows(IllegalArgumentException.class, () -> manager.configure(
                    new ThemePolicy("bad:pair", "dark", ThemeMode.LIGHT, true,
                            List.of("teal"))));
            assertThrows(IllegalArgumentException.class, () -> manager.configure(
                    new ThemePolicy("bad:alternate-missing", "light", ThemeMode.SYSTEM, true,
                            List.of("teal"), "missing")));
            assertThrows(IllegalArgumentException.class, () -> manager.configure(
                    new ThemePolicy("bad:alternate-scheme", "dark", ThemeMode.SYSTEM, true,
                            List.of("teal"), "solarized-dark")));
            assertEquals("light", manager.theme().getValue().id());
            assertEquals("teal", manager.theme().getValue().accentScheme());
            assertEquals(List.of("default", "teal", "purple", "amber"),
                    manager.accentSchemes());
            assertEquals(active, manager.theme().getValue());
            assertEquals(policyBefore, manager.policy());
            return null;
        });
    }

    @Test
    public void systemPolicyUsesMatchingDefaultThemeAndDisposeClearsPolicy()
            throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            assertNotNull(manager);
            clearStoredSelection();
            manager.configure(new ThemePolicy("product:system", "solarized-dark",
                    ThemeMode.SYSTEM, true, List.of("default")));
            boolean darkOs = javafx.application.Platform.getPreferences().getColorScheme()
                    == ColorScheme.DARK;
            assertEquals("SYSTEM follows OS and picks defaultTheme when its scheme matches",
                    darkOs ? "solarized-dark" : "light", manager.theme().getValue().id());
            manager.dispose();
            assertTrue("dispose clears the active product policy", manager.policy().isEmpty());
            return null;
        });
    }

    @Test
    public void pairedPolicyDefaultsFollowOsSchemeAndModeWithoutBecomingUserChoices()
            throws InterruptedException {
        SimpleObjectProperty<ColorScheme> scheme = new SimpleObjectProperty<>(ColorScheme.LIGHT);
        NbfxTheme.overridePlatformSchemeForTests(scheme);
        try {
            JavaFxTestSupport.onFx(() -> {
                ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
                assertNotNull(manager);
                clearStoredSelection();
                ThemePolicy paired = new ThemePolicy("product:paired", "light",
                        ThemeMode.SYSTEM, true, List.of("default"), "dark");
                manager.configure(paired);
                assertEquals(Optional.of(paired), manager.policy());
                assertEquals("light", manager.theme().getValue().id());
                assertEquals(ThemeMode.LIGHT, manager.theme().getValue().mode());
                assertEquals("configured selection remains SYSTEM", ThemeMode.SYSTEM,
                        manager.mode());

                Scene scene = new Scene(new StackPane(), 200, 100);
                manager.attach(scene);
                String lightUrl = NbfxTheme.class.getResource("themes/light.css")
                        .toExternalForm();
                String darkUrl = NbfxTheme.class.getResource("themes/dark.css")
                        .toExternalForm();
                assertTrue(scene.getStylesheets().contains(lightUrl));
                assertFalse(scene.getStylesheets().contains(darkUrl));

                scheme.set(ColorScheme.DARK);
                assertEquals("paired dark default follows a dark OS",
                        "dark", manager.theme().getValue().id());
                assertEquals(ThemeMode.DARK, manager.theme().getValue().mode());
                assertEquals("dark", NbfxTheme.selectedTheme());
                assertTrue(scene.getStylesheets().contains(darkUrl));
                assertFalse(scene.getStylesheets().contains(lightUrl));

                scheme.set(ColorScheme.LIGHT);
                assertEquals("paired light default follows a light OS",
                        "light", manager.theme().getValue().id());
                assertEquals("light", NbfxTheme.selectedTheme());

                manager.setTheme("solarized-dark");
                scheme.set(ColorScheme.DARK);
                scheme.set(ColorScheme.LIGHT);
                assertEquals("an explicit user theme is not overwritten by OS changes",
                        "solarized-dark", NbfxTheme.selectedTheme());

                clearStoredSelection();
                manager.configure(new ThemePolicy("product:modes", "light", ThemeMode.LIGHT,
                        true, List.of("default"), "dark"));
                assertEquals("light", manager.theme().getValue().id());
                manager.setMode(ThemeMode.DARK);
                assertEquals("concrete dark mode uses the paired dark default",
                        "dark", manager.theme().getValue().id());
                assertEquals(ThemeMode.DARK, manager.mode());
                manager.setMode(ThemeMode.SYSTEM);
                scheme.set(ColorScheme.LIGHT);
                assertEquals("switching to SYSTEM uses the OS-matched policy default",
                        "light", manager.theme().getValue().id());
                assertEquals(ThemeMode.SYSTEM, manager.mode());
                assertTrue("mode choice remains explicit while theme stays policy-seeded",
                        NbfxTheme.hasUserSelectedMode());
                assertFalse(NbfxTheme.hasUserSelectedTheme());
                return null;
            });
        } finally {
            NbfxTheme.overridePlatformSchemeForTests(null);
        }
    }

    @Test
    public void themeMenuReflectsPolicySelectionConstraints() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            assertNotNull(manager);
            clearStoredSelection();

            manager.configure(new ThemePolicy("product:menu-fixed", "dark", ThemeMode.DARK,
                    false, List.of("teal")));
            DynamicMenu dynamic = new ThemeMenuFactory().create(Lookup.EMPTY);
            Menu menu = (Menu) dynamic.items().get(0);
            List<RadioMenuItem> choices = menu.getItems().stream()
                    .filter(RadioMenuItem.class::isInstance)
                    .map(RadioMenuItem.class::cast).toList();
            assertEquals(3 + manager.themes().size(), choices.size());
            assertTrue("fixed policy disables mode/theme choices",
                    choices.stream().allMatch(RadioMenuItem::isDisable));
            Menu accents = (Menu) menu.getItems().getLast();
            assertTrue("fixed policy disables the accent submenu", accents.isDisable());
            assertEquals(1, accents.getItems().size());

            manager.configure(new ThemePolicy("product:menu-open", "light", ThemeMode.LIGHT,
                    true, List.of("teal", "amber")));
            dynamic = new ThemeMenuFactory().create(Lookup.EMPTY);
            menu = (Menu) dynamic.items().get(0);
            choices = menu.getItems().stream()
                    .filter(RadioMenuItem.class::isInstance)
                    .map(RadioMenuItem.class::cast).toList();
            assertTrue("user-selectable policy enables choices",
                    choices.stream().noneMatch(RadioMenuItem::isDisable));
            accents = (Menu) menu.getItems().getLast();
            assertFalse("user-selectable policy enables the accent submenu", accents.isDisable());
            assertEquals("menu exposes only shipped accents", 2, accents.getItems().size());
            assertTrue(accents.getItems().stream().noneMatch(item -> item.isDisable()));
            return null;
        });
    }

    @Test
    public void legacyStaticChangesUpdateTheManagerObservable() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            assertNotNull(manager);
            manager.setMode(ThemeMode.LIGHT);
            manager.setTheme("light");
            assertEquals("light", manager.theme().getValue().id());

            NbfxTheme.setTheme("dark");
            assertEquals("dark", manager.theme().getValue().id());
            NbfxTheme.setMode(ThemeMode.LIGHT);
            assertEquals("light", manager.theme().getValue().id());
            return null;
        });
    }

    @Test
    public void editingUserThemeInvalidatesCachedTokens() throws Exception {
        String previous = System.getProperty("netbeans.user");
        Path temporary = Files.createTempDirectory("nbfx-edited-theme-");
        Files.createDirectories(temporary);
        System.setProperty("netbeans.user", temporary.toString());
        Path folder = NbfxTheme.folder();
        assertNotNull("theme folder", folder);
        String id = "custom-edited-" + System.nanoTime();
        Path themeFile = folder.resolve(id + ".css");
        Files.writeString(themeFile, ".root, .nbfx-theme-scope {\n"
                + "    -nbfx-accent: #112233;\n"
                + "}\n");
        try {
            Pane scopeRoot = new Pane();
            AtomicReference<ThemeScope> scopeRef = new AtomicReference<>();
            JavaFxTestSupport.onFx(() -> {
                ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
                assertNotNull(manager);
                manager.setMode(ThemeMode.LIGHT);
                manager.setTheme(id);
                Theme theme = manager.theme().getValue();
                assertEquals(id, theme.id());
                assertEquals("#112233", theme.tokens().value("-nbfx-accent").orElseThrow());
                ThemeScope scope = manager.createScope(scopeRoot);
                scopeRef.set(scope);
                assertEquals("#112233", scope.tokens().value("-nbfx-accent").orElseThrow());
                return null;
            });
            Files.writeString(themeFile, ".root, .nbfx-theme-scope {\n"
                    + "    -nbfx-accent: #445566;\n"
                    + "}\n");
            String observed = null;
            String scopeObserved = null;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (System.nanoTime() < deadline) {
                String[] values = JavaFxTestSupport.onFx(() -> new String[] {
                    Lookup.getDefault().lookup(ThemeManager.class).theme().getValue()
                            .tokens().value("-nbfx-accent").orElse(null),
                    scopeRef.get().tokens().value("-nbfx-accent").orElse(null)
                });
                observed = values[0];
                scopeObserved = values[1];
                if ("#445566".equals(observed) && "#445566".equals(scopeObserved)) {
                    break;
                }
                Thread.sleep(100);
            }
            assertEquals("editing the user theme refreshes its cached tokens",
                    "#445566", observed);
            assertEquals("open scopes reapply edited user-theme tokens",
                    "#445566", scopeObserved);
            JavaFxTestSupport.onFx(() -> {
                scopeRef.get().close();
                return null;
            });
        } finally {
            Files.deleteIfExists(themeFile);
            try (Stream<Path> paths = Files.walk(temporary)) {
                paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException ignored) {
                    }
                });
            }
            if (previous == null) {
                System.clearProperty("netbeans.user");
            } else {
                System.setProperty("netbeans.user", previous);
            }
        }
    }

    @Test
    public void malformedTokenDeclarationDoesNotBreakThemeOrScope() throws Exception {
        String previous = System.getProperty("netbeans.user");
        Path temporary = Files.createTempDirectory("nbfx-malformed-theme-");
        Files.createDirectories(temporary);
        System.setProperty("netbeans.user", temporary.toString());
        Path folder = NbfxTheme.folder();
        assertNotNull("theme folder", folder);
        String id = "custom-malformed-" + System.nanoTime();
        Path themeFile = folder.resolve(id + ".css");
        String broken = "-nb" + "fx-broken";
        Files.writeString(themeFile, ".root, .nbfx-theme-scope {\n"
                + "    -nbfx-accent: #123456;\n"
                + "    " + broken + ": ;\n"
                + "}\n");
        try {
            JavaFxTestSupport.onFx(() -> {
                ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
                manager.setMode(ThemeMode.LIGHT);
                manager.setTheme(id);
                Theme theme = manager.theme().getValue();
                assertEquals(id, theme.id());
                assertEquals("#123456", theme.tokens().value("-nbfx-accent").orElseThrow());
                assertFalse("blank token is skipped",
                        theme.tokens().value(broken).isPresent());
                Pane root = new Pane();
                ThemeScope scope = manager.createScope(root);
                try {
                    assertEquals(id, scope.theme().id());
                } finally {
                    scope.close();
                }
                return null;
            });
        } finally {
            Files.deleteIfExists(themeFile);
            try (Stream<Path> paths = Files.walk(temporary)) {
                paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException ignored) {
                    }
                });
            }
            if (previous == null) {
                System.clearProperty("netbeans.user");
            } else {
                System.setProperty("netbeans.user", previous);
            }
        }
    }

    @Test
    public void scopeAppliesOnlyToItsRootAndFollowsLiveChanges() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            assertNotNull(manager);
            manager.setMode(ThemeMode.LIGHT);
            manager.setTheme("light");
            manager.setAccentScheme("default");

            StackPane hostRoot = new StackPane();
            StackPane scopeRoot = new StackPane();
            hostRoot.getChildren().add(scopeRoot);
            Scene hostScene = new Scene(hostRoot, 400, 300);
            String hostSheet = "file:/host/theme.css";
            hostScene.getStylesheets().add(hostSheet);
            java.util.List<String> hostSheets = java.util.List.copyOf(hostScene.getStylesheets());

            ThemeScope scope = manager.createScope(scopeRoot);
            try {
                assertEquals("light", scope.theme().id());
                assertTrue(scopeRoot.getStyleClass().contains("nbfx-theme-scope"));
                URL lightUrl = NbfxTheme.class.getResource("themes/light.css");
                URL controlsUrl = NbfxTheme.class.getResource("impl/controls.css");
                assertNotNull("controls stylesheet", controlsUrl);
                assertEquals("common control styles precede the scope theme",
                        controlsUrl.toExternalForm(), scopeRoot.getStylesheets().get(0));
                assertTrue(scopeRoot.getStylesheets().contains(lightUrl.toExternalForm()));
                assertTrue(scopeRoot.getStylesheets().containsAll(ThemeTokenRegistry.stylesheets()));
                assertEquals("host scene is untouched", hostSheets, hostScene.getStylesheets());

                Theme dark = manager.themes().stream()
                        .filter(theme -> "dark".equals(theme.id())).findFirst().orElseThrow();
                scope.setTheme(dark);
                assertEquals(ThemeMode.DARK, scope.theme().mode());
                URL darkUrl = NbfxTheme.class.getResource("themes/dark.css");
                assertTrue(scopeRoot.getStylesheets().contains(darkUrl.toExternalForm()));
                assertFalse(scopeRoot.getStylesheets().contains(lightUrl.toExternalForm()));
                assertFalse(scope.tokens().isEmpty());
                assertEquals("host scene is still untouched", hostSheets,
                        hostScene.getStylesheets());

                manager.setMode(ThemeMode.LIGHT);
                manager.setAccentScheme("purple");
                assertEquals("light", scope.theme().id());
                assertEquals("purple", scope.theme().accentScheme());
                assertEquals("#6B21A8", scope.tokens().value("-nbfx-accent").orElseThrow());
                assertTrue(scopeRoot.getStylesheets().contains(AccentSchemes.url("purple", false)));
                assertEquals("host scene is still untouched", hostSheets,
                        hostScene.getStylesheets());

                scope.close();
                assertFalse(scopeRoot.getStyleClass().contains("nbfx-theme-scope"));
                assertFalse(scopeRoot.getStylesheets().contains(lightUrl.toExternalForm()));
                assertTrue(scopeRoot.getStylesheets().isEmpty());
                assertEquals("host scene is still untouched", hostSheets,
                        hostScene.getStylesheets());
                scope.close();
                assertThrows(IllegalStateException.class, () -> scope.setTheme(dark));
            } finally {
                scope.close();
            }
            return null;
        });
    }

    @Test
    public void explicitThemeScopeIsIndependentOfManagerChanges() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            assertNotNull(manager);
            manager.setMode(ThemeMode.LIGHT);
            manager.setTheme("light");
            manager.setAccentScheme("default");
            Theme dark = manager.themes().stream()
                    .filter(theme -> "dark".equals(theme.id())).findFirst().orElseThrow();
            Pane root = new Pane();
            ThemeScope scope = manager.createScope(root, dark);
            try {
                assertEquals("dark", scope.theme().id());
                String darkUrl = NbfxTheme.class.getResource("themes/dark.css").toExternalForm();
                assertTrue(root.getStylesheets().contains(darkUrl));

                manager.setMode(ThemeMode.LIGHT);
                manager.setTheme("light");
                manager.setAccentScheme("teal");
                assertEquals("explicit scope does not follow manager changes",
                        "dark", scope.theme().id());
                assertFalse(root.getStylesheets().contains(AccentSchemes.url("teal", false)));

                Theme light = manager.themes().stream()
                        .filter(theme -> "light".equals(theme.id())).findFirst().orElseThrow();
                scope.setTheme(light);
                assertEquals("explicit scope accepts setTheme", "light", scope.theme().id());
                String lightUrl = NbfxTheme.class.getResource("themes/light.css").toExternalForm();
                assertTrue(root.getStylesheets().contains(lightUrl));
                assertFalse(root.getStylesheets().contains(darkUrl));
            } finally {
                scope.close();
            }
            assertFalse(root.getStyleClass().contains("nbfx-theme-scope"));
            return null;
        });
    }

    @Test
    public void explicitScopeDoesNotMutateRootForAMalformedTheme() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            manager.setMode(ThemeMode.LIGHT);
            manager.setTheme("light");
            Theme dark = manager.themes().stream()
                    .filter(theme -> "dark".equals(theme.id())).findFirst().orElseThrow();
            String darkUrl = NbfxTheme.class.getResource("themes/dark.css").toExternalForm();
            Theme malformed = new Theme() {
                @Override
                public String id() {
                    return "malformed";
                }

                @Override
                public String displayName() {
                    return "Malformed";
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
                public java.util.List<org.netbeans.api.nbfx.resources.ResourceRef> stylesheets() {
                    return java.util.List.of(org.netbeans.api.nbfx.resources.ResourceRef.of(
                            "org.netbeans.modules.nbfx.platform.theme",
                            "org/netbeans/modules/nbfx/platform/theme/themes/dark.css"));
                }

                @Override
                public org.netbeans.api.nbfx.theme.ThemeTokens tokens() {
                    throw new IllegalStateException("bad tokens");
                }
            };
            Pane root = new Pane();
            assertThrows(IllegalStateException.class, () -> manager.createScope(root, malformed));
            assertTrue("failed creation rolls back root stylesheets", root.getStylesheets().isEmpty());
            assertFalse(root.getStyleClass().contains("nbfx-theme-scope"));

            ThemeScope scope = manager.createScope(root, dark);
            try {
                assertThrows(IllegalStateException.class, () -> scope.setTheme(malformed));
                assertEquals("dark", scope.theme().id());
                assertTrue(root.getStylesheets().contains(darkUrl));
            } finally {
                scope.close();
            }
            return null;
        });
    }

    @Test
    public void scopeKeepsPreExistingHostClassesAndSheets() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            manager.setMode(ThemeMode.LIGHT);
            manager.setTheme("light");
            Pane root = new Pane();
            String hostSheet = "file:/host/pre.css";
            String controlsUrl = NbfxTheme.class.getResource("impl/controls.css").toExternalForm();
            String lightUrl = NbfxTheme.class.getResource("themes/light.css").toExternalForm();
            root.getStylesheets().addAll(hostSheet, controlsUrl, lightUrl);
            root.getStyleClass().add("nbfx-theme-scope");
            ThemeScope scope = manager.createScope(root);
            scope.close();
            assertTrue(root.getStyleClass().contains("nbfx-theme-scope"));
            assertTrue(root.getStylesheets().contains(hostSheet));
            assertEquals("pre-existing control sheet is not duplicated",
                    1, root.getStylesheets().stream().filter(controlsUrl::equals).count());
            assertTrue(root.getStylesheets().contains(lightUrl));
            return null;
        });
    }

    @Test
    public void uiMutationRequiresFxThread() throws InterruptedException {
        AtomicReference<Pane> rootRef = new AtomicReference<>();
        AtomicReference<Scene> sceneRef = new AtomicReference<>();
        AtomicReference<DialogPane> dialogRef = new AtomicReference<>();
        AtomicReference<ThemeScope> scopeRef = new AtomicReference<>();
        JavaFxTestSupport.onFx(() -> {
            ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
            manager.setMode(ThemeMode.LIGHT);
            manager.setTheme("light");
            manager.setAccentScheme("default");
            Pane root = new Pane();
            rootRef.set(root);
            sceneRef.set(new Scene(new StackPane(), 100, 100));
            dialogRef.set(new DialogPane());
            scopeRef.set(manager.createScope(root));
            return null;
        });
        assertFalse(Platform.isFxApplicationThread());
        ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
        ThemeScope scope = scopeRef.get();
        Pane root = rootRef.get();
        assertThrows(IllegalStateException.class, () -> manager.setTheme("dark"));
        assertThrows(IllegalStateException.class, () -> manager.setMode(ThemeMode.DARK));
        assertThrows(IllegalStateException.class, () -> manager.setAccentScheme("teal"));
        assertThrows(IllegalStateException.class, () -> manager.attach(sceneRef.get()));
        assertThrows(IllegalStateException.class, () -> manager.attach(dialogRef.get()));
        assertThrows(IllegalStateException.class, manager::install);
        assertThrows(IllegalStateException.class, manager::dispose);
        assertThrows(IllegalStateException.class, () -> manager.configure(
                new ThemePolicy("off:thread", "light", ThemeMode.LIGHT, true,
                        List.of("default"))));
        assertThrows(IllegalStateException.class, () -> manager.createScope(root));
        assertThrows(IllegalStateException.class, () -> manager.createScope(root, scope.theme()));
        assertThrows(IllegalStateException.class, () -> scope.setTheme(scope.theme()));
        assertThrows(IllegalStateException.class, scope::close);
        assertTrue("rejected close leaves the scope open",
                root.getStyleClass().contains("nbfx-theme-scope"));
        JavaFxTestSupport.onFx(() -> {
            scope.close();
            return null;
        });
        assertFalse(root.getStyleClass().contains("nbfx-theme-scope"));
        assertTrue(root.getStylesheets().isEmpty());
    }
}
