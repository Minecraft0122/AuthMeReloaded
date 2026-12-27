# 玩家登录审计（Audit Log）

记录玩家的**进入、注册、登录**事件（含失败），带精确到秒的时间、IP 和"密码是否正确"。
记录写入 AuthMe 所在的数据库；群组服的多个子服共用同一个 MySQL 时，任意一个子服都能查到全群数据。

## 1. 记录内容

| 事件 | 说明 |
| --- | --- |
| `JOIN` | 玩家进入服务器（尚未登录） |
| `REGISTER` | 注册成功 |
| `LOGIN` | 登录成功 / 密码错误 / 账号不存在 / 被验证码或临时封禁拦截 |
| `LOGOUT` | 登出（默认关闭，`logLogout: true` 开启） |
| `TIMEOUT` | 进入后一直未登录被踢出（默认关闭，`logTimeout: true` 开启） |

每条记录包含：

- `occurred_at`：UTC 毫秒，查询时按服务器时区显示为 `yyyy-MM-dd HH:mm:ss`
- `ip`：玩家 IP
- `password_correct`：`1` 密码正确 / `0` 密码错误 / `NULL` 未校验（账号不存在、被验证码拦截等）
- `player_name`、`player_uuid`、`server_id`、`event_type`、`outcome`、`reason_code`

永远不会记录：密码、密码哈希、验证码、2FA 密钥。

## 2. 数据表

表建在 AuthMe 现有的数据库里（`settings.dataSource` 指向的库），由插件启动时自动创建：

```sql
CREATE TABLE IF NOT EXISTS authme_audit_log (
  id               BIGINT NOT NULL AUTO_INCREMENT,
  occurred_at      BIGINT      NOT NULL,
  server_id        VARCHAR(64) NOT NULL,
  event_type       VARCHAR(16) NOT NULL,
  outcome          VARCHAR(16) NOT NULL,
  password_correct TINYINT     NULL,
  reason_code      VARCHAR(32) NULL,
  player_name      VARCHAR(64) NOT NULL,
  player_name_key  VARCHAR(64) NOT NULL,   -- 小写，用于忽略大小写查询
  player_uuid      VARCHAR(36) NULL,
  ip               VARCHAR(45) NOT NULL,
  client_type      VARCHAR(16) NULL,
  PRIMARY KEY (id),
  KEY idx_player_time (player_name_key, occurred_at),
  KEY idx_time        (occurred_at),
  KEY idx_ip_time     (ip, occurred_at)
) DEFAULT CHARSET=utf8mb4;
```

支持的数据库后端：**MySQL / MariaDB / PostgreSQL**。SQLite 不支持跨服共享，插件会给出警告并保持审计关闭。

表结构不进玩家表的版本迁移链，只追加、不修改玩家数据。

## 3. 查询指令

```
/authme audit player <玩家名> [页码]    该玩家全部记录（新→旧）
/authme audit recent [页码]             全群最新记录
/authme audit ip <IP> [页码]            同一 IP 的所有记录
/authme audit stats <玩家名>            成功/失败次数、首次与最近时间
```

- 权限：`authme.admin.audit`（所有子服都需要）
- 每页 10 条；查询在异步线程执行，不阻塞主线程
- 输出示例：

```
[Audit] Steve - 37 record(s), page 1/4
2026-12-20 16:04:12 lobby    LOGIN    success        203.0.113.5
2026-12-20 15:58:40 survival LOGIN    wrong password 203.0.113.5
2026-12-20 15:58:31 survival JOIN     success        203.0.113.5
2026-12-20 15:57:02 survival REGISTER success        203.0.113.5
```

文案支持 i18n（`audit.*` 消息键）；英文与简体/繁体中文已翻译，其它语言回退英文。

## 4. 配置

```yaml
settings:
  audit:
    enabled: true
    table: authme_audit_log      # 所有子服必须一致
    serverId: ''                 # 空 = server.properties 的 server-name，再退回端口
    queueSize: 8192
    batchSize: 50
    flushSeconds: 1
    retentionDays: 0             # 0 = 永久保留
    logLogout: false
    logTimeout: false
```

## 5. 群组服部署要点

1. 所有子服的 AuthMe 指向**同一个 MySQL 库**、同一个 `table`；表由第一个启动的子服创建。
2. `serverId` 建议显式填写（`lobby`、`survival`），否则用 `server-name`，再否则用端口，记录里就分不清来源。
3. **代理转发必须开启**（BungeeCord / Velocity forwarding），否则 IP 记录的是代理服务器 IP。
4. 未开启审计的子服不产生记录，但查询不受影响。
5. 子服版本不一致时，旧版本只是不写记录，不影响查询。

## 6. 写入方式与容错

- 业务线程只入队，单个后台线程每 ≤1 秒或每 50 条批量写入。
- 队列满（默认 8192）时丢弃并计数，每分钟最多告警一次；**审计故障不会让玩家无法登录**。
- 数据库写入失败会记录异常并计数，不影响登录流程。
- 插件关闭时先 flush 队列再关闭数据源。

## 7. 测试

- `AuditRepositoryTest`：建表幂等、三态 `password_correct`、大小写不敏感查询、分页、统计、按 IP 查询、保留期删除、非法表名回退。
- 其余核心测试（1575 项）全部通过，包含消息文件一致性、权限与 plugin.yml 一致性。

## 8. 后续可扩展

- 管理操作与账号安全事件（改密码、改邮箱、2FA）可沿用同一张表，只新增 `event_type`/`reason_code`，无需改结构。
- 需要时可为审计结果增加告警（同 IP 多账号、失败风暴）。