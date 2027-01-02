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

import javafx.scene.input.KeyCode;

/**
 * What a key sends to the program in a terminal, as xterm sends it: the control character of a
 * key held with Control, the escape sequence of an arrow or a function key - which says the
 * modifiers held with it - and Escape before what is typed with Alt. A key that types a
 * character sends nothing here: the character is sent as it is typed.
 * <p>
 * The sequences are those of the DEC VT100 and VT220 for the arrows - in the normal and in the
 * application mode of the cursor keys (DECCKM) - and for the editing and function keys, and
 * those of xterm ("XTerm Control Sequences", PC-style function keys) for a key held with
 * modifiers, the modifiers a parameter of the sequence. The control characters are those of
 * ECMA-48 and ASCII.
 */
final class KeyEncoder {

    private static final String ESC = "\u001B";

    private KeyEncoder() {
    }

    /**
     * What pressing {@code code} sends.
     *
     * @param applicationCursorKeys whether the program asked for the arrows as an application reads them
     * @param newLineMode           whether Enter is a carriage return and a line feed
     * @return what to send, or {@code null} when the key sends nothing by being pressed
     */
    static String pressed(KeyCode code, boolean shift, boolean alt, boolean control,
            boolean applicationCursorKeys, boolean newLineMode) {
        int modifiers = 1 + (shift ? 1 : 0) + (alt ? 2 : 0) + (control ? 4 : 0);
        switch (code) {
            case UP, KP_UP -> {
                return cursor('A', modifiers, applicationCursorKeys);
            }
            case DOWN, KP_DOWN -> {
                return cursor('B', modifiers, applicationCursorKeys);
            }
            case RIGHT, KP_RIGHT -> {
                return cursor('C', modifiers, applicationCursorKeys);
            }
            case LEFT, KP_LEFT -> {
                return cursor('D', modifiers, applicationCursorKeys);
            }
            case HOME -> {
                return cursor('H', modifiers, applicationCursorKeys);
            }
            case END -> {
                return cursor('F', modifiers, applicationCursorKeys);
            }
            case INSERT -> {
                return numbered(2, modifiers);
            }
            case DELETE -> {
                return numbered(3, modifiers);
            }
            case PAGE_UP -> {
                return numbered(5, modifiers);
            }
            case PAGE_DOWN -> {
                return numbered(6, modifiers);
            }
            case F1 -> {
                return function('P', modifiers);
            }
            case F2 -> {
                return function('Q', modifiers);
            }
            case F3 -> {
                return function('R', modifiers);
            }
            case F4 -> {
                return function('S', modifiers);
            }
            case F5 -> {
                return numbered(15, modifiers);
            }
            case F6 -> {
                return numbered(17, modifiers);
            }
            case F7 -> {
                return numbered(18, modifiers);
            }
            case F8 -> {
                return numbered(19, modifiers);
            }
            case F9 -> {
                return numbered(20, modifiers);
            }
            case F10 -> {
                return numbered(21, modifiers);
            }
            case F11 -> {
                return numbered(23, modifiers);
            }
            case F12 -> {
                return numbered(24, modifiers);
            }
            case ENTER -> {
                return (alt ? ESC : "") + (newLineMode ? "\r\n" : "\r");
            }
            case TAB -> {
                return shift ? ESC + "[Z" : "\t";
            }
            case BACK_SPACE -> {
                return (alt ? ESC : "") + (control ? "\b" : "\u007F");
            }
            case ESCAPE -> {
                return (alt ? ESC : "") + ESC;
            }
            default -> {
            }
        }
        if (!control) {
            return null;
        }
        // Control with a key gives the control character of that key: the letter's place in the alphabet, and the like.
        int character = -1;
        if (code.isLetterKey()) {
            character = code.getCode() - 'A' + 1;
        } else {
            switch (code) {
                case SPACE, DIGIT2 -> character = 0;
                case OPEN_BRACKET -> character = 0x1B;
                case BACK_SLASH -> character = 0x1C;
                case CLOSE_BRACKET -> character = 0x1D;
                case DIGIT6 -> character = 0x1E;
                case SLASH, MINUS -> character = 0x1F;
                default -> {
                }
            }
        }
        return character < 0 ? null : (alt ? ESC : "") + (char) character;
    }

    /**
     * What typing {@code character} sends: itself, after Escape when Alt is held as the key that
     * makes a command of a character, and nothing for a control character, which its key sent
     * when it was pressed.
     */
    static String typed(String character, boolean altIsMeta) {
        if (character == null || character.isEmpty() || character.charAt(0) < 0x20 || character.charAt(0) == 0x7F) {
            return null;
        }
        return altIsMeta ? ESC + character : character;
    }

    private static String cursor(char key, int modifiers, boolean application) {
        if (modifiers > 1) {
            return ESC + "[1;" + modifiers + key;
        }
        return ESC + (application ? "O" : "[") + key;
    }

    private static String function(char key, int modifiers) {
        return modifiers > 1 ? ESC + "[1;" + modifiers + key : ESC + "O" + key;
    }

    private static String numbered(int number, int modifiers) {
        return ESC + "[" + number + (modifiers > 1 ? ";" + modifiers : "") + "~";
    }
}
