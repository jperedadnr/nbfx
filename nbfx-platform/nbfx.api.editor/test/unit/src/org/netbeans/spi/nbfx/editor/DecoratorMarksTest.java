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

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import javafx.beans.InvalidationListener;
import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.CodeTextModel;
import org.junit.Before;
import org.junit.Test;
import org.netbeans.api.nbfx.editor.EditorMark;
import org.netbeans.api.nbfx.editor.EditorMark.Kind;
import org.netbeans.api.nbfx.editor.EditorMarks;
import org.netbeans.api.nbfx.editor.LineDecoration;
import org.netbeans.api.nbfx.editor.MarkedDecoration;
import org.netbeans.api.nbfx.editor.SourceContext;
import org.netbeans.api.nbfx.editor.TokenCategory;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Verifies the marks a {@link BaseSyntaxDecorator} keeps of its document: that the diagnostics,
 * the occurrences and the search matches it is given are marks of their kinds, what is asked of
 * them, when their listeners are told, and that they follow the edits of the text.
 */
public class DecoratorMarksTest {

    private CodeTextModel model;
    private Decorator decorator;
    private EditorMarks marks;
    private int told;

    @Before
    public void setUp() throws IOException {
        FileObject file = FileUtil.createMemoryFileSystem().getRoot().createData("Marks.txt");
        model = new CodeTextModel();
        decorator = new Decorator(file);
        model.setDecorator(decorator);
        model.replace(null, TextPos.ZERO, model.getDocumentEnd(), "one\ntwo two\nthree\nfour");
        marks = decorator.marks();
        marks.addListener(_ -> told++);
    }

    @Test
    public void aDocumentStartsWithoutMarks() {
        assertTrue(marks.all().isEmpty());
        assertTrue(marks.ofLine(0).isEmpty());
        assertEquals(Optional.empty(), marks.mostSevere());
        assertSame(marks, decorator.marks());

        EditorMarks none = EditorMarks.none();
        assertTrue(none.all().isEmpty());
        assertTrue(none.ofLine(0).isEmpty());
        assertEquals(Optional.empty(), none.mostSevere());
    }

    @Test
    public void theDiagnosticsAreErrorsAndWarningsByTheirStyle() {
        decorator.diagnostics(List.of(
                decoration(1, 0, 3, TokenCategory.WARNING, "unused"),
                decoration(2, 0, 5, TokenCategory.ERROR, "cannot find symbol")));

        List<EditorMark> all = marks.all();
        assertEquals(2, all.size());
        assertEquals(Kind.WARNING, all.get(0).kind());
        assertEquals("unused", all.get(0).message());
        assertEquals(1, all.get(0).startLine());
        assertEquals(Kind.ERROR, all.get(1).kind());
        assertEquals("cannot find symbol", all.get(1).message());
        assertTrue(all.get(0).kind().isDiagnostic());
        assertEquals(Optional.of(Kind.ERROR), marks.mostSevere());
        assertEquals(1, told);
    }

    @Test
    public void theOccurrencesAndTheSearchMatchesAreMarksOfTheirKinds() {
        decorator.occurrences(model, List.of(
                decoration(1, 0, 3, TokenCategory.OCCURRENCE, null),
                decoration(1, 4, 7, TokenCategory.OCCURRENCE, null)));
        assertEquals(List.of(Kind.OCCURRENCE, Kind.OCCURRENCE), kinds(marks.all()));
        assertEquals(Optional.of(Kind.OCCURRENCE), marks.mostSevere());
        assertFalse(Kind.OCCURRENCE.isDiagnostic());

        decorator.applySearchDecorations(model, List.of(decoration(3, 0, 4, TokenCategory.SEARCH_MATCH, null)));
        assertEquals(List.of(Kind.OCCURRENCE, Kind.OCCURRENCE, Kind.SEARCH_MATCH), kinds(marks.all()));
        assertEquals(Optional.of(Kind.SEARCH_MATCH), marks.mostSevere());
        assertFalse(Kind.SEARCH_MATCH.isDiagnostic());

        decorator.diagnostics(List.of(decoration(0, 0, 3, TokenCategory.WARNING, "w")));
        assertEquals(Optional.of(Kind.WARNING), marks.mostSevere());
        assertEquals(3, told);

        // Each is replaced without the others.
        decorator.clearSearchDecorations(model);
        assertEquals(List.of(Kind.WARNING, Kind.OCCURRENCE, Kind.OCCURRENCE), kinds(marks.all()));
        decorator.clearOccurrences(model);
        assertEquals(List.of(Kind.WARNING), kinds(marks.all()));
        decorator.diagnostics(List.of());
        assertTrue(marks.all().isEmpty());
        assertEquals(Optional.empty(), marks.mostSevere());
        assertEquals(6, told);
    }

