package org.ruoyi.chat.service.image.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.ruoyi.chat.controller.chat.MediaGenerationController;
import org.ruoyi.chat.domain.bo.media.ImageGenerationRequest;
import org.ruoyi.chat.service.media.OpenAiMediaSupport;
import org.ruoyi.common.chat.domain.vo.chat.ChatModelVo;
import org.ruoyi.common.chat.entity.image.ImageContext;
import org.ruoyi.common.chat.factory.ImageServiceFactory;
import org.ruoyi.common.chat.service.chat.IChatModelService;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("dev")
class MinimaxImageGenerationServiceImplTest {

    private HttpServer server;
    private AnnotationConfigApplicationContext context;
    private MediaGenerationController controller;
    private final ImageGenerationRequest request = new ImageGenerationRequest();
    private final ChatModelVo model = new ChatModelVo();
    private final AtomicInteger calls = new AtomicInteger();
    private volatile JsonNode payload;
    private volatile String path;
    private volatile String authorization;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        context = new AnnotationConfigApplicationContext(ImageServiceFactory.class, MinimaxImageGenerationServiceImpl.class);
        var models = mock(IChatModelService.class);
        model.setCategory("image");
        model.setProviderCode("minimax");
        model.setModelName("MiniMax-H3-Image");
        model.setApiKey("test-value");
        model.setApiHost("http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
        when(models.selectModelByName(anyString())).thenReturn(model);
        controller = new MediaGenerationController(models, null, context.getBean(ImageServiceFactory.class), null, null);
        request.setModel(model.getModelName());
        request.setPrompt("A blue book");
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
        context.close();
    }

    private void respond(int status, String json) {
        server.createContext("/", exchange -> {
            try (exchange) {
                calls.incrementAndGet();
                path = exchange.getRequestURI().getPath();
                authorization = exchange.getRequestHeaders().getFirst("Authorization");
                payload = OpenAiMediaSupport.OBJECT_MAPPER.readTree(exchange.getRequestBody());
                byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                if (status == 503) {
                    exchange.getResponseHeaders().set("Retry-After", "0");
                }
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
    }

    @Test
    void submitsOneImageFromTheMediaEndpoint() {
        respond(200, """
            {"data":[{"url":"https://example.test/book.png","size":"2048x2048"}],"output_format":"png"}
            """);
        request.setSize("2048x2048");
        request.setSeed(42);
        var result = controller.image(request).getData();
        assertEquals("https://example.test/book.png", result.getUrl());
        assertEquals("image/png", result.getMimeType());
        assertEquals("/v1/images/generations", path);
        assertEquals("Bearer test-value", authorization);
        assertEquals("MiniMax-H3-Image", payload.get("model").asText());
        assertEquals("A blue book", payload.get("prompt").asText());
        assertEquals("2048x2048", payload.get("size").asText());
        assertEquals(1, payload.get("n").asInt());
        assertEquals("png", payload.get("output_format").asText());
        assertEquals("url", payload.get("response_format").asText());
        assertFalse(payload.has("seed"));
        assertEquals(1, calls.get());
    }

    @Test
    void mapsBase64ImagesForTheHighspeedModel() {
        respond(200, """
            {"data":[{"b64_json":"aGVsbG8="}],"output_format":"png"}
            """);
        model.setModelName("MiniMax-H3-Image-Highspeed");
        request.setModel(model.getModelName());
        var result = controller.image(request).getData();
        assertEquals("aGVsbG8=", result.getB64Json());
        assertEquals("data:image/png;base64,aGVsbG8=", result.getDataUrl());
        assertEquals(model.getModelName(), payload.get("model").asText());
        assertFalse(payload.has("size"));
    }

    @Test
    void reportsImageErrors() {
        respond(200, """
            {"data":[{"error":{"code":"1027","message":"Image withheld"}}]}
            """);
        var error = assertThrows(IllegalArgumentException.class, () -> controller.image(request));
        assertEquals("Image withheld", error.getMessage());
    }

    @Test
    void preservesTheDocumentedFailureReasonWhenAllImagesAreWithheld() {
        respond(422, """
            {"type":"error","error":{"type":"unprocessable_entity_error","message":"Content check failed (1027)"},
             "data":[{"error":{"code":"1027","message":"Image withheld"}}],"usage":{"generated_images":0}}
            """);
        var error = assertThrows(IllegalArgumentException.class, () -> controller.image(request));
        assertTrue(error.getMessage().contains("422"));
        assertTrue(error.getMessage().contains("Content check failed (1027)"));
    }

    @Test
    void reportsHttpErrorsWithoutReplayingTheGeneration() {
        respond(503, """
            {"type":"error","error":{"type":"server_error","message":"Service unavailable (1000)"}}
            """);
        var error = assertThrows(IllegalArgumentException.class, () -> controller.image(request));
        assertTrue(error.getMessage().contains("503"));
        assertTrue(error.getMessage().contains("Service unavailable (1000)"));
        assertEquals(1, calls.get());
    }

    @Test
    void rejectsReferenceImagesBeforeSubmitting() {
        var service = context.getBean(ImageServiceFactory.class).getOriginalService("minimax");
        var edit = ImageContext.builder().chatModelVo(model).prompt("Edit the cover")
            .referenceImages(List.of("https://example.test/book.png")).build();
        assertThrows(IllegalArgumentException.class, () -> service.generateImage(edit));
        assertEquals(0, calls.get());
    }
}
