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

import org.netbeans.api.nbfx.editor.EditorMark;
import org.netbeans.api.nbfx.editor.EditorMarks;
import org.netbeans.api.nbfx.editor.HyperlinkProvider;
import org.netbeans.api.nbfx.editor.FoldRegion;
import org.netbeans.api.nbfx.editor.LineDecoration;
import org.netbeans.api.nbfx.editor.MarkedDecoration;
import org.netbeans.api.nbfx.editor.TokenCategory;
import org.netbeans.api.nbfx.editor.SourceUtils;
import org.netbeans.api.nbfx.editor.TextPosResult;
import jfx.incubator.scene.control.richtext.SyntaxDecorator;
import jfx.incubator.scene.control.richtext.SelectionSegment;
import jfx.incubator.scene.control.richtext.Marker;
import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.CodeTextModel;
import jfx.incubator.scene.control.richtext.model.RichParagraph;
import org.openide.filesystems.FileObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Base class of the language-specific {@link SyntaxDecorator}s used by the {@link CodeEditor}.
 * It owns the file's {@link BaseLexDecorationProcessor} and implements the caret-driven API the
 * editor calls without knowing the language with lex-based defaults: line decorations,
 * source refresh and cache invalidation, brace-match and mark-occurrences highlights —
 * sharing the caret-highlight bookkeeping: the
 * current brace / occurrence {@link MarkedDecoration}s, their compare-swap-fire
 * update, and their per-line overlay used from {@code createRichParagraph}.
 *
 * <p>It also keeps the {@link #marks() marks} of the document: the occurrences and the search
 * matches it is given, and the diagnostics a language hands it with {@link #applyDiagnostics}.</p>
 *
 * <p>All public methods must be called on the JavaFX Application Thread.</p>
 */
public abstract class BaseSyntaxDecorator implements SyntaxDecorator {

    /** The lex decoration processor matching the file's language. */
    protected final BaseLexDecorationProcessor lexProcessor;

    private List<MarkedDecoration> braceDecorations = List.of();
    private List<MarkedDecoration> occurrenceDecorations = List.of();
    private List<MarkedDecoration> searchDecorations = List.of();
    /** The link shown while the shortcut key is held over an identifier: its start and end, or {@code null}. */
    private TextPos[] hyperlink;
    /** The selected occurrence left un-highlighted so the selection colour stays visible; {@code null} for none. */
    private SelectionSegment occurrenceExclusion;
    /** The last occurrences as computed, before the exclusion is applied. */
    private List<MarkedDecoration> allOccurrenceDecorations = List.of();
    /** What the document has of errors, warnings, occurrences and search matches, for who shows them all. */
    private final DecoratorMarks marks = new DecoratorMarks();

    protected BaseSyntaxDecorator(FileObject fo) {
        this.lexProcessor = getLexProcessor(fo);
    }

    protected abstract BaseLexDecorationProcessor getLexProcessor(FileObject fo);

    /**
     * Builds the styled paragraph for the given index: refreshes the cached source
     * when needed and renders the language's {@link #lineDecorations} on the text.
     */
    @Override
    public final RichParagraph createRichParagraph(CodeTextModel model, int index) {
        String text = Objects.requireNonNull(model).getPlainText(index);
        if (text == null || text.isEmpty()) {
            return RichParagraph.builder().build();
        }
        ensureSource(model);
        return LineDecoration.getRichParagraph(text, withHyperlink(index, text, lineDecorations(index, text)));
    }

    /**
     * Shows {@code start} to {@code end} as a link - the identifier under the mouse while the
     * shortcut key is held - instead of its text style, refreshing its paragraph; {@code null}s
     * show none. There is one link at a time.
     */
    public final void setHyperlink(CodeTextModel model, TextPos start, TextPos end) {
        TextPos[] previous = hyperlink;
        if (start == null || end == null) {
            hyperlink = null;
        } else if (previous != null && previous[0].equals(start) && previous[1].equals(end)) {
            return;
        } else {
            hyperlink = new TextPos[] {start, end};
        }
        if (previous != null) {
            fireCaretHighlightChange(model, new int[] {previous[0].index(), previous[1].index()});
        }
        if (hyperlink != null) {
            fireCaretHighlightChange(model, new int[] {start.index(), end.index()});
        }
    }

    /**
     * What the lexer makes of the text at {@code column} of paragraph {@code index}: a comment, a
     * string or character literal, else code (which includes what the lexer does not style).
     */
    public final HyperlinkProvider.TextKind textKindAt(int index, int column) {
        for (LineDecoration decoration : lexProcessor.getLineDecorations(index)) {
            if (decoration.start() <= column && column < decoration.end()) {
                String style = decoration.style();
                if (TokenCategory.COMMENT.style().equals(style)) {
                    return HyperlinkProvider.TextKind.COMMENT;
                }
                if (TokenCategory.STRING.style().equals(style)) {
                    return HyperlinkProvider.TextKind.LITERAL;
                }
            }
        }
        return HyperlinkProvider.TextKind.CODE;
    }

    /** Removes the link shown by {@link #setHyperlink}, if any. */
    public final void clearHyperlink(CodeTextModel model) {
        setHyperlink(model, null, null);
    }

    /** {@code decorations} with the link's text style over the span of the link on this line, when it has one. */
    private List<LineDecoration> withHyperlink(int index, String text, List<LineDecoration> decorations) {
        TextPos[] link = hyperlink;
        if (link == null || link[0].index() > index || link[1].index() < index) {
            return decorations;
        }
        int start = link[0].index() == index ? link[0].offset() : 0;
        int end = link[1].index() == index ? link[1].offset() : text.length();
        if (start >= end) {
            return decorations;
        }
        List<LineDecoration> textStyles = new ArrayList<>();
        List<LineDecoration> overlays = new ArrayList<>();
        for (LineDecoration decoration : decorations) {
            (TokenCategory.isOverlayStyle(decoration.style()) ? overlays : textStyles).add(decoration);
        }
        List<LineDecoration> linked = new ArrayList<>(LineDecoration.mergeDecorations(
                List.of(new LineDecoration(start, end, TokenCategory.HYPERLINK.style())), textStyles));
        linked.addAll(overlays);
        return linked;
    }

    /** The foldable regions of the model's current text; see {@link BaseLexDecorationProcessor#foldRegions()}. */
    public List<FoldRegion> foldRegions(CodeTextModel model) {
        ensureSource(model);
        return lexProcessor.foldRegions();
    }

    /** Refreshes the cached source from the model when it was invalidated. */
    protected void ensureSource(CodeTextModel model) {
        if (lexProcessor.source() == null) {
            lexProcessor.setSource(SourceUtils.getFullText(model));
        }
    }

    /**
     * Returns every decoration of the given paragraph — the language's text styles
     * plus the {@link #caretOverlays} — in the order they must be rendered. The
     * default merges the lex decorations with the caret overlays; languages with
     * extra decoration sources (e.g. Java semantic highlights) override it.
     *
     * @param index the paragraph index
     * @param text  the (non-empty) paragraph text
     */
    protected List<LineDecoration> lineDecorations(int index, String text) {
        List<LineDecoration> lexDecorations = lexProcessor.getLineDecorations(index);
        List<LineDecoration> caretOverlays = caretOverlays(index, text.length());
        if (caretOverlays.isEmpty()) {
            return lexDecorations;
        }
        List<LineDecoration> decorations = new ArrayList<>(lexDecorations);
        decorations.addAll(caretOverlays);
        return decorations;
    }

    /**
     * Invalidates the lex processor's caches and drops the caret highlights when the
     * document content changes; they are lazily rebuilt on the next access.
     */
    @Override
    public void handleChange(CodeTextModel model, TextPos start, TextPos end,
            int charsTop, int linesAdded, int charsBottom) {
        lexProcessor.invalidate();
        resetCaretDecorations();
        hyperlink = null;
    }

    /**
     * Triggers a background semantic analysis of the full source; no-op for
     * languages without one.
     */
    public void analyzeInBackground(CodeTextModel model) {
    }

    /**
     * Recomputes the brace-match highlight for the caret position from the lex
     * processor's brace matching.
     */
    public void updateBraceMatch(CodeTextModel model, TextPos caret) {
        if (model == null || caret == null) {
            return;
        }
        ensureSource(model);
        applyBraceDecorations(model,
                TextPosResult.toMarkedDecorations(lexProcessor.findBraceMatchResults(caret), model));
    }

    /**
     * Recomputes the mark-occurrences highlight for the caret position from the lex
     * processor's occurrences; languages that compute them semantically override it.
     */
    public void updateOccurrencesInBackground(CodeTextModel model, TextPos caret) {
        if (model == null || caret == null) {
            return;
        }
        ensureSource(model);
        applyOccurrenceDecorations(model,
                TextPosResult.toMarkedDecorations(lexProcessor.findOccurrenceResults(caret), model));
    }

    /**
     * Clears any active brace-match highlight and refreshes the previously
     * affected paragraphs.
     */
    public void clearBraceMatch(CodeTextModel model) {
        applyBraceDecorations(model, List.of());
    }

    /**
     * Clears any active mark-occurrences highlights and refreshes the previously
     * affected paragraphs.
     */
    public void clearOccurrences(CodeTextModel model) {
        applyOccurrenceDecorations(model, List.of());
    }

    /**
     * What starts the comment a line of this language is put in - {@code //} for Java,
     * {@code <!--} for XML - or {@code null}, the default, for a language with none: its lines
     * are then neither commented nor uncommented.
     *
     * @since 1.9
     */
    public String getLineCommentPrefix() {
        return null;
    }

    /**
     * What ends the comment a line is put in, for a language whose comments are closed -
     * {@code -->} for XML, {@code *}{@code /} for CSS; empty, the default, for one whose
     * comments end with the line.
     *
     * @since 1.9
     */
    public String getLineCommentSuffix() {
        return "";
    }

    /**
     * The marks of the document: its errors and warnings, the occurrences of the identifier at
     * the caret and the matches of the search, all at once and with a listener for when they
     * become others.
     *
     * @return the marks, the same for the life of the decorator
     * @since 1.10
     */
    public final EditorMarks marks() {
        return marks;
    }

    /**
     * Replaces the errors and warnings among the {@link #marks() marks} with those of an analysis
     * of the text: an {@linkplain EditorMark.Kind#ERROR error} for each decoration in the style
     * of {@link TokenCategory#ERROR}, a {@linkplain EditorMark.Kind#WARNING warning} for any
     * other. It does not paint them: the language renders its diagnostics with its other
     * decorations, and fires the style change. A language without diagnostics never calls it.
     *
     * @param diagnostics the decorations of the errors and warnings, each with its message
     * @since 1.10
     */
    protected final void applyDiagnostics(List<MarkedDecoration> diagnostics) {
        marks.set(DecoratorMarks.Source.DIAGNOSTICS, diagnostics, decoration ->
                TokenCategory.ERROR.style().equals(decoration.style()) ? EditorMark.Kind.ERROR : EditorMark.Kind.WARNING);
    }

    /**
     * Replaces the brace-match decorations, firing a targeted style change for the
     * affected paragraphs when they differ from the current ones.
     */
    protected final void applyBraceDecorations(CodeTextModel model, List<MarkedDecoration> newDecorations) {
        if (MarkedDecoration.sameDecorations(newDecorations, braceDecorations)) {
            return;
        }
        int[] range = MarkedDecoration.lineRange(braceDecorations, newDecorations);
        braceDecorations = newDecorations;
        fireCaretHighlightChange(model, range);
    }

    /**
     * Replaces the mark-occurrences decorations, firing a targeted style change for
     * the affected paragraphs when they differ from the current ones.
     */
    /**
     * Leaves the occurrence equal to {@code selection} out of the highlights (the double-clicked
     * identifier keeps the selection colour, as in NetBeans); {@code null} highlights them all.
     * Re-filters the current occurrences at once (so a Find Next landing on a marked occurrence
     * does not show it green until the occurrences are recomputed) and the next ones as they come.
     */
    public final void setOccurrenceExclusion(CodeTextModel model, SelectionSegment selection) {
        if (Objects.equals(occurrenceExclusion, selection)) {
            return;
        }
        occurrenceExclusion = selection;
        applyOccurrenceDecorations(model, allOccurrenceDecorations);
    }

    protected final void applyOccurrenceDecorations(CodeTextModel model, List<MarkedDecoration> newDecorations) {
        allOccurrenceDecorations = newDecorations;
        // Every occurrence is a mark, the selected one too: it is only not painted over the selection.
        marks.set(DecoratorMarks.Source.OCCURRENCES, newDecorations, _ -> EditorMark.Kind.OCCURRENCE);
        SelectionSegment excluded = occurrenceExclusion;
        if (excluded != null && !newDecorations.isEmpty()) {
            newDecorations = newDecorations.stream()
                    .filter(d -> !(matches(d.start(), excluded.getMin()) && matches(d.end(), excluded.getMax())))
                    .toList();
        }
        if (MarkedDecoration.sameDecorations(newDecorations, occurrenceDecorations)) {
            return;
        }
        int[] range = MarkedDecoration.lineRange(occurrenceDecorations, newDecorations);
        occurrenceDecorations = newDecorations;
        fireCaretHighlightChange(model, range);
    }

    private static boolean matches(Marker marker, TextPos pos) {
        return marker.getIndex() == pos.index() && marker.getOffset() == pos.offset();
    }

    /**
     * Replaces the search bar's match highlights, firing a targeted style change for the
     * affected paragraphs when they differ from the current ones. Unlike the caret highlights
     * they survive edits (their markers follow the text) until replaced or cleared.
     */
    public final void applySearchDecorations(CodeTextModel model, List<MarkedDecoration> newDecorations) {
        if (MarkedDecoration.sameDecorations(newDecorations, searchDecorations)) {
            return;
        }
        int[] range = MarkedDecoration.lineRange(searchDecorations, newDecorations);
        searchDecorations = newDecorations;
        marks.set(DecoratorMarks.Source.SEARCH, newDecorations, _ -> EditorMark.Kind.SEARCH_MATCH);
        fireCaretHighlightChange(model, range);
    }

    /** Clears the search bar's match highlights and refreshes the paragraphs they covered. */
    public final void clearSearchDecorations(CodeTextModel model) {
        applySearchDecorations(model, List.of());
    }

    /** The search bar's current match highlights (empty when the bar is closed or highlighting is off). */
    public final List<MarkedDecoration> searchDecorations() {
        return searchDecorations;
    }

    /**
     * Drops the brace / occurrence decorations without firing a style change (they are recomputed
     * on the next caret update); called from {@code handleChange} when the text changed. The
     * occurrences leave the {@link #marks() marks} too, and their listeners are told.
     */
    protected final void resetCaretDecorations() {
        braceDecorations = List.of();
        occurrenceDecorations = List.of();
        allOccurrenceDecorations = List.of();
        marks.set(DecoratorMarks.Source.OCCURRENCES, List.of(), _ -> EditorMark.Kind.OCCURRENCE);
    }

    /**
     * Returns the line-local brace, occurrence and search-match overlays for a paragraph, to be
     * appended after the language's text-style decorations in
     * {@code createRichParagraph}.
     */
    protected final List<LineDecoration> caretOverlays(int lineIndex, int lineLength) {
        if (braceDecorations.isEmpty() && occurrenceDecorations.isEmpty() && searchDecorations.isEmpty()) {
            return List.of();
        }
        List<LineDecoration> overlays = new ArrayList<>();
        for (MarkedDecoration decoration : braceDecorations) {
            if (decoration.touchesLine(lineIndex)) {
                overlays.add(decoration.toLineLocal(lineIndex, lineLength));
            }
        }
        for (MarkedDecoration decoration : occurrenceDecorations) {
            if (decoration.touchesLine(lineIndex)) {
                overlays.add(decoration.toLineLocal(lineIndex, lineLength));
            }
        }
        for (MarkedDecoration decoration : searchDecorations) {
            if (decoration.touchesLine(lineIndex)) {
                overlays.add(decoration.toLineLocal(lineIndex, lineLength));
            }
        }
        return overlays;
    }

    /** Fires a style-change event for the given {@code [minLine, maxLine]} range. */
    protected final void fireCaretHighlightChange(CodeTextModel model, int[] range) {
        if (model == null || range == null) {
            return;
        }
        int minLine = range[0];
        int maxLine = Math.clamp(model.size() - 1, 0, range[1]);
        String last = model.getPlainText(maxLine);
        model.fireStyleChangeEvent(
                TextPos.ofLeading(minLine, 0),
                TextPos.ofLeading(maxLine, last == null ? 0 : last.length()));
    }
}
