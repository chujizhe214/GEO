# 知域 GEO · 本地运行说明（RUN.md）

本文档说明如何在一台**未配置过的 Windows 机器**上，从零把项目跑起来。
启动脚本会创建本地数据库。首次下载依赖需要联网，使用云端模型也需要联网并可能产生费用。

---

## 一、环境要求

| 依赖 | 版本要求 | 用途 | 校验命令 |
|---|---|---|---|
| JDK | **21 或以上**（实测 25.0.2 可用） | 编译运行后端 | `java -version` |
| Maven | 3.9 或以上 | 拉依赖、启动 Spring Boot | `mvn -v` |
| Node.js | 18 或以上（实测可用） | 构建 Vue 前端、运行单元测试 | `node -v` |
| PostgreSQL | 17（本机路径需指向其 `bin`） | 数据存储 | `psql --version` |

> 仓库已包含前端产物（`server/src/main/resources/static/`）。使用这些文件启动服务时无需 Node.js。脚本检测到 npm 时默认重新构建。

### 前端回归检查（可选）

在项目根目录使用 Node.js 22 运行以下命令。测试使用本地样例，覆盖信源稳定性、渠道分类和产品站报告导出，无需启动数据库、登录账号或调用模型。

```powershell
# 运行全部前端单元测试
npm --prefix web test

# 只检查产品站报告
node --test web/test/siteReport.test.js
```

若测试失败，查看输出中标为 `not ok` 的用例和断言。页面交互与后端集成仍需单独验收。

---

## 二、目录结构

```
GEO/
├── start-real.cmd            ← 真实工作台（端口 8085）
├── start-server.cmd          ← Windows 下双击这个（普通演示模式，端口 8080）
├── start-defense.cmd         ← 答辩/精简模式（端口 8082，隐藏样例功能页）
├── start-demo.ps1            ← 脚本本体，PowerShell 入口
├── server/                   Spring Boot 后端
│   ├── pom.xml
│   └── src/main/java/com/geodemo/...
├── web/                      Vue 3 + Vite 前端
│   ├── package.json
│   └── src/{views,components,store.js,api.js,router.js}
├── db/
│   ├── demo-dump.sql         普通演示库备份（PostgreSQL 文本格式）
│   ├── demo-dump-defense.sql 答辩库备份
│   └── restore-demo-db.ps1   一键还原脚本
├── VIDEO_SCRIPT.md           演示视频讲解脚本
└── DEMO.md / README.md       演示动线与项目说明
```

---

## 三、最快启动方式（推荐）

### 3.1 准备 PostgreSQL

启动脚本需要 PostgreSQL 的 `bin` 目录来管理本机实例。脚本按以下顺序查找该目录。

1. 环境变量 `GEO_PG_BIN` 指向的目录
2. `PATH` 里的 `pg_ctl.exe`
3. 常见安装位置（`D:\PostgreSQL17\bin`、`C:\Program Files\PostgreSQL\*\bin` 等）

若都找不到，手动指定：

```powershell
$env:GEO_PG_BIN = "D:\PostgreSQL17\bin"
```

### 3.2 选择工作区并启动

在项目根目录双击对应脚本，看到 `Started GeoDemoApplication` 后打开同一行的地址。

