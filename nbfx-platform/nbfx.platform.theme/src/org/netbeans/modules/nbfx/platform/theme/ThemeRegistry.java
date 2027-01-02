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

import java.net.URL;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.application.Platform;
import org.netbeans.api.nbfx.layer.LayerPaths;
import org.netbeans.api.nbfx.theme.ThemeMode;
import org.netbeans.modules.nbfx.platform.theme.impl.DefaultThemeTokens;
import org.openide.filesystems.FileAttributeEvent;
import org.openide.filesystems.FileChangeAdapter;
import org.openide.filesystems.FileEvent;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileRenameEvent;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;

/**
 * Discovers concrete themes declared with {@code @ThemeRegistration} from {@code NbFx/Themes}.
 * Each layer entry names its owner class, class-relative stylesheet resource, concrete color mode
 * and optional display name. Invalid entries, missing classes or resources, the reserved
 * {@code template} id and ids colliding with bundled themes are skipped with a warning. The
 * snapshot is cached until the layer changes. The same id declared by two modules is not detected
 * here: the layer merge keeps one {@code NbFx/Themes/<id>} entry and layer order decides.
 *
 * @since 1.3
 */
public final class ThemeRegistry {

    /** Immutable metadata for one valid registered theme. */
    public record RegisteredTheme(String id, String displayName, ThemeMode mode, URL stylesheet) {

        public RegisteredTheme {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(displayName, "displayName");
            Objects.requireNonNull(mode, "mode");
            Objects.requireNonNull(stylesheet, "stylesheet");
        }
    }

    private static final Logger LOG = Logger.getLogger(ThemeRegistry.class.getName());
    private static final Object LOCK = new Object();

    private static volatile List<RegisteredTheme> cache;
    private static boolean listening;
    private static long generation;
    private static final AtomicBoolean REAPPLY_PENDING = new AtomicBoolean();

    private ThemeRegistry() {
    }

    /** All valid registered themes ordered by stable id. */
    public static List<RegisteredTheme> themes() {
        List<RegisteredTheme> snapshot = cache;
        if (snapshot != null) {
            return snapshot;
        }
        synchronized (LOCK) {
            snapshot = cache;
            if (snapshot == null) {
                listenForChanges();
                long before = generation;
                snapshot = read(FileUtil.getConfigFile(LayerPaths.THEMES));
                if (generation == before) {
                    cache = snapshot;
                }
            }
            return snapshot;
        }
    }

    /** The valid registered theme with {@code id}, if any. */
    public static Optional<RegisteredTheme> find(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        for (RegisteredTheme theme : themes()) {
            if (theme.id().equals(id)) {
                return Optional.of(theme);
            }
        }
        return Optional.empty();
    }

    /** The resolved classpath stylesheet URL of a registered theme, or {@code null}. */
    public static URL stylesheetUrl(String id) {
        return find(id).map(RegisteredTheme::stylesheet).orElse(null);
    }

    /** Whether {@code url} is the stylesheet of a currently registered theme. */
    public static boolean isStylesheet(String url) {
        if (url == null) {
            return false;
        }
        for (RegisteredTheme theme : themes()) {
            if (url.equals(theme.stylesheet().toExternalForm())) {
                return true;
            }
        }
        return false;
    }

    /** Reads registered theme entries below {@code folder}; package-visible for tests. */
    static List<RegisteredTheme> read(FileObject folder) {
        if (folder == null || !folder.isFolder()) {
            return List.of();
        }
        List<RegisteredTheme> result = new ArrayList<>();
        for (FileObject child : folder.getChildren()) {
            try {
                RegisteredTheme theme = readEntry(child, child.getNameExt());
                if (theme != null) {
                    result.add(theme);
                }
            } catch (RuntimeException | LinkageError ex) {
                LOG.log(Level.WARNING, "Cannot read theme registration " + child.getPath(), ex);
            }
        }
        result.sort(Comparator.comparing(RegisteredTheme::id));
        return List.copyOf(result);
    }

