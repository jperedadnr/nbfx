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
package org.netbeans.modules.nbfx.platform.content;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javafx.scene.Node;
import org.junit.After;
import org.junit.Test;
import org.netbeans.api.nbfx.content.Content;
import org.netbeans.api.nbfx.content.ContentCreationException;
import org.netbeans.api.nbfx.content.ContentId;
import org.netbeans.api.nbfx.content.ContentKind;
import org.netbeans.api.nbfx.content.ContentRequirements;
import org.netbeans.api.nbfx.content.ContentSource;
import org.netbeans.api.nbfx.content.ContentState;
import org.netbeans.api.nbfx.content.SourceHandler;
import org.netbeans.api.nbfx.content.TransferKind;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;
import org.openide.util.test.MockLookup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** Source routing selects the highest-priority matching handler and opens all its contents. */
public class SourceRouterTest {

    @After
    public void resetLookup() {
        MockLookup.setInstances();
    }

    @Test
    public void routesEachSourceKindToItsHandler() throws Exception {
        SourceHandler files = new Handler("files", 0, Set.of(TransferKind.FILES),
                source -> List.of(content("test:file", "one")));
        SourceHandler uris = new Handler("uris", 0, Set.of(TransferKind.URIS),
                source -> List.of(content("test:uri", "one")));
        SourceHandler text = new Handler("text", 0, Set.of(TransferKind.TEXT),
                source -> List.of(content("test:text", "one")));
        SourceHandler nodes = new Handler("nodes", 0, Set.of(TransferKind.NODES),
                source -> List.of(content("test:node", "one")));
        List<SourceHandler> handlers = List.of(files, uris, text, nodes);

        assertSame(files, SourceRouter.open(
                ContentSource.of(TransferKind.FILES, "a", "b"), handlers).orElseThrow().handler());
        assertSame(uris, SourceRouter.open(
                ContentSource.of(TransferKind.URIS, "https://example.test"), handlers)
                .orElseThrow().handler());
        assertSame(text, SourceRouter.open(
                ContentSource.of(TransferKind.TEXT, "hello"), handlers).orElseThrow().handler());
        assertSame(nodes, SourceRouter.open(
                ContentSource.of(TransferKind.NODES, "node"), handlers).orElseThrow().handler());
        assertTrue(SourceRouter.open(ContentSource.of(TransferKind.CONTENT, "c"), handlers)
                .isEmpty());
    }

    @Test
    public void priorityAndHandlingPredicateChooseTheHandler() throws Exception {
        SourceHandler low = new Handler("low", 1, Set.of(TransferKind.FILES),
                source -> List.of(content("test:low", "one")));
        SourceHandler high = new Handler("high", 10, Set.of(TransferKind.FILES),
                source -> List.of(content("test:high", "one")));
        SourceHandler rejecting = new Handler("rejecting", 20, Set.of(TransferKind.FILES),
                source -> List.of(content("test:rejecting", "one"))) {
            @Override
            public boolean canHandle(ContentSource source) {
                return false;
            }
        };

        SourceRouter.ResolvedSource resolved = SourceRouter.open(
                ContentSource.of(TransferKind.FILES, "one"), List.of(low, high, rejecting))
                .orElseThrow();
        assertSame(high, resolved.handler());
        assertEquals(List.of("test:high"), resolved.contents().stream()
                .map(content -> content.id().value()).toList());
    }

    @Test
    public void multiFileHandlerOpensEveryContentThroughManager() throws Exception {
        SourceHandler files = new Handler("multi", 0, Set.of(TransferKind.FILES),
                source -> source.data().lookupAll(String.class).stream()
                        .map(name -> content("test:file." + name, name)).toList());
        DefaultContentManager manager = new DefaultContentManager(() -> List.of(files));

        manager.open(ContentSource.of(TransferKind.FILES, "a", "b", "c"));

        assertEquals(3, manager.openContent().size());
        assertEquals(List.of("test:file.a", "test:file.b", "test:file.c"),
                manager.openContent().stream().map(content -> content.id().value()).toList());
        assertEquals("test:file.a", manager.activeContent().getValue().id().value());
    }

