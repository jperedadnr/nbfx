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
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.WeakHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;
import javafx.application.ColorScheme;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.scene.Scene;
import javafx.scene.control.DialogPane;
import javafx.stage.Window;
import javafx.util.Subscription;
import org.netbeans.api.nbfx.theme.ThemeManager;
import org.netbeans.api.nbfx.theme.ThemeMode;
import org.netbeans.modules.nbfx.platform.theme.impl.AccentSchemes;
import org.netbeans.modules.nbfx.platform.theme.impl.ThemeEvents;
import org.netbeans.modules.nbfx.platform.theme.impl.ThemeResources;
import org.openide.modules.Places;
import org.openide.util.NbPreferences;

/**
 * The shell's color theme. The bundled themes ship with this module, themes declared with
 * {@code @ThemeRegistration} contribute their class-relative stylesheets, and a theme with the
 * same id in the optional {@code nbfx-themes} folder of the user directory overlays the bundled
 * or registered stylesheet. A theme file defines every color on {@code .root}.
 * <p>
 * The mode follows the JavaFX platform color scheme, and every scene gets the theme's own
 * {@link ColorScheme} so the native title bar matches the application theme. Component token
 * defaults are added before the theme, so a theme that predates a component still gets a working
 * fallback and a missing theme file cannot leave the scene without colors.
 * <p>
 * Internal engine facade: {@code platform.theme} exports no package. Application and component
 * code use the {@link ThemeManager} service, {@link org.netbeans.api.nbfx.theme.ThemeScope} and
 * {@link org.netbeans.api.nbfx.theme.HostTheme} contracts in {@code api.theme}.
 *
 * @since 1.0
 */
public final class NbfxTheme {

    /**
     * Name of the optional folder, inside the user directory, that overlays the bundled themes.
     * A user folder that is missing or cannot be created is not an error: the bundled themes
     * remain available.
     */
    public static final String FOLDER = "nbfx-themes";

    private static final String EXTENSION = ".css";
    static final String TEMPLATE = "template";
    private static final String PREFERENCE_KEY = "theme";
    private static final String MODE_KEY = "themeMode";
    private static final String USER_THEME_KEY = "theme.userSelected";
    private static final String USER_MODE_KEY = "themeMode.userSelected";
    private static final String SIDECAR_SUFFIX = ".properties";
    /**
     * Scene property holding the URL of the theme stylesheet applied to the scene. It changes
     * whenever the theme changes, so a component that caches resolved colors (the rich text
     * area's styled segments do) can listen to {@code scene.getProperties()} and rebuild.
     */
    public static final String THEME_URL_KEY = ThemeManager.SCENE_THEME_PROPERTY;
    private static final String THEMES_RESOURCE = "themes/";

    private static final Logger LOG = Logger.getLogger(NbfxTheme.class.getName());

    private static final Properties BRAND = loadBrand();
    private static final String DEFAULT_THEME_KEY = "theme.default";
    private static final String BUNDLED_KEY = "theme.bundled";
    private static final String FOLLOW_SYSTEM_KEY = "theme.followSystem";
    private static final String LIGHT_THEME_KEY = "theme.light";
    private static final String DARK_THEME_KEY = "theme.dark";
    private static final String SCHEME_PREFIX = "theme.scheme.";

    /**
     * Stylesheets every scene gets, whatever module created its window: the look of the standard
     * controls. They go ahead of the scene's own stylesheets, so a component sheet, the theme and
     * the brand sheets still override them.
     */
    private static final List<String> COMMON_STYLESHEETS = List.of(
            Objects.requireNonNull(NbfxTheme.class.getResource("impl/controls.css"),
                    "impl/controls.css").toExternalForm());

