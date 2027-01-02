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
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.ListChangeListener;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.DialogPane;
import javafx.stage.PopupWindow;
import javafx.stage.Window;
import org.netbeans.api.nbfx.theme.HostTheme;
import org.netbeans.api.nbfx.theme.Theme;
import org.netbeans.api.nbfx.theme.ThemeManager;
import org.netbeans.api.nbfx.theme.ThemeScope;

/**
 * Applies the lookup-provided {@link HostTheme} to the embedded shell's root and its own windows,
 * dialogs and popups through scopes that follow live host-theme changes.
 */
final class HostThemeSupport {

    private static final Logger LOG = Logger.getLogger(HostThemeSupport.class.getName());

    private final ThemeManager manager;
    private final ObservableValue<Theme> themeProperty;
    private final ChangeListener<Theme> themeListener;
    private final ListChangeListener<Window> windowsListener;
    private final Map<Parent, Registration> registrationsByRoot = new LinkedHashMap<>();
    private final Set<Registration> registrations =
            Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<ThemeScope, Window> windowByScope = new IdentityHashMap<>();
    private final Set<Window> ownedWindows =
            Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<PopupWindow, ScopedPopup> popupScopes = new LinkedHashMap<>();
    private final Map<PopupWindow, ChangeListener<Boolean>> popupListeners =
            new IdentityHashMap<>();
    private final Map<DialogPane, DialogPaneBinding> dialogBindings = new IdentityHashMap<>();
    private Theme theme;
    private boolean started;
    private boolean closed;

    HostThemeSupport(HostTheme hostTheme, ThemeManager manager) {
        Objects.requireNonNull(hostTheme, "hostTheme");
        this.manager = Objects.requireNonNull(manager, "manager");
        ObservableValue<Theme> property = hostTheme.themeProperty();
        if (property == null) {
            throw new IllegalStateException("HostTheme returned no theme property");
        }
        Theme initial = property.getValue();
        if (initial == null) {
            throw new IllegalStateException("HostTheme returned a null theme");
        }
        this.theme = initial;
        this.themeProperty = property;
        this.themeListener = (observable, oldTheme, newTheme) -> onHostThemeChanged(newTheme);
        this.windowsListener = change -> {
            while (change.next()) {
                if (change.wasAdded()) {
                    for (Window window : change.getAddedSubList()) {
                        if (window instanceof PopupWindow popup) {
                            watchPopup(popup);
                        }
                    }
                }
                if (change.wasRemoved()) {
                    for (Window window : change.getRemoved()) {
                        if (window instanceof PopupWindow popup) {
                            detachPopup(popup);
                        }
                    }
                }
            }
        };
    }

    void start() {
        requireFxThread();
        if (started || closed) {
            return;
        }
        started = true;
        themeProperty.addListener(themeListener);
        Window.getWindows().addListener(windowsListener);
        for (Window window : List.copyOf(Window.getWindows())) {
            if (window instanceof PopupWindow popup) {
                watchPopup(popup);
            }
        }
    }

    Registration register(Parent root) {
        return register(root, null);
    }

    Registration register(Parent root, Window window) {
        requireFxThread();
        ensureOpen();
        Registration previous = registrationsByRoot.remove(Objects.requireNonNull(root, "root"));
        if (previous != null) {
            previous.close();
        }
        ThemeScope scope = manager.createScope(root, theme);
        Registration registration = new Registration(root, scope);
        registrationsByRoot.put(root, registration);
        registrations.add(registration);
        if (window != null) {
            bindWindow(registration, window);
        }
        return registration;
    }

    /** Attaches a host scope to a shell dialog pane and closes it when the dialog hides. */
    void attachDialogPane(DialogPane pane) {
        Objects.requireNonNull(pane, "pane");
        requireFxThread();
        ensureOpen();
        if (dialogBindings.containsKey(pane)) {
            return;
        }
        Registration registration = register(pane);
        DialogPaneBinding binding = new DialogPaneBinding(pane, registration);
        dialogBindings.put(pane, binding);
        registration.setCleanup(() -> unbindDialog(binding));
        binding.start();
    }

    private void unbindDialog(DialogPaneBinding binding) {
        dialogBindings.remove(binding.pane);
        binding.dispose();
    }

    private void bindWindow(Registration registration, Window window) {
        if (window == null || closed || registration.closed) {
            return;
        }
        Window previous = windowByScope.put(registration.scope, window);
        if (previous != null && previous != window && !windowByScope.containsValue(previous)) {
            ownedWindows.remove(previous);
        }
        ownedWindows.add(window);
    }

