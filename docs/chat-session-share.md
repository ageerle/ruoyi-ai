# 分享会话文字快照

会话所有者可以生成有效期为 24 小时的分享码。同一租户内，已登录并持有码的用户可以查看创建时的对话文字。无需修改数据库，快照保存在现有 Redis 中。

## 接口

所有请求均携带正常登录所需的请求头。成功响应沿用 `R` 格式，以下示例仅展示 `data`。分享码放在请求头中，请勿放进 URL 或写入日志。

1. 会话所有者调用 `POST /system/session/share/42`。将 42 替换成自己的会话 ID。需要 `system:session:query` 权限。每次成功创建都返回一个独立的分享码，请保存供后续撤销使用。

   ```json
   {"code":"0123456789abcdef0123456789abcdef","expiresInSeconds":86400}
   ```

2. 接收人调用 `GET /system/session/share`，携带 `X-Chat-Share-Code: 0123456789abcdef0123456789abcdef`。读取不会延长有效期。客户端应按纯文本显示消息。

   ```json
   [{"role":"user","content":"你好"},{"role":"assistant","content":"你好！"}]
   ```

3. 创建者调用 `DELETE /system/session/share`，携带相同的 `X-Chat-Share-Code` 请求头。成功后该码立即失效，其他分享码不受影响。

## 范围和限制

- 仅包含当前会话所有者的非空 `user` 和 `assistant` 消息，按消息 ID 升序排列。系统、工具、函数和工作流消息、图片附件、OCR 字段、用户 ID 和模型信息均不返回。
- 文字原样保存，包含用户或助手正文中出现的任何敏感信息。分享前请检查对话。快照文字合计超过 100,000 个 UTF-16 代码单元或没有可分享文字时，创建失败。
- 后续新增、编辑或单独删除消息不会改变已分享的快照。原会话被删除或变更所有者后，读取会失败。撤销或过期无法收回接收人此前保存的副本。
- 该功能只提供后端接口，不提供匿名访问、分享页面或分享码找回功能。

## 运行测试

在仓库根目录运行以下命令。测试使用模拟的 Redis 存储并检查实际编解码，不需要连接 Redis 服务。

```sh
mvn -Pdev -pl ruoyi-modules/ruoyi-chat -am test '-Dtest=ChatSessionShare*Test' -Dsurefire.failIfNoSpecifiedTests=false
```
