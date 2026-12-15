/*
 * Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0.
 */
package ai.badmonkey.agentspaces.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The receipt of §6.3 (GP-G-02): its fields in order, version 1. */
class ReceiptsTest {

    @TempDir
    Path dir;

    @Test
    void aReceiptHasItsFieldsInOrder() throws IOException {
        Path file = dir.resolve("receipts/shareReports.json");
        Receipts.write(file, new Receipts.Receipt(":app:shareReports", "ShareFiles", "team", "aspace://zB7k",
                "zQm4", "builds", Instant.parse("2026-12-14T17:02:11.204123Z"), 4182,
                List.of(Map.of("key", "builds/reports/index.html")), null, null));

        String json = Files.readString(file);

        List<String> order = List.of("\"version\" : 1", "\"task\" : \":app:shareReports\"", "\"type\" : \"ShareFiles\"",
                "\"connection\" : \"team\"", "\"group\" : \"aspace://zB7k\"", "\"peer\" : \"zQm4\"",
                "\"space\" : \"builds\"", "\"started\" : \"2026-12-14T17:02:11.204Z\"", "\"millis\" : 4182",
                "\"items\" : [", "\"keep\" : null", "\"refused\" : [ ]");
        int at = -1;
        for (String field : order) {
            int next = json.indexOf(field);
            assertThat(next).as("%s after position %d in %s", field, at, json).isGreaterThan(at);
            at = next;
        }
        assertThat(dir.resolve("receipts")).isDirectoryNotContaining("glob:**.partial");
    }
}
