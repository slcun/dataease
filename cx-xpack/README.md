# CX X-Pack 自有增强包

本模块承载 fork 自行实现的内部账号、组织、角色、资源授权、平台登录和操作日志。后端依赖 DataEase SDK 公共契约，发布为独立 JAR，社区构建不含本模块。

## 构建与部署（三段独立构建）

核心已不聚合增强包，`core/pom.xml` 与上游一致。SDK 制品就绪后，分别构建：

```sh
# 1) SDK（本地仓库缺制品或源码有变更时）
mvn -f pom.xml install -DskipTests

# 2) 社区核心
mvn -f core/pom.xml -pl core-backend -am package -Pstandalone -DskipTests

# 3) 增强包
mvn -f cx-xpack/pom.xml -pl xpack-backend -am package -DskipTests
```

增强包产物位于 `xpack-backend/target/internal-enterprise-<版本>.jar`。容器 Java 启动器已将 `/opt/apps` 加入 `loader.path`；本地启动时用 `-Dloader.path=<目录>` 指向挂载目录。启用增强包的实例放入该 JAR，社区模式实例留空。两种模式使用各自的数据库与配置。已有增强包实例停用前，应评估账号、权限和迁移记录的兼容性。

设置、迁移、资源目录均已自持：设置走 `InternalSettings`（`core_sys_setting` 表，手工 snowID 主键）；迁移走 SDK 的 `SqlBlock` + `InternalMigrationSupport`（复制方言逻辑，含 DM 分支）；资源目录走 `InternalResourceCatalog`（复用 SDK `DataVisualizationInfo` 实体）。不再依赖 core 的适配类或自建 SDK 接口。

### 电子表格

默认组织的「电子表格」菜单复用上游编辑器。管理员可在根目录新建文件夹或工作簿，获管理权限的成员可维护已授权的目录和工作簿。普通读者只能预览已发布的工作簿。保存草稿保留当前发布版本，重新发布才更新读者可见内容。目录仅支持删除空文件夹。

目录中，无查看权限的已发布工作簿显示为灰色，无法打开。未发布的工作簿只对有管理权限的用户可见。

明细表和透视表复用 DataEase 图表查询引擎，按当前用户的数据集权限取数。透视表支持行列维度和聚合指标，查询控件可将选项、数字与日期范围、文本条件和树形条件传入表格查询。取数受系统参数中的电子表格查询上限约束。数据集替换生成的字段副本可在后端取数，副本须属于请求指定的实例，并直接引用当前数据集中的可读、非脱敏字段。明细表自定义合计表达式待接入。有创建权限的用户可在替换对话框的目标选择器中新建数据集。

## 官方契约实现

### 权限配置

「系统设置 → 权限配置」复用上游官方页面（`core/core-frontend/src/views/menu/system/auth/`），
由增强包的 `InternalXpackAuthApiServer` 实现 SDK `AuthApi` 契约为该页面提供数据。管理员可为用户或角色
授权仪表板、数据大屏、数据集、数据源和电子表格，支持查看、导出（资源/图表/明细）、管理和授权，
文件夹授权向下继承，个人授权与角色授权合并。系统设置下的「角色菜单权限」用于配置自定义角色的业务菜单，
同一用户的多个已配置角色取并集，再与个人菜单配置取交集。未配置时沿用默认可见菜单。

迁移 `2.91` 把 9003 菜单指向上游页面，迁移 `2.92` 注册角色菜单入口。权限数据仍存于 `cx_access_grant`。
适配层把 weight 和 ext 映射到资源操作及各项导出权限，组织固定为默认组织。已有管理权限的账号如需
继续导出或转授权，应分别分配相应权限。转授权入口只列出操作者有授权权限的资源，保存时校验可授出的
权限和目标主体。系统设置的批量权限更改在同一事务中保存。数据集行列权限和数据填报权限未接入。

### 个人中心

个人中心及其用户表单直接复用上游源码。MFA 状态以当前账号绑定为准。兼容上游的
`POST /user/mfaUnbind/{code}`，同时保留请求体入口。两个入口使用同一套校验。
部署侧应对上述路径中的验证码做访问日志脱敏。上游页面的独立 MFA 开关不改变 CX
按绑定状态执行 MFA 的规则，用户通过绑定和解绑控制个人 MFA。

