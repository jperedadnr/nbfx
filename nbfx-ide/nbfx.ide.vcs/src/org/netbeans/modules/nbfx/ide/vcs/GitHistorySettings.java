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
package org.netbeans.modules.nbfx.ide.vcs;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.prefs.Preferences;
import org.netbeans.modules.nbfx.ide.vcs.GitHistoryTable.ColumnState;
import org.openide.util.NbPreferences;

/**
 * How the History view was last left, for the next one opened: as a summary or with the diff of
 * what is selected, the diff below the commits or beside them, how the two share the room, and
 * the columns of the table of the commits. It is of the view, not of a tab: every History tab is
 * opened as the last one was left.
 *
 * @since 1.10
 */
final class GitHistorySettings {

    private static final String KEY_DIFF = "history.diff";
    private static final String KEY_BESIDE = "history.diff.beside";
    private static final String KEY_SHARE = "history.diff.share";
    private static final String KEY_COLUMNS = "history.columns";
    private static final String KEY_COMPARE = "history.file.compare";

    private GitHistorySettings() {
    }

    /** Lays {@code pane} out as the last one was left, and keeps what the user changes of it. */
    static void attach(GitHistoryPane pane) {
        attach(pane, node != null ? node : NbPreferences.forModule(GitHistorySettings.class));
    }

    /**
     * Where the layout is kept, in place of the preferences of the module; {@code null} for
     * those. For tests: what a developer last left a History as is not what they start from,
     * nor what they leave behind.
     */
    static void keepIn(Preferences preferences) {
        node = preferences;
    }

    private static volatile Preferences node;

    /** As {@link #attach(GitHistoryPane)}, kept in {@code preferences}. */
    static void attach(GitHistoryPane pane, Preferences preferences) {
        pane.table().restoreColumns(parse(preferences.get(KEY_COLUMNS, "")));
        pane.setBeside(preferences.getBoolean(KEY_BESIDE, false));
        pane.setShare(preferences.getDouble(KEY_SHARE, -1));
        pane.setDiffMode(preferences.getBoolean(KEY_DIFF, false));
        if (pane.isOfFile()) {
            pane.setCompare(compareOf(preferences.get(KEY_COMPARE, "")));
        }
        pane.setOnLayoutChanged(() -> {
            if (pane.isOfFile()) {
                // The history of a file is always on the diff: not what a History in a tab of
                // its own opens on next.
                preferences.put(KEY_COMPARE, pane.compare().name());
            } else {
                preferences.putBoolean(KEY_DIFF, pane.isDiffMode());
                preferences.putBoolean(KEY_BESIDE, pane.isBeside());
            }
            if (pane.isDiffMode()) {
                // Of the table and the diff as they are shown: not of a view that shows neither.
                preferences.putDouble(KEY_SHARE, pane.shareToKeep());
                preferences.put(KEY_COLUMNS, format(pane.table().columns()));
            }
        });
    }

    private static GitHistoryPane.Compare compareOf(String name) {
        try {
            return GitHistoryPane.Compare.valueOf(name);
        } catch (IllegalArgumentException ex) {
            return GitHistoryPane.Compare.CURRENT;
        }
    }

    /** The columns as one line: {@code id=width:visible}, joined by commas. */
    static String format(List<ColumnState> columns) {
        return String.join(",", columns.stream().map(column -> column.id() + "="
                + String.format(Locale.ROOT, "%.1f", column.width()) + ":" + column.visible()).toList());
    }

    /** The columns of a line of {@link #format}; those of it that can be read. */
    static List<ColumnState> parse(String line) {
        List<ColumnState> columns = new ArrayList<>();
        for (String entry : line == null ? new String[0] : line.split(",")) {
            int equals = entry.indexOf('=');
            int colon = entry.lastIndexOf(':');
            if (equals <= 0 || colon <= equals) {
                continue;
            }
            try {
                columns.add(new ColumnState(entry.substring(0, equals).strip(),
                        Double.parseDouble(entry.substring(equals + 1, colon)),
                        Boolean.parseBoolean(entry.substring(colon + 1).strip())));
            } catch (NumberFormatException ex) {
                // Not a width: that column is left as it is.
            }
        }
        return columns;
    }
}
