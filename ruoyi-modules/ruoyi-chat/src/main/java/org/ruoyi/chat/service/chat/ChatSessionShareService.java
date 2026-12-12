package org.ruoyi.chat.service.chat;

import lombok.RequiredArgsConstructor;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.codec.TypedJsonJacksonCodec;
import org.ruoyi.common.chat.domain.bo.chat.ChatMessageBo;
import org.ruoyi.common.chat.enums.RoleType;
import org.ruoyi.common.core.domain.model.LoginUser;
import org.ruoyi.common.core.exception.ServiceException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/** 仅分享创建时可见的对话文字，不把原始消息或会话对象交给接收人。 */
@Service
@RequiredArgsConstructor
public class ChatSessionShareService {

    private static final Duration TTL = Duration.ofHours(24);
    private static final int MAX_CHARACTERS = 100_000;
    private static final Pattern CODE = Pattern.compile("[0-9a-f]{32}");
    private static final TypedJsonJacksonCodec CODEC = new TypedJsonJacksonCodec(Snapshot.class);

    private final ChatSessionOwnershipGuard ownership;
    private final IChatMessageService messages;
    private final RedissonClient redis;

    public record Share(String code, long expiresInSeconds) {}
    public record Text(String role, String content) {}
    record Snapshot(Long ownerId, Long sessionId, List<Text> messages) {}

    public Share create(LoginUser user, Long sessionId) {
        requireUser(user);
        ownership.requireOwned(user.getUserId(), sessionId);

        ChatMessageBo query = new ChatMessageBo();
        query.setSessionId(sessionId);
        query.setUserId(user.getUserId());
        List<Text> texts = new ArrayList<>();
        int remaining = MAX_CHARACTERS;
        for (var message : messages.queryList(query)) {
            if (!user.getUserId().equals(message.getUserId()) || !sessionId.equals(message.getSessionId())) {
                continue;
            }
            String role = message.getRole();
            if (!RoleType.USER.getName().equals(role) && !RoleType.ASSISTANT.getName().equals(role)) {
                continue;
            }
            String content = message.getContent();
            if (content == null || content.isBlank()) {
                continue;
            }
            remaining -= content.length();
            if (remaining < 0) {
                throw new ServiceException("对话内容过长，无法分享");
            }
            texts.add(new Text(role, content));
        }
        if (texts.isEmpty()) {
            throw new ServiceException("会话没有可分享的文字");
        }

        String code = UUID.randomUUID().toString().replace("-", "");
        Snapshot snapshot = new Snapshot(user.getUserId(), sessionId, List.copyOf(texts));
        if (!bucket(user, code).setIfAbsent(snapshot, TTL)) {
            throw new ServiceException("创建分享失败，请重试");
        }
        return new Share(code, TTL.toSeconds());
    }

    public List<Text> read(LoginUser user, String code) {
        Snapshot snapshot = bucket(user, code).get();
        if (snapshot == null) {
            throw unavailable();
        }
        // 会话被删除或已转移后，旧快照不再可读。
        try {
            ownership.requireOwned(snapshot.ownerId(), snapshot.sessionId());
        } catch (IllegalArgumentException e) {
            throw unavailable();
        }
        return List.copyOf(snapshot.messages());
    }

    public void revoke(LoginUser user, String code) {
        RBucket<Snapshot> bucket = bucket(user, code);
        Snapshot snapshot = bucket.get();
        if (snapshot == null || !user.getUserId().equals(snapshot.ownerId())) {
            throw unavailable();
        }
        bucket.delete();
    }

    private RBucket<Snapshot> bucket(LoginUser user, String code) {
        requireUser(user);
        if (code == null || !CODE.matcher(code).matches()) {
            throw unavailable();
        }
        return redis.getBucket("chat:share:" + user.getTenantId() + ":" + code, CODEC);
    }

    private static void requireUser(LoginUser user) {
        if (user == null || user.getUserId() == null || user.getUserId() <= 0
            || user.getTenantId() == null || user.getTenantId().isBlank()) {
            throw unavailable();
        }
    }

    private static ServiceException unavailable() {
        return new ServiceException("分享不可用");
    }
}
