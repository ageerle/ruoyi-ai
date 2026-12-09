package org.ruoyi.chat.service.image.provider;

import cn.hutool.core.util.StrUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okio.BufferedSink;
import org.ruoyi.chat.enums.ChatModeType;
import org.ruoyi.chat.service.media.OpenAiMediaSupport;
import org.ruoyi.common.chat.entity.image.ImageContext;
import org.ruoyi.common.chat.service.image.IImageGenerationService;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

@Component("minimaxImage")
public class MinimaxImageGenerationServiceImpl implements IImageGenerationService {

    private final OkHttpClient client = new OkHttpClient.Builder()
        .readTimeout(600, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .build();

    @Override
    public String getProviderName() {
        return ChatModeType.MINIMAX.getCode();
    }

    @Override
    public String generateImage(ImageContext context) {
        if (StrUtil.isNotBlank(context.getImage()) ||
            (context.getReferenceImages() != null && !context.getReferenceImages().isEmpty())) {
            throw new IllegalArgumentException("H3 text-to-image does not accept reference images");
        }
        var model = context.getChatModelVo();
        ObjectNode payload = OpenAiMediaSupport.OBJECT_MAPPER.createObjectNode();
        payload.put("model", model.getModelName());
        payload.put("prompt", context.getPrompt());
        payload.put("n", 1);
        payload.put("response_format", "url");
        payload.put("output_format", "png");
        if (StrUtil.isNotBlank(context.getSize())) {
            payload.put("size", context.getSize().trim());
        }

        Request request = new Request.Builder()
            .url(OpenAiMediaSupport.endpoint(model.getApiHost(), "/images/generations"))
            .header("Authorization", "Bearer " + model.getApiKey())
            .post(singleSubmission(payload))
            .build();
        try (Response response = client.newCall(request).execute()) {
            var body = response.body();
            if (!response.isSuccessful()) {
                String message = "MiniMax image generation failed (HTTP " + response.code() + ")";
                if (body != null) {
                    try {
                        JsonNode error = OpenAiMediaSupport.OBJECT_MAPPER.readTree(body.byteStream());
                        String detail = error == null ? "" : error.path("error").path("message").asText("");
                        if (!detail.isBlank()) {
                            message += ": " + detail;
                        }
                    } catch (JsonProcessingException ignored) {
                        // Gateways can return a non-JSON HTTP error.
                    }
                }
                throw new IllegalArgumentException(message);
            }
            JsonNode result = body == null ? null : OpenAiMediaSupport.OBJECT_MAPPER.readTree(body.byteStream());
            String failure = "MiniMax returned no image";
            if (result != null && result.path("data").isArray()) {
                for (JsonNode item : result.path("data")) {
                    if (item.hasNonNull("error")) {
                        failure = item.path("error").path("message").asText(failure);
                        continue;
                    }
                    String url = OpenAiMediaSupport.text(item, "url");
                    if (StrUtil.isNotBlank(url)) {
                        return url;
                    }
                    String b64 = OpenAiMediaSupport.text(item, "b64_json");
                    if (StrUtil.isNotBlank(b64)) {
                        return OpenAiMediaSupport.dataUrl("image/png", b64);
                    }
                }
            }
            throw new IllegalArgumentException(failure);
        } catch (IOException e) {
            throw new IllegalStateException("Could not complete the MiniMax image request", e);
        }
    }

    // A replay of a submitted generation can incur another charge, even after a 503.
    private static RequestBody singleSubmission(ObjectNode payload) {
        byte[] bytes = payload.toString().getBytes(StandardCharsets.UTF_8);
        return new RequestBody() {
            @Override
            public MediaType contentType() {
                return OpenAiMediaSupport.JSON;
            }

            @Override
            public long contentLength() {
                return bytes.length;
            }

            @Override
            public boolean isOneShot() {
                return true;
            }

            @Override
            public void writeTo(BufferedSink sink) throws IOException {
                sink.write(bytes);
            }
        };
    }
}
