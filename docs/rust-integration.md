# 内核集成记录（Rust ↔ JNI）

> 起点 2026-12-11（REDMI K90 Ultra / 小爱 8.2.81.10409 / Vector v2.2）；
> 0.4.0 起内核搬进 `sdk-native`，当前 `sdkVersion 0.6.0`、内核 `0.2.0`。

## 为什么用 Rust，以及边界在哪

Xposed 模块入口必须是 `XposedModule` 的 JVM 子类（框架用 `Class.forName` 加载
`META-INF/xposed/java_init.list` 里的类名），**Rust 无法提供这个入口**。所以分工是：

| 层 | 语言 | 理由 |
|---|---|---|
| 版本映射表、改写决策、提示词合并 | **Rust** | 纯逻辑，可 `cargo test` 秒级验证，是项目的知识资产 |
| hook 入口、`hook().intercept()` | Java | 框架协议，参数是 Java 对象 |
| 设置界面 | Kotlin | Compose |

## 模块结构

```
rust/
├── Cargo.toml            workspace
├── .cargo/config.toml    交叉编译 linker + 16KB 页对齐
├── xiaoi-core/           纯逻辑，零依赖（进 .so）：version.rs / policy.rs / prompt.rs / island.rs
└── xiaoi-jni/            JNI 桥，cdylib → libxiaoi_jni.so
```

Java 侧 `plus.xiaoi.sdk.kernel.XiaoiCore`（`:sdk-native`）只做三件事：拿类名、`Class.forName`、`hook()`。
0.4.0 起内核从 `:hook` 搬到 SDK：JNI 入口 + `.so` 一起打进 `xiaoi-sdk-native` 的 AAR，
宿主与壳都用它，但谁都不用（也不能）依赖 GPL 的 hook 实现。

### 源码从哪来、产物去哪

| 环节 | 事实 |
|---|---|
| 源码位置 | **本仓库** `rust/`（`git ls-files rust` 有 11 个文件，含 `Cargo.lock`） |
| 仓库里有没有 `.so` | **没有**：`git ls-files '*.so'` = 0，`sdk-native/src/main/jniLibs` 不存在 |
| APK 用的内核哪来的 | 构建期 `:sdk-native:buildRust`（cargo 交叉编译 3 个 target）→ `build/generated/rustJniLibs/` |
| `:app` / `:hook` 怎么拿 | `implementation(project(":sdk-native"))`——编源码，不是拉预编译包 |
| 什么时候才「预编译」 | `publish` 打 `xiaoi-sdk-native` AAR 时把 `.so` 装进去；这是**AAR 使用者**的体验 |

所以「APK 依赖已构建好的内核」这个说法不成立：改一行 `island.rs`，下一次 `assembleRelease`
就会重编 `.so`（`buildRust` 把 `rust/*/src`、`Cargo.toml`、`Cargo.lock`、`.cargo/config.toml`
都当作输入）。内核自己的入口文档见 [rust/README.md](../rust/README.md)。

### 两套版本号

`sdkVersion`（0.6.0）是**唯一对外版本**；内核 crate 版本（`rust/Cargo.toml`，0.2.0）不对外，
只出现在日志与关于页的诊断信息里。`.so` 随 APK 打包，不存在「旧库配新 Java」的错配窗口，
所以给内核补能力不必每次起新号（2026-12 的 `island` 模块就是这么加的）。

### 导出符号（19 个）

| 组 | 符号 |
|---|---|
| 版本 | `nativeVersion` `nativeSupportedList` `nativeIsSupported` `nativeEnsureVersion` `nativeClassFor` |
| 改写策略 | `nativeOverride` `nativeIsActive` `nativeSlotCount` `nativeSupportsVision` `nativeProviderId` |
| 提示词 | `nativePromptMerge` `nativePromptRender` `nativePromptExitCount` `nativePromptExitClass` `nativePromptExitMethod` |
| 超级岛 | `nativeIslandParam` `nativeIslandSample` `nativeIslandSpec` `nativeIslandDocUrl` |

超级岛这组的 Java 包装是 `XiaoiCore.safeIslandParam/Sample/Spec/DocUrl`，说明文本与
`param_v2` 结构都在 `rust/xiaoi-core/src/island.rs` 里，Java 侧不留第二份。

## 产物

| ABI | .so 大小 |
|---|---|
| arm64-v8a | ~272 KB |
| armeabi-v7a | 同上量级 |
| x86_64 | 同上量级 |

用 `opt-level="z"` + `lto` + `strip` + `panic="abort"`，比默认配置小很多（预估的 2 MB 没有出现）。

## 三个必须踩过的坑

### 1. `System.loadLibrary` 在 Xposed 进程里必然失败

模块代码运行在**小爱进程**中，`System.loadLibrary("xiaoi_jni")` 会按**宿主**的 native 库搜索路径查找，
那里没有我们的 `.so`：

```
java.lang.UnsatisfiedLinkError: No implementation found for
  java.lang.String plus.xiaoi.sdk.kernel.XiaoiCore.nativeVersion()
  - is the library loaded, e.g. System.loadLibrary?
```

**这个报错极具误导性**：它看起来像「符号没导出」，实际是「库根本没加载」。

正确做法：从模块自己的 APK 里取出对应 ABI 的 `.so`，释放到可写目录，再用绝对路径
`System.load(path)`。实现见 `XiaoiCore.extract()`。

