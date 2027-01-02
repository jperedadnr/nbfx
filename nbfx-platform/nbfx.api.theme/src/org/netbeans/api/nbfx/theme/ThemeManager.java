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
package org.netbeans.api.nbfx.theme;

import java.util.List;
import java.util.Optional;
import javafx.beans.value.ObservableValue;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.DialogPane;
import javafx.stage.Window;

/**
 * Application theme manager: the available themes, the live active theme, mode/accent selection,
 * application installation, scene/window/dialog attachment and scoped subtree themes. The manager
 * is published as a service; all UI-mutating methods must run on the JavaFX Application Thread and
 * reject other threads.
 *
 * @since 1.0
 */
public interface ThemeManager {

    /**
     * Scene property holding the active theme stylesheet URL when a theme is applied to the scene.
     * Components that cache CSS colors listen for changes of this property. The value is removed
     * when no theme stylesheet is available.
     *
     * @since 1.2
     */
    String SCENE_THEME_PROPERTY = "nbfx.theme.url";

    /**
     * The live active theme, including the effective mode and accent scheme.
     *
     * @since 1.0
     */
    ObservableValue<Theme> theme();

    /**
     * The available themes in stable display order (default first).
     *
     * @since 1.0
     */
    List<Theme> themes();

    /**
     * The available accent scheme ids in stable order, with {@code default} first.
     *
     * @since 1.0
     */
    List<String> accentSchemes();

    /**
     * The configured color-mode selection ({@code SYSTEM}, {@code LIGHT} or {@code DARK}).
     *
     * @since 1.2
     */
    ThemeMode mode();

    /**
     * Applies a product theme policy. Its default theme, mode and first shipped accent seed a
     * fresh profile; existing explicit user selections are preserved when
     * {@link ThemePolicy#userSelectable()} is {@code true}. Policy-seeded defaults are not treated
     * as user choices, so a later policy default change applies unless the user explicitly chose a
     * value; stored selections from before selection tracking existed count as user choices. When
     * selection is not user-selectable, the policy defaults are enforced, previous user-choice
     * markers are cleared and theme/mode/accent mutations are rejected. Accent selection is
     * limited to the policy's shipped accents (an empty list exposes only {@code default}); theme
     * selection exposes all available themes unless fixed. A concrete {@code LIGHT}/{@code DARK}
     * mode requires a {@code defaultTheme} whose color scheme matches it; with {@code SYSTEM} the
     * OS selects light/dark and the matching {@code defaultTheme} or
     * {@link ThemePolicy#alternateDefaultTheme()} is used, falling back to the matching brand
     * palette when neither matches. The manager follows live OS scheme changes for a
     * policy-seeded theme until the user explicitly chooses a theme; changing to a concrete or
     * {@code SYSTEM} mode likewise picks the policy default for that scheme. Validation completes
     * before any state changes. Must run on the JavaFX Application Thread. Standalone application
     * roots call this; embedded shells let the host own the theme.
     *
     * @param policy the product theme policy; never {@code null}
     * @throws IllegalArgumentException when the default theme or a shipped accent is unknown or
     *         the default theme's scheme does not match a concrete mode
     * @since 1.3
     */
    void configure(ThemePolicy policy);

    /**
     * The active product theme policy, or empty when none has been configured.
     *
     * @return the active policy, if any
     * @since 1.3
     */
    Optional<ThemePolicy> policy();

    /**
     * Selects a theme by id; an unknown id or a fixed product policy is an error.
     *
     * @since 1.0
     */
    void setTheme(String id);

    /**
     * Selects the color mode ({@code SYSTEM}, {@code LIGHT} or {@code DARK}).
     *
     * @since 1.0
     */
    void setMode(ThemeMode mode);

    /**
     * Selects a shipped accent scheme; the default scheme id is {@code default}. An accent not
     * shipped by the active product policy or a fixed product policy is an error.
     *
     * @since 1.0
     */
    void setAccentScheme(String id);

    /**
     * Installs application-wide theme application: follows the OS color scheme and applies the
     * active theme to windows shown later. Idempotent; must run on the JavaFX Application Thread.
     * Embedded hosts do not call this method.
     *
     * @since 1.2
     */
    void install();

    /**
     * Releases application-wide theme listeners, window/dialog attachment listeners and tracked
     * scenes, and clears the active product policy. Idempotent; must run on the JavaFX Application
     * Thread.
     *
     * @since 1.2
     */
    void dispose();

    /**
     * Whether application-wide theme application is installed by {@link #install()}.
     *
     * @return {@code true} while installed
     * @since 1.2
     */
    boolean isInstalled();

    /**
     * Applies the active theme to a window and keeps it following live changes. Must run on the
     * JavaFX Application Thread.
     *
     * @since 1.0
     */
    void attach(Window window);

    /**
     * Applies the active theme to a scene and keeps it following live changes. This does not
     * install application-wide window following; call {@link #install()} for that. Must run on the
     * JavaFX Application Thread.
     *
     * @since 1.0
     */
    void attach(Scene scene);

    /**
     * Applies the active theme to a dialog pane and its future scene. Must run on the JavaFX
     * Application Thread.
     *
     * @since 1.2
     */
    void attach(DialogPane dialogPane);

    /**
     * Attaches {@code scene} only when application-wide theme application is installed; otherwise
     * leaves it untouched. Used by optional popups and dialogs that must stay theme-neutral in
     * embedded hosts. Must run on the JavaFX Application Thread when installed.
     *
     * @since 1.2
     */
    default void attachIfInstalled(Scene scene) {
        if (isInstalled()) {
            attach(scene);
        }
    }

    /**
     * Attaches {@code dialogPane} only when application-wide theme application is installed;
     * otherwise leaves it untouched. Used by optional dialogs that must stay theme-neutral in
     * embedded hosts. Must run on the JavaFX Application Thread when installed.
     *
     * @since 1.2
     */
    default void attachIfInstalled(DialogPane dialogPane) {
        if (isInstalled()) {
            attach(dialogPane);
        }
    }

    /**
     * Creates a theme scope on {@code root} using the manager's active theme; the scope follows
     * later manager theme/accent changes and never changes the host scene.
     *
     * @since 1.0
     */
    ThemeScope createScope(Parent root);

    /**
     * Creates a theme scope on {@code root} using the explicit {@code theme} instead of the
     * manager's active theme. The scope does not follow later manager changes; it changes only via
     * {@link ThemeScope#setTheme(Theme)} and never changes the host scene. This is the host-owned
     * theming hook used by embedded content.
     *
     * @since 1.1
     */
    ThemeScope createScope(Parent root, Theme theme);
}
