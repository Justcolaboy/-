# 课堂学习助手 · BoardNote

Android 课堂笔记应用，使用本地 OCR 检测与识别模型。支持课程和章节、收藏、批量回收、文字标注、公式框选与离线 KaTeX 排版、资料导入、PDF 与 ZIP 导出。AI 学习工具包括讲解、练习、知识框架和错题复习。

## 公开版本

使用 JDK 21 和 Android SDK，运行 ./gradlew testDebugUnitTest assembleDebug。Windows 使用 gradlew.bat。离线 OCR 资源位于 app/src/main/assets/ocr。公式框选使用通用 OCR，专用公式模型仅作桌面评估。

团队网关、云存储适配器、供应商专用搜索、凭据和签名文件不随仓库分发。默认构建不连接团队服务。自建服务可通过 Gradle 属性 boardNoteAiUrl 和 boardNoteCirclesUrl 设置 HTTPS 地址。server 提供通用接口与 SQLite 学习圈实现。历史文档中的联网测试记录指开发环境。请勿将真实配置提交到仓库。

- [桌面 OCR 与交付记录](README-ocr.md)
- [开发记录](docs/android-status.md)
- [接口约定](docs/interface.md)
- [OCR 实验说明](experiments/README.md)

## Android 开发记录

第二十届全国大学生软件创新大赛参赛作品。Android 端离线板书识别与核对笔记应用。

Android 端可离线 OCR、核对、管理与导出板书笔记。AI 摘要、知识点和校对使用单独部署的联网服务。

## 当前能力

- 系统相机拍照 / 相册选图；
- EXIF 方向校正，按最长边降采样显示；
- 板面四角手动框选，支持拖动、重置、使用全图；
- 读取 `result_v0.1.json`，按块展示笔记；
- 原图与笔记联动：点块定位原图，点原图选中块；
- 原图双指缩放、拖动，框随图变换；
- 待核对状态与置信度展示；
- 联网文字整理，摘要和知识点关联原文块（需自行部署通用网关）。

## 目录

```
app/                    Android 应用
  src/main/assets/      示例板书图与 mock 结果
schema/                 result.json 协议样例
docs/                   接口约定、B 工作计划、状态
```

## 打开方式

1. 用 Android Studio 打开本目录；
2. 等待 Gradle Sync；
3. 连接 Android 8.0（API 26）以上真机，运行 `app`。

本机已安装 JDK 21、Android SDK（`D:/Android/Sdk`）与 API 36。`local.properties` 不提交，换机后用 Android Studio 重新指向 SDK。

命令行构建：

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
```

当前 arm64 debug APK 约 74 MB，包含 OCR 模型及运行库。

## 关键约定

- 所有坐标以 **正向原图左上角** 为原点，单位像素；
- 模型输出、叠框、裁片、JSON 共用同一坐标基准；
- A/B 传输使用已冻结的 [v0.1 JSON Schema](schema/result_v0.1.json)，旧版内置演示通过兼容读取保留；
- 模型包与前后处理见 [docs/interface.md](docs/interface.md)。

## 文档

- [接口约定](docs/interface.md)
- [B 的八周工作清单](docs/b-workplan.md)
- [当前状态](docs/status.md)
- [两人分工计划](docs/planning/两人分工计划.md)
- [计划改进方案](docs/planning/计划改进方案.md)

## 下一步

- W1：真机跑通官方 PP-OCRv6 模型，记录 P95 / PSS / 模型包大小；
- W2：接真实 JSON，本地存储与草稿恢复；
- W3：全类型编辑、待核对、导出草稿。