    private static final Map<Scene, Boolean> SCENES =
            Collections.synchronizedMap(new WeakHashMap<>());
    /** Dialog panes already listening for their future scene, with the listener to remove. */
    private static final Map<DialogPane, ChangeListener<Scene>> DIALOG_PANES =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static Subscription platformSubscription;
    /**
     * Counts the theme being installed and being taken away: what was asked for under one
     * count is not done under another, with or without an installation at either.
     */
    private static long installations;
    /** Test override for the platform color-scheme property; {@code null} uses JavaFX's. */
    private static volatile ObservableValue<ColorScheme> platformSchemeOverride;
    /** The windows installed on: the platform's, or a test's. */
    private static ObservableList<Window> listenedWindows;
    /** Whether {@link #WINDOWS} is on {@link #listenedWindows} yet. */
    private static boolean windowsListened;
    private static boolean warnedAboutUserDirectory;
    /**
     * Themes every window as it is shown: dialogs and popups of any module, not only the shell's.
     * They get the common control styles the same way. A window that cannot be themed is logged
     * and left: the others shown with it are themed all the same, and the list goes on telling
     * its other listeners.
     */
    private static final ListChangeListener<Window> WINDOWS = change -> {
        while (change.next()) {
            if (change.wasAdded()) {
                for (Window window : change.getAddedSubList()) {
                    // Each apart from the others, and the list goes on telling its other listeners.
                    themeApart(window);
                }
            }
        }
    };

    private NbfxTheme() {
    }

    /**
     * Installs the OS color-scheme listener and the window listener, and themes the windows there
     * are; idempotent. Asked for again from within - a scene applied to under a theme that
     * follows the system - it returns at once.
     * <p>
     * Each window is themed apart from the others, those there are as those shown later: one
     * that cannot be themed is logged, the others are themed and the theme stays installed.
     * <p>
     * What fails otherwise - the scheme, or the windows that cannot be listened to or gone
     * through - on the FX thread leaves the theme not installed: the listeners are taken back,
     * the windows reached before it keep the theme, and the next call installs again and themes
     * the others. Off it the windows are themed later, on the FX thread; a failure there is
     * logged, the theme stays installed, and the windows it did not reach are themed when the
     * theme is next applied to them. Nothing deferred there outlives the installation: disposed
     * before the FX thread gets to it, neither the windows nor the scenes are themed, and the
     * theme is not installed again.
     */
    public static synchronized void install() {
        install(platformSchemeProperty(), Window.getWindows());
    }

    /**
     * The platform OS color-scheme property, or the test override when installed. Internal
     * helper shared by the manager so both follow the same source.
     */
    public static ObservableValue<ColorScheme> platformSchemeProperty() {
        ObservableValue<ColorScheme> override = platformSchemeOverride;
        return override != null ? override : Platform.getPreferences().colorSchemeProperty();
    }

    /** The current platform OS color scheme, or the test override when installed. */
    public static ColorScheme platformColorScheme() {
        return platformSchemeProperty().getValue();
    }

    /** Installs a test color-scheme property; {@code null} restores the platform's. */
    static void overridePlatformSchemeForTests(ObservableValue<ColorScheme> scheme) {
        platformSchemeOverride = scheme;
    }

    /**
     * Installs on the scheme and the windows given instead of the platform's; for tests, which
     * cannot make those fail.
     */
    static synchronized void install(ObservableValue<ColorScheme> scheme, ObservableList<Window> windows) {
        if (platformSubscription != null) {
            return;
        }
        // Added and taken back by hand: subscribe() tells the listener before it hands back the
        // subscription, and a failure then would leave the listener behind.
        ChangeListener<ColorScheme> onScheme = (observable, was, now) -> onPlatformSchemeChanged();
        scheme.addListener(onScheme);
        // Known as installed before it is told: what the first notification applies - to the
        // scenes there are, when the theme follows the system - installs again.
        platformSubscription = () -> scheme.removeListener(onScheme);
        installations++;
        listenedWindows = windows;
        try {
            onPlatformSchemeChanged();
            if (Platform.isFxApplicationThread()) {
                applyToWindows(windows);
            } else {
                Subscription installed = platformSubscription;
                Platform.runLater(() -> {
                    synchronized (NbfxTheme.class) {
                        if (platformSubscription != installed) {
                            // Disposed, or installed again, meanwhile: not of this installation.
                            return;
                        }
                        try {
                            applyToWindows(windows);
                        } catch (RuntimeException | LinkageError | AssertionError ex) {
                            // Of the list, not of one window: those are caught each by itself.
                            LOG.log(Level.WARNING, "Cannot theme the windows there are; the theme stays"
                                    + " installed, and the windows not reached are themed when it is"
                                    + " next applied to them", ex);
                        }
                    }
                });
            }
        } catch (RuntimeException | Error ex) {
            // Not installed after all: the next one that asks tries again. What it failed with is
            // what is thrown, and says what else failed as it was taken back.
            try {
                uninstall();
            } catch (RuntimeException | Error left) {
                if (left != ex) {
                    ex.addSuppressed(left);
                }
            }
            throw ex;
        }
    }

