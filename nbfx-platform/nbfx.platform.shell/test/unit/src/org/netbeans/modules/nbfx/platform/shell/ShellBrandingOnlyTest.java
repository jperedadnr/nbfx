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

import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.After;
import org.junit.Test;
import org.netbeans.api.nbfx.shell.ShellContext;
import org.netbeans.api.nbfx.shell.ShellFrame;
import org.netbeans.api.nbfx.shell.ShellProvider;
import org.netbeans.api.nbfx.shell.ShellRegionContext;
import org.netbeans.api.nbfx.shell.ShellRegionHost;
import org.netbeans.api.nbfx.shell.ShellRegionKind;
import org.netbeans.api.nbfx.shell.ShellRegionSpec;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Branding alone drives title, style, icons, minimum size and lifecycle hooks. */
public class ShellBrandingOnlyTest {

    @After
    public void hideWindows() throws InterruptedException {
        JavaFxTestSupport.hideWindows();
    }

    @Test
    public void brandingOnlyDrivesTitleStyleIconsAndHooks() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            Preferences prefs = Preferences.userRoot().node(
                    "org/netbeans/modules/nbfx/shell-branding-test/" + System.nanoTime());
            try {
                RecordingBranding branding = new RecordingBranding("Brand App", "Brand Title",
                        "Brand Title");
                Application application = new Application(
                        (context, profile) -> new Frame(context),
                        Lookups.fixed(branding),
                        new org.netbeans.modules.nbfx.platform.docking.ViewStateStore(prefs));
                application.start(new Stage());

                assertEquals("Brand Title", application.getStage().getTitle());
                assertEquals(640, application.getStage().getMinWidth(), 0);
                assertEquals(480, application.getStage().getMinHeight(), 0);
                assertEquals("Open a note", placeholderText(application));
                assertTrue(application.getRoot().getStyleClass().contains("brand-root"));
                assertTrue(application.getStage().getScene().getStylesheets().stream()
                        .anyMatch(stylesheet -> stylesheet.endsWith(
                                RecordingBranding.BRAND_STYLESHEET)));
                assertEquals(1, application.getStage().getIcons().size());
                assertEquals(0, branding.disposed.get());

                branding.liveTitle.set("Brand Title - document");
                assertEquals("Brand Title - document", application.getStage().getTitle());
                application.disposeBranding();
                assertEquals(1, branding.disposed.get());
                return null;
            } finally {
                try {
                    prefs.removeNode();
                } catch (BackingStoreException ex) {
                    throw new AssertionError(ex);
                }
            }
        });
    }

    private static String placeholderText(ShellApplication application) {
        return application.getMainPane().getChildrenUnmodifiable().stream()
                .filter(Label.class::isInstance)
                .map(Label.class::cast)
                .filter(label -> label.getStyleClass().contains("nbfx-editor-placeholder"))
                .map(Label::getText)
                .findFirst()
                .orElseThrow();
    }

    private static final class Application extends ShellApplication {

        private final ShellProvider provider;
        private final Lookup extra;

        private Application(ShellProvider provider, Lookup extra,
                org.netbeans.modules.nbfx.platform.docking.ViewStateStore stateStore) {
            super(stateStore);
            this.provider = provider;
            this.extra = extra;
        }

        @Override
        protected Lookup shellLookup() {
            return new ProxyLookup(Lookups.fixed(provider), extra, super.shellLookup());
        }
    }

    private static final class Frame implements ShellFrame {

        private final ShellContext context;
        private final ShellRegionHost host;
        private final StackPane root = new StackPane();
        private ShellRegionSpec dock;
        private Node dockNode;

        private Frame(ShellContext context) {
            this.context = context;
            this.host = context.lookup().lookup(ShellRegionHost.class);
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
        }
    }
}
