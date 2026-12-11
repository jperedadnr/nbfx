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
package org.netbeans.api.nbfx.editor;

import java.util.List;
import java.util.Optional;
import javafx.beans.InvalidationListener;
import javafx.beans.Observable;

/**
 * The marks of a document: every {@link EditorMark} the editor knows of its text at once, for what
 * shows them all - a strip beside the text with a mark for each - or asks about a line, as the
 * gutter does. A document gives its own with {@link EditorDocument#getMarks()}; the views of the
 * same file share them.
 * <p>
 * It is an {@link Observable}: it is invalidated whenever the marks become others - after an
 * analysis of the text, a search, a move of the caret. It is not when an edit only moves them:
 * the marks follow the text by themselves, and who places them by line listens to the text too
 * ({@link EditorDocument#textVersionProperty()}).
 * <p>
 * To be used on the JavaFX Application Thread, where the listeners are told.
 *
 * @since 1.10
 */
public interface EditorMarks extends Observable {

    /**
     * Every mark of the document, in the order of the text; of those that start at the same place,
     * the more severe first.
     *
     * @return the marks as they are now, not to be modified; empty when there are none
     */
    List<EditorMark> all();

    /**
     * The marks that are on a line, wholly or in part, in the order of {@link #all()}.
     *
     * @param line the 0-based index of the paragraph
     * @return the marks of the line, not to be modified; empty when it has none
     */
    List<EditorMark> ofLine(int line);

    /**
     * The most severe kind there is a mark of: what the document as a whole is to be shown as.
     *
     * @return the greatest kind among the marks; empty when there are none
     */
    Optional<EditorMark.Kind> mostSevere();

    /**
     * The marks of a document that has none, and never will.
     *
     * @return marks that are always empty and never invalidated
     */
    static EditorMarks none() {
        return NoMarks.INSTANCE;
    }
}

/** The marks of a document without them. */
final class NoMarks implements EditorMarks {

    static final NoMarks INSTANCE = new NoMarks();

    private NoMarks() {
    }

    @Override
    public List<EditorMark> all() {
        return List.of();
    }

    @Override
    public List<EditorMark> ofLine(int line) {
        return List.of();
    }

    @Override
    public Optional<EditorMark.Kind> mostSevere() {
        return Optional.empty();
    }

    @Override
    public void addListener(InvalidationListener listener) {
    }

    @Override
    public void removeListener(InvalidationListener listener) {
    }
}
