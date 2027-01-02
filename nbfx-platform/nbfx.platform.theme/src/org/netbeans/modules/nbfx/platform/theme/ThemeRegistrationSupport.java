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

/**
 * Runtime validation of declarative theme registration entries. These rules mirror the checks in
 * the {@code api.theme} annotation processor, which keeps its own copy because it cannot depend
 * on this runtime module; {@code ThemeRegistrationParityTest} holds both copies to the same
 * decisions. Keeping this class free of JavaFX references lets the registry validate entries
 * without loading the theme engine.
 */
public final class ThemeRegistrationSupport {

    private static final String FORBIDDEN_FILE_CHARACTERS = "<>:\"|?*";

    private ThemeRegistrationSupport() {
    }

    /** Whether {@code id} is a file-safe atomic token usable as a theme id. */
    public static boolean isValidId(String id) {
        return id != null && !id.isBlank()
                && id.equals(id.trim())
                && !".".equals(id) && !"..".equals(id)
                && id.indexOf('/') < 0 && id.indexOf('\\') < 0
                && id.chars().noneMatch(character -> Character.isWhitespace(character)
                        || Character.isISOControl(character) || character == ','
                        || FORBIDDEN_FILE_CHARACTERS.indexOf(character) >= 0);
    }

    /** Whether {@code path} is a safe class-relative stylesheet resource path. */
    public static boolean isValidStylesheet(String path) {
        if (path == null || path.isBlank() || !path.equals(path.trim())
                || path.startsWith("/") || path.endsWith("/") || path.indexOf('\\') >= 0
                || path.chars().anyMatch(character -> Character.isISOControl(character)
                        || FORBIDDEN_FILE_CHARACTERS.indexOf(character) >= 0)) {
            return false;
        }
        for (String segment : path.split("/", -1)) {
            if (segment.isBlank() || ".".equals(segment) || "..".equals(segment)) {
                return false;
            }
        }
        return true;
    }

    /** Blank derives a readable name; non-blank literal names must be single-line text. */
    public static boolean isValidDisplayName(String name) {
        return name != null && name.chars().noneMatch(Character::isISOControl);
    }
}
