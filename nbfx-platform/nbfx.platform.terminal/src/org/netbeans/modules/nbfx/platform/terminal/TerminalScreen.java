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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The screen of a terminal, with no view: a grid of cells a program writes on, the cursor it
 * writes at, the lines that scrolled off its top, and the modes the program put it in. It is
 * what a view draws and what a test reads.
 * <p>
 * A terminal has two screens: the one a shell writes on, whose lines scroll off into the
 * scrollback, and an alternate one that a program taking the whole window - an editor, a pager
 * - switches to and leaves, with no scrollback. Rows and columns count from 0 here; the
 * sequences of a program count from 1, which the {@link TerminalEmulator} takes care of.
 * <p>
 * The grid behaves as that of a DEC VT100 and of xterm: the cursor waits at the last column
 * for the next character before it wraps, lines scroll within the scrolling region, and the
 * alternate screen is xterm's. Wrapping the text anew at another width is not xterm's, which
 * cuts it, but what VTE, iTerm2, kitty and Windows Terminal do.
 * <p>
 * Not thread-safe: the screen is changed and read on one thread, or under one lock.
 */
public final class TerminalScreen {

    /** A cursor put aside, with what a program expects back with it. */
    private static final class Saved {
        int row;
        int column;
        int foreground;
        int background;
        short attributes;
        boolean originMode;
        boolean autoWrap = true;
        boolean wrapNext;
        final boolean[] graphics = new boolean[2];
        int charset;
    }

    /** The last lines that scrolled off, up to a limit: adding one past it drops the oldest. */
    private static final class Ring {

        private final TerminalLine[] kept;
        private int first;
        private int size;

        Ring(int limit) {
            kept = new TerminalLine[limit];
        }

        int size() {
            return size;
        }

        boolean isEmpty() {
            return size == 0;
        }

        TerminalLine get(int index) {
            if (index < 0 || index >= size) {
                throw new IndexOutOfBoundsException(index);
            }
            return kept[(first + index) % kept.length];
        }

        void addLast(TerminalLine line) {
            if (kept.length == 0) {
                return;
            }
            if (size == kept.length) {
                kept[first] = line;
                first = (first + 1) % kept.length;
            } else {
                kept[(first + size++) % kept.length] = line;
            }
        }

        TerminalLine removeLast() {
            int at = (first + --size) % kept.length;
            TerminalLine line = kept[at];
            kept[at] = null;
            return line;
        }

        void clear() {
            Arrays.fill(kept, null);
            first = 0;
            size = 0;
        }
    }

