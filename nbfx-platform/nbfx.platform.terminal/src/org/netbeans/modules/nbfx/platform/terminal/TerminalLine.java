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
package org.netbeans.modules.nbfx.platform.terminal;

import java.util.Arrays;

/**
 * A line of a terminal: a cell for each column, with its character, its colours, its
 * attributes and the link it is part of. A blank cell holds a space. A character two cells
 * wide is in the first of its two, marked {@link CellStyle#WIDE}; the second is its
 * {@link CellStyle#WIDE_REST}.
 * <p>
 * The line is read by whoever draws the terminal, and changed only by its
 * {@link TerminalScreen}.
 */
public final class TerminalLine {

    private int[] chars;
    private int[] foreground;
    private int[] background;
    private short[] attributes;
    /** The marks that combine with the character of a cell, by column; {@code null} until a line has one. */
    private String[] marks;
    /** The link of each cell, an index into those of the screen and 0 for none; {@code null} until a line has one. */
    private int[] links;
    private boolean wrapped;

    TerminalLine(int columns, int background) {
        chars = new int[columns];
        foreground = new int[columns];
        this.background = new int[columns];
        attributes = new short[columns];
        Arrays.fill(chars, ' ');
        Arrays.fill(this.background, background);
    }

    /** How many cells the line has. */
    public int columns() {
        return chars.length;
    }

    /** The character of the cell, as a code point: a space for a blank one and for the second cell of a wide character. */
    public int codePoint(int column) {
        return chars[column];
    }

    /** What the cell shows: its character with the marks that combine with it. */
    public String text(int column) {
        String base = Character.toString(chars[column]);
        return marks == null || marks[column] == null ? base : base + marks[column];
    }

    /** The colour of the text of the cell, see {@link CellStyle}. */
    public int foreground(int column) {
        return foreground[column];
    }

    /** The colour behind the text of the cell, see {@link CellStyle}. */
    public int background(int column) {
        return background[column];
    }

    /** The attributes of the cell, bits of {@link CellStyle}. */
    public short attributes(int column) {
        return attributes[column];
    }

    /** The link of the cell: an index for {@link TerminalScreen#link}, or 0 when it is part of none. */
    public int link(int column) {
        return links == null ? 0 : links[column];
    }

    /** Whether the line goes on in the next one: its text was longer than the terminal is wide. */
    public boolean isWrapped() {
        return wrapped;
    }

    /** The text of the line without the blanks at its end, a wide character once. */
    public String text() {
        int end = chars.length;
        while (end > 0 && chars[end - 1] == ' ' && (marks == null || marks[end - 1] == null)) {
            end--;
        }
        StringBuilder text = new StringBuilder(end);
        for (int column = 0; column < end; column++) {
            if ((attributes[column] & CellStyle.WIDE_REST) == 0) {
                text.append(text(column));
            }
        }
        return text.toString();
    }

    @Override
    public String toString() {
        return text();
    }

    /**
     * How many cells of the line have something: up to the last one with a character, a mark,
     * attributes, a link or a background of its own. The blank ones after it are only room.
     */
    int length() {
        int end = chars.length;
        while (end > 0 && chars[end - 1] == ' ' && attributes[end - 1] == 0
                && background[end - 1] == CellStyle.DEFAULT_COLOR
                && (marks == null || marks[end - 1] == null) && (links == null || links[end - 1] == 0)) {
            end--;
        }
        return end;
    }

    /** Copies {@code count} cells of {@code source}, from its column {@code from}, to the column {@code to} of this line. */
    void copyFrom(TerminalLine source, int from, int to, int count) {
        System.arraycopy(source.chars, from, chars, to, count);
        System.arraycopy(source.foreground, from, foreground, to, count);
        System.arraycopy(source.background, from, background, to, count);
        System.arraycopy(source.attributes, from, attributes, to, count);
        for (int i = 0; i < count; i++) {
            String mark = source.marks == null ? null : source.marks[from + i];
            if (mark != null && marks == null) {
                marks = new String[chars.length];
            }
            if (marks != null) {
                marks[to + i] = mark;
            }
            int link = source.links == null ? 0 : source.links[from + i];
            if (link != 0 && links == null) {
                links = new int[chars.length];
            }
            if (links != null) {
                links[to + i] = link;
            }
        }
    }

    void setWrapped(boolean wrapped) {
        this.wrapped = wrapped;
    }

