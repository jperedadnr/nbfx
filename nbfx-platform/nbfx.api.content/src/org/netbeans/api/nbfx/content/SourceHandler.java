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
package org.netbeans.api.nbfx.content;

import java.util.List;
import java.util.Set;

/**
 * Opens content from a {@link ContentSource}. Handlers are registered as {@code Lookup} services;
 * a handler declares the source kinds it serves, may narrow by inspecting the source data and
 * creates one or more contents. Higher priority handlers are consulted first; a handler that
 * claims a source and then fails stops routing and reports the {@link ContentCreationException}.
 * Every handler method runs synchronously on the caller's thread (the JavaFX Application Thread in
 * a shell), so implementations must return promptly and leave long-running I/O to their own
 * background work; background loading and cancellation are not part of this contract yet.
 *
 * @since 1.7
 */
public interface SourceHandler {

    /**
     * The source kinds this handler accepts; empty means none and must not be {@code null}. A
     * {@code null} result is treated as a handler failure while routing.
     */
    Set<TransferKind> sourceKinds();

    /**
     * Higher-priority handlers are consulted first; ties are ordered by implementation class. A
     * runtime failure here is reported as a {@link ContentCreationException} with handler/source
     * context while routing.
     */
    default int priority() {
        return 0;
    }

    /**
     * Whether this handler accepts {@code source}. Called only after the source kind matched
     * {@link #sourceKinds()}; the default accepts every source of an accepted kind. A runtime
     * failure here stops routing and is reported as a {@link ContentCreationException}.
     */
    default boolean canHandle(ContentSource source) {
        return true;
    }

    /**
     * Creates the content(s) for {@code source}. Must return at least one non-null content with a
     * unique non-null id; a null/empty/duplicate result is treated as a handler failure. Runtime
     * failures are reported as a {@link ContentCreationException} with this handler as context.
     *
     * @param source the source to open
     * @return the created contents, never empty
     * @throws ContentCreationException when the source cannot be opened
     */
    List<Content> open(ContentSource source) throws ContentCreationException;
}
