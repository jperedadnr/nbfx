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

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.netbeans.api.nbfx.resources.ResourceRef;
import org.netbeans.api.nbfx.theme.Theme;
import org.netbeans.api.nbfx.theme.ThemeMode;
import org.netbeans.api.nbfx.theme.ThemeTokens;
import org.netbeans.modules.nbfx.platform.theme.NbfxTheme;

/**
 * Immutable manager theme snapshot whose typed tokens come from the shared background cache.
 * The first token access may wait for a cold cache entry; subsequent accesses are cached.
 */
final class DefaultTheme implements Theme {

    private final String id;
    private final String displayName;
    private final ThemeMode mode;
    private final String accentScheme;
    private final List<ResourceRef> stylesheets;

    DefaultTheme(String id, String displayName, ThemeMode mode, String accentScheme) {
        this.id = Objects.requireNonNull(id, "id");
        this.displayName = Objects.requireNonNull(displayName, "displayName");
        this.mode = Objects.requireNonNull(mode, "mode");
        this.accentScheme = Objects.requireNonNull(accentScheme, "accentScheme");
        List<ResourceRef> refs = new ArrayList<>();
        refs.add(ThemeResources.themeRef(id));
        boolean dark = mode == ThemeMode.DARK;
        String accentUrl = AccentSchemes.url(accentScheme, dark);
        if (accentUrl != null) {
            refs.add(ResourceRef.of(ThemeResources.MODULE,
                    AccentSchemes.resourcePath(accentScheme, dark)));
        }
        this.stylesheets = List.copyOf(refs);
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public String displayName() {
        return displayName;
    }

    @Override
    public ThemeMode mode() {
        return mode;
    }

    @Override
    public String accentScheme() {
        return accentScheme;
    }

    @Override
    public List<ResourceRef> stylesheets() {
        return stylesheets;
    }

    @Override
    public ThemeTokens tokens() {
        return DefaultThemeTokens.load(id, accentScheme, mode == ThemeMode.DARK);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Theme theme
                && id.equals(theme.id())
                && mode == theme.mode()
                && accentScheme.equals(theme.accentScheme());
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, mode, accentScheme);
    }

    @Override
    public String toString() {
        return "Theme[" + id + ", " + mode + ", " + accentScheme + "]";
    }
}