### 水印管理

管理员在「系统设置 → 水印管理」配置和预览水印。支持账号、昵称、IP、时间和占位符组合，
可调颜色、字号与间距，也可启用单个仪表板或数据大屏的水印开关。
启用 Excel 水印时，复用上游支持水印的 Excel 导出流程。

迁移 `2.86` 注册菜单，缺少系统默认配置时才初始化。已有配置继续使用。
保存复用上游 `/watermark/save`，由 CX 校验管理员权限及配置格式。

### 图片素材库

管理员可从「系统设置 → 图片素材库」上传、分类、重命名和下载图片。素材存入应用数据库，
支持 PNG、JPEG、GIF 和 SVG，单文件最多 15 MiB，并使用 SDK 的图片内容校验。
具有资源编辑权限的用户可在仪表板或数据大屏编辑器中选择素材，图片可用于画布、背景和轮播。

浏览已保存的资源时，图片读取沿用该资源的访问权限。资源或模板仍在引用的图片不能删除。
删除操作将图片移出素材目录并保留文件内容，避免同时保存的资源失去图片。
模板导出会携带引用的图片，导入沿用核心现有的图片恢复流程。当前库由管理员上传内容，
无预置图片。嵌入会话的素材读取暂未开放。

### 血缘分析

「工具箱 → 血缘分析」沿用上游列表、关系图和预览跳转。接口按数据源、数据集、
仪表板或数据大屏查询已有依赖，数据源与数据集的删除提示复用同一查询。
普通账号只能查看其角色有读取授权的资源节点，无权查看的节点不会返回。

### 只读仪表板嵌入

在系统设置中创建嵌入式应用，填写宿主页面的来源（协议、主机和端口），
并为用来嵌入的普通账号授予目标仪表板、依赖数据集和数据源的读取权限。
宿主后端使用应用密钥签发 HS256 JWT，包含 `appId`、`account`、`iat` 和
`dvId`。其中 `dvId` 是 CX 扩展的资源绑定字段，建议用字符串传递雪花 ID。
密钥至少 16 个字符。可设置更早的 `exp`，最长有效期是签发后 10 分钟。

跨域 iframe 沿用上游初始化和 `X-EMBEDDED-TOKEN`。宿主页应验证来自 iframe 的
消息来源，并用精确的目标来源发送初始化参数。首次握手会核对应用的来源配置。
会话只允许读取绑定的已发布仪表板和它的已保存图表，不授予写操作、导出或编辑器权限。
应用密钥不能放在浏览器代码里。

初始化和注销记录保存在当前实例的内存中，当前按单实例部署。重启后页面需要重新初始化，
旧 Token 最多在其剩余有效期内仍可重新初始化。若需要立刻让某应用的所有 Token 失效，
请重置其密钥。到期、删除应用或修改应用来源都会使原会话失效。

### 图表与数据源插件

插件管理沿用上游 `/plugin` 接口。安装、更新和卸载要求管理员重新输入密码，
确认票据绑定当前账号、操作、目标和上传包的 SHA-256。上传只接受
`dataease.internal.plugin-trusted-sha256` 中列出的摘要，多个摘要用逗号分隔。

已安装 JAR 由 `dataease.internal.plugin-directory` 管理，默认目录为
`/opt/dataease3.0/data/plugin/cx`。安装会尝试立即注册，更新或卸载在重启后生效。
部署时将该目录放在持久卷中，并限制文件系统写权限。启动时会尝试注册该目录中
由部署人员预置的 JAR。图表和数据源类型仍由上游 SDK 工厂注册，继承其运行条件。

### 系统参数与基础设置

「系统设置 → 系统参数」沿用上游页面。社区版参数（请求超时时间、数据源检测间隔、导出文件保留时间、分享开关、页面打开方式、资源默认排序、数据集跨源等）仍由 `core` 初始化。增强包补齐企业版参数的种子行，使页面能显示并保存：

