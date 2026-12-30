# UI 改造审计

## 工程现状

- Kotlin 2.2.20、Gradle 8.13、AGP 8.11.2、Compose BOM 2025.09.00、Material 3、Navigation Compose 2.9.0。支持 API 26 至 36 的构建配置，当前 APK 原生库为 arm64。
- `MainActivity.kt` 挂载主题和 `BoardNoteApp.kt`。导航使用 Compose。页面状态主要由 Compose 管理，`NoteRepository.kt` 提供 SQLite 和本地图片访问，`PpOcrExecutor.kt` 提供端侧 ONNX 推理。`ResultDocumentDecoder.kt` 读取 v0.1 两种已有格式。人工改字由 `block_reviews` 表保存。
- `HomeScreen.kt` 管理工作台、历史列表和系统拍照及选图。`BoardConfirmScreen.kt` 与 `BoardQuadOverlay.kt` 负责四角确认。`ResultScreen.kt` 负责识别核对和改字，复用 `ZoomableSourceImage.kt`。`TextNoteScreen.kt` 持有文字整理及 TXT/Markdown 系统保存入口。
- JVM 测试覆盖解析、来源和文字导出。设备测试覆盖模型、持久化、核对和文字笔记。

## 改造顺序

1. 统一 Material 3 的配色、字号、形状与按钮反馈。
2. 重排工作台，拆出笔记库和设置，复用系统相机及照片选择器。
3. 将四角确认和真实识别状态组织成自适应布局。
4. 为核对页加窄屏可调预览与宽屏双栏；缩放、点选和箭头继续共用原图变换。
5. 优化文字详情、块编辑和格式选择，保持 SQLite、模型、原图与导出行为。
6. 构建、单测、Lint 和可用环境的 UI 测试。

## 依赖及能力核对

Compose Samples 的主题和内容布局以及 Reply 的双栏模式可应用于现有 Compose 工程。现有缩放组件已将绘制和点击共用一个变换，可直接补定位工具。Glasmio 的完整运行要求高于本项目支持的 API 26，本轮用 Material 3 半透明表面实现局部浮层。LightCraft、OSS DocumentScanner、Leaflet 和 Cropify 用于参考操作布局，现有系统相机和四角画布继续承接图像交互。

参考：[Compose Samples](https://github.com/android/compose-samples) · [Adaptive Apps Samples](https://github.com/android/adaptive-apps-samples) · [ZoomImage](https://github.com/panpf/zoomimage) · [Glasmio](https://github.com/NEORUAA/Glasmio) · [LightCraft](https://github.com/bearcraft-studios/lightcraft-android) · [OSS DocumentScanner](https://github.com/ossappscollective/OSS-DocumentScanner) · [Leaflet](https://github.com/potatoproject/leaflet) · [Cropify](https://github.com/MoyuruAizawa/Cropify)

实时相机预览由系统取景器提供。独立自动选板、画质评分、区域模型、自动关系、结构编辑及 ZIP 都属于后续业务能力。现有生产 v0.1 结果提供文字块、置信度及原图多边形；旧示例可包含类型和关系。本轮界面按现有真实数据展示。
