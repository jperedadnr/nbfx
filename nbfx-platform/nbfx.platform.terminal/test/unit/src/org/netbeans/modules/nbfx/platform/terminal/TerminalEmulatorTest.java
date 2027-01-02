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
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * What a program writes to the terminal, and what its screen then shows: the sequences a
 * program written for xterm uses, each as that terminal does it.
 */
public class TerminalEmulatorTest {

    private static final String ESC = "\u001B";
    private static final String CSI = ESC + "[";

    private final List<String> replies = new ArrayList<>();
    private TerminalScreen screen = new TerminalScreen(10, 4, 100);
    private TerminalEmulator terminal = new TerminalEmulator(screen, replies::add);

    private void size(int columns, int rows) {
        screen = new TerminalScreen(columns, rows, 100);
        terminal = new TerminalEmulator(screen, replies::add);
    }

    private void write(String text) {
        terminal.write(text);
    }

    /** The rows of the screen, each without the blanks at its end, joined by {@code |}. */
    private String rows() {
        String text = screen.text();
        return text.substring(0, text.length() - 1).replace('\n', '|');
    }

    private void assertCursor(int row, int column) {
        assertEquals("cursor row", row, screen.cursorRow());
        assertEquals("cursor column", column, screen.cursorColumn());
    }

    @Test
    public void textIsWrittenAtTheCursorAndTheControlCharactersMoveIt() {
        write("ab\r\ncd");
        assertEquals("ab|cd||", rows());
        assertCursor(1, 2);
        // A line feed alone keeps the column; a backspace goes back without erasing.
        write("\nef\b\bX");
        assertEquals("ab|cd|  Xf|", rows());
        write("\r\tT");
        assertEquals("ab|cd|  Xf    T|", rows());
        assertCursor(2, 9);
    }

    @Test
    public void aLineThatIsFullGoesOnInTheNextOnlyWithTheNextCharacter() {
        write("0123456789");
        // The cursor waits on the last column: nothing has wrapped yet.
        assertCursor(0, 9);
        assertFalse(screen.line(0).isWrapped());
        write("\r\n");
        assertCursor(1, 0);
        write("0123456789A");
        assertEquals("0123456789|0123456789|A|", rows());
        assertTrue("the line goes on in the next", screen.line(1).isWrapped());
        assertCursor(2, 1);

        // Without wrapping the last column is written over.
        write(CSI + "2J" + CSI + "H" + CSI + "?7l" + "0123456789AB");
        assertEquals("012345678B|||", rows());
        assertCursor(0, 9);
        write(CSI + "?7h");
    }

    @Test
    public void theScreenScrollsAndWhatLeavesItsTopIsKept() {
        write("one\r\ntwo\r\nthree\r\nfour\r\nfive\r\nsix");
        assertEquals("three|four|five|six", rows());
        assertEquals(2, screen.scrollbackSize());
        assertEquals("one", screen.scrollback().get(0).text());
        assertEquals("two", screen.scrollback().get(1).text());

        // Erasing the scrollback, and only it.
        write(CSI + "3J");
        assertEquals(0, screen.scrollbackSize());
        assertEquals("three|four|five|six", rows());
    }

    @Test
    public void theScrollbackKeepsNoMoreThanItsLimit() {
        screen = new TerminalScreen(10, 2, 3);
        terminal = new TerminalEmulator(screen, replies::add);
        for (int i = 0; i < 10; i++) {
            write("line" + i + "\r\n");
        }
        assertEquals(3, screen.scrollbackSize());
        assertEquals("line6", screen.scrollback().get(0).text());
    }

    @Test
    public void theCursorIsMovedByItsSequencesAndKeptOnTheScreen() {
        write(CSI + "3;5H");
        assertCursor(2, 4);
        write(CSI + "A" + CSI + "2C");
        assertCursor(1, 6);
        write(CSI + "99B" + CSI + "99D");
        assertCursor(3, 0);
        write(CSI + "99A" + CSI + "99C");
        assertCursor(0, 9);
        write(CSI + "H" + CSI + "2E");
        assertCursor(2, 0);
        write(CSI + "5G" + CSI + "F");
        assertCursor(1, 0);
        write(CSI + "4d" + CSI + "7`");
        assertCursor(3, 6);
        write(CSI + ";3f");
        assertCursor(0, 2);
        // Saved and put back, by both pairs of sequences.
        write(ESC + "7" + CSI + "4;4H" + ESC + "8");
        assertCursor(0, 2);
        write(CSI + "s" + CSI + "2;2H" + CSI + "u");
        assertCursor(0, 2);
    }

