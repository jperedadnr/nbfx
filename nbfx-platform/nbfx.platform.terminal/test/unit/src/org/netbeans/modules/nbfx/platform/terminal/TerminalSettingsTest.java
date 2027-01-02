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

import java.util.Map;
import java.util.prefs.Preferences;
import javafx.scene.Scene;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import org.junit.After;
import org.junit.Test;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;
import org.openide.util.NbPreferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** The settings the terminals share, and the Terminal page of the Options window that sets them. */
public class TerminalSettingsTest {

    @After
    public void hide() throws InterruptedException {
        JavaFxTestSupport.hideWindows();
    }

    @Test
    public void theFontGrowsAndShrinksWithinItsLimits() {
        TerminalSettings settings = new TerminalSettings();
        assertEquals(TerminalSettings.DEFAULT_FONT_SIZE, settings.fontSizeProperty().get(), 0);
        settings.largerFont();
        assertEquals(TerminalSettings.DEFAULT_FONT_SIZE + 1, settings.fontSizeProperty().get(), 0);
        settings.fontSizeProperty().set(TerminalSettings.MAX_FONT_SIZE);
        settings.largerFont();
        assertEquals(TerminalSettings.MAX_FONT_SIZE, settings.fontSizeProperty().get(), 0);
        settings.fontSizeProperty().set(TerminalSettings.MIN_FONT_SIZE);
        settings.smallerFont();
        assertEquals(TerminalSettings.MIN_FONT_SIZE, settings.fontSizeProperty().get(), 0);
        assertEquals(TerminalSettings.MIN_HISTORY, TerminalSettings.clampHistory(3));
        assertEquals(TerminalSettings.MAX_HISTORY, TerminalSettings.clampHistory(Integer.MAX_VALUE));
        assertEquals(TerminalSettings.DEFAULT_FONT_FAMILY, TerminalSettings.family("  "));
        assertEquals("Menlo", TerminalSettings.family(" Menlo "));
    }

    @Test
    public void theColoursPickedAreThoseOfOneThemeAndAreKept() throws Exception {
        Preferences saved = NbPreferences.root().node("nbfx/test/terminal-" + System.nanoTime());
        try {
            TerminalSettings settings = new TerminalSettings(saved);
            settings.setTheme("light");
            settings.setColours(Map.of(TerminalSettings.BACKGROUND, Color.web("#102030"), "no-such", Color.RED));
            assertEquals(Map.of(TerminalSettings.BACKGROUND, Color.web("#102030")), settings.coloursProperty().get());
            assertEquals("#102030", saved.get("colour.light.background", null));
            // Another theme has its own, and none yet.
            settings.setTheme("dark");
            assertEquals(Map.of(), settings.coloursProperty().get());
            settings.setColours(Map.of(TerminalSettings.FOREGROUND, Color.web("#EEEEEE")));
            settings.setTheme("light");
            assertEquals(Map.of(TerminalSettings.BACKGROUND, Color.web("#102030")), settings.coloursProperty().get());
            // Read again as they were kept.
            TerminalSettings again = new TerminalSettings(saved);
            again.setTheme("dark");
            assertEquals(Map.of(TerminalSettings.FOREGROUND, Color.web("#EEEEEE")), again.coloursProperty().get());
            // A colour dropped is no longer kept.
            settings.setColours(Map.of());
            assertNull(saved.get("colour.light.background", null));
        } finally {
            saved.removeNode();
        }
    }

    @Test
    public void thePageShowsTheSettingsAndAppliesWhatIsSetInIt() throws Exception {
        TerminalSettings settings = new TerminalSettings();
        settings.setColours(Map.of(TerminalSettings.SELECTION, Color.web("#336699")));
        JavaFxTestSupport.onFx(() -> {
            TerminalOptionsPanel page = new TerminalOptionsPanel(settings);
            Stage stage = new Stage();
            stage.setScene(new Scene((javafx.scene.Parent) page.getComponent(), 600, 400));
            stage.show();
            page.load();
            assertEquals(TerminalSettings.DEFAULT_FONT_FAMILY, page.familyBox().getValue());
            assertEquals(13, (int) page.sizeSpinner().getValue());
            assertEquals(TerminalSettings.DEFAULT_HISTORY, (int) page.historySpinner().getValue());
            assertEquals(Color.web("#336699"), page.picker(TerminalSettings.SELECTION).getValue());
            assertTrue("programs run in the terminal unless the user says otherwise", page.runInTerminalBox().isSelected());
            assertFalse(page.resetButton(TerminalSettings.SELECTION).isDisabled());
            assertTrue("a colour of the theme has nothing to reset", page.resetButton(TerminalSettings.BACKGROUND).isDisabled());
            assertEquals("the colour of the theme, with none picked", Color.WHITE,
                    page.picker(TerminalSettings.BACKGROUND).getValue());

            page.sizeSpinner().getValueFactory().setValue(16);
            page.historySpinner().getEditor().setText("2,500");
            page.runInTerminalBox().setSelected(false);
            page.picker(TerminalSettings.BACKGROUND).setValue(Color.web("#000022"));
            page.resetButton(TerminalSettings.SELECTION).fire();
            // Nothing is the terminals' before it is applied.
            assertEquals(13, settings.fontSizeProperty().get(), 0);
            page.apply();
            assertEquals(16, settings.fontSizeProperty().get(), 0);
            assertEquals(2500, settings.historyProperty().get());
            assertFalse(settings.runInTerminalProperty().get());
            assertEquals(Map.of(TerminalSettings.BACKGROUND, Color.web("#000022")), settings.coloursProperty().get());

            page.themeColoursButton().fire();
            page.apply();
            assertEquals(Map.of(), settings.coloursProperty().get());
        });
    }
}
