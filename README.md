# 豆瓣热映电影桌面端工具

一个面向 Windows 的本地电影工具：按城市浏览豆瓣「正在热映」片单，支持当前城市片单搜索、影片详情、城市切换、缓存和离线演示兜底。

![首页预览](docs/preview.png)

![详情页预览](docs/detail.png)

## 技术栈

| 层级 | 实现 |
| --- | --- |
| 前端 | Vue 3 单文件组件，响应式布局，无 UI 框架 |
| 后端 | Java 17 原生 `HttpServer`，REST API，Jsoup 解析 |
| 桌面壳 | Windows WebView2 + .NET Framework 4.8 启动器 |
| 数据源 | 豆瓣城市热映公开页、移动端影片公开详情接口、HTML 兜底 |
| 打包 | 单文件 EXE，内嵌 HTTP 后端、Jsoup、Java 运行时与 WebView2 托管组件 |

选择 Java 原生 HTTP 服务而不是 Spring Boot，是为了控制桌面工具的体积和冷启动时间。业务层仍按数据源、缓存、模型、HTTP 接口分层。

## 功能

- 启动后展示默认城市「北京」的豆瓣正在热映片单。
- 支持北京、上海、广州、深圳、成都、杭州、武汉、南京、西安、重庆等约 28 个主要城市切换。
- 搜索当前城市片单中的电影、导演、演员、类型和地区。
- 点击影片查看海报、评分、评价人数、导演、主演、上映日期、类型和剧情简介；详情采用移动端公开 JSON 优先、桌面 HTML 兜底。
- 支持一键刷新、按 `Ctrl + K` 聚焦搜索框、按 `Esc` 关闭详情。
- 片单缓存 5 分钟、详情缓存 30 分钟、城市导航缓存 12 小时。
- 豆瓣暂时不可访问、返回限流页或页面结构变化时，界面自动切换为带提示的离线演示数据，不会白屏。
- 详情页遵循来源链接规则，可跳转到豆瓣原页面查看。

## 项目结构

```text
.
├─ src/
│  ├─ client/
│  │  ├─ src/App.vue          # Vue 页面与交互
│  │  ├─ src/styles.css       # 完整界面样式
│  │  └─ package.json
│  ├─ server/
│  │  ├─ src/main/java/...    # Java API、缓存、豆瓣解析、演示数据
│  │  └─ pom.xml              # Maven 开发配置
│  ├─ desktop-framework/
│  │  └─ Program.cs           # WebView2 桌面窗口、进程管理和资源解包
│  └─ desktop/
│     ├─ app.manifest
│     └─ resources/app.ico
├─ scripts/
│  ├─ build-client.mjs        # 将 App.vue 生成浏览器静态资源
│  ├─ build-server.mjs        # 编译并打包 Java 服务
│  ├─ copy-runtime.mjs        # 准备随 EXE 分发的 Java 运行时
│  ├─ pack-payload.mjs        # 打包后端与 Java 运行时
│  ├─ prepare-webview2.mjs    # 下载 WebView2 SDK
│  └─ build-desktop.mjs       # 生成单文件 Windows EXE
├─ release/
│  └─ 豆瓣热映.exe
└─ README.md
```

完整源代码位于 `src/`。`release/` 是本地构建输出目录，仓库不包含编译后的 EXE。

## 直接运行

按下方「本地开发」步骤构建完成后，双击：

```text
release\豆瓣热映.exe
```

这是单文件版本，不需要单独安装 Java。首次启动会把约 68 MB 的后端与 Java 运行时解包到：

```text
%LOCALAPPDATA%\DoubanNowPlaying\payload-1.0.0
```

之后启动会复用该目录。桌面壳要求系统安装 WebView2 Runtime：Windows 11 默认自带，Windows 10 如缺失可按系统提示安装。

## 本地开发

环境要求：

- Windows 10/11 x64
- Node.js 18+
- pnpm
- JDK 17+
- Maven 3.9+
- .NET SDK 8+（仅用于调用 Roslyn 编译器）
- .NET Framework 4.8
- WebView2 Runtime

安装与构建：

```powershell
pnpm install
pnpm build
pnpm desktop:build
```

构建结果：

```text
release\豆瓣热映.exe
```

只单独运行后端：

```powershell
$env:DOUBAN_TOOL_OFFLINE="1"
java -cp "build\server\douban-server.jar;build\server\lib\*" com.mengxu.douban.Main
```

浏览器访问 `http://127.0.0.1:17861/`。设置 `DOUBAN_TOOL_OFFLINE=1` 可稳定查看离线演示界面；移除该变量后读取豆瓣公开页面。

开发调试时也可以让桌面壳复用已构建目录：

```powershell
$env:DOUBAN_DESKTOP_DEV_ROOT = (Get-Location).Path
.\release\豆瓣热映.exe
```

## API

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/health` | 服务健康检查 |
| GET | `/api/cities` | 城市列表 |
| GET | `/api/movies?city=beijing` | 城市正在热映片单 |
| GET | `/api/movies?city=beijing&refresh=1` | 忽略片单缓存并刷新 |
| GET | `/api/movies/{id}?city=beijing` | 影片详情 |

返回中的 `source` 字段含义：

- `live`：实时抓取成功。
- `cache`：本次抓取失败，继续展示上次成功缓存。
- `demo`：网络或解析失败，展示明确标识的离线演示片单。

## 反爬与异常处理

- 抓取集中在 Java 后端执行，避免在渲染层暴露数据请求细节。
- 请求携带浏览器 UA、Accept、Accept-Language 和豆瓣 Referer。
- 不并发轰炸豆瓣；片单、详情与城市导航分别缓存。
- 对超时和常见 HTTP 失败进行两次尝试。
- 不绕过验证码、登录墙或访问控制；触发限制时使用缓存或离线演示数据。
- 前端明确显示数据来源状态，避免把演示数据误当成实时排片。

豆瓣页面结构可能随时调整。如果解析规则失效，优先更新 `DoubanClient` 的 CSS 选择器，现有缓存与兜底机制仍可保证应用可用。

## 说明

本项目用于技术评估与学习。电影信息与评分归豆瓣及相关权利人所有，请遵守目标站点服务条款和 robots 规则，不将抓取结果用于高频商业分发。