    @Test
    public void partsOfALineAndOfTheScreenAreErased() {
        String fill = "0123456789\r\n0123456789\r\n0123456789\r\n0123456789";
        write(fill + CSI + "2;4H" + CSI + "K");
        assertEquals("0123456789|012|0123456789|0123456789", rows());
        write(CSI + "3;4H" + CSI + "1K");
        assertEquals("0123456789|012|    456789|0123456789", rows());
        write(CSI + "4;4H" + CSI + "2K");
        assertEquals("0123456789|012|    456789|", rows());
        write(CSI + "1;4H" + CSI + "2X");
        assertEquals("012  56789|012|    456789|", rows());

        write(CSI + "H" + fill + CSI + "2;4H" + CSI + "J");
        assertEquals("0123456789|012||", rows());
        write(CSI + "H" + fill + CSI + "2;4H" + CSI + "1J");
        assertEquals("|    456789|0123456789|0123456789", rows());
        write(CSI + "2J");
        assertEquals("|||", rows());
        assertCursor(1, 3);
    }

    @Test
    public void cellsAndLinesAreInsertedAndDeleted() {
        write("0123456789" + CSI + "1;3H" + CSI + "2@");
        assertEquals("01  234567|||", rows());
        write(CSI + "3P");
        assertEquals("0134567|||", rows());
        // Insert mode: what is written pushes what is there.
        write(CSI + "4h" + "AB" + CSI + "4l" + "C");
        assertEquals("01ABC4567|||", rows());

        write(CSI + "2J" + CSI + "H" + "a\r\nb\r\nc\r\nd" + CSI + "2;1H" + CSI + "L");
        assertEquals("a||b|c", rows());
        write(CSI + "2M");
        assertEquals("a|c||", rows());
        assertEquals("lines inserted and deleted are not kept", 0, screen.scrollbackSize());
    }

    @Test
    public void aScrollingRegionScrollsAloneAndOriginModeCountsFromIt() {
        write("top\r\na\r\nb\r\nbottom" + CSI + "2;3r");
        // Setting the region puts the cursor home.
        assertCursor(0, 0);
        write(CSI + "3;1H" + "\nc");
        assertEquals("top|b|c|bottom", rows());
        assertEquals("a region below the top keeps nothing", 0, screen.scrollbackSize());
        write(CSI + "2;1H" + ESC + "M");
        assertEquals("top||b|bottom", rows());
        write(CSI + "S");
        assertEquals("top|b||bottom", rows());
        write(CSI + "T");
        assertEquals("top||b|bottom", rows());

        // In origin mode the first row is the first of the region, and the cursor stays in it.
        write(CSI + "?6h");
        assertCursor(1, 0);
        write(CSI + "9;2H");
        assertCursor(2, 1);
        write(CSI + "?6l" + CSI + "r" + CSI + "4;1H" + "\n");
        assertEquals("|b|bottom|", rows());
        assertEquals(1, screen.scrollbackSize());
    }

    @Test
    public void theAlternateScreenIsApartAndTheMainOneComesBackAsItWas() {
        write("shell$ vi" + CSI + "?1049h");
        assertTrue(screen.isAlternate());
        assertEquals("|||", rows());
        write(CSI + "H" + "~\r\n~\r\n~\r\n~\r\n~");
        assertEquals("~|~|~|~", rows());
        assertEquals("the alternate screen keeps nothing", 0, screen.scrollbackSize());
        write(CSI + "?1049l");
        assertFalse(screen.isAlternate());
        assertEquals("shell$ vi|||", rows());
        assertCursor(0, 9);
        // Shown again, it is blank again.
        write(CSI + "?1049h");
        assertEquals("|||", rows());
        write(CSI + "?1049l");
    }

