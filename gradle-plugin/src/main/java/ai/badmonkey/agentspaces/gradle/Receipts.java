/*
 * Copyright 2026 Bad Monkey, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package ai.badmonkey.agentspaces.gradle;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes a task's receipt (srad/agentspaces-gradle.md §3.7, §6.3, GP-G-02): one JSON object with its fields in a fixed
 * order, {@code version} 1, at {@code build/agentspaces/receipts/<task>.json}. A receipt holds keys, roots, entry ids,
 * PeerIds and counts, and never a secret: no type here takes an invite, a credential or key material.
 */
public final class Receipts {

    /** The receipt version this plugin writes; a later version adds fields only. */
    public static final int VERSION = 1;

    /** Where receipts go, under the project's build directory. */
    public static final String DIRECTORY = "agentspaces/receipts";

    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private Receipts() {
    }

    /**
     * One task run's evidence.
     *
     * @param task       the task path
     * @param type       the task type, such as {@code Status} or {@code ShareFiles}
     * @param connection the connection's name
     * @param group      the group's {@code aspace://} id, or null when the task never joined
     * @param peer       the build peer's PeerId, or null when the task never joined
     * @param space      the space the task worked in, or null
     * @param started    when the task started
     * @param millis     how long it ran
     * @param items      what it did: keys and roots, a manifest, entry ids, or members
     * @param keep       the keep policy's outcome, or null
     * @param refused    what a fetch refused, with the reason and the writer
     */
    public record Receipt(String task, String type, String connection, String group, String peer, String space,
                          Instant started, long millis, List<Map<String, Object>> items, Map<String, Object> keep,
                          List<Map<String, Object>> refused) {

        /** Copies the lists. */
        public Receipt {
            items = items == null ? List.of() : List.copyOf(items);
            refused = refused == null ? List.of() : List.copyOf(refused);
        }
    }

    /**
     * The receipt as an ordered map, the order of §6.3.
     *
     * @param r the receipt
     * @return the fields, in order
     */
    static Map<String, Object> fields(Receipt r) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("version", VERSION);
        out.put("task", r.task());
        out.put("type", r.type());
        out.put("connection", r.connection());
        out.put("group", r.group());
        out.put("peer", r.peer());
        out.put("space", r.space());
        out.put("started", r.started().truncatedTo(ChronoUnit.MILLIS).toString());
        out.put("millis", r.millis());
        out.put("items", r.items());
        out.put("keep", r.keep());
        out.put("refused", r.refused());
        return out;
    }

    /**
     * Writes a receipt, replacing the file in one move so a reader never sees half of one.
     *
     * @param file    the receipt file
     * @param receipt the receipt
     */
    public static void write(Path file, Receipt receipt) {
        try {
            Files.createDirectories(file.getParent());
            Path partial = file.resolveSibling(file.getFileName() + ".partial");
            JSON.writeValue(partial.toFile(), fields(receipt));
            Files.move(partial, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("could not write the receipt " + file, e);
        }
    }
}