    /**
     * The main screen and what scrolled off it, wrapped at another width: a line that went on in
     * the next is one line again, and each is cut where the terminal now ends - a line that was
     * too long goes on in the next, one that now fits is whole. The blank cells at the end of a
     * line are room, not text. The last lines are the screen, with the one of the cursor among
     * them, and those before them scrolled off.
     * <p>
     * The line the cursor is on is not wrapped anew: its rows stay rows, cut or widened. That
     * is the prompt of a shell, which draws it again at the new size from where it believes it
     * began - as many rows up as it had - and erases from there: were those rows other, it
     * would erase what is above its prompt, or leave a part of it behind.
     *
     * @param main   the lines of the main screen
     * @param cursor the row and the column of the cursor in them, and on return in the new ones
     * @return the {@code rows} lines of the main screen
     */
    private TerminalLine[] rewrap(TerminalLine[] main, int[] cursor, int columns, int rows) {
        List<TerminalLine> all = new ArrayList<>(scrollback.size() + main.length);
        for (int i = 0; i < scrollback.size(); i++) {
            all.add(scrollback.get(i));
        }
        int cursorLine = all.size() + cursor[0];
        // The blank lines under the cursor are room too.
        int last = main.length - 1;
        while (last > cursor[0] && main[last].length() == 0 && !main[last - 1].isWrapped()) {
            last--;
        }
        for (int i = 0; i <= last; i++) {
            all.add(main[i]);
        }
        List<TerminalLine> wrapped = new ArrayList<>(all.size());
        int cursorAt = -1;
        int next = 0;
        while (next < all.size()) {
            int first = next;
            while (next < all.size() - 1 && all.get(next).isWrapped()) {
                next++;
            }
            int end = next++;
            if (cursorLine >= first && cursorLine <= end) {
                for (int l = first; l <= end; l++) {
                    if (l == cursorLine) {
                        cursorAt = wrapped.size();
                    }
                    all.get(l).resize(columns);
                    wrapped.add(all.get(l));
                }
                continue;
            }
            TerminalLine target = new TerminalLine(columns, CellStyle.DEFAULT_COLOR);
            wrapped.add(target);
            int at = 0;
            for (int l = first; l <= end; l++) {
                TerminalLine line = all.get(l);
                // A line that goes on is text to its end; the last one to the last of its cells with something.
                int length = l < end ? line.columns() : line.length();
                if (l < end && line.length() == line.columns() - 1
                        && (all.get(l + 1).attributes(0) & CellStyle.WIDE) != 0) {
                    // The cell left blank where a wide character did not fit is room, not text.
                    length--;
                }
                for (int c = 0; c < length; c++) {
                    short attributes = line.attributes(c);
                    if ((attributes & CellStyle.WIDE_REST) != 0) {
                        // With the first cell of its character.
                        continue;
                    }
                    int width = (attributes & CellStyle.WIDE) != 0 && c + 1 < line.columns() ? 2 : 1;
                    if (width > columns) {
                        continue;
                    }
                    if (at + width > columns) {
                        target.setWrapped(true);
                        target = new TerminalLine(columns, CellStyle.DEFAULT_COLOR);
                        wrapped.add(target);
                        at = 0;
                    }
                    target.copyFrom(line, c, at, width);
                    at += width;
                }
            }
        }
        if (cursorAt < 0) {
            cursorAt = wrapped.size() - 1;
        }
        int shown = Math.max(0, wrapped.size() - rows);
        if (cursorAt < shown) {
            shown = cursorAt;
        }
        scrollback.clear();
        for (int i = 0; i < shown; i++) {
            keep(wrapped.get(i));
        }
        TerminalLine[] screen = new TerminalLine[rows];
        for (int i = 0; i < rows; i++) {
            screen[i] = shown + i < wrapped.size() ? wrapped.get(shown + i)
                    : new TerminalLine(columns, CellStyle.DEFAULT_COLOR);
        }
        cursor[0] = cursorAt - shown;
        cursor[1] = Math.min(cursor[1], columns - 1);
        return screen;
    }

    /** The DEC special graphics, for the characters {@code `} to {@code ~}: the lines a program draws boxes with. */
    private static final String GRAPHICS =
            "\u25C6\u2592\u2409\u240C\u240D\u240A\u00B0\u00B1\u2424\u240B\u2518\u2510\u250C\u2514\u253C\u23BA\u23BB\u2500\u23BC\u23BD\u251C\u2524\u2534\u252C\u2502\u2264\u2265\u03C0\u2260\u00A3\u00B7";

    private final int scrollbackLimit;
    private final Ring scrollback;
    private final List<String> links = new ArrayList<>();

    private int columns;
    private int rows;
    private TerminalLine[] lines;
    /** The screen that is not shown: the alternate one, or the main one while the alternate is. */
    private TerminalLine[] other;
    private boolean alternate;

    private int row;
    private int column;
    /** The cursor is past the last column: the next character goes to the start of the next line. */
    private boolean wrapNext;
    private int foreground = CellStyle.DEFAULT_COLOR;
    private int background = CellStyle.DEFAULT_COLOR;
    private short attributes;
    private int link;
    private int top;
    private int bottom;
    private boolean[] tabStops;
    private final boolean[] graphics = new boolean[2];
    private int charset;
    private Saved saved = new Saved();
    private Saved savedOther = new Saved();

    private boolean autoWrap = true;
    private boolean originMode;
    private boolean insertMode;
    private boolean newLineMode;
    private boolean cursorVisible = true;
    private boolean applicationCursorKeys;
    private boolean applicationKeypad;
    private boolean bracketedPaste;
    /** How much of the mouse the program asked to be told: a mode of {@link MouseEncoder}. */
    private int mouseTracking;
    private boolean mouseSgr;
    private boolean focusReports;
    private boolean alternateScroll = true;
    private boolean reverseVideo;
    private int cursorShape;
    private String title = "";
    private String workingDirectory = "";
    private long revision;