    @Test
    public void textHasTheColoursAndAttributesSet() {
        write(CSI + "1;31;44m" + "a" + CSI + "0;4;92m" + "b" + CSI + "38;5;208;48;2;1;2;3m" + "c" + CSI + "m" + "d");
        TerminalLine line = screen.line(0);
        assertEquals(CellStyle.indexed(1), line.foreground(0));
        assertEquals(CellStyle.indexed(4), line.background(0));
        assertEquals(CellStyle.BOLD, line.attributes(0));
        assertEquals(CellStyle.indexed(10), line.foreground(1));
        assertEquals(CellStyle.DEFAULT_COLOR, line.background(1));
        assertEquals(CellStyle.UNDERLINE, line.attributes(1));
        assertEquals(CellStyle.indexed(208), line.foreground(2));
        assertEquals(CellStyle.rgb(1, 2, 3), line.background(2));
        assertEquals(0x010203, CellStyle.rgb(line.background(2)));
        assertEquals(CellStyle.DEFAULT_COLOR, line.foreground(3));
        assertEquals(0, line.attributes(3));

        // With colons, as the standard writes them: with a colour space, and without.
        write(CSI + "38:2::10:20:30m" + "e" + CSI + "38:2:40:50:60;7m" + "f" + CSI + "38:5:99m" + "g" + CSI + "4:3;27m" + "h" + CSI + "4:0m" + "i");
        assertEquals(CellStyle.rgb(10, 20, 30), line.foreground(4));
        assertEquals(CellStyle.rgb(40, 50, 60), line.foreground(5));
        assertEquals(CellStyle.INVERSE, line.attributes(5));
        assertEquals(CellStyle.indexed(99), line.foreground(6));
        assertEquals(CellStyle.UNDERLINE, line.attributes(7));
        assertEquals(0, line.attributes(8));
        // Each attribute is taken off by its own sequence.
        write(CSI + "0;1;2;3;4;5;7;8;9m" + CSI + "22;23;24;25;27;28;29m" + "j");
        assertEquals(0, line.attributes(9));
    }

    @Test
    public void whatIsErasedTakesTheBackgroundSet() {
        write("abc" + CSI + "41m" + CSI + "1;2H" + CSI + "K" + "\r\n\n\n\n");
        assertEquals(CellStyle.DEFAULT_COLOR, screen.scrollback().get(0).background(0));
        assertEquals(CellStyle.indexed(1), screen.scrollback().get(0).background(5));
        assertEquals("the line that came in at the bottom", CellStyle.indexed(1), screen.line(3).background(0));
    }

    @Test
    public void aWideCharacterTakesTwoCellsAndAMarkNone() {
        write("a\u4E2Db");
        TerminalLine line = screen.line(0);
        assertEquals("a\u4E2Db", line.text());
        assertTrue((line.attributes(1) & CellStyle.WIDE) != 0);
        assertTrue((line.attributes(2) & CellStyle.WIDE_REST) != 0);
        assertEquals('b', line.codePoint(3));
        assertCursor(0, 4);
        // Written over half of it, the whole of it goes.
        write(CSI + "1;3H" + "X");
        assertEquals("a Xb", line.text());

        // One that does not fit at the end of the line goes to the next.
        write(CSI + "1;10H" + "\uD83D\uDE00");
        assertEquals("a Xb", line.text());
        assertEquals("\uD83D\uDE00", screen.line(1).text());
        assertTrue(line.isWrapped());

        // A mark combines with the character before it, also the one in the last column.
        write(CSI + "3;1H" + "e\u0301x" + CSI + "3;10H" + "o\u0308");
        assertEquals("e\u0301", screen.line(2).text(0));
        assertEquals('x', screen.line(2).codePoint(1));
        assertEquals("o\u0308", screen.line(2).text(9));
        assertCursor(2, 9);
    }

    @Test
    public void theLineDrawingCharactersAreDrawnWhileTheirSetIsOn() {
        write(ESC + "(0" + "lqk" + ESC + "(B" + "lqk");
        assertEquals("\u250C\u2500\u2510lqk|||", rows());
        // The second set, shifted to and back.
        write("\r\n" + ESC + ")0" + "x" + "\u000E" + "x" + "\u000F" + "x");
        assertEquals("x\u2502x", screen.line(1).text());
    }

