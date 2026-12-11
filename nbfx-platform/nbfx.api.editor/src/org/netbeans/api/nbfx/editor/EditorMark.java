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

import java.util.Objects;
import jfx.incubator.scene.control.richtext.Marker;

/**
 * A mark of a document: a place in its text worth showing apart from the text itself - an error,
 * a warning, a match of the search, an occurrence of the identifier at the caret. The marks of a
 * document are its {@link EditorMarks}.
 * <p>
 * The range of a mark is kept on {@link Marker}s, so that it follows the edits of the text: its
 * lines are those of the text as it is when they are asked for.
 *
 * @param start where the mark starts
 * @param end where the mark ends, exclusive
 * @param kind what the mark is of
 * @param message what the mark tells, as the message of an error; {@code null} when it tells nothing
 * @since 1.10
 */
public record EditorMark(Marker start, Marker end, Kind kind, String message) {

    /**
     * What a mark is of, from the least severe to the most: a kind compares greater than those it
     * matters more than. Kinds may be added, also between these: compare them, and do not rely on
     * their ordinals or on having met them all.
     */
    public enum Kind {
        /** An occurrence of the identifier at the caret. */
        OCCURRENCE,
        /** A match of the search of the editor. */
        SEARCH_MATCH,
        /** A warning of the analysis of the text. */
        WARNING,
        /** An error of the analysis of the text. */
        ERROR;

        /**
         * Whether marks of this kind are findings of the analysis of the text - errors and
         * warnings - and not places the user asked for.
         *
         * @return {@code true} for a diagnostic
         */
        public boolean isDiagnostic() {
            return this == WARNING || this == ERROR;
        }
    }

    public EditorMark {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        Objects.requireNonNull(kind, "kind");
    }

    /**
     * The line the mark starts on, as the text is now.
     *
     * @return the 0-based index of the paragraph
     */
    public int startLine() {
        return start.getIndex();
    }

    /**
     * The line the mark ends on, as the text is now.
     *
     * @return the 0-based index of the paragraph
     */
    public int endLine() {
        return end.getIndex();
    }

    /**
     * Whether any of the mark is on a line.
     *
     * @param line the 0-based index of the paragraph
     * @return {@code true} if the mark starts on, ends on or goes through the line
     */
    public boolean touchesLine(int line) {
        return startLine() <= line && endLine() >= line;
    }

    /**
     * Whether the mark is over a character of a line.
     *
     * @param line the 0-based index of the paragraph
     * @param column the offset of the character in the paragraph
     * @return {@code true} if the character is within the range of the mark
     */
    public boolean covers(int line, int column) {
        if (!touchesLine(line)) {
            return false;
        }
        int from = startLine() == line ? start.getOffset() : 0;
        int to = endLine() == line ? end.getOffset() : Integer.MAX_VALUE;
        return column >= from && column < to;
    }
}
