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

import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javafx.application.Platform;
import org.netbeans.api.nbfx.theme.ThemeTokens;
import org.netbeans.modules.nbfx.platform.theme.NbfxTheme;
import org.netbeans.modules.nbfx.platform.theme.ThemeTokenRegistry;

/**
 * Parses and resolves the CSS token definitions of bundled/user themes and accent overlays.
 * Parsed snapshots are cached in a background {@link CompletableFuture} keyed by theme, accent,
 * mode and the current token stylesheet list; a {@link WatchService} on the user theme folder
 * invalidates the cache when an overlay or sidecar changes.
 */
public final class DefaultThemeTokens {

    private static final Logger LOG = Logger.getLogger(DefaultThemeTokens.class.getName());
    private static final Pattern DEFINITION = Pattern.compile(
            "(?m)^\\s*(-[a-z][A-Za-z0-9-]*)\\s*:\\s*([^;]*);");

    record Key(String themeId, String accentScheme, boolean dark,
            List<String> stylesheets) {}

    private static final ConcurrentHashMap<Key, CompletableFuture<ThemeTokens>> CACHE =
            new ConcurrentHashMap<>();
    /** Package-visible for tests that verify token parsing runs off the caller's thread. */
    static volatile Executor executor = ForkJoinPool.commonPool();
    /** Package-visible for a test that simulates a failing parse. */
    static volatile Function<Key, ThemeTokens> parser = DefaultThemeTokens::parse;

    private static final Object WATCH_LOCK = new Object();
    private static Path watchedFolder;
    private static WatchService watchService;

    private static final Object LISTENER_LOCK = new Object();
    private static final List<WeakReference<Runnable>> INVALIDATION_LISTENERS = new ArrayList<>();
    private static final AtomicBoolean NOTIFY_PENDING = new AtomicBoolean();

    private DefaultThemeTokens() {
    }

    /** Starts (or reuses) the background parse for the key and returns its future. */
    static CompletableFuture<ThemeTokens> prefetch(String themeId, String accentScheme,
            boolean dark) {
        Key key = new Key(themeId, accentScheme, dark,
                List.copyOf(ThemeTokenRegistry.stylesheets()));
        CompletableFuture<ThemeTokens> future = CACHE.computeIfAbsent(key, requested -> {
            CompletableFuture<ThemeTokens> created = new CompletableFuture<>();
            CompletableFuture.runAsync(() -> {
                try {
                    created.complete(parser.apply(requested));
                } catch (RuntimeException | Error ex) {
                    created.completeExceptionally(ex);
                }
            }, executor);
            return created;
        });
        future.whenComplete((tokens, failure) -> {
            if (failure != null) {
                CACHE.remove(key, future);
            }
        });
        return future;
    }

    /**
     * Resolves the cached token snapshot, loading it on a background thread when absent. The
     * first access to a cold cache waits for that background parse; later accesses are cached.
     */
    static ThemeTokens load(String themeId, String accentScheme, boolean dark) {
        try {
            return prefetch(themeId, accentScheme, dark).join();
        } catch (CompletionException ex) {
            Throwable cause = ex.getCause() == null ? ex : ex.getCause();
            LOG.log(Level.WARNING, "Cannot load theme tokens for " + themeId
                    + " (" + accentScheme + ", dark=" + dark + ")", cause);
            return ThemeTokens.empty();
        }
    }

    /** Clears all cached token snapshots and tells live scopes to re-read their tokens. */
    public static void invalidateAll() {
        CACHE.clear();
        notifyInvalidated();
    }

    /** Registers a weakly held listener run on the FX thread after token invalidation. */
    static void addInvalidationListener(Runnable listener) {
        if (listener == null) {
            return;
        }
        synchronized (LISTENER_LOCK) {
            INVALIDATION_LISTENERS.add(new WeakReference<>(listener));
        }
    }

    /** Removes a listener registered with {@link #addInvalidationListener(Runnable)}. */
    static void removeInvalidationListener(Runnable listener) {
        if (listener == null) {
            return;
        }
        synchronized (LISTENER_LOCK) {
            INVALIDATION_LISTENERS.removeIf(ref -> {
                Runnable registered = ref.get();
                return registered == null || registered == listener;
            });
        }
    }

    private static void notifyInvalidated() {
        boolean hasListeners;
        synchronized (LISTENER_LOCK) {
            hasListeners = !INVALIDATION_LISTENERS.isEmpty();
        }
        if (!hasListeners) {
            return;
        }
        try {
            if (NOTIFY_PENDING.compareAndSet(false, true)) {
                Platform.runLater(() -> {
                    NOTIFY_PENDING.set(false);
                    deliverInvalidated();
                });
            }
        } catch (IllegalStateException noToolkit) {
            NOTIFY_PENDING.set(false);
        }
    }

