package dev.vintem.payments;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/** Compares the committed OpenAPI document with the served one and says where they differ. */
final class OpenApiSnapshot {

    private OpenApiSnapshot() {}

    /**
     * JSON Pointers (RFC 6901) of every value added, removed or changed between the two documents,
     * sorted. Object key order is ignored; array order is not.
     */
    static List<String> differences(JsonNode committed, JsonNode served) {
        List<String> found = new ArrayList<>();
        walk("", committed, served, found);
        found.sort(null);
        return found;
    }

    private static void walk(String pointer, JsonNode a, JsonNode b, List<String> found) {
        if (a == null || b == null || a.getNodeType() != b.getNodeType()) {
            found.add(pointer);
        } else if (a.isObject()) {
            var names = new TreeSet<String>();
            a.fieldNames().forEachRemaining(names::add);
            b.fieldNames().forEachRemaining(names::add);
            for (String name : names) {
                walk(pointer + "/" + escape(name), a.get(name), b.get(name), found);
            }
        } else if (a.isArray()) {
            for (int i = 0; i < Math.max(a.size(), b.size()); i++) {
                walk(pointer + "/" + i, a.get(i), b.get(i), found);
            }
        } else if (!a.equals(b)) {
            found.add(pointer);
        }
    }

    private static String escape(String name) {
        return name.replace("~", "~0").replace("/", "~1");
    }
}
