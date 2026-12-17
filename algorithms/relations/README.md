# 板书关系候选 · Android 算法交接

这里保存 A 侧算法的 Kotlin 源码快照。现有 Android 工程已集成相同实现，勿把同名类重复加入工程。本目录没有独立 APK，也无需将移动端依赖装入 Python 环境。

- RelationDetector.kt 使用 OpenCV Android 4.12.0，从已按 EXIF 转正的 LoadedImage 读取 bitmap、displayScale 和 originalHeight，运行 Canny 和概率霍夫直线检测。依赖 Android 工程提供的 com.justcolaboy.boardnote.util.LoadedImage。
- RelationGeometry.kt 将线段与文字块边界匹配。检查遮挡、端点是否朝向内容块、基线和表格边界。双翼明确时判断方向，其余候选保留为普通关联。
- ResultModels.kt 和 BoardRelations.kt 给出 Kotlin 序列化结构和候选操作。来源块由所在的 blocks 元素决定，to 对应目标块 ID，polyline 使用正向原图坐标。状态为 pending、confirmed 或 manual。启发式分数未校准，自动结果均须核对。W1 的 Python 传输 schema 保持不变。
- tests/BoardRelationsTest.kt 为几何单测，可放入同一 Kotlin 工程的测试源码集，使用 JUnit 4.13.2。覆盖左右及竖直箭头、深浅背景、普通连线、下划线、表格拐角和跨块误连。只在有限样本上做过回归，尚无真实场景精确率结论。
