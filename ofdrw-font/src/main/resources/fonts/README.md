# 内嵌 CJK 回退字体

本目录存放随 ofdrw-font 分发的简体中文字体，由 `EmbeddedFont` 加载并对外提供 CJK 回退字体，
使用方（如 ofdrw-converter 的 `AWTMaker`）只需调用 `EmbeddedFont.fallback()`，不依赖操作系统已安装的字体。

| 文件 | 字体 | 用途 |
| --- | --- | --- |
| `NotoSansCJKsc-Regular.otf` | Noto Sans CJK SC（思源黑体） | 首选，无衬线体，贴近 PingFang SC 等正文黑体 |
| `NotoSerifCJKsc-Regular.otf` | Noto Serif CJK SC（思源宋体） | 备选，首选字体不可用时使用 |

## 子集范围

- ASCII 可打印字符（U+0020–U+007E）
- GB2312 可编码的全部字符（6763 个汉字与 682 个非汉字字符）
- 常用标点：`—`、`…`、弯引号、`‰`、`€`、`℃` 等

GB2312 之外的字符不在子集中，渲染时回退到 `FontLoader#loadDefaultFont()`。

## 许可证

两套字体均为 SIL Open Font License 1.1，全文见 [OFL.txt](OFL.txt)。