    @Test
    public void tabStopsAreSetAndCleared() {
        size(30, 2);
        write("\t");
        assertCursor(0, 8);
        write(CSI + "1;4H" + ESC + "H" + "\r\t");
        assertCursor(0, 3);
        write("\t\t");
        assertCursor(0, 16);
        write(CSI + "Z");
        assertCursor(0, 8);
        write(CSI + "g" + "\r\t\t");
        assertCursor(0, 16);
        write(CSI + "3g" + "\r\t");
        assertCursor(0, 29);
        write("\r" + CSI + "2I");
        assertCursor(0, 29);
    }

    @Test
    public void theTerminalAnswersWhatItIsAsked() {
        write(CSI + "3;5H" + CSI + "6n" + CSI + "5n" + CSI + "c" + CSI + ">c");
        assertEquals(List.of(CSI + "3;5R", CSI + "0n", CSI + "?62;22c", CSI + ">1;0;0c"), replies);
    }

    @Test
    public void theModesAProgramSetsAreKnown() {
        assertTrue(screen.isCursorVisible());
        write(CSI + "?25l" + CSI + "?1h" + CSI + "?2004h" + ESC + "=" + CSI + "?5h" + CSI + "20h" + CSI + "4 q");
        assertFalse(screen.isCursorVisible());
        assertTrue(screen.isApplicationCursorKeys());
        assertTrue(screen.isBracketedPaste());
        assertTrue(screen.isApplicationKeypad());
        assertTrue(screen.isReverseVideo());
        assertTrue(screen.isNewLineMode());
        assertEquals(4, screen.cursorShape());
        // In new line mode a line feed is a new line.
        write("ab\ncd");
        assertEquals("ab|cd||", rows());
        // Several modes in one sequence.
        write(CSI + "?1;2004;5l" + CSI + "?25h" + ESC + ">" + CSI + "20l");
        assertTrue(screen.isCursorVisible());
        assertFalse(screen.isApplicationCursorKeys());
        assertFalse(screen.isBracketedPaste());
        assertFalse(screen.isApplicationKeypad());
        assertFalse(screen.isReverseVideo());
        assertFalse(screen.isNewLineMode());
    }

    @Test
    public void theTitleAndTheLinksOfAProgramAreKept() {
        write(ESC + "]0;my title\u0007" + "a");
        assertEquals("my title", screen.title());
        write(ESC + "]2;other" + ESC + "\\" + "b");
        assertEquals("other", screen.title());
        assertEquals("ab|||", rows());

        write(ESC + "]8;;https://example.org/x\u0007" + "link" + ESC + "]8;;\u0007" + "!");
        TerminalLine line = screen.line(0);
        assertEquals(0, line.link(1));
        assertEquals("https://example.org/x", screen.link(line.link(2)));
        assertEquals("https://example.org/x", screen.link(line.link(5)));
        assertEquals(0, line.link(6));
        assertNull(screen.link(0));
        // A command that is not known, and one that is not ended before another sequence.
        write(ESC + "]52;c;AAAA\u0007" + ESC + "]0;cut" + CSI + "2J");
        assertEquals("|||", rows());
    }

    @Test
    public void aSequenceMayComeInPiecesAndOneThatIsNotKnownDoesNothing() {
        write(ESC);
        write("[");
        write("3");
        write("1");
        write("m");
        write("r");
        assertEquals(CellStyle.indexed(1), screen.line(0).foreground(0));
        // A character of two halves, each in its own piece.
        write("\uD83D");
        write("\uDE00");
        assertEquals("r\uD83D\uDE00", screen.line(0).text());

        // Not known, malformed, private, a device string: none shows, none breaks what follows.
        write(CSI + "99z" + CSI + "?9999h" + CSI + "1;2$y" + CSI + ">0;1;2q" + CSI + "<0;1;1M"
                + ESC + "P1$r0m" + ESC + "\\" + ESC + "_private" + ESC + "\\" + ESC + "#3" + ESC + "%G" + "ok");
        assertEquals("r\uD83D\uDE00ok", screen.line(0).text());
        // A control character inside a sequence acts, and the sequence goes on; a cancel ends it.
        write("\r\n" + CSI + "3\b1m" + CSI + "5\u0018X");
        assertEquals("X", screen.line(1).text());
        // More parameters than are kept do not break the sequence.
        write(CSI + "1;".repeat(100) + "4mY");
        assertEquals("XY", screen.line(1).text());
    }

