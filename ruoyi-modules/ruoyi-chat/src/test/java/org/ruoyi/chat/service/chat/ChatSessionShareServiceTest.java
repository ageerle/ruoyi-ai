package org.ruoyi.chat.service.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.codec.TypedJsonJacksonCodec;
import org.ruoyi.chat.domain.vo.chat.ChatSessionVo;
import org.ruoyi.chat.service.chat.ChatSessionShareService.Snapshot;
import org.ruoyi.chat.service.chat.ChatSessionShareService.Text;
import org.ruoyi.common.chat.domain.vo.chat.ChatMessageVo;
import org.ruoyi.common.core.domain.model.LoginUser;
import org.ruoyi.common.core.exception.ServiceException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("dev")
class ChatSessionShareServiceTest {

    private final IChatSessionService sessions = mock(IChatSessionService.class);
    private final IChatMessageService messages = mock(IChatMessageService.class);
    private final RedissonClient redis = mock(RedissonClient.class);
    private final ChatSessionShareService shares = new ChatSessionShareService(
        new ChatSessionOwnershipGuard(sessions), messages, redis);
    private final LoginUser owner = user(1L, "tenant-a");
    private final LoginUser reader = user(2L, "tenant-a");
    @SuppressWarnings("unchecked")
    private final RBucket<Snapshot> bucket = mock(RBucket.class);

    @BeforeEach
    void setup() {
        var session = new ChatSessionVo();
        session.setUserId(1L);
        when(sessions.queryById(42L)).thenReturn(session);
        when(redis.<Snapshot>getBucket(startsWith("chat:share:tenant-a:"), any(TypedJsonJacksonCodec.class)))
            .thenReturn(bucket);
        when(bucket.setIfAbsent(any(), eq(Duration.ofHours(24)))).thenReturn(true);
    }

    @Test
    void snapshotsOnlyOwnedVisibleTextAndRoundTripsTheRedisCodec() throws Exception {
        var foreign = message("user", "其他人");
        foreign.setUserId(9L);
        var unrelated = message("assistant", "其他会话");
        unrelated.setSessionId(7L);
        var history = new ArrayList<>(List.of(
            message("system", "内部提示"), message("user", "问题"), message("tool", "工具返回"),
            message("function", "函数返回"), message("assistant", "回答"), message("user", " "),
            message("workFlow", "内部流程"), foreign, unrelated));
        when(messages.queryList(any())).thenReturn(history);

        var share = shares.create(owner, 42L);
        assertTrue(share.code().matches("[0-9a-f]{32}"));
        assertEquals(86400, share.expiresInSeconds());
        verify(messages).queryList(argThat(q -> q.getSessionId() == 42L && q.getUserId() == 1L));
        var codec = ArgumentCaptor.forClass(TypedJsonJacksonCodec.class);
        verify(redis).getBucket(eq("chat:share:tenant-a:" + share.code()), codec.capture());
        var snapshot = ArgumentCaptor.forClass(Snapshot.class);
        verify(bucket).setIfAbsent(snapshot.capture(), eq(Duration.ofHours(24)));
        var bytes = codec.getValue().getValueEncoder().encode(snapshot.getValue());
        try {
            var decoded = (Snapshot) codec.getValue().getValueDecoder().decode(bytes, null);
            when(bucket.get()).thenReturn(decoded);
        } finally {
            bytes.release();
        }

        history.get(1).setContent("编辑后");
        history.add(message("assistant", "后续回复"));
        List<Text> view = shares.read(reader, share.code());
        assertEquals(List.of(new Text("user", "问题"), new Text("assistant", "回答")), view);
        assertThrows(UnsupportedOperationException.class, view::clear);
        var json = new ObjectMapper();
        assertEquals(json.readTree("""
            [{"role":"user","content":"问题"},{"role":"assistant","content":"回答"}]
            """), json.valueToTree(view));
        verifyNoMoreInteractions(messages);
    }

    @Test
    void rejectsNonOwnerBeforeLoadingHistoryAndRejectsMissingIdentity() {
        assertThrows(IllegalArgumentException.class, () -> shares.create(reader, 42L));
        assertThrows(ServiceException.class, () -> shares.create(null, 42L));
        assertThrows(ServiceException.class, () -> shares.read(user(3L, ""), "a".repeat(32)));
        assertThrows(ServiceException.class, () -> shares.read(null, "a".repeat(32)));
        assertThrows(ServiceException.class, () -> shares.read(reader, "malformed"));
        verifyNoInteractions(messages, redis);
    }

    @Test
    void separatesTenantsAndOnlyOwnerCanRevoke() {
        String code = "b".repeat(32);
        when(bucket.get()).thenReturn(new Snapshot(1L, 42L, List.of(new Text("user", "内容"))));
        var other = user(1L, "tenant-b");
        when(redis.<Snapshot>getBucket(eq("chat:share:tenant-b:" + code), any(TypedJsonJacksonCodec.class)))
            .thenReturn(mock(RBucket.class));
        assertThrows(ServiceException.class, () -> shares.read(other, code));
        assertThrows(ServiceException.class, () -> shares.revoke(other, code));
        assertThrows(ServiceException.class, () -> shares.revoke(reader, code));
        verify(bucket, never()).delete();
        shares.revoke(owner, code);
        verify(bucket).delete();
        when(bucket.get()).thenReturn(null);
        assertThrows(ServiceException.class, () -> shares.read(reader, code));
    }

    @Test
    void refusesMissingOrTransferredSessions() {
        String code = "c".repeat(32);
        when(bucket.get()).thenReturn(new Snapshot(1L, 42L, List.of(new Text("user", "内容"))));
        when(sessions.queryById(42L)).thenReturn(null);
        assertThrows(ServiceException.class, () -> shares.read(reader, code));
        var transferred = new ChatSessionVo();
        transferred.setUserId(3L);
        when(sessions.queryById(42L)).thenReturn(transferred);
        assertThrows(ServiceException.class, () -> shares.read(reader, code));
    }

    @Test
    void rejectsEmptyOrOversizedSharesWithoutCaching() {
        when(messages.queryList(any())).thenReturn(List.of(message("system", "内部提示")));
        assertThrows(ServiceException.class, () -> shares.create(owner, 42L));
        when(messages.queryList(any())).thenReturn(List.of(message("user", "a".repeat(100000)),
            message("assistant", "b")));
        assertThrows(ServiceException.class, () -> shares.create(owner, 42L));
        verifyNoInteractions(redis);
    }

    private static LoginUser user(Long id, String tenant) {
        LoginUser user = new LoginUser();
        user.setUserId(id);
        user.setTenantId(tenant);
        return user;
    }

    private static ChatMessageVo message(String role, String content) {
        ChatMessageVo message = new ChatMessageVo();
        message.setUserId(1L);
        message.setSessionId(42L);
        message.setRole(role);
        message.setContent(content);
        message.setRemark("不分享");
        message.setModelName("不分享");
        message.setHasImage(true);
        return message;
    }
}
