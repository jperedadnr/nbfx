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
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import org.junit.Test;
import org.netbeans.api.nbfx.theme.ThemeTokens;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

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
}