    /** Listens to {@code windows} for those shown later, and themes those there are. */
    private static void applyToWindows(ObservableList<Window> windows) {
        windows.addListener(WINDOWS);
        windowsListened = true;
        for (Window window : windows) {
            themeApart(window);
        }
    }

    /**
     * Themes {@code window}, and logs what it fails with instead of throwing it: a window that
     * cannot be themed does not keep the others from it, nor uninstalls the theme for them. An
     * Error of a stylesheet or of a class that is not there is caught as a failure of any other
     * kind; not one of the machine itself - no memory, no stack.
     */
    private static void themeApart(Window window) {
        try {
            applyToWindow(window);
        } catch (RuntimeException | LinkageError | AssertionError ex) {
            LOG.log(Level.WARNING, "Cannot theme the window " + window + "; the others are themed", ex);
        }
    }

    /** Whether application-wide theme listeners are currently installed. */
    public static synchronized boolean isInstalled() {
        return platformSubscription != null;
    }

    /**
     * Disposes the listeners and forgets tracked scenes: also when a listener cannot be taken
     * back, which is then thrown once the rest is done.
     */
    public static synchronized void dispose() {
        try {
            uninstall();
        } finally {
            SCENES.clear();
            detachDialogPanes();
        }
    }

    /** Stops listening to dialog panes attached through {@link #apply(DialogPane)}. */
    private static void detachDialogPanes() {
        List<DialogPane> panes = new ArrayList<>();
        List<ChangeListener<Scene>> listeners = new ArrayList<>();
        synchronized (DIALOG_PANES) {
            for (Map.Entry<DialogPane, ChangeListener<Scene>> entry : DIALOG_PANES.entrySet()) {
                if (entry.getKey() != null) {
                    panes.add(entry.getKey());
                    listeners.add(entry.getValue());
                }
            }
            DIALOG_PANES.clear();
        }
        for (int i = 0; i < panes.size(); i++) {
            panes.get(i).sceneProperty().removeListener(listeners.get(i));
        }
    }

    /**
     * Not installed from here on, whatever taking the listeners back does: each of the two is
     * asked to go though the other fails, and the next call installs anew.
     */
    private static void uninstall() {
        Subscription subscription = platformSubscription;
        ObservableList<Window> windows = windowsListened ? listenedWindows : null;
        platformSubscription = null;
        installations++;
        windowsListened = false;
        listenedWindows = null;
        try {
            if (subscription != null) {
                subscription.unsubscribe();
            }
        } finally {
            if (windows != null) {
                windows.removeListener(WINDOWS);
            }
        }
    }

    private static void applyToWindow(Window window) {
        Scene scene = window.getScene();
        if (scene != null) {
            apply(scene);
        }
    }

    /** The configured theme mode. */
    public static ThemeMode mode() {
        String value = NbPreferences.forModule(NbfxTheme.class)
                .get(MODE_KEY, defaultMode().name());
        try {
            return ThemeMode.valueOf(value);
        } catch (IllegalArgumentException ex) {
            return defaultMode();
        }
    }

    /** Sets the user-chosen mode and reapplies the theme to every known scene. */
    public static void setMode(ThemeMode mode) {
        Objects.requireNonNull(mode);
        NbPreferences.forModule(NbfxTheme.class).put(MODE_KEY, mode.name());
        setUserSelectedMode(true);
        reapply();
    }

    /** The theme id the user last chose, or the brand default. */
    public static String selectedTheme() {
        return NbPreferences.forModule(NbfxTheme.class).get(PREFERENCE_KEY, defaultTheme());
    }

    /** The theme file actually used, considering the mode and the OS scheme. */
    public static String current() {
        return existingTheme(effectiveTheme());
    }

