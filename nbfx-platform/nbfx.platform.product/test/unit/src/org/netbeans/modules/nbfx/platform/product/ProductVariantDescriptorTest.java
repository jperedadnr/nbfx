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
package org.netbeans.modules.nbfx.platform.product;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.StringReader;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.Test;
import org.netbeans.api.nbfx.product.Product;
import org.netbeans.api.nbfx.product.ProductProvider;
import org.netbeans.api.nbfx.resources.ResourceRef;
import org.openide.util.lookup.ServiceProvider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** Family/variant metadata, metadata inheritance and NBM cluster/kit selection. */
public class ProductVariantDescriptorTest {

    private static final String FOUR_VARIANTS = """
            schema: 1
            id: com.example.notes
            name: Notes
            version: "1.0.0"
            vendor: Example Corp
            license: Apache-2.0
            defaults:
              theme: notes.theme
              layout: notes.layout
              shell: notes.shell
              chromeProfile: notes.chrome
            icons:
              window: [icons/window.png]
            style:
              stylesheets: [styles/base.css]
              rootStyleClasses: [notes]
            about:
              description: Shared description
              credits: [Example]
            family:
              id: notes-family
              name: Notes Family
            variants:
              - id: personal
                name: Notes Personal
                clusters: [nb.cluster.nbfx-platform, nb.cluster.notes]
              - id: pro
                product:
                  name: Notes Pro
                  version: "1.1.0"
                  style:
                    stylesheets: [styles/pro.css]
                    rootStyleClasses: [notes, notes-pro]
                clusters: [nb.cluster.nbfx-platform, nb.cluster.notes]
                kits: [org.example.notes.kit]
              - id: enterprise
                name: Notes Enterprise
                product:
                  name: Notes Enterprise
                  vendor: Enterprise Corp
                clusters: [nb.cluster.nbfx-platform, nb.cluster.notes,
                           nb.cluster.enterprise]
                kits: [org.example.notes.kit, org.example.notes.enterprise.kit]
              - id: viewer
                clusters: [nb.cluster.platform, nb.cluster.notes]
                kits: [org.example.notes.viewer.kit]
            """;

