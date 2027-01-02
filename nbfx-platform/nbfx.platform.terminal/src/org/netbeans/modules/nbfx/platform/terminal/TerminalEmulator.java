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

import java.util.function.Consumer;
import org.netbeans.modules.nbfx.platform.terminal.VtParser.Parameters;

/**
 * A terminal as a program sees it: what the program writes is read here and done to a
 * {@link TerminalScreen}, as an xterm does it - the terminal that {@code TERM=xterm-256color}
 * promises. It covers what programs written for that terminal use: the cursor and its
 * movements, erasing, inserting and deleting, the scrolling region, the alternate screen, the
 * colours and attributes of text, tab stops, the line-drawing characters, the title of the
 * window and links. A sequence it does not know does nothing.
 * <p>
 * Some sequences ask the terminal something - where the cursor is, what kind of terminal it is.
 * The answer is given to the {@code reply} of the emulator, to be written to the program as if
 * typed.
 * <p>
 * What it follows, and what of each:
 * <ul>
 * <li>ECMA-48 (ISO/IEC 6429, ANSI X3.64): the movements of the cursor (CUU, CUD, CUF, CUB, CUP,
 * HVP, CHA, HPA, HPR, VPA, VPR, CNL, CPL), erasing (ED, EL, ECH), inserting and deleting (ICH,
 * DCH, IL, DL), scrolling (SU, SD, IND, RI, NEL), tab stops (HTS, TBC, CHT, CBT), a character
 * repeated (REP), the attributes and colours of text (SGR), insert mode and new line mode (SM,
 * RM), and the reports (DSR, DA);</li>
 * <li>the DEC VT100 and VT220, where ECMA-48 says nothing: the wrap at the last column that
 * waits for the next character, the scrolling region (DECSTBM), the cursor saved and restored
 * (DECSC, DECRC), the private modes (DECSET, DECRST) - origin, wrap, cursor keys, reverse
 * video, the cursor shown - the keypad (DECKPAM, DECKPNM), the soft reset (DECSTR) and the full
 * one (RIS);</li>
 * <li>ECMA-35 (ISO/IEC 2022) for naming a character set, of which only the DEC special
 * graphics, the line-drawing characters, are other than Unicode here;</li>
 * <li>xterm ("XTerm Control Sequences"): the alternate screen (modes 47, 1047, 1049), pasting
 * in brackets (mode 2004), the mouse reported (modes 9, 1000, 1002, 1003 and 1006), the focus
 * reported (1004), the wheel as arrows on the alternate screen (1007), the 256 colours and their cube, the scrollback erased (ED 3), the
 * shape of the cursor (DECSCUSR), and the title of the window (OSC 0 and 2);</li>
 * <li>OSC 7, the convention of Terminal of macOS and of VTE, for the folder a shell is in, and
 * OSC 9;9, that of ConEmu and of Windows Terminal, for the same on Windows;</li>
 * <li>ITU-T T.416 (ISO/IEC 8613-6) for a colour by its number or by its red, green and blue
 * (SGR 38 and 48), with colons, and as xterm also takes it, with semicolons;</li>
 * <li>OSC 8, "Hyperlinks in terminal emulators", the convention of VTE and iTerm2, for
 * links.</li>
 * </ul>
 * It is a part of an xterm and not all of one: no graphics, and few of the rarer modes.
 * <p>
 * Not thread-safe: one thread writes to an emulator, and reads its screen.
 */
public final class TerminalEmulator {

    private final TerminalScreen screen;
    private final VtParser parser;
    private final Consumer<String> reply;
    private Runnable bell = () -> { };

    /**
     * @param screen the screen to write on
     * @param reply  takes what the terminal answers a program that asks it something
     */
    public TerminalEmulator(TerminalScreen screen, Consumer<String> reply) {
        this.screen = screen;
        this.reply = reply;
        this.parser = new VtParser(new Interpreter());
    }

    public TerminalScreen screen() {
        return screen;
    }

    /** What rings when the program rings the bell. */
    public void setBell(Runnable bell) {
        this.bell = bell == null ? () -> { } : bell;
    }

    /** Takes {@code text}, the next of what the program wrote to the terminal. */
    public void write(CharSequence text) {
        parser.feed(text);
    }

    private final class Interpreter implements VtParser.Handler {