    private static RegisteredTheme readEntry(FileObject file, String id) {
        if (!file.isData() || !ThemeRegistrationSupport.isValidId(id)) {
            LOG.warning("Ignoring invalid theme registration " + file.getPath());
            return null;
        }
        if (NbfxTheme.TEMPLATE.equals(id)) {
            LOG.warning("Ignoring theme registration '" + id + "': the template is not selectable");
            return null;
        }
        if (NbfxTheme.bundledIds().contains(id)) {
            LOG.warning("Ignoring theme registration '" + id
                    + "': the id collides with a bundled theme");
            return null;
        }
        Object ownerValue = file.getAttribute("owner");
        Object stylesheetValue = file.getAttribute("stylesheet");
        Object modeValue = file.getAttribute("mode");
        Object displayNameValue = file.getAttribute("displayName");
        if (!(ownerValue instanceof String owner) || owner.isBlank()
                || !(stylesheetValue instanceof String stylesheet)) {
            LOG.warning("Ignoring theme registration " + file.getPath()
                    + ": missing owner or stylesheet");
            return null;
        }
        if (displayNameValue != null && !(displayNameValue instanceof String)) {
            LOG.warning("Ignoring theme registration " + file.getPath()
                    + ": displayName is not a string");
            return null;
        }
        if (displayNameValue instanceof String value
                && !ThemeRegistrationSupport.isValidDisplayName(value)) {
            LOG.warning("Ignoring theme registration " + file.getPath()
                    + ": displayName contains control characters");
            return null;
        }
        if (!ThemeRegistrationSupport.isValidStylesheet(stylesheet)) {
            LOG.warning("Ignoring theme registration " + file.getPath()
                    + ": invalid stylesheet path " + stylesheet);
            return null;
        }
        if (!(modeValue instanceof String modeName)) {
            LOG.warning("Ignoring theme registration " + file.getPath()
                    + ": missing or invalid mode");
            return null;
        }
        ThemeMode mode;
        try {
            mode = ThemeMode.valueOf(modeName.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            LOG.warning("Ignoring theme registration " + file.getPath()
                    + ": invalid mode " + modeName);
            return null;
        }
        if (mode == ThemeMode.SYSTEM) {
            LOG.warning("Ignoring theme registration " + file.getPath()
                    + ": mode SYSTEM is not concrete");
            return null;
        }
        Class<?> ownerClass = ownerClass(owner);
        if (ownerClass == null) {
            LOG.warning("Ignoring theme registration " + file.getPath()
                    + ": cannot load owner " + owner);
            return null;
        }
        URL stylesheetUrl;
        try {
            stylesheetUrl = ownerClass.getResource(stylesheet);
        } catch (RuntimeException | LinkageError ex) {
            LOG.log(Level.WARNING, "Cannot resolve stylesheet " + stylesheet + " from " + owner, ex);
            return null;
        }
        if (stylesheetUrl == null) {
            LOG.warning("Ignoring theme registration " + file.getPath()
                    + ": cannot resolve stylesheet " + stylesheet + " from " + owner);
            return null;
        }
        String declared = displayNameValue instanceof String value ? value.trim() : "";
        String displayName = declared.isEmpty()
                ? NbfxTheme.humanize(id.replace('.', '-').replace('_', '-')) : declared;
        return new RegisteredTheme(id, displayName, mode, stylesheetUrl);
    }

    private static Class<?> ownerClass(String owner) {
        List<ClassLoader> loaders = new ArrayList<>();
        addLoader(loaders, Lookup.getDefault().lookup(ClassLoader.class));
        addLoader(loaders, Thread.currentThread().getContextClassLoader());
        addLoader(loaders, ThemeRegistry.class.getClassLoader());
        for (ClassLoader loader : loaders) {
            try {
                return Class.forName(owner, false, loader);
            } catch (ClassNotFoundException | LinkageError | SecurityException ex) {
                // Try the next loader.
            }
        }
        return null;
    }

    private static void addLoader(List<ClassLoader> loaders, ClassLoader loader) {
        if (loader != null && !loaders.contains(loader)) {
            loaders.add(loader);
        }
    }

    /** Invalidates the cache whenever something under {@code NbFx/Themes} changes. */
    private static void listenForChanges() {
        if (listening) {
            return;
        }
        FileObject root = FileUtil.getConfigRoot();
        if (root == null) {
            return;
        }
        try {
            root.getFileSystem().addFileChangeListener(new FileChangeAdapter() {
                @Override
                public void fileAttributeChanged(FileAttributeEvent event) {
                    invalidate(event.getFile());
                }

                @Override
                public void fileChanged(FileEvent event) {
                    invalidate(event.getFile());
                }

                @Override
                public void fileDataCreated(FileEvent event) {
                    invalidate(event.getFile());
                }

                @Override
                public void fileDeleted(FileEvent event) {
                    invalidate(event.getFile());
                }

                @Override
                public void fileFolderCreated(FileEvent event) {
                    invalidate(event.getFile());
                }

                @Override
                public void fileRenamed(FileRenameEvent event) {
                    // Under another name by now: whatever it was called, it may be one of these.
                    invalidateAll();
                }
            });
            listening = true;
        } catch (org.openide.filesystems.FileStateInvalidException ex) {
            LOG.log(Level.FINE, "Cannot follow theme registrations", ex);
        }
    }

    private static void invalidate(FileObject file) {
        String path = file.getPath();
        if (path.equals(LayerPaths.THEMES) || path.startsWith(LayerPaths.THEMES + "/")
                || LayerPaths.THEMES.startsWith(path + "/") || path.isEmpty()) {
            invalidateAll();
        }
    }

    private static void invalidateAll() {
        synchronized (LOCK) {
            cache = null;
            generation++;
        }
        DefaultThemeTokens.invalidateAll();
        notifyRegistrationChanged();
    }

    /**
     * Reapplies the active theme so scenes drop rows of a registration that disappeared (or pick
     * up a newly registered one), on the FX thread when the toolkit is running.
     */
    private static void notifyRegistrationChanged() {
        try {
            if (Platform.isFxApplicationThread()) {
                reapplyTheme();
            } else if (REAPPLY_PENDING.compareAndSet(false, true)) {
                Platform.runLater(() -> {
                    REAPPLY_PENDING.set(false);
                    reapplyTheme();
                });
            }
        } catch (RuntimeException ex) {
            REAPPLY_PENDING.set(false);
            LOG.log(Level.FINE, "Theme registration changed without a running JavaFX toolkit", ex);
        }
    }

    private static void reapplyTheme() {
        try {
            NbfxTheme.reapply();
        } catch (RuntimeException | LinkageError | AssertionError ex) {
            LOG.log(Level.WARNING, "Cannot reapply theme after a registration change", ex);
        }
    }
}
