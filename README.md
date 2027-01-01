# ColorDuo

面向 **ColorOS 15–17** 的仿 iPhone Duo 状态栏模块，将电池、Wi-Fi 和移动信号整合为一个可配置的图标。

完全由 Codex 维护，fork 自 [HyperDuo](https://github.com/yixing233/HyperDuo)。

[下载](https://github.com/chorusfruit-233/ColorDuo/releases) · [配置说明](docs/CONFIGURATION.md) · [更新记录](docs/CHANGELOG.md) · [问题反馈](https://github.com/chorusfruit-233/ColorDuo/issues)

## 功能

- 自定义圆环和胶囊，支持 Duo 自动布局、双卡信号和网络类型。
- 可按充电档位配色，单独设置控制中心的电池和读数。
- 两套样式分别保存，支持实时预览和配置备份。

## 使用

需要 root 和 LSPosed。ColorOS 17 以一加 13 为实机参考；15/16 从 `0.4.2-test1` 起提供实验性适配，尚待实机验证。

- **modern**：支持 libxposed API 102 的框架。
- **legacy**：使用传统 Xposed API 的框架（API 82 起）。

1. 从 Releases 下载并安装 APK。
2. 在 LSPosed 中启用 **ColorDuo**，作用域勾选 **系统界面（com.android.systemui）**。
3. 重启 SystemUI 或手机，在「布局」页添加所需组件。

两个版本功能相同，同包名、同签名，可覆盖切换并保留配置。modern 支持框架热重载；legacy 更新或切换版本后需重启 SystemUI。

## 文档

[兼容性](docs/COLOROS-COMPATIBILITY.md) · [适配记录](docs/COLOROS17.md) · [开发指南](docs/COLOROS17-DEVELOPMENT.md) · [文档索引](docs/README.md)

## 许可证

[GPL-3.0-only](LICENSE)。感谢 yixing233 与 HyperDuo 贡献者提供原始绘图、布局和设置界面。
