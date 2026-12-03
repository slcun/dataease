# CX X-Pack 自有增强包

本模块承载 fork 自行实现的内部账号、组织、角色、资源授权、平台登录和操作日志。后端依赖 DataEase SDK 公共契约，发布为独立 JAR。

先构建并安装根目录的 SDK。构建社区模式后端使用 `mvn -f core/pom.xml -pl core-backend -am package -Pstandalone`。联编和检查增强包时加上 `-Pstandalone,cx-xpack`（替换原来的 `-Pstandalone`）。增强包产物位于 `xpack-backend/target/internal-enterprise-<版本>.jar`。核心的 `CoreApplication.jar` 通过 SDK 接口与增强包交互。

容器的 Java 启动器已将 `/opt/apps` 加入 `loader.path`。在启用增强包的实例中，将版本匹配的增强包 JAR 挂载到该目录并重启。社区模式实例的加载目录无需放入增强包。建议分别保存两种模式各自的数据库和配置。已有增强包实例停用前，应另外评估账号、权限和迁移记录的兼容性。

扩展通过 `EnterpriseSettings` 访问核心设置，通过 `EnterpriseResourceCatalog` 读取资源摘要。核心提供这两个接口的数据库适配，扩展无需依赖核心后端或引用核心实体。

增强包通过 SDK 的 `SqlBlock` 注册现有迁移，通过 `EnterpriseMigrationSupport` 复用核心的方言适配和菜单持久化。迁移组、版本、表名、配置键和路由沿用现有值。核心继续负责启动和 API 调用处的权限检查。

## 官方契约实现

本增强包实现 DataEase 官方为企业版预留的两套契约，使上游社区版源码尽量保持原样：

- `@XpackInteract` 切面（`xpack-backend/.../aop/XpackInteractAspect.java`）：依赖私有制品 `dataease-license-sdk` 中的注解（core 本身也依赖它编译）。目前接管 `deIndexManage`（`/xpackModel` 返回 `true`，令前端 `xpackValid` 生效）、`menuApi`（非管理员过滤根级 `/sys-setting` 菜单）、`corePermissionManage`（资源权限判定）；其余扩展点保持上游行为。
- `/xpackComponent` 占位端点（`xpack-backend/.../xpack/server/XpackComponentPlaceholderServer.java`）：`dsPlugins`/`viewPlugins`/`dfPlugins`/`syncPlugins` 返回空数组，`dfPlugin/{type}` 返回 `null`，避免上游 UI 壳请求官方插件目录时弹「资源不存在或已被删除」。官方二进制/脚本分发（`contentPlugin`、`pluginStaticInfo`）未实现，历史 `isPlugin` 视图会降级到 `nolic`。

增强包挂载后 `xpackValid=true`（与官方企业版语义一致），上游自带的登录、邮件、个人中心等企业版 UI 壳即可直接工作。钉钉登录与资源授权页面因未实现官方加密插件协议，仍通过 Vite alias + `import.meta.glob` 挂在 core 中，源码不在时回退为上游行为。

- `xpack-backend/` 承载增强包后端，由本目录的 Maven 聚合 POM 构建。
- `xpack-frontend/src/` 承载增强包前端：`ResourceAuthorization.vue`（资源授权页）与 `login/`（钉钉登录按钮、扫码组件、OAuth 工具）。主前端通过 Vite alias `@cx-xpack` 用 `import.meta.glob` 按源码是否存在生成异步模块，源码不在时回退为上游行为。部署增强包时使用包含这些异步模块的前端构建。登录和扩展入口由运行时探测控制。

## 核心接入点

增强包挂载后，默认启用自研数据集权限，包括预览的读取校验及新建数据集的目标校验。显式设置 `dataease.internal.dataset-permissions-enabled=false` 会让这两处入口回到上游行为。

以下位置是核心（`core/` 与 `sdk/`）为本增强包保留的接入点，同步上游更新时逐项核对。增强包不在 classpath / 源码目录中时，各接入点回退为上游社区版行为。

### SDK 契约

| 位置 | 作用 | 增强包不在场时 |
| --- | --- | --- |
| `sdk/api/api-permissions/.../enterprise/spi/EnterpriseAccess` | 资源权限、管理员判定、内部数据集权限开关 | 可选注入为 `null`，按上游放行 |
| 同目录 `EnterpriseSettings`、`EnterpriseResourceCatalog`、`EnterpriseMigrationSupport` | 核心向增强包提供系统设置、资源摘要、迁移适配 | 由核心实现提供，不受增强包影响 |

### 后端 `core-backend`

| 文件（`src/main/java/io/dataease/` 下） | 接入内容 | 增强包不在场时 |
| --- | --- | --- |
| `ai/security/identity/AiAccess` | AI 访问判定委托 `EnterpriseAccess` | 仅管理员可用（上游行为） |
| `dataset/manage/PermissionManage` | 行权限按 `usesInternalDatasetPermissions` 分支 | 走上游行权限提供者 |
| `dataset/server/DatasetTreeServer` | 数据集预览前校验资源授权 | 直接读取 |
| `resource/RootFolderCreatePermissionManage` | 根目录与文件夹内新建数据集仅限管理员 | 走上游校验 |
| `src/test/.../dataset/manage/PermissionManageTest` | 上述 4 处接入点的回归用例，只依赖 SDK | — |

### 前端 `core-frontend`

| 文件（`src/` 下） | 接入内容 | 增强包不在场时 |
| --- | --- | --- |
| `config/common.ts`（不在 `src/` 下） | Vite alias `@cx-xpack` 与 `server.fs.allow` | glob 匹配为空 |
| `views/component/login/Handler.vue` | glob 挂载 `@cx-xpack/login/DingtalkEntry.vue`；回调用 `dingtalkOAuth` 校验一次性 state | 无钉钉按钮，走上游回调 |
| `views/component/login/DingtalkQr.vue` | 非绑定场景 glob 挂载 `DingtalkOAuthQr.vue` | 走上游二维码 |
| `locales/{zh-CN,tw,en}.ts` | `login.dingtalk_login`、`login.dingtalk_qr_failed` 文案 | 文案未被引用 |
| `views/pages/menu/system/resource-auth/index.vue` | glob 挂载 `@cx-xpack/ResourceAuthorization.vue` | 页面不渲染 |

### 尚未迁出的 fork 差异

以下上游页面仍带 fork 改动，是后续拆分对象：

- `layout/components/AccountOperator.vue`：修改密码入口
- `layout/components/MenuItem.vue`：内部菜单图标映射
- `router/index.ts`：`/user-center` 路由
- `views/pages/menu/user-center/index.vue`、`views/menu/user-center/UserForm.vue`：`internal` 模式下的个人中心与 MFA
- `views/pages/menu/system/sysuser/index.vue`、`views/menu/system/sysuser/UserForm.vue`、`views/pages/menu/system/member/index.vue`：用户与成员管理的 MFA、表单处理
- 后端 `system/manage/CoreEnterpriseSettings`、`CoreEnterpriseResourceCatalog`、`listener/sql/CoreEnterpriseMigrationSupport`：依赖核心 JPA 实体与仓储，需先把仓储能力上升为 SDK 契约后再迁入本模块

同步官方更新时，优先在核心与 SDK 中合并上游变更。若上游调整了扩展契约，先核对调用入口与适配接口，再更新本模块。官方专有 `de-xpack` 单独管理。
