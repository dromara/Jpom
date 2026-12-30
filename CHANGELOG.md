# 🚀 版本日志

## 2.11.17-release (2026-12-30)

### 🐣 新增功能

1. 【server】【web-vue】新增 授权集中管理：授权按工作空间与作用域保存，支持机器视图、期望/实际差异与一键重推、按工作空间下发
2. 【web-vue】新增 资产统一「工作空间」入口：机器/SSH/FTP/Docker 一个抽屉完成分配、查看已分配空间与关联对象
3. 【server】【web-vue】新增 操作日志、登录日志 IP 归属地识别（ip2region 离线库，支持自动更新与手动上传导入），概括总览展示 IP 与归属地
4. 【agent-go】新增 在线升级直接用「Go 插件端包」（安装包兼作升级包，tar.gz，元信息由可执行文件尾部携带）；【agent】新增 Java 与 Go 插件端互切脚本 switch-agent.sh
5. 【all】新增 DSL 流程可直接写内联 script，无需先建脚本文件
6. 【web-vue】优化 在线升级「所有节点」顶部信息收进弹出层；手动上传升级包按类型选择（Java / Go 插件端包 / 自动识别）
7. 【web-vue】优化 流水线阶段编排画布支持空白处拖动平移与 Ctrl+滚轮缩放
8. 【web-vue】优化 前端依赖升级：vue 3.5、vue-i18n 11、echarts 6、vite 6、axios 1.22，终端改用 @xterm

### 🐞 解决BUG、优化功能

1. 【server】修复 反向隧道自动注册的机器在拉取状态时误报「授权信息错误」（2.11.14.6 起）
2. 【server】修复 达梦数据库脚本内容列 CONTEXT 未按保留字转义导致 SQL 解析失败的问题
3. 【web-vue】优化 打开构建确认弹窗时自动加载仓库分支与标签；构建列表「定时构建」列移到「产物」列之前
4. 【agent】修复 土耳其语等区域设置下隧道请求/响应头大小写匹配失效导致逐跳头被转发的问题
5. 【server】修复 删掉节点上最后一个项目/脚本后列表仍显示旧的项目数、脚本数，现在归零
6. 【server】【web-vue】修复 删除仍被构建配置用作构建节点的节点不再放行；构建节点已删除时编辑页禁用「节点构建」；不可承担构建的节点标为「需升级插件端」
7. 【server】修复 节点/机器信息端点越权：机器级数据（进程/磁盘/网卡/主机信息）仅系统管理员，节点级按所属工作空间校验
8. 【server】修复 脚本模板保存/同步可写入其它工作空间的节点（工作空间环境变量同族入口一并收口）
9. 【server】【web-vue】修复 文件中心「判断文件是否存在」可越权读到其它工作空间的文件信息与触发器 token
10. 【server】【web-vue】修复 授权下发幂等与项目保存兼容；项目「授权目录」下拉按所属空间解析；SSH/FTP 授权并入授权表、入口单一化
11. 【server】加固 口令改 BCrypt 存储；随机数与秘密值比对改用安全实现；MFA 新绑定改用标准 Base32 密钥
12. 【server】加固 Docker 删除检查：项目下仍有容器则拒绝删除；集群仍有项目时拒绝解绑
13. 【web-vue】修复 文件发布任务【取消】确认后不发请求的问题（2.11.4–2.11.16 均受影响）
14. 【all】修复 插件端大日志搜索/查看内存被顶满：边读边匹配并限制行数、分块读取；新增日志搜索行数、构建保留个数、隧道请求体上限配置
15. 【agent-go】修复 多次构建后插件端文件句柄与内存不释放；在线查看文件上限（默认 10 MiB）与内存软上限
16. 【all】修复 插件端单元安装脚本给 PIDFile 加引号导致新装单元 systemctl start 失败；脚本可用 systemd-analyze verify 校验
17. 【all】优化 DSL 的 scriptId 自动去掉标记两侧括号/引号；保存 DSL 项目时 status 未填 scriptId 直接报错并点名流程
18. 【server】优化 发布失败日志只保留原因行，不再打印整段 JSON 与 Java 堆栈；重启/上传后重启失败提示改为中文并说明原因
19. 【all】调整 发布包不再提供 zip 兼容包，在线升级统一 tar.gz（最低兼容 2.11.14）
20. 【server】修复 容器安装的服务端在构建向导仍默认本地构建且可保存：容器部署禁止新建或切换到本地构建
21. 【web-vue】优化 没有「执行」权限的账号在定时执行、触发器等入口直接看到置灰和原因提示
22. 【web-vue】优化 控制台语义色、表格列、筛选栏与弹窗尺寸统一，亮暗和窄屏一致
23. 【server】修复 触发器/定时执行权限收口：开启或修改定时执行、签发执行类触发器地址需「执行」权限；执行端按签发人当前权限实时复核；GLOBAL 数据触发器按签发时记录的授权工作空间复核；系统备份触发器按 token 台账签发人复核并改用安全随机数
24. 【server】【agent】【agent-go】修复 Windows 上脚本执行参数可被 cmd.exe 解释导致命令注入的问题；【all】修复 文件分片合并临时目录清理拼接 Shell 命令可被路径注入的问题
25. 【server】修复 SSH 项目可跨工作空间绑定 SSH 资产并绕过授权目录与禁止命令的问题
26. 【server】修复 流水线容器构建可借镜像名注入危险容器配置的问题，现在镜像名只接受合法镜像格式
27. 【server】修复 SSH 隧道可把无认证代理暴露到所有网卡、反向转发可访问服务端本地地址的问题，监听地址仅允许回环
28. 【server】修复 工作空间同步把定时表达式复制到目标空间却没有校验执行权限

### ⚠️ 升级说明

1. **SSH 隧道监听**：监听地址仅支持回环地址（`127.0.0.1`、`::1`、`localhost`），非回环地址会被拒绝；反向转发目标不能是回环、链路本地（含 `169.254.169.254`）、组播或 CGNAT 地址。存量不符合的隧道升级后启动失败（自动拉起记为错误），请调整配置或改用 SSH 命令做端口转发
2. **SSH 项目绑定**：绑定的 SSH 必须属于当前工作空间，项目路径必须在 SSH 授权目录内且生命周期脚本不能命中禁止命令。存量跨空间绑定、目录越权或含禁止命令的配置保存与运行会被拒绝，请改用当前空间 SSH 并核对授权目录
3. **流水线镜像名**：容器构建阶段的镜像名只接受字母、数字、点、冒号、下划线、斜杠与连字符；含换行、空格或其他字符的镜像名会被拒绝保存
4. **定时执行与触发器权限**：只给「编辑」没有「执行」权限的账号，新开启或修改定时表达式、签发执行类触发器地址会被拒绝（已存在的定时照常执行，关闭定时不受限）；权限被撤销后此前签发的触发器地址立即失效；GLOBAL 数据触发器按签发时记录的授权工作空间复核，升级前签发的老地址建议升级后重新获取一次；系统备份触发器签发人失去系统管理权限后地址失效
5. **SSH/FTP 通道授权改为授权条目**：可用目录、可编辑后缀、禁止命令统一存到授权条目（连接通道作用域），启动时自动把历史字段迁移成条目（不删除原字段，回滚仍可读）；旧接口 `/system/assets/ssh/save-workspace-config`、`/system/assets/ftp/save-workspace-config`、`/system/assets/machine/save-whitelist` 已删除，自建脚本请改用 `/system/assets/whitelist/save`；编辑权限统一为系统管理员
6. **SSH/FTP 列表接口**：`fileDirs` 仍返回历史值，生效值改由新增字段 `channelFileDirs` 提供
7. **脚本模板 / 工作空间环境变量绑定节点**：必须属于当前工作空间，不属于当前空间的节点保存时会被拒绝（提示「对应的节点不存在」）；全局脚本跨空间绑定的保存被收紧
8. **Windows 脚本参数**：参数包含 `& | < > ^ % ! " ( )` 或控制字符会被拒绝执行；Linux/macOS 不受影响。服务端与 Java / Go 插件端需同时升级才覆盖全部入口
9. **口令改为 BCrypt 存储**：历史账号下次登录时自动升级；升级后该账号其它已登录设备与外部脚本的旧 Token（md5Token / JPOM-USER-TOKEN）失效，重新登录即可。回滚到旧版本前须恢复升级前的数据库备份，或用「重置超管口令 / 重置用户密码」处置已升级账号
10. **授权管理菜单位置调整**：从「资产管理」移到「配置管理」下（页面与数据不变）
11. **DSL 保存校验**：保存 DSL 项目时 `run.status` 必须有 `scriptId`（或内联 `script`）；只写 `status:` 块却没填的项目下次保存会被拦下并点名流程。内联 `script` 需要 Java/Go 插件端升级到本版本，未升级时保存含 `script` 的 DSL 项目会提示旧文案；只写 `scriptId` 的老配置行为不变
12. **在线升级包**：本版起下载中心不再产出 zip 兼容包，在线升级统一 tar.gz（最低兼容 2.11.14）；更早版本须先手动安装 2.11.14+ 再升级
13. **Go 插件端在线升级**：选「Go 插件端包（按平台）」，文件是安装包 `agent-go-<version>-release-<os>-<arch>.tar.gz`；旧 jar 升级容器仍可用（下一个大版本移除）；跨引擎切换用 `sudo bash switch-agent.sh --base <安装目录> --to go --yes`
14. **容器部署禁止本地构建**：容器安装的服务端禁止新建或切换到本地构建，存量本地构建保持不变
15. **数据库**：操作日志、登录日志表新增可空列 `ipRegion`，触发器台账新增 `workspaceId` 列（只增不删，自动迁移）；回滚到 2.11.16 前请备份 `data/` 与 `conf/`
16. **最低兼容版本**：服务端与 Java / Go 插件端建议同时升级到本版本

------
## 2.11.16-release (2026-12-04)

### 🐣 新增功能

1. 【server】【web-vue】新增 流水线模块：多仓库源按序编排构建、命令、发布、通知，与在线构建并存
2. 【server】【web-vue】新增 流水线运行记录与阶段结果，重启后中断的运行标记异常关闭，日志分页查看与下载
3. 【server】【web-vue】新增 流水线产物：断点续传下载、版本快照查询与快速回滚、按上次产物重新发布
4. 【server】【web-vue】新增 流水线发布方式扩展「文件中心」，发布目标按方式渲染并收口版本快照开关
5. 【server】【web-vue】新增 流水线执行节点：合并构建与命令，支持环境变量、.env、复用工作目录、差异构建与 apache_exec
6. 【server】【web-vue】新增 流水线 YAML 配置：与编排互切、保留原文注释，切换即按最新编排重新生成
7. 【server】【web-vue】新增 流水线触发器：开放接口按 token 触发与查状态，支持定时触发并按「定时」分类
8. 【server】【web-vue】新增 流水线事件钩子与 webhook 通知：按事件或全部事件选脚本，多地址可过滤重试
9. 【server】【web-vue】新增 仓库信息共享给指定工作空间，被共享方可只读引用，列表标明共享归属
10. 【server】【web-vue】新增 容器构建插件可用版本查询：多镜像源并行探测并校验完整性，可查看并复制
11. 【server】【web-vue】新增 SSH 隧道：支持 -L / -R / SOCKS5 转发，可启停并自动拉起
12. 【server】【web-vue】新增 SSH 终端会话录制与回看：资产开关控制，可按命令跳转回放
13. 【server】【web-vue】新增 在线升级页对共用同一 systemd 单元的节点告警，升级前点名连带终止的对端
14. 【server】【web-vue】新增 流水线磁盘治理：运行与产物保留策略默认关闭，删除流水线级联清理磁盘数据

### 🐞 解决BUG、优化功能

1. 【server】修复 升级包下载改分片（Range）：单片超时重试、断点续传，碎片按 TTL 清理并给出失败原因
2. 【server】【agent】修复 混合集群只能升级一类插件端：按集群类型提示并分别提供升级包下载，同版本包直接拒绝，重连失败给出恢复路径，版本检查超时可用 JPOM_REMOTE_VERSION_TIMEOUT 配置
3. 【agent-go】修复 Go 脚本一致性：start 改 setsid 与 -k 守护，起不来即报错，升级原子替换脚本
4. 【server】修复 严格执行：SSH 发布与 SSH 项目重启退出码读不到时判该目标失败，退出码每次写入日志
5. 【server】修复 取消构建：确认进程树退出再落终态，排队项直接摘除，发布、重发、回滚同样可取消
6. 【server】【web-vue】修复 同一流水线并发点「运行」互相覆盖取消登记，现同一流水线只允许一个运行，第二次提示「正在运行」
7. 【server】【web-vue】修复 流水线保存校验：阶段必填前后端同一套规则，未选仓库直接提示第几行
8. 【server】【web-vue】修复 流水线引用存在性：引用被删的仓库、节点、项目等删除端拦截、编辑页标红
9. 【server】修复 流水线克隆深度不生效与多节点构建产物互相覆盖，现真实浅克隆并按阶段隔离目录
10. 【server】【agent-go】修复 节点构建日志断流后停在「构建中」，现插件端不丢终态、服务端自动对账续传
11. 【server】修复 流水线发布与节点构建输出未写入运行日志，通知脚本输出改为实时写入并可随取消终止
12. 【web-vue】优化 流水线前端交互：可视化编排、步骤指示器、表单标签按像素分档、主题配色与弹窗层级
13. 【server】优化 机器资产「构建并发上限」成为服务端派发配额，占满排队并区分插件端本机硬上限
14. 【server】【web-vue】修复 SSH 监控只对认证失败退避计数，新增「立即重试」，暂停不清空资产信息
15. 【server】【web-vue】修复 SSH 管理「节点状态」只认 Java 插件端，装了 Go 插件端也显示未安装
16. 【server】修复 系统管理员在资产页打开终端、插件端日志、自由脚本被误判无权限
17. 【server】【web-vue】修复 国际化：流水线文案与状态补齐四语言，容器版本弹窗语言错乱，提示不再整进程失效
18. 【server】【agent】【agent-go】修复 错误响应改真实状态码：未知路径 404、响应体 code 同口径
19. 【server】【web-vue】修复 分组口径：下拉漏掉全局数据分组、输入回车丢失、空分组启动归「默认」
20. 【server】优化 升级包下载优先用版本清单中的平台地址与 tar.gz 地址，不再依赖 zip 后缀改写
21. 【server】优化 10 类触发器地址统一同一套生成逻辑，传不存在的 id 提示「没有对应数据」不再 500
22. 【web-vue】优化 前端细节：引用环境变量下拉加宽、编辑器皮肤跟随系统主题、发布失败帮助统一口径
23. 【server】修复 在线构建保存不传扩展数据时报 500，历史空扩展数据同样兜底

### ⚠️ 升级说明

1. **严格执行口径统一**：退出码写入构建日志；开启「严格执行」时返回非 0 或退出码读不到判该目标失败，延续旧行为请关闭开关
2. **升级包下载改分片**：新增 jpom.download.chunk-size-kb、chunk-timeout-seconds、connect-timeout-seconds、retry-delay-seconds、part-ttl-hours；旧 read-timeout-seconds 失效
3. **同机多插件端须各用独立 systemd 单元**：共用单元时对方升级会连带终止；安装器失败即报错，Java 暂不支持多实例
4. **节点脚本与自由脚本内不允许启动插件端**：改用 install-service.sh 建独立单元，临时放行 JPOM_ALLOW_AGENT_IN_SCRIPT=1
5. **Go 升级包携带启动脚本**：升级校验并原子替换 AgentGo.sh，失败回滚；Java 在线升级只换 jar，脚本随安装包发布
6. **插件端日志仅系统管理员可见**：服务端日志与自由脚本放宽为系统管理员即可；回滚到 2.11.15 及更早版本恢复
7. **SSH 监控只对认证失败计数**：3 次退避、5 次停止；不可达与超时不计入，jpom.assets.ssh 下可关闭
8. **容器构建 java 版本以清单为准**：仅 8/11/17/18/21/25 可保存；下载源仅 https，内网地址忽略
9. **构建并发上限真正生效**：超出排队，默认最多等 30 分钟（jpom.build.node-wait-minutes，0 不排队）
10. **版本快照只在节点分发、项目、SSH 项目可用**：其它发布方式的开关与快速回滚入口置灰并说明原因
11. **流水线引用开始校验存在性**：删除被引用的仓库、节点、项目等会被拒绝并点名；失效引用在列表与编辑页标出
12. **构建与命令合并为「执行」节点**：旧数据原样可用，用「产出构建产物」开关区分，命令阶段同样执行附加 .env
13. **节点构建产物目录按阶段隔离**：旧目录不自动迁移，仅影响历史产物定位，不影响运行记录与发布；如无保留价值可手工清理
14. **审批阶段暂不开放**：含该阶段的流水线保存被拒，历史数据需删除该阶段，期间改用「执行 + 通知」两阶段替代
15. **错误响应改用真实状态码**：未知路径 404、异常 5xx，响应体 code 同口径，插件端同步；业务失败仍 200
16. **调用方调整**：按 HTTP 200 判断成败的外部脚本请改读响应体 code；不提供回退开关，需要旧口径请回滚版本
17. **SSH 隧道需要单独授权**：新增「SSH 隧道管理」权限，超级管理员默认可用；未授权时保存、启停、删除被拒
18. **流水线工作目录与仓库缓存常驻磁盘**：删除流水线会清理自身工作区、日志与产物，跨流水线仓库缓存需手工清理
19. **流水线保存开始做必填校验**：与编辑页同一套规则，缺命令、缺节点、未选仓库的配置保存会被拒并指出阶段
20. **版本清单新增平台与 tar.gz 地址**：goAgentUrls、goUpgradeUrls、agentTarGzUrl、serverTarGzUrl，主地址仍 zip
21. **最低兼容 2.11.14**：更早版本只认 zip，请先升级到该版本再使用 tar.gz 与 Go 平台地址

------

## 2.11.15-release (2026-11-24)

### 🐣 新增功能

1. 【server】【web-vue】新增 SSH 项目：不装插件端，用 SSH 机器 + 生命周期脚本管理项目，内置 9 个模板（Spring Boot/Docker Compose/systemd/Node.js 等），支持启停/重载、状态与端口探测、控制台日志、文件与日志管理、自动启动、执行审计
2. 【server】【web-vue】新增 SSH 项目版本快照与快速回滚、触发器（与项目/脚本触发器统一在「系统 → 触发器」管理）
3. 【server】【web-vue】新增 在线构建「发布方式 = SSH 项目」：支持多选目标按顺序上传并重启，各项目独立保留版本快照；被构建引用的项目禁止删除
4. 【server】【web-vue】新增 发布「任一目标失败即终止」开关（默认开启，关闭后继续发布剩余目标但仍标记失败）
5. 【server】【web-vue】新增 DSL 项目控制台可查看应用自身日志：在 `config.log` 声明日志文件后按项目查看
6. 【server】【web-vue】新增 机器资产「通讯方式」（自动/仅反向隧道/仅正向拉取）与「插件端类型」列；反向隧道自动注册的节点自动绑定通讯凭据，不覆盖人工配置
7. 【server】【agent-java】新增 在线升级「所有节点」页展示 Java 插件端运行平台（旧版插件端显示「未上报」）
8. 【agent-go】新增 启动时自动迁移旧版布局的项目控制台日志到备份目录，升级后不再「看着丢日志」

