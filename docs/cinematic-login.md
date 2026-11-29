# 电影登录界面（Paper / Folia）

本功能位于 `codex/cinematic-login-ui`。它不包含 email 指令修复或 Via 旧客户端兼容工作。

界面在进入世界后显示；默认开启的 pre-join Dialog 会先在配置阶段完成认证，
因此想看到世界背景上的登录表单，请明确设置：

```yaml
settings:
  registration:
    dialog:
      preJoin:
        enable: false
      postJoin:
        enable: true
    cinematicUi:
      enabled: true
      background:
        font: 'authme:cinematic'
        glyph: "\uE100"
      resourcePack:
        url: ''
        sha1: ''
        required: false
        host:
          enabled: true
          publicUrl: 'http://你的公网IP或域名:8088'
          bindAddress: '0.0.0.0'
          port: 8088
          maxPackFormat: 75
```

不要直接复制示例地址。`host.publicUrl` 填玩家电脑可访问的 HTTP 基础地址，
例如 `http://play.example.com:8088`；不要填 `0.0.0.0` 或远程玩家无法访问的 localhost。
`enabled: false` 可以单独关闭电影视觉层，不会改变 AuthMe 登录要求。

## 插件自动打包与下载服务（推荐）

Paper/Folia JAR 内包含两张原图。首次启动会将图片释放到
`plugins/AuthMe/cinematic/background-01.png` 和 `background-02.png`，然后生成
`authme-login.zip` 及 `.zip.sha1`。已有 PNG 不会覆盖；替换 PNG 后重启即可重新打包。
ZIP 是插件生成文件，重启时会重建。无需安装 Python，也无需手填 SHA-1。

开放服务器/容器/面板及防火墙上的 **TCP 8088**（或配置的端口）。NAT 环境还需做端口映射。
`port` 是本机监听端口，`publicUrl` 使用玩家访问的外部端口，两者在端口映射时可以不同。
内置服务提供 HTTP；使用 HTTPS 域名时，需要由现有反向代理终止 TLS 并转发至此端口。
下载 URL 包含 ZIP 的 SHA-1，插件自动发送 URL 和实际校验值，换图后会获得新的地址。
控制台会打印完整地址，可用另一台电脑下载验证公网连通性。

`publicUrl` 为空时仍生成 ZIP，但不启动下载服务；端口被占用或配置错误时记录警告，
不会阻断登录。服务只允许 GET/HEAD 下载本次生成的 ZIP，不提供目录浏览或其他文件。
禁用插件会停止 HTTP 服务并释放端口。托管参数、图片修改后需要完整重启，不能只 `/authme reload`。

非空 `resourcePack.url` 优先使用外部托管，届时内置服务不启动，并使用手填的 `sha1`。

## 客户端版本范围

生成包以 **Java 1.21.8 的格式 64** 为下限，默认声明支持到 **1.21.11 的格式 75**。
这两个编号已从 Mojang 官方客户端 JAR 的 `version.json` 核对。
更高版本需确认其资源格式及字体兼容性后调整 `maxPackFormat`，不能保证未来客户端均兼容。

1.8 没有本方案所需的现代字体和 Dialog，电影监听器会跳过旧客户端的整个视觉层，
包括资源包、Title、BossBar 和 ActionBar，保留 AuthMe 原有命令认证路径。
混合版本部署需要后端安装 ViaVersion，使本插件能查询实际客户端协议；如还有代理，
不要只在代理安装 ViaVersion。查询失败或协议未知也会跳过电影层。
没有后端 ViaVersion 时按原生现代客户端处理，不适用于仅代理转换旧协议的部署。
这一判断仅保护电影 UI，不包含 `codex/via-legacy-client-compat` 的认证兼容修复；
能否让 1.8 完整登录仍须在专用分支或最终合并后的版本验证。

## 从 PNG 制作资源包

准备一张暗色横向 PNG，建议 16:9，并在中间为原生 Dialog 留出低对比度区域。
不要在图中画密码输入框、按钮或验证码，实际交互由原生表单完成。
背景、黑边和 Logo 可以画在同一张图上。本仓库已保存用户提供的两张 854×480 原图：

| 背景 | 路径 | glyph 配置（YAML 双引号） |
| --- | --- | --- |
| 第一张（默认） | `assets/cinematic/background-01.png` | `"\uE100"` |
| 第二张 | `assets/cinematic/background-02.png` | `"\uE101"` |

两张图片原样保留，不裁剪、不调色。不自动轮播；选择一个 glyph 即显示对应背景。
已有配置中的空 glyph 会继续保留，需要手动改成上述值，插件不覆盖管理员配置。

把两张图打进同一个资源包：

```powershell
python tools/build_cinematic_pack.py assets/cinematic/background-01.png authme-login.zip --alternate assets/cinematic/background-02.png --pack-format <目标客户端的资源包格式编号>
```

`tools/build_cinematic_pack.py` 只依赖 Python 标准库。执行：

```powershell
python tools/build_cinematic_pack.py background.png authme-login.zip --pack-format <目标客户端的资源包格式编号>
```

这里的尖括号必须替换成客户端版本对应的整数；工具刻意不猜测客户端资源包版本。
输出 ZIP 及 `.zip.sha1` 校验和文件。已有的 ZIP 不会被覆盖。
ZIP 根目录有 `pack.mcmeta`，并包含：

- `assets/authme/font/cinematic.json`：将 U+E100 映射为第一张图，指定 `--alternate` 时再将 U+E101 映射为第二张图。
- `assets/authme/textures/ui/background-01.png`：第一张原始 PNG。
- `assets/authme/textures/ui/background-02.png`：指定 `--alternate` 时包含的第二张原始 PNG。

可通过 `--height`（默认 256）和 `--ascent`（默认 128）调整字体显示尺寸和纵向位置。
Title 的客户端布局固定，并非响应式全屏画布。不同 GUI Scale、分辨率、窗口比例和
客户端版本都需要调整这些参数，不能保证任意比例无缝铺满。Dialog 还会使用原生背景遮罩，
必须在客户端确认叠加效果。手工生成的 ZIP 可外部托管；也可使用上述内置自动打包服务。

## 生命周期与验证

只有本次会话发送的包加载成功，才显示自定义 font/glyph；下载失败或拒绝时保持原版表单。
每个会话使用独立资源包 UUID，并叠加发送，不替换其他插件的资源包。
退出、认证完成或禁用插件时取消提示任务、隐藏 BossBar、清除 Title/ActionBar 并只移除自己的包。
注册后仍需登录的玩家继续保留界面。认证核心负责超时、2FA、密码校验和交互限制。
BossBar 是登录状态标识，不代表下载百分比。

上线前需用目标 Paper/Folia 与客户端检查：正常登录、注册后强制登录、2FA、资源包拒绝/失败、
退出后重连、`/logout`、插件禁用，以及至少两档 GUI Scale。自动化测试不证明这些视觉效果已实测。
