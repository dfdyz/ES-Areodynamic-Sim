# EntityStudio：无基础 bufferView 的稀疏形态键导致 glTF 导入失败

环境：Minecraft 1.21.1，EntityStudio 21.0.0.4.alpha，LDLib2 2.2.50，Java 21，Windows。原始文件由 Blender 4.5.14 LTS 导出。最小复现不依赖 Blender、骨架、动画或原始模型。

1. 在 ES 中按默认设置分别导入 `dense.glb` 和 `sparse.glb`。自动化对照直接调用 `new GltfImporter().importModel(file, ImportSettings.DEFAULT)`。
2. 两者都是相同的三角形，只有一个 `Raise` 形态键，将第 3 个顶点沿 Z 移动 1。预期两个文件都能导入并得到一个形态键。
3. 实测 dense 成功且形态键数为 1；sparse 失败，`conversion_failed`：`java.lang.NullPointerException: Cannot invoke "de.javagl.jgltf.model.AccessorData.getNumElements()" because "data" is null`。两者共有的法线和 UV 提示不影响对照。

差异：sparse 的 `accessors[1]` 没有基础 `bufferView`，按 glTF 2.0 应以零初始化，再应用 `sparse.indices` / `sparse.values`。本例只覆盖索引 2。参考 https://registry.khronos.org/glTF/specs/2.0/glTF-2.0.html#sparse-accessors 。

排查线索（源码推断，非完整堆栈）：`GltfImporter.readMorphTargets` 读取 POSITION 后调用 `readFloats`，约第 1991–1992 行直接对 `accessor.getAccessorData()` 的返回值调用 `getNumElements()`。建议核查底层读取器对缺省基础数组的处理，同时确保非零稀疏增量没有被忽略。

原始案例含 36 个非基础形态键，分布于 3 个 primitive，共 108 个稀疏 accessor。关闭 Blender 的 `export_try_sparse_sk` 和 `export_try_omit_sparse_sk` 后导入成功。`original.log` 是原始错误摘录，`probe.log` 为最小对照实测，`reproduce.py` 可用 Python 3 重新生成两个 GLB。
