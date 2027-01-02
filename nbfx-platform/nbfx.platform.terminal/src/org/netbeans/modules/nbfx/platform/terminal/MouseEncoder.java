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
 * What the mouse sends to a program that asked for it, as xterm sends it ("XTerm Control
 * Sequences", Mouse Tracking): a button pressed or released, the mouse moved, the wheel turned,
 * each with the cell it happened in and the modifier keys held.
 * <p>
 * A program asks with a private mode for how much it is told - {@link #X10} (mode 9), presses
 * only; {@link #NORMAL} (1000), presses and releases; {@link #BUTTON_EVENT} (1002), the mouse
 * moved with a button down too; {@link #ANY_EVENT} (1003), every move - and, with mode 1006, for
 * the SGR form of the report, {@code CSI < button ; column ; row M} and {@code m} for a
 * release, which has no limit to the cell and says which button was released. Without it the
 * report is the first one of xterm, {@code CSI M} and three characters, which cannot name a cell
 * past the 94th column or row: there it reports nothing. The UTF-8 form (1005) and that of
 * urxvt (1015) are not sent.
 */
final class MouseEncoder {

    /** No report: the mouse is the terminal's own. */
    static final int NONE = 0;
    static final int X10 = 9;
    static final int NORMAL = 1000;
    static final int BUTTON_EVENT = 1002;
    static final int ANY_EVENT = 1003;

    /** What happened. */
    static final int PRESS = 0;
    static final int RELEASE = 1;
    static final int MOTION = 2;

    /** The buttons, as the reports number them; {@link #NO_BUTTON} for the mouse moved with none down. */
    static final int LEFT = 0;
    static final int MIDDLE = 1;
    static final int RIGHT = 2;
    static final int NO_BUTTON = 3;
    static final int WHEEL_UP = 64;
    static final int WHEEL_DOWN = 65;

    private static final String CSI = "\u001B[";
    /** The last cell the three characters of the first form can name without leaving ASCII. */
    private static final int LAST_PLAIN_CELL = 94;

    private MouseEncoder() {
    }

    /**
     * What to send for something the mouse did, or {@code null} when the program did not ask to
     * be told of it.
     *
     * @param tracking how much the program asked for: one of the modes above
     * @param sgr      whether it asked for the SGR form
     * @param kind     {@link #PRESS}, {@link #RELEASE} or {@link #MOTION}
     * @param button   the button pressed, released or held; a turn of the wheel is a press
     * @param column   the column of the cell, from 0
     * @param row      the row of the cell, from 0
     */
    static String encode(int tracking, boolean sgr, int kind, int button, int column, int row,
            boolean shift, boolean alt, boolean control) {
        boolean wheel = button >= WHEEL_UP;
        switch (tracking) {
            case X10 -> {
                if (kind != PRESS || wheel) {
                    return null;
                }
            }
            case NORMAL -> {
                if (kind == MOTION) {
                    return null;
                }
            }
            case BUTTON_EVENT -> {
                if (kind == MOTION && button == NO_BUTTON) {
                    return null;
                }
            }
            case ANY_EVENT -> {
            }
            default -> {
                return null;
            }
        }
        if (wheel && kind != PRESS || button == NO_BUTTON && kind != MOTION) {
            return null;
        }
        int code = button;
        if (tracking != X10) {
            code += (shift ? 4 : 0) + (alt ? 8 : 0) + (control ? 16 : 0);
        }
        if (kind == MOTION) {
            code += 32;
        }
        if (sgr) {
            return CSI + "<" + code + ";" + (column + 1) + ";" + (row + 1) + (kind == RELEASE ? "m" : "M");
        }
        if (column >= LAST_PLAIN_CELL || row >= LAST_PLAIN_CELL) {
            return null;
        }
        if (kind == RELEASE) {
            // The first form does not say which button: 3 is "released".
            code = code - button + NO_BUTTON;
        }
        return CSI + "M" + (char) (32 + code) + (char) (32 + column + 1) + (char) (32 + row + 1);
    }
}
