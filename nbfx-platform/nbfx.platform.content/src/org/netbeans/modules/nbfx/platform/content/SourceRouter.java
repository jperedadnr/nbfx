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

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.netbeans.api.nbfx.content.Content;
import org.netbeans.api.nbfx.content.ContentCreationException;
import org.netbeans.api.nbfx.content.ContentId;
import org.netbeans.api.nbfx.content.ContentSource;
import org.netbeans.api.nbfx.content.SourceHandler;
import org.netbeans.api.nbfx.content.TransferKind;
import org.openide.util.Lookup;

/**
 * Routes a {@link ContentSource} to the first matching {@link SourceHandler}. Handlers are
 * discovered from the global lookup (or passed explicitly by tests/embeddable managers), ordered
 * by priority then implementation class, filtered by source kind and {@code canHandle}, and must
 * return at least one non-null content with a unique id. Runtime failures from a handler are
 * wrapped in a {@link ContentCreationException} naming the handler and source kind.
 */
public final class SourceRouter {

    private SourceRouter() {
    }

    /** A handler, the source it accepted and the contents it created. */
    public record ResolvedSource(SourceHandler handler, List<Content> contents) {

        /** Creates a resolved source. */
        public ResolvedSource {
            Objects.requireNonNull(handler, "handler");
            Objects.requireNonNull(contents, "contents");
            List<Content> copy = new ArrayList<>(contents.size());
            for (Content content : contents) {
                if (content == null) {
                    throw new IllegalArgumentException("resolved source contains a null content");
                }
                copy.add(content);
            }
            if (copy.isEmpty()) {
                throw new IllegalArgumentException("resolved source needs at least one content");
            }
            contents = List.copyOf(copy);
        }
    }

    /** Discovers source handlers from the global lookup in deterministic priority order. */
    public static List<SourceHandler> discover() {
        return sort(Lookup.getDefault().lookupAll(SourceHandler.class));
    }

    /** Opens {@code source} through the discovered handlers. */
    public static Optional<ResolvedSource> open(ContentSource source)
            throws ContentCreationException {
        return open(source, Lookup.getDefault().lookupAll(SourceHandler.class));
    }

    /**
     * Opens {@code source} through {@code handlers}. The first handler whose source kinds include
     * the source kind and whose {@code canHandle} accepts it owns the source; a null/empty result
     * or thrown {@link ContentCreationException} stops routing and is reported to the caller.
     */
    public static Optional<ResolvedSource> open(ContentSource source,
            Collection<? extends SourceHandler> handlers) throws ContentCreationException {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(handlers, "handlers");
        for (SourceHandler handler : sortForSource(handlers, source)) {
            Set<TransferKind> kinds;
            try {
                kinds = handler.sourceKinds();
            } catch (RuntimeException ex) {
                throw failure(handler, source, "declaring source kinds", ex);
            }
            if (kinds == null) {
                throw failure(handler, source, "declaring source kinds",
                        new NullPointerException("sourceKinds() returned null"));
            }
            if (!kinds.contains(source.kind())) {
                continue;
            }
            boolean accepted;
            try {
                accepted = handler.canHandle(source);
            } catch (RuntimeException ex) {
                throw failure(handler, source, "checking the source", ex);
            }
            if (!accepted) {
                continue;
            }
            List<Content> contents;
            try {
                contents = handler.open(source);
            } catch (ContentCreationException ex) {
                throw ex;
            } catch (RuntimeException ex) {
                throw failure(handler, source, "opening the source", ex);
            }
            if (contents == null || contents.isEmpty()) {
                throw noContent(handler, source, "no content");
            }
            Set<ContentId> ids = new HashSet<>();
            List<Content> validated = new ArrayList<>(contents.size());
            for (Content content : contents) {
                if (content == null) {
                    throw noContent(handler, source, "a null content");
                }
                ContentId id;
                try {
                    id = content.id();
                } catch (RuntimeException ex) {
                    throw failure(handler, source, "returning a content", ex);
                }
                if (id == null) {
                    throw noContent(handler, source, "a content without an id");
                }
                if (!ids.add(id)) {
                    throw noContent(handler, source, "duplicate content id " + id.value());
                }
                validated.add(content);
            }
            return Optional.of(new ResolvedSource(handler, validated));
        }
        return Optional.empty();
    }

    private static ContentCreationException noContent(SourceHandler handler,
            ContentSource source, String problem) {
        return new ContentCreationException("Source handler "
                + handler.getClass().getName() + " returned " + problem + " for "
                + source.kind().value());
    }

    private static ContentCreationException failure(SourceHandler handler,
            ContentSource source, String action, RuntimeException cause) {
        String detail = detail(cause);
        return new ContentCreationException("Source handler "
                + handler.getClass().getName() + " failed while " + action + " for "
                + source.kind().value() + ": " + detail, cause);
    }

    @FunctionalInterface
    private interface PriorityFailure {
        RuntimeException report(SourceHandler handler, RuntimeException failure)
                throws ContentCreationException;
    }

    /** Deterministic handler ordering with priority failures reported against the source. */
    private static List<SourceHandler> sortForSource(
            Collection<? extends SourceHandler> handlers, ContentSource source)
            throws ContentCreationException {
        return sorted(handlers, (handler, failure) -> {
            throw failure(handler, source, "declaring priority", failure);
        });
    }

    /** Package-visible deterministic ordering used by discovery and explicit routing. */
    static List<SourceHandler> sort(Collection<? extends SourceHandler> handlers) {
        try {
            return sorted(handlers, (handler, failure) -> new IllegalStateException(
                    "Source handler " + handler.getClass().getName()
                    + " failed while declaring priority: " + detail(failure), failure));
        } catch (ContentCreationException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static List<SourceHandler> sorted(Collection<? extends SourceHandler> handlers,
            PriorityFailure report) throws ContentCreationException {
        List<SourceHandler> unique = distinct(handlers);
        Map<SourceHandler, Integer> priorities = new IdentityHashMap<>();
        for (SourceHandler handler : unique) {
            try {
                priorities.put(handler, handler.priority());
            } catch (RuntimeException ex) {
                throw report.report(handler, ex);
            }
        }
        unique.sort(Comparator
                .comparingInt((SourceHandler handler) -> priorities.get(handler)).reversed()
                .thenComparing(handler -> handler.getClass().getName()));
        return List.copyOf(unique);
    }

    private static String detail(RuntimeException failure) {
        return failure.getMessage() == null ? failure.toString() : failure.getMessage();
    }

    private static List<SourceHandler> distinct(Collection<? extends SourceHandler> handlers) {
        List<SourceHandler> unique = new ArrayList<>();
        Set<SourceHandler> seen = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        for (SourceHandler handler : handlers) {
            if (handler != null && seen.add(handler)) {
                unique.add(handler);
            }
        }
        return unique;
    }
}
