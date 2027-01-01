# 电影登录界面（Paper / Folia）

本功能已集成到 develop，Paper 和 Folia 共用相同的界面实现。

界面在进入世界后显示。启用内置下载服务（默认开启）或配置外部资源包地址，并启用 postJoin 后，插件会自动采用
受 AuthMe 限制保护的 post-join 认证，避免在资源包加载前完成登录。
资源包加载成功后，背景字体直接绘制到原生 Dialog 的标题层；不再依赖被 Dialog 遮住的 Title。
以下是需要合并到现有 config.yml 的嵌套配置，不能在 YAML 中使用带点的单个键：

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
          publicUrl: ''
          bindAddress: '0.0.0.0'
          port: 8088
          maxPackFormat: 97
```

`host.publicUrl` 为空时，自动使用玩家连接服务器时输入的域名/IP，加上监听端口。
默认监听 `0.0.0.0:8088`，需要开放 TCP 8088。代理转发或端口映射场景如下载失败，
请显式填写玩家电脑可访问的地址，例如 `http://play.example.com:8088`。
不要把 `0.0.0.0` 当作 publicUrl，它仅表示本机监听所有网卡。
`enabled: false` 可以单独关闭电影视觉层，不会改变 AuthMe 登录要求。

启动时日志会说明资源包用的是哪种方式：内置托管（会打印端口，并做一次自检，确认
HTTP 200 且 SHA-1 一致）、外部 URL，或以 `WARNING` 说明为何没有发送资源包。
`resourcePack.url` 若填写了非 http(s) 地址或指向 `localhost`/`127.0.0.1` 这类回环地址，
会被判定为远端玩家无法下载，插件记录警告后改用内置托管，而不是让玩家一直下载失败。
只想用外部地址时，请填写公网可访问的 URL；留空则完全交给内置服务。

登录窗口会在资源包**加载完成（或下载失败/被拒绝）之后**才打开：客户端重载资源时会丢掉
此前打开的窗口，先开窗口会让玩家一直停在“正在下载资源包”的界面上。等待最多 15 秒，
超时后照常打开无背景的登录窗口，不会把玩家卡死。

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

`publicUrl` 为空时启动下载服务并从玩家握手域名生成下载地址；端口被占用或配置错误时记录警告，
不会阻断登录。服务只允许 GET/HEAD 下载本次生成的 ZIP，不提供目录浏览或其他文件。
禁用插件会停止 HTTP 服务并释放端口。托管参数、图片修改后需要完整重启，不能只 `/authme reload`。

非空 `resourcePack.url` 优先使用外部托管，届时内置服务不启动，并使用手填的 `sha1`。

### 只开放了少量端口的服务器 / 已有 HTTP 服务

如果主机或面板只映射了游戏端口（例如 2901）和 80/443，没有额外开放 8088，内置托管
生成的 `http://<服务器IP>:8088/authme-login-<sha1>.zip` 在玩家端将无法下载（TCP 可能
能连上，但 HTTP 请求会被直接断开）。这时可以用已有的 HTTP 服务托管同一个 ZIP：

1. 把 `plugins/AuthMe/cinematic/authme-login.zip` 上传到该 HTTP 服务的站点目录，例如
   `/var/www/html/authme-login-9cafe09555d174713a4a3dde2ab854ac069237dc.zip`。
   `authme-login.zip.sha1` 里的 40 位值就是文件的 SHA-1，也等于文件名中的哈希。
2. 在 `config.yml` 里填写可公开下载的地址，并填同一个 SHA-1：

```yaml
resourcePack:
  url: 'http://你的域名或IP/authme-login-9cafe09555d174713a4a3dde2ab854ac069237dc.zip'
  sha1: '9cafe09555d174713a4a3dde2ab854ac069237dc'
```

`resourcePack.url` 非空后插件不再启动内置 8088 服务。替换过背景图后 hash 会变化，
以 `authme-login.zip.sha1` 为准重新上传并更新 `url`、`sha1`。
逐项检查：在玩家电脑上打开该 URL 应直接下载到与 `authme-login.zip` 相同字节的 ZIP。

## 客户端版本范围

生成包以 **Java 1.21.8 的格式 64** 为下限，默认声明支持到 **26.3 的格式 97.1**。
1.21.8、1.21.11 和 26.3 的编号已从 Mojang 官方客户端 JAR 的 `version.json` 核对。
旧配置若仍为 maxPackFormat: 75，使用 26.3 客户端时应改为 97。
更高版本需确认其资源格式及字体兼容性后调整 `maxPackFormat`，不能保证未来客户端均兼容。

1.8 没有本方案所需的现代字体和 Dialog，电影监听器会跳过旧客户端的整个视觉层，
包括资源包、Title、BossBar 和 ActionBar，保留 AuthMe 原有命令认证路径。
混合版本部署需要后端安装 ViaVersion，使本插件能查询实际客户端协议；如还有代理，
不要只在代理安装 ViaVersion。查询失败或协议未知也会跳过电影层。
没有后端 ViaVersion 时按原生现代客户端处理，不适用于仅代理转换旧协议的部署。
develop 同时包含 Via 旧客户端认证兼容修复；仍需使用实际旧客户端验证完整登录。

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

可通过 `--height`（默认 256）和 `--ascent`（默认 -16）调整字体显示尺寸和纵向位置。
背景以位图字体绘制在 Dialog 标题层，使用负字距避免挤占输入框布局，并非响应式全屏画布。不同 GUI Scale、分辨率、
窗口比例和客户端版本都需要确认画面位置，不能保证任意比例无缝铺满。手工生成的 ZIP 可外部托管；也可使用上述内置自动打包服务。

## 生命周期与验证

只有本次会话发送的包加载成功，才显示自定义 font/glyph；下载失败或拒绝时保持原版表单。
每个会话使用独立资源包 UUID，并叠加发送，不替换其他插件的资源包。
退出、认证完成或禁用插件时取消提示任务、隐藏 BossBar、清除 Title/ActionBar 并只移除自己的包。
注册后仍需登录的玩家继续保留界面。认证核心负责超时、2FA、密码校验和交互限制。
BossBar 是登录状态标识，不代表下载百分比。

上线前需用目标 Paper/Folia 与客户端检查：正常登录、注册后强制登录、2FA、资源包拒绝/失败、
退出后重连、`/logout`、插件禁用，以及至少两档 GUI Scale。自动化测试不证明这些视觉效果已实测。

## 本次修复的边界

`/email` 打开邮箱菜单，`/email add`、`change`、`recover`、`code`、`setpassword`、`confirm`
在无参数时打开表单，完整参数命令仍可使用。表单用服务器回调直接传递字段，邮箱中的 @
不会进入客户端命令参数解析。菜单与提交继续执行原有权限、认证状态和邮件验证检查。
旧客户端、控制台和不支持该表单的平台保留命令帮助。

所有 Paper/Folia 认证表单提交后使用 CLOSE，不进入带返回按钮的等待响应窗口。
进入世界后的回调在玩家调度器上先发送关闭窗口，再运行原有认证命令。
配置阶段也在验证密码之前主动关闭窗口，失败和超时仍按既有策略断开连接。

背景需要客户端通过 HTTP(S) 下载资源包；JAR 中有图片不代表玩家已加载图片。
默认自动使用玩家连接服务器的域名/IP；必须开放下载端口。
如使用代理或 NAT，请填写真实可访问的 publicUrl（或外部 ZIP URL）。
资源包下载失败时仍可使用邮箱及认证表单，但无法显示自定义图片。
