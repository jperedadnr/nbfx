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

import java.lang.reflect.Method;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/**
 * Holds the runtime {@link ThemeRegistrationSupport} validators and the compile-time
 * {@code ThemeRegistrationProcessor} copy to the same decisions so they cannot drift.
 */
public class ThemeRegistrationParityTest {

    private static final List<String> IDS = List.of(
            "custom.ocean", "notes.theme-2", "a", "Dark_Theme", "high-contrast", "template",
            "", "   ", " leading", "trailing ", "bad id", "bad\tid", "bad\nid", "bad,id",
            "bad/id", "bad\\id", "bad:id", "bad*id", "bad?id", "bad\"id", "bad<id", "bad>id",
            "bad|id", ".", "..", "a\u0001b");
    private static final List<String> STYLESHEETS = List.of(
            "ocean.css", "icons/theme.css", "a/b/c.css", "theme-1.2.css",
            "", " ", " /ocean.css", "/ocean.css", "ocean.css ", "ocean.css/", "a//b.css",
            "./ocean.css", "a/../b.css", "a/./b.css", "a\\b.css", "ocean:dark.css",
            "ocean*.css", "ocean?.css", "ocean\"x.css", "ocean<x.css", "ocean>x.css",
            "ocean|x.css", "a\nb.css", "a\u0001b.css", "..");
    private static final List<String> DISPLAY_NAMES = List.of(
            "Ocean", "", "  ", "A - B", "\u65e5\u672c\u8a9e",
            "Ocean\nDark", "Ocean\rDark", "Ocean\tDark", "Ocean\u0000Dark", "\u001f");

    @Test
    public void processorAndRuntimeValidatorsAgree() throws Exception {
        Class<?> processor = Class.forName(
                "org.netbeans.modules.nbfx.api.theme.processors.ThemeRegistrationProcessor");
        Method isValidId = validator(processor, "isValidId");
        Method isValidStylesheet = validator(processor, "isValidStylesheet");
        Method isValidDisplayName = validator(processor, "isValidDisplayName");

        for (String id : IDS) {
            assertEquals("id '" + id + "'", isValidId.invoke(null, id),
                    ThemeRegistrationSupport.isValidId(id));
        }
        for (String path : STYLESHEETS) {
            assertEquals("stylesheet '" + path + "'", isValidStylesheet.invoke(null, path),
                    ThemeRegistrationSupport.isValidStylesheet(path));
        }
        for (String name : DISPLAY_NAMES) {
            assertEquals("displayName '" + name + "'", isValidDisplayName.invoke(null, name),
                    ThemeRegistrationSupport.isValidDisplayName(name));
        }
        assertEquals("null id", isValidId.invoke(null, (Object) null),
                ThemeRegistrationSupport.isValidId(null));
        assertEquals("null stylesheet", isValidStylesheet.invoke(null, (Object) null),
                ThemeRegistrationSupport.isValidStylesheet(null));
        assertEquals("null displayName", isValidDisplayName.invoke(null, (Object) null),
                ThemeRegistrationSupport.isValidDisplayName(null));
    }

    private static Method validator(Class<?> processor, String name) throws Exception {
        Method method = processor.getDeclaredMethod(name, String.class);
        method.setAccessible(true);
        assertNotNull(method);
        return method;
    }
}
