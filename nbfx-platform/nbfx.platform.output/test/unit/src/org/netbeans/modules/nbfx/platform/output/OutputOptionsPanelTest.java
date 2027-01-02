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
package org.netbeans.modules.nbfx.platform.output;

import java.util.prefs.Preferences;
import org.openide.util.NbPreferences;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import org.junit.Test;
import org.netbeans.api.nbfx.output.ConsolePanel;
import org.netbeans.api.nbfx.output.OutputKind;
import org.netbeans.modules.nbfx.platform.theme.NbfxTheme;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/** The Output page of the Options window sets the look the consoles share, and the consoles follow it. */
public class OutputOptionsPanelTest {

    private static final String ERROR = "-nbfx-output-error";
    private static final String TEXT = "-nbfx-output-text";

    /** The page shows the settings, and what is set in it is theirs only once applied. */
    @Test
    public void thePageShowsTheSettingsAndAppliesWhatIsSetInIt() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            OutputSettings settings = new OutputSettings();
            settings.fontSizeProperty().set(15);
            settings.wrapTextProperty().set(true);
            settings.lineLimitProperty().set(2000);
            settings.setColours(Map.of(ERROR, Color.web("#102030")));
            OutputOptionsPanel panel = new OutputOptionsPanel(settings);

            // A page that was never shown has nothing to apply.
            panel.sizeSpinner().getValueFactory().setValue(30);
            panel.apply();
            assertEquals(15, settings.fontSizeProperty().get(), 0);

            panel.load();
            assertEquals(OutputSettings.DEFAULT_FONT_FAMILY, panel.familyBox().getValue());
            assertEquals(OutputSettings.DEFAULT_FONT_FAMILY, panel.familyBox().getItems().get(0));
            assertEquals(Integer.valueOf(15), panel.sizeSpinner().getValue());
            assertTrue(panel.wrapBox().isSelected());
            assertEquals(Integer.valueOf(2000), panel.linesSpinner().getValue());
            assertEquals(Color.web("#102030"), panel.picker(ERROR).getValue());

            panel.familyBox().setValue("Serif");
            panel.sizeSpinner().getValueFactory().setValue(20);
            panel.wrapBox().setSelected(false);
            // Typed, and not entered.
            panel.linesSpinner().getEditor().setText("5,000");
            panel.picker(TEXT).setValue(Color.web("#445566"));
            assertEquals("not yet", 15, settings.fontSizeProperty().get(), 0);
            assertEquals("not yet", 2000, settings.lineLimitProperty().get());
            assertEquals(1, settings.coloursProperty().get().size());

            // Shown again, as with another page picked and this one after it: what was set stays.
            panel.load();
            assertEquals(Integer.valueOf(20), panel.sizeSpinner().getValue());

            panel.apply();
            assertEquals("Serif", settings.fontFamilyProperty().get());
            assertEquals(20, settings.fontSizeProperty().get(), 0);
            assertFalse(settings.wrapTextProperty().get());
            assertEquals(5000, settings.lineLimitProperty().get());
            assertEquals("-nbfx-output-text: #445566; -nbfx-output-error: #102030;", settings.colourStyle());

            // The lines kept stay within their limits, and what is no number is not a value.
            assertEquals("", panel.linesNoteText());
            panel.linesSpinner().getEditor().setText("7");
            assertEquals("said as it is typed", "At least 100 lines are kept", panel.linesNoteText());
            panel.apply();
            assertEquals(OutputSettings.MIN_LINE_LIMIT, settings.lineLimitProperty().get());
            assertEquals("100", panel.linesSpinner().getEditor().getText());
            assertEquals("and still said: the value is not what was typed", "At least 100 lines are kept", panel.linesNoteText());
            panel.linesSpinner().getEditor().setText("many");
            assertEquals("Not a number of lines", panel.linesNoteText());
            panel.apply();
            assertEquals(OutputSettings.MIN_LINE_LIMIT, settings.lineLimitProperty().get());
            assertEquals("100", panel.linesSpinner().getEditor().getText());
            assertEquals("Not a number of lines", panel.linesNoteText());
            panel.linesSpinner().getEditor().setText("99999999999");
            // The number is written as the language of the user writes it: 1,000,000 in one, 1.000.000 in another.
            String most = "At most " + NumberFormat.getInstance().format(OutputSettings.MAX_LINE_LIMIT) + " lines are kept";
            assertEquals(most, panel.linesNoteText());
            panel.apply();
            assertEquals("more than an int holds is still more than the most", OutputSettings.MAX_LINE_LIMIT, settings.lineLimitProperty().get());
            panel.linesSpinner().getEditor().setText("9".repeat(40));
            assertEquals("more than a long holds, too", most, panel.linesNoteText());
            panel.linesSpinner().getEditor().setText("-" + "9".repeat(40));
            assertEquals("At least 100 lines are kept", panel.linesNoteText());
            panel.linesSpinner().getEditor().setText("2,000");
            assertEquals("", panel.linesNoteText());
            panel.apply();
            assertEquals(2000, settings.lineLimitProperty().get());
            assertEquals("", panel.linesNoteText());