    @Test
    public void sourceOpenAlwaysActivatesFirstAndReleasesDuplicateCandidates() throws Exception {
        AtomicInteger firstClose = new AtomicInteger();
        AtomicInteger firstDispose = new AtomicInteger();
        Attachment first = new Attachment(firstClose, firstDispose);
        SourceHandler firstHandler = new Handler("first", 0, Set.of(TransferKind.TEXT),
                source -> List.of(content("test:same", "first", first)));
        AtomicInteger otherClose = new AtomicInteger();
        AtomicInteger otherDispose = new AtomicInteger();
        SourceHandler otherHandler = new Handler("other", 0, Set.of(TransferKind.TEXT),
                source -> List.of(content("test:other", "other",
                        new Attachment(otherClose, otherDispose))));
        AtomicInteger duplicateClose = new AtomicInteger();
        AtomicInteger duplicateDispose = new AtomicInteger();
        AtomicReference<Content> candidate = new AtomicReference<>();
        SourceHandler duplicateHandler = new Handler("duplicate", 0, Set.of(TransferKind.TEXT),
                source -> {
                    Content content = content("test:same", "duplicate",
                            new Attachment(duplicateClose, duplicateDispose));
                    candidate.set(content);
                    return List.of(content);
                });
        AtomicReference<SourceHandler> handler = new AtomicReference<>(firstHandler);
        DefaultContentManager manager = new DefaultContentManager(() -> List.of(handler.get()));

        manager.open(ContentSource.of(TransferKind.TEXT, "first"));
        Content original = manager.find(ContentId.of("test:same")).orElseThrow();
        assertSame(original, manager.activeContent().getValue());

        handler.set(otherHandler);
        manager.open(ContentSource.of(TransferKind.TEXT, "other"));
        assertEquals("test:other", manager.activeContent().getValue().id().value());
        assertEquals("test:same", original.id().value());

        handler.set(duplicateHandler);
        manager.open(ContentSource.of(TransferKind.TEXT, "duplicate"));
        assertEquals("duplicate open does not add a second content", 2, manager.openContent().size());
        assertSame("duplicate open reuses the open instance", original,
                manager.find(ContentId.of("test:same")).orElseThrow());
        assertSame("the first resulting content is activated", original,
                manager.activeContent().getValue());
        assertEquals("an unopened duplicate is disposed, not closed", 0, duplicateClose.get());
        assertEquals(1, duplicateDispose.get());
        assertEquals(0, firstClose.get());
        assertEquals(0, firstDispose.get());
    }

    @Test
    public void duplicateCleanupFailureDoesNotFailAnOpenedContent() throws Exception {
        AtomicInteger duplicateDispose = new AtomicInteger();
        SourceHandler original = new Handler("original", 0, Set.of(TransferKind.TEXT),
                source -> List.of(content("test:same", "original")));
        SourceHandler duplicate = new Handler("duplicate", 0, Set.of(TransferKind.TEXT),
                source -> List.of(new Content() {
                    @Override
                    public ContentId id() {
                        return ContentId.of("test:same");
                    }

                    @Override
                    public String instanceKey() {
                        return "duplicate";
                    }

                    @Override
                    public ContentKind kind() {
                        return ContentKind.VIEW;
                    }

                    @Override
                    public String title() {
                        return "duplicate";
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
                        duplicateDispose.incrementAndGet();
                        throw new IllegalStateException("cleanup failed");
                    }
                }));
        AtomicReference<SourceHandler> handler = new AtomicReference<>(original);
        DefaultContentManager manager = new DefaultContentManager(() -> List.of(handler.get()));

        manager.open(ContentSource.of(TransferKind.TEXT, "original"));
        Content opened = manager.find(ContentId.of("test:same")).orElseThrow();
        handler.set(duplicate);
        manager.open(ContentSource.of(TransferKind.TEXT, "duplicate"));

        assertEquals(1, duplicateDispose.get());
        assertEquals(1, manager.openContent().size());
        assertSame("the opened content remains active after cleanup failure", opened,
                manager.activeContent().getValue());
    }

