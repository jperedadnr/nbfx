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

/**
 * Reads what a program writes to a terminal and tells its {@link Handler} what it found: the
 * characters to show, the control characters, and the escape sequences, each taken apart into
 * its parameters and its final character. It knows the form of the sequences - that of
 * ECMA-48, as the VT500 series and xterm read it - and not what any of them means.
 * <p>
 * A sequence may come in any number of pieces: the parser keeps where it is between two calls
 * to {@link #feed}. One that is malformed is dropped as far as it goes, and a control character
 * inside a sequence acts at once, as on a terminal. The text is of Unicode characters: the
 * controls of the range 0x80-0x9F, which a terminal of 8-bit characters reads as the start of a
 * sequence, are not, as they are letters in UTF-8.
 * <p>
 * What it follows:
 * <ul>
 * <li>ECMA-48 (ISO/IEC 6429, ANSI X3.64), "Control Functions for Coded Character Sets": the
 * control characters, and the form of an escape sequence, of a control sequence (CSI) with its
 * parameters, intermediates and final character, and of a control string (OSC, and DCS, APC,
 * PM and SOS, which are read to their end and dropped) with its terminator (ST);</li>
 * <li>the state machine of the DEC terminals, as "A parser for DEC's ANSI-compatible video
 * terminals" (Paul Williams, vt100.net) describes it for the VT500 series: what a control
 * character does inside a sequence, and how a malformed one is ignored;</li>
 * <li>ITU-T T.416 (ISO/IEC 8613-6) for a parameter with parts of its own, after colons;</li>
 * <li>xterm ("XTerm Control Sequences") for an operating system command that ends with BEL,
 * and not with ST.</li>
 * </ul>
 * <p>
 * Not thread-safe: one thread feeds a parser.
 */
public final class VtParser {

    /** What takes what the parser reads. */
    public interface Handler {

        /** A character to show, as a code point. */
        void print(int codePoint);

        /** A control character: one below 0x20. */
        void execute(int control);

        /**
         * A control sequence, {@code ESC [ ... final}.
         *
         * @param prefix       the private marker after the bracket - {@code ?}, {@code >}, {@code =}, {@code <} - or 0
         * @param parameters   its parameters
         * @param intermediate the character before the final one - a space, {@code !}, {@code $} - or 0
         * @param last         its final character, which with the two above says what it is
         */
        void control(int prefix, Parameters parameters, int intermediate, int last);

        /**
         * An escape sequence that is none of the others, {@code ESC final} or {@code ESC intermediate final}.
         *
         * @param intermediate the character between the two, or 0
         */
        void escape(int intermediate, int last);

        /** An operating system command, {@code ESC ] ... BEL}: its text, a number, a semicolon and what it is about. */
        void command(String text);
    }

    /** The parameters of a control sequence: numbers apart by {@code ;}, or by {@code :} inside one parameter. */
    public static final class Parameters {

        private static final int MAX = 32;
        private static final int LARGEST = 65535;

        private final int[] values = new int[MAX];
        /** Whether a value came after a colon: it is a part of the parameter before it. */
        private final boolean[] part = new boolean[MAX];
        private int count;

        private void clear() {
            count = 0;
        }

        private void digit(int digit) {
            if (count == 0) {
                start(false);
            }
            if (count <= MAX) {
                int value = values[count - 1];
                values[count - 1] = value < 0 ? digit : Math.min(LARGEST, value * 10 + digit);
            }
        }

        private void separator(boolean colon) {
            if (count == 0) {
                start(false);
            }
            start(colon);
        }

        private void start(boolean colon) {
            if (count < MAX) {
                values[count] = -1;
                part[count] = colon;
            }
            // Counted past the most kept, so that the digits of what is dropped are too.
            count++;
        }

        /** How many there are; none when the sequence had only its final character. */
        public int count() {
            return Math.min(count, MAX);
        }

        /** The one at {@code index}, or {@code missing} when it was left out or there are not that many. */
        public int get(int index, int missing) {
            return index < count() && values[index] >= 0 ? values[index] : missing;
        }

        /** The one at {@code index} as a count: 1 when left out or zero, as a terminal reads "how many". */
        public int count(int index) {
            return Math.max(1, get(index, 1));
        }

        /** Whether the one at {@code index} is a part of the parameter before it, after a colon. */
        public boolean isPart(int index) {
            return index < count() && part[index];
        }
    }

    private enum State { GROUND, ESCAPE, ESCAPE_INTERMEDIATE, CSI_ENTRY, CSI_PARAMETER, CSI_INTERMEDIATE, CSI_IGNORE, COMMAND, STRING }