> 释放目录要用模块自己的 `ApplicationInfo.dataDir` / cache，别用 `/data/local/tmp`：
> 主进程 `onModuleLoaded` 早于 `Application` 创建，`currentApplication()` 为 null 时会退到
> `/data/local/tmp` 而写不进去，表现为 `内核=unavailable` → **MCP 起不来**（1.0.5 修的就是这个）。

### 2. JNI 符号名必须逐字符对齐

Rust 导出：

```rust
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeVersion(...)
```

Java 必须声明成同名：

```java
private static native String nativeVersion();   // ✅ 对应上面的符号
private static native String version();         // ❌ 期望 ..._XiaoiCore_version
```

两者不一致时同样是 `No implementation found`，而且库明明加载成功。
**症状和坑 1 完全一样，只能靠对比符号表区分**：

```powershell
llvm-nm.exe -D --defined-only libxiaoi_jni.so | Select-String Java_plus
```

### 3. Android 16+ 强制 16 KB 页对齐

默认链接出来的 `.so` 是 4 KB 对齐，装机后系统直接弹窗：

> 此应用不符合 16 KB 对齐要求。ELF 文件对齐检查失败。
> `lib/arm64-v8a/libxiaoi_jni.so`: LOAD 区段未对齐

并且在日志里表现为加载失败（又双叒是 `UnsatisfiedLinkError`）。修复：链接期加参数

```toml
[target.aarch64-linux-android]
rustflags = ["-C", "link-arg=-Wl,-z,max-page-size=16384"]
```

验证：

```powershell
llvm-readelf.exe -l libxiaoi_jni.so | Select-String LOAD
# 期望最后一列是 0x4000（16 KB），不是 0x1000（4 KB）
```

## 工具链安装要点

| 步骤 | 命令 | 备注 |
|---|---|---|
| Rust | `winget install Rustlang.Rustup` | 装完 `rustc` 可能仍不可用，需 `rustup toolchain install stable` |
| 镜像 | `RUSTUP_DIST_SERVER=https://mirrors.ustc.edu.cn/rust-static` | 直连官方源 TLS EOF |
| 宿主链接器 | `rustup toolchain install stable-x86_64-pc-windows-gnu` | **MSVC 的 `link.exe` 会被 Git 自带的 Unix `link` 抢先解析** |
| mingw | `winget install BrechtSanders.WinLibs.POSIX.UCRT` | GNU 工具链需要它 |
| Android target | `rustup target add --toolchain stable-x86_64-pc-windows-gnu aarch64-linux-android armv7-linux-androideabi x86_64-linux-android` | **target 是按工具链隔离的**，装错工具链等于没装 |
| NDK | `android.exe sdk install "ndk;27.2.12479018"` | `sdkmanager` 已 deprecated 且连不上 Google 仓库 |

Rust 不在默认 PATH：`$env:USERPROFILE\.cargo\bin\cargo.exe`。

## 验证结果（真机）

```
xiaoi+ : 模块已加载 api=102 framework=Vector 2.2 内核=ok v0.2.0
         已适配=8.2.65.4714,8.2.70.8421,8.2.81.10409,8.2.90.11316
xiaoi+ : 目标版本 8.2.90.11316，开始安装
xiaoi+ : hook 已生效 3/3（配置类 sm.a，内核 0.2.0）+ 视觉=on 标识=on 提示词=off
```

停用后：

```
xiaoi+ : 配置未启用或不完整，保持默认行为
```

**内核的版本查询、版本匹配、策略判断全部在真机上工作。**

## 测试

```
cargo test          → 46 项（xiaoi-core 41 + xiaoi-jni 5）
bash tests/run.sh   → 467 项 + examples/sdk-demo
```

Rust 侧覆盖版本映射、宽松匹配、槽位越界、策略的每条边界、提示词幂等合并；
Java 侧覆盖配置解码、MCP 协议、记忆文档、用量与 SDK 客户端。

## Gradle 集成

`sdk-native/build.gradle.kts` 里的 `buildRust` 任务（0.4.0 前在 `hook` 里）：

- 调 cargo 编译 3 个 ABI（arm64-v8a / armeabi-v7a / x86_64）
- `copyRustLibs` 收集到 `jniLibs/<abi>/`
- 通过 `android.sourceset.disallowProvider=false` 让 jniLibs 接受 Provider
  （AGP 9 的 Variant API 对 `Copy` 任务不友好）

⚠️ **改了 `rust/.cargo/config.toml` 必须让 `buildRust` 重跑**——它已加入 `inputs.file`，
否则缓存会跳过，改了链接参数也不生效。

## 加一个新版本要动什么

1. 反编译目标小爱版本，逐槽位定位（`Slot` 8 个：Config / SystemPrompt / Vision /
   RequestBuilder / LlmClient / Facade / AgentDefinition / CliService）
2. 在 `rust/xiaoi-core/src/version.rs` 的 `KNOWN` 里追加一条 `Profile`
3. `verified` 字段只写**有证据**的能力（例如「模型重定向 / 视觉开关 / 系统提示词（全槽位已核对）」）
4. `cargo test` + 真机验证模型重定向实际生效
5. 提示词出口列表 `prompt_exits` 也要重新扫一遍核对

**不要在 Java 侧再写一份版本表**——两份真相必然走散。
