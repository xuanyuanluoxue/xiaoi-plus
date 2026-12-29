# 内核（`rust/`）

> 这里是**内核源码**，位于 `xiaoi-plus` 仓库的 `rust/`、随仓库一起版本控制。
> 构建 APK 时由 Gradle 从这里交叉编译出 `libxiaoi_jni.so`——**仓库里没有、也不存预编译产物**。

## 一句话定位

内核 = 「算出来是什么」的纯逻辑 + 一个 JNI 桥。它经 `:sdk-native` 暴露给宿主与壳，
和 `sdk-protocol` / `sdk-client` 一样属于对外 SDK（Apache-2.0）。

| 谁 | 与内核的关系 |
|---|---|
| `:sdk-native`（AAR） | 内核的 Java 门面：`XiaoiCore` + 发布时打进 AAR 的 `.so` |
| `:hook`（GPL-3.0） | 用内核做版本映射 / 改写决策 / 提示词 / 超级岛参数；hook 本身仍是 Java |
| `:app`（GPL-3.0） | 读版本与适配信息 |
| 第三方 | 只依赖 `xiaoi-sdk-native` AAR 就能拿到内核，**不需要装 NDK** |

## 目录

```
rust/
├── Cargo.toml            workspace（version / license / release profile）
├── Cargo.lock            入库：交叉编译要可复现
├── .cargo/config.toml    交叉编译 linker + 16 KB 页对齐
├── xiaoi-core/           纯逻辑，零第三方依赖
│   └── src/
│       ├── lib.rs        模块声明与 re-export
│       ├── version.rs    版本映射表（哪个小爱版本对应哪些混淆名）
│       ├── policy.rs     改写决策（什么时候覆盖、什么时候放手）
│       ├── prompt.rs     系统提示词合并与占位符渲染
│       └── island.rs     超级岛 miui.focus.param（param / sample / spec）
└── xiaoi-jni/            JNI 桥 → libxiaoi_jni.so（cdylib）
    └── src/lib.rs        导出 Java_plus_xiaoi_sdk_kernel_XiaoiCore_*
```

## 构建链

```
rust/xiaoi-core + rust/xiaoi-jni
        │  :sdk-native:buildRust   （cargo build --release --target ×3）
        ▼
sdk-native/build/generated/rustJniLibs/<abi>/libxiaoi_jni.so
        │  :sdk-native:copyRustLibs + jniLibs.srcDir
        ▼
:app / :hook  （implementation(project(":sdk-native"))）  →  APK
```

- `git ls-files '*.so'` 为 **0**：仓库里没有任何预编译产物，`sdk-native/src/main/jniLibs` 也不存在。
- 只有 `publish` 打包 AAR 时才把 `.so` 带进去。「预编译」描述的是**AAR 使用者**的体验
  （拿到 AAR 就不用 NDK），不是本仓库的构建方式——本仓库每次都是从源码编。

## 两套版本号

| 号 | 值 | 对外？ |
|---|---|---|
| `sdkVersion`（`gradle.properties` / `SdkInfo.VERSION`） | 0.6.0 | **是**，唯一对外版本 |
| 内核 crate 版本（`rust/Cargo.toml`） | 0.2.0 | 否，只用于诊断（`XiaoiCore.version()`） |

「版本只有一个」指的是 `sdkVersion`。`.so` 随 APK 一起打包，不存在「旧库配新 Java」的错配窗口，
所以给内核补能力时不必每次给 crate 起新号——2026-12 给内核加 `island` 模块就是这么处理的。

## 测试与边界

```bash
cargo test --manifest-path rust/Cargo.toml   # 46 项（core 41 + jni 5）
```

**不许**：I/O、Android 依赖、`unsafe`、第三方运行时依赖（`xiaoi-core` 目前零依赖）。
需要 `Context` 的事（发通知、读系统设置）一律留在 `:hook`——内核只产出「是什么」，
不碰「怎么发出去」。

更多背景（为什么用 Rust、三个踩过的坑、符号命名规则）见
[docs/rust-integration.md](../docs/rust-integration.md)。