- 基础与日志：操作日志、阈值告警记录、数据填报操作日志保留时间，嵌入式数据导出方式，告警数据限制，电子表格查询数量上限。
- 登录设置：禁用初始密码、密码有效期、默认登录方式、限制登录及失败次数与失败时间。
- 第三方平台设置：控制钉钉首次登录时是否自动开户，以及新账号的默认组织和角色。

种子行由 `2.80` 迁移写入 `core_sys_setting`，仅插入缺失键，不覆盖已有配置。上游 `saveGroup` 会过滤企业版设置键，增强包通过 `perSetting` 扩展点补存这些设置。地图设置、引擎设置、邮件设置仍沿用上游页面。

保存基础设置前会验证管理员权限，两类参数共用一个数据库事务。登录限制、密码策略、默认登录方式、
日志清理、告警和填报相关设置先保留显示和保存。电子表格查询上限同时用于编辑器和后端取数。
CX 只读嵌入目前不授予导出权限。

钉钉自动开户默认关闭，已绑定的账号可继续登录。开启后，新账号加入默认组织，可获分配内置普通用户、
数据分析师角色。未指定角色时使用普通用户。账号、钉钉身份和角色关系在同一事务中写入。
更改配置只影响之后自动创建的账号。新账号不会获得系统统一的初始密码。

### AI 调用记录

增强包提供管理员列表端点 `/ai/audit/pager/{current}/{size}`，按 AI 审计权限筛选全局及默认组织记录，并排除已过保留期的记录。列表支持状态、能力、执行者、关键字和时间范围筛选，只返回摘要；详情沿用上游 `GET /ai/audit/{executionId}`。系统设置里的「AI 服务 → 调用记录」仍是上游占位页，尚未接入列表。审计保留策略由 `AiRetentionCleanup` 管理。

### 系统 API / API Key

个人中心的 API Key 页由增强包提供后端：`/apikey/generate`、`/apikey/query`、`/apikey/switch`、`/apikey/delete/{id}` 可创建（最多 5 个）、查询、启停和删除当前账号的 API Key。`2.82` 迁移建立 `sys_api_key` 表。

API Key 具有账户完全权限：accessKey 为 16 字节、accessSecret 为 32 字节的十六进制随机串，分别对应官方文档示例中 AES 的 IV 和密钥。`ApiKeyAuthenticationFilter` 按官方文档验证 `x-de-ask-token`：校验 JWT 签名、`accessKey`/`signature` 请求头与 claim 一致、AES 解密签名中的时间戳在 ±5 分钟内，验证通过后注入内部 `X-DE-TOKEN` 供上游 `AuthFilter` 识别身份。个人中心的「查看 API」打开 `/#/apidoc`。CX 通过迁移 `2.83` 注册隐藏路由，复用上游的登录校验与 Knife4j 页面。

### 系统变量

「系统设置 → 系统变量」由增强包提供完整后端：系统管理员可创建文本、数值、日期三类自定义变量。文本变量配置可选值，数值与日期变量配置范围（写入可选值的 `begin/end`）。管理员在用户表单中为成员配置变量取值；文本支持单选与多选，数值/日期为单值。

`2.85` 迁移建立 `sys_variable`、`sys_variable_value`、`sys_variable_user_value` 三张表及菜单入口。素材库使用 `2.84`，两个版本都会补齐曾因 `2.81` 冲突而跳过的表和菜单，并重用已存在且归属正确的菜单。内置 `sysParams.userId/userName/userEmail/userPhone/orgName` 由 core 硬编码、前端硬编码展示，不入库。增强包实现 `SysVariablesApi` 全部端点，并在 `InternalUserServer` 与 `InternalRowPermissionsServer.getUserById()` 中装配 `UserFormVO.variables`，使数据集自定义 SQL 的 `${变量ID}` 条件与数据集行权限可读取当前用户的变量值。当前仅有默认组织与系统管理员角色，不区分组织管理员。

### 外观设置

