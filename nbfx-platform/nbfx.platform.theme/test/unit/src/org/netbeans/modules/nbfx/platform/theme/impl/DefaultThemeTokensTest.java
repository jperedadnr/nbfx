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

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import org.junit.Test;
import org.netbeans.api.nbfx.theme.ThemeManager;
import org.netbeans.api.nbfx.theme.ThemeMode;
import org.netbeans.api.nbfx.theme.ThemeTokens;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;
import org.openide.util.Lookup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** Background token loading, caching and invalidation. */
public class DefaultThemeTokensTest {

    @Test
    public void tokensLoadOnBackgroundExecutorAndAreCachedByKey() throws Exception {
        Executor previous = DefaultThemeTokens.executor;
        AtomicInteger loads = new AtomicInteger();
        AtomicBoolean onFx = new AtomicBoolean(true);
        CountDownLatch ran = new CountDownLatch(1);
        DefaultThemeTokens.invalidateAll();
        DefaultThemeTokens.executor = task -> {
            Thread thread = new Thread(() -> {
                loads.incrementAndGet();
                onFx.set(Platform.isFxApplicationThread());
                try {
                    task.run();
                } finally {
                    ran.countDown();
                }
            }, "nbfx-theme-token-test");
            thread.setDaemon(true);
            thread.start();
        };
        try {
            AtomicReference<CompletableFuture<ThemeTokens>> first = new AtomicReference<>();
            JavaFxTestSupport.onFx(() -> {
                first.set(DefaultThemeTokens.prefetch("light", "default", false));
                return null;
            });
            ThemeTokens tokens = first.get().get(5, TimeUnit.SECONDS);
            org.junit.Assert.assertTrue("loader task finished", ran.await(5, TimeUnit.SECONDS));
            assertFalse("token parsing does not run on the FX thread", onFx.get());
            assertNotNull(tokens.color("-nbfx-accent"));
            assertEquals("one parse for the first load", 1, loads.get());

            CompletableFuture<ThemeTokens> again =
                    DefaultThemeTokens.prefetch("light", "default", false);
            assertSame("same theme/accent/mode reuses the cached future", first.get(), again);
            assertEquals("cache hit does not parse again", 1, loads.get());

            CompletableFuture<ThemeTokens> teal =
                    DefaultThemeTokens.prefetch("light", "teal", false);
            assertNotSame(first.get(), teal);
            assertNotNull(teal.get(5, TimeUnit.SECONDS).color("-nbfx-accent"));
            assertEquals("different accent has its own cache entry", 2, loads.get());

            DefaultThemeTokens.invalidateAll();
            CompletableFuture<ThemeTokens> fresh =
                    DefaultThemeTokens.prefetch("light", "default", false);
            assertNotSame(first.get(), fresh);
            assertNotNull(fresh.get(5, TimeUnit.SECONDS).color("-nbfx-accent"));
            assertEquals("invalidation forces a fresh parse", 3, loads.get());
        } finally {
            DefaultThemeTokens.executor = previous;
            DefaultThemeTokens.invalidateAll();
        }
    }

    @Test
    public void failedParseIsRemovedSoLaterLoadsRetry() throws Exception {
        Executor previousExecutor = DefaultThemeTokens.executor;
        java.util.function.Function<DefaultThemeTokens.Key, ThemeTokens> previousParser =
                DefaultThemeTokens.parser;
        DefaultThemeTokens.invalidateAll();
        DefaultThemeTokens.executor = Runnable::run;
        DefaultThemeTokens.parser = key -> {
            throw new IllegalStateException("broken parse");
        };
        try {
            CompletableFuture<ThemeTokens> failed =
                    DefaultThemeTokens.prefetch("light", "default", false);
            ExecutionException thrown = assertThrows(ExecutionException.class,
                    () -> failed.get(5, TimeUnit.SECONDS));
            assertEquals("broken parse", thrown.getCause().getMessage());

            DefaultThemeTokens.parser = previousParser;
            CompletableFuture<ThemeTokens> retried =
                    DefaultThemeTokens.prefetch("light", "default", false);
            assertNotSame("failed future is not retained", failed, retried);
            assertNotNull(retried.get(5, TimeUnit.SECONDS).color("-nbfx-accent"));
        } finally {
            DefaultThemeTokens.parser = previousParser;
            DefaultThemeTokens.executor = previousExecutor;
            DefaultThemeTokens.invalidateAll();
        }
    }

    @Test
    public void defaultThemeDoesNotPrefetchUntilTokensAreRead() {
        Executor previous = DefaultThemeTokens.executor;
        AtomicInteger loads = new AtomicInteger();
        DefaultThemeTokens.invalidateAll();
        DefaultThemeTokens.executor = task -> {
            loads.incrementAndGet();
            task.run();
        };
        try {
            DefaultTheme theme = new DefaultTheme("light", "Light", ThemeMode.LIGHT, "default");
            assertEquals("constructing a theme does not parse tokens", 0, loads.get());
            assertNotNull(theme.tokens().color("-nbfx-accent"));
            assertEquals("token access loads the snapshot", 1, loads.get());
        } finally {
            DefaultThemeTokens.executor = previous;
            DefaultThemeTokens.invalidateAll();
        }
    }

    @Test
    public void listingManagerThemesDoesNotPrefetchTheirTokens() throws Exception {
        Executor previous = DefaultThemeTokens.executor;
        AtomicInteger loads = new AtomicInteger();
        DefaultThemeTokens.invalidateAll();
        DefaultThemeTokens.executor = task -> {
            loads.incrementAndGet();
            task.run();
        };
        try {
            JavaFxTestSupport.onFx(() -> {
                ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
                assertNotNull("ThemeManager service", manager);
                int before = loads.get();
                assertTrue("manager lists themes", manager.themes().size() > 1);
                assertEquals("listing themes only prefetches the active theme, if any",
                        before, loads.get());
                return null;
            });
        } finally {
            DefaultThemeTokens.executor = previous;
            DefaultThemeTokens.invalidateAll();
        }
    }
}
