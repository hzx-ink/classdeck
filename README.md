# ClassDeck（课堂）

把 OpenMAIC 的思路做成一个**真正的手机 App**：不是把网页套进 WebView，而是用原生 Compose 重写界面，只借用它真正有价值的那部分——**材料 → 大纲 → 场景的两段式生成**，加上**按页单独重写**这种 agent 式的编辑流。

API 完全由你自己填：任何 OpenAI 兼容的服务（DeepSeek、通义、Kimi、Ollama 本地、自建网关）都能用，App 不内置任何服务、不上传你的 Key。

## 和上一版的区别

| | v1.x（旧） | v2.0（本版） |
| --- | --- | --- |
| 形态 | WebView 套壳，连 OpenMAIC 服务器 | 原生 Compose，独立 App |
| 界面 | 就是 OpenMAIC 的网页 | 自己设计，按手机一屏一页 |
| 数据 | 全在服务器 | 本地 JSON，离线可看 |
| API | 用 OpenMAIC 的模型配置 | 自己填 baseUrl / Key / 模型 |
| 生成 | 服务端长任务 | 端上逐页流式，看得见进度 |

## 功能

**开课**：写个主题，选页数，勾上知识库材料，生成。先出大纲，再逐页长出来，中途可以退出，回首页能看到进度。

**课堂播放**：一页一屏，左右滑。五种页型各有各的渲染：

- **讲解**：要点 + 讲稿，可点喇叭用系统 TTS 念（通勤时只听不看）
- **测验**：单选，点了立刻判对错并给解析
- **记忆卡**：点一下翻面，适合背概念
- **代码**：等宽黑底，带语言的代码页
- **小结**：三条结论 + 下一步

**单页重写**：对哪页不满意，写一句“讲得再简单点”，只重跑这一页，整节课不动。这是手机上最常用的编辑方式。

**知识库**：拍照（CameraX 原生相机，前后摄切换、EXIF 方向校正）、选文件、粘贴文本。文本类文件自动抽正文并切块；生成时按主题相关度塞进 prompt。

## 两段式生成怎么做的

借的是 OpenMAIC 的结构，实现按手机重写：

```
主题 + 材料
   ↓  第 1 段：outline 请求，json_mode
大纲（4-10 页，含至少 1 页 quiz 和 1 页 summary）
   ↓  第 2 段：每页一次请求，带上"上一页"保证衔接
场景（讲稿 / 要点 / 选项 / 代码）
   ↓  边生成边落盘
本地 courses.json
```

每页独立请求的三个好处：进度可见、能中断、能只重跑一页。代价是比一次性生成多几次调用——手机上这个取舍是对的。

## 实测记录

在 Android 14 模拟器上跑通全链路（用本地 mock LLM 验证，不是只编译通过）：

| 验证项 | 结果 |
| --- | --- |
| API 配置 + 连通测试 | 填 baseUrl/Key/模型，点“测一下”返回可用 |
| 两段式生成 | 6 页全部生成，`bullets/narration/options/code` 齐全 |
| 生成后自动进课堂 | 不用手动找，直接落到第 1 页 |
| 讲解/记忆卡/代码/测验 | 四种页型渲染正常，记忆卡可翻面，测验可判分 |
| 单页重写 | 改后 `narration` 从 60 字变 76 字，界面即时刷新 |
| 知识库挂载 | 抓到的 prompt 里确实带了 `【Finance notes】` 全文 |
| 本地落盘 | `courses.json` / `sources.json` 正确持久化 |

实测中修掉的真 bug：

1. **导航起点抖动**：`startDestination` 依赖异步加载状态，NavHost 重建导致白屏 → 改成加载完成后固定
2. **edge-to-edge 遮挡**：标题被状态栏盖住 → 统一加 `WindowInsets.safeDrawing` padding
3. **流式读取提前结束**：`source.exhausted()` 在 SSE 上不可靠 → 改用 `readUtf8Line() == null` 判尾
4. **单请求无重试**：连接复用偶发失败 → 加 3 次退避重试，4xx 不重试

## 安装

从 [Releases](../../releases) 下载 `ClassDeck-v2.0.0.apk`。Android 7.0+（minSdk 24）。

首次打开会引导你填 API：

| 服务 | 接口地址 | 模型 |
| --- | --- | --- |
| DeepSeek | `https://api.deepseek.com/v1` | `deepseek-chat` |
| 通义千问 | `https://dashscope.aliyuncs.com/compatible-mode/v1` | `qwen-plus` |
| Kimi | `https://api.moonshot.cn/v1` | `moonshot-v1-8k` |
| Ollama 本地 | `http://<你的电脑IP>:11434/v1` | `qwen2.5` |

填到 `/v1` 就行，App 会自动补 `/chat/completions`。

## 自己编译

```bash
echo 'sdk.dir=/path/to/Android/Sdk' > local.properties
./gradlew :app:assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
```

需要 JDK 17、Android SDK 35、Gradle 8.11。Release 用 debug 签名以便直接安装；上架请换自己的 keystore。

## 工程结构

```
app/src/main/java/io/classdeck/
├── ClassDeckApp.kt              依赖装配
├── data/
│   ├── Models.kt                Course / Scene / KnowledgeSource / ApiConfig
│   ├── LibraryRepo.kt           课程与知识库的本地 JSON 持久化
│   └── SettingsRepo.kt          DataStore 存 API 配置
├── api/LlmClient.kt             OpenAI 兼容客户端（流式 + 一次性 + 重试）
├── gen/CourseGenerator.kt       两段式生成、单页重写、JSON 宽容解析
├── kb/MaterialIngestor.kt       材料入库、切块、相关度排序
└── ui/
    ├── MainActivity.kt          导航
    ├── MainViewModel.kt         全局状态 + 生成任务
    ├── home/                    课程列表
    ├── create/                  开课页
    ├── player/                  课堂播放器（五种页型 + TTS）
    ├── kb/                      知识库
    ├── settings/                API 设置
    ├── capture/                 CameraX 拍照
    └── theme/                   配色与排版
```

## 关于 OpenMAIC

[OpenMAIC](https://github.com/THU-MAIC/OpenMAIC) 是清华大学开源的 Web 版多智能体课堂平台（MIT）。它把生成、编排、播放、持久化全放在服务端，是个完整的 Next.js 应用。本项目**没有**复制它的代码，而是借用了它的流程设计（材料 → 大纲 → 场景、agent 按工具编辑课程），在端上重写为适合手机的实现。

## 已知边界

- 不做多智能体对话：手机上多人格讨论是负担，一节课一个清晰的声音更好用
- 不解析 PDF/PPT：本地硬解析不准还拖依赖，建议截图或用文本材料
- 语音用系统 TTS：不需要额外 API，音色取决于手机装了什么引擎
- 课程存在本机，换手机不会自动同步（设计如此，数据不出设备）

## 许可

MIT。