通过 `XpackAppearanceApi` 提供外观配置查询、保存和图片读取。配置包含网站/登录页
标识、背景图、网站名称、标语、页脚、主题色及导航/帮助/AI/文档/关于入口等；
支持移动端登录图片。配置以 JSON 文件持久化，默认路径为
`/opt/dataease3.0/cx-xpack/appearance.json`，可通过
`dataease.internal.appearance-file` 修改。图片校验格式并限制为 5 MiB。

该实现覆盖当前页面使用的主要外观配置项；不代表已覆盖官方外观文档中的每个选项，
特别是嵌入场景显隐等细节仍需逐项核验。

- `@XpackInteract` 切面（`xpack-backend/.../aop/XpackInteractAspect.java`）：依赖私有制品 `dataease-license-sdk` 中的注解。接管 `deIndexManage`（`/xpackModel` 返回 `true`，令前端 `xpackValid=true`）、`menuApi`（非管理员过滤根级 `/sys-setting`）、`corePermissionManage`（资源权限判定）。其余扩展点保持上游行为。
- AOP 接入点：`DatasetPreviewAccessAspect`（数据集预览鉴权）、`RootFolderCreateAccessAspect`（根目录建资源校验）。这两处上游无扩展点，core 文件已还原上游，由切面接管。
- `/xpackComponent` 插件扩展端点（`xpack/server/XpackComponentPlaceholderServer.java`）：`dsPlugins`/`viewPlugins` 从本地插件注册表读取；`pluginStaticInfo/{moduleName}` 可返回插件包内脚本。数据填报和同步插件仍为空列表，`dfPlugin/{type}` 返回空值；官方应用商店分发和其他插件类型未接入。
- `/perSetting/hmac/info`（`xpack/server/XpackHmacSettingServer.java`）：返回 `HmacInfoVO{version:2, enabled:false}`，让 `xpackValid=true` 时前端跳过 HMAC 签名初始化，避免「HMAC 初始化失败」。`/perSetting` 其余端点保持 404，用到时再补。
- 行权限 provider（`system/manage/InternalRowPermissionsServer.java`）：`@Component implements RowPermissionsApi`，不暴露 HTTP 端点；`getUserById` 返回非 null 对象并装配当前用户的系统变量（避免上游无判空调用 NPE），其余返回空规则，使未配置行权限时取数 SQL 保持恒真不过滤。

**已知取舍**：`xpackValid=true` 会打开上游全部官方企业 UI 入口；未实现或仅有占位实现的入口仍可能返回 404、空数据或沿用社区版行为。逐项差距见下节。

### 与官方 X-Pack 文档的功能差距

