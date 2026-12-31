<div align="center">

# AIgame

**从一个世界开始，和 AI GM 一起展开你的冒险。**

一个可自定义世界、自由输入行动，并由服务端规则引擎确认结果的单人 AI 角色扮演游戏。

![Java](https://img.shields.io/badge/Java-21-ED8B00?style=flat-square)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.5-6DB33F?style=flat-square)
![Vue](https://img.shields.io/badge/Vue-3-4FC08D?style=flat-square)
![TypeScript](https://img.shields.io/badge/TypeScript-5.7-3178C6?style=flat-square)

[核心功能](#核心功能) · [快速开始](#快速开始) · [配置说明](#配置说明) · [架构设计](#架构设计) · [参与贡献](#参与贡献)

</div>

---

## 项目介绍

AIgame 将 AI 主持的文字冒险与可校验的游戏规则结合起来。你可以选择已有世界，也可以用自然语言描述一个新世界；创建角色后，通过对话、建议选项和行动按钮推动故事。

项目遵循一个核心原则：**AI 决定叙事，后端确认规则结果。** GM 负责人物、情境和剧情发展，并提出结构化行动意图；服务端根据当前状态与所选引擎校验行动、计算消耗和效果，保存确认结果后，再交给 GM 描写。角色资源、战斗结果和资产变化都有明确的结算依据。

当前项目处于开发阶段，面向本地单人游玩与开发。前后端分别运行，游戏数据使用本地 JSON 文件保存，无需单独安装数据库。实际游玩需要配置兼容的外部叙事模型，场景生图可按需启用。

## 核心功能

| 功能 | 你可以做什么 |
| --- | --- |
| **AI 主持冒险** | 自由描述行动、与 NPC 对话，或选择 GM 给出的建议，继续当前故事。 |
| **对话构建世界** | 从一句设定开始，逐轮修改完整世界草案；草案经独立 Judge 调用验收后，保存为可复用的世界书。 |
| **选择游玩规则** | 使用纯叙事模式，或启用 AP 引擎，体验角色资源、物品、技能、委托、NPC 关系与回合制战斗。 |
| **明确执行行动** | 左侧查看状态，在输入框旁的「行动」菜单接取委托、使用物品或装备武器和护甲；交易方案由玩家确认付出后再结算。 |
| **保存与回溯** | 管理本地存档，查看历史，并从支持回溯的自由文本回合恢复到行动前，尝试另一种选择。 |
| **场景背景** | 独立配置生图服务，生成并预览背景，将素材绑定到场景，管理场景与时段展示。 |
| **复用世界内容** | [编辑世界名称和世界设定](docs/worldbook-edit-preview.html)，使用所选引擎的内置规则。世界模板暂时默认关闭。 |
| **回合恢复** | 使用稳定回合标识恢复中断请求；已保存的行动只重试描写，描写最终失败时显示系统回执。 |

### 两种游玩模式

| 模式 | 适合的体验 | 规则处理 |
| --- | --- | --- |
| 纯叙事 | 侧重对话、探索与剧情发展 | 保存通用世界状态，不加载引擎专属数值规则。 |
| AP 引擎 | 希望资源管理与战斗具有明确约束 | 引擎校验并结算行动力、生命、口粮、经验、装备、任务与战斗等状态。 |

AP 战斗中，每个单位每回合只行动一次，通过校验的行动自动推动回合轮转，战斗结束时一并确认结果和应得奖励。上午、下午与晚上的口粮结算，以及饥饿、状态效果等规则也由引擎处理。

## 快速开始

### Docker 本机部署

在仓库根目录运行 `docker compose up -d --build`，服务就绪后打开 [AIgame](http://127.0.0.1:18080)。仅 Nginx 发布到本机，后端使用独立练习卷，首次启动需自行导入世界书和配置模型。停止用 `docker compose down`，保留数据卷。详见[本地部署、备份与回滚](docs/deployment-learning.md#本地部署与维护)。

共享模式使用独立 Compose 覆盖文件，[用户名注册和登录](docs/deployment-shared.md)、自定义世界书、存档和回合历史使用 [MySQL](docs/deployment-database.md)。新迁移待本机验证，暂不对外开放。默认单人模式仍使用文件。

以下是分开启动前后端的开发方式。

### 1. 准备环境

| 依赖 | 要求 |
| --- | --- |
| Java | JDK 21 |
| Maven | 已安装 Maven，或使用仓库提供的 Maven Wrapper |
| Node.js | 20.19+ |
| npm | 10.9+ |
| 叙事模型 | 支持 OpenAI Chat Completions 或 Anthropic Messages 且能生成 JSON 对象的模型服务 |

### 2. 获取项目并启动后端

```bash
git clone https://github.com/shoespaper/AIgame.git
cd AIgame
mvn spring-boot:run
```

没有全局 Maven 时，可将最后一条命令替换为：

```powershell
# Windows PowerShell
.\mvnw.cmd spring-boot:run
```

```bash
# macOS / Linux
./mvnw spring-boot:run
```

后端默认监听 `http://localhost:8080`。可访问 [健康检查](http://localhost:8080/api/health) 确认服务状态。

### 3. 启动前端

在另一个终端中，从项目根目录执行：

```bash
cd frontend
npm ci
npm run dev
```

打开 [http://localhost:5173](http://localhost:5173)。开发服务器默认将 `/api` 请求转发到 `http://localhost:8080`。

### 4. 配置 GM 模型

进入首页的「设置」，选择服务预设并新增服务。填写密钥后获取模型列表，或手动添加上游模型 ID。选定默认 GM 后启用文字模型，点击「保存全部配置」。世界草案 Judge 可以跟随 GM 或单独选择，场景生图仍独立配置。

| 设置 | 说明 |
| --- | --- |
| 服务地址 | OpenAI Chat 基础地址例如 `https://api.openai.com/v1`，Anthropic Messages 例如 `https://api.anthropic.com/v1`。后端追加具体接口。 |
| API Key | 云端必填。本机回环允许 HTTP 和免密。改地址或协议须重新填写。请仅在可信的本机环境使用，配置文件和旧版备份含明文密钥。 |
| 模型参数 | 首轮输出上限默认 2048。Chat 可选预算字段和 JSON 模式，Messages 使用 max_tokens 与提示约束。 |
| 检测 | 每次手动检测发送一次 JSON 样例，可能计费。目录获取失败可手填。通过样例不保证完整游戏回合成功。 |

旧版单连接配置需要重新填写，首次确认保存会在同目录生成含密钥的 .bak 备份。编辑只影响保存后新发起的操作。[测试准备与验收清单](docs/model-connections-data.md) · [设置页草图](docs/model-connections-preview.html)

### 5. 开始第一场冒险

1. 点击「开始游戏」，选择已有世界书，或进入「自定义世界」与 GM 一起完成设定。
2. 选择纯叙事模式或 AP 引擎。
3. 填写角色资料及所选引擎的开局参数，核对确认页。
4. 确认开局，等待开场生成，然后输入你的第一个行动。

之后可从首页「游戏存档」继续冒险。游玩时，GM 建议选项用于提交文本；服务端提供的直接行动选项则按当前状态执行，涉及资产付出的方案会展示确认内容。

[打开游戏存档交互草图](docs/save-page-preview.html)。每份存档都可以查看「详情」或确认删除。灰色条目仅禁用加载。删除前请核对世界、进度或保存时间以及存档 ID，确认后无法恢复。草图仅操作页面内的示例数据。

正式页面点击「详情」后按存档 ID 读取最近 5 轮玩家输入与 GM 正文或系统回执，最新在前。尚无回合时显示开场或空状态。即使引擎状态无法加载，仍会尝试读取该存档的历史。文件损坏或身份不符时提示读取失败，可重试。查看详情不会切换当前游戏、调用模型或修改存档。

正式页面每次打开时，服务端逐份检查存档。旧版文件也会尝试用当前规则读取，游戏状态和回合历史能解析的仍可继续。单份读取失败不影响其他存档，目录读取失败时可点击“重新读取”。检查过程不会迁移、覆盖或删除文件。

## 配置说明

### 服务端配置

配置入口为项目根目录的 [`config/application.properties`](config/application.properties)，它统一导入以下配置文件：

| 文件 | 主要用途 |
| --- | --- |
| [`config/application.properties`](config/application.properties) | 应用名称、虚拟线程、健康检查与模块配置导入。 |
| [`config/storage.properties`](config/storage.properties) | 用户内容根目录、存档目录和场景图片目录。 |
| [`config/models.properties`](config/models.properties) | 叙事模型与生图模型的运行时设置文件路径。 |
| [`config/templates.properties`](config/templates.properties) | 世界模板功能总开关（默认关闭）与登记位置。 |
| [`config/logging.properties`](config/logging.properties) | 日志级别、文件位置、格式及导出开关。 |

这些文件的修改在重启后生效。默认配置随后端打包；从项目根目录启动时读取外部 `config/`，打包运行时也可在启动目录放置完整的 `config/` 文件夹覆盖配置。

相对路径均以**后端启动目录**为基准。Windows 绝对路径建议使用 `D:/AIgame/data` 这样的正斜杠写法。

### 模型提示词

按场景查找指令和组装代码见[提示词索引](src/main/resources/prompts/README.md)。静态提示词随应用打包，修改后需重新构建并重启。动作清单、协议限制和本轮状态由代码提供。

### 模板与内容

世界模板暂时默认关闭，实现保留供后续评估。总开关位于 `config/templates.properties`：

```properties
aigame.templates.enabled=false
```

关闭后，不加载世界模板目录和登记文件，不生成、校验或绑定模板，不向叙事模型注入世界模板素材；模板保存接口拒绝写入，世界书保存忽略模板引用。AP 开局和后续行动统一使用引擎内置规则，纯叙事游戏直接使用世界书，已有游戏的世界模板绑定也不再读取。AP 的内部规则定义与已学能力的规则绑定仍由引擎使用，不属于世界模板生成流程。

配置修改需要重启生效。本次不迁移或改写已有存档；此前依赖自定义世界规则的开发存档建议重新开局，不能把关闭模板当作旧规则到内置规则的迁移保证。未来显式开启时才恢复按模板 ID 或世界类型精确匹配、AI 提案、校验和绑定的流程。

自定义世界草案每次提交最多进行五轮生成与独立验收，失败时保留玩家输入和上一版已验收草案。启用模板时，缺失模板最多提案五次；仍未通过校验则停留在确认页，保留已校验资料，允许重新生成。

### 数据位置

以下为默认位置，可通过配置调整：

| 路径 | 内容 |
| --- | --- |
| `data/saves/` | 游戏存档。 |
| `data/worldbooks/` | 自定义世界书。 |
| `data/templates/` | 用户世界模板。 |
| `data/confirmed-templates/registry.json` | 开局确认后的模板登记信息。 |
| `data/narrative-settings.json` | 叙事模型运行时设置，包含密钥。 |
| `data/image-model-settings.json` | 生图模型运行时设置，包含密钥。 |
| `data/scene-backgrounds/` | 场景图片、预览与背景绑定。 |
| `logs/dev/` | 应用、HTTP、游戏、模型摘要与模型原文独立滚动。 |

`src/main/resources/` 随应用打包，存放 `prompts/` 提示词、`rulesets/ap/` 内置规则、`world/templates/` 内置模板和日志配置。正式包不预置世界书。玩家创建的内容和运行时设置写入外部 `data/`，备份时应连同存档、世界书和素材目录一起保留，避免跨库引用失效。

场景素材按来源库存放，浏览时按场景类型检索。详见[图片素材库](docs/image-library.md)。

| 路径（相对 `data/scene-backgrounds/`） | 用途 |
| --- | --- |
| `worlds/<库标识>/index.json` | 记录图片的类型、时段、地点、遮罩、默认项及本库类型名称。库标识由世界书 ID 的 UTF-8 字节稳定生成。 |
| `worlds/<库标识>/<素材标识>.png` | 每张原图仅在来源库保存一份。改变分类只更新索引。 |
| `games/<存档标识对应的 UUID>.json` | 每局当前场景和手选的来源库、图片标识。 |
| `jobs/<存档标识对应的 UUID>/` | 生图任务状态与待保存的预览。 |

模型密钥保存在本地设置文件中，不应随代码提交。模型调用日志包含实际发送的提示词、用户消息和回复原文，分享日志前请检查其中的个人内容与世界设定。

### 前端代理

如需修改开发代理目标，在 `frontend/` 下将 `.env.example` 复制为 `.env`，修改后重启 Vite：

```dotenv
VITE_BACKEND_URL=http://localhost:8080
```

`VITE_API_BASE_URL` 可覆盖浏览器请求的 API 基址，默认是 `/api`。前后端分开部署时，需要自行配置反向代理，或让后端允许相应的跨域请求。

## 架构设计

后端采用 Spring Boot 模块化单体，前端使用 Vue 3、TypeScript、Vite、Pinia 与 Vue Router。

```mermaid
flowchart LR
    Player[玩家] --> Web[Vue 前端]
    Web --> App[HTTP API 与应用编排]
    App --> GM[AI GM：剧情与行动提案]
    GM --> Intent[结构化行动意图]
    Intent --> Rules[服务端校验与规则结算]
    Rules --> Save[保存确认状态与事件]
    Save -->|纯叙事且更新原样确认| Web
    Save -->|规则结算或需要纠正| Describe[GM 描写确认结果]
    Describe --> Web
```

### 状态与叙事的边界

- **服务端状态是规则依据。** 客户端提交行动或选项标识，不能直接提交任意状态补丁。请求通过 `expectedRevision` 与当前存档修订号核对，避免按过期状态执行。
- **开场和普通回合共用分支。** 纯叙事直接提交正文和选项。服务端原样确认更新且没有先前的拒绝时，直接展示这份正文。涉及规则行动时，GM 提交意图并将 `narration` 设为 `null`，等服务端确认结果后再写正文。更新被过滤或本轮有拒绝记录时，也按确认事实重新描写。
- **同一回合只结算一次。** 连接中断沿用原回合标识，描写失败只重试描写。最终失败时，系统回执说明行动已结算，玩家可以继续。
- **世界与引擎独立。** 世界书描述设定并提供通用初始化字段；引擎拥有专用字段、类型化状态、动作校验与结算。通用层通过 `ActionIntent` 传递意图，未选择引擎时拒绝引擎专属动作。
- **直接操作与文本共用规则。** 按钮绑定服务端提供的结构化行动，提交时重新核对当前状态；自然语言提出的同类行动也进入相同的引擎结算流程。

### 后端模块

| 模块 | 职责 |
| --- | --- |
| `api` | HTTP 控制器、请求与响应对象、异常处理。 |
| `application` | 世界构建、角色创建、游戏回合、存档与模型调用编排。 |
| `engine` | 引擎无关的游戏实例、世界状态、行动、事件和运行时契约。 |
| `rulesets.ap` | AP 引擎的类型化状态、专属初始化、行动校验与规则结算。 |
| `content` | 世界书、模板与静态内容的读取和校验。 |
| `narrative` | 模型适配、结构化协议、回复校验与纠错。 |
| `persistence` | 本地 JSON 文件存档与内容持久化。 |
| `infrastructure` | 引擎目录、工厂与运行时组件装配。 |
| `logging` | 请求与模型调用的关联诊断日志。 |

## 项目结构

```text
AIgame/
├── config/                 # 后端配置入口与模块配置
├── frontend/               # Vue Web 前端
│   ├── src/api/             # API 客户端与类型
│   ├── src/components/      # 角色创建、行动与场景组件
│   ├── src/stores/          # 游戏、世界构建与显示状态
│   └── src/views/           # 首页、游戏、世界书与设置页面
├── src/main/java/           # 后端各模块
├── src/main/resources/      # 模板与 AP 规则
├── src/test/java/           # 规则、协议、存档与架构测试
├── docs/                   # 功能设计、交互原型与专项说明
├── evals/                  # 人工与模型链路评估脚本
├── data/                   # 运行时生成的本地数据
├── AGENTS.md               # 仓库开发约定
└── pom.xml                 # Maven 项目配置
```

## 开发与验证

日常开发可使用快速开始中的前后端命令。需要手动验证或生成构建产物时：

```bash
# 项目根目录：后端测试与验证
mvn verify

# 项目根目录：打包后端
mvn package
java -jar target/AIgame-0.0.1-SNAPSHOT.jar
```

```bash
# frontend 目录：类型检查与前端构建
npm run typecheck
npm run build
```

前端产物位于 `frontend/dist/`，上述后端打包流程不会自动将其合并进 JAR。Compose 部署由 [Nginx](deploy/nginx.conf) 负责 `/api` 转发和 Vue Router 的 history 路由回退。

后端测试覆盖 AP 初始化与行动、战斗状态、世界构建、模型协议、模板登记、文件存档和模块依赖边界。架构约束要求 `engine` 与 `rulesets` 不依赖 Spring、HTTP、持久化或应用层。更具体的接口定义可查看 [`api` 控制器](src/main/java/com/gameneko/aigame/api)，浏览器请求封装位于 [`frontend/src/api/client.ts`](frontend/src/api/client.ts)。

## 常见问题

**页面能打开，但无法开始游戏？**

先确认后端 [健康检查](http://localhost:8080/api/health) 可访问，再检查「设置」中的叙事模型密钥、Base URL 和模型名。启动服务本身不要求模型密钥，生成世界、模板和开场时需要可用的模型配置。

**模型接口可用，为什么仍提示回复格式错误？**

项目需要结构化 JSON 回复。请确认服务支持 Chat Completions 接口及 `response_format: {"type":"json_object"}`；如果提示 `finish_reason=length`，可调大输出上限后重试。

**行动已扣除资源，但 GM 没有生成描写？**

以服务端回执和最新状态为准。已结算的回合会基于确认结果重试描写，连接恢复时沿用原回合标识，最终描写失败也可以继续游戏。

**如何定位一次模型调用失败？**

查看 `logs/dev/game.log` 和 `model.log`，或按回合、请求 ID、最近记录[导出诊断摘要](docs/logging-requirements.md)。原文仅在本机 `model-content.log`，按 `attemptId` 与摘要关联。请求 ID、业务阶段、调用序号与重试次数用于关联每次尝试，区分上游请求失败、回复解析失败、协议校验失败和 Judge 正常退回。

## 参与贡献

欢迎通过 [Issues](https://github.com/shoespaper/AIgame/issues) 反馈问题、讨论玩法与提出改进，也欢迎提交 Pull Request。

开发前请阅读 [`AGENTS.md`](AGENTS.md)。新增玩法时，先明确剧情判断与规则结算的职责；涉及已有状态变化时，优先复用结构化动作，并保持世界书与引擎解耦。类、方法及参数说明使用中文文档注释。

提交变更时，请说明解决的问题、行为变化和手动验证结果。项目的构建与检验由开发者按需手动执行。
