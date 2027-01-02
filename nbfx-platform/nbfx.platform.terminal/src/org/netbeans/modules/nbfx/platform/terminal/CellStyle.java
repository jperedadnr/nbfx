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
 * How a cell of a terminal is drawn, as numbers: its two colours, each an {@code int}, and its
 * attributes, the bits of a {@code short}. A colour is the default one of the terminal, one of
 * the 256 of its palette - the first sixteen are the named ones, which a theme gives - or one
 * given by its red, green and blue.
 * <p>
 * The attributes are those SGR of ECMA-48 gives a character; the palette of 256 is xterm's -
 * sixteen named colours, a cube of 6 by 6 by 6, and 24 greys - and a colour by its red, green
 * and blue is that of ITU-T T.416.
 */
public final class CellStyle {

    /** The colour of the terminal itself: its foreground for a text, its background for a cell. */
    public static final int DEFAULT_COLOR = 0;
    private static final int INDEXED = 0x1000000;
    private static final int RGB = 0x2000000;

    public static final short BOLD = 1;
    public static final short FAINT = 1 << 1;
    public static final short ITALIC = 1 << 2;
    public static final short UNDERLINE = 1 << 3;
    public static final short BLINK = 1 << 4;
    public static final short INVERSE = 1 << 5;
    public static final short HIDDEN = 1 << 6;
    public static final short STRIKETHROUGH = 1 << 7;
    /** The cell holds a character two cells wide: the next one is its {@link #WIDE_REST}. */
    public static final short WIDE = 1 << 8;
    /** The cell is the second of a character two cells wide, and holds nothing of its own. */
    public static final short WIDE_REST = 1 << 9;

    /** The attributes a program sets, without those that say how a character lies in its cells. */
    static final short SET_BY_PROGRAM = BOLD | FAINT | ITALIC | UNDERLINE | BLINK | INVERSE | HIDDEN | STRIKETHROUGH;

    private CellStyle() {
    }

    /** The colour {@code index} of the palette, 0 to 255. */
    public static int indexed(int index) {
        return INDEXED | (index & 0xFF);
    }

    /** The colour of these red, green and blue, each 0 to 255. */
    public static int rgb(int red, int green, int blue) {
        return RGB | (red & 0xFF) << 16 | (green & 0xFF) << 8 | (blue & 0xFF);
    }

    public static boolean isDefault(int color) {
        return color == DEFAULT_COLOR;
    }

    public static boolean isIndexed(int color) {
        return (color & INDEXED) != 0;
    }

    public static boolean isRgb(int color) {
        return (color & RGB) != 0;
    }

    /** The index in the palette of an {@linkplain #isIndexed indexed} colour. */
    public static int index(int color) {
        return color & 0xFF;
    }

    /** The red, green and blue of an {@linkplain #isRgb RGB} colour, as {@code 0xRRGGBB}. */
    public static int rgb(int color) {
        return color & 0xFFFFFF;
    }
}
