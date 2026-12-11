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

import org.netbeans.api.nbfx.editor.EditorAnnotation;
import org.netbeans.api.nbfx.editor.EditorMark;
import org.netbeans.api.nbfx.editor.EditorMarks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Cursor;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.StackPane;
import jfx.incubator.scene.control.richtext.Marker;
import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.CodeTextModel;

import java.text.DecimalFormat;
import java.util.Arrays;

import javafx.beans.binding.Bindings;
import javafx.beans.binding.DoubleBinding;
import javafx.beans.property.ObjectProperty;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.text.Font;
import jfx.incubator.scene.control.richtext.SideDecorator;

/**
 * A {@link SideDecorator} that shows line numbers (like the built-in
 * {@code LineNumberDecorator}) but shows a glyph in place of the number of a line that has one,
 * as NetBeans does: that of an error or of a warning, with their messages in its tooltip, or that
 * of its {@link EditorAnnotation}.
 */
public class MarkLineNumberDecorator implements SideDecorator {

    private static final DecimalFormat FORMAT = new DecimalFormat("###0");

    /** The side of the glyphs, and the width the gutter keeps for them when line numbers are hidden. */
    private static final double BADGE_SIZE = 16;
    /** The room a glyph leaves in the height of its line, over and under it together. */
    private static final double GLYPH_MARGIN = 2;

    private final EditorMarks marks;
    private final ObjectProperty<Font> fontProperty;

    private boolean showLineNumbers = true;
    /** The annotations, on markers so they follow the text's edits. */
    private final List<PlacedAnnotation> annotations = new ArrayList<>();

    private record PlacedAnnotation(Marker marker, EditorAnnotation annotation) {
    }

    /**
     * @param marks           the marks of the document, with its errors and warnings
     * @param fontProperty    the CodeArea font property to bind label fonts to
     */
    public MarkLineNumberDecorator(EditorMarks marks, ObjectProperty<Font> fontProperty) {
        this.marks = marks;
        this.fontProperty = fontProperty;
    }

    /** Sets whether line numbers are shown.*/
    public void setShowLineNumbers(boolean showLineNumbers) {
        this.showLineNumbers = showLineNumbers;
    }

    /** Replaces the annotations shown, each kept on a marker of {@code model} at its line. */
    public void setAnnotations(CodeTextModel model, List<EditorAnnotation> newAnnotations) {
        annotations.clear();
        for (EditorAnnotation annotation : newAnnotations) {
            if (annotation.line() < model.size()) {
                annotations.add(new PlacedAnnotation(model.getMarker(TextPos.ofLeading(annotation.line(), 0)), annotation));
            }
        }
    }

    private EditorAnnotation annotationAt(int index) {
        for (PlacedAnnotation placed : annotations) {
            if (placed.marker().getIndex() == index) {
                return placed.annotation();
            }
        }
        return null;
    }

    @Override
    public double getPrefWidth(double viewWidth) {
        return 0;
    }

    @Override
    public Node getMeasurementNode(int index) {
        if (!showLineNumbers) {
            // No numbers to take the glyphs' place: room for a glyph all the same, there or not,
            // so that the text does not move when the first one comes.
            return spacer();
        }
        String s = FORMAT.format(index + 300);
        char[] cs = new char[s.length()];
        Arrays.fill(cs, '8');
        return createNode(new String(cs), -1, List.of());
    }

    @Override
    public Node getNode(int index) {
        return createNode(FORMAT.format(index + 1), index, diagnosticsOn(index));
    }

    /** The errors and warnings on a line, in the order of the text. */
    private List<EditorMark> diagnosticsOn(int index) {
        return marks.ofLine(index).stream().filter(mark -> mark.kind().isDiagnostic()).toList();
    }

    /** As wide as a glyph, and empty: the cell of a line with nothing to show when the numbers are hidden. */
    private static Region spacer() {
        Region spacer = new Region();
        spacer.getStyleClass().add("line-number-decorator");
        spacer.setMinSize(BADGE_SIZE, 1);
        spacer.setPrefSize(BADGE_SIZE, 1);
        return spacer;
    }

    private Node createNode(String text, int index, List<EditorMark> diagnostics) {
        // The line is shown as the most severe of what it has: an error, else a warning.
        EditorMark.Kind severity = diagnostics.stream()
                .map(EditorMark::kind).max(Comparator.naturalOrder()).orElse(null);
        EditorAnnotation annotation = index < 0 ? null : annotationAt(index);
        if (severity == null && !showLineNumbers && annotation == null) {
            return spacer();
        }

        HBox container = new HBox();
        container.getStyleClass().add("line-number-decorator");
        container.setAlignment(Pos.CENTER_RIGHT);
        container.setMinSize(BADGE_SIZE, 1);
        container.setPrefSize(BADGE_SIZE, 1);
        container.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);

