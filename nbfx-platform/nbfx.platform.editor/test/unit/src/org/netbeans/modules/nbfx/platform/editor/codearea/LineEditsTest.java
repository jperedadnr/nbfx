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
package org.netbeans.modules.nbfx.platform.editor.codearea;

import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** Verifies what the tool bar of an editor makes of whole lines: shifted, commented, uncommented. */
public class LineEditsTest {

    @Test
    public void linesAreShiftedAStepAndBlankOnesLeftAlone() {
        assertEquals(List.of("    a", "", "        b", "  "), LineEdits.shiftRight(List.of("a", "", "    b", "  ")));
        // Up to a step of spaces, or one tab; what has none stays.
        assertEquals(List.of("a", "  b", "c", "\td", "", "e"),
                LineEdits.shiftLeft(List.of("    a", "      b", "  c", "\t\td", "", "e")));
    }

    @Test
    public void linesAreCommentedAtTheirStartAndUncommentedAfterTheirIndentation() {
        assertEquals(List.of("//int a;", "//    int b;", "//"), LineEdits.comment(List.of("int a;", "    int b;", ""), "//", ""));
        assertEquals(List.of("int a;", "    int b;", "    int c;", "plain", ""),
                LineEdits.uncomment(List.of("//int a;", "//    int b;", "    //int c;", "plain", "//"), "//", ""));
    }

    @Test
    public void aCommentThatIsClosedIsPutAroundTheLineAndTakenOffWhole() {
        assertEquals(List.of("<!--<a/>-->", "<!--  <b/>-->"), LineEdits.comment(List.of("<a/>", "  <b/>"), "<!--", "-->"));
        assertEquals(List.of("<a/>", "  <b/>", "<!-- open", "<c/>"),
                LineEdits.uncomment(List.of("<!--<a/>-->", "  <!--<b/>-->  ", "<!-- open", "<c/>"), "<!--", "-->"));
        assertEquals(List.of("a { }"), LineEdits.uncomment(LineEdits.comment(List.of("a { }"), "/*", "*/"), "/*", "*/"));
    }
}
