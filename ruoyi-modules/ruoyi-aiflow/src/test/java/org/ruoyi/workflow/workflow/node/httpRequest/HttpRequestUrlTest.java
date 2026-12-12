package org.ruoyi.workflow.workflow.node.httpRequest;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.ruoyi.workflow.entity.WorkflowNode;
import org.ruoyi.workflow.workflow.WfNodeState;
import org.ruoyi.workflow.workflow.WfState;
import org.ruoyi.workflow.workflow.data.NodeIOData;

import java.net.InetSocketAddress;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;

@Tag("dev")
class HttpRequestUrlTest {

    @Test
    void keepsQueryDelimitersInsideEachValueAndDoesNotExpandJsonTwice() throws Exception {
        var config = new HttpRequestNodeConfig();
        config.setParams(List.of(param("k&y", "{term}"), param("q", "{payload}"), param("q", "50%")));
        assertEquals("/search?k%26y=c%2B%2B%20%26%20go%23&" +
            "q=%7B%22city%22%3A%22Beijing%22%7D&q=50%25", request("/search", config));
    }

    @Test
    void encodesPathSegmentsAndInlineQueryValuesAndKeepsTheFragmentLast() throws Exception {
        var config = new HttpRequestNodeConfig();
        config.setParams(List.of(param("city", "{payload.city}")));
        assertEquals("/items/a%2Fb%20%3F%23?existing=x%20y&term=c%2B%2B%20%26%20go%23&city=Beijing",
            request("/items/{id}?existing=x%20y&term={term}#section", config));
    }

    @Test
    void preservesWholeUrlInputsAndExistingEncodedValues() throws Exception {
        var config = new HttpRequestNodeConfig();
        assertEquals("/a%2Fb?x=1", request(null, config));
    }

    private static HttpRequestNodeConfig.ParamItem param(String name, String value) {
        var param = new HttpRequestNodeConfig.ParamItem();
        param.setName(name);
        param.setValue(value);
        return param;
    }

    private static String request(String path, HttpRequestNodeConfig config) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                byte[] echo = exchange.getRequestURI().toASCIIString().getBytes(UTF_8);
                exchange.sendResponseHeaders(200, echo.length);
                exchange.getResponseBody().write(echo);
            }
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            config.setUrl(path == null ? "{url}" : base + path);
            WfNodeState state = new WfNodeState();
            state.setInputs(List.of(
                NodeIOData.createByText("term", "", "c++ & go#"),
                NodeIOData.createByText("id", "", "a/b ?#"),
                NodeIOData.createByText("payload", "", "{\"city\":\"Beijing\"}"),
                NodeIOData.createByText("url", "", base + "/a%2Fb?x=1")
            ));
            var node = new HttpRequestNode(null, new WorkflowNode(), null, state) {
                @Override protected <T> T checkAndGetConfig(Class<T> type) { return type.cast(config); }
                @Override public String getNodeMessageTemplate(String key) { return ""; }
                @Override public void notifyAndStoreMessage(WfState state, String message) {}
            };
            return node.onProcess().getContent().get(0).valueToString();
        } finally {
            server.stop(0);
        }
    }
}