    /** The theme mode implied by {@code id}; user themes without metadata are light. */
    public static ColorScheme colorScheme(String id) {
        String brand = BRAND.getProperty(SCHEME_PREFIX + id, "");
        if (!brand.isBlank()) {
            try {
                return ColorScheme.valueOf(brand.trim().toUpperCase());
            } catch (IllegalArgumentException ex) {
                // Fall through to the registered metadata/sidecar/default.
            }
        }
        ThemeRegistry.RegisteredTheme registered = ThemeRegistry.find(id).orElse(null);
        if (registered != null) {
            return registered.mode() == ThemeMode.DARK ? ColorScheme.DARK : ColorScheme.LIGHT;
        }
        Path folder = folder();
        Path sidecar = folder == null ? null : folder.resolve(id + SIDECAR_SUFFIX);
        if (sidecar != null && Files.isRegularFile(sidecar)) {
            Properties properties = new Properties();
            try (InputStream in = Files.newInputStream(sidecar)) {
                properties.load(in);
                String scheme = properties.getProperty("scheme", "");
                if (!scheme.isBlank()) {
                    return ColorScheme.valueOf(scheme.trim().toUpperCase());
                }
            } catch (IOException | IllegalArgumentException ex) {
                // Fall through to the default.
            }
        }
        String lower = id.toLowerCase();
        return lower.contains("dark") || lower.contains("high-contrast")
                ? ColorScheme.DARK : ColorScheme.LIGHT;
    }

    /** The theme used when none has been chosen, or when the chosen file no longer exists. */
    public static String defaultTheme() {
        return BRAND.getProperty(DEFAULT_THEME_KEY, "light").trim();
    }

    private static ThemeMode defaultMode() {
        return Boolean.parseBoolean(BRAND.getProperty(FOLLOW_SYSTEM_KEY, "true"))
                ? ThemeMode.SYSTEM
                : colorScheme(defaultTheme()) == ColorScheme.DARK ? ThemeMode.DARK : ThemeMode.LIGHT;
    }

    private static String effectiveTheme() {
        ThemeMode mode = mode();
        if (mode == ThemeMode.SYSTEM) {
            ColorScheme scheme = platformColorScheme();
            String selected = selectedTheme();
            if (colorScheme(selected) == scheme) {
                return selected;
            }
            return scheme == ColorScheme.DARK
                    ? BRAND.getProperty(DARK_THEME_KEY, "dark").trim()
                    : BRAND.getProperty(LIGHT_THEME_KEY, "light").trim();
        }
        String selected = selectedTheme();
        ColorScheme wanted = mode == ThemeMode.DARK ? ColorScheme.DARK : ColorScheme.LIGHT;
        if (colorScheme(selected) == wanted) {
            return selected;
        }
        return wanted == ColorScheme.DARK
                ? BRAND.getProperty(DARK_THEME_KEY, "dark").trim()
                : BRAND.getProperty(LIGHT_THEME_KEY, "light").trim();
    }

    private static String existingTheme(String id) {
        if (themeUrl(id) != null) {
            return id;
        }
        String fallback = defaultTheme();
        return themeUrl(fallback) != null ? fallback : id;
    }

    /**
     * The stylesheet URL of a theme: a user overlay first, then the bundled resource, then the
     * stylesheet of a registered theme.
     */
    private static String themeUrl(String id) {
        URL url = ThemeResources.themeUrl(id);
        return url == null ? null : url.toExternalForm();
    }

    private static List<String> bundled() {
        return Arrays.stream(BRAND.getProperty(BUNDLED_KEY,
                "light.css,dark.css,solarized-dark.css,high-contrast.css,template.css").split(","))
                .map(String::trim)
                .filter(name -> !name.isEmpty())
                .toList();
    }

    static List<String> bundledIds() {
        return bundled().stream()
                .filter(name -> name.endsWith(EXTENSION))
                .map(name -> name.substring(0, name.length() - EXTENSION.length()))
                .toList();
    }

    private static Properties loadBrand() {
        Properties properties = new Properties();
        try (InputStream in = NbfxTheme.class.getResourceAsStream("theme.properties")) {
            if (in != null) {
                properties.load(in);
            }
        } catch (IOException ex) {
            // Keep the defaults: a broken brand file must not stop the shell from starting.
        }
        return properties;
    }

    /**
     * The optional folder holding user theme overlays, or {@code null} when no user directory can
     * be determined. The folder is created when possible; a failure is logged and the bundled
     * themes are still used.
     */
    public static Path folder() {
        Path base = userDirectory();
        if (base == null) {
            warnAboutUserDirectory();
            return null;
        }
        Path folder = base.resolve(FOLDER);
        try {
            Files.createDirectories(folder);
        } catch (IOException | SecurityException ex) {
            LOG.log(Level.WARNING, "Cannot create the theme folder " + folder, ex);
        }
        return folder;
    }