    @Test
    public void theMarksAreInTheOrderOfTheTextTheMoreSevereFirst() {
        decorator.occurrences(model, List.of(decoration(1, 4, 7, TokenCategory.OCCURRENCE, null)));
        decorator.applySearchDecorations(model, List.of(decoration(0, 0, 3, TokenCategory.SEARCH_MATCH, null)));
        decorator.diagnostics(List.of(
                decoration(1, 4, 7, TokenCategory.ERROR, "e"),
                decoration(1, 4, 7, TokenCategory.WARNING, "w"),
                decoration(1, 0, 3, TokenCategory.WARNING, "first")));

        assertEquals(List.of(Kind.SEARCH_MATCH, Kind.WARNING, Kind.ERROR, Kind.WARNING, Kind.OCCURRENCE),
                kinds(marks.all()));
        assertEquals("first", marks.all().get(1).message());
        assertEquals(List.of(Kind.WARNING, Kind.ERROR, Kind.WARNING, Kind.OCCURRENCE), kinds(marks.ofLine(1)));
    }

    @Test
    public void theMarksOfALineAreThoseOnItWhollyOrInPart() {
        MarkedDecoration twoLines = new MarkedDecoration(
                model.getMarker(TextPos.ofLeading(1, 4)), model.getMarker(TextPos.ofLeading(2, 2)),
                TokenCategory.ERROR.style(), "over two lines");
        decorator.diagnostics(List.of(twoLines, decoration(3, 1, 3, TokenCategory.WARNING, "w")));

        assertTrue(marks.ofLine(0).isEmpty());
        assertEquals(List.of(Kind.ERROR), kinds(marks.ofLine(1)));
        assertEquals(List.of(Kind.ERROR), kinds(marks.ofLine(2)));
        assertEquals(List.of(Kind.WARNING), kinds(marks.ofLine(3)));
        assertTrue(marks.ofLine(4).isEmpty());

        EditorMark error = marks.ofLine(1).getFirst();
        assertEquals(1, error.startLine());
        assertEquals(2, error.endLine());
        assertTrue(error.touchesLine(1));
        assertTrue(error.touchesLine(2));
        assertFalse(error.touchesLine(3));
        // From its start to the end of its first line, and on its last up to its end.
        assertFalse(error.covers(1, 3));
        assertTrue(error.covers(1, 4));
        assertTrue(error.covers(1, 100));
        assertTrue(error.covers(2, 0));
        assertTrue(error.covers(2, 1));
        assertFalse(error.covers(2, 2));
        assertFalse(error.covers(0, 4));

        EditorMark warning = marks.ofLine(3).getFirst();
        assertFalse(warning.covers(3, 0));
        assertTrue(warning.covers(3, 1));
        assertTrue(warning.covers(3, 2));
        assertFalse(warning.covers(3, 3));
    }