    /**
     * A screen of {@code columns} by {@code rows} cells that keeps up to {@code scrollbackLimit}
     * of the lines that scroll off it.
     */
    public TerminalScreen(int columns, int rows, int scrollbackLimit) {
        if (columns <= 0 || rows <= 0) {
            throw new IllegalArgumentException("a screen of " + columns + " by " + rows);
        }
        this.columns = columns;
        this.rows = rows;
        this.scrollbackLimit = Math.max(0, scrollbackLimit);
        scrollback = new Ring(this.scrollbackLimit);
        lines = blank(rows);
        other = blank(rows);
        bottom = rows - 1;
        tabStops = tabStops(columns);
    }

    private TerminalLine[] blank(int count) {
        TerminalLine[] made = new TerminalLine[count];
        for (int i = 0; i < count; i++) {
            made[i] = new TerminalLine(columns, CellStyle.DEFAULT_COLOR);
        }
        return made;
    }

    private static boolean[] tabStops(int columns) {
        boolean[] stops = new boolean[columns];
        for (int i = 8; i < columns; i += 8) {
            stops[i] = true;
        }
        return stops;
    }

    // ---- What a view reads ----

    public int columns() {
        return columns;
    }

    public int rows() {
        return rows;
    }

    /** The line shown at {@code row}, 0 the first of the screen. */
    public TerminalLine line(int row) {
        return lines[row];
    }

    /** How many lines scrolled off the top of the main screen and are kept. */
    public int scrollbackSize() {
        return scrollback.size();
    }

    /** The lines that scrolled off the top of the main screen, the oldest first. */
    public List<TerminalLine> scrollback() {
        List<TerminalLine> all = new ArrayList<>(scrollback.size());
        for (int i = 0; i < scrollback.size(); i++) {
            all.add(scrollback.get(i));
        }
        return all;
    }

    /** The line {@code index} of those that scrolled off the top of the main screen, 0 the oldest. */
    public TerminalLine scrollbackLine(int index) {
        return scrollback.get(index);
    }

    public int cursorRow() {
        return row;
    }

    /** The column of the cursor: the last one also when the next character goes to the next line. */
    /** The row of the cursor as a program names it: from the top of the scrolling region in origin mode. */
    int cursorRowAddressed() {
        return originMode ? row - top : row;
    }

    public int cursorColumn() {
        return column;
    }

    public boolean isCursorVisible() {
        return cursorVisible;
    }

    /** The shape a program asked the cursor to have, as the parameter of its sequence: 0 the one of the terminal. */
    public int cursorShape() {
        return cursorShape;
    }

    /** Whether the alternate screen is shown: a program has taken the whole window. */
    public boolean isAlternate() {
        return alternate;
    }

    /** Whether the arrow keys are to be sent as an application reads them, and not as a shell does. */
    public boolean isApplicationCursorKeys() {
        return applicationCursorKeys;
    }

    public boolean isApplicationKeypad() {
        return applicationKeypad;
    }

    /** Whether what is pasted is to be sent between the marks that tell it from what is typed. */
    public boolean isBracketedPaste() {
        return bracketedPaste;
    }

    /**
     * How much of what the mouse does the program asked to be told, as xterm's modes: 0 for
     * none, 9 for presses, 1000 for presses and releases, 1002 for the mouse moved with a button
     * down too, 1003 for every move.
     */
    public int mouseTracking() {
        return mouseTracking;
    }

    /** Whether the mouse is reported in the SGR form (mode 1006), which names any cell. */
    public boolean isMouseSgr() {
        return mouseSgr;
    }

    /** Whether the program asked to be told when the terminal takes and loses the keyboard (mode 1004). */
    public boolean isFocusReports() {
        return focusReports;
    }

    /**
     * Whether the wheel, on the alternate screen and with the mouse not reported, sends the up
     * and down arrows (mode 1007): a pager scrolls. It does unless the program says otherwise.
     */
    public boolean isAlternateScroll() {
        return alternateScroll;
    }