    private static Path userDirectory() {
        java.io.File user = Places.getUserDirectory();
        if (user != null) {
            return user.toPath();
        }
        String configured = System.getProperty("netbeans.user");
        if (configured == null || configured.isBlank()) {
            return null;
        }
        try {
            return Path.of(configured);
        } catch (RuntimeException ex) {
            LOG.log(Level.WARNING, "Invalid netbeans.user for themes: " + configured, ex);
            return null;
        }
    }

    private static void warnAboutUserDirectory() {
        if (warnedAboutUserDirectory) {
            return;
        }
        warnedAboutUserDirectory = true;
        LOG.warning("No user directory is available; using the bundled themes only");
    }

    /**
     * The available theme ids: bundled themes, declaratively registered themes and user overlays,
     * default first, without the template.
     */
    public static List<String> themes() {
        Set<String> ids = new TreeSet<>(bundledIds());
        for (ThemeRegistry.RegisteredTheme theme : ThemeRegistry.themes()) {
            ids.add(theme.id());
        }
        Path folder = folder();
        if (folder != null && Files.isDirectory(folder)) {
            try (Stream<Path> files = Files.list(folder)) {
                files.map(path -> path.getFileName().toString())
                        .filter(name -> name.endsWith(EXTENSION))
                        .map(name -> name.substring(0, name.length() - EXTENSION.length()))
                        .forEach(ids::add);
            } catch (IOException | SecurityException ex) {
                LOG.log(Level.FINE, "Cannot list user themes in " + folder, ex);
            }
        }
        ids.remove(TEMPLATE);
        List<String> ordered = new ArrayList<>(ids);
        ordered.sort(Comparator.comparing((String id) -> !defaultTheme().equals(id))
                .thenComparing(Comparator.naturalOrder()));
        return List.copyOf(ordered);
    }

    /** A readable name for a theme id, using registered metadata when available. */
    public static String displayName(String id) {
        ThemeRegistry.RegisteredTheme registered = ThemeRegistry.find(id).orElse(null);
        return registered != null ? registered.displayName() : humanize(id);
    }

    /** A readable name for a theme id, for example {@code high-contrast}. */
    static String humanize(String id) {
        return Arrays.stream(id.split("-+"))
                .filter(word -> !word.isEmpty())
                .map(word -> Character.toUpperCase(word.charAt(0)) + word.substring(1))
                .reduce((a, b) -> a + " " + b)
                .orElse(id);
    }

    /**
     * Whether the user explicitly chose a theme, as opposed to a policy/default seed. A stored
     * theme from before user-selection markers existed counts as a user choice.
     */
    public static boolean hasUserSelectedTheme() {
        var preferences = NbPreferences.forModule(NbfxTheme.class);
        if (preferences.get(PREFERENCE_KEY, null) == null) {
            return false;
        }
        String marker = preferences.get(USER_THEME_KEY, null);
        return marker == null || Boolean.parseBoolean(marker);
    }

    /**
     * Whether the user explicitly chose a mode, as opposed to a policy/default seed. A stored
     * mode from before user-selection markers existed counts as a user choice.
     */
    public static boolean hasUserSelectedMode() {
        var preferences = NbPreferences.forModule(NbfxTheme.class);
        if (preferences.get(MODE_KEY, null) == null) {
            return false;
        }
        String marker = preferences.get(USER_MODE_KEY, null);
        return marker == null || Boolean.parseBoolean(marker);
    }

    /** Records whether the stored theme/mode came from an explicit user choice. */
    public static void setUserSelections(boolean theme, boolean mode) {
        setUserSelection(USER_THEME_KEY, theme);
        setUserSelection(USER_MODE_KEY, mode);
    }

    private static void setUserSelectedMode(boolean selected) {
        setUserSelection(USER_MODE_KEY, selected);
    }

    private static void setUserSelection(String key, boolean selected) {
        NbPreferences.forModule(NbfxTheme.class).put(key, Boolean.toString(selected));
    }

    /** Selects a user-chosen theme file and sets the mode from its declared scheme. */
    public static void setTheme(String id) {
        Objects.requireNonNull(id);
        setUserSelections(true, true);
        selectTheme(id, colorScheme(id) == ColorScheme.DARK ? ThemeMode.DARK : ThemeMode.LIGHT);
    }