    @Test
    public void theTerminalIsResetWhollyOrBackToItsDefaults() {
        write("text" + CSI + "31;1m" + CSI + "2;3r" + CSI + "?6h" + CSI + "?25l" + CSI + "4h" + CSI + "!p");
        assertEquals("a soft reset keeps what is shown", "text|||", rows());
        assertTrue(screen.isCursorVisible());
        write(CSI + "4;1H" + "\n" + "x");
        assertEquals("the region is the whole screen again", 1, screen.scrollbackSize());
        assertEquals(CellStyle.DEFAULT_COLOR, screen.line(3).foreground(0));

        write(CSI + "?1049h" + ESC + "]0;t\u0007" + ESC + "c");
        assertFalse(screen.isAlternate());
        assertEquals("|||", rows());
        assertEquals(0, screen.scrollbackSize());
        assertCursor(0, 0);
    }

    @Test
    public void theAlignmentPatternFillsTheScreenAndACharacterIsRepeated() {
        write(ESC + "#8");
        assertEquals("EEEEEEEEEE|EEEEEEEEEE|EEEEEEEEEE|EEEEEEEEEE", rows());
        assertCursor(0, 0);
        write(CSI + "2J" + "ab" + CSI + "3b");
        assertEquals("abbbb|||", rows());
    }

    @Test
    public void aBellRings() {
        int[] rung = {0};
        terminal.setBell(() -> rung[0]++);
        write("a\u0007b\u0007");
        assertEquals(2, rung[0]);
        assertEquals("ab|||", rows());
    }

    @Test
    public void aResizedScreenKeepsItsTextAndGivesLinesToTheScrollbackAndTakesThemBack() {
        write("one\r\ntwo\r\nthree\r\nfour");
        // Narrower and shorter: a long line goes on in the next, the line of the cursor is cut, and the top ones scroll off.
        screen.resize(3, 2);
        assertEquals("ee|fou", rows());
        assertEquals(3, screen.scrollbackSize());
        assertTrue(screen.scrollbackLine(2).isWrapped());
        assertCursor(1, 2);
        // Wider and taller: the long line is whole again and they come back, as wide as the screen now is.
        screen.resize(6, 5);
        assertEquals("one|two|three|fou|", rows());
        assertEquals(0, screen.scrollbackSize());
        assertFalse(screen.line(2).isWrapped());
        assertCursor(3, 2);
        assertEquals(6, screen.line(0).columns());
        // Shorter, with blank lines below the cursor: those go first.
        screen.resize(6, 4);
        assertEquals("one|two|three|fou", rows());
        assertEquals(0, screen.scrollbackSize());
        // The region is the whole screen, and the new columns have their tab stops.
        size(4, 2);
        screen.resize(20, 2);
        write("\t\t");
        assertCursor(0, 16);
    }

    /** Narrowed and widened again, a terminal shows what it showed: nothing is cut for good. */
    @Test
    public void anotherWidthWrapsTheTextAnewWithItsColours() {
        size(20, 4);
        write("short\r\n" + CSI + "31m" + "0123456789abcdefghij" + CSI + "0m" + "KLMNO\r\n$ ls");
        assertEquals("short|0123456789abcdefghij|KLMNO|$ ls", rows());
        assertTrue("a line as long as the terminal is wide goes on in the next", screen.line(1).isWrapped());
        screen.resize(8, 4);
        // Six lines now: the last four are the screen, the cursor where it was in its line.
        assertEquals("89abcdef|ghijKLMN|O|$ ls", rows());
        assertEquals(List.of("short", "01234567"), screen.scrollback().stream().map(TerminalLine::text).toList());
        assertCursor(3, 4);
        assertEquals("the colour goes with its text", CellStyle.indexed(1), screen.line(0).foreground(0));
        assertEquals(CellStyle.indexed(1), screen.line(1).foreground(3));
        assertEquals(CellStyle.DEFAULT_COLOR, screen.line(1).foreground(4));
        screen.resize(20, 4);
        assertEquals("short|0123456789abcdefghij|KLMNO|$ ls", rows());
        assertEquals(0, screen.scrollbackSize());
        assertCursor(3, 4);
        // Wide enough for the long line: it is one line, and no longer goes on.
        screen.resize(30, 4);
        assertEquals("short|0123456789abcdefghijKLMNO|$ ls|", rows());
        assertFalse(screen.line(1).isWrapped());
        assertCursor(2, 4);
        // What is typed next is where the cursor is.
        write("h");
        assertEquals("$ lsh", screen.line(2).text());
    }

