package org.ruoyi.chat.controller.chat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.ruoyi.chat.service.chat.ChatSessionShareService;
import org.ruoyi.chat.service.chat.IChatSessionService;
import org.ruoyi.common.core.domain.model.LoginUser;
import org.ruoyi.common.satoken.utils.LoginHelper;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Tag("dev")
class ChatSessionShareControllerTest {

    @Test
    void routesShareRequestsSeparatelyFromSessionCrudAndUsesLoggedInIdentity() throws Exception {
        var shares = mock(ChatSessionShareService.class);
        var sessions = mock(IChatSessionService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new ChatSessionShareController(shares),
            new ChatSessionController(sessions)).build();
        var user = new LoginUser();
        user.setUserId(1L);
        user.setTenantId("tenant-a");
        String code = "a".repeat(32);
        String path = "/system/session/share";
        when(shares.create(user, 42L)).thenReturn(new ChatSessionShareService.Share(code, 86400));
        when(shares.read(user, code)).thenReturn(List.of(new ChatSessionShareService.Text("user", "hello")));

        try (var login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::getLoginUser).thenReturn(user);
            mvc.perform(post(path + "/42").param("userId", "99"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.code").value(code))
                .andExpect(jsonPath("$.data.expiresInSeconds").value(86400));
            mvc.perform(get(path).header("X-Chat-Share-Code", code))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data[0].content").value("hello"));
            mvc.perform(delete(path).header("X-Chat-Share-Code", code))
                .andExpect(status().isOk());
            verify(shares).revoke(user, code);
            verifyNoInteractions(sessions);
        }
    }
}