    /**
     * Stores a theme id and mode together and applies them to every known scene without marking
     * them as user selections. The theme manager calls this for product policy defaults and for
     * preserved user choices; plain {@link #setTheme(String)} / {@link #setMode(ThemeMode)}
     * record explicit user selections.
     */
    public static void selectTheme(String id, ThemeMode mode) {
        Objects.requireNonNull(id);
        Objects.requireNonNull(mode);
        NbPreferences.forModule(NbfxTheme.class).put(PREFERENCE_KEY, id);
        NbPreferences.forModule(NbfxTheme.class).put(MODE_KEY, mode.name());
        reapply();
    }

    /** Reapplies the stored theme/mode to known scenes and notifies theme listeners. */
    public static void reapply() {
        applyToAll();
        ThemeEvents.fire();
    }

    /**
     * The stylesheets added to every scene ahead of its own: the common control styles.
     *
     * @return the stylesheet URLs, in the order they are applied
     */
    static List<String> commonStylesheets() {
        return COMMON_STYLESHEETS;
    }

    /** Puts the missing common stylesheets at the head of the list, keeping their order. */
    static void addCommonStylesheets(List<String> sheets) {
        int insert = 0;
        for (String common : COMMON_STYLESHEETS) {
            int index = sheets.indexOf(common);
            if (index < 0) {
                sheets.add(insert++, common);
            } else {
                insert = index + 1;
            }
        }
    }

    /**
     * Applies the common control styles, the component token defaults and then the current theme
     * to a scene. The common styles go first, the theme keeps its position relative to other
     * stylesheets, such as the brand sheets added after it, and a scene that is already up to date
     * is not reparsed. Application-wide window following is installed separately by
     * {@link #install()}; applying a scene never installs it.
     */
    public static void apply(Scene scene) {
        Objects.requireNonNull(scene, "scene");
        SCENES.put(scene, Boolean.TRUE);
        String theme = current();
        ColorScheme scheme = colorScheme(theme);
        scene.getPreferences().setColorScheme(scheme);
        List<String> tokenSheets = ThemeTokenRegistry.stylesheets();
        String themeUrl = themeUrl(theme);
        String accentUrl = AccentSchemes.url(AccentSchemes.id(), scheme == ColorScheme.DARK);
        List<String> sheets = scene.getStylesheets();
        Object previouslyApplied = scene.getProperties().get(THEME_URL_KEY);
        addCommonStylesheets(sheets);
        if (isApplied(sheets, tokenSheets, themeUrl, accentUrl, previouslyApplied)) {
            return;
        }
        int anchor = sheets.size();
        for (int i = sheets.size() - 1; i >= 0; i--) {
            String url = sheets.get(i);
            if (isThemeSheet(url, previouslyApplied) || tokenSheets.contains(url)
                    || AccentSchemes.isStylesheet(url)) {
                anchor = i;
                sheets.remove(i);
            }
        }
        int insert = Math.min(anchor, sheets.size());
        for (String tokenSheet : tokenSheets) {
            if (!sheets.contains(tokenSheet)) {
                sheets.add(insert++, tokenSheet);
            }
        }
        if (themeUrl == null) {
            scene.getProperties().remove(THEME_URL_KEY);
        } else {
            int at = Math.min(insert, sheets.size());
            sheets.add(at, themeUrl);
            insert = at + 1;
            scene.getProperties().put(THEME_URL_KEY, themeUrl);
        }
        if (themeUrl != null && accentUrl != null) {
            sheets.add(Math.min(insert, sheets.size()), accentUrl);
        }
    }

    /**
     * Applies the theme to a dialog's scene. The scene does not exist yet when an {@code Alert} is
     * configured, so the theme is applied as soon as the dialog pane is attached. Calling this
     * again for the same dialog pane re-applies the current theme without adding a second
     * listener; {@link #dispose()} removes the listener.
     */
    public static void apply(DialogPane dialogPane) {
        Objects.requireNonNull(dialogPane, "dialogPane");
        ChangeListener<Scene> listener = null;
        synchronized (DIALOG_PANES) {
            if (!DIALOG_PANES.containsKey(dialogPane)) {
                listener = (observable, oldScene, newScene) -> {
                    if (newScene != null) {
                        apply(newScene);
                    }
                };
                DIALOG_PANES.put(dialogPane, listener);
            }
        }
        if (listener != null) {
            dialogPane.sceneProperty().addListener(listener);
        }
        Scene scene = dialogPane.getScene();
        if (scene != null) {
            apply(scene);
        }
    }