    /** The longest operating system command kept: the rest of a longer one is dropped. */
    private static final int LONGEST_COMMAND = 4096;

    private final Handler handler;
    private final Parameters parameters = new Parameters();
    private final StringBuilder command = new StringBuilder();
    private State state = State.GROUND;
    private int prefix;
    private int intermediate;
    /** The first half of a character of two, whose second has not come yet; 0 when there is none. */
    private char high;

    public VtParser(Handler handler) {
        this.handler = handler;
    }

    /** Reads {@code text}, the next of what the program wrote. */
    public void feed(CharSequence text) {
        for (int i = 0; i < text.length(); i++) {
            feed(text.charAt(i));
        }
    }

    private void feed(char c) {
        // What ends or starts a sequence wherever it comes.
        if (c == 0x1B) {
            if (state == State.COMMAND) {
                // The start of the terminator ESC \\: the backslash that follows is a sequence that does nothing.
                handler.command(command.toString());
            }
            high = 0;
            prefix = 0;
            intermediate = 0;
            parameters.clear();
            state = State.ESCAPE;
            return;
        }
        if (c == 0x18 || c == 0x1A) {
            state = State.GROUND;
            return;
        }
        switch (state) {
            case GROUND -> ground(c);
            case ESCAPE -> escape(c);
            case ESCAPE_INTERMEDIATE -> {
                if (c < 0x20) {
                    handler.execute(c);
                } else if (c <= 0x2F) {
                    intermediate = c;
                } else if (c <= 0x7E) {
                    handler.escape(intermediate, c);
                    state = State.GROUND;
                }
            }
            case CSI_ENTRY, CSI_PARAMETER -> control(c);
            case CSI_INTERMEDIATE -> {
                if (c < 0x20) {
                    handler.execute(c);
                } else if (c <= 0x2F) {
                    intermediate = c;
                } else if (c <= 0x3F) {
                    state = State.CSI_IGNORE;
                } else if (c <= 0x7E) {
                    handler.control(prefix, parameters, intermediate, c);
                    state = State.GROUND;
                }
            }
            case CSI_IGNORE -> {
                if (c < 0x20) {
                    handler.execute(c);
                } else if (c >= 0x40 && c <= 0x7E) {
                    state = State.GROUND;
                }
            }
            case COMMAND -> {
                if (c == 0x07) {
                    handler.command(command.toString());
                    state = State.GROUND;
                } else if (c >= 0x20 && command.length() < LONGEST_COMMAND) {
                    command.append(c);
                }
            }
            case STRING -> {
                // A device control or a private string: nothing of it is used, to its terminator.
                if (c == 0x07) {
                    state = State.GROUND;
                }
            }
        }
    }

    private void ground(char c) {
        if (c < 0x20) {
            high = 0;
            handler.execute(c);
        } else if (c == 0x7F) {
            high = 0;
        } else if (Character.isHighSurrogate(c)) {
            high = c;
        } else if (Character.isLowSurrogate(c)) {
            if (high != 0) {
                handler.print(Character.toCodePoint(high, c));
            }
            high = 0;
        } else {
            high = 0;
            handler.print(c);
        }
    }

    private void escape(char c) {
        if (c < 0x20) {
            handler.execute(c);
        } else if (c <= 0x2F) {
            intermediate = c;
            state = State.ESCAPE_INTERMEDIATE;
        } else if (c == '[') {
            state = State.CSI_ENTRY;
        } else if (c == ']') {
            command.setLength(0);
            state = State.COMMAND;
        } else if (c == 'P' || c == 'X' || c == '^' || c == '_') {
            state = State.STRING;
        } else if (c <= 0x7E) {
            handler.escape(0, c);
            state = State.GROUND;
        } else {
            state = State.GROUND;
        }
    }

    private void control(char c) {
        if (c < 0x20) {
            handler.execute(c);
        } else if (c >= '0' && c <= '9') {
            parameters.digit(c - '0');
            state = State.CSI_PARAMETER;
        } else if (c == ';' || c == ':') {
            parameters.separator(c == ':');
            state = State.CSI_PARAMETER;
        } else if (c >= 0x3C && c <= 0x3F) {
            if (state == State.CSI_ENTRY) {
                prefix = c;
                state = State.CSI_PARAMETER;
            } else {
                state = State.CSI_IGNORE;
            }
        } else if (c <= 0x2F) {
            intermediate = c;
            state = State.CSI_INTERMEDIATE;
        } else if (c <= 0x7E) {
            handler.control(prefix, parameters, intermediate, c);
            state = State.GROUND;
        } else {
            state = State.GROUND;
        }
    }
}
