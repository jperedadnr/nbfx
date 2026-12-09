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

import java.util.List;
import org.junit.Test;
import org.netbeans.api.nbfx.editor.FoldRegion;
import org.netbeans.api.nbfx.editor.FoldRegion.FoldType;
import org.netbeans.api.nbfx.editor.SourceContext;

import static org.junit.Assert.assertEquals;

/** Verifies the fold regions the CSS scan finds: rule bodies and comments of several lines. */
public class CssFoldDetectorTest {

    @Test
    public void rulesAndCommentsOfSeveralLinesAreRegions() {
        List<FoldRegion> regions = detect("""
                /* a
                   comment */
                .one { -fx-padding: 0; }
                @media screen {
                    .two {
                        -fx-shape: "M 0 0 { }";
                    }
                }
                """);
        assertEquals(List.of(
                new FoldRegion(FoldType.COMMENT, 0, 1),
                new FoldRegion(FoldType.BLOCK, 3, 7),
                new FoldRegion(FoldType.BLOCK, 4, 6)), regions);
    }

    @Test
    public void anUnclosedRuleGivesNoRegion() {
        assertEquals(List.of(), detect(".one {\n    -fx-padding: 0;\n"));
        assertEquals(List.of(), detect(""));
    }

    private static List<FoldRegion> detect(String source) {
        SourceContext context = new SourceContext(null, null);
        context.setSource(source);
        return FoldRegion.normalize(CssFoldDetector.detect(context));
    }
}
