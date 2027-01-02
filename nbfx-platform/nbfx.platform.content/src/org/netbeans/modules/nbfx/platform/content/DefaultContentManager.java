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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.value.ObservableValue;
import org.netbeans.api.nbfx.content.Content;
import org.netbeans.api.nbfx.content.ContentId;
import org.netbeans.api.nbfx.content.ContentCreationException;
import org.netbeans.api.nbfx.content.ContentManager;
import org.netbeans.api.nbfx.content.ContentSource;
import org.netbeans.api.nbfx.content.SourceHandler;
import org.openide.util.Lookup;

/**
 * The per-application content manager: keeps the open content by identity, owns close and dispose,
 * publishes the active content and routes {@link ContentSource} opens through registered
 * {@link SourceHandler}s. One manager belongs to one shell instance.
 * <p>
 * The mutation methods run on the JavaFX Application Thread in a shell; the class is synchronized so
 * a headless test may drive it from any thread. A second content with an identity that is already
 * open is ignored, so closing one instance never loses the other.
 *
 * @since 1.0
 */
public final class DefaultContentManager implements ContentManager {

    private static final Logger LOG = Logger.getLogger(DefaultContentManager.class.getName());
    private final Object lock = new Object();
    private final Map<ContentId, Content> open = new LinkedHashMap<>();
    private final ReadOnlyObjectWrapper<Content> active = new ReadOnlyObjectWrapper<>();
    private final Supplier<List<SourceHandler>> sourceHandlers;

    /** Creates a manager whose source routing uses the global lookup on each open. */
    public DefaultContentManager() {
        this(() -> List.copyOf(Lookup.getDefault().lookupAll(SourceHandler.class)));
    }

    DefaultContentManager(Supplier<List<SourceHandler>> sourceHandlers) {
        this.sourceHandlers = Objects.requireNonNull(sourceHandlers, "sourceHandlers");
    }

    @Override
    public void open(ContentSource source) throws ContentCreationException {
        Objects.requireNonNull(source, "source");
        SourceRouter.ResolvedSource resolved = SourceRouter.open(source, sourceHandlers.get())
                .orElseThrow(() -> new ContentCreationException(
                        "No source handler for " + source.kind().value()));
        List<Content> duplicates = new ArrayList<>();
        Content primary = null;
        synchronized (lock) {
            for (Content content : resolved.contents()) {
                Content existing = open.putIfAbsent(content.id(), content);
                if (existing != null) {
                    duplicates.add(content);
                } else {
                    existing = content;
                }
                if (primary == null) {
                    primary = existing;
                }
            }
        }
        if (primary != null && active.get() != primary) {
            active.set(primary);
        }
        for (Content duplicate : duplicates) {
            try {
                duplicate.dispose();
            } catch (RuntimeException ex) {
                LOG.log(Level.WARNING, "Cannot dispose duplicate content candidate "
                        + duplicate.id().value(), ex);
            }
        }
    }

    @Override
    public void open(Content content) {
        Objects.requireNonNull(content, "content");
        Content activate = null;
        synchronized (lock) {
            if (open.containsKey(content.id())) {
                return;
            }
            open.put(content.id(), content);
            if (active.get() == null) {
                activate = content;
            }
        }
        if (activate != null) {
            active.set(activate);
        }
    }

    @Override
    public void close(Content content) {
        if (content == null || !content.canClose()) {
            return;
        }
        Content nextActive = null;
        boolean removed;
        synchronized (lock) {
            removed = open.get(content.id()) == content;
            if (!removed) {
                return;
            }
            open.remove(content.id());
            if (active.get() == content) {
                nextActive = open.isEmpty() ? null : open.values().iterator().next();
            }
        }
        if (nextActive != null || active.get() == content) {
            active.set(nextActive);
        }
        try {
            content.close();
        } finally {
            content.dispose();
        }
    }

    @Override
    public void activate(ContentId id) {
        if (id == null) {
            if (active.get() != null) {
                active.set(null);
            }
            return;
        }
        Content selected;
        synchronized (lock) {
            selected = open.get(id);
            if (selected == null || selected == active.get()) {
                return;
            }
        }
        active.set(selected);
    }

    @Override
    public Optional<Content> find(ContentId id) {
        synchronized (lock) {
            return Optional.ofNullable(open.get(id));
        }
    }

    @Override
    public List<Content> openContent() {
        synchronized (lock) {
            return List.copyOf(open.values());
        }
    }

    @Override
    public ObservableValue<Content> activeContent() {
        return active.getReadOnlyProperty();
    }
}