        /** The character last written, which can be repeated; -1 once anything else was done. */
        private int written = -1;
        /** Whether the program may switch between 80 and 132 columns: only then is it heard. */
        private boolean columnsSwitch;

        @Override
        public void print(int codePoint) {
            screen.print(codePoint);
            if (CharWidth.of(codePoint) != 0) {
                written = codePoint;
            }
        }

        @Override
        public void execute(int control) {
            written = -1;
            switch (control) {
                case 0x07 -> bell.run();
                case 0x08 -> screen.backspace();
                case 0x09 -> screen.tab(1);
                case 0x0A, 0x0B, 0x0C -> screen.lineFeed();
                case 0x0D -> screen.carriageReturn();
                case 0x0E -> screen.shift(1);
                case 0x0F -> screen.shift(0);
                default -> {
                }
            }
        }

        @Override
        public void escape(int intermediate, int last) {
            written = -1;
            if (intermediate == '(' || intermediate == ')') {
                screen.designate(intermediate == '(' ? 0 : 1, last == '0');
                return;
            }
            if (intermediate == '#') {
                if (last == '8') {
                    screen.fillWithAlignmentPattern();
                }
                return;
            }
            if (intermediate != 0) {
                return;
            }
            switch (last) {
                case '7' -> screen.saveCursor();
                case '8' -> screen.restoreCursor();
                case 'D' -> screen.index();
                case 'E' -> {
                    screen.carriageReturn();
                    screen.index();
                }
                case 'H' -> screen.setTabStop();
                case 'M' -> screen.reverseIndex();
                case 'c' -> {
                    screen.reset();
                    columnsSwitch = false;
                }
                case '=' -> screen.setApplicationKeypad(true);
                case '>' -> screen.setApplicationKeypad(false);
                default -> {
                }
            }
        }

        @Override
        public void control(int prefix, Parameters p, int intermediate, int last) {
            int repeated = written;
            written = -1;
            if (prefix == '?') {
                if (intermediate == 0 && (last == 'h' || last == 'l')) {
                    for (int i = 0; i < p.count(); i++) {
                        privateMode(p.get(i, 0), last == 'h');
                    }
                }
                return;
            }
            if (prefix == '>') {
                if (last == 'c' && intermediate == 0) {
                    // Which terminal, and which version: a VT220, and none.
                    reply.accept("\u001B[>1;0;0c");
                }
                return;
            }
            if (prefix != 0) {
                return;
            }
            if (intermediate == '!') {
                if (last == 'p') {
                    screen.softReset();
                }
                return;
            }
            if (intermediate == ' ') {
                switch (last) {
                    case 'q' -> screen.setCursorShape(p.get(0, 0));
                    case '@' -> screen.scrollLeft(p.count(0));
                    case 'A' -> screen.scrollRight(p.count(0));
                    default -> {
                    }
                }
                return;
            }
            if (intermediate != 0) {
                return;
            }
            switch (last) {
                case '@' -> screen.insertCells(p.count(0));
                case 'A' -> screen.moveBy(-p.count(0), 0);
                case 'B', 'e' -> screen.moveBy(p.count(0), 0);
                case 'C', 'a' -> screen.moveBy(0, p.count(0));
                case 'D' -> screen.moveBy(0, -p.count(0));
                case 'E' -> {
                    screen.moveBy(p.count(0), 0);
                    screen.carriageReturn();
                }
                case 'F' -> {
                    screen.moveBy(-p.count(0), 0);
                    screen.carriageReturn();
                }
                case 'G', '`' -> screen.moveToColumn(p.count(0) - 1);
                case 'H', 'f' -> screen.moveToAddressed(p.count(0) - 1, p.count(1) - 1);
                case 'I' -> screen.tab(p.count(0));
                case 'J' -> screen.eraseInDisplay(p.get(0, 0));
                case 'K' -> screen.eraseInLine(p.get(0, 0));
                case 'L' -> screen.insertLines(p.count(0));
                case 'M' -> screen.deleteLines(p.count(0));
                case 'P' -> screen.deleteCells(p.count(0));
                case 'S' -> screen.scrollUp(p.count(0));
                case 'T' -> screen.scrollDown(p.count(0));
                case 'X' -> screen.eraseCells(p.count(0));
                case 'Z' -> screen.backTab(p.count(0));
                case 'b' -> {
                    // Only what was just written: after anything else there is nothing to repeat.
                    if (repeated >= 0) {
                        screen.repeat(repeated, p.count(0));
                    }
                }
                case 'c' -> {
                    if (p.get(0, 0) == 0) {
                        // What the terminal is: a VT220 with colours.
                        reply.accept("\u001B[?62;22c");
                    }
                }
                case 'd' -> screen.moveToAddressedRow(p.count(0) - 1);
                case 'g' -> {
                    int what = p.get(0, 0);
                    if (what == 0 || what == 3) {
                        screen.clearTabStop(what == 3);
                    }
                }
                case 'h', 'l' -> {
                    for (int i = 0; i < p.count(); i++) {
                        mode(p.get(i, 0), last == 'h');
                    }
                }
                case 'm' -> rendition(p);
                case 'n' -> report(p.get(0, 0));
                case 'r' -> screen.setScrollRegion(p.count(0) - 1, p.get(1, screen.rows()) - 1);
                case 's' -> screen.saveCursor();
                case 't' -> {
                    // How large the terminal is, in characters; where its window is, and its name, are not told.
                    if (p.get(0, 0) == 18) {
                        reply.accept("\u001B[8;" + screen.rows() + ";" + screen.columns() + "t");
                    }
                }
                case 'u' -> screen.restoreCursor();
                default -> {
                }
            }
        }