    @Test
    public void aWideCharacterIsNotCutByTheNewWidth() {
        size(10, 3);
        write("ab\u4E2D\u6587cd\r\n$");
        screen.resize(3, 3);
        // The wide character that does not fit at the end of a line starts the next.
        assertEquals("\u6587c|d|$", rows());
        assertEquals(List.of("ab", "\u4E2D"), screen.scrollback().stream().map(TerminalLine::text).toList());
        screen.resize(10, 3);
        assertEquals("ab\u4E2D\u6587cd|$|", rows());
        assertCursor(1, 1);
    }

    /**
     * The line of the cursor keeps its rows: a shell draws its prompt again at the new size from
     * as many rows up as the prompt had, and would erase what is above it were they fewer.
     */
    @Test
    public void theLineOfTheCursorIsCutOrWidenedAndNotWrappedAnew() {
        size(8, 4);
        write("output\r\nprompt-that-is-long");
        assertEquals("output|prompt-t|hat-is-l|ong", rows());
        assertCursor(3, 3);
        screen.resize(30, 4);
        // Three rows still, as the shell left them.
        assertEquals("output|prompt-t|hat-is-l|ong", rows());
        assertCursor(3, 3);
        // The shell goes up to where its prompt began, erases from there and draws it again.
        write(CSI + "2A\r" + CSI + "J" + "prompt-that-is-long");
        assertEquals("output|prompt-that-is-long||", rows());
        // Narrower: the prompt is cut in its row, and the shell draws it again from there.
        screen.resize(10, 4);
        assertEquals("output|prompt-tha||", rows());
        assertCursor(1, 9);
    }

    @Test
    public void aScreenIsResizedWhileTheAlternateOneIsShown() {
        write("main\r\nline" + CSI + "?1049h" + CSI + "H" + "alt1\r\nalt2\r\nalt3\r\nalt4");
        screen.resize(6, 2);
        assertEquals("alt1|alt2", rows());
        write(CSI + "?1049l");
        assertEquals("main|line", rows());
        assertCursor(1, 4);
    }

    @Test
    public void theWidthOfACharacterIsWhatProgramsExpect() {
        assertEquals(1, CharWidth.of('a'));
        assertEquals(1, CharWidth.of(0xE9));
        assertEquals(1, CharWidth.of(0x2500));
        assertEquals(2, CharWidth.of(0x4E2D));
        assertEquals(2, CharWidth.of(0xAC00));
        assertEquals(2, CharWidth.of(0xFF21));
        assertEquals(2, CharWidth.of(0x1F600));
        assertEquals(0, CharWidth.of(0x0301));
        assertEquals(0, CharWidth.of(0x200D));
        assertEquals(0, CharWidth.of(0xFE0F));
    }

    @Test
    public void aProgramAsksForTheMouseTheFocusAndTheWheel() {
        assertEquals(0, screen.mouseTracking());
        assertTrue("the wheel is arrows on the alternate screen unless the program says otherwise", screen.isAlternateScroll());
        write(CSI + "?1000h" + CSI + "?1006h" + CSI + "?1004h" + CSI + "?1007l");
        assertEquals(1000, screen.mouseTracking());
        assertTrue(screen.isMouseSgr());
        assertTrue(screen.isFocusReports());
        assertFalse(screen.isAlternateScroll());
        // Several at once, as programs ask; the last of the tracking modes is the one.
        write(CSI + "?1002;1003h");
        assertEquals(1003, screen.mouseTracking());
        write(CSI + "?1003l");
        assertEquals(0, screen.mouseTracking());
        write(CSI + "?9h");
        assertEquals(9, screen.mouseTracking());
        // A full reset takes them all back.
        write("\u001Bc");
        assertEquals(0, screen.mouseTracking());
        assertFalse(screen.isMouseSgr());
        assertFalse(screen.isFocusReports());
        assertTrue(screen.isAlternateScroll());
    }

