package dev.vintem.payments;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class OpenApiSnapshotTest {

    static final ObjectMapper JSON = new ObjectMapper();

    static JsonNode json(String text) throws Exception {
        return JSON.readTree(text);
    }

    @Test
    void keyOrderDoesNotMatter() throws Exception {
        assertThat(OpenApiSnapshot.differences(json("{\"a\":1,\"b\":{\"c\":[1,2]}}"), json("{\"b\":{\"c\":[1,2]},\"a\":1}")))
                .isEmpty();
    }

    @Test
    void reportsAChangedValue() throws Exception {
        assertThat(OpenApiSnapshot.differences(json("{\"info\":{\"version\":\"v1\"}}"), json("{\"info\":{\"version\":\"v2\"}}")))
                .containsExactly("/info/version");
    }

    @Test
    void reportsAnAddedPathWithEscaping() throws Exception {
        assertThat(OpenApiSnapshot.differences(json("{\"paths\":{}}"), json("{\"paths\":{\"/x\":{},\"a~b\":1}}")))
                .containsExactly("/paths/a~0b", "/paths/~1x");
    }

    @Test
    void reportsARemovedArrayElement() throws Exception {
        assertThat(OpenApiSnapshot.differences(json("{\"tags\":[\"a\",\"b\",\"c\"]}"), json("{\"tags\":[\"a\",\"b\"]}")))
                .containsExactly("/tags/2");
    }

    @Test
    void reportsATypeChangeAtTheNodeItself() throws Exception {
        assertThat(OpenApiSnapshot.differences(json("{\"a\":{\"b\":1}}"), json("{\"a\":[1]}")))
                .containsExactly("/a");
    }
}