    @Test
    public void loadsFourVariantFamilyWithInheritedAndOverriddenMetadata() throws Exception {
        ProductDescriptor descriptor = ProductDescriptorLoader.loadDescriptor(
                new StringReader(FOUR_VARIANTS), "product.yaml");

        assertEquals(new ProductFamily("notes-family", "Notes Family"), descriptor.family());
        assertEquals(List.of("personal", "pro", "enterprise", "viewer"),
                descriptor.variants().stream().map(ProductVariant::id).toList());
        assertEquals(descriptor.product(), ProductDescriptorLoader.load(
                new StringReader(FOUR_VARIANTS), "product.yaml"));
        assertEquals("Notes", descriptor.product().identity().name());

        ProductVariant personal = descriptor.requireVariant("personal");
        assertEquals("Notes Personal", personal.name());
        assertEquals(descriptor.product(), personal.product());
        assertEquals(List.of("nb.cluster.nbfx-platform", "nb.cluster.notes"),
                personal.clusters());
        assertTrue(personal.kits().isEmpty());

        ProductVariant pro = descriptor.requireVariant("pro");
        assertEquals("Notes Pro", pro.name());
        assertEquals("Notes Pro", pro.product().identity().name());
        assertEquals("1.1.0", pro.product().identity().version());
        assertEquals("Example Corp", pro.product().identity().vendor());
        assertEquals(List.of(ResourceRef.of("com.example.notes", "styles/pro.css")),
                pro.product().style().stylesheets());
        assertEquals(List.of("notes", "notes-pro"), pro.product().style().rootStyleClasses());
        assertEquals(descriptor.product().about(), pro.product().about());
        assertEquals(descriptor.product().icons(), pro.product().icons());
        assertEquals(List.of("org.example.notes.kit"), pro.kits());

        ProductVariant enterprise = descriptor.requireVariant("enterprise");
        assertEquals("Notes Enterprise", enterprise.product().identity().name());
        assertEquals("Enterprise Corp", enterprise.product().identity().vendor());
        assertEquals("1.0.0", enterprise.product().identity().version());
        assertEquals(descriptor.product().style(), enterprise.product().style());
        assertEquals(List.of("nb.cluster.nbfx-platform", "nb.cluster.notes",
                "nb.cluster.enterprise"), enterprise.clusters());
        assertEquals(List.of("org.example.notes.kit", "org.example.notes.enterprise.kit"),
                enterprise.kits());

        ProductVariant viewer = descriptor.requireVariant("viewer");
        assertEquals("Notes", viewer.name());
        assertEquals(List.of("nb.cluster.platform", "nb.cluster.notes"), viewer.clusters());
        assertEquals(List.of("org.example.notes.viewer.kit"), viewer.kits());

        IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class,
                () -> descriptor.requireVariant("missing"));
        assertTrue(unknown.getMessage(), unknown.getMessage().contains("personal, pro, enterprise, viewer"));
        assertTrue(descriptor.findVariant("missing").isEmpty());
    }

    @Test
    public void variantOverridesCanClearOptionalTextAndReplaceSections() throws Exception {
        ProductDescriptor descriptor = ProductDescriptorLoader.loadDescriptor(new StringReader("""
                schema: 1
                id: org.example.product
                name: Example
                version: "1.0"
                vendor: Vendor
                website: https://example.com
                style:
                  stylesheets: [base.css]
                defaults:
                  theme: theme.default
                  layout: example.default
                  shell: shell.default
                  chromeProfile: chrome.default
                family:
                  id: example-family
                  name: Example Family
                variants:
                  - id: minimal
                    clusters: [nb.cluster.nbfx-platform]
                    product:
                      vendor: null
                      website: " "
                      style: null
                      about:
                        description: Minimal
                """), "product.yaml");

        Product product = descriptor.requireVariant("minimal").product();
        assertNull(product.identity().vendor());
        assertNull(product.identity().website());
        assertTrue(product.style().stylesheets().isEmpty());
        assertEquals("Minimal", product.about().description());
        assertEquals("org.example.product", product.identity().id());
    }

    @Test
    public void variantOverridingIdScopesOverriddenResourcesToNewOwner() throws Exception {
        ProductDescriptor descriptor = ProductDescriptorLoader.loadDescriptor(new StringReader("""
                schema: 1
                id: base.module
                name: Base
                version: "1.0"
                defaults:
                  theme: theme.default
                  layout: example.default
                  shell: shell.default
                  chromeProfile: chrome.default
                icons:
                  window: [icons/window.png]
                  aboutLogo: about/logo.png
                style:
                  stylesheets: [styles/base.css]
                family:
                  id: family
                  name: Family
                variants:
                  - id: rebranded
                    clusters: [nb.cluster.nbfx-platform]
                    product:
                      id: com.example.rebranded
                      style:
                        stylesheets: [styles/rebranded.css]
                """), "product.yaml");

        Product product = descriptor.requireVariant("rebranded").product();
        assertEquals("com.example.rebranded", product.identity().id());
        assertEquals(List.of(ResourceRef.of("base.module", "icons/window.png")),
                product.icons().windowIcons());
        assertEquals(ResourceRef.of("base.module", "about/logo.png"),
                product.icons().aboutLogo());
        assertEquals(List.of(ResourceRef.of("com.example.rebranded",
                "styles/rebranded.css")), product.style().stylesheets());
    }

    @Test
    public void variantDefaultsNullFails() {
        assertFailure(baseWithVariants("""
                family: {id: fam, name: Fam}
                variants:
                  - id: one
                    clusters: [nb.cluster.nbfx-platform]
                    product:
                      defaults: null
                """), "$.variants[0].product.defaults", "is required");
    }

    @Test
    public void rejectsBrokenFamilyVariantAndSelectionShapes() {
        assertFailure(FOUR_VARIANTS.replace("family:\n  id: notes-family\n  name: Notes Family\n", ""),
                "$.family", "required when variants are defined");
        assertFailure(baseWithVariants("""
                family: {id: fam, name: Fam}
                """), "$.variants", "at least one variant");
        assertFailure(baseWithVariants("""
                family: {id: fam, name: Fam}
                variants: []
                """), "$.variants", "at least one variant");
        assertFailure(baseWithVariants("""
                family: {id: fam, name: Fam}
                variants:
                  - id: one
                    clusters: [nb.cluster.nbfx-platform]
                  - id: one
                    clusters: [nb.cluster.nbfx-platform]
                """), "$.variants[1].id", "duplicate variant id 'one'");
        assertFailure(baseWithVariants("""
                family: {id: fam, name: Fam}
                variants:
                  - id: one
                """), "$.variants[0].clusters", "is required");
        assertFailure(baseWithVariants("""
                family: {id: fam, name: Fam}
                variants:
                  - id: one
                    clusters: []
                """), "$.variants[0].clusters", "at least one NBM cluster");
        assertFailure(baseWithVariants("""
                family: {id: fam, name: Fam}
                variants:
                  - id: one
                    clusters: [nbfx-platform]
                """), "$.variants[0].clusters[0]", "nb.cluster.nbfx-platform");
        assertFailure(baseWithVariants("""
                family: {id: fam, name: Fam}
                variants:
                  - id: one
                    clusters: [nb.cluster.nbfx-platform, nb.cluster.nbfx-platform]
                """), "$.variants[0].clusters[1]", "duplicate cluster");
        assertFailure(baseWithVariants("""
                family: {id: fam, name: Fam}
                variants:
                  - id: one
                    clusters: [nb.cluster.nbfx-platform]
                    kits: [not a kit]
                """), "$.variants[0].kits[0]", "NBM module code name");
        assertFailure(baseWithVariants("""
                family: {id: fam, name: Fam}
                variants:
                  - id: one
                    clusters: [nb.cluster.nbfx-platform]
                    kits: [org.example.kit, org.example.kit]
                """), "$.variants[0].kits[1]", "duplicate kit");
        assertFailure(baseWithVariants("""
                family: {id: fam, name: Fam}
                variants:
                  - id: one
                    clusters: [nb.cluster.nbfx-platform]
                    modules: [org.example.module]
                """), "$.variants[0]", "unknown key 'modules'");
        assertFailure(baseWithVariants("""
                family: {id: fam, name: Fam}
                variants:
                  - id: one
                    clusters: [nb.cluster.nbfx-platform]
                    product:
                      name: " "
                """), "$.variants[0].product.name", "must not be blank");
        assertFailure(baseWithVariants("""
                family: {id: fam, name: Fam}
                variants:
                  - id: one
                    clusters: [nb.cluster.nbfx-platform]
                    product:
                      schema: 1
                """), "$.variants[0].product", "unknown key 'schema'");
        assertFailure(baseWithVariants("""
                family: {id: "bad id", name: Fam}
                variants:
                  - id: one
                    clusters: [nb.cluster.nbfx-platform]
                """), "$.family.id", "family.id");
    }

    @Test
    public void toolSelectsVariantProviderAndBuildPlan() throws Exception {
        Path dir = Files.createTempDirectory("product-variants-");
        Path descriptor = dir.resolve("product.yaml");
        Files.writeString(descriptor, FOUR_VARIANTS);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();

        assertEquals(0, ProductDescriptorTool.run(new String[]{"validate", descriptor.toString()},
                new PrintStream(out), new PrintStream(err)));
        String validated = out.toString(StandardCharsets.UTF_8);
        assertTrue(validated, validated.contains("valid: com.example.notes 1.0.0"));
        assertTrue(validated, validated.contains("personal, pro, enterprise, viewer"));

        for (String variant : List.of("personal", "pro", "enterprise", "viewer")) {
            out.reset();
            err.reset();
            assertEquals(0, ProductDescriptorTool.run(new String[]{
                "plan", descriptor.toString(), "--variant", variant},
                    new PrintStream(out), new PrintStream(err)));
            // The lines end as the lines of the machine do.
            String plan = out.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
            assertTrue(plan, plan.contains("family=notes-family\n"));
            assertTrue(plan, plan.contains("variant=" + variant + "\n"));
            assertTrue(plan, plan.contains("clusters=nb.cluster."));
            assertTrue(plan, plan.contains("kits="));
        }
        out.reset();
        assertEquals(0, ProductDescriptorTool.run(new String[]{
            "plan", descriptor.toString(), "--variant", "pro"},
                new PrintStream(out), new PrintStream(err)));
        String proPlan = out.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
        assertTrue(proPlan, proPlan.contains("variant.name=Notes Pro\n"));
        assertTrue(proPlan, proPlan.contains("product.version=1.1.0\n"));
        assertTrue(proPlan, proPlan.contains("kits=org.example.notes.kit\n"));

        out.reset();
        assertEquals(1, ProductDescriptorTool.run(new String[]{
            "generate", descriptor.toString(), dir.resolve("Out.java").toString(),
            "org.example", "Out"}, new PrintStream(out), new PrintStream(err)));
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("--variant"));

        Path generated = dir.resolve("out/com/example/notes/ProProductProvider.java");
        assertEquals(0, ProductDescriptorTool.run(new String[]{
            "generate", descriptor.toString(), generated.toString(),
            "com.example.notes", "ProProductProvider", "--variant", "pro"},
                new PrintStream(out), new PrintStream(err)));
        assertTrue(Files.isRegularFile(generated));
        assertEquals("Notes Pro", compileAndLoadProvider(generated, dir.resolve("classes"),
                "com.example.notes.ProProductProvider").identity().name());
    }

    @Test
    public void toolPlanEscapesPropertiesValues() throws Exception {
        Path dir = Files.createTempDirectory("product-variants-plan-");
        Path descriptor = dir.resolve("product.yaml");
        Files.writeString(descriptor,
                "schema: 1\n"
                + "id: org.example.product\n"
                + "name: \"Example\\nkits=evil \\\\ café\"\n"
                + "version: \"1.0\"\n"
                + "defaults:\n"
                + "  theme: theme.default\n"
                + "  layout: example.default\n"
                + "  shell: shell.default\n"
                + "  chromeProfile: chrome.default\n"
                + "family:\n"
                + "  id: fam\n"
                + "  name: \"Fam\\nily\"\n"
                + "variants:\n"
                + "  - id: one\n"
                + "    name: \" Leading\\nName caf\u00e9\"\n"
                + "    clusters: [nb.cluster.platform]\n");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        assertEquals(0, ProductDescriptorTool.run(new String[]{
            "plan", descriptor.toString(), "--variant", "one"},
                new PrintStream(out), new PrintStream(err)));
        String plan = out.toString(StandardCharsets.UTF_8);
        assertEquals(8, plan.lines().count());
        Properties values = new Properties();
        values.load(new StringReader(plan));
        assertEquals("fam", values.getProperty("family"));
        assertEquals(" Leading\nName café", values.getProperty("variant.name"));
        assertEquals("Example\nkits=evil \\ café", values.getProperty("product.name"));
        assertEquals("", values.getProperty("kits"));
    }

    @Test
    public void toolReportsDescriptorPathAndUsageForBadSelections() throws Exception {
        Path dir = Files.createTempDirectory("product-variants-errors-");
        Path descriptor = dir.resolve("product.yaml");
        Files.writeString(descriptor, FOUR_VARIANTS);
        Path single = dir.resolve("single.yaml");
        Files.writeString(single, baseWithVariants(""));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();

        assertEquals(1, ProductDescriptorTool.run(new String[]{
            "plan", descriptor.toString(), "--variant", "missing"},
                new PrintStream(out), new PrintStream(err)));
        String missing = err.toString(StandardCharsets.UTF_8);
        assertTrue(missing, missing.contains(descriptor.toString()));
        assertTrue(missing, missing.contains("Unknown variant 'missing'"));
        assertTrue(missing, missing.contains("personal, pro, enterprise, viewer"));

        err.reset();
        assertEquals(1, ProductDescriptorTool.run(new String[]{
            "plan", single.toString(), "--variant", "one"},
                new PrintStream(out), new PrintStream(err)));
        String noVariants = err.toString(StandardCharsets.UTF_8);
        assertTrue(noVariants, noVariants.contains(single.toString()));
        assertTrue(noVariants, noVariants.contains("descriptor defines no variants"));

        err.reset();
        assertEquals(1, ProductDescriptorTool.run(new String[]{
            "generate", single.toString(), dir.resolve("Out.java").toString(),
            "org.example", "Out", "--variant", "one"},
                new PrintStream(out), new PrintStream(err)));
        String generateReject = err.toString(StandardCharsets.UTF_8);
        assertTrue(generateReject, generateReject.contains(single.toString()));
        assertTrue(generateReject, generateReject.contains("descriptor defines no variants"));

        err.reset();
        assertEquals(2, ProductDescriptorTool.run(new String[]{
            "plan", descriptor.toString(), "--bad", "pro"},
                new PrintStream(out), new PrintStream(err)));
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("usage:"));
        err.reset();
        assertEquals(2, ProductDescriptorTool.run(new String[]{
            "generate", descriptor.toString(), dir.resolve("Out.java").toString(), "org.example"},
                new PrintStream(out), new PrintStream(err)));
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("usage:"));
        err.reset();
        assertEquals(2, ProductDescriptorTool.run(new String[]{"validate", descriptor.toString(),
            "extra"}, new PrintStream(out), new PrintStream(err)));
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("usage:"));
    }

    private static Product compileAndLoadProvider(Path sourceFile, Path output, String className)
            throws Exception {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull("a JDK compiler is required for this test", compiler);
        Files.createDirectories(output);
        assertEquals(0, compiler.run(null, null, null,
                "-proc:none", "-classpath", classpath(), "-d", output.toString(),
                sourceFile.toString()));
        try (URLClassLoader loader = new URLClassLoader(
                new URL[]{output.toUri().toURL()},
                ProductVariantDescriptorTest.class.getClassLoader())) {
            Class<?> type = Class.forName(className, true, loader);
            ProductProvider provider = (ProductProvider) type.getDeclaredConstructor().newInstance();
            return provider.product();
        }
    }

    private static String classpath() throws java.net.URISyntaxException {
        List<String> entries = new ArrayList<>();
        for (Class<?> type : List.of(Product.class, ResourceRef.class, ServiceProvider.class)) {
            URL location = type.getProtectionDomain().getCodeSource().getLocation();
            assertNotNull("no code source for " + type, location);
            // As a URI: the path of the URL is no path of a disk with drives, nor one with a blank in it.
            entries.add(Path.of(location.toURI()).toString());
        }
        String current = System.getProperty("java.class.path");
        if (current != null && !current.isBlank()) {
            entries.add(current);
        }
        return String.join(System.getProperty("path.separator"), entries);
    }

    private static String baseWithVariants(String suffix) {
        return """
                schema: 1
                id: org.example.product
                name: Example
                version: "1.0"
                defaults:
                  theme: theme.default
                  layout: example.default
                  shell: shell.default
                  chromeProfile: chrome.default
                """ + suffix;
    }

    private static void assertFailure(String yaml, String path, String expected) {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> ProductDescriptorLoader.loadDescriptor(
                        new StringReader(yaml), "product.yaml"));
        String message = failure.getMessage();
        assertTrue(message, message.startsWith("product.yaml: "));
        assertTrue(message, message.contains(path));
        assertTrue(message, message.contains(expected));
    }
}
