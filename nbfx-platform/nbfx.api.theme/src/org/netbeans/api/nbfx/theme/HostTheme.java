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

import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;

/**
 * Supplies the theme of a host application to embedded content. A host publishes an implementation
 * in the lookup it gives embedded content; the host owns the theme, so the shell must not install a
 * second one. Embedded content applies the host theme scoped to its own root, windows, dialogs and
 * popups without touching host scene styles or properties.
 *
 * @since 1.0
 */
public interface HostTheme {

    /** The host's active theme; never {@code null}.
     * @since 1.0
     */
    Theme theme();

    /**
     * Observable view of the host's active theme, updated when the host switches themes. The
     * embedded shell updates every host-theme scope when this property changes; changes should be
     * made on the JavaFX Application Thread. The default is a constant property holding
     * {@link #theme()}, preserving snapshot hosts that do not override it.
     *
     * @return the theme property, never {@code null}
     * @since 1.5
     */
    default ReadOnlyObjectProperty<Theme> themeProperty() {
        return new ReadOnlyObjectWrapper<>(null, "theme", theme()).getReadOnlyProperty();
    }
}
