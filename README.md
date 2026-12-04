# Aurora Optimizations 2.1.7

Minecraft **26.2** · Fabric · Java 25 · 客户端优化模组

Aurora 根据真实帧率调整渲染距离与画质，并在启动时优先强制 Minecraft 26.2 的 Vulkan 后端。

## 功能

- 强制 Vulkan 后端；Vulkan 不可用时安全回退 OpenGL。
- 帧率自适应：自动调整渲染距离、实体渲染距离和粒子。
- 增量渲染距离：手动/自动调低时剔除 section，调高时从 32 区块基线恢复，不整块重建。
- Sodium 0.9.2 Vulkan/OpenGL 路径适配。
- OpenGL 兼容层：注入前探针验证，通过才接管（见下文），失败自动回退。
- 游戏内 Mod Menu 配置：
  - 通用：总开关、自动应用、日志、调试、强制 Vulkan、启动回退、显示描述、手动距离增量。
  - 自适应：目标 FPS、采样、冷却、预热、阈值、紧急档位、最大档位、最小距离。
  - 渲染：自适应距离/实体/粒子、增量剔除、保留服务端区块、Sodium 兼容。
- 滚动列表、数字滑块、悬停描述、红色重置按钮和二次确认。
- 总开关关闭后除总开关外全部设置变灰。

## 启动后端

- 默认 `forceVulkan=true`，通过 preLaunch + Options 注入，不要求玩家添加 `--graphicsBackend vulkan`。
- 26.2 的 Vulkan 后端仍标记为实验性；驱动崩溃或启动失败时回退 OpenGL。
- 上一次启动未正常退出时不会再次强制 Vulkan，避免崩溃循环。

## OpenGL 兼容层（2.1.6 重写）

只调用 OpenGL 的模组（光影、旧渲染模组）在 Vulkan 后端上无法直接运行。Aurora 通过 Mesa
运行时接管 OpenGL，让这些模组继续工作，底下的驱动由 Aurora 选择：

| 配置档 | 底层 | 说明 |
| --- | --- | --- |
| `zink` 系列 | Vulkan | 真正的 OpenGL-on-Vulkan |
| `d3d12` | Direct3D 12 | 同一套 Mesa 栈，硬件加速，但只到 GL 4.1（见下方门槛） |
| `llvmpipe` | CPU | 仅排查用 |

### 2.1.5 为什么卡死

用 Vulkan API dump 定位到具体位置：`wglCreateContext` 成功，随后 Mesa 在
`wglMakeCurrent` 里无限阻塞，最后一条 Vulkan 调用是 `vkCreateSwapchainKHR`。
Windows 不会返回，游戏就停在 `glfwCreateWindow`，无法退出。

### 2.1.6 的做法

注入前先验证，验证不通过就完全不注入：

1. `ZinkProbe` 在**独立 JVM** 里建真实 WGL 窗口、选像素格式、建上下文、读 `GL_RENDERER`，
   再建一个 3.2 核心上下文（Minecraft 实际要求的就是它）。
2. 父进程设死超时；超时就 `destroyForcibly`，一次死锁只损失一个超时，不会冻结游戏。
3. 按 `zink` → `zink-lazy` → `zink-no-timelines` → `zink-fifo` → `zink-no-layers`
   → `d3d12` → `llvmpipe` 顺序找第一个真正可用的配置档。
4. 结果写入 `config/aurora/zink-probe.json`，按运行时文件指纹缓存，之后启动不再重复检测。
5. 只有验证通过的配置档才会被应用到游戏进程（设置环境变量 + 预加载 `opengl32.dll`）。

Mesa 运行库内置在 jar 里（`assets/aurora/native/windows-x64/`），首次使用解压到
`.minecraft/aurora/zink/`，并校验 SHA-256；被替换或写坏的 DLL 会被重新解压。

游戏内「后端」页可以调：Mesa 兼容层开关、对 OpenGL 使用 Mesa、注入前探针检测、
探针超时、配置档选择、D3D12/软件兜底、下次启动重新检测、启动回退。

### 4.6 门槛与 D3D12 的真实情况

探针不只验证"能否建上下文"，还要求能建一个 **4.6 核心上下文**。原因是实测出来的，不是假设：

- Mesa 26.3.1 的 `d3d12` 驱动能正常创建 3.2 上下文、报告 GL 4.1，`glGetString` 也一切正常；
- 但 Minecraft 26.2 在这条路径上会在**资源加载阶段**（字体/纹理上传）以原生错误 `0x80070057` 直接结束进程，根本到不了标题界面；
- 所以 2.1.6 "检测通过就注入"会得到一个能启动、但必崩的游戏。

2.1.7 起，`d3d12` 会被判为 `gl46-unavailable` 并拒绝，状态面板会直接写出来。你的机器上 Mesa 因此处于关闭状态，游戏走原生驱动（实测 `GL 3.3.0 - Build 32.0.101.7088`，正常进入标题界面）。

### 2.1.7 的 Mesa 调优（等 zink 可用时生效）

- 着色器缓存改为实例内 `aurora/mesa-cache`，可调上限（256MB–8GB）。Mesa 不会自己创建该目录，传一个不存在的路径会让它写缓存失败并带走整个进程，所以 Aurora 会先创建并试写。
- 可选 Mesa GL 多线程（`MESA_GLTHREAD`），默认关闭。

> 结论：在你当前这台 Intel Iris Xe + Mesa 26.3.1 上，OpenGL 兼容层实际不可用——Zink 死锁、D3D12 版本不够。面板会如实显示，不会让游戏崩。

## 安装

1. Minecraft **26.2**
2. Fabric Loader **0.20.1+**
3. Java **25**
4. 将 `aurora-2.1.5.jar` 放入 `.minecraft/mods/`
5. Mod Menu 20.0.3+ 可选，用于游戏内配置
6. Sodium 0.9.2 可选

Aurora 本身不需要 Fabric API。

## 说明

- 客户端优化，不优化独立服务端 tick；不是 Sodium/Lithium 的替代品。
- 增量距离会预分配 32 区块，内存占用更高；可在通用页关闭手动距离增量。
- 原生 Vulkan 与 Sodium/Sodium 兼容模组优先；Iris/光影仍主要依赖 OpenGL，不能在原生 Vulkan 下保证。
- 不是 Mojang / Microsoft 官方产品，MIT 协议。

## 从源码构建

需要 **JDK 25** 与 **Gradle 9.8+**（Fabric Loom 1.19.3 的硬性要求）。

1. 在 `libs/` 放入两个 compileOnly 依赖，它们不随仓库分发：
   - `sodium-fabric-0.9.2+mc26.2.jar`
   - `modmenu-20.0.3.jar`
2. Mesa 的 Windows 运行库在 `native/windows-x64/`（`opengl32.dll` + `libgallium_wgl.dll`，约 62 MB），
   由 **Git LFS** 托管，构建时会打进 jar。克隆前请先装 Git LFS：

   ```bash
   git lfs install
   git clone https://github.com/jiangzairan/Aurora-Optimizations.git
   ```

   没有装 LFS 时克隆到的只是指针文件，构建出来的 jar 会缺运行库，
   OpenGL 兼容层启动时会报 `missing-runtime`（其余功能不受影响）。
3. `./gradlew build` → 产物在 `build/libs/aurora-<version>.jar`。
4. `./gradlew runClient` → 启动开发客户端（`run/` 已被忽略）。

## 目录结构

```
src/main/java        模组入口与通用代码
src/client/java      客户端逻辑、Mixin、Mesa 运行时管理、配置界面
src/client/resources Mixin 配置与语言文件
src/test/java        单元测试（30 个）
```
