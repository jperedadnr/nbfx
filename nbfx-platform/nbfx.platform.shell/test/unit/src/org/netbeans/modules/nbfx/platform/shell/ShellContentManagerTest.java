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
package org.netbeans.modules.nbfx.platform.shell;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import javafx.scene.Node;
import org.junit.Test;
import org.netbeans.api.nbfx.content.Content;
import org.netbeans.api.nbfx.content.ContentId;
import org.netbeans.api.nbfx.content.ContentKind;
import org.netbeans.api.nbfx.content.ContentManager;
import org.netbeans.api.nbfx.content.ContentRequirements;
import org.netbeans.api.nbfx.content.ContentSource;
import org.netbeans.api.nbfx.content.ContentState;
import org.netbeans.api.nbfx.content.SourceHandler;
import org.netbeans.api.nbfx.content.TransferKind;
import org.openide.util.Lookup;
import org.openide.util.test.MockLookup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** The shell owns one content manager and publishes that instance in its lookup. */
public class ShellContentManagerTest {

    @Test
    public void shellLookupPublishesThePerShellContentManager() {
        ShellApplication shell = new ShellApplication();

        Lookup lookup = shell.shellLookup();
        ContentManager manager = lookup.lookup(ContentManager.class);

        assertNotNull("content manager in the shell lookup", manager);
        assertSame("the lookup exposes the owned instance", shell.getContentManager(), manager);
        assertTrue(manager.openContent().isEmpty());
    }

    @Test
    public void shellManagerOpensContentSourcesThroughRegisteredHandlers() throws Exception {
        AtomicReference<Content> created = new AtomicReference<>();
        SourceHandler handler = new SourceHandler() {
            @Override
            public Set<TransferKind> sourceKinds() {
                return Set.of(TransferKind.TEXT);
            }

            @Override
            public List<Content> open(ContentSource source) {
                Content content = new Content() {
                    @Override
                    public ContentId id() {
                        return ContentId.of("shell:source");
                    }

                    @Override
                    public String instanceKey() {
                        return "source";
                    }

                    @Override
                    public ContentKind kind() {
                        return ContentKind.VIEW;
                    }

                    @Override
                    public String title() {
                        return "Source";
                    }

                    @Override
                    public Node node() {
                        return null;
                    }

                    @Override
                    public Lookup getLookup() {
                        return Lookup.EMPTY;
                    }

                    @Override
                    public ContentRequirements requirements() {
                        return ContentRequirements.SESSION_ONLY;
                    }

                    @Override
                    public boolean canClose() {
                        return true;
                    }

                    @Override
                    public void close() {
                    }

                    @Override
                    public ContentState saveState() {
                        return ContentState.empty(id(), instanceKey());
                    }

                    @Override
                    public void dispose() {
                    }
                };
                created.set(content);
                return List.of(content);
            }
        };
        MockLookup.setInstances(handler);
        try {
            ShellApplication shell = new ShellApplication();
            ContentManager manager = shell.shellLookup().lookup(ContentManager.class);
            assertNotNull(manager);
            manager.open(ContentSource.of(TransferKind.TEXT, "hello"));
            assertSame(created.get(), manager.find(ContentId.of("shell:source")).orElseThrow());
            assertSame(created.get(), manager.activeContent().getValue());
            assertEquals(1, manager.openContent().size());
        } finally {
            MockLookup.setInstances();
        }
    }
}