    private void release(Registration registration) {
        if (closed || registration.closed) {
            registration.closed = true;
            return;
        }
        registration.closed = true;
        registrations.remove(registration);
        if (registrationsByRoot.get(registration.root) == registration) {
            registrationsByRoot.remove(registration.root);
        }
        registration.runCleanup();
        closeScope(registration.scope);
    }

    private void closeScope(ThemeScope scope) {
        Window window = windowByScope.remove(scope);
        if (window != null && !windowByScope.containsValue(window)) {
            ownedWindows.remove(window);
        }
        try {
            scope.close();
        } catch (RuntimeException ex) {
            LOG.log(Level.WARNING, "Cannot close host theme scope", ex);
        }
    }

    private void onHostThemeChanged(Theme next) {
        if (closed) {
            return;
        }
        if (next == null) {
            LOG.warning("HostTheme property changed to null; keeping " + theme.id());
            return;
        }
        Runnable apply = () -> applyTheme(next);
        if (Platform.isFxApplicationThread()) {
            apply.run();
        } else {
            try {
                Platform.runLater(apply);
            } catch (RuntimeException ex) {
                LOG.log(Level.WARNING, "Cannot apply host theme change without the FX thread", ex);
            }
        }
    }

    private void applyTheme(Theme next) {
        if (closed || next.equals(theme)) {
            return;
        }
        theme = next;
        List<ThemeScope> scopes = new ArrayList<>();
        for (Registration registration : registrationsByRoot.values()) {
            scopes.add(registration.scope);
        }
        for (ScopedPopup popup : popupScopes.values()) {
            scopes.add(popup.scope());
        }
        for (ThemeScope scope : scopes) {
            try {
                scope.setTheme(next);
            } catch (RuntimeException ex) {
                LOG.log(Level.WARNING, "Cannot update host theme scope to " + next.id(), ex);
            }
        }
    }

    private void watchPopup(PopupWindow popup) {
        if (closed || popupListeners.containsKey(popup)) {
            return;
        }
        ChangeListener<Boolean> listener = (observable, wasShowing, showing) -> {
            if (closed) {
                return;
            }
            if (showing) {
                if (isRelevantPopup(popup)) {
                    scopePopup(popup);
                }
            } else {
                closePopup(popup);
            }
        };
        popupListeners.put(popup, listener);
        popup.showingProperty().addListener(listener);
        if (popup.isShowing() && isRelevantPopup(popup)) {
            scopePopup(popup);
        }
    }

    private void detachPopup(PopupWindow popup) {
        ChangeListener<Boolean> listener = popupListeners.remove(popup);
        if (listener != null) {
            popup.showingProperty().removeListener(listener);
        }
        closePopup(popup);
    }

    private void scopePopup(PopupWindow popup) {
        if (closed || popupScopes.containsKey(popup)) {
            return;
        }
        Scene scene = popup.getScene();
        Parent root = scene == null ? null : scene.getRoot();
        if (root == null || registrationsByRoot.containsKey(root)) {
            return;
        }
        for (ScopedPopup existing : popupScopes.values()) {
            if (existing.root() == root) {
                return;
            }
        }
        try {
            ThemeScope scope = manager.createScope(root, theme);
            popupScopes.put(popup, new ScopedPopup(root, scope));
        } catch (RuntimeException ex) {
            LOG.log(Level.WARNING, "Cannot scope host theme to popup " + popup, ex);
        }
    }

    private void closePopup(PopupWindow popup) {
        ScopedPopup scoped = popupScopes.remove(popup);
        if (scoped != null) {
            closeScope(scoped.scope());
        }
    }

