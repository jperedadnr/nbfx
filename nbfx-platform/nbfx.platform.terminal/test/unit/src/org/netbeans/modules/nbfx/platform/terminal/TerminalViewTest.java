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
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import org.junit.After;
import org.junit.Test;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/** The view of a terminal: its size in cells, what it draws, what its keys send, its selection and its scrollback. */
public class TerminalViewTest {

    private static final String ESC = "\u001B";
    /** Two of the colours of the default theme, as its style sheet has them. */
    private static final String RED = "#C62828";
    private static final String BRIGHT_GREEN = "#1E8540";
    private static final boolean MAC = System.getProperty("os.name").toLowerCase().contains("mac");

    /** A connection that keeps what it is asked. */
    private static final class Connected implements TerminalSession.Connection {

        final List<String> asked = new ArrayList<>();

        @Override
        public synchronized void write(String text) {
            asked.add("write " + text);
        }

        @Override
        public synchronized void resize(int columns, int rows) {
            asked.add("resize " + columns + "x" + rows);
        }

        @Override
        public void close() {
        }

        synchronized List<String> asked() {
            return List.copyOf(asked);
        }
    }

    private TerminalView view;
    private TerminalSession session;
    private final Connected connected = new Connected();

    @After
    public void hide() throws InterruptedException {
        JavaFxTestSupport.hideWindows();
    }

