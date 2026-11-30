# OpenMAIC Mobile（安卓客户端）

把 [OpenMAIC](https://github.com/THU-MAIC/OpenMAIC) 装进手机：一个安卓原生外壳，补齐手机浏览器做不了的那部分——**原生相机拍照上传、相册多选、文件选择、麦克风/摄像头授权、全屏视频和白板、下载、返回键、断线重连**。

> 这个 App 不含服务端。它连接你自己部署的 OpenMAIC 实例。

## 为什么是"外壳"而不是重写

OpenMAIC 本体是完整的 Next.js 应用（生成流水线、多智能体编排、Playback 状态机、PostgreSQL 持久化），全部逻辑都在服务端跑，课程生成任务在你离开页面后还要继续。重写成原生 App 等于把整套后端推理再实现一遍，且会和上游版本分叉。

所以这里的取舍是：**服务端仍然是唯一事实来源，App 只是一个称手的窗口**，但把 WebView 在手机上真正缺的能力补上：

| 手机上的问题 | 这里的做法 |
| --- | --- |
| `<input type="file" capture>` 只能弹文件管理器，拍不了照 | CameraX 原生拍照页：前后摄切换、EXIF 方向校正、拍完可预览/重拍 |
| 相册里的照片选不到、选完拿不到稳定 Uri | 选中的内容复制进 App 私有 cache，回填 `content://` 给网页 |
| 麦克风/摄像头被 WebView 静默拒绝 | `onPermissionRequest` 接原生运行时权限，逐项授权 |
| 视频/白板全屏后画面错位 | `onShowCustomView` 挂到专用容器 + 沉浸式系统栏 |
| 上传按钮藏着，手机上不好找 | 检测页面有 file input 时浮出原生拍照键 |
| 返回键直接退出 App | 优先 WebView 后退，退到底才交还系统 |
| 导出 PPTX/PDF 没反应 | 接系统 DownloadManager，带上 Cookie 和 UA |

## 安装

从 [Releases](../../releases) 下载 `OpenMAIC-v1.0.1.apk` 直接安装（Android 7.0+，`minSdk 24`）。

首次启动填服务器地址：

- **自己部署的**：填电脑/服务器的局域网地址，例如 `http://192.168.1.10:3000`（Docker 部署默认 3000 端口）
- **只想先看看**：点「先看看在线演示」，会连官方演示站

## 实测记录

在 Android 14 模拟器（1080×2400，CameraX 虚拟摄像头）上跑通了完整链路，不是只编译通过：

| 验证项 | 结果 |
| --- | --- |
| 连上真实 OpenMAIC 实例 | ✅ 演示站首页完整渲染，含底部导航与工作台 |
| 原生拍照 → 回填网页 | ✅ `input.files` 得到 `shot_*.jpg` / 37654 B / `image/jpeg`，页面内联预览正常 |
| 相册多选 → 回填网页 | ✅ `count=2`，`52592 B` 与 `60056 B` 两张，字节数与源文件一致 |
| 权限申请 | ✅ 首次进入弹出系统相机授权，拒绝时降级到相册 |
| 悬浮拍照键 | ✅ 仅在页面存在 `file input` 时出现 |

实测中发现并修掉的问题：初版相册走单选契约，多选 `input` 只回填一张；现按 `FileChooserParams.MODE_OPEN_MULTIPLE` 分流到多选契约，1.0.1 已修复。

## 自己编译

需要 JDK 17、Android SDK（platform 35 + build-tools 35）、Gradle 8.11。

```bash
# local.properties 里指向你的 SDK
echo 'sdk.dir=/path/to/Android/Sdk' > local.properties

./gradlew :app:assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
```

Release 用 debug 签名，保证能直接装；要上架请自己换 keystore。

## 工程结构

```
app/src/main/java/io/openmaic/mobile/
├── MaicApp.kt                    Application、默认服务器常量
├── Prefs.kt                      只存"连哪台服务器"等设备级设置
├── ui/
│   ├── SetupActivity.kt          服务器地址填写 + 可达性探测
│   ├── MainActivity.kt           WebView 外壳主界面
│   ├── WebViewActivity.kt        独立网页窗口（深链/通知进入）
│   └── PhotoCaptureActivity.kt   CameraX 拍照 / 相册 / 文件
├── web/NativeBridge.kt           注入的 window.OpenMAICNative
└── util/UrlRules.kt              链接路由、同源判断、下载识别
```

## 网页侧可用的原生桥

页面里可以直接调（不改前端也能用，只是更顺手）：

```js
if (window.OpenMAICNative?.isAndroidNative()) {
  window.OpenMAICNative.takePhoto();   // 拉起原生相机
  window.OpenMAICNative.pickImage();   // 相册多选
  window.OpenMAICNative.pickFile();    // 任意文件
  window.OpenMAICNative.setFullscreen(true);
}
```

App 还会给 `<html>` 打上 `class="openmaic-android"` 和 `data-openmaic-native="android"`，前端要做移动端样式时可以据此分支。

## 已知边界

- 只处理 UI 适配，**不改 OpenMAIC 的生成逻辑、模型配置和持久化**——那些都在服务端
- 明文 HTTP 是放开的（`usesCleartextTraffic`），因为局域网自部署常是 `http://192.168.x.x`
- 服务器需要 HTTPS 时才能用麦克风（Chrome 内核要求安全上下文），这是 WebView 的限制

## 许可

外壳代码 MIT。OpenMAIC 本身由清华大学 THU-MAIC 开源，同样 MIT。
