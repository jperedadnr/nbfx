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

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.Test;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** Theme policy validation and exactly-one service resolution. */
public class ThemePolicyTest {

    @Test
    public void policyCopiesAccentsAndValidatesIds() {
        List<String> accents = new ArrayList<>(List.of("default", "teal"));
        ThemePolicy policy = new ThemePolicy("product:theme", "light", ThemeMode.SYSTEM,
                true, accents);
        accents.clear();
        assertEquals(List.of("default", "teal"), policy.shippedAccents());
        assertThrows(UnsupportedOperationException.class,
                () -> policy.shippedAccents().add("purple"));

        assertThrows(IllegalArgumentException.class,
                () -> new ThemePolicy(" ", "light", ThemeMode.LIGHT, true, List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new ThemePolicy("p", "dark theme", ThemeMode.LIGHT, true, List.of()));
        assertThrows(NullPointerException.class,
                () -> new ThemePolicy("p", "light", null, true, List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new ThemePolicy("p", "light", ThemeMode.LIGHT, true,
                        List.of("teal", "teal")));

        ThemePolicy single = new ThemePolicy("p", "light", ThemeMode.SYSTEM, true, List.of());
        assertTrue(single.alternateDefaultTheme() == null);
        ThemePolicy paired = new ThemePolicy("p", "light", ThemeMode.SYSTEM, true, List.of(),
                "dark");
        assertEquals("dark", paired.alternateDefaultTheme());
        assertThrows(IllegalArgumentException.class,
                () -> new ThemePolicy("p", "light", ThemeMode.SYSTEM, true, List.of(),
                        "light"));
        assertThrows(IllegalArgumentException.class,
                () -> new ThemePolicy("p", "light", ThemeMode.SYSTEM, true, List.of(),
                        "dark theme"));
    }

    @Test
    public void resolvesExactlyOneMatchingPolicy() {
        ThemePolicy policy = new ThemePolicy("product:theme", "dark", ThemeMode.DARK,
                true, List.of("teal"));
        Lookup lookup = Lookups.fixed((ThemePolicyProvider) () -> policy);
        assertEquals(Optional.of(policy), ThemePolicyProvider.resolve("product:theme", lookup));
        assertTrue(ThemePolicyProvider.resolve("other:theme", lookup).isEmpty());
        assertTrue(ThemePolicyProvider.resolve("product:theme", Lookup.EMPTY).isEmpty());
        assertThrows(IllegalStateException.class, () -> ThemePolicyProvider.resolve(
                "product:theme", Lookups.fixed((ThemePolicyProvider) () -> policy,
                        (ThemePolicyProvider) () -> policy)));
        assertThrows(IllegalStateException.class, () -> ThemePolicyProvider.resolve(
                "product:theme", Lookups.fixed((ThemePolicyProvider) () -> null)));
    }
}
