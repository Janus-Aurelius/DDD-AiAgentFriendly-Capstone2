package com.retail.pim.bootstrap.architecture;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SchemaOwnershipTest {
    private static final Pattern SQL_RELATION = Pattern.compile(
            "(?i)\\b(?:FROM|JOIN|INTO|UPDATE|TRUNCATE(?:\\s+TABLE)?|REFERENCES)\\s+"
                    + "(?:ONLY\\s+)?\"?(" + String.join("|", ArchUnitBoundaryTest.CONTEXTS)
                    + ")\"?\\s*\\.\\s*\"?[a-z_][a-z0-9_]*");
    private static final Pattern JAVA_STRINGS = Pattern.compile(
            "//[^\\r\\n]*|/\\*(?s:.*?)\\*/|(\"\"\"(?s:.*?)\"\"\"|\"(?:\\\\.|[^\"\\\\\\r\\n])*\")");
    private static final Pattern TABLE_SCHEMA = Pattern.compile(
            "@(?:jakarta\\.persistence\\.)?Table\\s*\\([^)]*?\\bschema\\s*=\\s*\"([^\"]+)\"",
            Pattern.DOTALL);

    @Test
    void contextSourceUsesOnlyOwnedSchemas() throws IOException {
        Path backend = Path.of("").toAbsolutePath().normalize();
        while (backend != null && !Files.isDirectory(backend.resolve("catalog-context/src/main/java"))) {
            backend = backend.getParent();
        }
        assertThat(backend).as("backend-java reactor directory").isNotNull();
        var violations = new ArrayList<String>();
        for (String owner : ArchUnitBoundaryTest.CONTEXTS) {
            Path module = backend.resolve(owner + "-context/src/main/java");
            try (var paths = Files.walk(module)) {
                for (Path path : paths.filter(p -> p.toString().endsWith(".java")).toList()) {
                    for (String reference : foreignReferences(owner, Files.readString(path))) {
                        violations.add(module.relativize(path) + " uses " + reference);
                    }
                }
            }
        }
        assertThat(violations).isEmpty();
    }

    @Test
    void detectsForeignSqlAndTableSchemaWhileAllowingLocalSql() {
        String fixture = """
                @Table(name = "product_variant", schema = "catalog")
                // SELECT * FROM taxonomy.category_node
                String own = "SELECT * FROM syndication.channel_catalog";
                String foreign = "SELECT * FROM \\"catalog\\" . product_variant";
                """;
        assertThat(foreignReferences("syndication", fixture))
                .containsExactly("SQL schema catalog", "JPA table schema catalog");
        assertThat(foreignReferences("catalog", "String own = \"UPDATE catalog.product_family SET status = ?\";"))
                .isEmpty();
    }

    private static List<String> foreignReferences(String owner, String source) {
        var violations = new ArrayList<String>();
        var strings = JAVA_STRINGS.matcher(source);
        while (strings.find()) {
            if (strings.group(1) == null) {
                continue;
            }
            var relations = SQL_RELATION.matcher(strings.group(1).replace("\\\"", "\""));
            while (relations.find()) {
                String schema = relations.group(1).toLowerCase(Locale.ROOT);
                if (!owner.equals(schema)) {
                    violations.add("SQL schema " + schema);
                }
            }
        }
        var mappings = TABLE_SCHEMA.matcher(source);
        while (mappings.find()) {
            String schema = mappings.group(1);
            if (!owner.equals(schema)) {
                violations.add("JPA table schema " + schema);
            }
        }
        return violations;
    }
}