    /** Whether the whole screen is shown with its two default colours the other way round. */
    public boolean isReverseVideo() {
        return reverseVideo;
    }

    /** Whether Enter is to be sent as a carriage return and a line feed. */
    public boolean isNewLineMode() {
        return newLineMode;
    }

    /** The title a program gave the window; empty when it gave none. */
    public String title() {
        return title;
    }

    /**
     * The folder its shell said it is in, as it said it: a {@code file} address with the name of
     * its machine, which need not be this one (OSC 7), or a path of Windows (OSC 9;9). Empty
     * when it said none.
     */
    public String workingDirectory() {
        return workingDirectory;
    }

    /** Where the link {@code index} of a cell leads, see {@link TerminalLine#link}; {@code null} for 0 or an index there is none of. */
    public String link(int index) {
        return index > 0 && index <= links.size() ? links.get(index - 1) : null;
    }

    /** A number that is another after every change to what a view shows. */
    public long revision() {
        return revision;
    }

    /** The text of the screen, a line for each row without the blanks at its end. */
    public String text() {
        StringBuilder text = new StringBuilder();
        for (TerminalLine line : lines) {
            text.append(line.text()).append('\n');
        }
        return text.toString();
    }

    // ---- What the emulator does to it ----

    /** Puts {@code codePoint} at the cursor, in the colours and attributes set, and moves the cursor past it. */
    void print(int codePoint) {
        int width = CharWidth.of(codePoint);
        if (width == 0) {
            // It combines with the character before the cursor, which is under it when the line is full.
            int at = wrapNext ? column : column - 1;
            if (at >= 0) {
                if ((lines[row].attributes(at) & CellStyle.WIDE_REST) != 0 && at > 0) {
                    at--;
                }
                lines[row].combine(at, codePoint);
                revision++;
            }
            return;
        }
        if (graphics[charset] && codePoint >= '_' && codePoint <= '~') {
            // The one before the first of them is a blank there.
            codePoint = codePoint == '_' ? ' ' : GRAPHICS.charAt(codePoint - '`');
        }
        if (wrapNext && autoWrap) {
            lines[row].setWrapped(true);
            column = 0;
            index();
        }
        wrapNext = false;
        if (width == 2 && column + 2 > columns) {
            if (columns < 2) {
                return;
            }
            if (autoWrap) {
                lines[row].erase(column, columns, background);
                lines[row].setWrapped(true);
                column = 0;
                index();
            } else {
                column = columns - 2;
            }
        }
        TerminalLine line = lines[row];
        if (insertMode) {
            line.insert(column, width, columns, background);
        }
        line.split(column);
        line.split(column + width);
        if (width == 2) {
            line.set(column, codePoint, foreground, background, (short) (attributes | CellStyle.WIDE), link);
            line.set(column + 1, ' ', foreground, background, (short) (attributes | CellStyle.WIDE_REST), link);
        } else {
            line.set(column, codePoint, foreground, background, attributes, link);
        }
        if (column + width >= columns) {
            column = columns - 1;
            wrapNext = autoWrap;
        } else {
            column += width;
        }
        revision++;
    }

    /** Writes {@code codePoint}, the character last written, {@code count} times more. */
    void repeat(int codePoint, int count) {
        for (int i = 0; i < Math.min(count, columns * rows); i++) {
            print(codePoint);
        }
    }

    void carriageReturn() {
        column = 0;
        wrapNext = false;
        revision++;
    }

    void backspace() {
        if (column > 0) {
            column--;
        }
        wrapNext = false;
        revision++;
    }

    /** To the next tab stop, or the last column when there is none. */
    void tab(int count) {
        for (int i = 0; i < count && column < columns - 1; i++) {
            column++;
            while (column < columns - 1 && !tabStops[column]) {
                column++;
            }
        }
        wrapNext = false;
        revision++;
    }

    void backTab(int count) {
        for (int i = 0; i < count && column > 0; i++) {
            column--;
            while (column > 0 && !tabStops[column]) {
                column--;
            }
        }
        wrapNext = false;
        revision++;
    }

    void setTabStop() {
        tabStops[column] = true;
    }

