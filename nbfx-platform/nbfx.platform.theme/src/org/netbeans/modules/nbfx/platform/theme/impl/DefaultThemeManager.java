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
package org.netbeans.modules.nbfx.platform.theme.impl;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.application.ColorScheme;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.DialogPane;
import javafx.stage.Window;
import org.netbeans.api.nbfx.theme.Theme;
import org.netbeans.api.nbfx.theme.ThemeManager;
import org.netbeans.api.nbfx.theme.ThemeMode;
import org.netbeans.api.nbfx.theme.ThemePolicy;
import org.netbeans.api.nbfx.theme.ThemeScope;
import org.netbeans.modules.nbfx.platform.theme.NbfxTheme;
import org.openide.util.lookup.ServiceProvider;

/**
 * Default {@link ThemeManager} backed by the existing theme engine and bundled/overlay themes. It
 * keeps the observable active theme in sync with legacy {@code NbfxTheme} changes and applies the
 * selected accent scheme through the engine.
 */
@ServiceProvider(service = ThemeManager.class)
public final class DefaultThemeManager implements ThemeManager {

    private final ReadOnlyObjectWrapper<Theme> active = new ReadOnlyObjectWrapper<>(this, "theme");
    private final ReadOnlyObjectProperty<Theme> activeView = active.getReadOnlyProperty();
    /** Windows attached through {@link #attach(Window)}, with their scene listener. */
    private static final Logger LOG = Logger.getLogger(DefaultThemeManager.class.getName());
    private final Map<Window, ChangeListener<Scene>> attachedWindows = new WeakHashMap<>();
    private String lastKey;
    private volatile ThemePolicy policy;
    /** The OS color-scheme property observed while a product policy is active. */
    private ObservableValue<ColorScheme> schemeSource;
    private ChangeListener<ColorScheme> schemeListener;

    public DefaultThemeManager() {
        ThemeEvents.addListener(this::refreshFromEvent);
        DefaultThemeTokens.addInvalidationListener(this::refreshFromEvent);
        refresh();
    }

    private void refreshFromEvent() {
        if (Platform.isFxApplicationThread()) {
            refresh();
        } else {
            try {
                Platform.runLater(this::refresh);
            } catch (IllegalStateException ex) {
                refresh();
            }
        }
    }

    private synchronized void refresh() {
        String id = currentThemeId();
        String accent = AccentSchemes.id();
        ThemeMode mode = NbfxTheme.colorScheme(id) == ColorScheme.DARK
                ? ThemeMode.DARK : ThemeMode.LIGHT;
        String key = id + "|" + mode + "|" + accent;
        if (key.equals(lastKey) && active.get() != null) {
            return;
        }
        lastKey = key;
        DefaultThemeTokens.prefetch(id, accent, mode == ThemeMode.DARK);
        active.set(new DefaultTheme(id, NbfxTheme.displayName(id), mode, accent));
    }

    private static String currentThemeId() {
        try {
            return NbfxTheme.current();
        } catch (RuntimeException ex) {
            // JavaFX preferences may not be readable before the toolkit starts; fall back to
            // the selected/default files so lookup construction remains harmless.
            String selected = NbfxTheme.selectedTheme();
            return ThemeResources.themeUrl(selected) != null ? selected : NbfxTheme.defaultTheme();
        }
    }

    @Override
    public ObservableValue<Theme> theme() {
        return activeView;
    }

    @Override
    public void install() {
        requireFxThread();
        NbfxTheme.install();
    }

    @Override
    public void dispose() {
        requireFxThread();
        detachWindows();
        unsubscribeScheme();
        policy = null;
        NbfxTheme.dispose();
    }

    private void subscribeScheme() {
        if (schemeSource != null) {
            return;
        }
        try {
            ObservableValue<ColorScheme> source = NbfxTheme.platformSchemeProperty();
            ChangeListener<ColorScheme> listener = (observable, was, now) ->
                    onPlatformSchemeChanged(now);
            source.addListener(listener);
            schemeSource = source;
            schemeListener = listener;
        } catch (RuntimeException ex) {
            LOG.log(Level.FINE, "Cannot follow OS color-scheme changes", ex);
        }
    }

    private void unsubscribeScheme() {
        if (schemeSource != null && schemeListener != null) {
            try {
                schemeSource.removeListener(schemeListener);
            } catch (RuntimeException ex) {
                LOG.log(Level.FINE, "Cannot stop following OS color-scheme changes", ex);
            }
        }
        schemeSource = null;
        schemeListener = null;
    }

    private void onPlatformSchemeChanged(ColorScheme scheme) {
        ThemePolicy current = policy;
        if (current == null || NbfxTheme.mode() != ThemeMode.SYSTEM
                || NbfxTheme.hasUserSelectedTheme()) {
            refresh();
            return;
        }
        String desired = policyDefaultForScheme(current, scheme);
        if (desired != null && !desired.equals(NbfxTheme.selectedTheme())) {
            boolean modeChoice = NbfxTheme.hasUserSelectedMode();
            NbfxTheme.selectTheme(desired, ThemeMode.SYSTEM);
            NbfxTheme.setUserSelections(false, modeChoice);
        }
        refresh();
    }