### 🐞 解决BUG、优化功能

1. 【server】修复 机器信息页/机器列表/节点列表/机器下拉把机器资产的插件端通讯凭据与机器登录口令下发给浏览器（三处兄弟入口一并按同一口径脱敏，补行为级单测与反证）
2. 【server】修复 发布方式为「项目」时目标节点未校验工作空间归属，可向他人空间投放产物
3. 【server】修复 发布方式「分发」失败仍判定构建成功
4. 【server】修复 SSH 项目保存不校验 SSH 资产归属，且项目 ID 可拼出远端 shell 命令
5. 【server】修复 远程下载白名单只按字符串前缀匹配，可用子域或 userinfo 绕过（SSRF）
6. 【server】修复 用户操作日志/登录日志的用户过滤未强制，客户端可叠加同字段过滤参数
7. 【server】修复 被构建引用的 FTP 资产仍可删除；FTP 发布目标不存在或发布目录为空仍判定构建成功
8. 【server】修复 发布方式为 FTP 时保存校验读错字段，新建 FTP 构建无法保存
9. 【server】修复 删除构建后定时任务残留、节点版本记录不清理导致工作空间无法删除
10. 【server】修复 非超级管理员「新增项目」被误判越权（2.11.13.1 起只有 `sys` 账号能建）
11. 【server】修复 服务端读不到 IP 授权配置时被当成「IP 拒绝」，现在提示「IP授权配置读取失败」
12. 【server】【agent-java】优化 在线升级与下载升级包：远端信息拉取失败自动重试（最多 3 次）并回退本机缓存，与页面展示同源
13. 【server】【agent-java】修复 升级失败提示里的「:-1」看不懂，改为说明检查网络/代理并提示可先点「检查更新」
14. 【agent-go】优化 远端版本信息拉取失败自动重试并回退缓存，与服务端同口径
15. 【agent-go】修复 控制台日志备份失败时仍被清空，现保留原日志并报错（与 Java 插件端一致）
16. 【agent-java】修复 用 `bin/Service.sh install` 装的插件端，`systemctl stop/restart`（含在线升级）会把该节点项目全部停掉；`Service.sh reinstall` 改先写新 unit 再重启，不丢开机自启
17. 【agent-go】【agent-java】修复 macOS 上「硬盘」被 APFS 同容器多卷重复累加、Linux 上把 tmpfs 与网络盘一起累加，与服务端监控脚本同口径（只统计本地存储）
18. 【server】【agent-go】修复 节点构建拉取产物「重试成功后仍判定失败」，现支持断点续传并按字节对账
19. 【server】【agent-go】修复 反向隧道下 Go 插件端的控制台、脚本执行、在线升级通道建连后立即断开
20. 【server】修复 反向隧道离线时接口只回「服务异常」，现在能直接看到「节点未通过反向隧道连接」
21. 【server】修复 机器资产列表带 `workspaceId` 参数时 500，没有该字段的列表接口自动忽略该参数
22. 【web-vue】修复 构建配置「版本快照」开关不显示开启/关闭状态；「版本保留个数」的建议值与 0/空取值规则移到字段下方说明
23. 【web-vue】修复 快速回滚弹窗不提示多选发布里已被删除的 SSH 项目；SSH 项目超过 100 个时已选目标被误报「不存在或已移出工作空间」
24. 【web-vue】修复 繁体（港/台）语言包缺 14 个版本快照文案、文件中心「文件已存在」提示缺文案
25. 【web-vue】优化 全系统列表「操作」列固定到最右侧并按内容自适应宽度
26. 【server】【agent】修复 项目 DSL 配置含中文时保存失败（`special characters are not allowed`）
27. 【agent-go】修复 `allowEditSuffix` 多值配置报 `Unsupported charset`，与 Java 端解析一致
28. 【server】【agent-java】【web-vue】修复 直接 `java -jar` 启动（无外置配置）时「系统配置」页 500，现只读展示并说明原因
29. 【server】【agent】修复 插件端刚上线 30～60 秒内被误判「长时间未主动上报状态」
30. 【agent-go】修复 Go 节点「运行时间」被缩小 1000 倍、机器列表「JDK 版本」显示成 Go 版本

### ⚠️ 升级说明

1. **缺失发布目标现在算失败**：发布方式为 SSH、SSH 项目或 FTP 时，目标已不存在不再只记日志，默认判定本次构建失败；要沿用老行为请关闭该构建的「任一目标失败即终止」
2. **systemd unit 变化**：插件端 unit 带 `KillMode=process`（重启不停项目），服务端 unit 保持 systemd 默认（重启结束构建子进程，避免孤儿构建）；升级后各执行一次 `./bin/Service.sh reinstall`
3. **回滚到 2.11.14.7 会静默不发布**：多选目标以逗号分隔保存，老版本按单值取项目会取不到，构建显示成功但产物没发出去；回退前请先把构建改回单选目标
4. **FTP 发布与删除口径收紧**：发布目录为空、目标已删除都不再算成功；被构建引用的 FTP 资产禁止删除，请先在构建配置里解除引用
5. **硬盘/磁盘统计口径变化**：只统计本地存储（Linux 排除 tmpfs 与 cifs/nfs/smbfs、macOS 排除 /System/Volumes 伪卷），升级后「硬盘」数值会比之前小并与 `df`/「关于本机」一致
6. **机器资产凭据不再下发**：机器信息、机器列表、节点列表与机器下拉都不再返回 `authorizeToken`/`jpomPassword`（一律为空），按这些字段做对接的脚本请改用节点授权配置

------

## 2.11.14-release (2026-11-15)

### 🐣 新增功能

1. 【agent-go】新增 Go 语言插件端：单二进制、低内存、免 JDK，兼容 Java 插件端的配置、数据和协议，可在 Java/Go 之间平滑切换。
2. 【server】新增 在线升级支持 Go 插件端：自动识别节点类型与运行平台并下发匹配的升级包，Java 节点升级方式不变。
3. 【agent-go】新增 多平台安装包与在线升级包（Linux/macOS 的 amd64、arm64 与 Windows amd64）；支持国际化、Windows/macOS 系统监控、7z 解压、GBK 编码、cron 年份/分组，以及升级失败自动回滚。
4. 【server】新增 发布包默认 tar.gz 格式（server/agent 各自 tar.gz + sha1），过渡窗口内同时提供 zip 供旧版本客户端在线升级；Go 插件端 5 平台安装包统一 tar.gz（Windows 也是 tar.gz，内含 `bin/agent.exe`）。
5. 【mcp】新增 npm 包 jpom-mcp-server（MCP stdio Server，npm 独立发版，当前 0.1.1）：配置 Jpom 地址与长期 token 后，Claude Desktop/Cursor/VS Code/DeepSeek Harness 等 MCP 客户端可查询节点、项目、构建、脚本、资产、监控、分发、系统与审计日志，并支持日志读取/有界实时跟随；默认只读，写操作需显式开启。

### 🐞 解决BUG、优化功能

