package org.ruoyi.workflow.workflow.node.httpRequest;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.ruoyi.workflow.workflow.data.NodeIOData;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Tag("dev")
class HttpRequestJsonArrayTest {

    private final HttpRequestNode node = new HttpRequestNode(null, null, null, null);
    private final List<NodeIOData> inputs = List.of(
        NodeIOData.createByText("question", "", "北京天气"),
        NodeIOData.createByText("profile", "", "{\"name\":\"Chen\"}")
    );

    @Test
    void rendersChatMessagesInsideArraysWithoutChangingTheTemplate() {
        var template = Map.of("messages", List.of(
            Map.of("role", "system", "content", "Hello {profile.name}"),
            Map.of("role", "user", "content", "{question}")));
        assertEquals(Map.of("messages", List.of(
            Map.of("role", "system", "content", "Hello Chen"),
            Map.of("role", "user", "content", "北京天气"))), render(template));
        assertEquals("{question}", template.get("messages").get(1).get("content"));
    }

    @Test
    void keepsNestedArrayOrderAndScalarTypesAndSupportsObjectMerge() {
        var template = Map.of("items", Arrays.asList(
            List.of("{question}", 1, true), null, Map.of("$merge", "{profile}"), List.of()));
        assertEquals(Map.of("items", Arrays.asList(
            List.of("北京天气", 1, true), null, Map.of("name", "Chen"), List.of())), render(template));
    }

    private Object render(Map<String, ?> template) {
        return ReflectionTestUtils.invokeMethod(node, "renderJsonBody", template, inputs);
    }
}