    private static ColorScheme schemeForMode(ThemeMode mode) {
        if (mode == ThemeMode.SYSTEM) {
            return NbfxTheme.platformColorScheme();
        }
        return mode == ThemeMode.DARK ? ColorScheme.DARK : ColorScheme.LIGHT;
    }

    /**
     * The policy default for {@code scheme}: {@code defaultTheme} when its scheme matches,
     * otherwise {@code alternateDefaultTheme} when present and matching, otherwise the main
     * default (whose mismatch falls back to the matching brand palette).
     */
    private static String policyDefaultForScheme(ThemePolicy policy, ColorScheme scheme) {
        if (NbfxTheme.colorScheme(policy.defaultTheme()) == scheme) {
            return policy.defaultTheme();
        }
        String alternate = policy.alternateDefaultTheme();
        if (alternate != null && NbfxTheme.colorScheme(alternate) == scheme) {
            return alternate;
        }
        return policy.defaultTheme();
    }

    private void detachWindows() {
        List<Window> windows = new ArrayList<>(attachedWindows.keySet());
        for (Window window : windows) {
            ChangeListener<Scene> listener = attachedWindows.remove(window);
            if (window != null && listener != null) {
                window.sceneProperty().removeListener(listener);
            }
        }
    }

    @Override
    public boolean isInstalled() {
        return NbfxTheme.isInstalled();
    }

    @Override
    public List<Theme> themes() {
        List<Theme> result = new ArrayList<>();
        for (String id : NbfxTheme.themes()) {
            ThemeMode mode = NbfxTheme.colorScheme(id) == ColorScheme.DARK
                    ? ThemeMode.DARK : ThemeMode.LIGHT;
            result.add(new DefaultTheme(id, NbfxTheme.displayName(id), mode, AccentSchemes.id()));
        }
        return List.copyOf(result);
    }

    @Override
    public List<String> accentSchemes() {
        ThemePolicy current = policy;
        if (current == null) {
            return AccentSchemes.schemes();
        }
        return current.shippedAccents().isEmpty()
                ? List.of(AccentSchemes.DEFAULT) : current.shippedAccents();
    }

    @Override
    public synchronized void configure(ThemePolicy policy) {
        requireFxThread();
        Objects.requireNonNull(policy, "policy");
        List<String> themes = NbfxTheme.themes();
        if (!themes.contains(policy.defaultTheme())) {
            throw new IllegalArgumentException("Unknown default theme '" + policy.defaultTheme()
                    + "' in theme policy '" + policy.id() + "' (available: "
                    + String.join(", ", themes) + ")");
        }
        List<String> allowedAccents = policy.shippedAccents().isEmpty()
                ? List.of(AccentSchemes.DEFAULT) : policy.shippedAccents();
        for (String accent : allowedAccents) {
            if (!AccentSchemes.schemes().contains(accent)) {
                throw new IllegalArgumentException("Unknown accent scheme '" + accent
                        + "' in theme policy '" + policy.id() + "' (available: "
                        + String.join(", ", AccentSchemes.schemes()) + ")");
            }
        }
        String defaultScheme = NbfxTheme.colorScheme(policy.defaultTheme()) == ColorScheme.DARK
                ? "DARK" : "LIGHT";
        if (policy.mode() != ThemeMode.SYSTEM && policy.mode() != null) {
            ThemeMode themeMode = NbfxTheme.colorScheme(policy.defaultTheme()) == ColorScheme.DARK
                    ? ThemeMode.DARK : ThemeMode.LIGHT;
            if (themeMode != policy.mode()) {
                throw new IllegalArgumentException("Default theme '" + policy.defaultTheme()
                        + "' has " + themeMode + " color scheme but theme policy '" + policy.id()
                        + "' selects " + policy.mode() + " mode");
            }
        }
        String alternate = policy.alternateDefaultTheme();
        if (alternate != null) {
            if (!themes.contains(alternate)) {
                throw new IllegalArgumentException("Unknown alternate default theme '" + alternate
                        + "' in theme policy '" + policy.id() + "' (available: "
                        + String.join(", ", themes) + ")");
            }
            String alternateScheme = NbfxTheme.colorScheme(alternate) == ColorScheme.DARK
                    ? "DARK" : "LIGHT";
            if (defaultScheme.equals(alternateScheme)) {
                throw new IllegalArgumentException("Alternate default theme '" + alternate
                        + "' has " + alternateScheme + " color scheme but policy '"
                        + policy.id() + "' default theme '" + policy.defaultTheme()
                        + "' also has " + defaultScheme);
            }
        }
        String selectedTheme = NbfxTheme.selectedTheme();
        boolean keepTheme = policy.userSelectable()
                && NbfxTheme.hasUserSelectedTheme()
                && themes.contains(selectedTheme);
        String theme = keepTheme ? selectedTheme
                : policyDefaultForScheme(policy, schemeForMode(policy.mode()));
        boolean keepMode = policy.userSelectable() && NbfxTheme.hasUserSelectedMode();
        ThemeMode mode = keepMode ? NbfxTheme.mode() : policy.mode();
        String selectedAccent = AccentSchemes.id();
        boolean keepAccent = policy.userSelectable()
                && AccentSchemes.hasUserSelection()
                && allowedAccents.contains(selectedAccent);
        String accent = keepAccent ? selectedAccent : allowedAccents.getFirst();
        this.policy = policy;
        unsubscribeScheme();
        subscribeScheme();
        AccentSchemes.setId(accent);
        AccentSchemes.setUserSelected(keepAccent);
        NbfxTheme.selectTheme(theme, mode);
        NbfxTheme.setUserSelections(keepTheme, keepMode);
        refresh();
    }