        private void mode(int mode, boolean set) {
            switch (mode) {
                case 4 -> screen.setInsertMode(set);
                case 20 -> screen.setNewLineMode(set);
                default -> {
                }
            }
        }

        private void privateMode(int mode, boolean set) {
            switch (mode) {
                case 1 -> screen.setApplicationCursorKeys(set);
                case 3 -> {
                    // 132 columns, or 80 again: the width stays, and the screen is cleared as there.
                    if (columnsSwitch) {
                        screen.columnsSwitched();
                    }
                }
                case 5 -> screen.setReverseVideo(set);
                case 6 -> screen.setOriginMode(set);
                case 7 -> screen.setAutoWrap(set);
                case 25 -> screen.setCursorVisible(set);
                case 40 -> columnsSwitch = set;
                case 47 -> screen.setAlternate(set, false);
                case 1047 -> screen.setAlternate(set, set);
                case 1048 -> {
                    if (set) {
                        screen.saveCursor();
                    } else {
                        screen.restoreCursor();
                    }
                }
                case 1049 -> {
                    // The cursor of the main screen is put aside, the alternate one shown blank; and back.
                    if (set) {
                        screen.saveCursor();
                        screen.setAlternate(true, true);
                    } else {
                        screen.setAlternate(false, false);
                        screen.restoreCursor();
                    }
                }
                case 2004 -> screen.setBracketedPaste(set);
                // The mouse: how much of it is reported, and in which form. Taking any of them back is no report.
                case 9, 1000, 1002, 1003 -> screen.setMouseTracking(set ? mode : 0);
                case 1006 -> screen.setMouseSgr(set);
                case 1004 -> screen.setFocusReports(set);
                case 1007 -> screen.setAlternateScroll(set);
                default -> {
                }
            }
        }

        private void report(int what) {
            if (what == 5) {
                // Whether the terminal works: it does.
                reply.accept("\u001B[0n");
            } else if (what == 6) {
                reply.accept("\u001B[" + (screen.cursorRowAddressed() + 1) + ";" + (screen.cursorColumn() + 1) + "R");
            }
        }