        if (severity != null || annotation != null) {
            // The line's glyph takes the place of its number, at the right, as in NetBeans. That
            // of an error or a warning comes before that of an annotation, which is still told of
            // in the tooltip, and still done by a click.
            StackPane badge = new StackPane();
            badge.getStyleClass().add("annotation-badge");
            if (severity != null) {
                badge.getStyleClass().add("diagnostic-glyph");
            }
            // As wide as a glyph, and as high as the line is, which is for the font to say.
            badge.setMinSize(BADGE_SIZE, 1);
            badge.setPrefSize(BADGE_SIZE, 1);
            badge.setMaxSize(BADGE_SIZE, Double.MAX_VALUE);
            ImageView glyph = new ImageView(severity != null ? glyph(severity) : annotation.icon());
            // The glyph within its line, with a little room over and under it: at its full size
            // it would reach into the lines next to it, and touch their glyphs.
            DoubleBinding side = Bindings.createDoubleBinding(() -> {
                double height = container.getHeight();
                return height <= 0 ? BADGE_SIZE : Math.clamp(height - GLYPH_MARGIN, 1, BADGE_SIZE);
            }, container.heightProperty());
            glyph.fitWidthProperty().bind(side);
            glyph.fitHeightProperty().bind(side);
            glyph.setPreserveRatio(true);
            glyph.setSmooth(true);
            badge.getChildren().add(glyph);
            String told = tooltipText(diagnostics, annotation);
            if (told != null) {
                Tooltip tooltip = new Tooltip();
                DiagnosticsSupport.say(tooltip, told);
                Tooltip.install(badge, tooltip);
                badge.setAccessibleText(told);
            }
            if (annotation != null && annotation.action() != null) {
                badge.setCursor(Cursor.HAND);
                badge.setOnMouseClicked(e -> {
                    if (e.getButton() == MouseButton.PRIMARY) {
                        Bounds bounds = badge.localToScreen(badge.getBoundsInLocal());
                        annotation.action().accept(bounds == null
                                ? new Point2D(e.getScreenX(), e.getScreenY())
                                : new Point2D(bounds.getMaxX(), bounds.getMaxY()));
                        e.consume();
                    }
                });
            }
            container.getChildren().add(badge);
            container.setPrefWidth(-1);
        } else if (showLineNumbers) {
            Label numberLabel = new Label(text);
            numberLabel.getStyleClass().add("line-number-decorator-label");
            numberLabel.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
            numberLabel.setMinHeight(1);
            numberLabel.setPrefHeight(1);
            numberLabel.setAlignment(Pos.CENTER_RIGHT);
            numberLabel.setOpacity(1.0);
            if (fontProperty != null) {
                numberLabel.fontProperty().bind(fontProperty);
            }
            HBox.setHgrow(numberLabel, Priority.ALWAYS);
            container.getChildren().add(numberLabel);
            container.setPrefWidth(-1);
        }
        return container;
    }

    /**
     * What the glyph of a line says: the messages of its errors and warnings, each apart, and
     * then what its annotation says; {@code null} when none of them says anything.
     */
    static String tooltipText(List<EditorMark> diagnostics, EditorAnnotation annotation) {
        List<String> told = new ArrayList<>();
        for (EditorMark diagnostic : diagnostics) {
            if (diagnostic.message() != null) {
                told.add(diagnostic.message());
            }
        }
        if (annotation != null && annotation.tooltip() != null) {
            told.add(annotation.tooltip());
        }
        return told.isEmpty() ? null : String.join("\n\n", told);
    }

    /** The glyph of a line with an error, or with a warning and no error: those of NetBeans' hints. */
    static Image glyph(EditorMark.Kind severity) {
        return severity == EditorMark.Kind.ERROR ? Glyphs.ERROR : Glyphs.WARNING;
    }

    /** Loaded when the first line with a diagnostic is shown, and shared by every gutter. */
    private static final class Glyphs {

        static final Image ERROR = load("error-glyph.png");
        static final Image WARNING = load("warning-glyph.png");

        private static Image load(String name) {
            return new Image(Objects.requireNonNull(MarkLineNumberDecorator.class.getResource(name), name).toExternalForm());
        }
    }
}
