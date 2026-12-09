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
package org.netbeans.modules.nbfx.platform.editor.codearea;

import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;
import jfx.incubator.scene.control.richtext.model.FoldRange;
import org.openide.filesystems.FileObject;
import org.openide.util.NbPreferences;

/**
 * Remembers which folds of a file are collapsed, across editors and restarts: the ranges as
 * {@code start,end} pairs in the preferences, under a key made of the file's path. A file that has
 * none collapsed has no entry.
 */
final class FoldStateRegistry {

    private FoldStateRegistry() {
    }

    private static Preferences node() {
        return NbPreferences.forModule(FoldStateRegistry.class).node("folds");
    }

    private static String key(FileObject file) {
        String path = file.toURI().toString();
        // preference keys are short: the hash tells the files apart, the name is for a reader
        String name = file.getNameExt();
        return Integer.toHexString(path.hashCode()) + "-" + (name.length() > 40 ? name.substring(0, 40) : name);
    }

    static List<FoldRange> load(FileObject file) {
        List<FoldRange> ranges = new ArrayList<>();
        String value = node().get(key(file), "");
        for (String pair : value.split(";")) {
            String[] ends = pair.split(",");
            if (ends.length == 2) {
                try {
                    ranges.add(new FoldRange(Integer.parseInt(ends[0]), Integer.parseInt(ends[1])));
                } catch (NumberFormatException ex) {
                    // an entry written by something else: not a fold
                }
            }
        }
        return ranges;
    }

    static void save(FileObject file, List<FoldRange> collapsed) {
        String key = key(file);
        Preferences node = node();
        if (collapsed.isEmpty()) {
            node.remove(key);
            return;
        }
        StringBuilder value = new StringBuilder();
        for (FoldRange range : collapsed) {
            value.append(value.isEmpty() ? "" : ";").append(range.start()).append(',').append(range.end());
        }
        // a value has a size limit: a file with that many folds collapsed is not remembered whole
        String text = value.length() > Preferences.MAX_VALUE_LENGTH
                ? value.substring(0, value.lastIndexOf(";", Preferences.MAX_VALUE_LENGTH)) : value.toString();
        if (!text.equals(node.get(key, ""))) {
            node.put(key, text);
        }
    }
}
