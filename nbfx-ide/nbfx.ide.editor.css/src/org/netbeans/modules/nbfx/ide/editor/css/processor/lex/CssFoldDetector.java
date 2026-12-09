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
package org.netbeans.modules.nbfx.ide.editor.css.processor.lex;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import org.netbeans.api.nbfx.editor.FoldRegion;
import org.netbeans.api.nbfx.editor.FoldRegion.FoldType;
import org.netbeans.api.nbfx.editor.SourceContext;
import org.netbeans.api.nbfx.editor.SourceUtils;

/**
 * Detects the {@link FoldRegion}s of a CSS source in one scan of its characters:
 * <ul>
 * <li>{@code BLOCK}: every matched pair of braces (rule bodies, {@code @media} queries...);</li>
 * <li>{@code COMMENT}: comments.</li>
 * </ul>
 * Each only when it spans more than one line. Braces and comment marks inside strings or comments
 * do not count; unmatched braces give no region.
 */
final class CssFoldDetector {

    private CssFoldDetector() {
    }

    static List<FoldRegion> detect(SourceContext context) {
        String source = context.source();
        if (source == null || source.isEmpty()) {
            return List.of();
        }
        int[] lineStarts = context.lineStarts();
        List<FoldRegion> regions = new ArrayList<>();
        Deque<Integer> openBraceLines = new ArrayDeque<>();
        int i = 0;
        int length = source.length();
        while (i < length) {
            char c = source.charAt(i);
            if (c == '/' && i + 1 < length && source.charAt(i + 1) == '*') {
                int end = source.indexOf("*/", i + 2);
                int commentEnd = end < 0 ? length - 1 : end + 1;
                int startLine = SourceUtils.findLine(i, lineStarts);
                int endLine = SourceUtils.findLine(commentEnd, lineStarts);
                if (endLine > startLine) {
                    regions.add(new FoldRegion(FoldType.COMMENT, startLine, endLine));
                }
                i = commentEnd + 1;
            } else if (c == '"' || c == '\'') {
                i = Math.max(i + 1, SourceUtils.skipString(source, i));
            } else if (c == '{') {
                openBraceLines.push(SourceUtils.findLine(i, lineStarts));
                i++;
            } else if (c == '}') {
                if (!openBraceLines.isEmpty()) {
                    int start = openBraceLines.pop();
                    int closeLine = SourceUtils.findLine(i, lineStarts);
                    if (closeLine > start) {
                        regions.add(new FoldRegion(FoldType.BLOCK, start, closeLine));
                    }
                }
                i++;
            } else {
                i++;
            }
        }
        return regions;
    }
}
