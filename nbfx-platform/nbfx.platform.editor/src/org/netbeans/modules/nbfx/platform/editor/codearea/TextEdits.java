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
import org.netbeans.api.nbfx.editor.TextEdit;

/**
 * What a {@link TextEdit} makes of a text: the range it replaces, with what, and where the
 * selection is afterwards. Worked out on the lines alone, with no control, and done by the
 * editor as one replacement, and so one edit to undo.
 */
final class TextEdits {

    /** A place in the text: a line and a column in it. */
    record Pos(int line, int column) {
    }

    /**
     * A replacement and the selection after it.
     *
     * @param from where the text replaced starts
     * @param to where it ends; {@code from} when text is only put in
     * @param text what is put there
     * @param anchor where the selection starts afterwards
     * @param caret where it ends: {@code anchor} for a caret alone
     */
    record Change(Pos from, Pos to, String text, Pos anchor, Pos caret) {
    }

    private TextEdits() {
    }

    /**
     * What {@code edit} does to {@code lines} with the selection from {@code min} to
     * {@code max} - the same for a caret alone - or {@code null} when it does nothing there.
     */
    static Change of(TextEdit edit, List<String> lines, Pos min, Pos max) {
        if (lines.isEmpty()) {
            return null;
        }
        boolean collapsed = min.equals(max);
        int first = min.line();
        int last = max.line();
        if (!collapsed && last > first && max.column() == 0) {
            // Down to the start of a line: that line is not one of those selected.
            last--;
        }
        int count = last - first + 1;
        return switch (edit) {
            case DELETE_LINE -> deleted(lines, first, last);
            case MOVE_LINES_UP -> first == 0 ? null
                    : new Change(new Pos(first - 1, 0), endOf(lines, last),
                            block(lines, first, last) + "\n" + lines.get(first - 1),
                            moved(min, -1), moved(max, -1));
            case MOVE_LINES_DOWN -> last >= lines.size() - 1 ? null
                    : new Change(new Pos(first, 0), endOf(lines, last + 1),
                            lines.get(last + 1) + "\n" + block(lines, first, last),
                            moved(min, 1), moved(max, 1));
            case COPY_LINES_UP -> new Change(new Pos(first, 0), new Pos(first, 0),
                    block(lines, first, last) + "\n", min, max);
            case COPY_LINES_DOWN -> new Change(new Pos(first, 0), new Pos(first, 0),
                    block(lines, first, last) + "\n", moved(min, count), moved(max, count));
            case START_NEW_LINE -> {
                String indentation = indentationOf(lines.get(max.line()), Integer.MAX_VALUE);
                Pos end = endOf(lines, max.line());
                Pos caret = new Pos(max.line() + 1, indentation.length());
                yield new Change(end, end, "\n" + indentation, caret, caret);
            }
            case SPLIT_LINE -> new Change(min, max,
                    "\n" + indentationOf(lines.get(min.line()), min.column()), min, min);
            case TRANSPOSE_LETTERS -> {
                String line = lines.get(min.line());
                int at = min.column();
                if (!collapsed || at + 1 >= line.length()) {
                    yield null;
                }
                Pos caret = new Pos(min.line(), at + 1);
                yield new Change(min, new Pos(min.line(), at + 2),
                        "" + line.charAt(at + 1) + line.charAt(at), caret, caret);
            }
            case TO_UPPER_CASE, TO_LOWER_CASE, SWITCH_CASE -> {
                Pos to = max;
                if (collapsed) {
                    if (min.column() >= lines.get(min.line()).length()) {
                        yield null;
                    }
                    to = new Pos(min.line(), min.column() + 1);
                }
                String text = text(lines, min, to);
                String cased = cased(edit, text);
                if (cased.equals(text)) {
                    // Nothing to change: no edit to undo. With no selection the caret still
                    // goes on, to the next character.
                    yield collapsed ? new Change(to, to, "", to, to) : null;
                }
                // One character with no selection: the caret goes on, to do the next one.
                yield new Change(min, to, cased, collapsed ? to : min, to);
            }
            case SELECT_IDENTIFIER -> null;
        };
    }

    private static Change deleted(List<String> lines, int first, int last) {
        if (last < lines.size() - 1) {
            Pos start = new Pos(first, 0);
            return new Change(start, new Pos(last + 1, 0), "", start, start);
        }
        if (first > 0) {
            // The last lines: the break before them goes with them.
            Pos caret = new Pos(first - 1, 0);
            return new Change(endOf(lines, first - 1), endOf(lines, last), "", caret, caret);
        }
        Pos start = new Pos(0, 0);
        Pos end = endOf(lines, last);
        return end.equals(start) ? null : new Change(start, end, "", start, start);
    }

    private static Pos endOf(List<String> lines, int line) {
        return new Pos(line, lines.get(line).length());
    }

    private static Pos moved(Pos pos, int by) {
        return new Pos(pos.line() + by, pos.column());
    }

    private static String block(List<String> lines, int first, int last) {
        return String.join("\n", lines.subList(first, last + 1));
    }

    /** The blanks {@code line} starts with, up to {@code most} of them. */
    private static String indentationOf(String line, int most) {
        int end = 0;
        while (end < line.length() && end < most && (line.charAt(end) == ' ' || line.charAt(end) == '\t')) {
            end++;
        }
        return line.substring(0, end);
    }

    private static String text(List<String> lines, Pos from, Pos to) {
        if (from.line() == to.line()) {
            return lines.get(from.line()).substring(from.column(), to.column());
        }
        StringBuilder text = new StringBuilder(lines.get(from.line()).substring(from.column()));
        for (int i = from.line() + 1; i < to.line(); i++) {
            text.append('\n').append(lines.get(i));
        }
        return text.append('\n').append(lines.get(to.line()), 0, to.column()).toString();
    }

    /** Character by character, and so as long as it was: the selection stays where it is. */
    private static String cased(TextEdit edit, String text) {
        StringBuilder cased = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            cased.append(switch (edit) {
                case TO_UPPER_CASE -> Character.toUpperCase(c);
                case TO_LOWER_CASE -> Character.toLowerCase(c);
                default -> Character.isUpperCase(c) ? Character.toLowerCase(c) : Character.toUpperCase(c);
            });
        }
        return cased.toString();
    }
}
