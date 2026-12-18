## MODIFIED Requirements

### Requirement: 孩子账号登录成功后精准分流
系统在用户通过 Web 端登录后，SHALL 依据用户的管理员属性（is_admin）实现精准路由分流：管理员进入管理控制台首页看板（`/admin/dashboard`），非管理员（孩子端）进入专属主控台（`/dashboard`）。

#### Scenario: 孩子账号登录进入专属主页
- **WHEN** 普通用户（is_admin 为 false）在 Web 登录页面输入正确的用户名和密码并点击进入树洞
- **THEN** 系统成功发放访问凭据并同步双写本地凭证键，页面跳转至 `/dashboard` 孩子端专属主页，不再出现 `{"detail":"Not Found"}` 错误

#### Scenario: 管理员账号登录进入管理后台
- **WHEN** 管理员账号（is_admin 为 true）在 Web 登录页面成功完成身份验证
- **THEN** 系统将页面导航至 `/admin/dashboard` 管理后台首页看板界面