    /** Clears the tab stop at the cursor, or {@code all} of them. */
    void clearTabStop(boolean all) {
        if (all) {
            Arrays.fill(tabStops, false);
        } else {
            tabStops[column] = false;
        }
    }

    /** A line feed: a line down, and a new line at the bottom of the scrolling region when the cursor is on its last. */
    void lineFeed() {
        index();
        if (newLineMode) {
            column = 0;
        }
    }

    /** A line down, in the same column: the region scrolls up when the cursor is on its last line. */
    void index() {
        wrapNext = false;
        if (row == bottom) {
            scrollUp(1);
        } else if (row < rows - 1) {
            row++;
        }
        revision++;
    }

    /** A line up, in the same column: the region scrolls down when the cursor is on its first line. */
    void reverseIndex() {
        wrapNext = false;
        if (row == top) {
            scrollDown(1);
        } else if (row > 0) {
            row--;
        }
        revision++;
    }

    /** The lines of the scrolling region move up {@code count}: those at its top go, into the scrollback from the top of the main screen, and blank ones come at its bottom. */
    void scrollUp(int count) {
        scrollUp(top, count);
    }

    private void scrollUp(int from, int count) {
        count = Math.min(count, bottom - from + 1);
        if (count <= 0) {
            return;
        }
        if (from == 0 && !alternate) {
            for (int i = 0; i < count; i++) {
                keep(lines[i]);
            }
        }
        System.arraycopy(lines, from + count, lines, from, bottom - from + 1 - count);
        for (int i = bottom - count + 1; i <= bottom; i++) {
            lines[i] = new TerminalLine(columns, background);
        }
        revision++;
    }

    private void keep(TerminalLine line) {
        scrollback.addLast(line);
    }

    /** The lines of the scrolling region move down {@code count}: those at its bottom go, and blank ones come at its top. */
    void scrollDown(int count) {
        scrollDown(top, count);
    }

    private void scrollDown(int from, int count) {
        count = Math.min(count, bottom - from + 1);
        if (count <= 0) {
            return;
        }
        System.arraycopy(lines, from, lines, from + count, bottom - from + 1 - count);
        for (int i = from; i < from + count; i++) {
            lines[i] = new TerminalLine(columns, background);
        }
        revision++;
    }

    /** The lines of the scrolling region move left {@code count} cells: what is at their start goes, and blanks come at their end. */
    void scrollLeft(int count) {
        for (int i = top; i <= bottom; i++) {
            lines[i].delete(0, count, columns, background);
        }
        revision++;
    }

    /** The lines of the scrolling region move right {@code count} cells: what is at their end goes, and blanks come at their start. */
    void scrollRight(int count) {
        for (int i = top; i <= bottom; i++) {
            lines[i].insert(0, count, columns, background);
        }
        revision++;
    }

    /**
     * What a terminal does when it is told to be 80 or 132 columns wide, which this one is not:
     * the screen is blank, the scrolling region the whole of it, and the cursor at its home.
     */
    void columnsSwitched() {
        top = 0;
        bottom = rows - 1;
        eraseInDisplay(2);
        moveTo(0, 0);
    }

    /** Blank lines come in at the cursor, which is in the scrolling region: the lines from there down move down. */
    void insertLines(int count) {
        if (row >= top && row <= bottom) {
            scrollDown(row, count);
            column = 0;
            wrapNext = false;
        }
    }

    /** The lines at the cursor, which is in the scrolling region, go: those below move up. */
    void deleteLines(int count) {
        if (row >= top && row <= bottom) {
            TerminalLine[] shown = lines;
            // Not into the scrollback: they did not scroll off the top.
            count = Math.min(count, bottom - row + 1);
            System.arraycopy(shown, row + count, shown, row, bottom - row + 1 - count);
            for (int i = bottom - count + 1; i <= bottom; i++) {
                shown[i] = new TerminalLine(columns, background);
            }
            column = 0;
            wrapNext = false;
            revision++;
        }
    }

    void insertCells(int count) {
        lines[row].insert(column, count, columns, background);
        wrapNext = false;
        revision++;
    }

    void deleteCells(int count) {
        lines[row].delete(column, count, columns, background);
        wrapNext = false;
        revision++;
    }

