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
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.Test;
import org.netbeans.api.nbfx.product.AboutInfo;
import org.netbeans.api.nbfx.product.DesktopAssociation;
import org.netbeans.api.nbfx.product.Product;
import org.netbeans.api.nbfx.product.ProductIdentity;
import org.netbeans.api.nbfx.product.ProductIcons;
import org.netbeans.api.nbfx.product.ProductProvider;
import org.netbeans.api.nbfx.product.ProductStyle;
import org.netbeans.api.nbfx.resources.ResourceRef;
import org.openide.util.lookup.ServiceProvider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** Generated providers compile against API modules only and reproduce the descriptor product. */
public class ProductProviderGeneratorTest {

    @Test
    public void generatedProviderCompilesAndReturnsEqualProduct() throws Exception {
        Product product = sampleProduct();
        String source = ProductProviderGenerator.generate(product,
                "com.example.notes.generated", "ExampleProductProvider");
        assertTrue(source.contains("implements ProductProvider"));
        assertTrue(source.contains("@ServiceProvider(service = ProductProvider.class)"));

        Path output = Files.createTempDirectory("product-provider-");
        Path sourceFile = output.resolve("com/example/notes/generated/ExampleProductProvider.java");
        Files.createDirectories(sourceFile.getParent());
        Files.writeString(sourceFile, source, StandardCharsets.UTF_8);

        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull("a JDK compiler is required for this test", compiler);
        String classpath = classpath();
        int status = compiler.run(null, null, null,
                "-proc:none", "-classpath", classpath, "-d", output.toString(),
                sourceFile.toString());
        assertEquals("generated source failed to compile", 0, status);

        try (URLClassLoader loader = new URLClassLoader(
                new URL[]{output.toUri().toURL()}, ProductProviderGeneratorTest.class.getClassLoader())) {
            Class<?> type = Class.forName("com.example.notes.generated.ExampleProductProvider", true, loader);
            ProductProvider provider = (ProductProvider) type.getDeclaredConstructor().newInstance();
            assertEquals(product, provider.product());
        }
    }

    @Test
    public void rejectsInvalidPackageAndClassNames() {
        Product product = sampleProduct();
        assertThrows(IllegalArgumentException.class,
                () -> ProductProviderGenerator.generate(product, "org.example-bad", "Provider"));
        assertThrows(IllegalArgumentException.class,
                () -> ProductProviderGenerator.generate(product, "org.example", "class"));
        assertThrows(IllegalArgumentException.class,
                () -> ProductProviderGenerator.generate(product, "org.example", "Provider-name"));
        IllegalArgumentException wrongModule = assertThrows(IllegalArgumentException.class,
                () -> ProductProviderGenerator.generate(product, "org.example.generated", "Provider"));
        assertTrue(wrongModule.getMessage().contains("com.example.notes"));
    }

    @Test
    public void sampleDescriptorIsValidAndGeneratesInItsModuleNamespace() throws Exception {
        Path sample = sampleDescriptor();
        assertNotNull("sample product.yaml", sample);
        ProductDescriptor descriptor = ProductDescriptorLoader.loadDescriptor(sample);
        Product product = descriptor.product();
        assertEquals("com.example.notes", product.identity().id());
        assertEquals("1.2.3", product.identity().version());
        assertTrue(product.icons().windowIcons().stream()
                .allMatch(ref -> ref.module().equals(product.identity().id())));
        String source = ProductProviderGenerator.generate(product,
                product.identity().id(), "NotesProductProvider");
        assertTrue(source.contains("package com.example.notes;"));
        assertTrue(source.contains("\"notes.theme\""));
    }

    @Test
    public void toolValidatesAndGeneratesFiles() throws Exception {
        Path dir = Files.createTempDirectory("product-tool-");
        Path descriptor = dir.resolve("product.yaml");
        Files.writeString(descriptor, """
                schema: 1
                id: org.example.product
                name: Example
                version: "1.0"
                defaults:
                  theme: theme.default
                  layout: example.default
                  shell: shell.default
                  chromeProfile: chrome.default
                """);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();

        assertEquals(0, ProductDescriptorTool.run(new String[]{"validate", descriptor.toString()},
                new PrintStream(out), new PrintStream(err)));
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("valid: org.example.product 1.0"));

        Path generated = dir.resolve("src/org/example/product/ExampleProductProvider.java");
        out.reset();
        assertEquals(0, ProductDescriptorTool.run(new String[]{
            "generate", descriptor.toString(), generated.toString(),
            "org.example.product", "ExampleProductProvider"}, new PrintStream(out), new PrintStream(err)));
        assertTrue(Files.isRegularFile(generated));
        assertTrue(Files.readString(generated).contains("public final class ExampleProductProvider"));

        err.reset();
        assertEquals(1, ProductDescriptorTool.run(new String[]{"validate",
            dir.resolve("missing.yaml").toString()}, new PrintStream(out), new PrintStream(err)));
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("missing.yaml"));
        assertEquals(2, ProductDescriptorTool.run(new String[0],
                new PrintStream(out), new PrintStream(err)));
    }

    private static Path sampleDescriptor() {
        Path start = Path.of("").toAbsolutePath();
        for (Path dir = start; dir != null; dir = dir.getParent()) {
            Path inRepo = dir.resolve("nbfx-platform/nbfx.platform.product/sample/product.yaml");
            if (Files.isRegularFile(inRepo)) {
                return inRepo;
            }
            Path moduleLocal = dir.resolve("sample/product.yaml");
            if (Files.isRegularFile(moduleLocal)) {
                return moduleLocal;
            }
        }
        return null;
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

    private static Product sampleProduct() {
        return new Product(
                new ProductIdentity("com.example.notes", "Notes \"One\"", "1.2.3",
                        "Example\tCorp", "Apache-2.0", URI.create("https://example.com/notes"),
                        "Copyright 2026"),
                new ProductIcons(
                        List.of(ResourceRef.of("com.example.notes", "icons/window.png")),
                        ResourceRef.of("com.example.notes", "icons/about.png"),
                        List.of()),
                new ProductStyle(
                        List.of(ResourceRef.of("com.example.notes", "styles/product.css")),
                        List.of(ResourceRef.of("com.example.notes", "styles/tokens.json")),
                        List.of("notes-product")),
                "notes.theme", "notes.layout", "notes.shell", "notes.chrome",
                List.of(new DesktopAssociation("notes", "text/x-notes", "notes", "notes.open"),
                        new DesktopAssociation(null, "text/plain", null, "notes.import")),
                new AboutInfo("Notes for teams", List.of("Example Corp"),
                        List.of(ResourceRef.of("com.example.notes", "about/NOTICE.txt")),
                        URI.create("https://example.com/support")));
    }
}
