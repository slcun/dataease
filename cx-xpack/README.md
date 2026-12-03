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

## 官方契约实现

- `@XpackInteract` 切面（`xpack-backend/.../aop/XpackInteractAspect.java`）：依赖私有制品 `dataease-license-sdk` 中的注解。接管 `deIndexManage`（`/xpackModel` 返回 `true`，令前端 `xpackValid=true`）、`menuApi`（非管理员过滤根级 `/sys-setting`）、`corePermissionManage`（资源权限判定）。其余扩展点保持上游行为。
- AOP 接入点：`DatasetPreviewAccessAspect`（数据集预览鉴权）、`RootFolderCreateAccessAspect`（根目录建资源校验）。这两处上游无扩展点，core 文件已还原上游，由切面接管。
- `/xpackComponent` 占位端点（`xpack/server/XpackComponentPlaceholderServer.java`）：`dsPlugins`/`viewPlugins`/`dfPlugins`/`syncPlugins` 返回空数组，`dfPlugin/{type}` 返回 `null`。官方二进制/脚本分发（`contentPlugin`、`pluginStaticInfo`）未实现，历史 `isPlugin` 视图降级到 `nolic`。
- `/perSetting/hmac/info`（`xpack/server/XpackHmacSettingServer.java`）：返回 `HmacInfoVO{version:2, enabled:false}`，让 `xpackValid=true` 时前端跳过 HMAC 签名初始化，避免「HMAC 初始化失败」。`/perSetting` 其余端点保持 404，用到时再补。
- 行权限空规则 provider（`system/manage/InternalRowPermissionsServer.java`）：`@Component implements RowPermissionsApi`，不暴露 HTTP 端点；`getUserById` 返回非 null 空壳（避免上游无判空调用 NPE），其余返回空规则，使取数 SQL 保持恒真不过滤。

**已知取舍**：`xpackValid=true` 会打开上游约 79 处官方企业 UI 入口，其中多数后端能力尚未实现（阈值/素材/数据填报/PerSetting 等），点击会遇到 404 或空数据。按「用到哪个补哪个」逐步补齐。

### 已知空缺（暂不实现，有意留白）

以下能力上游契约存在（SDK 接口 + 前端入口均在上游 core），但增强包未实现配置管理端，点击相关入口会 404。core 前端保持零差异，不做入口隐藏/替换：

| 空缺 | 上游入口 | 契约 | 404 端点 | 备注 |
| --- | --- | --- | --- | --- |
| 数据集行权限配置 | 数据集详情「行权限」tab | `RowPermissionsApi`（已有空规则 Bean，仅供取数链路） | `GET /dataset/rowPermissions/pager/...` 等 | `InternalRowPermissionsServer` 故意不加 `@RestController`：无规则存储与消费语义，配置界面只会是摆设 |
| 数据集列权限配置 | 数据集详情「列权限」tab | `ColumnPermissionsApi` | `GET /dataset/columnPermissions/pager/...` 等 | 同上，`ColumnPermissionsApi` 无任何实现 |

实现这两项需要：规则存储表、授权主体树（复用 `subjectTree`）、取数 SQL 拼接消费链，是一个完整子系统；待实际需要时再按上游 `ColumnPermissionsApi`/`RowPermissionsApi` 契约补齐（含把 `InternalRowPermissionsServer` 升级为 `@RestController`）。在补齐之前，这两个 tab 属「可见但不可用」。

钉钉登录与资源授权页面因未实现官方加密插件协议，仍通过 Vite alias + `import.meta.glob` 挂在 core 中，源码不在时回退为上游行为。

- `xpack-backend/` 承载增强包后端，由本目录的 Maven 聚合 POM 构建。
- `xpack-frontend/src/` 承载增强包前端：`ResourceAuthorization.vue`（资源授权页）、`login/`（钉钉登录按钮、扫码组件、OAuth 工具）、`user-center/`（个人中心与 MFA）。主前端通过 Vite alias `@cx-xpack` 用 `import.meta.glob` 按源码是否存在生成异步模块。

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
| `views/pages/menu/user-center/index.vue` | glob 挂载 `@cx-xpack/user-center/UserCenter.vue` | 上游个人中心页（无 apiKey tab 等自研差异） |
| `router/index.ts` | `/user-center` 路由（上游 `UcenterHandler` 硬编码跳转此路径） | 路由存在但页面为上游默认 |

登录探测统一走上游 `/xpackModel`（`xpackValid`），自研入口与官方入口共用该开关；独立探测链路已移除。

### 尚未迁出的 fork 差异

- `layout/components/AccountOperator.vue`、`views/menu/system/sysuser/UserForm.vue`、`views/pages/menu/system/sysuser/index.vue`、`views/pages/menu/system/member/index.vue`：上游缺陷修复（修改密码入口、编辑转圈兜底、禁止重置自己 MFA），非企业功能耦合，可独立保留或随上游更新自然消除。

同步官方更新时，优先在核心与 SDK 中合并上游变更。若上游调整了扩展契约，先核对调用入口与适配接口，再更新本模块。官方专有 `de-xpack` 单独管理。