    @Test
    public void aShellSaysWhichFolderItIsIn() {
        assertEquals("", screen.workingDirectory());
        write("\u001B]7;file://host/home/duke/my%20src\u0007");
        assertEquals("file://host/home/duke/my%20src", screen.workingDirectory());
        // As a shell of Windows says it, in quotes or not.
        write("\u001B]9;9;\"C:\\Users\\duke\\my src\"\u001B\\");
        assertEquals("C:\\Users\\duke\\my src", screen.workingDirectory());
        write("\u001B]9;9;D:\\work\u001B\\");
        assertEquals("D:\\work", screen.workingDirectory());
        // Another of the commands numbered 9 is not one.
        write("\u001B]9;4;1;50\u001B\\");
        assertEquals("D:\\work", screen.workingDirectory());
    }

    @Test
    public void onlyTheCharacterJustWrittenIsRepeated() {
        write("a" + CSI + "2b");
        assertEquals("aaa|||", rows());
        // A second time there is nothing just written; nor after the cursor moved, whatever is beside it.
        write(CSI + "3b");
        assertEquals("aaa|||", rows());
        write("\r\nxy" + CSI + "1D" + CSI + "4b");
        assertEquals("aaa|xy||", rows());
        write("\r\nz" + CSI + "31m" + CSI + "2b");
        assertEquals("aaa|xy|z|", rows());
        // In the special graphics too: the line, and not the letter that stands for it.
        write("\r\n" + ESC + "(0q" + CSI + "2b" + ESC + "(B");
        assertEquals("aaa|xy|z|\u2500\u2500\u2500", rows());
    }

    @Test
    public void theCursorIsReportedAsAProgramNamesItsRows() {
        size(10, 6);
        write(CSI + "2;5r" + CSI + "?6h" + CSI + "3;4H" + CSI + "6n");
        assertCursor(3, 3);
        assertEquals(List.of(CSI + "3;4R"), replies);
        replies.clear();
        write(CSI + "?6l" + CSI + "4;4H" + CSI + "6n");
        assertEquals(List.of(CSI + "4;4R"), replies);
    }

    @Test
    public void aSwitchOfColumnsClearsTheScreenOnceItIsAllowed() {
        write("ab\r\ncd" + CSI + "2;3r" + CSI + "?3h");
        assertEquals("the width is not switched without leave", "ab|cd||", rows());
        write(CSI + "?40h" + CSI + "2;2H" + CSI + "?3l");
        assertEquals("|||", rows());
        assertCursor(0, 0);
        assertEquals("the width stays", 10, screen.columns());
        // The scrolling region is the whole screen again: a line feed at its old end does not scroll.
        write("x" + CSI + "3;1H" + "\ny");
        assertEquals("x|||y", rows());
        // A full reset takes the leave back.
        write(ESC + "c" + "ab" + CSI + "?3h");
        assertEquals("ab|||", rows());
    }

    @Test
    public void theScreenMovesLeftAndRight() {
        write("abcdef\r\n123456" + CSI + "2 @");
        assertEquals("cdef|3456||", rows());
        write(CSI + "3 A");
        assertEquals("   cdef|   3456||", rows());
        // Only the lines of the scrolling region.
        write(CSI + "2;3r" + CSI + " @");
        assertEquals("   cdef|  3456||", rows());
    }

    @Test
    public void theTerminalSaysHowLargeItIsInCharacters() {
        write(CSI + "18t");
        assertEquals(List.of(CSI + "8;4;10t"), replies);
        replies.clear();
        // Where its window is and what it is called are not told: a program could have its name typed back to it.
        write(CSI + "11t" + CSI + "13t" + CSI + "21t");
        assertEquals(List.of(), replies);
    }

    @Test
    public void theSpecialGraphicsHaveABlankBeforeTheirFirst() {
        write(ESC + "(0" + "a_`" + ESC + "(B" + "_");
        assertEquals("\u2592 \u25C6_|||", rows());
    }
}
