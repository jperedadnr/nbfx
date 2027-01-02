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
package org.netbeans.api.nbfx.shell;

import java.util.Objects;
import javafx.stage.Window;
import org.netbeans.api.nbfx.resources.ResourceRef;

/**
 * Immutable options for one shell window.
 *
 * @param kind window kind
 * @param profile explicit chrome profile, or {@code null} to resolve one
 * @param title optional window title
 * @param icon optional window icon; a {@link ResourceRef} requires an installed, enabled owning module
 * @param owner optional owner window
 * @param modal whether the window is modal
 * @param width initial width
 * @param height initial height
 * @param resizable whether the user may resize the window
 * @param rememberBounds whether geometry is persisted
 * @param decoration optional decoration override
 * @param closePolicy what closing the window does
 * @since 1.4
 */
public record WindowOptions(
        WindowKind kind,
        ShellChromeProfile profile,
        String title,
        ResourceRef icon,
        Window owner,
        boolean modal,
        double width,
        double height,
        boolean resizable,
        boolean rememberBounds,
        WindowDecoration decoration,
        WindowClosePolicy closePolicy) {

    /**
     * Compatibility constructor using {@link WindowClosePolicy#CLOSE_CONTENT}.
     *
     * @param kind window kind
     * @param profile explicit chrome profile, or {@code null}
     * @param title optional window title
     * @param icon optional window icon
     * @param owner optional owner window
     * @param modal whether the window is modal
     * @param width initial width
     * @param height initial height
     * @param resizable whether the user may resize the window
     * @param rememberBounds whether geometry is persisted
     * @param decoration optional decoration override
     * @since 1.4
     */
    public WindowOptions(WindowKind kind, ShellChromeProfile profile, String title,
            ResourceRef icon, Window owner, boolean modal, double width, double height,
            boolean resizable, boolean rememberBounds, WindowDecoration decoration) {
        this(kind, profile, title, icon, owner, modal, width, height, resizable,
                rememberBounds, decoration, WindowClosePolicy.CLOSE_CONTENT);
    }

    public WindowOptions {
        kind = Objects.requireNonNull(kind, "kind");
        closePolicy = Objects.requireNonNull(closePolicy, "closePolicy");
        if (!Double.isFinite(width) || !Double.isFinite(height) || width <= 0.0d || height <= 0.0d) {
            throw new IllegalArgumentException("window dimensions must be finite and positive");
        }
    }

    /** Creates a builder for the required window kind. */
    public static Builder builder(WindowKind kind) {
        return new Builder(kind);
    }

    /** Fluent builder that keeps the positional record constructor for existing callers. */
    public static final class Builder {
        private final WindowKind kind;
        private ShellChromeProfile profile;
        private String title;
        private ResourceRef icon;
        private Window owner;
        private boolean modal;
        private double width = 900.0d;
        private double height = 650.0d;
        private boolean resizable = true;
        private boolean rememberBounds;
        private WindowDecoration decoration;
        private WindowClosePolicy closePolicy = WindowClosePolicy.CLOSE_CONTENT;

        private Builder(WindowKind kind) {
            this.kind = Objects.requireNonNull(kind, "kind");
        }

        public Builder profile(ShellChromeProfile profile) {
            this.profile = profile;
            return this;
        }

        public Builder title(String title) {
            this.title = title;
            return this;
        }

        /**
         * Sets the optional window icon. A {@link ResourceRef} resolves only through an installed,
         * enabled module; a missing or disabled module is logged and the icon is skipped.
         */
        public Builder icon(ResourceRef icon) {
            this.icon = icon;
            return this;
        }

        public Builder owner(Window owner) {
            this.owner = owner;
            return this;
        }

        public Builder modal(boolean modal) {
            this.modal = modal;
            return this;
        }

        public Builder size(double width, double height) {
            this.width = width;
            this.height = height;
            return this;
        }

        public Builder resizable(boolean resizable) {
            this.resizable = resizable;
            return this;
        }

        public Builder rememberBounds(boolean rememberBounds) {
            this.rememberBounds = rememberBounds;
            return this;
        }

        public Builder decoration(WindowDecoration decoration) {
            this.decoration = decoration;
            return this;
        }

        public Builder closePolicy(WindowClosePolicy closePolicy) {
            this.closePolicy = Objects.requireNonNull(closePolicy, "closePolicy");
            return this;
        }

        public WindowOptions build() {
            return new WindowOptions(kind, profile, title, icon, owner, modal, width, height,
                    resizable, rememberBounds, decoration, closePolicy);
        }
    }
}
