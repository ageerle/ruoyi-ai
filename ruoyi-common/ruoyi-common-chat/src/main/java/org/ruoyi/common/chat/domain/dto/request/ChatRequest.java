package org.ruoyi.common.chat.domain.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import dev.langchain4j.data.message.ChatMessage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.ToString;
import org.ruoyi.common.chat.domain.vo.chat.ChatModelVo;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;


/**
 *  对话请求对象
 *
 * @author ageerle
 * @date 2023-04-08
 */
@Data
public class ChatRequest {

    /**
     * 模型名称。
     * 智能体模式下可缺省：传 agentId 时后端按智能体绑定的模型解析，此字段仅作回退。
     */
    private String model;

    /**
     * 智能体ID。传入时后端按智能体配置解析模型/工具/技能/知识库/提示词/是否深度思考。
     */
    @JsonSerialize(using = ToStringSerializer.class)
    private Long agentId;

    /**
     * 对话消息
     */
    private String content;

    @Valid
    @ToString.Exclude
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private Image image;

    /** Internal flag set only when the model call includes a native image. */
    @JsonIgnore
    private boolean imageInput;

    @JsonIgnore
    @AssertTrue(message = "请输入消息或添加图片")
    public boolean isMessagePresent() {
        return (content != null && !content.isEmpty()) || image != null;
    }

    @Data
    public static class Image {
        public static final int MAX_BYTES = 10 * 1024 * 1024;
        public static final int MAX_BASE64_LENGTH = 4 * ((MAX_BYTES + 2) / 3);

        @NotEmpty(message = "请添加图片")
        @Size(max = MAX_BASE64_LENGTH, message = "图片不能超过 10 MB")
        @ToString.Exclude
        private String dataBase64;
    }

    /**
     * 工作流请求体
     */
    private WorkFlowRunner workFlowRunner;

    /**
     * 是否启用工作流
     */
    private Boolean enableWorkFlow = false;

    /**
     * 会话id
     */
    @JsonSerialize(using = ToStringSerializer.class)
    private Long sessionId;

    /**
     * 知识库id
     */
    private String knowledgeId;

    /**
     * 应用ID
     */
    private String appId;

    /**
     * 对话id(每个聊天窗口都不一样)
     */
    @JsonSerialize(using = ToStringSerializer.class)
    private Long uuid;

    /**
     * 是否启用深度思考
     */
    private Boolean enableThinking = false;

    /**
     * 是否回放上下文中已经存在的模型思考内容。
     * 仅供需要在非思考动作轮中延续 DeepSeek 工具协议的内部调用使用。
     */
    private Boolean replayThinking = false;

    /**
     * Doubao-Seed-Evolving 思考等级（reasoning_effort）。
     * 取值 none/minimal/low/medium/high/xhigh/max；null 表示不发送 Doubao 专属参数。
     * custom_api 的 Doubao 模型使用上述范围；MiniMax-M3.1-Flash 与 MiniMax-M4 仅接受
     * low/medium/high/xhigh/max，缺省为 max。MiniMax-M3 和其他模型忽略此字段。
     */
    private String reasoningEffort;

    /**
     * 对话模型详情
     */
    private ChatModelVo chatModelVo;

    /**
     * 对话事件
     */
    private SseEmitter emitter;

    /**
     * 当前登录用户id
     */
    private Long userId;

    /**
     * 当前登录用户TOKEN
     */
    private String tokenValue;

    /**
     * 完整的上下文
     */
    private List<ChatMessage> contextMessages;

}
