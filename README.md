# GlobalEQ

Android 全局音效均衡器与自研 DSP 控制端。提供 **15 段图形 EQ、4 段参数 PEQ、虚拟低音、混响、虚拟环绕、动态压缩/限幅、瞬态整形、谐波激励、空气感、频谱与电平表**，并内置多套手机外放场景预设。

## 三层音效挂载（自动检测）

GlobalEQ v5.8 会按设备能力自动选择可用后端，不写死机型：

| 层级 | 权限要求 | 挂载方式 | 能力 |
|---|---|---|---|
| 普通（免 Root / 免 Shizuku） | 无 | 自动探测系统 `DynamicsProcessing` / `Equalizer`，优先挂全局 `session 0`；被 ROM 限制时自动退回播放器会话广播挂载 | 系统效果器 EQ + 压缩 + 可选的 PresetReverb / Virtualizer |
| Shizuku 增强 | Shizuku App + 授权 | 检测 Shizuku 服务与权限，使用系统效果器挂载 | 同上，适合不想 Root 但已装 Shizuku 的用户 |
| Root 自研引擎 | KernelSU / Magisk | 扫描 `/vendor/etc`、`/system/etc` 下实际注册 `globaleq` 的 `audio_effects` 配置，通过 HAL `IEffect` 运行 `libglobaleq.so` | 完整 15 段 EQ、PEQ、虚拟低音、混响、环绕、瞬态、激励、动态处理与最低延迟 |

在 App 内进入 **更多 → 工具与测试 → 一键自检与修复**，顶部会显示三条挂载链的检测结果，并可手动选择 **自动 / 普通 / Shizuku / Root**。非 Root 模式下，调音台读写会自动切换到本地配置和系统效果器桥接。

## 适用版本

- **Android 10 及以上**（minSdk 29，targetSdk 36）；Android 9 及以下不支持。
- **App 本体为纯 Java**，无 ABI 限制。
- **Root 模块**当前预编译库为 `arm64-v8a`；`module/` 内的 HAL 挂载脚本与配置按 Redmi K70 Pro（HyperOS 4 / Android 17 / SM8550 / KernelSU）验证，其他机型需按实际 `audio_effects` 路径适配。
- **Shizuku**：需要安装 Shizuku App 并通过 ADB 或 Root 启动服务，授权 `moe.shizuku.manager.permission.API_V23`。
- 蓝牙耳机 / USB 声卡是否经过系统效果器取决于设备音频路由；Root HAL 引擎按机型音频链覆盖。

## 内置预设

v5.8 的 APK 已内置以下三个手机外放校准预设（不再依赖自定义槽位）：

| 索引 | 名称 | 说明 |
|---|---|---|
| 17 | CF听声辨位·外放 | 基于 Redmi K70 Pro 扬声器低频实测（f10≈189–230 Hz），压 160/250 Hz 避免枪声闷响，抬 400 Hz–2.5 kHz 强化脚步 |
| 18 | 手机哈曼卡顿 | 虚拟低音 8 + PEQ + 激励/空气感/瞬态，偏暖、包围感强的流行向调音 |
| 19 | 游戏沉浸式 | 虚拟低音 4.5 + 大厅/教堂式混响 + 虚拟环绕 3.0，适合开放世界/洞穴/雨林环境氛围 |

> 这三个预设的滤波与增益按 Redmi K70 Pro 外放校准。换到其他手机使用时可以正常选择，但建议先试听，必要时重新校准低频或降低虚拟低音/增益。

## 使用方法

1. 安装 `dist/GlobalEQ-Controller-v5.8.apk`（允许未知来源安装）。
2. 打开 App，进入调音台或预设页调整音色；底部「应用」保存并即时生效。
3. 查看挂载状态：**更多 → 工具与测试 → 一键自检与修复**。
   - 免 Root 手机：保持「自动」或选择「普通」，会自动尝试 `session 0` 全局挂载；若系统不支持则监听播放器会话。
   - 已装 Shizuku：选择「Shizuku」并允许授权。
   - 已刷 KernelSU/Magisk 模块：选择「自动」，检测到 `hal_ieffect` 时使用自研 C 引擎。
4. 广播控制示例（调试/自动化）：

```bash
adb shell am broadcast -a com.globaleq.control.PRESET --ei index 18 -p com.globaleq.control
adb shell am broadcast -a com.globaleq.control.PRESET --es name "游戏沉浸式" -p com.globaleq.control
adb shell am broadcast -a com.globaleq.control.SET --es virtual_bass 6 -p com.globaleq.control
```

## 从源码构建

要求：

- Windows + PowerShell 7（或 Windows PowerShell 5.1）
- Android SDK Platform 36、Build-Tools（含 aapt2 / d8 / apksigner / zipalign）
- JDK 21+

```powershell
$env:JAVA_HOME = "C:\Path\To\jdk-21"
$env:ANDROID_HOME = "C:\Path\To\Android\Sdk"
pwsh -File .\build_app.ps1
```

产物输出到 `dist/GlobalEQ-Controller-v5.8.apk`。首次构建会自动生成 `app/debug.keystore`（未提交到仓库）。

## 目录结构

```
app/          Android 控制端（Java，原生 aapt2/javac/d8 构建）
src/          自研 C 音效引擎 globaleq.c
aidl-src/     Android AIDL 音频效果接口定义
module/       KernelSU/Magisk Root 模块（脚本、音效注册配置、libglobaleq.so）
libs/         Shizuku API / Provider jar（Apache-2.0）
third_party/  Binder NDK / libfmq 头文件
dist/         已构建的 v5.8 控制端 APK
build_app.ps1 一键构建脚本
```

## 第三方与许可

- 本项目以 **MIT License** 发布，详见 `LICENSE`。
- `aidl-src/` 来自 Android Open Source Project 的 AIDL 接口定义，遵循 Apache License 2.0。
- `libs/` 内 Shizuku API / Provider 遵循 Apache License 2.0（RikkaApps/Shizuku-API）。
- `third_party/` 内 Binder NDK / libfmq 头文件来自 AOSP，遵循 Apache License 2.0。

## 注意

- 预设名称仅描述调音风格，与 Harman/Kardon 或 Xiaomi 官方无关。
- 大幅提升低频/虚拟低音可能增加扬声器负担，请保留扬声器保护并避免长期最大音量播放。
- 免 Root 层使用系统自带 `AudioEffect`，受厂商 ROM 限制；完整自研 DSP 需要 Root 模块。
