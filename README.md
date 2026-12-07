# ClassDeck（课堂）

OpenMAIC 的**安卓瘦客户端**。

agent 框架、知识库、生成流水线、模型调用全部运行在你部署的 OpenMAIC 服务端上；这个 App 只负责把它的 API 包装成一个称手的手机界面。

## 定位

```
┌──────────────────┐        HTTP + cookie        ┌─────────────────────────┐
│  ClassDeck (本 App) │ ◄────────────────────────► │  OpenMAIC 服务端         │
│                  │                             │                         │
│  • 课程列表        │   /api/stages               │  • 生成流水线（大纲→场景）│
│  • 新建 / 提交生成  │   /api/generate-classroom   │  • agent 运行时与工具     │
│  • 材料上传        │   /api/materials            │  • 知识库切块与检索       │
│  • 进度轮询        │   /api/health               │  • 模型调用（你自己的 key）│
│  • WebView 播放    │   /classroom/{id}           │  • PostgreSQL 持久化      │
└──────────────────┘                             └─────────────────────────┘
```

**App 里没有 LLM 客户端，没有 prompt，没有本地切块，没有本地课程库。** 这些都在服务端，App 只做转发。

## 和前两版的关系

| 版本 | 做法 | 问题 |
| --- | --- | --- |
| v1.x | WebView 套 OpenMAIC 网页 | 只是浏览器，谈不上手机软件 |
| v2.0 | 自造生成引擎 + 自造知识库 | 造了第二套引擎，和 OpenMAIC 打架，维护两份 |
| **v3.0** | **原生 UI 转发 + WebView 播放** | 本文档 |

v2 的 `LlmClient`、`CourseGenerator`、`MaterialIngestor`、CameraX 拍照页全部删除。少了一千多行，功能反而更完整——因为真正干活的是服务端。

## 功能

| 页面 | 作用 |
| --- | --- |
| **连接** | 填 OpenMAIC 地址；服务端设了访问码就再填访问码 |
| **课程列表** | 拉服务端课程，点开进课堂，长按删除，下拉刷新 |
| **新建** | 一句需求 + 可选材料。提交后轮询服务端 job，显示真实页数进度 |
| **课堂** | WebView 加载 `/classroom/{id}`，PPT 画布、白板、语音、多智能体讨论全部保真 |

## 被砍掉的东西

用户要求"多余且没用的功能就不用"，具体删了：

- **页数滑块** — 服务端有自己的长度策略，App 写死会打架
- **模型 / 讲稿模型 / temperature / maxTokens 设置** — 这些在服务端配
- **API Key 输入** — App 不再直接调模型
- **本地课程 JSON 持久化** — 课程在服务端
- **本地知识库与切块** — 服务端做
- **CameraX 拍照页**（249 行 + 布局 + 8 个图标）— 改用系统文件选择器
- **五种页型的原生渲染器** — 改由服务端播放器渲染
- **本地"让 AI 重写"** — 归服务端的 agent 会话
- **相对时间格式化、三处重复页码、重复错误条**

## 一个关键技术点：cookie 会话

OpenMAIC 的身份完全由 cookie 承载：

- `anonymous_id` — 认这台"匿名设备"（HttpOnly，400 天）
- `openmaic_access` — 访问码换来的会话 cookie

**一旦丢失，服务端就把你当新用户**：课程列表空、材料不可见、轮询 job 返回 404。所以：

1. `PersistentCookieJar` 把 cookie 落盘，进程重启后原样复用
2. `ClassroomActivity` 在打开 WebView 前，把 jar 里的 cookie 灌进 `CookieManager`

第 2 步不做的话，App 里看得到课程，WebView 打开就是 404——因为它是另一个匿名身份。

## 实测

Android 14 模拟器 + 按真实契约写的 mock 服务端，全链路跑通：

| 验证项 | 结果 |
| --- | --- |
| 连接（`/api/health`） | 识别 `accessCodeConfigured`，需要时引导填访问码 |
| 课程列表 | 空态 → 生成后出现 1 节课 |
| 提交生成 | 拿到 `jobId` 与 `pollIntervalMs`，按服务端节奏轮询 |
| 进度显示 | 服务端 step 原样显示：「生成大纲 0/6」→「生成第 6 页 5/6」 |
| 完成后自动进课堂 | 用返回的 `classroomId` 打开 WebView |
| WebView 渲染 | 服务端 HTML 正常显示，标题栏显示课程名而非 URL |
| cookie 持久化 | 杀进程重启后课程仍在列表，未被当成新用户 |
| 深色统一 | 课堂页标题栏与内容同为深色 |

实测中修掉的真 bug：

1. **标题被网页 title 覆盖** — `onReceivedTitle` 无条件覆盖，导致标题栏显示成 URL；改为仅在无课程名时回退
2. **浅色标题栏配深色课堂** — 视觉割裂；`ClassDeckTheme(forceDark = true)`
3. **`String.serializer()` 不存在** — kotlinx 没有 `String.serializer()`，手写 JSON 转义
4. **URL 解析递归** — 自定义扩展函数与 OkHttp 同名导致栈溢出；改用 `URI` 手解析

## 安装

从 [Releases](../../releases) 下载 `ClassDeck-v3.0.0.apk`（Android 7.0+）。

首次打开填服务器地址，例如 `http://192.168.1.10:3000`（Docker 部署默认 3000 端口）。手机和服务器在同一 Wi-Fi 时用局域网 IP 最省事。

## 自己编译

```bash
echo 'sdk.dir=/path/to/Android/Sdk' > local.properties
./gradlew :app:assembleRelease
```

需要 JDK 17、Android SDK 35、Gradle 8.11。

## 工程结构

```
app/src/main/java/io/classdeck/
├── ClassDeckApp.kt              装配（settings / cookieJar / client）
├── data/
│   ├── Models.kt                服务端 DTO，字段名严格对齐
│   ├── SettingsRepo.kt          只存服务器地址
│   └── UploadStaging.kt         Uri → 临时文件（带上限）
├── net/
│   ├── PersistentCookieJar.kt   落盘 cookie，会话跨重启
│   └── OpenMaicClient.kt        所有 HTTP 转发
└── ui/
    ├── MainActivity.kt          导航
    ├── MainViewModel.kt         连接状态 / 课程 / job 轮询
    ├── connect/                 服务器地址与访问码
    ├── list/                    课程列表
    ├── create/                  需求 + 材料
    ├── classroom/               WebView + cookie 同步
    ├── components/              共用小组件
    └── theme/                   配色
```

## 已知边界

- 服务端须是 1.2.0+（`/api/stages` 依赖 server persistence，未配 `DATABASE_URL` 时返回 404）
- agent 会话的 SSE 事件流暂未接入，App 只做提交与轮询；实时对话请用服务端网页
- 课堂渲染依赖服务端 `/classroom/{id}` 路由，因此需要服务端可访问
- 明文 HTTP 已放开（局域网自部署常是 `http://192.168.x.x`），生产环境请走 HTTPS

## 许可

MIT。OpenMAIC 由清华大学 THU-MAIC 开源，同为 MIT。
