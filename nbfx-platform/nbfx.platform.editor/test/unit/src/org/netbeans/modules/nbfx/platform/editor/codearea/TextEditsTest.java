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

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.netbeans.api.nbfx.editor.TextEdit;
import org.netbeans.modules.nbfx.platform.editor.codearea.TextEdits.Change;
import org.netbeans.modules.nbfx.platform.editor.codearea.TextEdits.Pos;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * What each edit of the text makes of it, on the lines alone: the text afterwards, and the
 * selection, written with {@code [} and {@code ]} around it, or {@code |} for a caret alone.
 */
public class TextEditsTest {

    /** The text with its selection marked, after {@code edit}; {@code null} when it did nothing. */
    private static String after(TextEdit edit, String marked) {
        int open = marked.indexOf('[');
        int close = marked.indexOf(']');
        int bar = marked.indexOf('|');
        String text = marked.replace("[", "").replace("]", "").replace("|", "");
        int from = bar >= 0 ? bar : open;
        int to = bar >= 0 ? bar : close - 1;
        List<String> lines = new ArrayList<>(List.of(text.split("\n", -1)));
        Change change = TextEdits.of(edit, lines, pos(text, from), pos(text, to));
        if (change == null) {
            return null;
        }
        String edited = text.substring(0, offset(lines, change.from())) + change.text()
                + text.substring(offset(lines, change.to()));
        List<String> now = List.of(edited.split("\n", -1));
        int anchor = offset(now, change.anchor());
        int caret = offset(now, change.caret());
        return anchor == caret ? edited.substring(0, caret) + "|" + edited.substring(caret)
                : edited.substring(0, anchor) + "[" + edited.substring(anchor, caret) + "]" + edited.substring(caret);
    }

    private static Pos pos(String text, int offset) {
        int line = 0;
        int start = 0;
        for (int i = 0; i < offset; i++) {
            if (text.charAt(i) == '\n') {
                line++;
                start = i + 1;
            }
        }
        return new Pos(line, offset - start);
    }

    private static int offset(List<String> lines, Pos pos) {
        int offset = pos.column();
        for (int i = 0; i < pos.line(); i++) {
            offset += lines.get(i).length() + 1;
        }
        return offset;
    }

    @Test
    public void aLineIsDeletedWithItsBreak() {
        assertEquals("a\n|c", after(TextEdit.DELETE_LINE, "a\nb|b\nc"));
        // Those the selection reaches into; down to the start of a line is not that line.
        assertEquals("|c", after(TextEdit.DELETE_LINE, "a[a\nb]b\nc"));
        assertEquals("|b\nc", after(TextEdit.DELETE_LINE, "[a\n]b\nc"));
        // The last one goes with the break before it.
        assertEquals("a\n|b", after(TextEdit.DELETE_LINE, "a\nb\nc|"));
        assertEquals("|", after(TextEdit.DELETE_LINE, "on|ly"));
        assertNull(after(TextEdit.DELETE_LINE, "|"));
    }

    @Test
    public void linesAreMovedWithTheirSelection() {
        assertEquals("b|b\na\nc", after(TextEdit.MOVE_LINES_UP, "a\nb|b\nc"));
        assertEquals("a\nc\nb|b", after(TextEdit.MOVE_LINES_DOWN, "a\nb|b\nc"));
        assertEquals("b[b\nc]c\na\nd", after(TextEdit.MOVE_LINES_UP, "a\nb[b\nc]c\nd"));
        assertEquals("a\nd\nb[b\nc]c", after(TextEdit.MOVE_LINES_DOWN, "a\nb[b\nc]c\nd"));
        // No further than the text goes.
        assertNull(after(TextEdit.MOVE_LINES_UP, "a|\nb"));
        assertNull(after(TextEdit.MOVE_LINES_DOWN, "a\nb|"));
    }

    @Test
    public void linesAreCopiedAboveOrBelow() {
        // Up: the caret stays in the upper one. Down: it goes to the lower one.
        assertEquals("a\nb|b\nbb\nc", after(TextEdit.COPY_LINES_UP, "a\nb|b\nc"));
        assertEquals("a\nbb\nb|b\nc", after(TextEdit.COPY_LINES_DOWN, "a\nb|b\nc"));
        assertEquals("a[a\nb]b\naa\nbb", after(TextEdit.COPY_LINES_UP, "a[a\nb]b"));
        assertEquals("aa\nbb\na[a\nb]b", after(TextEdit.COPY_LINES_DOWN, "a[a\nb]b"));
    }

    @Test
    public void aLineIsStartedAndALineIsSplit() {
        // Wherever the caret is in its line, indented as that line.
        assertEquals("    if (a) {\n    |\n}", after(TextEdit.START_NEW_LINE, "    if| (a) {\n}"));
        // The caret stays before the break, and what follows is indented as the line.
        assertEquals("  a =|\n   b;", after(TextEdit.SPLIT_LINE, "  a =| b;"));
        assertEquals("|\nab", after(TextEdit.SPLIT_LINE, "|ab"));
    }

    @Test
    public void twoLettersAreSwapped() {
        // The one after the caret with the one after it, and the caret between them.
        assertEquals("th|e cat", after(TextEdit.TRANSPOSE_LETTERS, "t|eh cat"));
        assertNull(after(TextEdit.TRANSPOSE_LETTERS, "teh|"));
        // Not the last letter of a line with the break, and not with a selection.
        assertNull(after(TextEdit.TRANSPOSE_LETTERS, "ab|c"));
        assertNull(after(TextEdit.TRANSPOSE_LETTERS, "a[b]c"));
    }

    @Test
    public void theCaseOfTheSelectionOrOfTheNextCharacter() {
        assertEquals("a [BC\nD]e", after(TextEdit.TO_UPPER_CASE, "a [bc\nd]e"));
        assertEquals("A [bc]", after(TextEdit.TO_LOWER_CASE, "A [BC]"));
        assertEquals("[mIXED 1]", after(TextEdit.SWITCH_CASE, "[Mixed 1]"));
        // No selection: the character after the caret, and the caret goes on.
        assertEquals("A|bc", after(TextEdit.TO_UPPER_CASE, "|abc"));
        assertNull(after(TextEdit.TO_UPPER_CASE, "abc|"));
        // Nothing to change: no edit to undo.
        assertNull(after(TextEdit.TO_UPPER_CASE, "[ABC]"));
        Change none = TextEdits.of(TextEdit.TO_UPPER_CASE, List.of("Abc"), new Pos(0, 0), new Pos(0, 0));
        assertEquals("the caret goes on all the same", new Pos(0, 1), none.caret());
        assertEquals("and nothing is replaced", none.from(), none.to());
        assertEquals("", none.text());
    }
}
