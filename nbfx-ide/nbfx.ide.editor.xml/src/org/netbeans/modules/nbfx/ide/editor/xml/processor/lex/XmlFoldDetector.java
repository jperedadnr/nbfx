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
package org.netbeans.modules.nbfx.ide.editor.xml.processor.lex;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import org.netbeans.api.lexer.Token;
import org.netbeans.api.lexer.TokenSequence;
import org.netbeans.api.nbfx.editor.FoldRegion;
import org.netbeans.api.nbfx.editor.FoldRegion.FoldType;
import org.netbeans.api.nbfx.editor.SourceContext;
import org.netbeans.api.nbfx.editor.SourceUtils;
import org.netbeans.api.xml.lexer.XMLTokenId;

/**
 * Detects the {@link FoldRegion}s of an XML or FXML source in one walk of its lexer tokens:
 * <ul>
 * <li>{@code TAG}: every element whose open and close tags are on different lines;</li>
 * <li>{@code COMMENT}: comments of more than one line.</li>
 * </ul>
 * A close tag without its open tag is skipped and an unclosed open tag gives no region, while the
 * matched elements inside it are still found.
 */
final class XmlFoldDetector {

    /** An open tag and the line its {@code <} is on. */
    private record OpenTag(String name, int line) {
    }

    private XmlFoldDetector() {
    }

    static List<FoldRegion> detect(SourceContext context) {
        String source = context.source();
        if (source == null || source.isEmpty()) {
            return List.of();
        }
        int[] lineStarts = context.lineStarts();
        TokenSequence<XMLTokenId> ts = context.hierarchy().tokenSequence(XMLTokenId.language());
        if (ts == null) {
            return List.of();
        }
        List<FoldRegion> regions = new ArrayList<>();
        Deque<OpenTag> openTags = new ArrayDeque<>();
        // the open tag whose "<name" was seen but not yet its ">" or "/>"
        OpenTag pendingOpen = null;

        ts.moveStart();
        while (ts.moveNext()) {
            Token<XMLTokenId> token = ts.token();
            int offset = ts.offset();
            switch (token.id()) {
                case TAG -> {
                    String text = token.text().toString();
                    if (text.startsWith("</")) {
                        String name = text.endsWith(">") ? text.substring(2, text.length() - 1) : text.substring(2);
                        closeTag(name, SourceUtils.findLine(offset, lineStarts), openTags, regions);
                        pendingOpen = null;
                    } else if (text.startsWith("<")) {
                        pendingOpen = new OpenTag(text.substring(1), SourceUtils.findLine(offset, lineStarts));
                    } else {
                        // the end of the open tag: ">" opens the element, "/>" closes it at once
                        if (pendingOpen != null && ">".equals(text)) {
                            openTags.push(pendingOpen);
                        }
                        pendingOpen = null;
                    }
                }
                case BLOCK_COMMENT -> {
                    int start = SourceUtils.findLine(offset, lineStarts);
                    int end = SourceUtils.findLine(offset + token.length() - 1, lineStarts);
                    if (end > start) {
                        regions.add(new FoldRegion(FoldType.COMMENT, start, end));
                    }
                }
                default -> { }
            }
        }
        return regions;
    }

    /** Pops down to the open tag of {@code name}, dropping the unclosed ones above it. */
    private static void closeTag(String name, int closeLine, Deque<OpenTag> openTags, List<FoldRegion> regions) {
        if (openTags.stream().noneMatch(t -> t.name().equals(name))) {
            return;
        }
        OpenTag open;
        do {
            open = openTags.pop();
        } while (!open.name().equals(name));
        if (closeLine > open.line()) {
            regions.add(new FoldRegion(FoldType.TAG, open.line(), closeLine));
        }
    }
}