            // The colours of the theme again.
            panel.themeColoursButton().fire();
            assertEquals("not yet", 2, settings.coloursProperty().get().size());
            panel.apply();
            assertTrue(settings.coloursProperty().get().isEmpty());
            assertEquals("", settings.colourStyle());
            return null;
        });
    }

    /**
     * The colours picked are those of a theme: another theme has its own, or the theme's, and each
     * is kept under its theme.
     */
    @Test
    public void eachThemeHasTheColoursPickedForIt() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            Preferences saved = NbPreferences.root().node("nbfx/test/output-" + System.nanoTime());
            try {
                OutputSettings settings = new OutputSettings(saved);
                List<Map<String, Color>> told = new ArrayList<>();
                settings.coloursProperty().addListener((obs, was, now) -> told.add(now));

                settings.setTheme("light");
                assertEquals("light", settings.themeProperty().get());
                settings.setColours(Map.of(ERROR, Color.web("#102030")));
                assertEquals(1, told.size());
                // The same colours again draw nothing again.
                settings.setColours(Map.of(ERROR, Color.web("#102030")));
                assertEquals(1, told.size());

                settings.setTheme("dark");
                assertTrue("picked to be read on light, it is not the colour on dark", settings.coloursProperty().get().isEmpty());
                assertEquals("", settings.colourStyle());
                settings.setColours(Map.of(ERROR, Color.web("#AABBCC"), TEXT, Color.web("#DDEEFF")));
                settings.setTheme("light");
                assertEquals("-nbfx-output-error: #102030;", settings.colourStyle());
                settings.setTheme("dark");
                assertEquals("-nbfx-output-text: #DDEEFF; -nbfx-output-error: #AABBCC;", settings.colourStyle());

                assertEquals("#102030", saved.get("colour.light.error", null));
                assertEquals("#AABBCC", saved.get("colour.dark.error", null));
                assertEquals("#DDEEFF", saved.get("colour.dark.text", null));
                assertNull(saved.get("colour.light.text", null));

                // Read again, as at the next start.
                OutputSettings again = new OutputSettings(saved);
                assertTrue(again.coloursProperty().get().isEmpty());
                again.setTheme("dark");
                assertEquals(Map.of(ERROR, Color.web("#AABBCC"), TEXT, Color.web("#DDEEFF")), again.coloursProperty().get());
                again.setColours(Map.of(TEXT, Color.web("#DDEEFF")));
                assertNull(saved.get("colour.dark.error", null));
                assertEquals("#102030", saved.get("colour.light.error", null));
            } finally {
                try {
                    saved.removeNode();
                } catch (java.util.prefs.BackingStoreException ex) {
                    throw new AssertionError(ex);
                }
            }
            return null;
        });
    }

    /**
     * A colour picked can be dropped alone, and the page tells the colours picked from those of
     * the theme. With another theme while it is open, the page shows the colours of that theme.
     */
    @Test
    public void aColourPickedIsDroppedAloneAndThePageFollowsTheTheme() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            OutputSettings settings = new OutputSettings();
            settings.setTheme("light");
            settings.setColours(Map.of(ERROR, Color.web("#102030")));
            OutputOptionsPanel panel = new OutputOptionsPanel(settings);
            // In a window, as the page follows the theme only there.
            StackPane window = new StackPane(panel.getComponent());
            Scene scene = JavaFxTestSupport.themed(new Scene(window, 600, 500));
            panel.load();
            assertFalse("a colour picked can be dropped", panel.resetButton(ERROR).isDisable());
            assertTrue("a colour of the theme is not one picked", panel.resetButton(TEXT).isDisable());

            panel.picker(TEXT).setValue(Color.web("#445566"));
            assertFalse(panel.resetButton(TEXT).isDisable());
            panel.resetButton(ERROR).fire();
            assertTrue(panel.resetButton(ERROR).isDisable());
            assertNotEquals(Color.web("#102030"), panel.picker(ERROR).getValue());
            assertEquals("the other colour picked stays", Color.web("#445566"), panel.picker(TEXT).getValue());
            panel.apply();
            assertEquals(Map.of(TEXT, Color.web("#445566")), settings.coloursProperty().get());

            // Picked and not applied, for the theme that goes.
            panel.picker(ERROR).setValue(Color.web("#778899"));
            settings.setTheme("dark");
            assertTrue(panel.resetButton(ERROR).isDisable());
            assertTrue(panel.resetButton(TEXT).isDisable());
            panel.picker(ERROR).setValue(Color.web("#AABBCC"));
            panel.apply();
            assertEquals(Map.of(ERROR, Color.web("#AABBCC")), settings.coloursProperty().get());
            settings.setTheme("light");
            assertEquals("what was not applied was dropped", Map.of(TEXT, Color.web("#445566")), settings.coloursProperty().get());
            assertEquals(Color.web("#445566"), panel.picker(TEXT).getValue());
            assertTrue(panel.resetButton(ERROR).isDisable());

            // Out of its window the page follows nothing, and back in one it has the theme there is.
            window.getChildren().clear();
            settings.setTheme("dark");
            assertFalse("as it was left", panel.resetButton(TEXT).isDisable());
            window.getChildren().add(panel.getComponent());
            assertTrue(panel.resetButton(TEXT).isDisable());
            assertFalse(panel.resetButton(ERROR).isDisable());
            assertEquals(Color.web("#AABBCC"), panel.picker(ERROR).getValue());
            assertNotNull(scene);
            return null;
        });
    }

    /** What is set and not applied is gone with Cancel: the page shows the settings again. */
    @Test
    public void cancelDropsWhatWasSet() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            OutputSettings settings = new OutputSettings();
            OutputOptionsPanel panel = new OutputOptionsPanel(settings);
            panel.load();
            panel.sizeSpinner().getValueFactory().setValue(22);
            panel.picker(ERROR).setValue(Color.RED);
            panel.cancel();
            panel.apply();
            assertEquals(OutputSettings.DEFAULT_FONT_SIZE, settings.fontSizeProperty().get(), 0);
            assertTrue(settings.coloursProperty().get().isEmpty());
            panel.load();
            assertEquals(Integer.valueOf((int) OutputSettings.DEFAULT_FONT_SIZE), panel.sizeSpinner().getValue());
            panel.apply();
            assertTrue("a colour of the theme is not one picked", settings.coloursProperty().get().isEmpty());
            return null;
        });
    }

    /** A colour that was not picked is shown as the theme of the window has it. */
    @Test
    public void aColourNotPickedIsShownAsThatOfTheTheme() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            OutputSettings settings = new OutputSettings();
            settings.setColours(Map.of(ERROR, Color.web("#102030")));
            OutputOptionsPanel panel = new OutputOptionsPanel(settings);
            Scene scene = new Scene(new StackPane(panel.getComponent()), 600, 500);
            NbfxTheme.apply(scene);
            panel.load();
            assertEquals(Color.web("#102030"), panel.picker(ERROR).getValue());
            Color success = panel.picker("-nbfx-output-success").getValue();
            Color text = panel.picker(TEXT).getValue();
            assertNotEquals("the colours of the theme, each its own", success, text);
            // Read from the theme, they are not colours the user picked.
            panel.apply();
            assertEquals(1, settings.coloursProperty().get().size());
            return null;
        });
    }

    /** A console is in the font of the settings, and its text in the colours picked in place of the theme's. */
    @Test
    public void aConsoleIsInTheFontAndTheColoursOfTheSettings() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            ConsoleRegistry output = new ConsoleRegistry();
            OutputSettings settings = new OutputSettings();
            OutputView view = new OutputView(output, settings);
            Stage stage = new Stage();
            Scene scene = new Scene(view, 600, 300);
            NbfxTheme.apply(scene);
            stage.setScene(scene);
            stage.show();
            try {
                ConsolePanel run = output.console("Run");
                run.append("plain\n");
                run.append("boom\n", OutputKind.ERROR);
                ConsolePane pane = (ConsolePane) view.tabs().getTabs().get(0).getContent();
                ConsoleTextModel model = pane.textModel();
                assertTrue(model.inlineStyle(0, 0), model.inlineStyle(0, 0).contains("-fx-font-family: \"Monospaced\";"));
                pulse(view);
                Color themed = (Color) text(view, "boom").getFill();

                settings.fontFamilyProperty().set("Serif");
                assertTrue(model.inlineStyle(0, 0), model.inlineStyle(0, 0).contains("-fx-font-family: \"Serif\";"));

                Color picked = Color.web("#123456");
                assertNotEquals(themed, picked);
                settings.setColours(Map.of(ERROR, picked));
                assertEquals("-nbfx-output-error: #123456;", pane.textArea().getStyle());
                // The text is still told its colour by the token: the token is what changed.
                assertTrue(model.inlineStyle(1, 0), model.inlineStyle(1, 0).contains("-fx-fill: -nbfx-output-error;"));
                pulse(view);
                assertEquals(picked, text(view, "boom").getFill());
                assertNotEquals(picked, text(view, "plain").getFill());

                settings.setColours(Map.of());
                assertEquals("", pane.textArea().getStyle());
                pulse(view);
                assertEquals(themed, text(view, "boom").getFill());
            } finally {
                stage.hide();
            }
            return null;
        });
    }

    private static void pulse(Parent root) {
        root.applyCss();
        root.layout();
        root.applyCss();
    }

    /** The node drawing {@code content} under {@code root}. */
    private static Text text(Parent root, String content) {
        List<Text> found = new ArrayList<>();
        collect(root, content, found);
        assertEquals("the text '" + content + "'", 1, found.size());
        return found.get(0);
    }

    private static void collect(Node node, String content, List<Text> found) {
        if (node instanceof Text text && content.equals(text.getText())) {
            found.add(text);
        }
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                collect(child, content, found);
            }
        }
    }
}
