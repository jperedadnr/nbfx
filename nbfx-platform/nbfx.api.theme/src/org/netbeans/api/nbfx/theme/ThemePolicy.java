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

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable product theme defaults. A product names its policy id in
 * {@code Product.themePolicyId()}; the theme subsystem resolves the matching
 * {@link ThemePolicyProvider}.
 *
 * @param id stable policy id
 * @param defaultTheme default theme id; for concrete {@code LIGHT}/{@code DARK} modes its color
 *        scheme must match the mode, while {@code SYSTEM} follows the OS and uses the default for
 *        the OS color scheme
 * @param mode default mode ({@code SYSTEM}, {@code LIGHT} or {@code DARK})
 * @param userSelectable whether the user may change theme/mode/accent
 * @param shippedAccents ordered accent scheme ids shipped with the product; an empty list
 *        exposes only the {@code default} scheme
 * @param alternateDefaultTheme optional default theme for the opposite color scheme, or
 *        {@code null} when the product ships only one default; when present it must have the
 *        opposite scheme from {@code defaultTheme}, and the matching one is chosen for
 *        {@code SYSTEM} or an explicitly selected concrete mode (since 1.5)
 * @since 1.0
 */
public record ThemePolicy(
        String id,
        String defaultTheme,
        ThemeMode mode,
        boolean userSelectable,
        List<String> shippedAccents,
        String alternateDefaultTheme) {

    /** A policy with a single default theme for its own scheme. */
    public ThemePolicy(String id, String defaultTheme, ThemeMode mode, boolean userSelectable,
            List<String> shippedAccents) {
        this(id, defaultTheme, mode, userSelectable, shippedAccents, null);
    }

    public ThemePolicy {
        id = requireId(id, "themePolicy.id");
        defaultTheme = requireId(defaultTheme, "themePolicy.defaultTheme");
        Objects.requireNonNull(mode, "themePolicy.mode");
        shippedAccents = List.copyOf(Objects.requireNonNull(
                shippedAccents, "themePolicy.shippedAccents"));
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < shippedAccents.size(); i++) {
            String accent = requireId(shippedAccents.get(i),
                    "themePolicy.shippedAccents[" + i + "]");
            if (!seen.add(accent)) {
                throw new IllegalArgumentException("Duplicate accent scheme: " + accent);
            }
        }
        if (alternateDefaultTheme != null) {
            alternateDefaultTheme = requireId(alternateDefaultTheme,
                    "themePolicy.alternateDefaultTheme");
            if (alternateDefaultTheme.equals(defaultTheme)) {
                throw new IllegalArgumentException("themePolicy.alternateDefaultTheme must differ"
                        + " from themePolicy.defaultTheme");
            }
        }
    }

    private static String requireId(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank() || !value.equals(value.trim())) {
            throw new IllegalArgumentException(field + " must be non-blank and trimmed");
        }
        if (value.chars().anyMatch(character -> Character.isWhitespace(character)
                || Character.isISOControl(character) || character == ',')) {
            throw new IllegalArgumentException(field + " must be an atomic id token");
        }
        return value;
    }
}
