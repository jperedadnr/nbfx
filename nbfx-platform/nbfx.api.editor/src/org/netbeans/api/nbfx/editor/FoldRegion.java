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

import java.util.Comparator;
import java.util.List;

/**
 * A foldable region of a source, in 0-based paragraph (line) indices: from {@code startLine}, the
 * header that stays visible when the region is collapsed, to {@code endLine} inclusive, the line
 * its closing delimiter is on. Only regions of more than one line are foldable.
 *
 * @param type      the kind of region
 * @param startLine the line of the header
 * @param endLine   the last line of the region, greater than {@code startLine}
 */
public record FoldRegion(FoldType type, int startLine, int endLine) {

    /** The kind of a foldable region. */
    public enum FoldType {
        /** The import statements. */
        IMPORTS,
        /** A block in braces (the body of a class, method, lambda, CSS rule...). */
        BLOCK,
        /** An XML element whose open and close tags are on different lines. */
        TAG,
        /** A block comment of several lines. */
        COMMENT,
        /** A javadoc comment of several lines. */
        JAVADOC;

        /**
         * Whether the last line of a region of this kind is its closing delimiter, which may be
         * followed by more code (<code>} else {</code>, <code>});</code>, a close tag): a view that
         * folds whole lines keeps that line shown.
         */
        public boolean closesOnLastLine() {
            return this == BLOCK || this == TAG;
        }
    }

    public FoldRegion {
        if (startLine < 0) {
            throw new IllegalArgumentException("startLine must be >= 0, got " + startLine);
        }
        if (endLine <= startLine) {
            throw new IllegalArgumentException("endLine must be > startLine, got [" + startLine + ", " + endLine + "]");
        }
    }

    /** Whether {@code line} is in this region, header included. */
    public boolean contains(int line) {
        return line >= startLine && line <= endLine;
    }

    /**
     * The regions without duplicates, by start line, the outermost first among those that start on
     * the same line.
     */
    public static List<FoldRegion> normalize(List<FoldRegion> regions) {
        return regions.stream()
                .distinct()
                .sorted(Comparator.comparingInt(FoldRegion::startLine)
                        .thenComparing(Comparator.comparingInt(FoldRegion::endLine).reversed())
                        .thenComparing(FoldRegion::type))
                .toList();
    }
}