    void set(int column, int codePoint, int foreground, int background, short attributes, int link) {
        chars[column] = codePoint;
        this.foreground[column] = foreground;
        this.background[column] = background;
        this.attributes[column] = attributes;
        if (marks != null) {
            marks[column] = null;
        }
        if (link != 0 && links == null) {
            links = new int[chars.length];
        }
        if (links != null) {
            links[column] = link;
        }
    }

    /** Adds {@code mark} to the character of the cell, which it combines with. */
    void combine(int column, int mark) {
        if (marks == null) {
            marks = new String[chars.length];
        }
        String more = Character.toString(mark);
        // A character with marks without end would be a line without end.
        if (marks[column] == null) {
            marks[column] = more;
        } else if (marks[column].length() < 16) {
            marks[column] += more;
        }
    }

    /** Blanks the cells from {@code from} to before {@code to}, in {@code background}. */
    void erase(int from, int to, int background) {
        from = Math.max(0, from);
        to = Math.min(chars.length, to);
        if (from >= to) {
            return;
        }
        split(from);
        split(to);
        Arrays.fill(chars, from, to, ' ');
        Arrays.fill(foreground, from, to, CellStyle.DEFAULT_COLOR);
        Arrays.fill(this.background, from, to, background);
        Arrays.fill(attributes, from, to, (short) 0);
        if (marks != null) {
            Arrays.fill(marks, from, to, null);
        }
        if (links != null) {
            Arrays.fill(links, from, to, 0);
        }
    }

    /**
     * A wide character that lies across {@code column} - its first cell before it, its second
     * at it - is blanked: half of one is nothing to show.
     */
    void split(int column) {
        if (column > 0 && column < chars.length && (attributes[column] & CellStyle.WIDE_REST) != 0) {
            blank(column - 1);
            blank(column);
        }
    }

    private void blank(int column) {
        chars[column] = ' ';
        attributes[column] = 0;
        if (marks != null) {
            marks[column] = null;
        }
    }

    /** Makes room for {@code count} blank cells at {@code column}: what was there moves right, up to {@code end}, and what does not fit is lost. */
    void insert(int column, int count, int end, int background) {
        end = Math.min(end, chars.length);
        if (column < 0 || column >= end || count <= 0) {
            return;
        }
        count = Math.min(count, end - column);
        split(column);
        split(end - count);
        move(column, column + count, end - column - count);
        // The cells moved are blanked where they were; a wide character cut by the end is too.
        fill(column, column + count, background);
        split(end);
    }

    /** Takes {@code count} cells out at {@code column}: what was after them moves left, from before {@code end}, and blanks come in there. */
    void delete(int column, int count, int end, int background) {
        end = Math.min(end, chars.length);
        if (column < 0 || column >= end || count <= 0) {
            return;
        }
        count = Math.min(count, end - column);
        split(column);
        split(column + count);
        split(end);
        move(column + count, column, end - column - count);
        fill(end - count, end, background);
    }

    private void move(int from, int to, int length) {
        if (length <= 0) {
            return;
        }
        System.arraycopy(chars, from, chars, to, length);
        System.arraycopy(foreground, from, foreground, to, length);
        System.arraycopy(background, from, background, to, length);
        System.arraycopy(attributes, from, attributes, to, length);
        if (marks != null) {
            System.arraycopy(marks, from, marks, to, length);
        }
        if (links != null) {
            System.arraycopy(links, from, links, to, length);
        }
    }

    private void fill(int from, int to, int background) {
        Arrays.fill(chars, from, to, ' ');
        Arrays.fill(foreground, from, to, CellStyle.DEFAULT_COLOR);
        Arrays.fill(this.background, from, to, background);
        Arrays.fill(attributes, from, to, (short) 0);
        if (marks != null) {
            Arrays.fill(marks, from, to, null);
        }
        if (links != null) {
            Arrays.fill(links, from, to, 0);
        }
    }

    /** Makes the line {@code columns} wide: blank cells are added at its end, or the cells past it dropped. */
    void resize(int columns) {
        int old = chars.length;
        if (columns == old) {
            return;
        }
        if (columns < old) {
            split(columns);
        }
        chars = Arrays.copyOf(chars, columns);
        foreground = Arrays.copyOf(foreground, columns);
        background = Arrays.copyOf(background, columns);
        attributes = Arrays.copyOf(attributes, columns);
        if (marks != null) {
            marks = Arrays.copyOf(marks, columns);
        }
        if (links != null) {
            links = Arrays.copyOf(links, columns);
        }
        if (columns > old) {
            Arrays.fill(chars, old, columns, ' ');
        }
    }
}
