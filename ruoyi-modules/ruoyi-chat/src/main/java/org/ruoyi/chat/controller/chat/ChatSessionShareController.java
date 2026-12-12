package org.ruoyi.chat.controller.chat;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.ruoyi.chat.service.chat.ChatSessionShareService;
import org.ruoyi.chat.service.chat.ChatSessionShareService.Share;
import org.ruoyi.chat.service.chat.ChatSessionShareService.Text;
import org.ruoyi.common.core.domain.R;
import org.ruoyi.common.idempotent.annotation.RepeatSubmit;
import org.ruoyi.common.satoken.utils.LoginHelper;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@SaCheckLogin
@RestController
@RequiredArgsConstructor
@RequestMapping("/system/session/share")
public class ChatSessionShareController {

    private final ChatSessionShareService shares;

    @RepeatSubmit
    @SaCheckPermission("system:session:query")
    @PostMapping("/{sessionId}")
    public R<Share> create(@PathVariable Long sessionId, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return R.ok(shares.create(LoginHelper.getLoginUser(), sessionId));
    }

    @GetMapping
    public R<List<Text>> read(@RequestHeader("X-Chat-Share-Code") String code, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return R.ok(shares.read(LoginHelper.getLoginUser(), code));
    }

    @DeleteMapping
    public R<Void> revoke(@RequestHeader("X-Chat-Share-Code") String code) {
        shares.revoke(LoginHelper.getLoginUser(), code);
        return R.ok();
    }
}