    private static void deliverInvalidated() {
        List<Runnable> listeners = new ArrayList<>();
        synchronized (LISTENER_LOCK) {
            for (int i = INVALIDATION_LISTENERS.size() - 1; i >= 0; i--) {
                Runnable listener = INVALIDATION_LISTENERS.get(i).get();
                if (listener == null) {
                    INVALIDATION_LISTENERS.remove(i);
                } else {
                    listeners.add(listener);
                }
            }
        }
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (RuntimeException ex) {
                LOG.log(Level.WARNING, "Cannot apply invalidated theme tokens", ex);
            }
        }
    }

    private static ThemeTokens parse(Key key) {
        ensureWatching();
        Map<String, String> raw = new LinkedHashMap<>();
        if (key.stylesheets().isEmpty()) {
            read(NbfxTheme.class.getResource("impl/defaults.css"), raw);
        } else {
            for (String sheet : key.stylesheets()) {
                read(sheet, raw);
            }
        }
        read(ThemeResources.themeUrl(key.themeId()), raw);
        String accentUrl = AccentSchemes.url(key.accentScheme(), key.dark());
        if (accentUrl != null) {
            read(accentUrl, raw);
        }
        Map<String, String> resolved = new LinkedHashMap<>();
        for (String tokenKey : raw.keySet()) {
            if (tokenKey.startsWith("-nbfx-")) {
                String value = resolve(tokenKey, raw);
                if (!value.isBlank()) {
                    resolved.put(tokenKey, value);
                }
            }
        }
        return ThemeTokens.of(resolved);
    }

    private static void read(String url, Map<String, String> definitions) {
        if (url == null) {
            return;
        }
        try {
            read(java.net.URI.create(url).toURL(), definitions);
        } catch (IllegalArgumentException | java.net.MalformedURLException ex) {
            LOG.log(Level.WARNING, "Cannot parse theme token stylesheet " + url, ex);
        }
    }

    private static void read(URL url, Map<String, String> definitions) {
        if (url == null) {
            return;
        }
        try (InputStream in = url.openStream()) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    .replaceAll("(?s)/\\*.*?\\*/", "");
            Matcher matcher = DEFINITION.matcher(text);
            while (matcher.find()) {
                String value = matcher.group(2).trim();
                if (value.isEmpty()) {
                    LOG.warning("Ignoring theme token " + matcher.group(1)
                            + " with no value in " + url);
                    continue;
                }
                definitions.put(matcher.group(1), value);
            }
        } catch (IOException ex) {
            LOG.log(Level.WARNING, "Cannot read theme tokens from " + url, ex);
        }
    }

    private static String resolve(String key, Map<String, String> raw) {
        String value = raw.get(key);
        String current = key;
        for (int hops = 0; hops < 16; hops++) {
            if (value == null || !value.startsWith("-")) {
                return value == null ? "" : value;
            }
            String next = raw.get(value);
            if (next == null || value.equals(current)) {
                return value;
            }
            current = value;
            value = next;
        }
        return value == null ? "" : value;
    }

    /** Starts or re-targets the daemon watcher for the user theme folder. */
    private static void ensureWatching() {
        Path folder;
        try {
            folder = NbfxTheme.folder();
        } catch (RuntimeException ex) {
            LOG.log(Level.FINE, "Cannot locate the user theme folder", ex);
            return;
        }
        if (folder == null) {
            return;
        }
        synchronized (WATCH_LOCK) {
            if (folder.equals(watchedFolder) && watchService != null) {
                return;
            }
            if (watchedFolder != null && !folder.equals(watchedFolder)) {
                CACHE.clear();
            }
            stopWatching();
            try {
                WatchService service = FileSystems.getDefault().newWatchService();
                folder.register(service, StandardWatchEventKinds.ENTRY_CREATE,
                        StandardWatchEventKinds.ENTRY_MODIFY,
                        StandardWatchEventKinds.ENTRY_DELETE,
                        StandardWatchEventKinds.OVERFLOW);
                Thread thread = new Thread(() -> watch(service), "nbfx-theme-watcher");
                thread.setDaemon(true);
                watchedFolder = folder;
                watchService = service;
                thread.start();
            } catch (IOException | RuntimeException ex) {
                LOG.log(Level.FINE, "Cannot watch user theme folder " + folder, ex);
            }
        }
    }

    private static void stopWatching() {
        if (watchService != null) {
            try {
                watchService.close();
            } catch (IOException ex) {
                LOG.log(Level.FINE, "Cannot close user theme watcher", ex);
            }
        }
        watchService = null;
        watchedFolder = null;
    }

    private static void watch(WatchService service) {
        try {
            while (true) {
                WatchKey key = service.take();
                boolean relevant = false;
                for (WatchEvent<?> event : key.pollEvents()) {
                    Object context = event.context();
                    if (event.kind() == StandardWatchEventKinds.OVERFLOW
                            || context instanceof Path path && isThemeFile(path)) {
                        relevant = true;
                    }
                }
                if (relevant) {
                    invalidateAll();
                }
                if (!key.reset()) {
                    return;
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (ClosedWatchServiceException ex) {
            // Watcher retargeted or closed.
        } finally {
            synchronized (WATCH_LOCK) {
                if (watchService == service) {
                    watchService = null;
                    watchedFolder = null;
                }
            }
        }
    }

    private static boolean isThemeFile(Path path) {
        String name = path.getFileName().toString();
        return name.endsWith(".css") || name.endsWith(".properties");
    }
}
