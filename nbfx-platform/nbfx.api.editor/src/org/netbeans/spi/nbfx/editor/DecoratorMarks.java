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
package org.netbeans.spi.nbfx.editor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import javafx.beans.InvalidationListener;
import org.netbeans.api.nbfx.editor.EditorMark;
import org.netbeans.api.nbfx.editor.EditorMarks;
import org.netbeans.api.nbfx.editor.MarkedDecoration;

/**
 * The marks of the document of a {@link BaseSyntaxDecorator}, made of what the decorator shows in
 * the text: each of its {@link Source}s has its marks replaced as a whole, and the listeners are
 * told when the ones that come are not the ones there were.
 */
final class DecoratorMarks implements EditorMarks {

    /** What the decorator has marks from; each is replaced without touching the others. */
    enum Source {
        DIAGNOSTICS, OCCURRENCES, SEARCH
    }

    /** The order of the text; where two start together, the more severe first. */
    private static final Comparator<EditorMark> ORDER = Comparator
            .comparingInt(EditorMark::startLine)
            .thenComparingInt((EditorMark mark) -> mark.start().getOffset())
            .thenComparing(EditorMark::kind, Comparator.reverseOrder());

    private final Map<Source, List<EditorMark>> marks = new EnumMap<>(Source.class);
    private final List<InvalidationListener> listeners = new CopyOnWriteArrayList<>();

    /**
     * Replaces the marks of {@code source} with those of {@code decorations}, each of the kind
     * {@code kind} gives it, and tells the listeners unless they are the same marks, at the same
     * places of the text as it is now.
     */
    void set(Source source, List<MarkedDecoration> decorations, Function<MarkedDecoration, EditorMark.Kind> kind) {
        List<EditorMark> replaced = new ArrayList<>(decorations.size());
        for (MarkedDecoration decoration : decorations) {
            replaced.add(new EditorMark(decoration.start(), decoration.end(), kind.apply(decoration), decoration.message()));
        }
        if (same(replaced, marks.getOrDefault(source, List.of()))) {
            return;
        }
        if (replaced.isEmpty()) {
            marks.remove(source);
        } else {
            marks.put(source, List.copyOf(replaced));
        }
        for (InvalidationListener listener : listeners) {
            listener.invalidated(this);
        }
    }

    private static boolean same(List<EditorMark> a, List<EditorMark> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            EditorMark one = a.get(i);
            EditorMark other = b.get(i);
            if (one.kind() != other.kind()
                    || !one.start().getTextPos().equals(other.start().getTextPos())
                    || !one.end().getTextPos().equals(other.end().getTextPos())
                    || !Objects.equals(one.message(), other.message())) {
                return false;
            }
        }
        return true;
    }

    @Override
    public List<EditorMark> all() {
        if (marks.isEmpty()) {
            return List.of();
        }
        List<EditorMark> all = new ArrayList<>();
        marks.values().forEach(all::addAll);
        // Sorted when asked: the markers move with the text, so an order kept would go stale.
        all.sort(ORDER);
        return List.copyOf(all);
    }

    @Override
    public List<EditorMark> ofLine(int line) {
        List<EditorMark> ofLine = null;
        for (List<EditorMark> ofSource : marks.values()) {
            for (EditorMark mark : ofSource) {
                if (mark.touchesLine(line)) {
                    if (ofLine == null) {
                        ofLine = new ArrayList<>();
                    }
                    ofLine.add(mark);
                }
            }
        }
        if (ofLine == null) {
            return List.of();
        }
        ofLine.sort(ORDER);
        return List.copyOf(ofLine);
    }

    @Override
    public Optional<EditorMark.Kind> mostSevere() {
        EditorMark.Kind most = null;
        for (List<EditorMark> ofSource : marks.values()) {
            for (EditorMark mark : ofSource) {
                if (most == null || mark.kind().compareTo(most) > 0) {
                    most = mark.kind();
                }
            }
        }
        return Optional.ofNullable(most);
    }

    @Override
    public void addListener(InvalidationListener listener) {
        listeners.add(Objects.requireNonNull(listener));
    }

    @Override
    public void removeListener(InvalidationListener listener) {
        listeners.remove(listener);
    }
}