    void eraseCells(int count) {
        lines[row].erase(column, column + count, background);
        wrapNext = false;
        revision++;
    }

    /** Erases in the line of the cursor: from it to the end (0), from the start to it (1), or all of it (2). */
    void eraseInLine(int what) {
        TerminalLine line = lines[row];
        switch (what) {
            case 0 -> {
                line.erase(column, columns, background);
                line.setWrapped(false);
            }
            case 1 -> line.erase(0, column + 1, background);
            case 2 -> {
                line.erase(0, columns, background);
                line.setWrapped(false);
            }
            default -> {
            }
        }
        wrapNext = false;
        revision++;
    }

    /** Erases in the screen: from the cursor to the end (0), from the start to it (1), all of it (2), or the scrollback (3). */
    void eraseInDisplay(int what) {
        switch (what) {
            case 0 -> {
                eraseInLine(0);
                for (int i = row + 1; i < rows; i++) {
                    lines[i] = new TerminalLine(columns, background);
                }
            }
            case 1 -> {
                for (int i = 0; i < row; i++) {
                    lines[i] = new TerminalLine(columns, background);
                }
                eraseInLine(1);
            }
            case 2 -> {
                for (int i = 0; i < rows; i++) {
                    lines[i] = new TerminalLine(columns, background);
                }
            }
            case 3 -> scrollback.clear();
            default -> {
            }
        }
        wrapNext = false;
        revision++;
    }

    /** Fills the screen with {@code E}: the alignment pattern of a terminal, which tests draw. */
    void fillWithAlignmentPattern() {
        for (TerminalLine line : lines) {
            for (int i = 0; i < columns; i++) {
                line.set(i, 'E', CellStyle.DEFAULT_COLOR, CellStyle.DEFAULT_COLOR, (short) 0, 0);
            }
        }
        moveTo(0, 0);
    }

    /** Moves the cursor to {@code row} and {@code column} of the screen, kept inside it. */
    void moveTo(int row, int column) {
        this.row = Math.max(0, Math.min(rows - 1, row));
        this.column = Math.max(0, Math.min(columns - 1, column));
        wrapNext = false;
        revision++;
    }

    /**
     * Moves the cursor to a place a program names: in origin mode its rows count from the top
     * of the scrolling region, and the cursor stays inside it.
     */
    void moveToAddressed(int row, int column) {
        if (originMode) {
            moveTo(Math.max(top, Math.min(bottom, top + row)), column);
        } else {
            moveTo(row, column);
        }
    }

    void moveToAddressedRow(int row) {
        moveToAddressed(row, column);
    }

    void moveToColumn(int column) {
        moveTo(row, column);
    }

    /** Moves the cursor by rows and columns; up and down stop at the scrolling region when the cursor is inside it. */
    void moveBy(int rowsDown, int columnsRight) {
        int to = row + rowsDown;
        if (rowsDown < 0 && row >= top) {
            to = Math.max(top, to);
        } else if (rowsDown > 0 && row <= bottom) {
            to = Math.min(bottom, to);
        }
        moveTo(to, column + columnsRight);
    }

    /** Sets the scrolling region to the rows {@code top} to {@code bottom}, and the cursor to its home; a region of less than two lines is none. */
    void setScrollRegion(int top, int bottom) {
        bottom = Math.min(bottom, rows - 1);
        if (top < 0 || top >= bottom) {
            return;
        }
        this.top = top;
        this.bottom = bottom;
        moveToAddressed(0, 0);
    }

    void setColors(int foreground, int background) {
        this.foreground = foreground;
        this.background = background;
    }

    int foreground() {
        return foreground;
    }

    int background() {
        return background;
    }

    void setAttributes(short attributes) {
        this.attributes = (short) (attributes & CellStyle.SET_BY_PROGRAM);
    }

    short attributes() {
        return attributes;
    }

    /** What is written from now on is a link to {@code uri}; to nothing for {@code null} or an empty one. */
    void setLink(String uri) {
        if (uri == null || uri.isEmpty()) {
            link = 0;
            return;
        }
        int known = links.lastIndexOf(uri);
        if (known < 0) {
            links.add(uri);
            known = links.size() - 1;
        }
        link = known + 1;
    }