    @Test
    public void priorityFailureAndNullSourceKindsAreWrapped() {
        SourceHandler brokenPriority = new Handler("broken-priority", 0,
                Set.of(TransferKind.TEXT), source -> List.of(content("test:priority", "one"))) {
            @Override
            public int priority() {
                throw new IllegalStateException("priority failed");
            }
        };
        ContentCreationException priority = assertThrows(ContentCreationException.class,
                () -> SourceRouter.open(ContentSource.of(TransferKind.TEXT, "x"),
                        List.of(brokenPriority)));
        assertTrue(priority.getMessage().contains("declaring priority"));
        assertEquals("priority failed", priority.getCause().getMessage());

        SourceHandler nullKinds = new Handler("null-kinds", 0, null,
                source -> List.of(content("test:kinds", "one")));
        ContentCreationException kinds = assertThrows(ContentCreationException.class,
                () -> SourceRouter.open(ContentSource.of(TransferKind.TEXT, "x"),
                        List.of(nullKinds)));
        assertTrue(kinds.getMessage().contains("declaring source kinds"));
        assertTrue(kinds.getCause() instanceof NullPointerException);
    }

    @Test
    public void unknownAndFailingSourcesReportCreationErrors() throws Exception {
        SourceHandler handler = new Handler("broken", 0, Set.of(TransferKind.URIS),
                source -> List.of()) {
            @Override
            public List<Content> open(ContentSource source) throws ContentCreationException {
                if (source.data().lookup(String.class).contains("throw")) {
                    throw new ContentCreationException("cannot open");
                }
                return super.open(source);
            }
        };
        DefaultContentManager manager = new DefaultContentManager(() -> List.of(handler));

        ContentCreationException unknown = assertThrows(ContentCreationException.class,
                () -> manager.open(ContentSource.of(TransferKind.TEXT, "hello")));
        assertTrue(unknown.getMessage().contains("text"));
        ContentCreationException empty = assertThrows(ContentCreationException.class,
                () -> manager.open(ContentSource.of(TransferKind.URIS, "https://example.test")));
        assertTrue(empty.getMessage().contains("returned no content"));
        ContentCreationException thrown = assertThrows(ContentCreationException.class,
                () -> manager.open(ContentSource.of(TransferKind.URIS, "throw")));
        assertEquals("cannot open", thrown.getMessage());
        assertTrue(manager.openContent().isEmpty());
    }

    @Test
    public void discoversLookupHandlersInPriorityOrder() {
        SourceHandler low = new Handler("low", 1, Set.of(TransferKind.TEXT),
                source -> List.of(content("test:low", "one")));
        SourceHandler high = new Handler("high", 5, Set.of(TransferKind.TEXT),
                source -> List.of(content("test:high", "one")));
        MockLookup.setInstances(low, high);

        List<SourceHandler> discovered = SourceRouter.discover();
        assertSame(high, discovered.get(0));
        assertSame(low, discovered.get(1));
    }

    @Test
    public void invalidHandlerResultsAndRuntimeFailuresAreReported() throws Exception {
        SourceHandler nullList = new Handler("null-list", 0, Set.of(TransferKind.TEXT),
                source -> null);
        ContentCreationException noContent = assertThrows(ContentCreationException.class,
                () -> SourceRouter.open(ContentSource.of(TransferKind.TEXT, "x"),
                        List.of(nullList)));
        assertTrue(noContent.getMessage().contains("returned no content"));

        SourceHandler nullContent = new Handler("null-content", 0, Set.of(TransferKind.TEXT),
                source -> java.util.Arrays.asList((Content) null));
        ContentCreationException nullItem = assertThrows(ContentCreationException.class,
                () -> SourceRouter.open(ContentSource.of(TransferKind.TEXT, "x"),
                        List.of(nullContent)));
        assertTrue(nullItem.getMessage().contains("null content"));

        SourceHandler duplicate = new Handler("duplicate", 0, Set.of(TransferKind.TEXT),
                source -> List.of(content("test:duplicate", "a"),
                        content("test:duplicate", "b")));
        DefaultContentManager manager = new DefaultContentManager(() -> List.of(duplicate));
        ContentCreationException duplicateId = assertThrows(ContentCreationException.class,
                () -> manager.open(ContentSource.of(TransferKind.TEXT, "x")));
        assertTrue(duplicateId.getMessage().contains("duplicate content id test:duplicate"));
        assertTrue(manager.openContent().isEmpty());

        SourceHandler broken = new Handler("broken-runtime", 0, Set.of(TransferKind.TEXT),
                source -> {
                    throw new IllegalStateException("boom");
                });
        ContentCreationException runtime = assertThrows(ContentCreationException.class,
                () -> SourceRouter.open(ContentSource.of(TransferKind.TEXT, "x"),
                        List.of(broken)));
        assertTrue(runtime.getMessage().contains(Handler.class.getName()));
        assertTrue(runtime.getMessage().contains("nbfx:text"));
        assertTrue(runtime.getCause() instanceof IllegalStateException);
        assertEquals("boom", runtime.getCause().getMessage());
    }

