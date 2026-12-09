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
package org.netbeans.modules.nbfx.java.editor.processor.lex;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import org.netbeans.api.java.lexer.JavaTokenId;
import org.netbeans.api.lexer.Token;
import org.netbeans.api.lexer.TokenSequence;
import org.netbeans.api.nbfx.editor.FoldRegion;
import org.netbeans.api.nbfx.editor.FoldRegion.FoldType;
import org.netbeans.api.nbfx.editor.SourceContext;
import org.netbeans.api.nbfx.editor.SourceUtils;

/**
 * Detects the {@link FoldRegion}s of a Java source in one walk of its lexer tokens, so it is
 * immediate and works on code that does not parse:
 * <ul>
 * <li>{@code IMPORTS}: from the first {@code import} to the semicolon of the last one;</li>
 * <li>{@code BLOCK}: every matched pair of braces;</li>
 * <li>{@code COMMENT} / {@code JAVADOC}: block and javadoc comments.</li>
 * </ul>
 * Each only when it spans more than one line. A stray closing brace is skipped and an unclosed
 * opening one gives no region, while the matched blocks inside it are still found.
 */
final class JavaFoldDetector {

    private JavaFoldDetector() {
    }

    static List<FoldRegion> detect(SourceContext context) {
        String source = context.source();
        if (source == null || source.isEmpty()) {
            return List.of();
        }
        int[] lineStarts = context.lineStarts();
        TokenSequence<JavaTokenId> ts = context.hierarchy().tokenSequence(JavaTokenId.language());
        if (ts == null) {
            return List.of();
        }
        List<FoldRegion> regions = new ArrayList<>();
        Deque<Integer> openBraceLines = new ArrayDeque<>();
        int firstImportLine = -1;
        int lastImportEndLine = -1;
        boolean inImport = false;

        ts.moveStart();
        while (ts.moveNext()) {
            Token<JavaTokenId> token = ts.token();
            int offset = ts.offset();
            switch (token.id()) {
                case LBRACE -> openBraceLines.push(SourceUtils.findLine(offset, lineStarts));
                case RBRACE -> {
                    if (!openBraceLines.isEmpty()) {
                        int start = openBraceLines.pop();
                        int closeLine = SourceUtils.findLine(offset, lineStarts);
                        if (closeLine > start) {
                            regions.add(new FoldRegion(FoldType.BLOCK, start, closeLine));
                        }
                    }
                }
                case BLOCK_COMMENT, JAVADOC_COMMENT -> {
                    int start = SourceUtils.findLine(offset, lineStarts);
                    int end = SourceUtils.findLine(offset + token.length() - 1, lineStarts);
                    if (end > start) {
                        regions.add(new FoldRegion(token.id() == JavaTokenId.JAVADOC_COMMENT
                                ? FoldType.JAVADOC : FoldType.COMMENT, start, end));
                    }
                }
                case IMPORT -> {
                    inImport = true;
                    if (firstImportLine < 0) {
                        firstImportLine = SourceUtils.findLine(offset, lineStarts);
                    }
                }
                case SEMICOLON -> {
                    if (inImport) {
                        lastImportEndLine = SourceUtils.findLine(offset, lineStarts);
                        inImport = false;
                    }
                }
                default -> { }
            }
        }
        if (firstImportLine >= 0 && lastImportEndLine > firstImportLine) {
            regions.add(new FoldRegion(FoldType.IMPORTS, firstImportLine, lastImportEndLine));
        }
        return regions;
    }
}
