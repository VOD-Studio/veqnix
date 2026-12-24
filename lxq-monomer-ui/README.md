# LXQ Web 前端 · 单体版

移动端与桌面端共用门户路由。匿名下载页为 `/download`，二维码默认指向介绍页。详见 [Android 发布与验收](../docs/云门户Android发布与验收.md) 和 [App 登录与会话](../docs/云门户App登录与会话验收.md)。

一个 Vite 项目构建门户、HR 工作台和管理后台。三类页面共用本仓库的 `monomer.jar`，由路由、登录态和权限控制页面入口。

| 入口 | 用户任务 | 页面位置 |
| --- | --- | --- |
| `/` | 进入聊天、智能助手、论坛、音乐、职位投递和个人空间 | [`src/screen/pages/`](src/screen/pages/) |
| `/hr` | 维护职位、规则、候选人和筛选结果 | [`src/screen/pages/hr/`](src/screen/pages/hr/) |
| `/admin` | 管理账号权限、任务、资源和业务配置 | [`src/views/`](src/views/) |

## 开发和构建

按 [单体版仓库说明](../README.md) 先启动后端，再在本目录执行。

```powershell
npm ci
npm run dev
```

默认入口是 `http://localhost:80/`，端口以 Vite 输出为准。配置在 [`vite.config.js`](vite.config.js)。

| 用途 | 开发路径 | 生产路径 |
| --- | --- | --- |
| 门户和工作台 API | `/screen-api/` | `/screen-api/` |
| 管理后台 API | `/dev-api/` | `/prod-api/` |
| 静态附件 | `/statics/` | `/statics/` |
| 聊天的 WebSocket | `/screen-api/ws/chat` | `/screen-api/ws/chat` |

Vite 默认将上述 API、附件和 WebSocket 转到本机 `9299`。生产入口由 Compose 中的 Web 容器处理。页面、API 前缀与附件路由见 [Nginx 配置](../deploy/lxq-dt/nginx-default.conf)，启动方式见 [Docker 部署手册](../deploy/lxq-dt/README.md)。跨设备联调时，使用同一个局域网 Web 地址检查页面、API 和附件链接。

## 页面开发

- [`src/router/`](src/router/) 维护门户、工作台和管理后台的路由。
- [`src/screen/`](src/screen/) 放置门户与 HR 页面、业务组件和公共界面。后台业务请求集中在 [`src/api/`](src/api/)。
- 聊天改动可按具体场景验证历史加载、实时推送、文件预览及窄屏交互。涉及后台操作时，分别用有权限和权限较少的角色复核。

| 命令 | 用途 |
| --- | --- |
| `npm run test:browser` | 通过 Node.js 测试运行器执行用例 |
| `npm run build:prod` | 生成生产静态文件 `dist/` |
| `npm run build:stage` | 生成 staging 模式的静态文件 `dist/` |
| `npm run preview` | 本地预览已构建的静态资源 |