    /** Shows a view of a session of 80 by 24 in a window that fits {@code columns} by {@code rows} cells, and a bit. */
    private void show(int columns, int rows) throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            view = new TerminalView();
            session = new TerminalSession(80, 24, 100);
            session.attach(connected);
            view.setSession(session);
            Stage stage = new Stage();
            stage.setScene(new Scene(view, columns * view.cellWidth() + 20 + view.cellWidth() / 2,
                    rows * view.cellHeight() + view.cellHeight() / 2));
            stage.show();
            view.requestFocus();
        });
        JavaFxTestSupport.flush();
        JavaFxTestSupport.onFx(() -> {
            view.applyCss();
            view.layout();
            view.drawNow();
        });
    }

    private static KeyEvent pressed(KeyCode code, boolean shift, boolean control, boolean alt, boolean meta) {
        return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, control, alt, meta);
    }

    private static KeyEvent typed(String character) {
        return new KeyEvent(KeyEvent.KEY_TYPED, character, "", KeyCode.UNDEFINED, false, false, false, false);
    }

    @Test
    public void theTerminalIsAsManyCellsAsFitInTheView() throws Exception {
        show(40, 10);
        int[] size = session.read(screen -> new int[] {screen.columns(), screen.rows()});
        assertEquals(10, size[1]);
        // The scroll bar takes its width of the columns.
        assertTrue("columns: " + size[0], size[0] <= 41 && size[0] >= 38);
        assertEquals(List.of("resize " + size[0] + "x10"), connected.asked());
    }

    @Test
    public void whatIsOnTheScreenIsDrawnInItsColours() throws Exception {
        show(40, 10);
        Color[] colors = JavaFxTestSupport.onFx(() -> {
            session.output(ESC + "[48;2;10;200;30m" + "    " + ESC + "[0m" + "\r\n" + ESC + "[38;2;200;10;30m" + "\u2588\u2588");
            view.drawNow();
            WritableImage image = view.snapshot(null, null);
            double w = view.cellWidth();
            double h = view.cellHeight();
            return new Color[] {
                image.getPixelReader().getColor((int) (2 * w), (int) (h / 2)),
                image.getPixelReader().getColor((int) (w), (int) (h + h / 2)),
                image.getPixelReader().getColor((int) (10 * w), (int) (5 * h)),
            };
        });
        assertEquals("a background of red, green and blue", Color.rgb(10, 200, 30), colors[0]);
        // A glyph is drawn smoothed: its colour within a little.
        Color block = colors[1];
        assertTrue("a full block in a foreground of red, green and blue: " + block,
                Math.abs(block.getRed() - 200 / 255.0) < 0.05 && Math.abs(block.getGreen() - 10 / 255.0) < 0.05
                        && Math.abs(block.getBlue() - 30 / 255.0) < 0.05);
        assertEquals("the background of the terminal is the editor's, of the theme", Color.WHITE, colors[2]);
    }

    /** The named colours are the theme's, the ones the Output window draws with, and not those of xterm. */
    @Test
    public void theNamedColoursAreThoseOfTheTheme() throws Exception {
        show(40, 10);
        Color[] colors = JavaFxTestSupport.onFx(() -> {
            session.output(ESC + "[41m" + "    " + ESC + "[0m" + "\r\n" + ESC + "[102m" + "    " + ESC + "[0m");
            view.drawNow();
            WritableImage image = view.snapshot(null, null);
            double w = view.cellWidth();
            double h = view.cellHeight();
            return new Color[] {
                image.getPixelReader().getColor((int) (2 * w), (int) (h / 2)),
                image.getPixelReader().getColor((int) (2 * w), (int) (h + h / 2)),
            };
        });
        assertEquals("red", Color.web(RED), colors[0]);
        assertEquals("bright green", Color.web(BRIGHT_GREEN), colors[1]);
    }

    /** The font and the colours are those of the settings, and follow them: another font, other columns and rows. */
    @Test
    public void theViewFollowsTheFontAndTheColoursOfItsSettings() throws Exception {
        TerminalSettings settings = new TerminalSettings();
        JavaFxTestSupport.onFx(() -> {
            view = new TerminalView(settings);
            session = new TerminalSession(80, 24, 100);
            session.attach(connected);
            view.setSession(session);
            Stage stage = new Stage();
            stage.setScene(new Scene(view, 600, 300));
            stage.show();
        });
        JavaFxTestSupport.flush();
        Object[] found = JavaFxTestSupport.onFx(() -> {
            view.applyCss();
            view.layout();
            int rows = session.read(TerminalScreen::rows);
            double height = view.cellHeight();
            settings.fontSizeProperty().set(26);
            view.layout();
            settings.setColours(java.util.Map.of(TerminalSettings.BACKGROUND, Color.rgb(1, 2, 60),
                    TerminalSettings.FOREGROUND, Color.rgb(250, 240, 10)));
            session.output("\u2588\u2588");
            view.drawNow();
            WritableImage image = view.snapshot(null, null);
            return new Object[] {rows, height, session.read(TerminalScreen::rows), view.cellHeight(),
                image.getPixelReader().getColor(300, 200),
                image.getPixelReader().getColor((int) view.cellWidth(), (int) (view.cellHeight() / 2))};
        });
        assertTrue("a larger font, a higher cell", (double) found[3] > (double) found[1]);
        assertTrue("and fewer rows in the same room: " + found[2] + " < " + found[0], (int) found[2] < (int) found[0]);
        assertEquals("the background picked", Color.rgb(1, 2, 60), found[4]);
        Color text = (Color) found[5];
        assertTrue("the text in the colour picked: " + text, text.getRed() > 0.9 && text.getBlue() < 0.15);
    }

    @Test
    public void theKeysPressedAndTheCharactersTypedAreSent() throws Exception {
        show(40, 10);
        JavaFxTestSupport.onFx(() -> {
            connected.asked.clear();
            view.fireEvent(typed("l"));
            view.fireEvent(typed("s"));
            view.fireEvent(pressed(KeyCode.ENTER, false, false, false, false));
            // Enter also types a carriage return, which its key sent already.
            view.fireEvent(typed("\r"));
            view.fireEvent(pressed(KeyCode.UP, false, false, false, false));
            view.fireEvent(pressed(KeyCode.C, false, true, false, false));
            view.fireEvent(pressed(KeyCode.TAB, false, false, false, false));
            // The program asks for the arrows as an application reads them.
            session.output(ESC + "[?1h");
            view.fireEvent(pressed(KeyCode.UP, false, false, false, false));
        });
        assertEquals(List.of("write l", "write s", "write \r", "write " + ESC + "[A", "write \u0003", "write \t",
                "write " + ESC + "OA"), connected.asked());
    }

    @Test
    public void onceTheSessionEndedEnterStartsAgainAndNothingElseIsSent() throws Exception {
        show(40, 10);
        int[] started = {0};
        JavaFxTestSupport.onFx(() -> {
            connected.asked.clear();
            view.setOnEnterWhenEnded(() -> started[0]++);
            view.fireEvent(pressed(KeyCode.ENTER, false, false, false, false));
            assertEquals("running: Enter is a key like any other", 0, started[0]);
            session.ended("[ended]");
            view.fireEvent(typed("x"));
            view.fireEvent(pressed(KeyCode.UP, false, false, false, false));
            view.fireEvent(pressed(KeyCode.ENTER, false, false, false, false));
            view.drawNow();
        });
        assertEquals(1, started[0]);
        assertEquals(List.of("write \r"), connected.asked());
    }

    @Test
    public void theSelectionIsCopiedAndTheClipboardPasted() throws Exception {
        show(20, 4);
        String[] texts = JavaFxTestSupport.onFx(() -> {
            int columns = session.read(TerminalScreen::columns);
            session.output("first line\r\nsecond   \r\n" + "x".repeat(columns) + "yz\r\nlast");
            String[] found = new String[4];
            found[0] = view.selectedText();
            // From the middle of a line to the middle of the next: the blanks at the end of a line are not text.
            view.select(0, 6, 1, 3);
            found[1] = view.selectedText();
            // A line that goes on in the next is one line.
            view.select(1, 0, 4, 2);
            found[2] = view.selectedText();
            view.copy();
            found[3] = Clipboard.getSystemClipboard().getString();
            view.drawNow();

            connected.asked.clear();
            ClipboardContent content = new ClipboardContent();
            content.putString("echo one\necho two");
            Clipboard.getSystemClipboard().setContent(content);
            view.paste();
            return found;
        });
        assertEquals("", texts[0]);
        assertEquals("line\nsec", texts[1]);
        assertEquals("second\n" + "x".repeat(session.read(TerminalScreen::columns)) + "yz\nla", texts[2]);
        assertEquals(texts[2], texts[3]);
        assertEquals(List.of("write echo one\recho two"), connected.asked());
        assertEquals("pasting ends the selection", "", JavaFxTestSupport.onFx(() -> view.selectedText()));
    }

    @Test
    public void theViewScrollsBackOverWhatScrolledOffAndTypingBringsItToTheBottom() throws Exception {
        show(20, 4);
        Color[] marks = JavaFxTestSupport.onFx(() -> {
            // The first line has a mark in a colour of its own, which scrolls off.
            StringBuilder output = new StringBuilder(ESC + "[48;2;1;2;3m" + "  " + ESC + "[0m");
            for (int i = 0; i < 10; i++) {
                output.append("\r\nline ").append(i);
            }
            assertEquals("with nothing scrolled off, the text begins at the top", 0, view.gridTop(), 0);
            session.output(output.toString());
            view.drawNow();
            // The rows stand on the bottom of the view: the half row of room is above them.
            double top = view.gridTop();
            assertEquals(view.getHeight() - 4 * view.cellHeight(), top, 1);
            assertTrue(top > 2);
            Color atBottom = view.snapshot(null, null).getPixelReader().getColor(2, (int) top + 2);
            view.scrollBack(1000);
            view.drawNow();
            Color atTop = view.snapshot(null, null).getPixelReader().getColor(2, (int) top + 2);
            assertEquals("no further back than what is kept", 7, view.scrolledBack());
            // A line further, the end of the marked line is in the room above the first row.
            view.scrollBack(-1);
            view.drawNow();
            assertEquals(Color.rgb(1, 2, 3), view.snapshot(null, null).getPixelReader().getColor(2, (int) top - 2));
            assertNotEquals(Color.rgb(1, 2, 3), view.snapshot(null, null).getPixelReader().getColor(2, (int) top + 2));
            view.scrollBack(1);
            view.fireEvent(typed("x"));
            view.drawNow();
            return new Color[] {atBottom, atTop};
        });
        assertNotEquals(Color.rgb(1, 2, 3), marks[0]);
        assertEquals(Color.rgb(1, 2, 3), marks[1]);
        assertEquals(0, (int) JavaFxTestSupport.onFx(() -> view.scrolledBack()));
        // The alternate screen has nothing to scroll back over.
        JavaFxTestSupport.onFx(() -> {
            session.output(ESC + "[?1049h");
            view.scrollBack(5);
            view.drawNow();
        });
        assertEquals(0, (int) JavaFxTestSupport.onFx(() -> view.scrolledBack()));
        assertFalse(session.isEnded());
    }

    /** The find bar: what is typed is marked wherever it is, also in what scrolled off, and the keys go from one to the next. */
    @Test
    public void whatIsTypedInTheFindBarIsFoundMarkedAndGoneTo() throws Exception {
        show(20, 4);
        JavaFxTestSupport.onFx(() -> {
            StringBuilder output = new StringBuilder("An Error first");
            for (int i = 0; i < 8; i++) {
                output.append("\r\nline ").append(i);
            }
            // The last one goes on in the next line: found as one.
            output.append("\r\nthis is long text error");
            session.output(output.toString());
            view.drawNow();
            view.fireEvent(pressed(KeyCode.F, !MAC, !MAC, false, MAC));
            assertTrue(view.findBar().isVisible());
            view.layout();
            assertTrue("the bar is under the terminal", view.findBar().getHeight() > 0);
            view.findBar().field().setText("error");
            assertEquals(2, view.matches().size());
            assertEquals(new TerminalView.Match(0, 3, 0, 8), view.matches().get(0));
            // The window fits twenty columns and a bit: the word begins at the end of one line and ends in the next.
            int columns = session.read(TerminalScreen::columns);
            assertTrue(columns > 18 && columns < 23);
            assertEquals("across the end of a line", new TerminalView.Match(9, 18, 10, 23 - columns), view.matches().get(1));
            // From the top of what is shown: the one at the bottom, selected for Copy.
            assertEquals("error", view.selectedText());
            assertEquals("2 of 2 matches", view.findBar().counterText());
            assertEquals(0, view.scrolledBack());
            // The next is the first, which scrolled off: the view goes back to it.
            view.findBar().field().fireEvent(pressed(KeyCode.ENTER, false, false, false, false));
            assertEquals("Error", view.selectedText());
            assertEquals("1 of 2 matches", view.findBar().counterText());
            assertTrue(view.scrolledBack() > 0);
            view.findBar().field().fireEvent(pressed(KeyCode.ENTER, true, false, false, false));
            assertEquals("2 of 2 matches", view.findBar().counterText());
            // As it is typed, capitals and all.
            view.findBar().matchCaseToggle().setSelected(true);
            assertEquals(1, view.matches().size());
            view.findBar().field().setText("Errors");
            assertEquals("No matches", view.findBar().counterText());
            // What the program writes next is looked in too.
            view.findBar().matchCaseToggle().setSelected(false);
            view.findBar().field().setText("line 7");
            assertEquals(1, view.matches().size());
            session.output("\r\nLINE 7 again");
            view.drawNow();
            assertEquals(2, view.matches().size());
            // The match is drawn in the colour of what is found.
            view.findBar().field().setText("again");
            view.drawNow();
        });
        JavaFxTestSupport.flush();
        JavaFxTestSupport.onFx(() -> {
            // What is typed in the bar is not for the program.
            List<String> before = connected.asked();
            view.findBar().field().fireEvent(typed("x"));
            view.findBar().field().fireEvent(pressed(KeyCode.LEFT, false, false, false, false));
            assertEquals(before, connected.asked());
            // Escape closes the bar: no marks, and the keyboard is the terminal's.
            view.findBar().field().fireEvent(pressed(KeyCode.ESCAPE, false, false, false, false));
            assertFalse(view.findBar().isVisible());
            assertTrue(view.matches().isEmpty());
            assertTrue(view.isFocused());
        });
    }

    @Test
    public void aTitleGivenToTheTerminalReplacesTheOneOfItsProgram() throws Exception {
        show(20, 4);
        JavaFxTestSupport.onFx(() -> {
            session.output(ESC + "]0;vim" + "\u0007");
            view.drawNow();
            assertEquals("vim", view.titleProperty().get());
            view.setTitle("  build  ");
            assertEquals("build", view.titleProperty().get());
            session.output(ESC + "]0;top" + "\u0007");
            view.drawNow();
            assertEquals("the program does not rename it", "build", view.titleProperty().get());
            view.setTitle(" ");
            assertEquals("top", view.titleProperty().get());
        });
    }

    private MouseEvent mouse(javafx.event.EventType<MouseEvent> type, double x, double y, int clicks) {
        return new MouseEvent(type, x, y, x, y, MouseButton.PRIMARY, clicks, false, false, false, false,
                true, false, false, false, false, false, null);
    }

    @Test
    public void twoClicksSelectAWordThreeALineAndTheKeyAllOfIt() throws Exception {
        show(20, 4);
        JavaFxTestSupport.onFx(() -> {
            session.output("old line\r\nopen ~/src/Main.java (now)\r\nlast");
            view.drawNow();
            int columns = session.read(TerminalScreen::columns);
            double w = view.cellWidth();
            double h = view.cellHeight();
            // The second line of the screen, in a word that is a path.
            view.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, 8.5 * w, 1.5 * h, 2));
            assertEquals("~/src/Main.java", view.selectedText());
            // A hand that moves between the clicks leaves the word selected.
            view.fireEvent(mouse(MouseEvent.MOUSE_DRAGGED, 9.5 * w, 1.5 * h, 2));
            assertEquals("~/src/Main.java", view.selectedText());
            view.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, 4.5 * w, 1.5 * h, 2));
            assertEquals("a blank selects nothing", "", view.selectedText());
            // Three clicks: the line, with the one it goes on in.
            view.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, 2.5 * w, 1.5 * h, 3));
            assertEquals("open ~/src/Main.java (now)", view.selectedText());
            view.fireEvent(pressed(KeyCode.A, !MAC, !MAC, false, MAC));
            assertEquals("old line\nopen ~/src/Main.java (now)\nlast", view.selectedText());
            // A word cut by the end of a line is one word: its end is in the last row.
            session.output("\r\n" + " ".repeat(columns - 3) + "wrapped");
            view.drawNow();
            // The rows are at the bottom of the view once lines scrolled off: counted from where they begin.
            view.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, 1.5 * w, view.gridTop() + 3.5 * h, 2));
            assertEquals("wrapped", view.selectedText());
            // A bracket is no part of a word, and is selected alone.
            session.output("\r\n(now)");
            view.drawNow();
            view.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, 0.5 * w, view.gridTop() + 3.5 * h, 2));
            assertEquals("(", view.selectedText());
            view.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, 2.5 * w, view.gridTop() + 3.5 * h, 2));
            assertEquals("now", view.selectedText());
        });
    }

    @Test
    public void aDragPastTheTopOrTheBottomScrollsAndSelectsWhatComesIntoView() throws Exception {
        show(20, 4);
        JavaFxTestSupport.onFx(() -> {
            StringBuilder output = new StringBuilder("line 0");
            for (int i = 1; i < 10; i++) {
                output.append("\r\nline ").append(i);
            }
            session.output(output.toString());
            view.drawNow();
            double w = view.cellWidth();
            double h = view.cellHeight();
            // From the end of the last line, up and out of the view.
            view.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, 6 * w, view.gridTop() + 3.5 * h, 1));
            view.fireEvent(mouse(MouseEvent.MOUSE_DRAGGED, 0, -1, 1));
            assertEquals(0, view.scrolledBack());
            view.scrollWithTheDrag();
            assertEquals(1, view.scrolledBack());
            for (int i = 0; i < 20; i++) {
                view.scrollWithTheDrag();
            }
            assertEquals("to the oldest line and no further", 6, view.scrolledBack());
            assertTrue(view.selectedText().startsWith("line 0\nline 1\n"));
            assertTrue(view.selectedText().endsWith("line 9"));
            // Further out, more lines at a time; and back down past the bottom.
            view.fireEvent(mouse(MouseEvent.MOUSE_DRAGGED, 0, view.getHeight() + 5 * h, 1));
            view.scrollWithTheDrag();
            assertEquals(3, view.scrolledBack());
            // With the button up nothing scrolls.
            view.fireEvent(mouse(MouseEvent.MOUSE_RELEASED, 0, view.getHeight() + 5 * h, 1));
            view.scrollWithTheDrag();
            assertEquals(3, view.scrolledBack());
        });
    }

    private List<String> written() {
        return connected.asked().stream().filter(asked -> asked.startsWith("write ")).map(asked -> asked.substring(6)).toList();
    }

    /** A program that asked for the mouse is told what it does; with Shift the mouse is the terminal's. */
    @Test
    public void aProgramThatAskedForTheMouseIsToldOfItAndShiftKeepsItForTheTerminal() throws Exception {
        show(20, 4);
        JavaFxTestSupport.onFx(() -> {
            session.output("some text here" + ESC + "[?1002h" + ESC + "[?1006h");
            view.drawNow();
            double w = view.cellWidth();
            double h = view.cellHeight();
            int before = written().size();
            view.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, 5.5 * w, 1.5 * h, 1));
            view.fireEvent(mouse(MouseEvent.MOUSE_DRAGGED, 5.7 * w, 1.5 * h, 1));
            view.fireEvent(mouse(MouseEvent.MOUSE_DRAGGED, 7.5 * w, 2.5 * h, 1));
            view.fireEvent(mouse(MouseEvent.MOUSE_RELEASED, 7.5 * w, 2.5 * h, 1));
            // A move within a cell is told once: the press, one move, the release.
            assertEquals(List.of(ESC + "[<0;6;2M", ESC + "[<32;8;3M", ESC + "[<0;8;3m"), written().subList(before, written().size()));
            assertEquals("nothing is selected by a mouse that is the program's", "", view.selectedText());
            // The wheel is told too, a turn for each line and no more than five.
            before = written().size();
            view.wheel(2, 3.5 * w, 0.5 * h, false, false, true);
            view.wheel(-40, 3.5 * w, 0.5 * h, false, false, false);
            assertEquals(List.of(ESC + "[<80;4;1M", ESC + "[<80;4;1M",
                    ESC + "[<65;4;1M", ESC + "[<65;4;1M", ESC + "[<65;4;1M", ESC + "[<65;4;1M", ESC + "[<65;4;1M"),
                    written().subList(before, written().size()));
            // With Shift the mouse selects, and the program hears nothing.
            before = written().size();
            MouseEvent shifted = new MouseEvent(MouseEvent.MOUSE_PRESSED, 0, 0.5 * h, 0, 0.5 * h, MouseButton.PRIMARY, 2,
                    true, false, false, false, true, false, false, false, false, false, null);
            view.fireEvent(shifted);
            assertEquals("some", view.selectedText());
            assertEquals(before, written().size());
            // Once the program takes it back, the mouse is the terminal's again.
            session.output(ESC + "[?1002l");
            view.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, 6.5 * w, 0.5 * h, 2));
            assertEquals("text", view.selectedText());
            assertEquals(before, written().size());
        });
    }

    /** On the alternate screen the wheel is the arrows, so that a pager scrolls; and a program is told of the focus when it asks. */
    @Test
    public void theWheelIsArrowsOnTheAlternateScreenAndTheFocusIsToldWhenAskedFor() throws Exception {
        show(20, 4);
        JavaFxTestSupport.onFx(() -> {
            int before = written().size();
            view.wheel(2, 10, 10, false, false, false);
            assertEquals("on the main screen the wheel goes over what scrolled off", before, written().size());
            session.output(ESC + "[?1049h");
            view.wheel(2, 10, 10, false, false, false);
            view.wheel(-1, 10, 10, false, false, false);
            assertEquals(List.of(ESC + "[A" + ESC + "[A", ESC + "[B"), written().subList(before, written().size()));
            // As an application reads the arrows, when it asked for that; and not at all when it says so.
            before = written().size();
            session.output(ESC + "[?1h");
            view.wheel(1, 10, 10, false, false, false);
            assertEquals(List.of(ESC + "OA"), written().subList(before, written().size()));
            session.output(ESC + "[?1007l");
            view.wheel(1, 10, 10, false, false, false);
            assertEquals(before + 1, written().size());
        });
    }
    /** With the key that follows links held, the link under the mouse shows and a click follows it; without it, the click selects. */
    @Test
    public void aLinkIsShownAndFollowedWithTheKeyHeldAndSelectedFromWithout() throws Exception {
        show(40, 4);
        java.nio.file.Path file = java.nio.file.Files.createTempFile("link", ".txt").toRealPath();
        try {
            JavaFxTestSupport.onFx(() -> {
                List<String> followed = new ArrayList<>();
                view.setLinkOpener(new TerminalLinks.Opener() {
                    @Override
                    public void browse(String uri) {
                        followed.add("browse " + uri);
                    }

                    @Override
                    public void edit(java.nio.file.Path edited, int line, int column) {
                        followed.add("edit " + edited + " " + line + " " + column);
                    }
                });
                session.output("see https://example.org/x here\r\n" + file + ":7:2: oops");
                view.drawNow();
                double w = view.cellWidth();
                double h = view.cellHeight();
                // Without the key: no link, and the press selects.
                view.fireEvent(linkMouse(MouseEvent.MOUSE_MOVED, 8.5 * w, 0.5 * h, false));
                assertEquals(null, view.hoveredLink());
                view.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, 1.5 * w, 0.5 * h, 2));
                assertEquals("see", view.selectedText());
                assertTrue(followed.isEmpty());
                // With it: the link shows, and no longer off it.
                view.fireEvent(linkMouse(MouseEvent.MOUSE_MOVED, 8.5 * w, 0.5 * h, true));
                assertEquals("https://example.org/x", view.hoveredLink().uri());
                assertEquals(javafx.scene.Cursor.HAND, view.getCursor());
                view.fireEvent(linkMouse(MouseEvent.MOUSE_MOVED, 1.5 * w, 0.5 * h, true));
                assertEquals(null, view.hoveredLink());
                assertEquals(null, view.getCursor());
                // A click follows it, an address and a file at its line.
                view.fireEvent(linkMouse(MouseEvent.MOUSE_PRESSED, 8.5 * w, 0.5 * h, true));
                view.fireEvent(linkMouse(MouseEvent.MOUSE_PRESSED, 3.5 * w, 1.5 * h, true));
                assertEquals(List.of("browse https://example.org/x", "edit " + file + " 7 2"), followed);
                // And off any link the click with the key is a click.
                view.fireEvent(linkMouse(MouseEvent.MOUSE_PRESSED, 1.5 * w, 0.5 * h, true));
                assertEquals(2, followed.size());
            });
        } finally {
            java.nio.file.Files.deleteIfExists(file);
        }
    }

    /** A link is followed where a program has the mouse too, and the program hears nothing of that click. */
    @Test
    public void aLinkIsFollowedEvenWhereAProgramHasTheMouse() throws Exception {
        show(40, 4);
        JavaFxTestSupport.onFx(() -> {
            List<String> followed = new ArrayList<>();
            view.setLinkOpener(new TerminalLinks.Opener() {
                @Override
                public void browse(String uri) {
                    followed.add(uri);
                }

                @Override
                public void edit(java.nio.file.Path edited, int line, int column) {
                }
            });
            session.output("see https://example.org/x here" + ESC + "[?1000h" + ESC + "[?1006h");
            view.drawNow();
            double w = view.cellWidth();
            double h = view.cellHeight();
            int before = written().size();
            view.fireEvent(linkMouse(MouseEvent.MOUSE_PRESSED, 8.5 * w, 0.5 * h, true));
            view.fireEvent(linkMouse(MouseEvent.MOUSE_RELEASED, 8.5 * w, 0.5 * h, true));
            assertEquals(List.of("https://example.org/x"), followed);
            assertEquals("neither the press nor the release is the program's", before, written().size());
            // Off a link, the click with the key is the program's as any other.
            view.fireEvent(linkMouse(MouseEvent.MOUSE_PRESSED, 1.5 * w, 0.5 * h, true));
            assertEquals(before + 1, written().size());
        });
    }

    private MouseEvent linkMouse(javafx.event.EventType<MouseEvent> type, double x, double y, boolean key) {
        return new MouseEvent(type, x, y, x, y, type == MouseEvent.MOUSE_MOVED ? MouseButton.NONE : MouseButton.PRIMARY, 1,
                false, key && !MAC, false, key && MAC, type != MouseEvent.MOUSE_MOVED, false, false, false, false, false, null);
    }

    @Test
    public void aConsoleNamedByThePathOfItsProgramIsNamedByTheProgram() {
        assertEquals("Administrator: powershell",
                TerminalView.shortTitle("Administrator: C:\\WINDOWS\\System32\\WindowsPowerShell\\v1.0\\powershell.exe"));
        assertEquals("cmd", TerminalView.shortTitle("C:\\Windows\\system32\\cmd.EXE"));
        assertEquals("a title a program gave itself is as it gave it", "vim - C:\\src\\Main.java", TerminalView.shortTitle("vim - C:\\src\\Main.java"));
        assertEquals("~/src", TerminalView.shortTitle("~/src"));
    }

    /** The terminal of a run is not named by the program Windows runs a script with: its tab keeps the name of the run. */
    @Test
    public void aTerminalNotNamedByItsProgramHasNoTitleUntilTheProgramGivesOne() throws Exception {
        show(40, 4);
        JavaFxTestSupport.onFx(() -> {
            session.output(ESC + "]0;C:\\Windows\\system32\\cmd.exe" + ESC + "\\");
            view.drawNow();
            assertEquals("cmd", view.titleProperty().get());
            view.setNamedByProgram(false);
            view.drawNow();
            assertEquals("", view.titleProperty().get());
            session.output(ESC + "]0;Building HelloFX" + ESC + "\\");
            view.drawNow();
            assertEquals("Building HelloFX", view.titleProperty().get());
        });
    }

    @Test
    public void textOnABackgroundOfItsOwnIsMadeReadable() {
        Color yellow = Color.web("#7A5D00");
        Color blue = Color.web("#0B57D0");
        assertTrue("the two of a theme are as dark as each other", TerminalView.contrast(yellow, blue) < 1.5);
        Color shown = TerminalView.readable(yellow, blue);
        assertTrue(TerminalView.contrast(shown, blue) >= 3);
        // What reads already is as the program asked, and so is the colour on itself: hidden on purpose.
        assertEquals(Color.BLACK, TerminalView.readable(Color.BLACK, Color.web("#0B7285")));
        assertEquals(Color.WHITE, TerminalView.readable(Color.WHITE, blue));
        assertEquals(blue, TerminalView.readable(blue, blue));
        // On a light background it is made darker, not lighter.
        Color onLight = TerminalView.readable(Color.web("#FFFF00"), Color.web("#E5E5E5"));
        assertTrue(TerminalView.contrast(onLight, Color.web("#E5E5E5")) >= 3);
        assertTrue(onLight.getBrightness() < 0.9);
    }
}
