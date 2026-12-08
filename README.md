# ClassDeck（课堂）

**全端生成**的安卓微课 App：输入一个主题，自动生成一节可播放的多页课程。生成流程、知识库、agent 编辑全部在 APK 里运行，**不需要任何后端服务器**。

模型 API 由你自己填：任何 OpenAI 兼容的服务（DeepSeek、通义、Kimi、Ollama 本地、自建网关）都能用。App 不内置任何服务、不上传你的 Key。

## 架构

```
┌─────────────────────────────────────────────┐
│              APK（全部在端上）                │
│                                             │
│  主题 + 知识库材料                            │
│       ↓                                     │
│  ┌─────────────────────────────┐            │
│  │ CourseGenerator             │            │
│  │  ① 大纲：主题+材料 → JSON    │            │
│  │  ② 逐页：每页一次请求        │            │
│  └─────────────────────────────┘            │
│       ↓ 直连                                 │
│  你的模型 API（OpenAI 兼容）                   │
│       ↓                                     │
│  本地 JSON 存储 → 播放器渲染                    │
└─────────────────────────────────────────────┘
```

没有服务端，没有账号，课程存在手机上。

## 功能

| 页面 | 作用 |
| --- | --- |
| **课程列表** | 本地课程，点开播放，删除 |
| **新建** | 写主题，可选挂知识库材料，看进度一页页长出来 |
| **课堂** | 一页一屏左右滑，五种页型，可 TTS 朗读 |
| **知识库** | 拍照 / 选文件 / 粘贴文本，切块后进 prompt |
| **设置** | baseUrl + Key + 模型 |

### 五种页型

- **讲解** — 要点 + 讲稿，喇叭可听
- **测验** — 单选，点了立刻判分并给解析
- **记忆卡** — 点击翻面
- **代码** — 等宽深色块
- **小结** — 三条结论

### 单页重写

对哪页不满意，写一句「讲得再简单点」，只重跑这一页，整节课不动。

## 这一版修了什么

v2 的端上引擎保留，同时修掉审查发现的缺陷：

| 问题 | 后果 | 修法 |
| --- | --- | --- |
| `json_mode` 无降级 | Ollama/旧 vLLM/Claude 兼容层一律 400，一页都生成不出 | 参数降级链：`response_format` → `temperature` → `max_tokens`，逐项去掉重试 |
| 请求构造在 try 外 | Key 里带换行就崩 App | 构造移入 try，Key 先清洗（去 `Bearer` 前缀与控制字符） |
| baseUrl 缺 scheme | OkHttp 静默补 `http://`，Key 走明文且 301 后 POST 变 GET | `normalizedBaseUrl()`：内网补 http，其余补 https |
| JSON 截取用 `indexOf('{')`+`lastIndexOf('}')` | 代码页带花括号时截断，解析失败 | 括号配平扫描，跳过字符串字面量 |
| `correct` 用 `toBooleanStrictOrNull` | 模型输出 `"true"`（字符串）时判为错，测验永远没有正确答案 | 宽容布尔解析 + 全错时兜底第一项 |
| 材料注入无上限 | 长材料撑爆上下文 | 总预算 + 单条封顶，并用 `<<<材料>>>` 分隔防注入 |
| 生成中可再点生成 | 两个协程抢同一课程 id | 运行中直接挡掉并说明 |
| TTS 闭包捕获自己 | 回调同步触发时语言设置被跳过；无引擎时崩溃 | 用 holder + 可空返回，无引擎则不显示喇叭 |
| `allowBackup="true"` | 明文 Key 进云备份 | 关掉备份 |
| 错误信息未脱敏 | Key 片段可能上屏 | `redact()` 抹掉 `Bearer`/`sk-*`/`?key=` |

## 实测

Android 14 模拟器 + 严格 mock（**故意拒绝 `response_format`**），验证降级与解析：

| 验证项 | 结果 |
| --- | --- |
| 参数降级 | mock 记录 `degraded: 1`，自动去掉 json_mode 后 6 页全部生成 |
| 连接测试 | 「连上了，模型可用」 |
| 明文警告 | 填 `http://` 时显示红字警告 |
| 代码页花括号 | `fun f(){ if(true){ println("}") } }` 完整保留 |
| 测验字符串布尔 | `correct:"true"` 被正确识别，选 A 显示正确 |
| 生成进度 | 服务端/端上进度逐页推进 |
| 自动进课堂 | 生成完成后直接落地第一页 |

## 安装

从 [Releases](../../releases) 下载 `ClassDeck-v4.0.0.apk`（Android 7.0+）。

首次打开填 API：

| 服务 | 接口地址 | 模型 |
| --- | --- | --- |
| DeepSeek | `https://api.deepseek.com/v1` | `deepseek-chat` |
| 通义千问 | `https://dashscope.aliyuncs.com/compatible-mode/v1` | `qwen-plus` |
| Kimi | `https://api.moonshot.cn/v1` | `moonshot-v1-8k` |
| Ollama 本地 | `http://<电脑IP>:11434/v1` | `qwen2.5` |

填到 `/v1` 就行，会自动补 `/chat/completions`。

## 自己编译

```bash
echo 'sdk.dir=/path/to/Android/Sdk' > local.properties
./gradlew :app:assembleRelease
```

需要 JDK 17、Android SDK 35、Gradle 8.11。

## 工程结构

```
app/src/main/java/io/classdeck/
├── ClassDeckApp.kt              装配
├── data/
│   ├── Models.kt                Course / Scene / KnowledgeSource / ApiConfig
│   ├── LibraryRepo.kt           本地 JSON 持久化
│   └── SettingsRepo.kt          DataStore 存 API 配置
├── api/LlmClient.kt             OpenAI 兼容客户端（降级链 + 脱敏）
├── gen/CourseGenerator.kt       两段式生成、单页重写、宽容 JSON 解析
├── kb/MaterialIngestor.kt       材料入库、切块
└── ui/
    ├── MainActivity.kt          导航
    ├── MainViewModel.kt         状态与生成任务
    ├── home/                    课程列表
    ├── create/                  开课
    ├── player/                  播放器（五页型 + TTS）
    ├── kb/                      知识库
    ├── settings/                API 设置
    ├── capture/                 CameraX 拍照
    └── theme/                   配色
```

## 已知边界

- 不做多智能体对话：手机上一节课一个清晰的声音更好用
- 不解析 PDF/PPT：本地硬解析不准还拖依赖，建议截图或转文本
- 语音用系统 TTS，音色取决于手机装的引擎
- 课程存在本机，换手机不同步（数据不出设备）
- 中文输入法下部分机型 `adb input text` 受限，属测试工具限制

## 许可

MIT。
