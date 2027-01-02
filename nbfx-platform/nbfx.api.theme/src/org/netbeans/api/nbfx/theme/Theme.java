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
import org.netbeans.api.nbfx.resources.ResourceRef;

/**
 * Immutable theme metadata: a concrete color mode, an accent scheme, ordered stylesheets and typed
 * tokens. Concrete themes resolve {@link ThemeMode#SYSTEM} through the manager and report the
 * effective {@link ThemeMode#LIGHT} or {@link ThemeMode#DARK} mode.
 *
 * @since 1.0
 */
public interface Theme {

    /** Stable theme id, for example {@code light} or {@code dark}.
     * @since 1.0
     */
    String id();

    /** Localized user-visible theme name.
     * @since 1.0
     */
    String displayName();

    /** Effective color mode of this theme.
     * @since 1.0
     */
    ThemeMode mode();

    /** Active accent scheme id.
     * @since 1.0
     */
    String accentScheme();

    /** Ordered theme stylesheets as module-relative resource references.
     * @since 1.0
     */
    List<ResourceRef> stylesheets();

    /**
     * Typed and raw token snapshot of this theme. Implementations may load the snapshot on first
     * access; when loading is backed by files parsed off the JavaFX Application Thread, the first
     * call can wait for that background parse. Later calls return the cached snapshot.
     *
     * @return the token snapshot, never {@code null}
     * @since 1.0
     */
    ThemeTokens tokens();
}