以下按官方公开的 [X-Pack 文档目录](https://docs.fit2cloud.com/dataease/xpack/user_management_user) 与[企业版功能页](https://dataease.cn/enterprise.html)，对照当前工作区源码整理。官方 `/dataease/xpack/` 目录地址本身未提供索引页；子页面可访问。本清单区分已实现、部分实现和未实现，不等同于 `.41` 已部署状态。

#### A. 已有实现或基础实现

| 功能 | 当前实现范围 |
| --- | --- |
| 用户、组织、角色与成员管理 | CX 自研管理接口和数据模型；与官方按组织管理角色/权限的全部流程仍需逐项对齐 |
| 资源授权、操作日志、邮件设置 | 提供当前自研版本使用的接口；不代表所有官方组织级授权语义均已覆盖 |
| 钉钉登录 | 已实现；飞书、国际飞书和企业微信登录未实现 |
| 血缘分析 | 提供数据源、数据集、仪表板/数据大屏关系查询，并按当前资源授权过滤节点 |
| 外观设置 | 已实现主要网站和登录页配置；嵌入场景显隐等完整官方选项尚未逐项核验 |
| 插件管理 | 支持图表/数据源 JAR 管理；使用可信 SHA-256 白名单，未接入官方应用商店，数据填报/同步插件类型仍为空实现 |
| 嵌入式集成 | 支持绑定已发布仪表板的只读嵌入；不含数据大屏、数据源/数据集页面、设计器嵌入及完整 API Key 管理 |
| 系统变量 | 支持文本/数值/日期变量定义、可选值与用户取值配置，并在数据集自定义 SQL 条件与行权限中生效；不区分组织管理员 |
| 电子表格 | 支持目录、草稿与发布，以及数据集明细表、透视表和查询控件联动。关联跳转和平台导出待接入 |

#### B. 尚未实现或仅有占位实现

| 功能 | 当前状态 |
| --- | --- |
| 行/列权限配置与执行 | 行权限只有空规则 `RowPermissionsApi` provider；缺规则管理接口、持久化和取数时的规则执行。列权限未实现 |
| 统一认证 | CAS、OIDC、LDAP、OAuth2、SAML2 未实现；仅钉钉登录有实际实现。其他平台的占位路由不代表已接通 |
| 数据同步 | 同步任务管理、增量同步、容错和任务控制未实现 |
| Webhook 与监控告警 | 阈值规则配置、保存、检测和通知，以及 Webhook 管理均未实现。图表编辑器调用 `GET /threshold/anyThreshold/{chartId}/{resourceTable}` 时，临时返回 `false` 以避免 404。此响应表示 CX 暂无可用告警规则，后续实现告警后需改为查询实际状态。 |
| 数据填报 | 填报模块、填报任务和提交记录未实现 |
| 定时报告 | 报告任务调度和分发未实现 |
| 消息中心 | 迁移 `2.89` 注册 `/msg` 和 `/msg/msg-fill`，顶栏按钮复用上游填报任务页；CX 当前没有填报任务来源，列表和未读数为空 |
| 导出中心 | 复用上游异步队列、任务状态、下载、删除和失败重试。数据集与图表沿原路径提交，CX 操作日志按当前筛选条件排队生成 Excel，仅管理员可发起。填报导出暂未接入 |
| 安全策略 | 安全配置目前只有 `/perSetting/hmac/info` 占位和基础 MFA，缺少官方完整策略配置 |
| REST API / API Key | API Key 管理与 `x-de-ask-token` 调用认证已实现；迁移 `2.83` 后可从个人中心打开 `/#/apidoc` |
| 官方插件生态 | 官方应用商店分发及数据填报/同步等插件类型未接入 |
| 数据源数量无限制 | 尚未验证当前上游核心是否仍存在数量限制，以及 CX 是否已覆盖该限制 |

#### C. 取数/树构建扩展点未接管时的行为

| 扩展点 | 上游使用处数 | 未接管时行为 |
| --- | --- | --- |
| `authResourceTree` / `datasourceResourceTree` / `visualizationResourceTree` | 5 / 8 / 5 | 资源树不按权限裁剪，普通用户可见全量树（配合资源可见性 fail-closed，访问仍被拒，但树不隐藏） |
| `perFilterManage` / `perFilterShareManage` | 2 / 1 | 可视化层高级行级过滤不生效 |
| `chartViewManage` | 4 | 图表企业分支（导出增强等）走社区版路径 |
| `coreUserManage` / `dataVisualizationServer` | 各 1 | 用户/资源操作的企业分支走社区版路径 |

#### D. 其他扩展点行为

官方 X-Pack 契约中以下部分已由自研实现或适配：`deIndexManage`/`menuApi`/`corePermissionManage` 扩展点、`InteractiveAuthApi`（在用端点）、`LogApi`、`EmailApi`、`OrgApi`（自研组织）、钉钉登录（`DingtalkApi`）、`V3AuthTemplate`（分享校验）、行权限空规则（仅运行时）、`xpackComponent` 部分插件端点及 `hmac/info` 占位。占位实现不视为对应完整企业功能已完成。

钉钉登录与资源授权页面因未实现官方加密插件协议，仍通过 Vite alias + `import.meta.glob` 挂在 core 中，源码不在时回退为上游行为。

- `xpack-backend/` 承载增强包后端，由本目录的 Maven 聚合 POM 构建。
- `xpack-frontend/src/` 承载增强包前端：`ResourceAuthorization.vue`（资源授权页）、`login/`（钉钉登录按钮、扫码组件、OAuth 工具）。主前端通过 Vite alias `@cx-xpack` 用 `import.meta.glob` 按源码是否存在生成异步模块。

## 核心接入点

增强包挂载后，`xpackValid=true`（`/xpackModel` 由切面返回 true），上游企业版 UI 壳与自研入口均可用。增强包不在场时各接入点回退为上游社区版行为。

增强包挂载后默认启用自研数据集权限（预览读取校验 + 根目录建资源校验）。显式设置 `dataease.internal.dataset-permissions-enabled=false` 会让这两处回到上游行为。

**core 后端与 SDK 均与 `upstream/dev-v3` 零差异**：自建 SDK SPI 已全部拆除，`AiAccess`/`PermissionManage` 的反射块也已消除（分别由 `InteractiveAuthApi` 实现和 `RowPermissionsApi` 空规则 provider 替代）。接入全部集中在增强包内。

### 权限边界（重要）

自研用户体系与上游对"管理员"的判定标准不同，同步上游或新增功能时必须核对：

| 维度 | 自研判定 | 上游判定 |
| --- | --- | --- |
| 依据 | **按角色**：查 `sys_user_role` 是否含管理员角色（roleId=1） | **按 uid**：`V3UserUtil.isSysAdmin()` = `uid.equals(1L)`，另有 7 处硬编码 `uid==1` |
| 适用范围 | 增强包 30 处 `requireAdministrator()`、`canManageSystem()`、资源授权、数据集预览/建资源 AOP、菜单过滤 | 引擎设置页编辑、地图保存、分享管理、AI 组织模式等上游专属分支 |

- **唯一管理员 `admin`**：初始化时固定 `uid=1`（`InternalUserInit`），两套判定都认可。可改密码和基本信息，但**不可删除、禁用、重置密码或剥夺管理员角色**（按 `account="admin"` 保护，与 uid 无关）；内置管理员角色也不可删除。
- **新建管理员账号**：可指定 `roleIds=[1]`，uid 为雪花 ID。自研功能里是真管理员（30 处管理功能可用），但**不命中上游 `uid==1` 分支**——例如引擎设置页会请求 `/auth/subjectPermission`（该端点未实现，会 404），页面不可编辑。
- 设计取舍：只保留一个 uid=1 的 `admin` 作为系统超级管理员；其他管理员账号定位为"自研功能管理员"。若需让新管理员也能用上游 `uid==1` 专属功能，需逐项补端点或用 AOP 覆盖那 7 处判断。

### 前端 `core-frontend`

| 文件（`src/` 下） | 接入内容 | 增强包不在场时 |
| --- | --- | --- |
| `config/common.ts`（不在 `src/` 下） | Vite alias `@cx-xpack` 与 `server.fs.allow` | glob 匹配为空 |
| `views/component/login/Handler.vue` | glob 挂载 `@cx-xpack/login/DingtalkEntry.vue`；回调用 `dingtalkOAuth` 校验一次性 state | 无钉钉按钮，走上游回调 |
| `views/component/login/DingtalkQr.vue` | 非绑定场景 glob 挂载 `DingtalkOAuthQr.vue` | 走上游二维码 |
| `views/pages/menu/system/resource-auth/index.vue` | glob 挂载 `@cx-xpack/ResourceAuthorization.vue` | 页面不渲染 |
| `router/index.ts` | `/user-center` 路由（上游 `UcenterHandler` 硬编码跳转此路径） | 路由存在但页面为上游默认 |

登录探测统一走上游 `/xpackModel`（`xpackValid`），自研入口与官方入口共用该开关；独立探测链路已移除。

### 尚未迁出的 fork 差异

- `layout/components/AccountOperator.vue`、`views/menu/system/sysuser/UserForm.vue`、`views/pages/menu/system/sysuser/index.vue`、`views/pages/menu/system/member/index.vue`：上游缺陷修复（修改密码入口、编辑转圈兜底、禁止重置自己 MFA），非企业功能耦合，可独立保留或随上游更新自然消除。

同步官方更新时，优先在核心与 SDK 中合并上游变更。若上游调整了扩展契约，先核对调用入口与适配接口，再更新本模块。官方专有 `de-xpack` 单独管理。