    /** Whether the character set {@code which} - 0 or 1 - is the special graphics, and not letters. */
    void designate(int which, boolean specialGraphics) {
        graphics[which] = specialGraphics;
    }

    /** Writes with the character set {@code which} from now on. */
    void shift(int which) {
        charset = which;
    }

    void saveCursor() {
        save(saved);
    }

    void restoreCursor() {
        restore(saved);
    }

    private void save(Saved to) {
        to.row = row;
        to.column = column;
        to.foreground = foreground;
        to.background = background;
        to.attributes = attributes;
        to.originMode = originMode;
        to.autoWrap = autoWrap;
        to.wrapNext = wrapNext;
        to.graphics[0] = graphics[0];
        to.graphics[1] = graphics[1];
        to.charset = charset;
    }

    private void restore(Saved from) {
        row = Math.min(from.row, rows - 1);
        column = Math.min(from.column, columns - 1);
        foreground = from.foreground;
        background = from.background;
        attributes = from.attributes;
        originMode = from.originMode;
        autoWrap = from.autoWrap;
        wrapNext = from.wrapNext && column == columns - 1;
        graphics[0] = from.graphics[0];
        graphics[1] = from.graphics[1];
        charset = from.charset;
        revision++;
    }

    /**
     * Shows the alternate screen or the main one. The cursor stays where it is; each screen has
     * its own saved cursor.
     *
     * @param clear whether the alternate screen is blanked as it is shown
     */
    void setAlternate(boolean alternate, boolean clear) {
        if (this.alternate != alternate) {
            TerminalLine[] shown = lines;
            lines = other;
            other = shown;
            Saved kept = saved;
            saved = savedOther;
            savedOther = kept;
            this.alternate = alternate;
            wrapNext = false;
        }
        if (alternate && clear) {
            for (int i = 0; i < rows; i++) {
                lines[i] = new TerminalLine(columns, background);
            }
        }
        revision++;
    }

    void setAutoWrap(boolean autoWrap) {
        this.autoWrap = autoWrap;
        if (!autoWrap) {
            wrapNext = false;
        }
    }

    void setOriginMode(boolean originMode) {
        this.originMode = originMode;
        moveToAddressed(0, 0);
    }

    void setInsertMode(boolean insertMode) {
        this.insertMode = insertMode;
    }

    void setNewLineMode(boolean newLineMode) {
        this.newLineMode = newLineMode;
    }

    void setCursorVisible(boolean cursorVisible) {
        this.cursorVisible = cursorVisible;
        revision++;
    }

    void setCursorShape(int cursorShape) {
        this.cursorShape = cursorShape;
        revision++;
    }

    void setApplicationCursorKeys(boolean applicationCursorKeys) {
        this.applicationCursorKeys = applicationCursorKeys;
    }

    void setApplicationKeypad(boolean applicationKeypad) {
        this.applicationKeypad = applicationKeypad;
    }

    void setBracketedPaste(boolean bracketedPaste) {
        this.bracketedPaste = bracketedPaste;
    }

    void setMouseTracking(int mouseTracking) {
        this.mouseTracking = mouseTracking;
        revision++;
    }

    void setMouseSgr(boolean mouseSgr) {
        this.mouseSgr = mouseSgr;
    }

    void setFocusReports(boolean focusReports) {
        this.focusReports = focusReports;
    }

    void setAlternateScroll(boolean alternateScroll) {
        this.alternateScroll = alternateScroll;
    }

    void setReverseVideo(boolean reverseVideo) {
        this.reverseVideo = reverseVideo;
        revision++;
    }

    void setTitle(String title) {
        this.title = title;
        revision++;
    }

    void setWorkingDirectory(String workingDirectory) {
        this.workingDirectory = workingDirectory;
    }

    /**
     * Puts the terminal back as it starts, but for what it shows and where its cursor is: the
     * modes, the colours and attributes, the scrolling region, the tab stops, the character
     * sets and the saved cursor.
     */
    void softReset() {
        foreground = CellStyle.DEFAULT_COLOR;
        background = CellStyle.DEFAULT_COLOR;
        attributes = 0;
        link = 0;
        top = 0;
        bottom = rows - 1;
        autoWrap = true;
        originMode = false;
        insertMode = false;
        cursorVisible = true;
        applicationCursorKeys = false;
        applicationKeypad = false;
        wrapNext = false;
        graphics[0] = false;
        graphics[1] = false;
        charset = 0;
        saved = new Saved();
        revision++;
    }