        /** The colours and attributes of what is written from now on. */
        private void rendition(Parameters p) {
            int foreground = screen.foreground();
            int background = screen.background();
            int attributes = screen.attributes();
            int count = Math.max(1, p.count());
            for (int i = 0; i < count; i++) {
                int code = p.get(i, 0);
                switch (code) {
                    case 0 -> {
                        foreground = CellStyle.DEFAULT_COLOR;
                        background = CellStyle.DEFAULT_COLOR;
                        attributes = 0;
                    }
                    case 1 -> attributes |= CellStyle.BOLD;
                    case 2 -> attributes |= CellStyle.FAINT;
                    case 3 -> attributes |= CellStyle.ITALIC;
                    case 4 -> {
                        // 4:0 is no underline; the kinds of underline are all drawn as one.
                        if (p.isPart(i + 1) && p.get(i + 1, 1) == 0) {
                            attributes &= ~CellStyle.UNDERLINE;
                        } else {
                            attributes |= CellStyle.UNDERLINE;
                        }
                    }
                    case 5, 6 -> attributes |= CellStyle.BLINK;
                    case 7 -> attributes |= CellStyle.INVERSE;
                    case 8 -> attributes |= CellStyle.HIDDEN;
                    case 9 -> attributes |= CellStyle.STRIKETHROUGH;
                    case 21 -> attributes |= CellStyle.UNDERLINE;
                    case 22 -> attributes &= ~(CellStyle.BOLD | CellStyle.FAINT);
                    case 23 -> attributes &= ~CellStyle.ITALIC;
                    case 24 -> attributes &= ~CellStyle.UNDERLINE;
                    case 25 -> attributes &= ~CellStyle.BLINK;
                    case 27 -> attributes &= ~CellStyle.INVERSE;
                    case 28 -> attributes &= ~CellStyle.HIDDEN;
                    case 29 -> attributes &= ~CellStyle.STRIKETHROUGH;
                    case 39 -> foreground = CellStyle.DEFAULT_COLOR;
                    case 49 -> background = CellStyle.DEFAULT_COLOR;
                    case 38, 48, 58 -> {
                        int[] next = {i};
                        int color = color(p, next);
                        i = next[0];
                        if (color != -1 && code == 38) {
                            foreground = color;
                        } else if (color != -1 && code == 48) {
                            background = color;
                        }
                    }
                    default -> {
                        if (code >= 30 && code <= 37) {
                            foreground = CellStyle.indexed(code - 30);
                        } else if (code >= 40 && code <= 47) {
                            background = CellStyle.indexed(code - 40);
                        } else if (code >= 90 && code <= 97) {
                            foreground = CellStyle.indexed(code - 90 + 8);
                        } else if (code >= 100 && code <= 107) {
                            background = CellStyle.indexed(code - 100 + 8);
                        }
                    }
                }
                // The parts of a parameter this does not read are not parameters of their own.
                while (p.isPart(i + 1)) {
                    i++;
                }
            }
            screen.setColors(foreground, background);
            screen.setAttributes((short) attributes);
        }

        /**
         * The colour that follows the parameter at {@code at[0]}, which says "a colour of the
         * palette or of red, green and blue follows": {@code 5;n} or {@code 2;r;g;b}, with
         * semicolons or, as the standard has it, with colons - then with a colour space before
         * the red when there are four numbers. {@code at[0]} is left at the last one read.
         *
         * @return the colour, or -1 when what follows is none
         */
        private int color(Parameters p, int[] at) {
            int i = at[0];
            boolean parts = p.isPart(i + 1);
            int kind = p.get(i + 1, -1);
            if (kind == 5) {
                at[0] = i + 2;
                int index = p.get(i + 2, -1);
                return index >= 0 && index <= 255 ? CellStyle.indexed(index) : -1;
            }
            if (kind == 2) {
                int first = i + 2;
                if (parts && p.isPart(i + 5)) {
                    // 38:2:space:r:g:b
                    first = i + 3;
                }
                at[0] = first + 2;
                int red = p.get(first, -1);
                int green = p.get(first + 1, -1);
                int blue = p.get(first + 2, -1);
                return red >= 0 && red <= 255 && green >= 0 && green <= 255 && blue >= 0 && blue <= 255
                        ? CellStyle.rgb(red, green, blue) : -1;
            }
            at[0] = i + 1;
            return -1;
        }

        @Override
        public void command(String text) {
            written = -1;
            int separator = text.indexOf(';');
            if (separator < 0) {
                return;
            }
            String what = text.substring(0, separator);
            String value = text.substring(separator + 1);
            switch (what) {
                case "0", "2" -> screen.setTitle(value);
                case "7" -> screen.setWorkingDirectory(value);
                case "9" -> {
                    // 9;9 and a path, in quotes or not: where a shell of Windows is.
                    if (value.startsWith("9;")) {
                        String path = value.substring(2).strip();
                        boolean quoted = path.length() >= 2 && path.startsWith("\"") && path.endsWith("\"");
                        screen.setWorkingDirectory(quoted ? path.substring(1, path.length() - 1) : path);
                    }
                }
                case "8" -> {
                    // Parameters, a semicolon, and where the link leads: nothing to end it.
                    int uri = value.indexOf(';');
                    screen.setLink(uri < 0 ? null : value.substring(uri + 1));
                }
                default -> {
                }
            }
        }
    }
}