    private boolean isRelevantPopup(PopupWindow popup) {
        Window ownerWindow = popup.getOwnerWindow();
        if (ownerWindow != null) {
            if (ownedWindows.contains(ownerWindow)) {
                return true;
            }
            if (ownerWindow instanceof PopupWindow ownerPopup
                    && popupScopes.containsKey(ownerPopup)) {
                return true;
            }
        }
        Node ownerNode = popup.getOwnerNode();
        if (ownerNode == null) {
            return false;
        }
        for (Parent root : registrationsByRoot.keySet()) {
            if (isWithin(ownerNode, root)) {
                return true;
            }
        }
        for (ScopedPopup scoped : popupScopes.values()) {
            if (isWithin(ownerNode, scoped.root())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isWithin(Node node, Node ancestor) {
        for (Node current = node; current != null; current = current.getParent()) {
            if (current == ancestor) {
                return true;
            }
        }
        return false;
    }

    void close() {
        requireFxThread();
        if (closed) {
            return;
        }
        closed = true;
        if (started) {
            themeProperty.removeListener(themeListener);
            Window.getWindows().removeListener(windowsListener);
            started = false;
        }
        for (Map.Entry<PopupWindow, ChangeListener<Boolean>> entry
                : new ArrayList<>(popupListeners.entrySet())) {
            entry.getKey().showingProperty().removeListener(entry.getValue());
        }
        popupListeners.clear();
        List<Registration> regs = new ArrayList<>(registrations);
        registrations.clear();
        registrationsByRoot.clear();
        List<ThemeScope> scopes = new ArrayList<>();
        for (Registration registration : regs) {
            registration.closed = true;
            registration.runCleanup();
            scopes.add(registration.scope);
        }
        for (ScopedPopup popup : popupScopes.values()) {
            scopes.add(popup.scope());
        }
        popupScopes.clear();
        ownedWindows.clear();
        windowByScope.clear();
        for (ThemeScope scope : scopes) {
            try {
                scope.close();
            } catch (RuntimeException ex) {
                LOG.log(Level.WARNING, "Cannot close host theme scope", ex);
            }
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Host theme support is closed");
        }
    }

    private static void requireFxThread() {
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException(
                    "Host theme scopes require the JavaFX Application Thread");
        }
    }

    final class Registration implements AutoCloseable {

        private final Parent root;
        private final ThemeScope scope;
        private Runnable cleanup;
        private boolean closed;

        private Registration(Parent root, ThemeScope scope) {
            this.root = root;
            this.scope = scope;
        }

        void bindWindow(Window window) {
            HostThemeSupport.this.bindWindow(this, window);
        }

        private void setCleanup(Runnable action) {
            this.cleanup = action;
        }

        private void runCleanup() {
            Runnable action = cleanup;
            cleanup = null;
            if (action != null) {
                action.run();
            }
        }

        boolean isClosed() {
            return closed;
        }

        @Override
        public void close() {
            release(this);
        }
    }

    private record ScopedPopup(Parent root, ThemeScope scope) {
    }

    private final class DialogPaneBinding {

        private final DialogPane pane;
        private final Registration registration;
        private final ChangeListener<Scene> sceneListener;
        private final ChangeListener<Window> sceneWindowListener;
        private final ChangeListener<Boolean> showingListener;
        private Scene listenedScene;
        private Window window;
        private boolean disposed;

        private DialogPaneBinding(DialogPane pane, Registration registration) {
            this.pane = pane;
            this.registration = registration;
            this.sceneListener = (observable, oldScene, scene) -> watchScene(scene);
            this.sceneWindowListener = (observable, oldWindow, newWindow) -> bindWindow(newWindow);
            this.showingListener = (observable, wasShowing, showing) -> {
                if (wasShowing && !showing) {
                    registration.close();
                }
            };
        }

        private void start() {
            pane.sceneProperty().addListener(sceneListener);
            watchScene(pane.getScene());
        }

        private void watchScene(Scene scene) {
            if (listenedScene == scene) {
                return;
            }
            if (listenedScene != null) {
                listenedScene.windowProperty().removeListener(sceneWindowListener);
            }
            listenedScene = scene;
            if (scene != null) {
                scene.windowProperty().addListener(sceneWindowListener);
                bindWindow(scene.getWindow());
            } else {
                bindWindow(null);
            }
        }

        private void bindWindow(Window next) {
            if (disposed || next == window) {
                return;
            }
            if (window != null) {
                window.showingProperty().removeListener(showingListener);
            }
            window = next;
            if (window != null) {
                window.showingProperty().addListener(showingListener);
                registration.bindWindow(window);
            }
        }

        private void dispose() {
            if (disposed) {
                return;
            }
            disposed = true;
            pane.sceneProperty().removeListener(sceneListener);
            if (listenedScene != null) {
                listenedScene.windowProperty().removeListener(sceneWindowListener);
                listenedScene = null;
            }
            if (window != null) {
                window.showingProperty().removeListener(showingListener);
                window = null;
            }
        }
    }
}
