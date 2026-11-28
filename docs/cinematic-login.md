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
        url: 'https://YOUR-HOST/authme-login.zip'
        sha1: '填入构建工具输出的40位SHA-1'
        required: false
```

不要直接复制示例 URL。用资源包 ZIP 的直接下载地址替换，并使用该 ZIP 的实际校验和。
`enabled: false` 可以单独关闭电影视觉层，不会改变 AuthMe 登录要求。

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
必须在客户端确认叠加效果。资源包准备好后自行托管，AuthMe 不启动 HTTP 文件服务器。

## 生命周期与验证

只有本次会话发送的包加载成功，才显示自定义 font/glyph；下载失败或拒绝时保持原版表单。
每个会话使用独立资源包 UUID，并叠加发送，不替换其他插件的资源包。
退出、认证完成或禁用插件时取消提示任务、隐藏 BossBar、清除 Title/ActionBar 并只移除自己的包。
注册后仍需登录的玩家继续保留界面。认证核心负责超时、2FA、密码校验和交互限制。
BossBar 是登录状态标识，不代表下载百分比。

上线前需用目标 Paper/Folia 与客户端检查：正常登录、注册后强制登录、2FA、资源包拒绝/失败、
退出后重连、`/logout`、插件禁用，以及至少两档 GUI Scale。自动化测试不证明这些视觉效果已实测。