    @Test
    public void runtimeFailureInCanHandleIsWrapped() {
        SourceHandler rejecting = new Handler("broken-predicate", 0,
                Set.of(TransferKind.TEXT), source -> List.of(content("test:predicate", "one"))) {
            @Override
            public boolean canHandle(ContentSource source) {
                throw new IllegalStateException("predicate failed");
            }
        };
        ContentCreationException failure = assertThrows(ContentCreationException.class,
                () -> SourceRouter.open(ContentSource.of(TransferKind.TEXT, "x"),
                        List.of(rejecting)));
        assertTrue(failure.getMessage().contains("checking the source"));
        assertEquals("predicate failed", failure.getCause().getMessage());
    }

    @Test
    public void equalPriorityHandlersOrderByClassName() throws Exception {
        SourceHandler zeta = new ZetaHandler();
        SourceHandler alpha = new AlphaHandler();
        SourceRouter.ResolvedSource resolved = SourceRouter.open(
                ContentSource.of(TransferKind.TEXT, "x"), List.of(zeta, alpha)).orElseThrow();
        assertSame(alpha, resolved.handler());
    }

    private record Attachment(AtomicInteger closes, AtomicInteger disposes) {
    }

    private static Content content(String id, String key) {
        return content(id, key, new Attachment(new AtomicInteger(), new AtomicInteger()));
    }

    private static Content content(String id, String key, Attachment attachment) {
        return new Content() {
            @Override
            public ContentId id() {
                return ContentId.of(id);
            }

            @Override
            public String instanceKey() {
                return key;
            }

            @Override
            public ContentKind kind() {
                return ContentKind.VIEW;
            }

            @Override
            public String title() {
                return key;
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
                if (attachment != null) {
                    attachment.closes().incrementAndGet();
                }
            }

            @Override
            public ContentState saveState() {
                return ContentState.empty(id(), instanceKey());
            }

            @Override
            public void dispose() {
                if (attachment != null) {
                    attachment.disposes().incrementAndGet();
                }
            }
        };
    }

    private static final class AlphaHandler extends Handler {
        AlphaHandler() {
            super("alpha", 0, Set.of(TransferKind.TEXT),
                    source -> List.of(content("test:alpha", "one")));
        }
    }

    private static final class ZetaHandler extends Handler {
        ZetaHandler() {
            super("zeta", 0, Set.of(TransferKind.TEXT),
                    source -> List.of(content("test:zeta", "one")));
        }
    }

    private interface Opener {
        List<Content> open(ContentSource source) throws ContentCreationException;
    }

    private static class Handler implements SourceHandler {
        private final String id;
        private final int priority;
        private final Set<TransferKind> kinds;
        private final Opener opener;

        Handler(String id, int priority, Set<TransferKind> kinds, Opener opener) {
            this.id = id;
            this.priority = priority;
            this.kinds = kinds;
            this.opener = opener;
        }

        String id() {
            return id;
        }

        @Override
        public Set<TransferKind> sourceKinds() {
            return kinds;
        }

        @Override
        public int priority() {
            return priority;
        }

        @Override
        public List<Content> open(ContentSource source) throws ContentCreationException {
            return opener.open(source);
        }
    }
}