1. 【server】修复 文件中心下载接口未认证 SQL 注入风险：Hutool 会把查询参数值解析为 SQL 条件表达式（如 `token=is not null` 绕过别名+token 校验），`sort` 参数可注入原生 ORDER BY，且数据库异常会把完整 SQL 回显给客户端；现在查询 Bean 值统一使用占位符绑定，`sort`/`filter_*` 增加字段白名单，token 增加格式校验，并修复别名下载可跨文件读取的越权问题。
2. 【server】修复 通用分页查询的 `:in` 过滤字段（如 `workspaceId:in`）在字段白名单校验前未剥离后缀而被静默丢弃的问题，避免工作空间隔离条件失效导致项目列表、节点脚本列表、文件中心（含触发器 token）、证书、仓库、环境变量（明文值）等数据跨工作空间串显/泄露。
3. 【server】修复 权限拦截器在处理器方法缺少 `@Feature` 时静默放行的问题：属于权限管理模块的控制器改为 fail-closed，并补齐证书导出等接口的方法级权限声明（证书导出需要 `DOWNLOAD` 权限），避免未授权用户直达敏感业务接口。
4. 【server】修复 WebSocket 鉴权降级：握手改用登录会话（HttpOnly Cookie）认证，不再仅凭 URL 中的密码摘要 `userId` 通过校验；补充禁用账号校验、IP 白名单与 Origin 同源校验，避免绕过 HTTP 侧拦截器；同时修复 `system_log` 及项目日志 WebSocket 日志文件名路径穿越（含符号链接逃逸），服务端与插件端同步修复。
5. 【server】加固 工作空间强制过滤与导出范围：客户端伪造 `workspaceId`/`workspaceId:in`/`%workspaceId%` 等同字段参数不再能覆盖服务端强制的工作空间条件；项目导出、仓库导出改为仅导出“当前工作空间 + GLOBAL”，仓库分组下拉与 SSH 终端执行日志列表按工作空间过滤；非时间字段的 `xxx[0]`/`xxx[1]` 过滤参数不再导致 500。
6. 【web-vue】修复 触发器/构建说明文案中的 JSON 大括号被前端国际化组件误判为插值占位符、打开相关弹窗时控制台报 `SyntaxError: Invalid token in placeholder` 的问题（文案改为转义输出大括号，显示内容不变）。
7. 【all】修复 数据库异常响应回显完整 SQL/列名/表名的信息暴露问题：数据库类异常统一返回通用错误文案，完整异常堆栈仅记录在服务端日志（正常业务/参数/权限异常提示不受影响）。
8. 【all】修复 项目/节点脚本控制台、系统日志等日志监听在频繁打开关闭时，WebSocket 会话与文件监听 Tailer 线程可能未被释放、持续占用内存的问题：会话集合改为并发安全并按会话 ID 去重，watcher 的 add/close/restart 原子化且关闭幂等，关闭后不再接收新会话；发送失败立即移除并关闭会话；切换日志文件时先离线上一个监听；服务端 WebSocket 装饰器缓存与传输层代理缓冲在关闭/发送失败时即时释放。
9. 【agent】优化 控制台 WebSocket 会话增加空闲超时（依赖前端 5s 心跳），异常断开（未收到 close 帧）的会话由容器回收；脚本执行会话与执行中缓存增加异常路径兜底清理，避免长期运行后堆内存持续增长导致进程假死/OOM。
10. 【server】修复 重装/迁移服务端后“同步节点项目（脚本）”只提示拉取到 N 个、实际更新 0 个的问题：插件端项目/脚本仍带已不存在的旧工作空间时，现在会回退到节点当前工作空间再同步；工作空间仍然存在但不同（共享机器多空间）与 GLOBAL 数据保持原逻辑（[Gitee issues ICH1VK](https://gitee.com/dromara/Jpom/issues/ICH1VK)）。
11. 【server】优化 严格构建下 sh 脚本在环境模板之后、用户命令之前注入 `set -e`（bash 下同时 `set -o pipefail`），中间命令或管道失败立即中断构建，不再继续执行后续命令；非严格构建与 Windows 批处理语义保持不变（[Gitee issues ICW9KZ](https://gitee.com/dromara/Jpom/issues/ICW9KZ)）。
12. 【server】修复 Gitea/Gogs 的 GET webhook 把 push JSON 作为 `payload` 查询串携带、超过 Tomcat 默认请求行/请求头上限（8KB）导致接口直接返回 400 的问题：放宽 `server.max-http-header-size` 到 64KB（[Gitee issues IDG4PT](https://gitee.com/dromara/Jpom/issues/IDG4PT)）。
13. 【web-vue】优化 逻辑节点、项目列表、分发列表的自动刷新：默认关闭（开关仍按用户+表格持久化在浏览器本地），项目列表/分发列表刷新间隔由 5s 调整为 30s，浏览器标签页不可见时暂停自动刷新；项目列表按节点查询运行状态增加防重入与 15s 超时，避免节点离线时请求长期挂起并随刷新叠加，占满同源连接导致同页/同标签其它列表请求 20s 超时（[Gitee issues ICXOGI](https://gitee.com/dromara/Jpom/issues/ICXOGI)）。
14. 【server】修复 重置超级管理员密码（`--rest:super_user_pwd`）后新密码仅写入 `logs/server.log`、Windows 无控制台导致用户误以为重置失败的问题：命令执行结果同时输出到标准输出（`logs/stdout.log`/控制台）；超级管理员查询统一为 `systemUser=1`（保留 `parent=sys` 回退兼容旧数据），避免历史数据下静默失败（[Gitee issues IJNJZJ](https://gitee.com/dromara/Jpom/issues/IJNZJZ)）。
15. 【agent】优化 远程下载文件保存为 URL 原始文件名（此前保存为随机文件名），Java/Go 插件端行为一致。
16. 【server】修复 SSH 文件管理新建文件/文件夹（`new_file_folder.json`）的命令注入风险：创建动作改为 SFTP 调用（`ChannelSftp.put`/`mkdir`），不再把文件名/路径拼接进远程 shell 命令；文件名同时校验：不能包含 `/`、`\` 与 CR/LF/NUL，且不能为 `.`、`..`。
17. 【mcp】修复 jpom-mcp-server 0.1.0 的 CLI bin 缺少 shebang 导致 `npx jpom-mcp-server` 无法执行的问题（0.1.1 已发布，0.1.0 已在 npm 标记废弃，请升级到 0.1.1+）。
18. 【web-vue】修复 项目列表初始 loading 导致首次加载被防重入守卫跳过的问题。

### ⚠️ 升级说明

1. **安全修复（建议所有实例升级）**：本版包含文件中心下载接口 SQL 注入与越权、工作空间隔离过滤失效、权限拦截器 fail-closed、WebSocket 鉴权降级与日志路径穿越、数据库异常回显、SSH 文件管理命令注入等多处安全修复；升级后如遇到权限/数据范围变化，请按下述条目核对。
2. **权限收紧（需要管理员确认）**：证书管理 → 证书导出：需要 `DOWNLOAD`（下载）权限；节点项目文件备份：下载需要 `DOWNLOAD`，删除需要 `DEL`，创建/恢复备份需要 `EDIT`。此前仅有登录/节点数据权限即可访问，升级后如提示“没有对应管理权限”，请到【用户管理 → 权限组】为相关用户的工作空间勾选对应权限；超级管理员不受影响。
3. **列表数据范围恢复**：项目列表、节点脚本列表、文件中心、静态文件存储、证书、仓库、脚本列表/执行记录、环境变量等“全局/工作空间共享”列表恢复为仅展示**当前工作空间 + 全局（GLOBAL）**数据；此前因工作空间过滤条件失效会显示其他工作空间数据（本次为安全修复，非故障）。
4. **触发器 token 格式校验**：文件下载、构建/脚本/SSH/项目/环境变量等触发器 token 仅接受**字母数字 6~128 位**；标准 32 位十六进制（当前版本）和历史 10 位字母数字 token 兼容。若仍在使用更早期非标准格式 token 且升级后提示无效，请重置该触发器 token。
5. **文件中心下载接口参数语义**：`sort` 仅接受文件记录的真实字段（如 `createTimeMillis:desc`），非法字段会被忽略；`filter_*` 仅接受真实字段，非法字段/非法值会被忽略（不再返回 500）；按别名下载时按“别名 + token”精确匹配，同一别名对应多个文件时以 token 实际绑定的记录为准。非法/无权限 token 会提前返回“token 错误或已失效”。
6. **WebSocket 鉴权与日志安全收紧**：
   - WebSocket 改用登录会话（HttpOnly Cookie）认证，不再支持在 URL 中传 `userId=密码摘要`；前端已同步适配，升级后建议刷新页面；自定义 WebSocket 客户端需先登录或调用任意接口获取会话 Cookie，并按与页面同源的 `Origin` 连接，或改用 `Authorization`（JWT）/`JPOM-USER-TOKEN`（长期 token）请求头认证；
   - WebSocket 同样受 IP 访问限制；禁用账号无法建立新的 WebSocket 连接（已建立的连接不会立即断开，重连时校验）；
   - 系统日志、插件端日志、项目日志的 WebSocket 日志文件名限制在日志/项目目录内，防止路径穿越与符号链接逃逸；自定义日志文件不在默认日志/项目目录时可能无法通过 WebSocket 实时查看；
   - 反向代理需保留 `Host`（或设置 `X-Forwarded-Host`）并允许 WebSocket Upgrade，否则同源校验可能拒绝连接（浏览器直连/常规 Nginx 反代无需额外配置）。
7. **导出与空间过滤范围变化（需要管理员确认）**：【节点&项目 → 项目列表】导出、【在线构建 → 仓库信息】导出仅导出**当前工作空间 + GLOBAL** 数据；仓库分组下拉、SSH 终端执行日志列表按当前工作空间过滤（系统管理员同样受当前空间约束）；节点数据权限校验在服务端缓存未同步/数据不存在时由“放行”改为“拒绝”（fail-closed），刚创建或同步数据后立即操作如提示无对应权限，请稍后重试或刷新页面；非时间字段带 `[0]`/`[1]` 的过滤参数将被忽略（不再返回 500）。
8. **数据库异常提示变化**：数据库类异常统一返回通用错误提示，不再在接口响应中展示 SQL/列名/表名等细节；排查时请查看服务端日志（完整堆栈仍会记录）。正常业务/参数/权限异常提示不变。
9. **严格构建语义变化**：开启【严格构建】后，sh 构建脚本会在环境模板之后、用户命令之前注入 `set -e`（bash 同时 `set -o pipefail`），中间命令或管道中任一命令失败会立即中断，不再继续执行后续命令；依赖“某条命令失败后继续执行”的严格构建脚本，请在脚本开头显式 `set +e` 自行管理；非严格构建与 Windows 批处理不受影响。
10. **Gitea/Gogs GET webhook 请求头上限**：新安装包默认 `server.max-http-header-size: 65536`（64KB）。已安装实例的外部配置文件 `conf/application.yml` 不会随升级自动覆盖，如仍遇到 Gitea/Gogs GET webhook 400，请在该文件 `server:` 下增加 `max-http-header-size: 65536`（或在【系统管理 → 外部配置文件】中重置为默认配置后按需调整），再重启服务端。
11. **列表自动刷新默认值变化**：逻辑节点、项目列表、分发列表的自动刷新默认关闭（此前默认开启），仍可在页面右上角手动开启，并按“用户+表格”持久化在浏览器本地；项目列表/分发列表刷新间隔调整为 30 秒，浏览器标签页不可见时暂停自动刷新。此前已手动开启自动刷新的用户不受影响（本地配置优先）。
12. **Go 插件端（可选新组件）**：安装包与在线升级包按平台区分（linux/darwin 的 amd64、arm64，windows-amd64），升级容器必须与节点平台一致；Windows 请使用包内 `AgentGo.bat`，服务托管只保留一种方式（nssm/sc 或手工启动）。`JPOM_SERVICE` 与 Java 的 `-D` 启动参数对 Go 插件端无效；AES 密钥请用环境变量 `JPOM_ENCRYPT_AES_KEY`（与服务端一致）。
13. **发布包格式变化**：server/agent 安装包默认 tar.gz；旧版本（≤ 2.11.13.1）在线升级依赖过渡窗口内的 zip（`legacy_zip` 关闭后仅产 tar.gz）。不再提供合并包 `jpom-<version>.tar.gz`，请分别下载 server/agent 安装包。
14. **Go 升级容器兼容别名下线**：不再生成 `agent-go-<version>-upgrade.jar`（2.11.13.2-beta 升级说明第 4 条所述 linux-amd64 手工上传别名失效），5 平台容器 `agent-go-<version>-upgrade-<os>-<arch>.jar` 已覆盖全部平台；旧版 Server 手工上传请直接选择与节点平台一致的容器。
15. **SSH 文件管理名称校验**：新建文件/文件夹名称不能包含 `/`、`\`、CR/LF/NUL，且不能是 `.` 或 `..`（含点号的普通名称如 `.hidden`、`...` 仍可创建）；包含 `;`、`|`、`&`、`$()` 等字符的名称会按普通文件名创建，不再被 shell 解释。正常的文件创建、上传、重命名不受影响。
16. **Java 插件端远程下载文件名变化**：远程下载的文件现在按 URL 原始文件名保存（此前为随机文件名）；如同名文件已存在会使用随机名回退。
17. **jpom-mcp-server 为 npm 独立发版**：不随 Jpom 安装包分发，通过 `npx -y jpom-mcp-server` 使用；0.1.0 用户请升级到 0.1.1+。
18. **无数据库表结构/字段变更**，无需手工迁移；升级前仍建议按惯例备份 `data`/`conf`。

------

## 2.11.13-release (2026-11-07)

### 🐣 新增功能

1. 【server】新增 数据库支持使用达梦数据库（感谢[@wxyShine](https://gitee.com/wxyShine) ）
2. 【server】新增 FTP 管理，文件查看和构建发布方式新增 FTP 支持
3. 【server】新增 差异构建支持配置监听路径、排除路径（Ant 风格通配），仅当变更文件匹配规则时才触发构建（感谢@凉拌西瓜 [Gitee pr 295](https://gitee.com/dromara/Jpom/pulls/295) ）
4. 【server】新增 项目文件列表支持分页展示，可切换每页条数（感谢@Justubborn [Gitee pr 294](https://gitee.com/dromara/Jpom/pulls/294) ）
5. 【server】新增 容器构建 java 插件支持 JDK 21、25（#114）
6. 【server】新增 仓库导入支持 GitLab 私人令牌方式，可直接使用 token 拉取项目（[Gitee issues I9AZSS](https://gitee.com/dromara/Jpom/issues/I9AZSS)）

### 🐞 解决BUG、优化功能

1. 【server】优化 数据库表支持配置前缀 `jpom.db.table-prefix` （感谢@ccx2480）
2. 【server】修复 终端输入命令，按Backspace 会退出终端（感谢[@dgs](https://gitee.com/dgs0924) [Gitee issues ICA57K](https://gitee.com/dromara/Jpom/issues/ICA57K) ）
3. 【server】优化 脚本日志和 SSH 命令日志支持批量删除（感谢[@lin_yeqi](https://gitee.com/lin_yeqi) [Gitee issues IBIM6W](https://gitee.com/dromara/Jpom/issues/IBIM6W) ）
4. 【server】修复 表格自定义列在部分字段不生效情况
5. 【server】优化 构建发布方式中 Docker 镜像支持配置网络模式（感谢@酱总）
6. 【server】修复 跨工作空间越权访问问题：Docker、SSH 命令、构建仓库、SSH/FTP 文件、监控、节点项目与节点分发等接口未校验资产所属工作空间（#115 #119 #120，CVE-2026-91993、CVE-2026-111605）
7. 【server】修复 用户身份校验（checkUser）将入参解析为查询条件，可能被利用匹配任意用户的越权风险（#121，CVE-2026-120201）
8. 【server】修复 系统初始化接口缺少用户名、密码参数校验，可能被绕过初始化的问题
9. 【server】修复 数据库查询条件注入风险：主键条件以及分页过滤、排序字段统一使用占位符绑定和字段名白名单校验
10. 【all】升级 Tomcat 9.0.123、JGit、BouncyCastle、commons-lang3 等依赖，修复已知安全漏洞（#118；#116 已评估为不受影响）
11. 【all】优化 下载中心域名由 `d.jpom.download` 切换为 `d2.jpom.download`
12. 【server】优化 节点监控异常通知内容不再包含完整异常堆栈，仅保留错误信息，减少正式环境无效日志（感谢@Robot [Gitee pr 293](https://gitee.com/dromara/Jpom/pulls/293) ）
13. 【server】修复 JWT 签名密钥未配置时回退到源码公开固定值的问题：现在首次启动自动生成随机密钥并持久化到 `<data>/.jwt-key`（权限 600），空白配置也视为未配置；建议显式配置至少 32 位随机 `jpom.user.token-jwt-key`
14. 【server】修复 客户端可通过伪造 `X-Forwarded-For` / `X-Real-IP` 绕过 IP 白名单和登录 IP 失败锁定的问题：新增可信代理配置 `jpom.web.trusted-proxies`（默认仅信任本机回环），统一 IP 解析并在存在 IPv4 白名单时拒绝非 IPv4 客户端
15. 【agent】修复 Agent 未配置授权密码时把自动生成的明文密码写入日志的问题：日志不再输出密码，`data/agent_authorize.json` 权限收紧为 600
16. 【server】修复 `/tools/net-ping`、`/tools/net-telnet`、`/tools/ip-list` 缺少功能权限、任意登录用户可做服务端网络探测和网卡信息读取的问题：现在要求系统管理员权限，并限制端口/超时、增加操作日志；普通用户仍可使用 Cron 工具
17. 【server】修复 登录验证码可被空串绕过、账号不存在与密码错误返回码不同导致账号枚举的问题：验证码校验前移并改为一次性、5 分钟有效，账号不存在与密码错误统一返回 501
18. 【all】升级 fastjson2 及 fastjson1 兼容包到 2.0.66，修复 fastjson2 AutoType 哈希碰撞绕过导致的远程代码执行风险（影响 fastjson2 ≤2.0.62，QVD-2026-45876；openapi 批量接口在鉴权前会解析请求体）
19. 【all】修复 后端参数校验失败时直接返回 i18n key 未翻译的问题（例如节点注册接口 `workspaceId` 为空时会提示 `i18n.workspace_id_required.c967`），现在按请求语言返回提示文案
20. 【all】优化 补全后端 i18n 遗漏：构建差异检查、JWT 密钥、可信代理、数据库初始化/备份/导入、达梦列 SQL 长度、节点注册错误等 31 处提示与日志支持多语言（新增/补登记 19 个 key，同步 4 种语言），并修正登录验证码提示 key 未登记 words.json、后缀不符合规范的问题
21. 【all】修复 管理脚本通过 `sh xxx.sh` 调用时报语法错误的问题，脚本自动切换到 bash 执行（[Gitee issues IC20RL](https://gitee.com/dromara/Jpom/issues/IC20RL) ）
22. 【server】修复 终端在空命令行按退格、方向键等按键时数组越界的问题（#109）
23. 【server】优化 容器构建 runsOn 镜像构建失败时输出明确错误并中断构建，避免后续流程只报 `404 No such image`（#103）
24. 【server】修复 构建产物目录配置为绝对路径时构建列表接口 500 的问题（[Gitee issues IA6VM8](https://gitee.com/dromara/Jpom/issues/IA6VM8) ）
25. 【server】优化 构建记录仓库提交说明字段长度加宽至 1000，避免较长提交信息写入失败（[Gitee issues ID35HQ](https://gitee.com/dromara/Jpom/issues/ID35HQ) ）
26. 【server】修复 构建配置别名缺少规则校验提示的问题（[Gitee issues IBI5AF](https://gitee.com/dromara/Jpom/issues/IBI5AF) ）
27. 【server】修复 权限组工作空间穿梭窗勾选计数错误的问题（[Gitee issues IBHK0I](https://gitee.com/dromara/Jpom/issues/IBHK0I) ）
28. 【web-vue】修复 项目列表在无节点项目引导态整页加载（F5）时控制台空指针报错（countDownChange）的问题

### ⚠️ 升级说明

1. 未配置 `jpom.user.token-jwt-key` 的部署升级后会自动生成 `<data>/.jwt-key`，旧登录 token 将失效，用户需要重新登录；集群部署请为所有节点显式配置相同的 key。
2. 反向代理不在本机时，请将代理地址配置到 `jpom.web.trusted-proxies`，否则 IP 白名单和登录 IP 锁定将看到代理 IP（这是安全收紧，不是故障）。
3. `/tools/net-ping`、`/tools/net-telnet`、`/tools/ip-list` 现在仅系统管理员可访问，普通用户菜单会隐藏；验证码失败或过期后需要重新获取。

------

## 2.11.12-release (2025-05-06)

### 🐣 新增功能

1. 【server】新增 远程安装时的授权码支持（感谢@奇奇）
2. 【server】修复 SSH控制台输入Control + R后无法记录日志的问题
3. 【server】优化 容器构建镜像新增 [毫秒镜像](https://1ms.run/) 临时仓库
4. 【all】优化 修改 tomcat版本到9.0.99安全版本 （感谢@[龙猫](https://gitee.com/woyeshimao) [Gitee pr 292](https://gitee.com/dromara/Jpom/pulls/292)）
5. 【server】新增 服务端在线升级页面支持配置下载授权码，方便国内用户使用全速 CDN
6. 【server】新增 支持使用 TOPIAM 企业数字身份管控平台登录（oauth2）

### 🐞 解决BUG、优化功能

1. 【server】优化 构建页面保存按钮使用 loading （感谢[@hhh](https://gitee.com/who9264) [Gitee issues IBD8WF](https://gitee.com/dromara/Jpom/issues/IBD8WF) ）
2. 【server】优化 SSH 文件列表支持跟随目录排序
3. 【server】优化 用户操作日志记录表中用户 id 长度不够照成登录失败问题（感谢[@Halo](https://gitee.com/halo-lmf) [Gitee issues IBFNKE](https://gitee.com/dromara/Jpom/issues/IBFNKE) ）
4. 【agent】优化 DSL 项目备份支持配置开启或者关闭差异备份（默认使用差异备份：仅备份变动过的文件）（感谢[@ercats](https://gitee.com/ercats) [Gitee issues IBF73J](https://gitee.com/dromara/Jpom/issues/IBF73J) ）
5. 【server】优化 构建 webhook 新增 git 的提交id和提交信息参数（感谢[@皮儿卡啦没有丘](https://gitee.com/Aimeia) [Gitee issues IBDEU0](https://gitee.com/dromara/Jpom/issues/IBDEU0) ）
6. 【server】优化 文件中心发布文件支持保存为模板方便后续使用（感谢[@lin_yeqi](https://gitee.com/lin_yeqi) [Gitee issues IB2FRF](https://gitee.com/dromara/Jpom/issues/IB2FRF) ）
7. 【all】升级 hutool 版本
8. 【server】修复 ssh文件管理显示错位（感谢[@lin_yeqi](https://gitee.com/lin_yeqi) [Gitee issues IB98AU](https://gitee.com/dromara/Jpom/issues/IB98AU) ）

------

## 2.11.11-release (2024-12-02)

### 🐞 解决BUG、优化功能

1. 【server】升级 docker-java 版本到 3.4.0
2. 【server】优化 数据库备份支持外部调用触发器来实现自定义备份周期（感谢@刘志远）
3. 【server】优化 SSH、项目 文件管理树加载 loading 避免网络卡顿影响树渲染错误（感谢@Bo）
4. 【server】优化 SSH、项目 文件管理树支持横向滚动条
5. 【server】优化 构建记录存储最后 commitId commitMsg 信息（感谢@program）
6. 【server】优化 引用脚本库时出现 ${xxxx} 出现引用失败：No group with name {xxxx} （感谢[@foot_print](https://gitee.com/zhangyf35) [Gitee issues IAW413](https://gitee.com/dromara/Jpom/issues/IAW413) ）
7. 【server】优化 构建环境变量自动识别系统变量密文相关关键词：pwd、pass、password、token 为隐私变量（感谢[@lin_yeqi](https://gitee.com/lin_yeqi) [Gitee issues IB34L9](https://gitee.com/dromara/Jpom/issues/IB34L9) ）
8. 【agent】优化 项目状态触发器 result 参数返回 json 类型，DSL 项目重启成功返回 pid（感谢@新）
9. 【server】优化 日志查看器中行号增加无法选中样式（感谢[@ning](https://gitee.com/mrning001) [Gitee pr 284](https://gitee.com/dromara/Jpom/pulls/284) ）
10. 【server】修复 容器构建自定义插件，环境变量不匹配问题（感谢[@杨晓龙](https://gitee.com/pubresyang) [Gitee pr 285](https://gitee.com/dromara/Jpom/pulls/285) ）
11. 【agent】优化 项目日志文件编码格式支持独立配置（感谢[@不渡](https://gitee.com/zhangjxing) [Gitee issues IB3DCP](https://gitee.com/dromara/Jpom/issues/IB3DCP) ）
12. 【all】优化 使用默认语言时增加判断所在时区来识别中文环境
13. 【all】升级 fastjson 依赖版本

------

## 2.11.10-release (2024-09-19)

### 🐣 新增功能

1. 【server】新增 项目监控新增沉默时间配置，避免报警后不再触发报警

### 🐞 解决BUG、优化功能

1. 【all】修复 多会话使用文件跟踪器可能出现多个线程未关闭问题（感谢[@沐剑屏](https://gitee.com/MuJianPing) [Gitee issues IAI0I1](https://gitee.com/dromara/Jpom/issues/IAI0I1) ）
2. 【all】修复 windows 管理脚本在 JDK 1.8 无法正常启动（感谢@流浪的墨染青衫、@LL）
3. 【server】修复 多个工作空间分组后子工作空间层级异常造成不能正常使用
4. 【server】修复 监控日志标题字段长度太短在英语模式下字段异常（感谢@Deer）
5. 【server】优化 监控新增使用语言来实现通知消息国际化
6. 【server】修复 git仓库账号/密码包含特殊符号导致系统Git工具无法成功认证的问题（感谢@🇩）
7. 【server】修复 SSH 分片上传极大概率上传失败问题（感谢@勤思·、@张飞鸿）
8. 【all】升级 hutool、logback、tomcat 版本
9. 【server】优化 时长格式化工具支持 i18n 国际化
10. 【server】修复 终端日志处理字节'7'导致的日志补全记录不全 （感谢@[adao](https://github.com/YazaiHu) [Github issues 91](https://github.com/dromara/Jpom/issues/91) ）
11. 【server】升级 spring 包到 5.3.39 修复漏洞 CVE-2024-38808，CVE-2024-38809（感谢@[龙猫](https://gitee.com/woyeshimao)）[Gitee Pr 281](https://gitee.com/dromara/Jpom/pulls/281)
12. 【server】优化 构建 webhook 携带工作空间和集群id参数（workspaceId、clusterInfoId、workspaceName）（感谢@🦁子）
13. 【server】修复 构建命令引用脚本时相关脚本引用脚本库未生效问题（感谢@木迷榖）
14. 【server】优化 构建命令、本地发布命令支持直接引起脚本库（`G@("xx")` xx 为脚本标记）
15. 【server】修复 构建时日志记录器异常关闭未提示并且构建状态未修改（感谢@陈晨🍊）
16. 【server】优化 构建日志弹窗支持查看可用环境变量
17. 【server】优化 构建支持查看可用环境变量（感谢[@慌i](https://gitee.com/L_FaN) [Gitee issues IALAUW](https://gitee.com/dromara/Jpom/issues/IALAUW) ）
18. 【server】升级 mysql 驱动版本到 8.2.0
19. 【server】优化 ssh docker 独立配置是否需要 sudo 执行
20. 【server】修复 ssh docker 选型固定只有最新 10 条调整为搜索下拉（@山上雪）

------

## 2.11.9-release (2024-08-02)

### 🐞 解决BUG、优化功能

1. 【server】修复 静态文件扫描到空时更新数据库异常（感谢[@blackcat](https://gitee.com/kylin_lawliet) [Gitee issues IA6UO0](https://gitee.com/dromara/Jpom/issues/IA6UO0) ）
2. 【server】修复 SSH命令行操作日志支持更全展示（感谢[@beens](https://gitee.com/beens) [Gitee issues IA6P3J](https://gitee.com/dromara/Jpom/issues/IA6P3J) ）
3. 【all】优化 升级 hutool、oshi、mwiede-jsch、fastjson2 版本
4. 【server】修复 非管理员用户无法使用脚本库数据（感谢[@丁炳坤](https://gitee.com/dbk12138) [Gitee issues IA8ZKP](https://gitee.com/dromara/Jpom/issues/IA8ZKP) ）
5. 【server】修复 构建编辑页面未输入构建命令提示错误（感谢[@yt](https://gitee.com/a1127583020) [Gitee issues IAAI8D](https://gitee.com/dromara/Jpom/issues/IAAI8D) ）
6. 【server】优化 构建容器镜像支持推送到远程仓库后自动删除本地镜像（感谢 [@爱琳琳真是太好了](https://gitee.com/qiqi513_admin) [Gitee issues IA6UBO](https://gitee.com/dromara/Jpom/issues/IA6UBO) ）
7. 【server】修复 淘汰 javax.security.cert.X509Certificate（感谢[@Jie](https://github.com/index-jie) [Github issues 84](https://github.com/dromara/Jpom/issues/86) ）
8. 【all】优化 启动控制台日志完善 i18n
9. 【server】修复 证书删除后弹窗未正常关闭
10. 【server】优化 登录验证码去除易混淆字母（oO0、lL1、q9Q、pP）
11. 【server】修复 批量构建引起环境变量丢失问题（感谢@[xieliangza](https://github.com/xieliangza) [Github issues 88](https://github.com/dromara/Jpom/issues/88) ）
12. 【all】优化 解析 HTTP `Accept-Language` 请求头支持多语言最高优先级
13. 【server】修复 页面未刷新情况下打开弹窗次数过多不能提示窗口层级太低（感谢[@lin_yeqi](https://gitee.com/lin_yeqi) [Gitee issues IAEBUZ](https://gitee.com/dromara/Jpom/issues/IAEBUZ) ）
14. 【server】优化 分发日志显示关联数据信息（感谢[@pumpkinor](https://gitee.com/pumpkinor) [Gitee issues IAF7IV](https://gitee.com/dromara/Jpom/issues/IAF7IV) ）
15. 【server】优化 分发文件使用文件中心或者静态文件上传至节点使用实际文件名（感谢[@pumpkinor](https://gitee.com/pumpkinor) [Gitee issues IAF7GD](https://gitee.com/dromara/Jpom/issues/IAF7GD) ）
16. 【server】优化 SSH 文件管理支持浏览器分片上传（感谢[@超人那个超i](https://gitee.com/chao_a) [Gitee issues IAD9W4](https://gitee.com/dromara/Jpom/issues/IAD9W4) ）
17. 【all】优化 管理脚本判断 JDK9+ 自动添加解除限制反射参数：--add-opens=xxxx
18. 【server】优化 更多组件的页面层级问题，避免层级错乱无法正常使用页面相关功能
19. 【server】修复 容器构建 DSL 配置示例错乱

------

## 2.11.8-release (2024-06-20)

### 🐞 解决BUG、优化功能

1. 【server】修复 操作确认交互弹窗层级过低无法正常显示使用（感谢@ccx2480）

------

## 2.11.7-release (2024-06-19)

### 🐣 新增功能

1. 【agent】新增 项目文件支持快捷复制到当前文件夹
2. 【agent】新增 项目文件夹支持快捷压缩（感谢[@yiziyu](https://gitee.com/yiziyu) [Gitee issues I9737L](https://gitee.com/dromara/Jpom/issues/I9737L) ）
3. 【agent】新增 全局脚本库（DSL 项目可引用）
4. 【all】新增 支持 i18n 语言国际化：简体中文、英语、繁體中文（中國香港）、繁體中文（中國臺灣）
5. 【server】新增 服务端脚本、SSH 脚本支持引用全局脚本库（`G@("xx")` xx 为脚本标记）
6. 【agent】新增 节点脚本支持引用全局脚本库（`G@("xx")` xx 为脚本标记）

### 🐞 解决BUG、优化功能

1. 【server】优化 部分参数、环境变量配置交互优化取消文本输入框采用标签模式（感谢@湘江夜色）
2. 【server】修复 部分页面中文描述未正常显示
3. 【server】优化 文件发布支持选择脚本模板（感谢[@linCodeTest](https://gitee.com/linWorld) [Gitee issues I9P0EU](https://gitee.com/dromara/Jpom/issues/I9P0EU) ）
4. 【server】优化 升级 postgresql 版本（感谢@ʟᴊx💎💎）
5. 【server】修复 机器相关授权配置文件后缀输入框未正常显示（@感谢@ccx2480）
6. 【server】修复 没有端口的容器重建页面异常（感谢@冰淇淋还是冰激凌）
7. 【server】优化 ssh 管理独立 tab 页面使用默认的字符串排序
8. 【server】修复 服务端脚本无法执行、参数值描述不对应（感谢@冰淇淋还是冰激凌）
9. 【server】修复 gogs 仓库令牌导入异常（感谢@张飞鸿）
10. 【server】修复 自定义仓库令牌导入后页面异常（感谢@张飞鸿）
11. 【agent】修复 不同工作空间下同一个机器节点相同的项目ID的项目数据被覆盖（感谢@小朱）
12. 【agent】优化 DSL 项目支持引用脚本库中的脚本（G@xxxx）xxxx 为脚本标记
13. 【all】优化 新增系统语言配置 `jpom.system.lang`
14. 【server】优化 前端紧凑模式在浅色模式下也生效

### ⚠️ 注意

- 前端国际化翻译程度：98%
- 后端已翻译语言可以度：95%（部分异步执行日志等目前未支持）

后端日志国际化需要新增或者修改 `jpom.system.lang` 配置项

### 🤝致谢

感谢 [@a20070322](https://gitee.com/a20070322) / Controllers 大佬贡献 Jpom 前端 i18n 工具。

------

## 2.11.6-release (2024-05-30)

### 🐣 新增功能

1. 【all】新增 自由脚本方便调试机器节点
2. 【agent】新增 项目支持配置禁止扫描目录避免大目录页面超时（感谢@我）

### 🐞 解决BUG、优化功能

1. 【server】修复 资产管理 SSH 配置禁用命令无法回显（感谢@zhangw）
2. 【server】修复 资产管理 SSH 未配置授权目录时 NPE （感谢[@Anley](https://gitee.com/MrAnley) [Gitee issues I9J17G](https://gitee.com/dromara/Jpom/issues/I9J17G) ）
3. 【agent】优化 监控机器网络流程支持配置排除网卡或者仅统计对应的网卡
4. 【server】修复 退出登录时页面会提示需要登录相关信息
5. 【server】优化 页面检测新版本判断是否加入 beta
6. 【agent】优化 添加数据记录修改人（感谢[@陈旭](https://gitee.com/chenxu8989) [Gitee issues I9JSY7](https://gitee.com/dromara/Jpom/issues/I9JSY7) ）
7. 【server】优化 插件端注册到服务端，网络测试支持 ping + telnet （感谢@泊凉青川）
8. 【server】优化 自动续签采用无感模式（感谢@湘江夜色）
9. 【server】优化 容器构建执行配置自定义 host 参数（感谢@冰淇淋还是冰激凌）
10. 【all】升级 tomcat、yaml 版本（感谢@佳驰）
11. 【all】升级 bcprov-jdk18on 版本

------

## 2.11.5-release (2024-04-23)

### 🐣 新增功能

1. 【server】新增 Oauth2 新增【飞书账号】、【自建 Gitlab】登录（感谢[@鸡皮蒜毛与鸡毛蒜皮](https://gitee.com/cuia) [Gitee issues I9ELGS](https://gitee.com/dromara/Jpom/issues/I9ELGS) ）
2. 【server】新增 Oauth2 新增企业微信登录
3. 【server】新增 发布系统公告

### 🐞 解决BUG、优化功能

1. 【server】优化 oauth2 第三方平台登录解析用户名将依次尝试：平台用户名、邮箱、uuid
2. 【server】修复 无法查询到分组信息（页面下拉框）（感谢[@Robot](https://gitee.com/robot1937) [Gitee issues I9FN9U](https://gitee.com/dromara/Jpom/issues/I9FN9U) ）
3. 【all】升级 hutool 版本
4. 【server】修复 修复孤独数据描述错别字（感谢[@cuiyongsheng](https://github.com/Cuiys1458) [Github issues 77](https://github.com/dromara/Jpom/issues/77) ）
5. 【server】修复 前端地址栏输入二级路径 404 页面卡死问题
6. 【server】优化 Git 仓库地址不正确相关提示更准确（感谢@易自玉）
7. 【server】升级 前端组件版本
8. 【all】优化 管理脚本删除 `-XX:-UseBiasedLocking` 使其能在高版本 jdk 运行
9. 【server】修复 构建列表卡片模式按钮文字错乱
10. 【server】修复 项目列表和逻辑节点卡片视图冲突
11. 【server】修复 docker管理新增docker选择证书界面权重异常 （感谢[@伤感的风铃草](https://gitee.com/bwy-flc) [Gitee issues I9GYVA](https://gitee.com/dromara/Jpom/issues/I9GYVA) ）
12. 【server】修复 系统管理中用户管理中登录日志无法筛选
13. 【server】优化 用户登录记录操作日志（保证操作监控能记录）
14. 【server】修复 系统管理中用户登录日志无法分页
15. 【server】优化 Oauth2 支持配置创建账号配置权限组
16. 【server】修复 文件发布权限为执行权限、文件发布记录删除无记录日志 （感谢@蓝枫）
17. 【server】修复 资产管理 SSH 配置禁用命令无法回显（感谢@zhangw）

------

## 2.11.4 (2024-04-07)

### 🐣 新增功能

1. 【server】新增 数据库支持 *postgresql* （感谢[@王先生](https://gitee.com/whz_gmg1)）[Gitee Pr 223](https://gitee.com/dromara/Jpom/pulls/223)
2. 【server】新增 数据库支持 *mariadb*
3. 【server】新增 Oauth2 新增钉钉扫码登录

### 🐞 解决BUG、优化功能

1. 【all】优化 新增 `jpom.system.command-use-sudo` 配置属性控制是否使用 sudo 执行部分系统命令
2. 【server】优化 前端页面 keep-alive 可能导致的内存泄漏问题（感谢[@a20070322](https://gitee.com/a20070322) [Gitee issues I9510M](https://gitee.com/dromara/Jpom/issues/I9510M) ）
3. 【server】修复 部分弹窗不生效问题（感谢[@a20070322](https://gitee.com/a20070322)  [Gitee Pr 215](https://gitee.com/dromara/Jpom/pulls/215) ）
4. 【server】优化 前端 ES lint 配置规范前端代码（感谢[@a20070322](https://gitee.com/a20070322) [Gitee Pr 214](https://gitee.com/dromara/Jpom/pulls/214) / [Gitee Pr 215](https://gitee.com/dromara/Jpom/pulls/215) / [Gitee Pr 217](https://gitee.com/dromara/Jpom/pulls/217) ）
5. 【server】修复 docker 控制台网络选项卡页面空白（感谢@破冰）
6. 【server】修复 节点历史监控统计图表时间查询不生效（感谢@九問）
7. 【server】优化 SSH 脚本触发器支持传入参数当环境变量（感谢@小朱）
8. 【server】修复 h2迁移其它数据库时部分数据丢失（感谢[@王先生](https://gitee.com/whz_gmg1)）[Gitee issues I9977K](https://gitee.com/dromara/Jpom/issues/I9977K)
9. 【server】优化 逐步引入新版表格（构建、项目、节点、资产机器）（感谢[@a20070322](https://gitee.com/a20070322) [Gitee Pr 218](https://gitee.com/dromara/Jpom/pulls/218) / [Gitee Pr 220](https://gitee.com/dromara/Jpom/pulls/220) / [Gitee Pr 222](https://gitee.com/dromara/Jpom/pulls/222) ）
10. 【server】优化 工作空间概括构建日志支持快速查看详情（感谢@Roger.cao）
11. 【server】修复 无法查询到分组信息（页面下拉框）（感谢@猫猫向钱跑）
12. 【server】修复 【项目文件管理远程下载】、【镜像创建容器】确认按钮无法使用（感谢@猫猫向钱跑）
13. 【server】修改 资产管理机器管理删除按钮无法正常使用（感谢@🇩）
14. 【server】修复 SSH 面板文件管理无法正常切换（感谢@勤思·）
15. 【server】优化 部分页面在火狐浏览器无法正常打开（感谢[@sparkarvin](https://gitee.com/arvinlovegood_admin) [Gitee issues I96IOA](https://gitee.com/dromara/Jpom/issues/I96IOA) ）
    （感谢[@a20070322](https://gitee.com/a20070322) [Gitee Pr 221](https://gitee.com/dromara/Jpom/pulls/221)  ）
16. 【agent】优化 DSL 项目支持配置在特定目录执行脚本（run.execPath）
17. 【agent】优化 管理脚本 -Xss 默认值修改为 512k（感谢@Again... ）
18. 【server】优化 管理脚本 -Xss 默认值修改为 1024k（感谢@Again... ）
19. 【server】优化 声明使用开源软件列表、增加本软件开源协议声明

------

## 2.11.3 (2024-03-01)

### 🐞 解决BUG、优化功能

1. 【agent】修复 修改项目日志路径如果文件夹不存在报错（感谢@长弘）
2. 【server】修复 节点机器日志无法下载（感谢@Again...）
3. 【agent】升级 oshi 版本
4. 【server】升级 mwiede、apache-sshd 版本（感谢@*斌）
5. 【server】优化 项目列表 file 类型正常排序（不再排序到最后）（感谢[@pal865](https://gitee.com/pal865) [Gitee issues I8XU32](https://gitee.com/dromara/Jpom/issues/I8XU32) ）
6. 【all】修复 windows 环境保存配置并重启失败（感谢[@Robot](https://gitee.com/robot1937) [Gitee issues I8Y01T](https://gitee.com/dromara/Jpom/issues/I8Y01T) ）
7. 【server】修复 新版本页面部分分页切换失效（构建详情、资产机器、逻辑节点）（感谢@zac）
8. 【server】优化 构建代码未变动流程打断触发器未传入原因（statusMsg）（感谢@烛孩）
9. 【server】修复 项目控制台日志删除弹窗未能正常关闭（感谢@%）
10. 【server】修复 脚本日志时间筛选不生效（感谢[@zhaozxc2010](https://gitee.com/zhaozxc2010) [Gitee issues I8ZNKL](https://gitee.com/dromara/Jpom/issues/I8ZNKL) ）
11. 【server】优化 页面左侧菜单固定悬浮不跟随屏幕滚动条滚动（感谢[@a20070322](https://gitee.com/a20070322) [Gitee issues I8ZOOB](https://gitee.com/dromara/Jpom/issues/I8ZOOB) / [Gitee Pr 201](https://gitee.com/dromara/Jpom/pulls/201) ）
12. 【server】优化 新增机器节点提示未选择协议（感谢[@a20070322](https://gitee.com/a20070322) [Gitee issues I8ZDZT](https://gitee.com/dromara/Jpom/issues/I8ZDZT) / [Gitee Pr 202](https://gitee.com/dromara/Jpom/pulls/202) ）
13. 【server】修复 SSH 资产硬盘信息显示错误（感谢[@a20070322](https://gitee.com/a20070322) [Gitee issues I8ZY7K](https://gitee.com/dromara/Jpom/issues/I8ZY7K) ）
14. 【server】优化 表格搜索区域小屏幕适配 （感谢[@a20070322](https://gitee.com/a20070322) [Gitee issues I8ZY0B](https://gitee.com/dromara/Jpom/issues/I8ZY0B) ）
15. 【server】优化 SSH 文件管理树操作优化 （感谢[@a20070322](https://gitee.com/a20070322) [Gitee issues I9054L](https://gitee.com/dromara/Jpom/issues/I9054L) / [Gitee issues I5DMKG](https://gitee.com/dromara/Jpom/issues/I5DMKG) ）
16. 【server】优化 整体页面顶部菜单吸顶效果（感谢[@a20070322](https://gitee.com/a20070322) [Gitee issues I907Y8](https://gitee.com/dromara/Jpom/issues/I907Y8) ）
17. 【server】优化 资产监控线程池独立管理（感谢[@singlethread](https://gitee.com/zengwei_joni) [Gitee issues I918AB](https://gitee.com/dromara/Jpom/issues/I918AB) ）
18. 【server】优化 构建回滚使用构建独立线程池
19. 【all】优化 升级 hutool 版本（主要解决版本号排序异常）（感谢 [@Tom Xin](https://gitee.com/meiMingle) [Gitee issues I8Z3TI](https://gitee.com/dromara/Jpom/issues/I8Z3TI) / [Hutool issues I8Z3VE](https://gitee.com/dromara/hutool/issues/I8Z3VE)）
20. 【all】优化 升级 fastjson 版本
21. 【server】优化 页面整体滚动条兼容高版本浏览器（感谢@Controllers）
22. 【server】优化 升级 docker-java、jgit 版本
23. 【all】优化 升级 commons-compress 版本
24. 【server】优化 新增配置节点 websocket 通讯消息大小限制（jpom.node.web-socket-message-size-limit）（感谢@长弘）
25. 【server】优化 系统文件占用空间统计周期调整为每天2次（感谢[@singlethread](https://gitee.com/zengwei_joni) [Gitee issues I9302U](https://gitee.com/dromara/Jpom/issues/I9302U) ）
26. 【server】优化 支持配置前端所有参数编码来规避部分安全规则检查（感谢[@zhaozxc2010](https://gitee.com/zhaozxc2010) [Gitee issues I8Z1VJ](https://gitee.com/dromara/Jpom/issues/I8Z1VJ) ）
27. 【server】优化 上传文件空文件提示文件路径（感谢[@SchuckBate](https://gitee.com/skBate) [Gitee issues I93FI6](https://gitee.com/dromara/Jpom/issues/I93FI6) ）
28. 【server】优化 监听日志文件消息发送失败后自动移除会话（感谢[@singlethread](https://gitee.com/zengwei_joni) [Gitee issues I93ZFX](https://gitee.com/dromara/Jpom/issues/I93ZFX) ）
29. 【server】优化 容器构建产物为文件时保存路径层级错误（感谢[@vfhky](https://github.com/vfhky)）[Github Pr 71](https://github.com/dromara/Jpom/pull/71) ）
30. 【server】优化 个性配置区内容主题支持“跟随系统”（感谢[@a20070322](https://gitee.com/a20070322) [Gitee issues I94SPA](https://gitee.com/dromara/Jpom/issues/I94SPA) ）

------

## 2.11.2 (2024-03-01)

### ⚠️ 注意

此版本是一个空版本，为了更好地兼容后续 beta 和 release 版本发布特意创建的空版本

2.11.2 版本等同于 2.11.3 版本

------

## 2.11.1 (2024-01-18)

### 🐣 新增功能

1. 【server】新增 触发器调用次数统计、触发器统一管理
2. 【server】新增 本地构建命令执行支持配置多线程方式（多线程接收输出流，避免极端情况卡死）

### 🐞 解决BUG、优化功能

1. 【server】修复 docker TLS 证书无法查看全部、证书无法编辑（新版遗漏）
2. 【server】优化 docker 资产监控支持自定义配置 cron `jpom.assets.docker.monitor-cron`
3. 【server】修复 容器终端、容器日志无法正常使用
4. 【server】修复 新版本页面多处无法正常使用相关问题（优化部分提示说明）
5. 【server】修复 静态文件名太短（100个字符）（感谢@*斌）
6. 【server】修复 还原数据库弹窗内容提示为空（感谢@伤感的风铃草🌿）
7. 【server】优化 echarts 支持跟随深色模式
8. 【server】修复 编辑节点分发服务端脚本弹窗被挡住（感谢@🇩）
9. 【server】优化 前端打包（缩减首屏加载时间）（感谢@曾梦想仗剑走天涯）
10. 【all】优化 机器状态新增：资源监控异常（资源监控异常不影响功能使用）
11. 【server】优化 取消登录页动态背景图
12. 【server】修复 节点分发文件中心、静态文件后文件自动被删除（感谢@九問）
13. 【server】优化 容器构建支持配置容器资源（HostConfig）（感谢@珂儿）
14. 【agent】修复 插件端非默认工作空间项目重启后变为孤独数据（感谢@ccx2480）
15. 【server】修复 新增节点分发项目数据为孤独数据

------

## 2.11.0 (2024-01-12)

### 🐣 新增功能

1. 【all】新增 **项目支持软链其他项目（代替项目副本）**
2. 【server】新增 **工作空间管理中新增概括总览页面、资产总览统计**
3. 【server】升级 **页面 UI 组件、VUE 版本升级到最新（支持配置浅色、深色主题、左边菜单主题）**
4. 【all】新增 **孤独数据管理（查看孤独数据、修正孤独数据）**（感谢[@陈旭](https://gitee.com/chenxu8989) [Gitee issues I8UNXZ](https://gitee.com/dromara/Jpom/issues/I8UNXZ)）
5. 【server】新增 节点分发可以指定构建历史产物发布
6. 【server】新增 节点分发可以指定文件中心发布
7. 【server】新增 DSL 项目新增 reload 事件（可以开启文件变动触发）
8. 【server】新增 静态文件授权服务端指定目录到工作空间来管理（分发）(感谢@*斌)
9. 【server】新增 节点分发可以指定静态文件发布
10. 【server】修复 没有工作空间权限时页面循环跳转（感谢[@王先生](https://gitee.com/whz_gmg1) [Gitee issues I8RR01](https://gitee.com/dromara/Jpom/issues/I8RR01)）
11. 【all】优化 授权目录判断逻辑
12. 【agent】取消 插件端授权目录关闭包含判断(`jpom.whitelist.check-starts-with`)
13. 【server】优化 触发器清理优化、删除用户主动删除关联触发器
14. 【server】优化 DSL 项目控制台支持快捷编辑节点脚本（查看流程信息）
15. 【server】修复 项目触发器无法调用

### 🐞 解决BUG、优化功能

1. 【all】下架 **全面下架项目副本功能（请使用 DSL 模式或者软链项目代替）**
2. 【all】下架 **全面节点证书管理功能（请使用工作空间证书代替）**
3. 【all】下架 **全面架节点 NGINX 管理功能（请使用 DSL 模式代替）**
4. 【server】优化 **构建编辑页面交互、编辑器样式、DSL 配置样式**
5. 【server】优化 **节点管理仅保留项目管理、脚本管理、脚本日志（其他功能迁移到机器资产管理）**
6. 【all】优化 查看插件端和服务端的系统日志 websocket 地址
7. 【server】优化 监控机器系统负载保留2位小数
8. 【server】下架 取消节点管理员权限
9. 【server】修复 文件变动触发器不生效的问题
10. 【all】优化 项目操作接口合并（4 合 1）
11. 【server】优化 配置授权目录需要使用到绝对路径
12. 【server】优化 重新同步节点项目、节点脚本缓存交互
13. 【server】优化 SSH 脚本执行模板独立（`/exec/template.sh` -> `/ssh/template.sh`）
14. 【server】优化 服务端脚本支持加载脚本模板来实现自动加载部分环境变量
15. 【all】优化 关闭 Process 方式
16. 【server】优化 支持批量删除构建信息（感谢@奇奇）
17. 【server】修复 删除项目、删除分发检查关联构建失败问题
18. 【all】优化 日志记录器提升日志记录性能
19. 【server】优化 取消/停止构建采用异常来打断子进程
20. 【server】修复 本地构建无法取消
21. 【server】修复 服务端脚本触发器、节点脚本触发器提示找不到用户（感谢@LYY）
22. 【server】修复 部分低频功能无法正常使用（项目备份文件管理等）
23. 【server】修复 部分执行异常未输出到操作日志文件中（感谢@闫淼淼）
24. 【server】优化 系统Git拉取代码时，强制云端最新代码覆盖本地代码
25. 【agent】优化 插件端 java 项目启动支持读取环境变量
26. 【agent】修复 插件端环境变量值获取异常
27. 【server】优化 本地 git 联动严格执行开关
28. 【server】修复 登录账户未跳转配置的第一个工作空间（未遵循自定义配置）
29. 【server】修复 部分操作构建环境变量丢失（保存并构建、后台构建、直接构建）
30. 【agent】优化 插件端自由脚本（分发文件脚本）大小限制调整为 5M（感谢@九問）

### ⚠️ 注意

1. 全面下架项目副本功能（请使用 DSL 模式或者软链项目代替）如果您当前使用到此功能请先手动备份相关数据
2. 升级后项目副本数据会被人工或者系统更新项目数据自动删除（请一定提前做好备份操作）
3. 全面下架节点证书管理功能（请使用工作空间证书代替）如果您当前使用到此功能请先手动备份相关数据
4. 全面下架全下架节点 NGINX 管理功能（请使用 DSL 模式代替）如果您当前使用到此功能请先手动备份相关数据

>❓ 为什么要下架上述功能：由于版本迭代已经有更好的新功能可以代替之前旧功能，并且新功能从另一种角度更方便。下架也是为了我们后续版本维护迭代更高效

------

1. 如果您配置了授权目录但是保存项目报错您可以尝试重新报错一下授权目录来自动修复授权目录配置数据
2. 项目控制台日志默认路径调整为插件端数据目录下`project-log/${projectId}/${projectId}.log`
3. 项目控制台日志备份默认路径调整为插件端数据目录下`project-log/${projectId}/back/${projectId}-xxxxxxx.log`

---------

如果您自定义过 SSH 脚本默认那么您需要重新同步一下脚本模板`/exec/template.sh` -> `/ssh/template.sh`

新版本 `/exec/template.sh` 中仅在服务端中生效（本地构建脚本、服务端脚本、本地发布脚本）

------

- 【白名单】关键词统一调整为【授权】
- 【黑名单】关键词统一调整为【禁止】
- 部分【添加】关键词统一调整为【新增】

### 🤝致谢

感谢所有参与 2.11.0 beta 版本（2.11.0.0 ~ 2.11.0.13）内测的用户。

------

## 2.10.47 (2023-12-25)

### 🐣 新增功能

1. 【server】新增 容器构建支持自定义插件（感谢[@远方](https://gitee.com/WaHaHaqqww) [Gitee issues I8PEWI](https://gitee.com/dromara/Jpom/issues/I8PEWI)）
2. 【server】新增 容器管理新增导出、导入镜像
3. 【server】新增 环境变量支持触发器获取、修改
4. 【server】优化 容器日志、集群任务日志支持下载（感谢@在时间里流浪）
5. 【all】新增 部分项目支持迁移工作空间和逻辑节点（感谢@奇奇）
6. 【server】优化 资产管理 SSH 支持配置禁用监控（避免频繁登录）`jpom.assets.ssh.disable-monitor-group-name`（感谢@Again...）
7. 【server】优化 资产管理 SSH 支持配置监控周期：`jpom.assets.ssh.monitor-cron`

### 🐞 解决BUG、优化功能

1. 【server】升级 数据库 h2 、mwiede、web axios 版本
2. 【server】修复 构建事件脚本未修改执行状态和退出码问题
3. 【server】优化 构建事件脚本支持多选（顺序执行其中有一个中断将结束执行后续脚本）（感谢@loyal）
4. 【server】优化 服务端脚本触发类型新增构建事件
5. 【agent】删除 项目副本中弃用兼容字段 `parendId`
6. 【server】优化 Docker 集群任务日志支持筛选行数、是否显示时间戳（感谢@在时间里流浪）
7. 【server】优化 项目控制台日志输出 N 人查看改为 N 个会话（@冬）
8. 【server】优化 添加超级管理员账号提醒勿使用常用账号
9. 【server】优化 逻辑节点节目取消全局 loading（感谢@小菜鸡）
10. 【server】优化 新增个性化配置全屏打开日志弹窗（构建、SSH、脚本、Docker等日志）（感谢@张飞鸿）
11. 【server】修复 项目副本无法保存（修改中不能删除副本集、请到副本集中删除）
12. 【server】优化 服务端中可以支持创建编辑项目、创建节点脚本啦！！！
13. 【server】优化 项目列表支持删除项目、自动刷新项目
14. 【server】优化 仓库支持查看关联的构建
15. 【server】修复 删除服务端脚本日志如果脚本不存在不能删除
16. 【server】优化 资产机器卡片试图部分场景未对齐问题
17. 【server】优化 部分页面在小屏兼容（资产 Docker、节点分发）
18. 【server】优化 节点脚本支持解绑（避免无非使用的服务器无非删除脚本）
19. 【server】优化 白名单配置提示 nginx、证书功能将下线
20. 【all】移除 插件端配置远程下载 host 输入框
21. 【server】优化 导入 SSH、项目 CSV 数据自动识别编码格式
22. 【server】优化 执行 SSH 脚本获取流异常：getInputStream() should be called before connect()

### ⚠️ 注意

新增容器构建自定义插件说明：

1. 到 【系统管理】->【配置管理】->【系统配置目录】 中找到 `docker/uses` 目录
2. 添加插件配置文件 `/docker/uses/java8/install.sh` 其中 `java8` 为新增的插件名
3. 注意脚本中需要自行控制插件相关依赖的文件，需要将最新的文件保持到 `/opt/${name}/` 目录下，其中 ${name} 为插件名
4. 辅助说明1：插件支持自定义环境变量
5. 辅助说明2：自定义环境变量中需要引用插件目录请使用 `${JPOM_PLUGIN_PATH}`
6. 系统默认集成了：`java`、`maven`、`node`、`go`、`python3`、`gradle`、`cache` 默认插件有依赖版本检查如果您的网络不通建议自行创建插件来规避默认检查

------

## 2.10.46 (2023-12-18)

### 🐞 解决BUG、优化功能

1. 【server】修复 容器构建下载产物未关闭文件流占用句柄问题（感谢@在时间里流浪）
2. 【all】优化 ConcurrentHashMap 修改为线程安全的 hutoll[SafeConcurrentHashMap]（感谢@在时间里流浪）
3. 【all】升级 mwiede.jsch、oshi、fastjson、hutool、spring-boot、docker-java
4. 【server】优化 SSH 脚本在部分场景阻塞卡死（ChannelType.EXEC 不添加超时时间）
5. 【server】优化 SSH 脚本执行输出退出码
6. 【server】优化 解决构建流程,环境变量env里出现value==null出现null报错
   （感谢 [@周冰](https://gitee.com/NineAsk) [Gitee pr 197](https://gitee.com/dromara/Jpom/pulls/197) ）
7. 【server】优化 SSH 脚本执行记录退出码
8. 【server】优化 服务端脚本执行记录新增执行状态和退出码

------

## 2.10.45 (2023-10-17)

### 🐣 新增功能

1. 【server】新增 SSH 新增独立管理面板（感谢[@超人那个超i](https://gitee.com/chao_a) [Gitee issues I7UFEX](https://gitee.com/dromara/Jpom/issues/I7UFEX)）
2. 【agent】新增 DSL 项目支持配置脚本环境变量（感谢[@陈旭](https://gitee.com/chenxu8989) [Gitee issues I80PTK](https://gitee.com/dromara/Jpom/issues/I80PTK)）

### 🐞 解决BUG、优化功能

1. 【server】优化 构建产物同步到文件中心支持独立配置保留天数（感谢[@zhangxin2477](https://gitee.com/zhangxin1229) [Gitee issues I82G2F](https://gitee.com/dromara/Jpom/issues/I82G2F)）
2. 【server】优化 不能删除超级管理员账号
3. 【agent】修复 Agent.sh 脚本的缺少方法问题（感谢[@Siwen Yu](https://github.com/yusiwen) [Github issues 64](https://github.com/dromara/Jpom/issues/64)）
4. 【server】优化 系统管理查看操作日志显示全部工作空间
5. 【server】优化 容器构建判断构建异常（严格模式异常中断构建）（感谢@在时间里流浪）
6. 【server】修复 构建流程中断触发 success 事件（感谢@在时间里流浪）
7. 【server】优化 SSH 独立管理面板支持快捷使用文件管理
8. 【server】优化 构建详情页面支持快捷回滚、查看构建日志（感谢[@縁來只爲伱](https://gitee.com/taochach) [Gitee issues I7YSNH](https://gitee.com/dromara/Jpom/issues/I7YSNH)）
9. 【all】升级 hutool、commons-compress
10. 【agent】修复 重启项目偶发 NPE（监听日志关闭事件）（感谢[@caiqy](https://gitee.com/caiqiaoyu) [Gitee issues I7Z2U6](https://gitee.com/dromara/Jpom/issues/I7Z2U6)）
11. 【server】优化 构建支持配置环境变量实现产物打包为 `tar.gz` (**USE_TAR_GZ=1**)
12. 【server】修复 文件管理偶发无法查看发片下载地址

------

## 2.10.44 (2023-09-06)

### 🐣 新增功能

1. 【server】新增 支持 git submodules
   （感谢 [@Croce](https://gitee.com/Croce) [Gitee pr 195](https://gitee.com/dromara/Jpom/pulls/195) ）

### 🐞 解决BUG、优化功能

1. 【server】修复 资产管理共享仓库新建归属到工作空间问题（感谢@沈钊）
2. 【server】升级 springboot 、oshi、docker-java、jgit
3. 【server】升级 mwiede.jsch 版本
4. 【server】优化 构建回滚创建新的构建记录（感谢[@Smith](https://gitee.com/autools) [Gitee issues I7VEJA](https://gitee.com/dromara/Jpom/issues/I7VEJA)）
5. 【server】修复 新增资产无法正常监控问题（感谢@乔、@MichelleChung、@Pluto）
6. 【server】优化 编辑集群地址不验证，调整到心跳检测验证（感谢@黄纲）
7. 【server】优化 构建新增环境变量：BUILD_ORIGINAL_RESULT_DIR_FILE、BUILD_RESULT_DIR_FILE（发布流程）(感谢@黄纲)

------

## 2.10.43 (2023-08-25)

### 🐞 解决BUG、优化功能

1. 【server】修复 未配置集群地址时无法切换工作空间（感谢@黄纲）

------

## 2.10.42 (2023-08-24)

### 🐣 新增功能

1. 【server】新增 集群化管理工作空间（感谢@定格、[@paobu](https://gitee.com/iniushi) [Gitee issues I7UG5V](https://gitee.com/dromara/Jpom/issues/I7UG5V)）
2. 【server】优化 ssh 相关功能支持 openssh8+
   （感谢 [@孤城落寞](https://gitee.com/gclm) [Gitee pr 193](https://gitee.com/dromara/Jpom/pulls/193) ）
3. 【server】新增 SSH
   文件管理修改文件权限功能（感谢 [@MichelleChung](https://gitee.com/michelle1028) [Gitee issues I6VDXS](https://gitee.com/dromara/Jpom/issues/I6VDXS) ）
4. 【server】新增 Docker 容器重建功能，即删除原有的容器，重新创建一个新的容器
5. 【server】新增 Docker 管理增加 SSH 连接

### 🐞 解决BUG、优化功能

1. 【server】修复 资产管理 SSH 管理系统名称显示未知问题（感谢@勤思·）
2. 【server】优化 资产管理 Docker 管理支持配置分组
3. 【server】优化 仓库管理支持配置分组
4. 【server】优化 SSH 文件夹支持前端排序（感谢@勤思·）
5. 【server】优化 仓库账号、 SSH 证书密码支持选择环境变量
6. 【all】升级 commons-compress、fastjson、hutool 版本
7. 【server】优化 maven 依赖冲突
8. 【server】优化 文件发布-节点发布文件名使用真实名称（感谢@勤思·）
9. 【server】优化 文件发布-ssh发布新增变量：FILE_NAME、FILE_EXT_NAME
10. 【server】升级 h2、SpringBoot 版本
11. 【server】使用系统git时，无法克隆tag问题优化 （感谢@唐明）
12. 【server】优化 SSH 和 代码仓库的密码从工作空间变量中读取
13. 【server】优化
    删除工作空间前预检查关联数据存在情况（感谢 [@陈旭](https://gitee.com/chenxu8989) [Gitee issues I7F0ZN](https://gitee.com/dromara/Jpom/issues/I7F0ZN) ）
14. 【server】优化
    退出登录支持彻底退出、切换账号退出（感谢 [@wangfubiao](https://gitee.com/wangfubiao) [Gitee issues I7GA5Q](https://gitee.com/dromara/Jpom/issues/I7GA5Q) ）
15. 【server】优化 IP 白名单验证忽略 IPV6 情况
16. 【server】优化 服务端缓存管理支持查看黑名单 IP 详细信息（感谢@酱总）
17. 【server】修复 SSH
    编辑输入框出现部分关键词时保持报错（感谢 [@一只羊](https://gitee.com/hjdyzy) [Gitee issues I7E3UG](https://gitee.com/dromara/Jpom/issues/I7E3UG) ）
18. 【server】优化 日志组件支持显示 \t 制表符、清空缓冲区滚动到顶部
19. 【server】修复 彻底删除节点分发时未自动删除关联日志（感谢@ccx2480）
20. 【server】修复
    节点管理中脚本模板翻页无效（感谢 [@wangfubiao](https://gitee.com/wangfubiao) [Gitee issues I7F0RS](https://gitee.com/dromara/Jpom/issues/I7F0RS) ）
21. 【server】优化
    工作空间配置页面中新增节点分发白名单配置入口（感谢 [@陈旭](https://gitee.com/chenxu8989) [Gitee issues I7F0W0](https://gitee.com/dromara/Jpom/issues/I7F0W0) ）
22. 【server】优化 构建附加环境变量支持解析 URL 参数格式
    （感谢 [@爱琳琳真是太好了](https://gitee.com/qiqi513_admin) [Gitee issues I7FROG](https://gitee.com/dromara/Jpom/issues/I7FROG) ）
23. 【server】优化 构建支持单个配置保留天数和保留个数
    （感谢 [@阿超](https://gitee.com/VampireAchao) [Gitee issues I7FOG2](https://gitee.com/dromara/Jpom/issues/I7FOG2) ）

------

## 2.10.41 (2023-06-16)

### 🐣 新增功能

1. 【server】新增 SSH 列表支持显示 docker 版本信息
2. 【server】优化 Docker 镜像增加批量删除（已经被容器使用的镜像不会删除）
3. 【server】优化 启用 Jpom 新版专属 logo
4. 【server】新增 工作空间新增分组字段（存在多个分组时页面切换将使用二级选择）（感谢@酱总）
5. 【server】新增 仓库支持导入导出
6. 【server】新增 镜像创建容器支持配置 hostname、集群服务支持配置 hostname（感谢@心光）

### 🐞 解决BUG、优化功能

1. 【server】修复 查看 docker 容器日志 web socket 线程被阻塞问题
2. 【server】优化 日志组件显示高亮、滚动条样式优化
3. 【server】优化 web socket 会话关闭显示分类
4. 【server】优化 页面滚动条样式
5. 【server】优化 编辑关联分发，选择项目下拉框不能显示项目全名称（tooltip）（感谢@LYY）
6. 【server】优化 监听页面关闭事件，主动关闭 websocket
7. 【server】修复 批量构建触发器无法正常使用（感谢 [@botboy](https://github.com/cheakin) [Github issues 48](https://github.com/dromara/Jpom/issues/48) ）
8. 【server】修复 页面关闭 docker 终端未主动关闭后台终端进程问题
9. 【server】优化 docker 终端页面缓冲区大小自动适应
10. 【server】优化 项目列表可以查看项目日志（避免控制台卡顿无法操作下载日志）(感谢@阿超)
11. 【server】优化 日志组件采用虚拟滚动渲染，避免日志过多浏览器卡死
12. 【server】优化 资产管理支持管理共享仓库
13. 【server】优化 增大验证码检测功能异常捕捉范围
14. 【server】修复 令牌导入仓库令牌长度不足问题（感谢 [@Sherman Chu](https://github.com/yeliulee) [Github issues 45](https://github.com/dromara/Jpom/issues/45) ）
15. 【server】修复 分发列表配置功能无法使用（感谢 [@Free](https://gitee.com/fjlyy321) [Gitee issues I716UI](https://gitee.com/dromara/Jpom/issues/I716UI) ）
16. 【server】修复 构建卡片布局、构建详情中构建方式显示不正确（感谢@A）

### ⚠️ 注意

1. 如果自定义过 SSH 监控脚本需要自行同步获取 docker 信息脚本

------

## 2.10.40 (2023-04-19)

### 🐣 新增功能

1. 【server】新增 容器构建中对 gradle 插件的支持（感谢 [@xiaozhi](https://gitee.com/XiaoZhiGongChengShi) [Gitee pr 188](https://gitee.com/dromara/Jpom/pulls/188) ）

### 🐞 解决BUG、优化功能

1. 【server】修复 日志搜索控制台无法正常使用（感谢@左手生活，右手浪漫）
2. 【server】修复 项目文件跟踪控制台无法正常使用（感谢@左手生活，右手浪漫）
3. 【server】修复 插件端日志无法正常差异
4. 【server】修复 docker 拉取镜像不能识别私有仓库地址（@章强）
5. 【server】优化 编辑构建无法重置已经选择的事件脚本 （感谢@左手生活，右手浪漫）
6. 【server】优化 登录页面切换验证码自动清空验证码输入框（感谢@TrouBles）
7. 【server】修复 docker 集群日志查看后未自动关闭造成日志文件继续增长的问题（@无味。）
8. 【server】优化 服务端缓存项目信息的创建时间和修改时间同步为节点中的数据创建、修改时间
9. 【server】优化 文件管理支持批量删除（感谢@左手生活，右手浪漫）
10. 【agent】优化 取消 hutool-cache 包依赖
11. 【server】优化 JustAuth fastjson 依赖配置为 fastjson2
12. 【agent】修复 获取项目状态部分情况出现 NPE （感谢@酱总）
13. 【server】修复 清空浏览器缓存未跳转到登录页面
14. 【server】优化 构建拉取 git 仓库支持使用服务器中的 git 插件，实现配置克隆深度参数
15. 【server】修复 删除节点脚本报错（感谢 [@xiaozhi](https://gitee.com/XiaoZhiGongChengShi) [Gitee issues I6USMY](https://gitee.com/dromara/Jpom/issues/I6USMY) ）
16. 【server】优化 构建 SSH 发布命令支持 `SSH_RELEASE_PATH` 环境变量（感谢@定格）
17. 【server】修复 全屏终端无法打开文件管理（感谢@Pluto）
18. 【server】优化 自动探测服务端登录验证码是否可用
19. 【all】优化 文件编辑后缀识别支持配置文件名或者正则表达式（感谢@MichelleChung）
20. 【server】优化 支持自动执行触发器清理
21. 【server】优化 重新登录未加载管理员菜单（@A）
22. 【server】修复 第三方登录跳转测试丢失
23. 【server】修复 仓库编辑清除密码按钮弹窗层级问题（感谢 [@轩辕豆豆](https://gitee.com/xuanyuandoudou) [Gitee issues I6VSCR](https://gitee.com/dromara/Jpom/issues/I6VSCR) ）
24. 【server】修复 优化构建列表卡片布局存在未构建数据布局错乱问题（感谢 [@lin_yeqi](https://gitee.com/lin_yeqi) [Gitee issues I6VUB7](https://gitee.com/dromara/Jpom/issues/I6VUB7) ）

------

## 2.10.39 (2023-04-04)

### 🐞 解决BUG、优化功能

1. 【server】修复 资产管理机器管理单个分配工作空间无法正常使用（感谢@咻咻咻秀啊）
2. 【server】修复 资产管理相关权限、操作日志无法记录问题（感谢@咻咻咻秀啊）
3. 【server】修复 docker 控制台 、日志无法正常使用
4. 【server】优化 docker 控制台页面布局优化，支持单独查看 docker-compose
5. 【server】优化 docker 实时查看日志支持配置是否显示时间戳
6. 【server】修复 查看文件发布详情节点名称未显示
7. 【server】优化 发布记录重建不能选中节点
8. 【server】修复 构建同步到文件管理中心失败（感谢@破冰）
9. 【server】优化 登录成功主动刷新菜单缓存、切换账号登录工作空间无权限页面白屏（感谢@A、@零壹）
10. 【all】更名 变更包名为 `org.dromara.jpom`
11. 【server】修复 编辑 docker 导入证书弹窗无法正常显示问题（感谢@左手生活，右手浪漫）
12. 【server】修复 工作空间中资产管理相关页面搜索无数据时出现操作引导提示（感谢@酱总）

------

## 2.10.38 (2023-03-31)

### 🐣 新增功能

1. 【server】新增 证书管理全部迁移到服务端统一导入 （感谢@.）
2. 【server】新增 节点项目支持导入，导出（感谢@酱总）
3. 【server】新增 支持 oauth2 登录（maxkey、gitee、github） （感谢 [@MaxKeyTop](https://gitee.com/maxkeytop_admin) [Gitee pr 183](https://gitee.com/dromara/Jpom/pulls/183) 、@A）
4. 【all】新增 文件管理发布支持发布到节点指定目录
5. 【server】新增 构建新增配置排除发布目录表达式（感谢@毛毛虫）
6. 【all】新增 节点脚本支持全局共享（感谢@奇奇）
7. 【server】新增 构建状态新增队列等待，用于标记当前构建存于线程排队中（感谢@酱总）

### 🐞 解决BUG、优化功能

1. 【server】优化 清理单项构建历史保留个数只判断（构建结束、发布中、发布失败、发布失败）有效构建状态，避免无法保留有效构建历史（感谢@张飞鸿）
2. 【server】优化 节点监控超时时间调整为 30 秒（避免 windows 服务器频繁超时）（感谢@波比）
3. 【server】优化 打开节点管理页面不刷新节点列表
4. 【agent】修复 未配置节点白名单时直接创建分发项目报错（感谢@奋起的大牛）
5. 【server】修复 SSH 关联工作空间的授权目录无法取消
6. 【server】优化 查看分发项目状态取消折叠 table，调整为独立页面
7. 【server】优化 逻辑节点没有显示快速安装按钮问题（感谢@酱总）
8. 【server】优化 docker TLS 证书全部迁移到证书管理，配置证书支持快捷选择 （感谢@.）
9. 【server】修复 仓库 ssh 协议配置超时时间无法正常拉取代码（感谢@毛毛虫）
10. 【server】优化 环境管理页面支持查看间隔任务统计信息
11. 【server】优化 令牌导入仓库模块统一调整为模板配置（部分方式不支持搜索）（感谢@魏宏斌）
12. 【agent】优化 DSL 项目报警内容添加状态消息（感谢@核桃）
13. 【server】优化 服务端脚本支持配置全局共享（感谢@酱总）
14. 【server】优化 删除管理脚本中的 `-XX:+AggressiveOpts` 参数
    （感谢 [@牛孝祖](https://gitee.com/niuxiaozu) [Gitee issues I6PUNM](https://gitee.com/dromara/Jpom/issues/I6PUNM) ）
15. 【all】升级 springboot、hutool、fastjson2、svnkit 版本
16. 【server】修复 资产管理 ssh 分组不生效问题（感谢@A）
17. 【server】优化 构建详情页面布局（构建触发器、查看构建历史）
18. 【server】优化 新增构建状态描述来记录构建异常信息
19. 【server】优化 构建页面新增卡片布局方式
20. 【server】修复 SSH 分组无法正常搜索、排序异常（感谢@A）
21. 【server】优化 构建命令支持引用脚本模板内容（便于复杂构建命令管理）（感谢@毛毛虫）
22. 【server】新增 构建状态新增`队列等待`，用于标记当前构建存于线程排队中（感谢@酱总）
23. 【server】修复 创建构建选择命令模板无法修改（感谢@定格）
24. 【server】优化 构建新增配置是否发布隐藏文件属性（感谢@简单）

### ⚠️ 注意

1. 如果节点已经配置过项目文件下载远程地址白名单需要统一配置到服务端的工作空间的白名单。
2. 已经配置节点项目远程下载白名单将保留只读，不做实际判断
3. 构建触发器变动，发生异常时 type 为 error,并且新增：statusMsg 字段

### ❌ 不兼容功能

1. 【agent】取消 节点管理证书管理取消上传编辑功能（保留查询删除功能）
2. 【agent】取消 节点白名单配置取消 ssl 证书路径配置
3. 【agent】取消 节点项目文件下载远程文件白名单统一调整到服务端白名单配置

------

## 2.10.37 (2023-03-21)

### 🐣 新增功能

1. 【server】新增 文件中心添加别名码来为文件进行分类下载，构建添加别名码可以同步到文件中心
   （感谢 [@大灰灰大](https://gitee.com/linjianhui) [Gitee issues I6OUC8](https://gitee.com/dromara/Jpom/issues/I6OUC8) ）
2. 【server】新增 服务端在线升级支持配置 beta 计划（”妈妈“再也不用担心没有稳定版了）（感谢@罗俊）

### 🐞 解决BUG、优化功能

1. 【server】优化 容器构建 maven 插件版本错误提示可用版本号，如果构建容器已经存在则忽略远程版本（感谢@大灰灰）
2. 【server】优化 脚本列表显示脚本 ID，方便快速查看复制
   （感谢 [@大灰灰大](https://gitee.com/linjianhui) [Gitee issues I6OUDT](https://gitee.com/dromara/Jpom/issues/I6OUDT) ）
3. 【server】优化 文件管理列表显示，小屏幕部分字段被隐藏（感谢@tinsang）
4. 【server】优化 docker 拉取镜像自动解析 tag，避免拉取所有镜像，如果没有配置 tag 默认使用 latest（感谢@Again... .）
5. 【server】修复 数据库迁移到 mysql 报错（字段不存在）（感谢@轩辕豆豆）
6. 【server】修复 节点统计页面错乱问题
   （感谢 [@轩辕豆豆](https://gitee.com/xuanyuandoudou) [Gitee issues I6OYSU](https://gitee.com/dromara/Jpom/issues/I6OYSU) ）

------

## 2.10.36 (2023-03-20)

### 🐞 解决BUG、优化功能

1. 【all】优化 缓存管理统一全局任务刷新
2. 【server】优化 修复数据关联的工作空间ID sql（避免 '' 或者 'null' 无法修复）
3. 【server】优化 支持手动清理错误工作空间 ID 的数据
4. 【server】修复 构建 git 仓库无法正常获取问题（感谢@小翼哥）

------

## 2.10.35 (2023-03-20)

### 🐞 解决BUG、优化功能

1. 【server】修复 mysql 数据库无法正常加载（感谢@酱总）

------

## 2.10.34 (2023-03-20)

### 🐣 新增功能

1. 【server】新增 资产管理 SSH 管理支持导入导出数据（感谢@吃葫芦娃的土拨鼠）
2. 【server】新增 文件管理中心（用于统一存储管理公共文件）
3. 【server】新增 仓库令牌导入支持 gogs （gogs 和 gitea 标准一致）
   （感谢 [@爱琳琳真是太好了](https://gitee.com/qiqi513_admin) [Gitee issues I6CRPS](https://gitee.com/dromara/Jpom/issues/I6CRPS) ）

### 🐞 解决BUG、优化功能

1. 【server】优化 构建 SSH 发布上传文件执行输出上传进度
2. 【server】优化 在线构建产物支持同步到文件管理中心
3. 【server】优化 节点分发、在线构建 webhook 添加 `triggerUser` 参数（感谢@酱总）
4. 【server】优化 SSH 文件夹管理支持重命名文件夹（感谢@零壹）
5. 【server】优化 机器名称和 hostname、SSH 机器名称和 hostname 限制字段长度
6. 【server】优化 DSL 项目支持解析多 PID ：`running:109,205:8080,8082`（感谢@酱总）
7. 【server】优化 缓存管理页面支持查看运行中的线程同步器、正在构建的ID
8. 【server】优化 SSH 脚本批量执行采用线程同步器执行（避免线程数大于 CPU 核心数）
9. 【server】优化 构建 SSH 发布命令响应方式调整为逐行（避免长时间没有任何信息输出）
10. 【server】优化 资产管理支持批量分配到工作空间

### ⚠️ 注意

1. 【server】节点管理和项目管理菜单合并到一个菜单
2. 【server】节点统计页面合并到逻辑节点中不同视图模式查看

### ❌ 不兼容功能

1. 【server】取消 低版本（2.9.x 及其一下）的构建触发器 token 自动同步为新版本

------

## 2.10.33 (2023-03-16)

### 🐣 新增功能

1. 【server】新增 ssh 基础信息监控（非报警监控）
2. 【agent】新增 DSL 项目支持解析端口号：`running:109:8080,8082`
   （感谢 [@大灰灰大](https://gitee.com/linjianhui) [Gitee issues I6N35H](https://gitee.com/dromara/Jpom/issues/I6N35H) ）
3. 【server】新增 用户支持自定义工作空间名，排序 （感谢@酱总）
4. 【server】新增 节点分发项目支持排序，设置项目启用/禁用状态（感谢@酱总）
5. 【server】新增 节点分发支持手动释放删除指定项目
6. 【server】新增 docker 镜像创建容器新增 runtime 参数

### 🐞 解决BUG、优化功能

1. 【server】修复 插件端在线升级页面无法正常使用（调用到服务端在线升级接口）
2. 【server】优化 节点在线升级统一管理避免出现 null
3. 【server】修复 节点信息编码在部分接口出现 NPE （感谢@酱总）
4. 【server】优化 工作空间中不存在资产管理相关的数据添加默认缺省页（仅管理员显示）
5. 【server】优化 支持手动释放节点项目的分发属性

### ❌ 不兼容功能

1. 【agent】取消 节点进程列表显示 jpom 项目名

### ⚠️ 注意

1. 【server】优化 在线工具菜单更名为其他管理

------

## 2.10.32 (2023-03-14)

### 🐞 解决BUG、优化功能

1. 【server】修复 mysql 数据库因为字段长度问题初始化失败（感谢@xuejun）

------

## 2.10.31 (2023-03-14)

### 🐞 解决BUG、优化功能

1. 【server】修复 未配置节点编码方式无法正常保存问题（感谢@初凡 ³）

------

## 2.10.30 (2023-03-14)

### 🐣 新增功能

1. 【all】新增 插件端支持配置发送请求消息编码方式（编码、混淆明文、规避防火墙）
   （感谢 [@Mr_loyal](https://gitee.com/Mr_loyal) [Gitee pr 179](https://gitee.com/dromara/Jpom/pulls/179) ）

### 🐞 解决BUG、优化功能

1. 【server】修复 导入 gitea 仓库搜索、分页无法正常使用问题
   （感谢 [@Smith](https://gitee.com/autools) [Gitee pr 175](https://gitee.com/dromara/Jpom/pulls/175) [Gitee pr 174](https://gitee.com/dromara/Jpom/pulls/174) ）
2. 【server】优化 镜像启动容器不填写运行命令行导致容器启动失败（部分低版本）
   （感谢 [@失落的世界](https://gitee.com/marmotgo) [Gitee pr 176](https://gitee.com/dromara/Jpom/pulls/176) ）
3. 【server】修复 节点分发 webhook 输入框的错别字（感谢 @大灰灰 ）
4. 【server】修复 工作空间环境变量操作日志记录错误问题
5. 【all】更新 fastjson2 版本
6. 【all】优化 SSH 命令脚本、服务端脚本、插件端脚本执行参数优化
   （感谢 [@大灰灰大](https://gitee.com/linjianhui) [Gitee issues I6IPDY](https://gitee.com/dromara/Jpom/issues/I6IPDY) ）
7. 【server】优化 导入仓库页面提示信息错乱（感谢@零壹）
8. 【agent】修复 项目修改路径为子目录时 mv 文件触发死循环（感谢@D¹⁹⁹¹）
9. 【server】修复 查询构建日志可能出现 NPE 问题
   （感谢 [@Tom Xin](https://gitee.com/meiMingle) [Gitee issues I6MX9G](https://gitee.com/dromara/Jpom/issues/I6MX9G) ）
10. 【server】优化 系统缓存页面显示当前服务器时间、时区信息
11. 【server】修复 还原数据后备份状态错误问题
    （感谢 [@lin_yeqi](https://gitee.com/lin_yeqi) [Gitee issues I6MVL7](https://gitee.com/dromara/Jpom/issues/I6MVL7) ）
12. 【agent】修复 DSL 项目状态不判断 jps 命令是否正常（感谢@大灰灰）
13. 【agent】修复 未配置节点白名单时直接创建分发项目报错（感谢@波比）

### ❌ 不兼容功能

1. 【server】删除 COMMAND_INFO 表 type 字段

### ⚠️ 注意

SSH 命令脚本、服务端脚本、插件端脚本默认参数规则变化：参数描述将必填，默认参数在手动执行时无法删除并且可以查看对应参数描述

------

## 2.10.29 (2023-03-10)

### 🐣 新增功能

1. 【server】新增 导入仓库支持 `gitea` 系统
   （感谢 [@Smith](https://gitee.com/autools) [Gitee pr 173](https://gitee.com/dromara/Jpom/pulls/173) ）
2. 【server】新增 用户登录日志（取消用户登录生成操作日志的执行日志）
3. 【server】新增 在线工具验证 cron 表达式 （感谢@奇奇）

### 🐞 解决BUG、优化功能

1. 【server】修复 SSH 并发执行脚本引起脚本丢失错误（感谢@墨汁）
2. 【server】优化 docker 编辑无法连接提示异常详情信息（感谢@章强）
3. 【agent】优化 节点分发配置白名单到插件端需要验证合法性
4. 【server】优化 docker 创建容器忽略未配置存储选项参数（感谢@D¹⁹⁹¹）
5. 【server】优化 docker 管理裁剪功能独立菜单
6. 【server】修复 资产管理未记录操作日志的问题
7. 【server】优化 操作日志存储用户名、工作空间名字段
8. 【server】优化 容器构建查询可用标签容器相关提示
9. 【server】优化 构建历史列表页面在小屏幕数据显示不全
   （感谢 [@一只羊](https://gitee.com/hjdyzy) [Gitee issues I6LLA0](https://gitee.com/dromara/Jpom/issues/I6LLA0) ）
10. 【server】修复 在线构建发布到集群无法正常选择集群服务（感谢@心光）

------

## 2.10.28 (2023-03-08)

### 🐣 新增功能

1. 【agent】新增 项目触发器新增 fileChange 事件（文件变动对应触发点：上传、删除、远程下载、编辑、新增目录或者文件、重命名）
   （感谢 [@胡明](https://gitee.com/pig_home) [Gitee issues I6KKEK](https://gitee.com/dromara/Jpom/issues/I6KKEK) ）
2. 【server】新增 镜像创建容器支持配置存储选项（感谢@topsuder、@章强）

### 🐞 解决BUG、优化功能

1. 【server】修复 新增 docker 无法使用在线构建功能
   （感谢 [@失落的世界](https://gitee.com/marmotgo) [Gitee issues I6KTLQ](https://gitee.com/dromara/Jpom/issues/I6KTLQ) ）
2. 【server】优化 项目文件列表支持前端排序（文件大小、修改时间）
3. 【server】优化 关闭程序时依次关闭线程池
4. 【server】优化 工作空间环境变量开放给普通用户编辑

### ⚠️ 注意

插件端需要同步升级，否则项目文件列表排序无法正常使用

------

## 2.10.27 (2023-03-06)

### 🐣 新增功能

1. 【server】新增 资产管理新增 docker 、集群管理

### 🐞 解决BUG、优化功能

1. 【all】升级 springboot 版本
2. 【server】优化 系统自动同步 docker 已经安装的集群信息
3. 【server】更新 mysql maven 坐标：`mysql-connector-j`
4. 【server】修复 构建产物模糊匹配二级剔除配置 `/` 无效

### ⚠️ 注意

新增 docker 资产管理,系统会自动将已经存在的 docker 信息根据 host 去重同步到资产管理中（如果 host
存在多个工作空间将根据最后更新时间排序使用最新的一条数据）

更新后 docker、集群列表中状态如果出现：`信息丢失` 表示关联数据存在异常不能正常使用，需要删除对应数据重新关联

------

## 2.10.26 (2023-03-03)

### 🐞 解决BUG、优化功能

1. 【server】修复 初始化数据库未删除完整问题（感谢@酱总）
2. 【server】优化 日志阅读选项卡 tab 名称添加项目名称（感谢@tinsang）

------

## 2.10.25 (2023-03-03)

### 🐣 新增功能

1. 【server】新增 构建历史新增产物文件大小
2. 【all】新增 机器安装 ID 文件（请勿删除数据目录 `INSTALL.json` 文件）
3. 【agent】新增 插件端新增虚拟内存和交互内存监控趋势

### 🐞 解决BUG、优化功能

1. 【server】优化 构建发布完成，自动删除压缩包文件（节省空间占用大小）（感谢@轩辕豆豆）
2. 【server】修复 更新构建历史环境变量失败
3. 【server】取消 SSH 脚本命令参数描述（避免误导用户）
   （感谢 [@大灰灰大](https://gitee.com/linjianhui) [Gitee issues I6IPDY](https://gitee.com/dromara/Jpom/issues/I6IPDY) ）
4. 【server】优化 编辑项目文件回显错乱问题
5. 【server】优化 日志阅读菜单更名日志搜索
6. 【server】优化 差异构建时，触发取消构建标记构建状态为`构建中断` （感谢@张飞鸿）
7. 【server】优化 部分窄下拉框新增 tooltip,避免内容过长无法查看 （感谢@墨汁）

### ❌ 不兼容功能

1. 【server】删除 弃用表 NODE_STAT
2. 【server】删除 弃用表 SYSTEMMONITORLOG
3. 【server】删除 相关表中的 strike 字段

------

## 2.10.24 (2023-03-01)

### 🐞 解决BUG、优化功能

1. 【server】优化 在线构建容器镜像构建参数和镜像标签支持解析环境变量
2. 【server】优化 替换环境变量，支持 $xxx ${xxx} （感谢@大锅饭集团）
3. 【server】修复 配置节点分发白名单报错 （感谢@酱总）
4. 【server】优化 节点分发配置【配置管理-白名单配置】菜单移动到功能管理中【项目管理-分发白名单】
5. 【server】修复 非管理员无法使用 SSH 终端问题
   （感谢 [@lilinLue](https://gitee.com/ljlToTlj) [Gitee issues I6IRJV](https://gitee.com/dromara/Jpom/issues/I6IRJV) ）

### ⚠️ 注意

节点分发白名单可能失效，需要重新配置

------

## 2.10.23 (2023-03-01)

### 🐣 新增功能

1. 【server】新增 控制台输出工作空间关联数据错误未关联的表和条数
2. 【server】新增 资产管理-SSH管理
3. 【server】新增 构建 SSH 发布支持配置发布前执行命令 （感谢@daniel）

### 🐞 解决BUG、优化功能

1. 【server】修复 使用 ANT 产物目录会自动生成模糊匹配表达式文件夹（感谢@leonchen21）
2. 【server】修复 启动时候未自动触发修复数据逻辑
3. 【server】修复 SSH 文件管理二级目录以下无法重命名
4. 【server】优化 SSH 配置授权目录、允许编辑文件后缀、禁止命令移动到资产管理中
5. 【all】优化 SSH文件、项目文件允许编辑文件的后缀支持配置 * (前提编辑格式统一)
6. 【server】优化 升级 docker-java 、svnkit 依赖版本
7. 【server】优化 SSH 支持清空隐藏字段

### ⚠️ 注意

由于新增 SSH 资产管理，之前ssh 配置如果引用的工作空间变量的配置信息可能将失效（作用域不同）.
如果仍需要变量信息还需要将对应的信息迁移到全局变量中才可以正常使用

------

## 2.10.22 (2023-02-24)

### 🐣 新增功能

1. 【server】新增 仓库新增配置超时属性（避免仓库拉取代码超时）（感谢 [@阿超](https://gitee.com/VampireAchao) ）

### 🐞 解决BUG、优化功能

1. 【server】修复 容器构建无法下载产物（感谢@张飞鸿）

------

## 2.10.21 (2023-02-23)

### 🐞 解决BUG、优化功能

1. 【server】优化 容器构建自动删除构建容器
2. 【server】优化 系统管理菜单名：变更为`插件端配置`，`服务端配置` （感谢@ccx2480）
3. 【server】修复 机器管理节点配置同步获取信息错乱（使用到服务端配置）（感谢@ccx2480）

------

## 2.10.20 (2023-02-23)

### 🐞 解决BUG、优化功能

1. 【agent】修复 插件端验证项目白名单路径失败（感谢@ccblandy）

------

## 2.10.19 (2023-02-22)

### 🐣 新增功能

1. 【server】新增 容器构建缓存插件支持按照 `path` 全局缓存 `type: global`
2. 【server】新增 容器构建缓存插件支持缓存 node_modules `mode: copy`
   (避免出现：[https://github.com/npm/cli/issues/3669](https://github.com/npm/cli/issues/3669))
3. 【server】新增 构建列表新增批量构建
   （感谢 [@爱笑的眼睛](https://gitee.com/175cm75kg18cm) [Gitee issues I6GNV2](https://gitee.com/dromara/Jpom/issues/I6GNV2) ）
4. 【server】新增 机器管理新增查看关联节点功能
5. 【server】新增 机器新增网络、硬件硬盘查看
6. 【server】新增 机器管理列表新增表格视图
7. 【server】新增 手动分发文件、构建分发弹窗新增筛选指定项目进行分发
   （感谢 [@Smith](https://gitee.com/autools) [Gitee issues I6GQNG](https://gitee.com/dromara/Jpom/issues/I6GQNG) ）

### 🐞 解决BUG、优化功能

1. 【server】修复 构建读取附件环境变量时机调整到 pull 后
2. 【agent】优化 白名单路径原样保存（避免部分安全组件拦截）
3. 【server】修复 编辑机器分组名失效问题
4. 【server】优化 工作空间菜单配置由系统管理移动到工作空间列表管理中
5. 【server】优化 节点白名单配置分发功能移动到机器管理表格视图中（模板节点）
6. 【server】优化 节点配置分发功能移动到机器管理表格视图中（模板节点）

------

## 2.10.18 (2023-02-20)

### 🐣 新增功能

1. 【server】新增 资产管理->机器管理
2. 【server】新增 配置属性：jpom.node.stat-log-keep-days（节点统计日志保留天数）
3. 【all】新增 机器节点硬盘信息统计
4. 【all】新增 机器节点网络流量信息统计
5. 【server】新增 构建触发器新增获取构建日志接口
   （感谢 [@黑黑](https://gitee.com/c180) [Gitee issues I6G0AT](https://gitee.com/dromara/Jpom/issues/I6G0AT) ）

### 🐞 解决BUG、优化功能

1. 【server】更名 节点列表更名逻辑节点
2. 【server】修复 节点分发编辑 webhook 字段回显（感谢@酱总）
3. 【server】优化 在线升级统一机器管理（无需切换工作空间）
4. 【server】优化 节点管理>在线升级菜单移动到机器管理中

### ❌ 不兼容功能

1. 【server】删除 node_info unLockType 字段
2. 【server】取消 节点解绑功能
3. 【server】停止 使用 NODE_STAT 表（暂时保留相关数据）
4. 【server】替代 MACHINE_NODE_STAT_LOG 表替代 SYSTEMMONITORLOG 表（并暂时保留 SYSTEMMONITORLOG 数据）

### ⚠️ 注意

由于新增机器管理，程序将自动同步节点表中的所有数据`以节点地址去重`后保存到机器表中，如果同一个节点地址出现多条数据（节点存在不同的工作空间）将跟进节点更新时间最新的为准

插件端需要同步更新，否则节点状态、机器状态为：`状态码错误`

如果更新当前版本后出现节点授权码错误：可能原因是之前同一个机器添加多个节点到不同的工作空间并且最后更新的节点中保存的授权信息是错误，导致数据自动同步后仍然是错误的授权信息

------

## 2.10.17 (2023-02-16)

### 🐣 新增功能

1. 【server】新增 构建配置新增严格执行命令模式（判断命令执行状态码是否为0）
   （感谢@阿克苏市姑墨信息科技有限公司） [Gitee pr 169](https://gitee.com/dromara/Jpom/pulls/169) ）
2. 【server】新增 节点分发新增 webhook 配置属性（感谢@酱总）

### 🐞 解决BUG、优化功能

1. 【server】修复 构建产物配置单属性时，二次匹配不能匹配到文件问题
   （感谢 [@伤感的风铃草](https://gitee.com/bwy-flc) [Gitee issues I6FETS](https://gitee.com/dromara/Jpom/issues/I6FETS) ）
2. 【server】优化 构建历史回滚输出相关操作日志（感谢@酱总）
3. 【server】修复 windows 容器构建无法上传文件到容器问题

------

## 2.10.16 (2023-02-14)

### 🐣 新增功能

1. 【server】新增 docker 列表支持跨工作空间同步
   （感谢 @[清风柳絮II号](https://gitee.com/zhangfeihong_597) [Gitee issues I6EOIR](https://gitee.com/dromara/Jpom/issues/I6EOIR) ）
2. 【server】新增 构建历史保存构建环境变量（为回滚流程使用）

### 🐞 解决BUG、优化功能

1. 【all】优化 解压工具支持多种编码格式（GBK、UTF8）（感谢@Again... . ）
2. 【server】优化 在线构建新增配置文件环境变量测试（`BUILD_CONFIG_BRANCH_NAME`）(感谢@阿克苏市姑墨信息科技有限公司)
3. 【server】修复 节点分发回滚 NPE （感谢@酱总）
4. 【server】优化 构建弹窗部分下拉支持手动刷新数据（感谢@张飞鸿）

------

## 2.10.15 (2023-02-13)

### 🐣 新增功能

1. 【server】新增 构建 pull 流程之后新增 `BUILD_COMMIT_ID` 变量
2. 【server】新增 执行脚本输出可用环境变量（服务端脚本、节点脚本、SSH 脚本、在线构建 pull 成功之后、构建事件脚本）
3. 【server】新增 构建确认弹窗新增配置构建环境变量

### 🐞 解决BUG、优化功能

1. 【server】修复 节点分发二级路径不能删除问题（感谢@张飞鸿）
2. 【agent】优化 服务端环境隐私变量字段传递到插件端（已经存在的插件端环境变量默认为隐私变量）
3. 【agent】修复 DSL 项目模式 status 事件写入日志编码格式跟随系统配置,避免编码格式不正确（已经存在的日志文件可能会乱码,可以删除文件解决）
4. 【server】优化 提前构建加载附加环境变量（startReady 事件）
5. 【agent】优化 节点进程列表、内存、cpu、硬盘加载方式采用 oshi
6. 【server】优化 在线升级页面新版本检测支持本地网络检测

### ⚠️ 注意

插件端需要同步更新，否则节点首页进程列表数据将不能正常显示

------

## 2.10.14 (2023-02-10)

### 🐣 新增功能

1. 【server】新增 构建状态新增`构建中断`（执行事件脚本返回中断构建）
2. 【server】新增 构建事件脚本支持返回指定关键词中断构建（需要执行事件脚本输出的最后一行，`interrupt $type`）
3. 【server】新增 构建触发器将请求参数传入构建环境变量（`triggerContentType`、`triggerBodyData`）

### 🐞 解决BUG、优化功能

1. 【server】优化 构建产物为文件夹打包位置优化（避免存放位置错乱）
2. 【server】修复 构建触发修改构建产物路径未验证 slip 问题
3. 【server】优化 本地构建产物模糊匹配（ant path）支持配置截取路径、合并文件
4. 【server】优化 构建日志输出信息（部分调整为中文、消息标签和级别）
5. 【server】优化 切换工作空间刷新菜单（感谢@ccx2480）
6. 【server】优化 用户密码提示改为弹窗并且可以快捷复制
7. 【agent】修复 保存 DSL 项目判断是否存在 status 节点,避免无法删除情况（感谢@张飞鸿）
8. 【agent】修复 节点项目修改路径移动文件不生效问题
9. 【agent】取消 编辑项目校验目录存在情况
10. 【server】优化 项目ID、节点分发ID 支持前端快捷生成
11. 【server】优化 构建执行事件脚本描述匹配支持 all 关键词 (匹配所有事件)
12. 【server】修复 执行脚本文件的换行符合跟随系统，避免 windows 中出现异常
13. 【server】优化 解绑操作提示弹窗更明确（减少误操作）（感谢@酱总）

### ⚠️ 注意

如果使用到产物模糊匹配的请关注是否需要重新调整匹配符。

新版本匹配符支持配置三个属性：

属性1:属性2[可选]:属性3[可选]

**属性1**：为模糊匹配的表达式 ( `Ant-style` )

**属性2**：匹配到的文件保留方式，可用值：`KEEP_DIR`、`SAME_DIR`。（大小写均兼容、配置错误默认为 KEEP_DIR）

KEEP_DIR: 保留匹配到的文件的文件层级

SAME_DIR: 将匹配到的文件均保留到同一个层级（合并到一个文件夹下）。慎用该方式，如果多目录存在相同的文件名会出现合并后只保留匹配到的最后一个文件

**属性3**： 需要剔除匹配到多级文件夹的指定目录,(可以配置为空)。建议配合属性2的`KEEP_DIR`使用。剔除目录可以理解为二次过滤前缀匹配文件

#### 🌰 举个栗子

##### 栗子1： `/web*/**/*.html:KEEP_DIR:/web2/`

表示匹配执行构建后，对应目录下的：已 web 开头的目录下面的所有 html 文件，并且保留文件夹层级关系，最后发布时候需要剔除 /web2/

假设：目录下有如下文件

```log
/vue/vue.html
/web/web1.html
/a/b/t.html
/web2/a.html
/web2/b/a.html
/web1/aa/t.html
```

执行匹配后的文件

```log
a.html
/b/a.html
```

##### 栗子2： `/web*/**/*.html:SAME_DIR:`

表示匹配执行构建后，对应目录下的：已 web 开头的目录下面的所有 html 文件，并且合并文件到同一个目录，最后发布时候需要剔除
/web2/

假设：目录下有如下文件

```log
/vue/vue.html
/web/web1.html
/a/b/t.html
/web2/a.html
/web2/b/a.html
/web1/aa/t.html
```

执行匹配后的文件

```log
web1.html
a.html
t.html
```

##### 栗子3： `/web*/**/*.html:KEEP_DIR:`

表示匹配执行构建后，对应目录下的：已 web 开头的目录下面的所有 html 文件，并且保留文件夹层级关系，最后发布时候按照原目录结构发布

假设：目录下有如下文件

```log
/vue/vue.html
/web/web1.html
/a/b/t.html
/web2/a.html
/web2/b/a.html
/web1/aa/t.html
```

执行匹配后的文件

```log
/web/web1.html
/web2/a.html
/web2/b/a.html
/web1/aa/t.html
```

------

## 2.10.13 (2023-02-08)

### 🐣 新增功能

1. 【server】新增 项目支持配置分组属性，方便项目列表筛选
   （感谢 @[hjk2008](https://gitee.com/hjk2008) [Gitee issues I63PEN](https://gitee.com/dromara/Jpom/issues/I63PEN) ）
2. 【server】新增 节点分发支持配置分组属性，方便列表筛选
3. 【agent】新增 DSL 项目支持配置自定义备份路径
   （感谢 @[陈旭](https://gitee.com/chenxu8989) [Gitee issues I57ZKJ](https://gitee.com/dromara/Jpom/issues/I57ZKJ) ）

### 🐞 解决BUG、优化功能

1. 【all】修复 linux 无法正常安装 service （感谢@山上雪）
2. 【server】优化 构建的节点分发模式增加二级目录
   （感谢 [@爱琳琳真是太好了](https://gitee.com/qiqi513_admin) [Gitee issues I6DNMX](https://gitee.com/dromara/Jpom/issues/I6DNMX) ）
3. 【server】优化 构建不保留产物时自动删除产物为目录时的压缩包文件
4. 【server】优化 构建状态等待`节点分发`完成（阻塞执行节点分发）
5. 【server】修复 构建选择`节点分发`并关闭`保留产物`，会导致分发失败。
   （感谢 [@爱琳琳真是太好了](https://gitee.com/qiqi513_admin) [Gitee issues I6DII6](https://gitee.com/dromara/Jpom/issues/I6DII6) ）
6. 【server】修复 构建分发为`节点分发`，产物为文件时导致的不能回滚
   （感谢 [@Smith](https://gitee.com/mrsmith) [Gitee issues I6DNSM](https://gitee.com/dromara/Jpom/issues/I6DNSM) ）
7. 【server】优化 定时构建支持配置禁用表达式，方便临时关闭定时执行
   （感谢 [@阿超](https://gitee.com/VampireAchao) [Gitee issues I6DNBW](https://gitee.com/dromara/Jpom/issues/I6DNBW) ）
8. 【server】修复 DSL 项目配置文件备份数量不生效问题

### ⚠️ 注意

Linux 环境 已经安装的需要手动更新一下服务管理脚本

**服务端**：(需要到安装目录的 bin 下执行)

```shell
curl -LfsSo Service.sh https://gitee.com/dromara/Jpom/raw/master/modules/server/src/main/bin/Service.sh
```

**插件端** ：(需要到安装目录的 bin 下执行)

```shell
curl -LfsSo Service.sh https://gitee.com/dromara/Jpom/raw/master/modules/agent/src/main/bin/Service.sh
```

------

## 2.10.12 (2023-01-29)

### 🐞 解决BUG、优化功能

1. 【server】优化 在线终端断开连接时提醒并支持重连
2. 【server】修复 线程同步器，避免任务过多造成线程数不可控（节点分发相关功能）
3. 【server】优化 前端打包取消 .map 文件，缩少发布包大小
   （感谢 [@金技](https://gitee.com/jinjiG) [Gitee issues I6AK0N](https://gitee.com/dromara/Jpom/issues/I6AK0N) ）
4. 【all】优化 分片上传文件名采用分片序号（伪装文件后缀）（感谢@冷月）
5. 【all】优化 分片上传文件签名由 sha1 改为 md5 提升效率
6. 【server】优化 构建历史页面鼠标移到名称下拉项显示文字
   （感谢 [@伤感的风铃草](https://gitee.com/bwy-flc) [Gitee pr 167](https://gitee.com/dromara/Jpom/pulls/167) ）
7. 【all】修复 日志监听器 catch 异常日志造成会话未自动删除问题
   （感谢 [@金技](https://gitee.com/jinjiG) [Gitee issues I6A5QW](https://gitee.com/dromara/Jpom/issues/I6A5QW) ）
8. 【server】修复 仓库地址 https 证书验证问题（自动忽略验证）
   （感谢 [@arstercz](https://github.com/arstercz) [Github issues 32](https://github.com/dromara/Jpom/issues/32) ）

### ⚠️ 注意

1. 插件端需要同步升级，否则不能正常使用节点上传文件相关功能

------

## 2.10.11 (2023-01-10)

### 🐣 新增功能

1. 【server】新增 系统缓存新增分片操作数查看
2. 【server】新增 节点分片上传支持配置并发数：`jpom.node.upload-file-concurrent`

### 🐞 解决BUG、优化功能

1. 【server】优化 迁移数据添加更多日志输出
2. 【server】优化 分片上传解析文件数据采用分片形式，避免大文件造成浏览器奔溃
3. 【server】优化 插件端在线升级管理页面错误信息提示由弹窗改到对应节点
4. 【server】修复 迁移数据出现监控报警记录表字段不全问题 （感谢@loyal）
5. 【server】修复 迁移系统参数表中的 sync_trigger_token 数据重复问题（感谢@loyal）
6. 【server】优化 取消迁移数据忽略处理（避免默认工作空间名称不迁移）（感谢@loyal）
7. 【server】优化 获取项目运行状态失败弹窗提醒改为单条数据异常提醒
8. 【server】优化 服务端项目管理项目列表获取运行状态改为并发执行,缩短加载时间
9. 【server】优化 分片上传文件中文件选择器禁用

### ❌ 不兼容功能

1. 【server】取消 监控记录实体中的 logId 字段 （感谢@loyal）
2. 【all】取消 启动时候判断重复启动

------

## 2.10.10 (2023-01-09)

### 🐣 新增功能

1. 【all】新增 在线升级是否允许降级操作配置属性`jpom.system.allowed-downgrade`
2. 【server】新增 分发整体状态新增`分发失败`
3. 【server】新增 构建日志显示进度折叠率配置：`jpom.build.log-reduce-progress-ratio`

### 🐞 解决BUG、优化功能

1. 【server】修复 mysql 环境非`allowMultiQueries`初始化表结构失败（感谢@丿幼儿园逃犯）
2. 【server】修复 部分表字段缺失问题（strike）
3. 【server】优化 迁移数据到 mysql 字段大小写跟随实体（感谢@丿幼儿园逃犯）
4. 【server】修复 导入数据库备份文件目录不存在时报错（感谢@丿幼儿园逃犯）
5. 【all】优化 节点上传项目文件采用分片上传、并且支持进度显示
6. 【all】优化 在线升级上传项目包采用分片上传、并且支持进度显示
7. 【all】优化 在线升级，默认禁止降级操作
8. 【server】优化 节点分发上传文件采用分片上传、并且支持进度显示
9. 【server】优化 分发单项的状态信息存储于日志记录中（取消 json 字段存储）
10. 【server】优化 节点分发子项展示逻辑（同步改异步加载,避免长时间加载）
11. 【server】优化 构建日志输出各个流程耗时
12. 【server】优化 构建发布项目文件采用分片上传、并且支持进度显示
13. 【agent】优化 配置文件中上传文件大小限制由 1G 改为 10MB 节省插件端占用内存大小（采用分片代替）
14. 【server】优化 手动上传的节点分发文件将自动删除，节省存储空间
15. 【server】优化 节点分发日志支持显示进度信息

### ⚠️ 注意

1. 插件端需要同步升级，否则节点分发项目无法显示项目名称
2. 插件端需要同步升级，否则会出现部分接口 404 或者参数不正确的情况
3. 建议升级验证上传项目文件无问题后，将插件端上传文件大小限制配置属性大改小
  1. spring.servlet.multipart.max-file-size=5MB
  2. spring.servlet.multipart.max-request-size=20MB

**如果需要使用 mysql 存储，则需要修改配置**

1. 修改 `jpom.db.mode` 为 `MYSQL`
2. 修改 `jpom.db.url` 为您 mysql 的 jdbc 地址( jdbc:mysql://127.0.0.1:
   3306/jpom?useUnicode=true&characterEncoding=UTF-8&useSSL=false)
3. 修改 `jpom.db.user-name` 为对应 mysql 账户
4. 修改 `jpom.db.user-pwd` 为对应 mysql 密码

如果您需要迁移之前 h2 数据库中的数据到 mysql（需要先将 mysql 的连接信息配置好后才能迁移）

```shell
bash ./bin/Server.sh restart -15 --h2-migrate-mysql --h2-user=jpom --h2-pass=jpom

```

------

## 2.10.9 (2023-01-06)

### 🐣 新增功能

1. 【server】新增 服务端数据存储支持 mysql

### 🐞 解决BUG、优化功能

1. 【server】修复 在线编辑配置文件报错并修改数据库密码问题
2. 【server】~~三次修复~~ 在线终端输入部分字符后自动断开连接问题
3. 【server】升级 svnkit 依赖版本
4. 【server】优化 docker 标签查询精准查询
5. 【server】更名 阅读文件更名为跟踪文件

### ❌ 不兼容功能

1. 【server】删除 数据库中多个数据表中弃用字段

### ⚠️ 注意

如果需要使用 mysql 存储，则需要修改配置：

1. 修改 `jpom.db.mode` 为 `MYSQL`
2. 修改 `jpom.db.url` 为您 mysql 的 jdbc 地址( jdbc:mysql://127.0.0.1:
   3306/jpom?useUnicode=true&characterEncoding=UTF-8&useSSL=false)
3. 修改 `jpom.db.user-name` 为对应 mysql 账户
4. 修改 `jpom.db.user-pwd` 为对应 mysql 密码

如果您需要迁移之前 h2 数据库中的数据到 mysql（需要先将 mysql 的连接信息配置好后才能迁移）

```shell
bash ./bin/Server.sh restart -15 --h2-migrate-mysql --h2-user=jpom --h2-pass=jpom

```

------

## 2.10.8 (2023-01-05)

### 🐞 解决BUG、优化功能

1. 【all】优化 程序运行的 tmp 文件夹（`java.io.tmpdir`）跟随项目目录
2. 【all】优化 判断目录越级 `checkSlip` 目录转义至 tmpdir，避免在用户目录生成空白文件夹

### ❌ 不兼容功能

1. 【all】取消 程序启动写入全局临时信息
2. 【server】取消 服务端没有节点自动探测本地节点功能

### ⚠️ 注意

Linux、Windows 环境 已经安装 2.10.0 ~ 2.10.7 的需要手动更新一下管理脚本

> 建议先更新脚本再升级插件端或者服务端
>
> Windows 用户需要自行下载脚本替换

**服务端**：(需要到安装目录的 bin 下执行)

```shell
curl -LfsSo Server.sh https://gitee.com/dromara/Jpom/raw/master/modules/server/src/main/bin/Server.sh
```

**插件端** ：(需要到安装目录的 bin 下执行)

```shell
curl -LfsSo Agent.sh https://gitee.com/dromara/Jpom/raw/master/modules/agent/src/main/bin/Agent.sh
```

------

## 2.10.7 (2023-01-04)

### 🐣 新增功能

1. 【server】新增 配置管理新增配置目录在线编辑功能
2. 【server】新增 容器构建新增 `ubuntu-git` 镜像

### 🐞 解决BUG、优化功能

1. 【server】修复 在线终端输入部分字符后自动断开连接问题（感谢 @Again.... ）
2. 【server】修复 执行 SSH 脚本未正常加载环境变量问题
3. 【server】修复 快速安装(绑定)插件端的命令特殊字符转义问题 （感谢@张飞鸿）
4. 【server】优化 节点在线升级确认操作提醒要升级的目标版本号（感谢@木迷榖）
5. 【server】优化 modal 弹窗新增 destroyOnClose , 优化页面卡顿和组件样式冲突
6. 【server】修复 windows nginx 配置文件编辑白名单路径非绝对路径时出现名称错误

### ❌ 不兼容功能

1. 【server】下架 构建配置管理功能（请使用配置目录管理功能代替）

------

## 2.10.6 (2022-12-29)

### 🐣 新增功能

1. 【agent】新增 上传项目文件，下载远程文件 压缩包支持自动剔除文件夹
2. 【server】新增 节点分发新增手动取消分发任务功能
   （感谢 [@gxw](https://gitee.com/yinxianer) [Gitee issues I61SBB](https://gitee.com/dromara/Jpom/issues/I61SBB) ）

### 🐞 解决BUG、优化功能

1. 【server】优化 SSH 终端 JSCH 新增日志实现，方便排查问题
2. 【agent】优化 部分下载接口取消返回值，避免控制台出现错误日志
3. 【server】优化 服务端代理插件端的 websocket 超时问题
4. 【server】修复 在线终端输入部分字符后自动断开连接问题（感谢 @Again.... ）
5. 【server】修复 部分下拉框无法正常搜索文件（感谢 @Again.... ）
6. 【agent】优化 同时上传相同的文件名时可能异常
7. 【server】优化 节点分发状态新增（等待分发、手动取消状态）
8. 【server】修复 状态为未分发时分发失败引起的状态错误

------

## 2.10.5 (2022-12-27)

### 🐣 新增功能

1. 【server】新增 操作日志新增数据名称字段

### 🐞 解决BUG、优化功能

1. 【agent】修复 项目文件夹不存在时不能下载远程文件
2. 【all】升级 fastjson 升级为 fastjson2
3. 【all】升级 SpringBoot 2.7.7 、commons-compress
4. 【server】移除 空闲依赖 jaxb-api
5. 【all】优化 启动加载流程，保存顺序加载
6. 【all】修复 启动成功写入全局信息由于没有权限造成的异常
   （感谢 [@LeonChen21](https://gitee.com/leonchen21) [Gitee issues I67C3C](https://gitee.com/dromara/Jpom/issues/I67C3C) ）
7. 【server】优化 websocket 控制台操作日志记录
8. 【server】修复 超级管理的 websocket 操作日志记录工作空间不正确
9. 【agent】优化 插件端删除 spring-boot-starter-websocket 依赖
10. 【server】优化 服务端删除 Java-WebSocket 依赖（采用统一模块管理）
11. 【server】修复 更新构建状态互斥，避免状态被异步更新冲突
12. 【server】优化 下载文件采用标签页面形式取消 blob

### ❌ 不兼容功能

1. 【server】取消 兼容低版本插件端的 websocket 授权信息传输方式（低版本插件端请同步升级到最新）
2. 【server】取消 服务端取消向插件端传递操作人的用户名
3. 【server】取消 服务端数据库用户操作日志表对 REQID 字段兼容（2.9.1 以下）

------

## 2.10.4 (2022-12-23)

### 🐞 解决BUG、优化功能

1. 【all】修复 linux 管理脚本中的 pid 文件内容与真实进程不一致问题
2. 【all】恢复 linux 管理脚本支持创建服务管理

### ⚠️ 注意

Linux 环境 已经安装 2.10.3 ~ 2.10.0 的需要手动更新一下管理脚本

> 需要`创建服务来管理`的需要更新后才能正常使用在线升级和保存配置并重启

> 建议先更新脚本再升级插件端或者服务端

**服务端**：(需要到安装目录的 bin 下执行)

```shell
curl -LfsSo Server.sh https://gitee.com/dromara/Jpom/raw/master/modules/server/src/main/bin/Server.sh
```

```shell
curl -LfsSo Service.sh https://gitee.com/dromara/Jpom/raw/master/modules/server/src/main/bin/Service.sh
```

**插件端** ：(需要到安装目录的 bin 下执行)

```shell
curl -LfsSo Agent.sh https://gitee.com/dromara/Jpom/raw/master/modules/agent/src/main/bin/Agent.sh
```

```shell
curl -LfsSo Service.sh https://gitee.com/dromara/Jpom/raw/master/modules/agent/src/main/bin/Service.sh
```

------

## 2.10.3 (2022-12-22)

### 🐣 新增功能

1. 【server】新增 在线构建新增 `packageFile` 流程 编译 webhook 或者事件脚本调用

### 🐞 解决BUG、优化功能

1. 【server】修复 快速导入节点工作空间id `undefined`
2. 【server】修复 本地运行脚本默认找不到的情况
3. 【agent】优化 项目控制台日志文件默认编码格式判断系统 windows 默认 GBK,其他默认 UTF-8
   （感谢 [@gf_666](https://gitee.com/gf_666) [Gitee issues I66ZZZ](https://gitee.com/dromara/Jpom/issues/I66ZZZ) ）
4. 【server】优化 在线构建 ssh 清空产物异常不标记发布异常

### ⚠️ 注意

Linux 环境 已经安装 2.10.2 ~ 2.10.0 的需要手动更新一下管理脚本，之前管理脚本存在部分场景日志输出错乱的问题

> 建议先更新脚本再升级插件端或者服务端

**服务端**：(需要到安装目录的 bin 下执行)

```shell
curl -LfsSo Server.sh https://gitee.com/dromara/Jpom/raw/master/modules/server/src/main/bin/Server.sh
```

**插件端** ：(需要到安装目录的 bin 下执行)

```shell
curl -LfsSo Agent.sh https://gitee.com/dromara/Jpom/raw/master/modules/agent/src/main/bin/Agent.sh
```

------

## 2.10.2 (2022-12-21)

### 🐞 解决BUG、优化功能

1. 【server】节点快速安装命令示例提供默认安装命令
2. 【server】修复 docker 插件未正常加载问题（感谢@顺子）
3. 【server】优化 本地构建命令执行方式由逐行改为脚本执行
4. 【server】修复 构建未配置 webhook 控制台报错
5. 【server】修复 构建未配置 webhook 不触发事件脚本

### ❌ 不兼容功能

1. 【server】下架 SSH 上传文件安装插件端方式，采用快速安装命令代替
2. 【server】取消 构建命令和本地命令发布 不支持 #{} 变量替换
3. 【server】取消 SSH 命令模板 不支持 #{} 变量替换（仅支持 ${} 替换）

------

## 2.10.1 (2022-12-20)

### 🐣 新增功能

1. 【server】新增 节点项目支持快速复制操作
   （感谢[@mt-mored](https://gitee.com/mt-mored) [Gitee issues I653O3](https://gitee.com/dromara/Jpom/issues/I653O3) ）
2. 【all】新增 节点项目、独立节点分发支持彻底删除
3. 【agent】新增 DSL 项目模式执行脚本支持节点环境变量
   （感谢[@苏生不语](https://gitee.com/sushengbuyu) [Gitee issues I66MNP](https://gitee.com/dromara/Jpom/issues/I66MNP) ）
4. 【all】新增 构建项目发布、节点分发支持配置发布前先停止（避免 windows 环境文件被占用）
   （感谢 [@yiziyu](https://gitee.com/yiziyu) [Gitee issues I65MS1](https://gitee.com/dromara/Jpom/issues/I65MS1)、[@all-around-badass](https://gitee.com/all-around-badass) [Gitee issues I66PYU](https://gitee.com/dromara/Jpom/issues/I66PYU) ）

### 🐞 解决BUG、优化功能

1. 【server】优化 节点分发菜单更名为项目管理
2. 【server】优化 节点分发添加项目限制数量由 2 调整为 1
   （感谢[@苏生不语](https://gitee.com/sushengbuyu) [Gitee issues I66R73](https://gitee.com/dromara/Jpom/issues/I66R73) ）
3. 【server】修复 节点分发手动上传文件二级目录出现 `undefined`
4. 【agent】修复 默认项目模式执行命令存在 `null` 字符串
5. 【server】修复 初次安装服务端初始化数据库失败问题 （感谢@lg）
6. 【server】优化 日志显示组件（取消正则搜索），日志删除 `ansi` 颜色
   （感谢[@苏生不语](https://gitee.com/sushengbuyu) [Gitee issues I657JR](https://gitee.com/dromara/Jpom/issues/I657JR) ）
7. 【server】优化 编辑组件可能出现行错和内容错乱问题
8. 【server】优化 查看系统日志的多次切换内容返回错乱问题

### ❌ 不兼容功能

1. 【agent】取消 DSL 项目脚本的 #{} 替换变量

### ⚠️ 注意

Linux 环境 已经安装 2.10.0 的需要手动更新一下管理脚本，2.10.0 管理脚本存在在线升级和在线重启日志输出重复问题

> 建议先更新脚本再升级插件端或者服务端

**服务端**：(需要到安装目录的 bin 下执行)

```shell
curl -LfsSo Server.sh https://gitee.com/dromara/Jpom/raw/master/modules/server/src/main/bin/Server.sh
```

**插件端** ：(需要到安装目录的 bin 下执行)

```shell
curl -LfsSo Agent.sh https://gitee.com/dromara/Jpom/raw/master/modules/agent/src/main/bin/Agent.sh
```

------

## 2.10.0 (2022-12-19)

### 🐣 新增功能

1. 【all】外置 `logback` 配置文件
2. 【server】服务端管理相关功能独立页面菜单
3. 【server】新增项目触发器用于管理项目状态
4. 【all】新增 构建项目发布支持配置发布到二级目录
5. 【server】新增 节点分发发布支持配置发布到二级目录

### 🐞 解决BUG、优化功能

1. 【all】启动相关信息由控制台输出改为 `logback`
2. 【all】节点管理中 `其他功能` 菜单更名为 `脚本管理`
3. 【all】优化版本升级修改管理脚本里变量,采用文件记录方式
4. 【server】优化容器启动脚本，支持监听进程已经终端重启操作
5. 【server】修复 自动刷新页面已经关闭的标签页，后台仍然在发送请求
   （感谢[@苏生不语](https://gitee.com/sushengbuyu) [Gitee issues I664OP](https://gitee.com/dromara/Jpom/issues/I664OP) ）
6. 【server】修正触发器说明错别字

### ❌ 不兼容功能

1. 【server】取消支持 2.8.0 以下 json 文件转存数据库
2. 【all】下架 JDK 管理模块（请使用 DSL 项目模式代替）
3. 【all】下架 TOMCAT 管理模块（请使用 DSL 项目模式代替）
4. 【all】删除 项目内存监控页面
5. 【all】配置文件名称由 `extConfig.yml` 变更为 `application.yml`
6. 【all】调整项目打包目录结构
7. 【all】取消兼容低版本数据目录文件迁移（调试运行）
8. 【all】取消自动识别文件编码格式模块 `auto-charset-jchardet`
9. 【all】更新管理脚本，进程标识更新（已经存在的需要手动停止）
10. 【all】取消插件端配置化向服务端注册功能（采用快速导入方式替代）
11. 【server】取消服务端授权 token 配置
12. 【all】下架 节点脚本导入功能
13. 【server】取消限制创建用户最大数配置：`user.maxCount`
14. 【server】删除 node_info 表 cycle 字段
15. 【agent】删除项目回收记录功能

### ❌ 不兼容的属性配置变更

> 属性配置支持驼峰和下划线

1. 【agent】`whitelistDirectory.checkStartsWith` -> `jpom.whitelist-directory.check-starts-with`
2. 【agent】`project.stopWaitTime` -> `jpom.project.statusWaitTime`
3. 【agent】`project.*` -> `jpom.project.*`
4. 【agent】修正拼写错误 `log.*back*` -> `jpom.project.log.*backup*`
5. 【agent】`log.*` -> `jpom.project.log.*`
6. 【agent】`log.intiReadLine` -> `jpom.init-read-line`
7. 【agent】 `log.autoBackConsoleCron` 不支持配置 none (none 使用 `jpom.project.log.autoBackupToFile` 代替)
8. 【all】删除 `consoleLog.reqXss` 、`consoleLog.reqResponse`
9. 【all】`consoleLog.charset` -> `jpom.system.console-charset`
10. 【server】`node.uploadFileTimeOut` -> `jpom.node.uploadFileTimeout`
11. 【server】`system.nodeHeartSecond` -> `jpom.node.heartSecond`
12. 【server】`user.*` -> `jpom.user.*`
13. 【server】`jpom.authorize.expired` -> `jpom.user.tokenExpired`
14. 【server】`jpom.authorize.renewal` -> `jpom.user.tokenRenewal`
15. 【server】`jpom.authorize.key` -> `jpom.user.tokenJwtKey`
16. 【server】`jpom.webApiTimeout` -> `jpom.web.api-timeout`
17. 【server】删除 `ssh.initEnv`
18. 【server】批量修正前端相关配置属性均修改到 `jpom.web.*`
19. 【server】`db.*` -> `jpom.db.*`
20. 【server】`build.*` -> `jpom.build.*`

### ⚠️ 注意

> 此版本为不兼容升级，需要手动升级修改相关配置才能正常使用

#### 简洁的升级流程

1. 停止正在运行的程序插件端或者服务端
2. 备份已经存在的插件端或者服务端的数据目录
3. 手动安装新版本 `2.10.0+`
4. 还原数据：将备份的数据目录迁移到新安装的数据目录（需要再未运行的状态下操作）
5. 重启程序

详细的升级文档：[https://jpom.top/pages/upgrade/2.9.x-to-2.10.x/](https://jpom.top/pages/upgrade/2.9.x-to-2.10.x/)

------