    /** Puts the terminal back as it starts: the main screen, blank, with no scrollback. */
    void reset() {
        setAlternate(false, false);
        softReset();
        savedOther = new Saved();
        newLineMode = false;
        bracketedPaste = false;
        mouseTracking = 0;
        mouseSgr = false;
        focusReports = false;
        alternateScroll = true;
        reverseVideo = false;
        cursorShape = 0;
        tabStops = tabStops(columns);
        lines = blank(rows);
        other = blank(rows);
        scrollback.clear();
        links.clear();
        row = 0;
        column = 0;
    }

    /**
     * Makes the screen {@code columns} by {@code rows}. At another width the text of the main
     * screen, with what scrolled off it, is wrapped anew: a line too long for the terminal goes
     * on in the next, and one that went on and now fits is whole again; the line of the cursor,
     * which a shell draws again, and the alternate screen, which its program does, are cut or
     * widened. With fewer rows, the blank ones below the cursor go first, and then the top
     * ones scroll off; with more, lines come back from the scrollback, and then blank ones are
     * added at the bottom. The scrolling region is the whole screen again.
     */
    public void resize(int columns, int rows) {
        if (columns <= 0 || rows <= 0) {
            throw new IllegalArgumentException("a screen of " + columns + " by " + rows);
        }
        if (columns == this.columns && rows == this.rows) {
            return;
        }
        TerminalLine[] main = alternate ? other : lines;
        TerminalLine[] second = alternate ? lines : other;
        int mainRow = alternate ? savedOther.row : row;
        if (columns != this.columns) {
            // Another width: the text of the main screen is wrapped anew, with what scrolled off it.
            int[] cursor = {mainRow, alternate ? savedOther.column : column};
            main = rewrap(main, cursor, columns, rows);
            mainRow = cursor[0];
            if (alternate) {
                savedOther.column = cursor[1];
            } else {
                column = cursor[1];
            }
        }
        this.columns = columns;
        // The main screen keeps its text; where its cursor is tells what may go.
        List<TerminalLine> kept = new ArrayList<>(Arrays.asList(main));
        while (kept.size() > rows) {
            int last = kept.size() - 1;
            if (last > mainRow && kept.get(last).text().isEmpty()) {
                kept.remove(last);
            } else {
                keep(kept.remove(0));
                mainRow = Math.max(0, mainRow - 1);
            }
        }
        while (kept.size() < rows && !scrollback.isEmpty()) {
            kept.add(0, scrollback.removeLast());
            mainRow++;
        }
        while (kept.size() < rows) {
            kept.add(new TerminalLine(columns, CellStyle.DEFAULT_COLOR));
        }
        main = kept.toArray(TerminalLine[]::new);
        // The alternate screen is a program's to draw again: it is cut or padded at its bottom.
        second = Arrays.copyOf(second, rows);
        for (int i = 0; i < rows; i++) {
            if (second[i] == null) {
                second[i] = new TerminalLine(columns, CellStyle.DEFAULT_COLOR);
            }
            second[i].resize(columns);
            main[i].resize(columns);
        }
        for (int i = 0; i < scrollback.size(); i++) {
            scrollback.get(i).resize(columns);
        }
        this.rows = rows;
        lines = alternate ? second : main;
        other = alternate ? main : second;
        if (alternate) {
            savedOther.row = Math.min(mainRow, rows - 1);
            savedOther.column = Math.min(savedOther.column, columns - 1);
            row = Math.min(row, rows - 1);
        } else {
            row = Math.min(mainRow, rows - 1);
        }
        column = Math.min(column, columns - 1);
        wrapNext = false;
        top = 0;
        bottom = rows - 1;
        boolean[] stops = tabStops(columns);
        System.arraycopy(tabStops, 0, stops, 0, Math.min(tabStops.length, columns));
        tabStops = stops;
        revision++;
    }
}
