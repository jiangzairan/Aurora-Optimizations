Minecraft 26.2 · Fabric Loader 0.20.1+ · Java 25 · 客户端模组

## 本次更新

- **修复「探针通过但游戏必崩」**：D3D12 档能建 3.2 上下文，却让 26.2 在资源加载阶段以原生错误 `0x80070057` 结束。探针现在额外要求 4.6 核心上下文，建不出来就拒绝注入，不再交出会崩的配置。
- **新增实时后端面板**：后端、真实 `GL_RENDERER`、GL 版本、4.6 是否可用、检测结果与拒绝原因、当前调优，全部来自运行时实际值。
- **新增 Mesa 调优**：实例内着色器缓存（`aurora/mesa-cache`，256MB–8GB 可调，先建目录并试写再导出）、可选 `MESA_GLTHREAD`。
- 面板不再把探针的驱动当成实际渲染器。

## 已知限制

当前测试机（Intel Iris Xe + Mesa 26.3.1）上 OpenGL 兼容层不可用：Zink 在 `vkCreateSwapchainKHR` 死锁，D3D12 只到 GL 4.1 且会让 26.2 崩溃。探针会拒绝这两条路径，游戏回落原生驱动（实测 GL 3.3.0，正常进标题界面）。

## 安装

1. Minecraft 26.2 + Fabric Loader 0.20.1+
2. Java 25
3. 把 jar 放进 `.minecraft/mods/`
4. 游戏内配置需要 Mod Menu 20.0.3+（可选）

jar 已内置 Mesa 26.3.1 的 Windows 运行库，无需额外下载。
