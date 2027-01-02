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
import java.util.Objects;
import java.util.function.Consumer;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.netbeans.api.nbfx.shell.DockWindow;
import org.netbeans.api.nbfx.shell.WindowClosePolicy;
import org.netbeans.api.nbfx.shell.WindowContent;
import org.netbeans.api.nbfx.shell.WindowId;
import org.netbeans.api.nbfx.shell.WindowKind;
import org.netbeans.api.nbfx.shell.WindowOptions;
import org.netbeans.api.nbfx.shell.WindowState;
import org.netbeans.api.nbfx.theme.ThemeManager;
import org.openide.util.Lookup;

/** Product-owned custom window backed by a JavaFX stage. */
final class CustomWindow implements DockWindow {

    private static final Logger LOG = Logger.getLogger(CustomWindow.class.getName());

    private final DefaultWindowManager owner;
    private final WindowId id;
    private final WindowOptions options;
    private final WindowContent content;
    private final Stage stage;
    private final Parent sceneRoot;
    private final boolean applyTheme;
    private HostThemeSupport.Registration hostTheme;
    private boolean closed;
    private boolean disposing;

    CustomWindow(DefaultWindowManager owner, WindowId id, WindowOptions options,
            WindowContent content, Consumer<Stage> configure) {
        this(owner, id, options, content, configure, true);
    }

    CustomWindow(DefaultWindowManager owner, WindowId id, WindowOptions options,
            WindowContent content, Consumer<Stage> configure, boolean applyTheme) {
        this.owner = Objects.requireNonNull(owner, "owner");
        this.id = Objects.requireNonNull(id, "id");
        this.options = Objects.requireNonNull(options, "options");
        this.content = Objects.requireNonNull(content, "content");
        Node root = Objects.requireNonNull(content.root(), "content root");
        if (root.getScene() != null || root.getParent() != null) {
            throw new IllegalArgumentException("Custom window content root is already attached");
        }
        this.applyTheme = applyTheme;
        this.sceneRoot = root instanceof Parent parent ? parent : new StackPane(root);
        this.stage = new Stage();
        try {
            Scene scene = new Scene(sceneRoot, options.width(), options.height());
            scene.getStylesheets().add(NbfxTabPane.stylesheet());
            if (applyTheme) {
                ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
                if (manager == null) {
                    throw new IllegalStateException(
                            "ThemeManager service is required to theme a custom window");
                }
                manager.attach(scene);
            } else {
                attachHostTheme();
            }
            stage.setScene(scene);
            Objects.requireNonNull(configure, "configure").accept(stage);
            stage.setWidth(options.width());
            stage.setHeight(options.height());
            stage.addEventFilter(WindowEvent.WINDOW_CLOSE_REQUEST, event -> {
                if (disposing) {
                    return;
                }
                event.consume();
                if (options.closePolicy() == WindowClosePolicy.HIDE) {
                    hide();
                } else {
                    close();
                }
            });
        } catch (RuntimeException | Error ex) {
            detachHostTheme();
            stage.setOnCloseRequest(null);
            try {
                stage.close();
            } catch (RuntimeException closeFailure) {
                ex.addSuppressed(closeFailure);
            }
            throw ex;
        }
    }

    private void attachHostTheme() {
        if (applyTheme || hostTheme != null && !hostTheme.isClosed()) {
            return;
        }
        hostTheme = Docking.registerHostTheme(sceneRoot, stage);
    }

    private void detachHostTheme() {
        HostThemeSupport.Registration registration = hostTheme;
        hostTheme = null;
        if (registration != null) {
            registration.close();
        }
    }

    DefaultWindowManager owner() {
        return owner;
    }

    WindowId windowId() {
        return id;
    }

    WindowOptions options() {
        return options;
    }

    Stage stage() {
        return stage;
    }

    @Override
    public WindowId id() {
        return id;
    }

    @Override
    public WindowKind kind() {
        return WindowKind.CUSTOM;
    }

    @Override
    public javafx.stage.Window window() {
        return stage;
    }

    @Override
    public org.netbeans.api.nbfx.layout.LayoutNode layout() {
        return null;
    }

    @Override
    public WindowContent content() {
        return content;
    }

    @Override
    public void show() {
        if (closed) {
            throw new IllegalStateException("Window is closed");
        }
        if (!applyTheme) {
            attachHostTheme();
        }
        WindowActivation.show(stage);
    }

    @Override
    public void hide() {
        if (!closed) {
            try {
                stage.hide();
            } finally {
                detachHostTheme();
                owner.saveCustomWindowBounds(this);
            }
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        if (options.closePolicy() == WindowClosePolicy.HIDE) {
            hide();
            return;
        }
        disposing = true;
        try {
            disposeContent();
        } finally {
            stage.close();
        }
    }

    @Override
    public String title() {
        String title = stage.getTitle();
        if (title != null && !title.isBlank()) {
            return title;
        }
        return options.title() == null || options.title().isBlank()
                ? id().value() : options.title();
    }

    @Override
    public WindowState state() {
        String profileId = options.profile() == null ? null : options.profile().id();
        return new WindowState(List.of(), stage.getX(), stage.getY(),
                stage.getWidth(), stage.getHeight(), false, Map.of(), profileId);
    }

    @Override
    public void dispose() {
        if (closed) {
            return;
        }
        disposing = true;
        try {
            disposeContent();
        } finally {
            stage.close();
        }
    }

    private void disposeContent() {
        if (closed) {
            return;
        }
        try {
            owner.saveCustomWindowBounds(this);
        } catch (RuntimeException ex) {
            LOG.log(Level.WARNING, "Cannot save bounds for custom window " + id, ex);
        }
        try {
            content.close();
        } catch (RuntimeException ex) {
            LOG.log(Level.WARNING, "Cannot close content for custom window " + id, ex);
        } finally {
            detachHostTheme();
            closed = true;
            owner.removeCustomWindow(this);
        }
    }
}