    private static boolean isApplied(List<String> sheets, List<String> tokenSheets,
            String themeUrl, String accentUrl, Object previouslyApplied) {
        if (themeUrl == null) {
            return tokenSheets.stream().allMatch(sheets::contains)
                    && sheets.stream().noneMatch(url -> isThemeSheet(url, previouslyApplied))
                    && sheets.stream().noneMatch(AccentSchemes::isStylesheet);
        }
        int themeIndex = sheets.indexOf(themeUrl);
        if (themeIndex < 0 || sheets.lastIndexOf(themeUrl) != themeIndex) {
            return false;
        }
        for (String tokenSheet : tokenSheets) {
            int tokenIndex = sheets.indexOf(tokenSheet);
            if (tokenIndex < 0 || tokenIndex > themeIndex
                    || sheets.lastIndexOf(tokenSheet) != tokenIndex) {
                return false;
            }
        }
        for (String url : sheets) {
            if (!url.equals(themeUrl) && isThemeSheet(url, previouslyApplied)) {
                return false;
            }
            if (AccentSchemes.isStylesheet(url) && !url.equals(accentUrl)) {
                return false;
            }
        }
        if (accentUrl == null) {
            return true;
        }
        int accentIndex = sheets.indexOf(accentUrl);
        return accentIndex == themeIndex + 1 && sheets.lastIndexOf(accentUrl) == accentIndex;
    }

    /**
     * Whether {@code url} is a theme sheet we know or the sheet previously recorded as applied to
     * the scene. The recorded URL keeps a removed registered theme recognizable so the next apply
     * removes its stale sheet even after its layer entry and registry metadata are gone.
     */
    private static boolean isThemeSheet(String url, Object previouslyApplied) {
        return (url != null && url.equals(previouslyApplied)) || isThemeSheet(url);
    }

    private static boolean isThemeSheet(String url) {
        if (url == null) {
            return false;
        }
        Path folder = folder();
        if (folder != null) {
            String prefix = folder.toUri().toString();
            if (!prefix.endsWith("/")) {
                prefix += "/";
            }
            if (url.startsWith(prefix)) {
                return true;
            }
        }
        for (String name : bundled()) {
            URL bundled = NbfxTheme.class.getResource(THEMES_RESOURCE + name);
            if (bundled != null && url.equals(bundled.toExternalForm())) {
                return true;
            }
        }
        return ThemeRegistry.isStylesheet(url);
    }

    private static void onPlatformSchemeChanged() {
        if (mode() != ThemeMode.SYSTEM) {
            return;
        }
        applyToAll();
        ThemeEvents.fire();
    }

    /**
     * Applies the theme to the scenes of the windows and to those it was applied to before. Off
     * the FX thread that is done later, on it, and only for the installation there was when it
     * was asked: disposed or installed again meanwhile, nothing is applied - applying installs,
     * and would bring back a theme that was disposed.
     */
    private static void applyToAll() {
        if (Platform.isFxApplicationThread()) {
            applyToScenes();
            return;
        }
        long asked;
        synchronized (NbfxTheme.class) {
            asked = installations;
        }
        Platform.runLater(() -> {
            // Held all the way, so that it is not disposed half way through the scenes either.
            synchronized (NbfxTheme.class) {
                if (installations != asked) {
                    // Installed or disposed meanwhile: not of what there was when it was asked,
                    // also when that was no installation at all - one that came and went since
                    // is not brought back by what was asked before it.
                    return;
                }
                applyToScenes();
            }
        });
    }

    /** Must run on the JavaFX Application Thread. */
    private static void applyToScenes() {
        Set<Scene> scenes = new LinkedHashSet<>();
        List<Window> windows;
        synchronized (NbfxTheme.class) {
            // The windows installed on: the platform's, unless a test gave its own. As they are
            // now: the list is not gone through outside the lock.
            windows = List.copyOf(listenedWindows != null ? listenedWindows : Window.getWindows());
        }
        for (Window window : windows) {
            Scene scene = window.getScene();
            if (scene != null) {
                scenes.add(scene);
            }
        }
        synchronized (SCENES) {
            scenes.addAll(SCENES.keySet());
        }
        for (Scene scene : scenes) {
            apply(scene);
        }
    }
}
