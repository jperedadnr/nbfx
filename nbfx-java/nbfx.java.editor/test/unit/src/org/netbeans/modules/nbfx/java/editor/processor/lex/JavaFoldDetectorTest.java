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

import java.util.List;
import org.junit.Test;
import org.netbeans.api.java.lexer.JavaTokenId;
import org.netbeans.api.nbfx.editor.FoldRegion;
import org.netbeans.api.nbfx.editor.FoldRegion.FoldType;
import org.netbeans.api.nbfx.editor.SourceContext;

import static org.junit.Assert.assertEquals;

/** Verifies the fold regions the Java lexer walk finds: imports, blocks and comments of several lines. */
public class JavaFoldDetectorTest {

    @Test
    public void importsBlocksAndCommentsOfSeveralLinesAreRegions() {
        List<FoldRegion> regions = detect("""
                /*
                 * licence
                 */
                package p;

                import a.A;
                import b.B;

                /**
                 * A type.
                 */
                class C {
                    int[] one = {1, 2};
                    void m() {
                        run(() -> {
                            go();
                        });
                    }
                }
                """);
        assertEquals(List.of(
                new FoldRegion(FoldType.COMMENT, 0, 2),
                new FoldRegion(FoldType.IMPORTS, 5, 6),
                new FoldRegion(FoldType.JAVADOC, 8, 10),
                new FoldRegion(FoldType.BLOCK, 11, 18),
                new FoldRegion(FoldType.BLOCK, 13, 17),
                new FoldRegion(FoldType.BLOCK, 14, 16)), regions);
    }

    @Test
    public void bracesInStringsAndCommentsDoNotCountAndUnmatchedOnesGiveNoRegion() {
        List<FoldRegion> regions = detect("""
                class C {
                    String s = "{";
                    // }
                    void m() {
                        go();
                    }
                """);
        // The class is not closed: only the method is a region.
        assertEquals(List.of(new FoldRegion(FoldType.BLOCK, 3, 5)), regions);
    }

    @Test
    public void aSingleImportOrAnEmptySourceHasNoRegion() {
        assertEquals(List.of(), detect("import a.A;\nclass C { }\n"));
        assertEquals(List.of(), detect(""));
    }

    private static List<FoldRegion> detect(String source) {
        SourceContext context = new SourceContext(null, JavaTokenId.language());
        context.setSource(source);
        return FoldRegion.normalize(JavaFoldDetector.detect(context));
    }
}