| 工作区 | 启动脚本 | 浏览器入口 | PostgreSQL 端口与库名 |
|---|---|---|---|
| 真实工作台 | `start-real.cmd` | [8085 首页](http://127.0.0.1:8085/#/home) | 15438 / `postgres` |
| 普通演示 | `start-server.cmd` | [8080 首页](http://127.0.0.1:8080/#/home) | 15432 / `postgres` |
| 答辩精简 | `start-defense.cmd` | [8082 首页](http://127.0.0.1:8082/#/home) | 15432 / `qmzy_defense` |

真实工作台使用独立的数据目录，不自动填充演示样本。新电脑请先阅读[真实工作台说明](REAL.md)，按需准备中文向量模型。切换端口不会迁移已有记录。

首次启动会按需安装前端依赖、构建前端、初始化数据库，再由 Maven 启动 Spring Boot。若只想使用仓库已提交的前端文件，可在项目根目录运行以下命令。

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\start-demo.ps1 -Real -SkipWebBuild
```

在另一个 PowerShell 窗口运行 `(Invoke-RestMethod http://127.0.0.1:8085/api/health).status`，返回 `ok` 表示应用已响应。使用其他模式时替换为对应端口。

### 3.3 停止

**在启动窗口里按 `Ctrl + C`**。不要用任务管理器强杀 Java 进程 —— 强杀会导致 PostgreSQL 实例
进入崩溃恢复状态，下次启动需要额外的 30 秒以上恢复时间。

---

## 四、账号

启动脚本会自动创建两个演示账号（通过 `GEO_DEMO_ACCOUNTS=true` 开关控制）：

| 角色 | 账号 | 密码 | 权限范围 |
|---|---|---|---|
| 品牌运营 | `operator` | `GeoOperator2026!` | 全部品牌；采集、审核、发稿、配引擎密钥、积分 |
| 内容编辑 | `editor` | `GeoEditor2026!` | 仅授权品牌；写稿、保存、送审，**看不到发稿入口** |

权限由后端接口强制，不是前端隐藏按钮 —— 用 `editor` 直接请求 `/api/orders` 会返回 **403**。

---

## 五、还原演示数据库（可选）

想得到与提交材料一致的演示数据（品牌、竞品集、监控问题、真实采集回答、资料库条目、积分流水）：

```powershell
# 1) 先起数据库（只起数据库，不起后端）
powershell -NoProfile -ExecutionPolicy Bypass -File .\start-demo.ps1 -DatabaseOnly

# 2) 还原（脚本会提示输入数据库密码）
powershell -NoProfile -ExecutionPolicy Bypass -File .\db\restore-demo-db.ps1
```

密码是 `%USERPROFILE%\QMZY-GEO\postgres.local` 里记录的值，脚本会自动读取并回填。

> 说明：备份文件里**不含任何 API Key**，真实采集需要自行配置密钥（见下一节）。

---

## 六、配置真实引擎密钥（可选）

不配密钥也能完整体验：系统会自动生成演示样本，页面上明确标注「演示样本」。

要接真实引擎：

1. 登录 `operator`，进入任意品牌工作台的 **引擎接入配置**
2. 粘贴 API Key → **保存**（输入框会立即清空，接口只返回掩码，如 `sk-…3f2a`）
3. 点 **测试连通**，确认返回成功
4. 回到 **中立监测** 点「采集」，系统会真实调用该引擎

密钥保存在**当前用户目录**下：`%USERPROFILE%\.geodemo\engine-keys.properties`，
**不进入仓库、不写入日志**，换机器需要重新配置。

已适配 OpenAI 兼容协议，可接入 DeepSeek、通义千问、智谱等。
注意：**只有开启了联网检索的引擎才会带回引用信源**，不联网的引擎采集后引用数为 0。

---

## 七、常见问题

### Q1. 启动报 `pg_ctl: server did not start in time`

非正常退出后，PostgreSQL 可能需要时间恢复。启动脚本最多等待 300 秒。若仍超时，先看第八节对应的数据库日志，检查磁盘空间、数据目录权限以及端口占用。恢复过程中不要重复启动实例。

### Q2. 提示 `another server might be running`

先检查对应实例是否已运行。以下示例检查真实工作台。普通演示和答辩模式应去掉路径中的 `real\`。

```powershell
$root = if ($env:GEO_DEMO_DATA) { $env:GEO_DEMO_DATA } else { Join-Path $env:USERPROFILE 'QMZY-GEO' }
pg_ctl.exe status -D (Join-Path $root 'real\postgres-data')
```

如果命令不在 PATH 中，请使用第 3.1 节找到的 PostgreSQL 安装目录下的 `bin\pg_ctl.exe`。不要手动删除 `postmaster.pid`。启动脚本在端口未就绪时会检查记录的进程是否仍存在。

### Q3. 端口被占用

```powershell
Get-NetTCPConnection -LocalPort 8080,8082,8085,15432,15438 -State Listen -ErrorAction SilentlyContinue |
    Select-Object LocalPort, OwningProcess
```

如果目标工作台的健康检查已经通过，直接访问对应地址。需要重启时，先确认程序归属，再回到原启动窗口按 `Ctrl + C` 停止应用。

### Q4. 页面打开了但数据是空的

先核对工作区端口、品牌和统计周期。新建的真实工作台可能只有监测问题，尚无回答。请在「中立监测」查看采集状态，确认费用后再采集。仅在需要恢复演示数据时参考第五节。

### Q5. 前端样式错乱 / 白屏

浏览器缓存了旧的构建产物，按 `Ctrl + F5` 强制刷新。

### Q6. 想用空白环境重新演示

先停止原演示应用，确认旧 PostgreSQL 实例已正常关闭、15432 端口已释放。在新的 PowerShell 窗口指定未使用的数据根目录，保留旧目录和备份。

```powershell
$env:GEO_DEMO_DATA = Join-Path $env:USERPROFILE ('QMZY-Demo-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
.\start-server.cmd
```

新目录会初始化普通演示数据。切回原目录前，先正常停止新实例，再从原环境启动。不同目录不能共用一个正在运行的 PostgreSQL 端口。

---

## 八、端口与数据位置速查

默认根目录为 `%USERPROFILE%\QMZY-GEO`。若设置了 `GEO_DEMO_DATA`，请以该变量指定的路径为根目录。

| 项 | 普通演示与答辩精简 | 真实工作台 |
|---|---|---|
| 数据库端口 | 15432 | 15438 |
| 数据目录 | `postgres-data` | `real\postgres-data` |
| 数据库密码文件 | `postgres.local` | `real\postgres.local` |
| 数据库日志 | `postgres.log` | `real\postgres.log` |

应用日志输出在启动窗口。引擎密钥默认保存在 `%USERPROFILE%\.geodemo\engine-keys.properties`。