    @Override
    public Optional<ThemePolicy> policy() {
        return Optional.ofNullable(policy);
    }

    @Override
    public ThemeMode mode() {
        return NbfxTheme.mode();
    }

    @Override
    public void setTheme(String id) {
        requireFxThread();
        Objects.requireNonNull(id, "id");
        requireUserSelectable("theme");
        if (!NbfxTheme.themes().contains(id)) {
            throw new IllegalArgumentException("Unknown theme '" + id + "' (available: "
                    + String.join(", ", NbfxTheme.themes()) + ")");
        }
        NbfxTheme.setTheme(id);
        refresh();
    }

    @Override
    public void setMode(ThemeMode mode) {
        requireFxThread();
        Objects.requireNonNull(mode, "mode");
        requireUserSelectable("mode");
        NbfxTheme.setMode(mode);
        ThemePolicy current = policy;
        if (current != null && !NbfxTheme.hasUserSelectedTheme()) {
            String desired = policyDefaultForScheme(current, schemeForMode(mode));
            if (desired != null && !desired.equals(NbfxTheme.selectedTheme())) {
                NbfxTheme.selectTheme(desired, mode);
                NbfxTheme.setUserSelections(false, true);
            }
        }
        refresh();
    }

    @Override
    public void setAccentScheme(String id) {
        requireFxThread();
        Objects.requireNonNull(id, "accentScheme");
        List<String> allowed = accentSchemes();
        if (!allowed.contains(id)) {
            ThemePolicy current = policy;
            throw new IllegalArgumentException("Accent scheme '" + id + "' is not available"
                    + (current == null ? "" : " for product policy '" + current.id() + "'")
                    + " (available: " + String.join(", ", allowed) + ")");
        }
        requireUserSelectable("accent scheme");
        String scheme = AccentSchemes.require(id);
        boolean changed = !scheme.equals(AccentSchemes.id());
        AccentSchemes.setId(scheme);
        AccentSchemes.setUserSelected(true);
        if (!changed) {
            return;
        }
        // Reapplies the engine to every known scene and fires the theme change event.
        NbfxTheme.reapply();
        refresh();
    }

    @Override
    public void attach(Window window) {
        requireFxThread();
        Objects.requireNonNull(window, "window");
        if (!attachedWindows.containsKey(window)) {
            ChangeListener<Scene> listener = (observable, oldScene, scene) -> {
                if (scene != null) {
                    NbfxTheme.apply(scene);
                }
            };
            attachedWindows.put(window, listener);
            window.sceneProperty().addListener(listener);
        }
        if (window.getScene() != null) {
            NbfxTheme.apply(window.getScene());
        }
    }

    @Override
    public void attach(Scene scene) {
        requireFxThread();
        Objects.requireNonNull(scene, "scene");
        NbfxTheme.apply(scene);
    }

    @Override
    public void attach(DialogPane dialogPane) {
        requireFxThread();
        Objects.requireNonNull(dialogPane, "dialogPane");
        NbfxTheme.apply(dialogPane);
    }

    @Override
    public ThemeScope createScope(Parent root) {
        Objects.requireNonNull(root, "root");
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException("ThemeScope requires the JavaFX Application Thread");
        }
        Theme current = active.get();
        if (current == null) {
            refresh();
            current = active.get();
        }
        return new ThemeScopeImpl(root, current, theme());
    }

    @Override
    public ThemeScope createScope(Parent root, Theme theme) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(theme, "theme");
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException("ThemeScope requires the JavaFX Application Thread");
        }
        return new ThemeScopeImpl(root, theme, null);
    }

    private void requireUserSelectable(String what) {
        ThemePolicy current = policy;
        if (current != null && !current.userSelectable()) {
            throw new IllegalStateException("The product theme policy '" + current.id()
                    + "' does not allow changing the " + what);
        }
    }

    private static void requireFxThread() {
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException("ThemeManager UI mutation requires the JavaFX Application Thread");
        }
    }
}