    @Test
    public void theListenersAreToldWhenTheMarksBecomeOthersAndOnlyThen() {
        decorator.diagnostics(List.of(decoration(1, 0, 3, TokenCategory.WARNING, "unused")));
        assertEquals(1, told);

        // The same marks at the same places, from another analysis: nothing to tell.
        decorator.diagnostics(List.of(decoration(1, 0, 3, TokenCategory.WARNING, "unused")));
        assertEquals(1, told);

        // Another message, another kind, another place: each is a change.
        decorator.diagnostics(List.of(decoration(1, 0, 3, TokenCategory.WARNING, "never read")));
        assertEquals(2, told);
        decorator.diagnostics(List.of(decoration(1, 0, 3, TokenCategory.ERROR, "never read")));
        assertEquals(3, told);
        decorator.diagnostics(List.of(decoration(1, 4, 7, TokenCategory.ERROR, "never read")));
        assertEquals(4, told);

        decorator.clearSearchDecorations(model);
        decorator.clearOccurrences(model);
        assertEquals(4, told);

        int[] other = new int[1];
        InvalidationListener listener = _ -> other[0]++;
        marks.addListener(listener);
        decorator.diagnostics(List.of());
        assertEquals(5, told);
        assertEquals(1, other[0]);
        marks.removeListener(listener);
        decorator.diagnostics(List.of(decoration(0, 0, 3, TokenCategory.ERROR, "e")));
        assertEquals(6, told);
        assertEquals(1, other[0]);
    }

    @Test
    public void theMarksFollowTheLinesAddedAndRemovedAboveThem() {
        decorator.diagnostics(List.of(decoration(2, 0, 5, TokenCategory.ERROR, "e")));
        decorator.applySearchDecorations(model, List.of(decoration(3, 0, 4, TokenCategory.SEARCH_MATCH, null)));
        EditorMark error = marks.ofLine(2).getFirst();
        told = 0;

        model.replace(null, TextPos.ZERO, TextPos.ZERO, "zero\nzero and a half\n");
        assertEquals(4, error.startLine());
        assertEquals(4, error.endLine());
        assertTrue(marks.ofLine(2).isEmpty());
        assertEquals(List.of(Kind.ERROR), kinds(marks.ofLine(4)));
        assertEquals(List.of(Kind.SEARCH_MATCH), kinds(marks.ofLine(5)));
        assertTrue(error.covers(4, 0));

        model.replace(null, TextPos.ZERO, TextPos.ofLeading(3, 0), "");
        assertEquals(1, error.startLine());
        assertEquals(List.of(Kind.ERROR), kinds(marks.ofLine(1)));
        assertEquals(List.of(Kind.SEARCH_MATCH), kinds(marks.ofLine(2)));

        // They are the same marks, only elsewhere: who places them by line follows the text.
        assertEquals(0, told);
    }

    @Test
    public void anEditDropsTheOccurrencesAndKeepsTheOtherMarks() {
        decorator.diagnostics(List.of(decoration(2, 0, 5, TokenCategory.ERROR, "e")));
        decorator.occurrences(model, List.of(decoration(1, 0, 3, TokenCategory.OCCURRENCE, null)));
        told = 0;

        model.replace(null, TextPos.ofLeading(0, 3), TextPos.ofLeading(0, 3), "!");
        assertEquals(List.of(Kind.ERROR), kinds(marks.all()));
        assertEquals(1, told);

        // With none to drop, an edit tells nothing.
        model.replace(null, TextPos.ofLeading(0, 4), TextPos.ofLeading(0, 4), "!");
        assertEquals(1, told);
    }

    private MarkedDecoration decoration(int line, int from, int to, TokenCategory category, String message) {
        return new MarkedDecoration(model.getMarker(TextPos.ofLeading(line, from)),
                model.getMarker(TextPos.ofLeading(line, to)), category.style(), message);
    }

    private static List<Kind> kinds(List<EditorMark> marks) {
        return marks.stream().map(EditorMark::kind).toList();
    }

    /** A decorator of a language with no tokens, which is handed diagnostics and occurrences as one with them is. */
    private static final class Decorator extends BaseSyntaxDecorator {

        Decorator(FileObject file) {
            super(file);
        }

        @Override
        protected BaseLexDecorationProcessor getLexProcessor(FileObject file) {
            return new BaseLexDecorationProcessor(new SourceContext(file, null)) {
                @Override
                protected List<List<LineDecoration>> analyze() {
                    return List.of();
                }
            };
        }

        void diagnostics(List<MarkedDecoration> diagnostics) {
            applyDiagnostics(diagnostics);
        }

        void occurrences(CodeTextModel model, List<MarkedDecoration> occurrences) {
            applyOccurrenceDecorations(model, occurrences);
        }
    }
}
