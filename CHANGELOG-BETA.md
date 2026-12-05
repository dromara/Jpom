# 🚀 版本日志

## 2.11.16.1-beta

### 🐞 解决BUG、优化功能

1. 【server】修复 删掉节点上最后一个项目/脚本后列表仍显示旧的项目数、脚本数，同步也清不掉，现在归零
2. 【web-vue】优化 在线升级「所有节点」顶部：升级包状态/升级协议收进弹出层，查询栏统一为 search-box 版式
3. 【server】【web-vue】优化 手动上传升级包先选类型（Java / Go 容器按平台 / 自动识别），声明与包内容不一致时服务端拒绝保存
4. 【web-vue】优化 控制台语义色、表格列、筛选栏与弹窗尺寸统一，亮暗和窄屏一致
5. 【web-vue】优化 前端依赖升级：vue 3.5、vue-i18n 11、echarts 6、vite 6、axios 1.22，终端改用 @xterm

------

## 2.11.15.7-beta (2026-12-04)

### 🐞 解决BUG、优化功能

1. 【server】修复 下载升级包没有超时：改分片（Range）下载，每片独立超时与重试、支持断点续传、失败提示带原因
2. 【server】【web-vue】修复 下载升级包失败无任何提示（错误被注释）、按钮无 loading，现明确显示原因
3. 【server】优化 分片下载成功后清理分片目录，残留分片按 TTL（默认 24 小时）自动清理，不留碎片
4. 【agent】【agent-go】新增 插件端 /info 上报所在 systemd 单元与主机标识，供同机连带风险识别
5. 【server】【web-vue】新增 在线升级页对同 systemd 单元的节点给出警示，升级前确认被连带的对端
6. 【agent-go】修复 在线升级只换二进制不换 `bin/AgentGo.sh`，命令守卫与 cgroup 自检停在旧版本

### ⚠️ 升级说明

1. **下载升级包（插件端升级包 / Go 升级容器）现在有超时与重试**：连接超时默认 15 秒、读取空闲超时默认 120 秒
   （`jpom.download.chunk-timeout-seconds`），单片最多尝试 3 次、两次之间默认等待 2 秒（`jpom.download.retry-delay-seconds`）；
   此前底层超时为无限等待，下载中心（Cloudflare）对大文件连接重置时会一直挂住，页面表现为「点了没反应」、升级包永远停留在旧版本。
   配置项：`jpom.download.chunk-size-kb`（分片大小，默认 4096）、`jpom.download.chunk-timeout-seconds`（读取空闲超时，默认 120）、`jpom.download.connect-timeout-seconds`（连接超时，默认 15）、`jpom.download.retry-delay-seconds`（重试间隔，默认 2）、`jpom.download.part-ttl-hours`（碎片保留，默认 24）。
   说明：超时是「读空闲超时」——慢但连续的下载不受总时长限制；只有长时间没有数据才会中断并重试该分片。
   旧的 `jpom.download.read-timeout-seconds` 已不再生效（下载改为按分片计的空闲超时，改由 `jpom.download.chunk-timeout-seconds` 控制），仍配置着会被忽略，可直接删除。
   服务端不支持 Range（探测不返回 206，例如静态服务器忽略 Range 头）时会自动退化为单流下载，不会因为「每片都拿到完整文件」而整包失败。
   失败时提示会带下载地址（已脱敏）与原因（第几片、期望与实际字节数或异常信息）；仍失败可在「在线升级 → 所有节点」用「上传升级包」规避下载中心。
2. **同机多插件端必须各用独立 systemd 单元**：同一台机器上装两个插件端（不论 Java/Go）时，被另一个插件端
   （或它的节点脚本）拉起的进程会落进对方的单元，对方升级/重启时 systemd 按 `KillMode=control-group` 连带终止它，
   且没有守护就永久离线。本轮起：升级页对「与其它插件端共用同一单元」的节点显示红色「同单元风险」标记，
   点「更新」时确认框会点名将被连带终止的对端；该提示依赖插件端上报托管事实，**老版本插件端不显示**（未知状态不臆测），
   升级插件端后自动出现。排查/修复：在机器上执行 `systemctl status <单元>` 看 cgroup 里是否只有本插件端；
   拆分方式为「独立目录 + 独立端口 + 独立单元」：`sudo bash bin/install-service.sh --base <安装目录> --engine <java|go> --instance <N> --user <运行用户> --group <运行组>`。
   **当前只有 Go 插件端支持同机多实例**：Java 插件端传 `--engine java --instance N≥2` 会被安装器直接拒绝
   （`Agent.sh` 用固定进程标记 `JPOM_AGENT_APPLICATION` 识别进程，同机第二个 Java 实例会误判「已在运行」，
   `stop` 会把两个实例一起杀掉）；Java 需要多实例请改用独立用户/独立机器，或等后续版本支持。
   本轮安装器同时修正：单元补齐 `[Install]` + `WantedBy=multi-user.target`，`systemctl enable` 失败不再被吞掉
   （会打印错误并以非 0 退出，避免「装完看似成功、主机重启后插件端根本没起来」）；Java 单元会注入 `JAVA_HOME` 与
   `PATH`（可用 `--java-home` 指定 JDK），`--base` 自动绝对化、路径含空格或 `%` 会正确加引号与转义，
   换行等控制字符直接拒绝。
3. **不再允许在节点脚本/机器自由脚本里启动插件端**（本轮之前已有此行为，此前未在升级说明写明）：脚本执行环境注入
   `JPOM_SCRIPT_EXEC=1`，`Agent.sh`/`AgentGo.sh` 在**需要拉起新进程时**直接 `exit 3` 并说明原因。
   已运行时 `start` 仍是幂等成功（`exit 0`），健康检查脚本与单元 `Restart` 不会被误伤；
   `restart`/`upgrade` 改为**先判定再停止**——守卫拒绝时不会再去停止正在运行的插件端（此前会先打印
   `jpom agent is stopped` 再拒绝，等于把节点直接停成离线）。
   存量的「用节点脚本装插件端」做法升级后会启动失败，请改用上面的 `install-service.sh` 建立单元；临时放行可设
   `JPOM_ALLOW_AGENT_IN_SCRIPT=1`（不推荐，仍会被连带终止）。
4. **Go 在线升级包现在携带启动脚本**：升级后会替换 `bin/AgentGo.sh` 与 `bin/install-service.sh`（旧脚本备份在
   `bin/oldJars`），脚本摘要与 `agent.json.files` 不一致时整包拒绝；脚本替换改为「同目录暂存 + `rename`」原子落盘，
   任一脚本替换失败会用备份把本轮已替换的脚本恢复，不会留下「二进制已换、脚本截断/半套」。
   发布产物校验同时要求容器内脚本存在且逐个 sha256 与 `agent.json.files` 一致。
   **Java 插件端的启动脚本仍只随安装包发布**：在线升级只替换 `lib/` 下的 jar，**不会**替换 `bin/Agent.sh`。
   本轮新增的脚本执行环境守卫、`restart` 顺序修复与 cgroup 自检都写在 `bin/Agent.sh` 里，
   Java 节点必须用完整安装包覆盖 `bin/`（或手工替换该脚本）才会生效；只做在线升级的 Java 节点仍按旧脚本启停。

------

## 2.11.15.8-beta

（本段未发布：内容已并入 `2.11.16` 稳定版；2.11.16 发布后按「beta 前缀＝当前已发布稳定版号」重开为 `2.11.16.1-beta`。段头保留仅为「版本段只增不删」，段内顺序不代表发布顺序。）

------

## 2.11.15.6-beta (2026-12-03)

### 🚀 新增功能

1. 【server】【web-vue】新增 仓库信息支持共享给指定工作空间，被共享方可只读引用
2. 【server】【web-vue】新增 容器构建插件可用版本查询（含各镜像下载源），配置页可查看并复制

### 🐞 解决BUG、优化功能

1. 【agent-go】修复 在线升级后进程挂在调用方会话上被连带终止：`AgentGo.sh start` 改 `setsid` 启动，并新增 `-k` 脚本级守护
2. 【server】优化 插件端升级重连超时提示给出等待时长、最后错误与恢复命令（按引擎给 `AgentGo.sh` / `Agent.sh`）
3. 【server】【web-vue】优化 SSH 凭据失效后按连续失败退避并停止自动重试，SSH 管理新增「立即重试」
4. 【server】【web-vue】修复 SSH 管理「节点状态」只认 Java 插件端：装了 Go 插件端也当作未安装
5. 【server】修复 容器构建插件下载只认单一镜像：java/maven/gradle/node/go/python3 改多镜像源回退 + 包完整性校验
6. 【server】优化 容器构建保存校验改多源探测，全部不可用时列出各源状态与当前可下载版本
7. 【server】【web-vue】修复 分组下拉漏掉全局数据的分组（列表可见、下拉选不到），分组输入回车即落值不再被丢弃
8. 【web-vue】优化 引用环境变量下拉按内容加宽并补悬浮提示，长变量名不再被截断成 gitee_name…
9. 【server】修复 系统管理员在资产页打开 SSH/Docker 终端、服务端/插件端日志、自由脚本被误判无权限
10. 【server】修复 SSH 监控把主机不可达/执行超时当成凭据失效，短暂故障后永久停止自动监控
11. 【server】【web-vue】修复 监控暂停时资产信息被清空、禁用监控的分组仍显示「立即重试」
12. 【agent-go】修复 插件端起不来时 `AgentGo.sh start -k` 仍报启动成功；`upgrade` 后保留守护模式
13. 【server】修复 容器构建 java 插件版本不探测，弹窗给出保存必被拒的版本
14. 【server】【web-vue】优化 插件可用版本并行查询（总预算 10 秒），支持单版本探测与失败重试
15. 【server】加固 插件下载源只允许 https 并拒绝内网/回环地址，避免服务端被用来探测内网
16. 【server】修复 撤销仓库共享后流水线「源」仍能拉取代码
17. 【web-vue】修复 非系统管理员打开仓库页弹无权限提示、共享下拉为空（现隐藏并说明原因）
18. 【web-vue】修复 共享设置未加载完成即保存会清空已有共享目标
19. 【server】修复 删除仓库先报引用再校验归属，可能回显其它工作空间的流水线名
20. 【web-vue】修复 插件可用版本弹窗简体显示繁体、繁体显示英文
21. 【server】修复 升级重连失败提示补安装目录与日志路径，便于按指引恢复
22. 【server】【web-vue】修复 共享列表排序失效、共享仓库排序按钮可点、共享目标加载失败无提示

### ⚠️ 升级说明

1. **插件端日志权限收紧为仅系统管理员**：`/socket/agent_log` 由「按工作空间执行权限」改为「仅系统管理员」。
   影响：界面上该入口位于「资产 → 机器管理 → 功能 → 日志」，本就只对系统管理员显示；实际差异在协议层与多账号场景——升级前非系统管理员账号可按工作空间权限连上插件端日志，升级后会被拒绝并提示「您没有服务端管理权限」。
   升级：升级即生效，无需改配置；需要保留时在「用户管理」给该账号勾选「系统管理员」。
   反向变化：**服务端日志、机器自由脚本此前因权限键拼成 `null-执行` 实际只有「超级管理员」能进**，本次一并修正为「系统管理员即可」，属于对系统管理员（非超级管理员）的**放宽**。
   回滚：回退到 2.11.15.5-beta 即恢复原行为；无数据、协议、配置变更。
2. **SSH 监控失败收敛只对认证类失败计数**：密码/密钥被拒、认证被取消才累计；主机不可达、连接或命令执行超时不计入，避免目标机短暂重启后监控被永久停止。
   连续认证失败 3 次开始退避（60s 起、指数、30min 封顶），5 次停止自动监控并提示「监控已暂停」，改密码/密钥后保存或点「立即重试」即恢复。
   配置项（`jpom.assets.ssh` 下）：`monitor-fail-guard-enabled`（默认 true）、`monitor-fail-pause-after`(3)、`monitor-fail-stop-after`(5)、`monitor-pause-base-seconds`(60)、`monitor-pause-max-seconds`(1800)；回滚即 `monitor-fail-guard-enabled: false`。
3. **容器构建 java 插件版本的可用性以 `sources.json` 声明的支持清单为准**：当前支持 8/11/17/18/21/25，其它大版本在保存时会被直接拒绝并提示支持清单，弹窗只展示支持清单内的可下载版本。
   插件下载源只允许 https，内网/回环地址会被忽略并记日志（可自定义 `extConfig/docker/uses/<plugin>/sources.json`）。

------

## 2.11.15.5-beta (2026-11-30)

### 🚀 新增功能

1. 【server】新增 流水线注入工作空间环境变量，并提供 `BUILD_*` 常用别名（ID、名称、编号、分支、源码目录）
2. 【server】新增 流水线构建阶段支持附加 `.env` 环境变量文件，文件缺失直接失败
3. 【server】【web-vue】新增 流水线差异构建：代码无变化时跳过本次构建，git 源还可按监控路径过滤
4. 【server】新增 流水线本地构建支持 apache_exec 执行方式（与在线构建同一套实现）
5. 【server】新增 流水线复用工作目录，源码走增量拉取，大项目不必每次全量重来
6. 【server】新增 流水线定时触发（cron），运行记录按「定时」分类
7. 【server】新增 流水线按上次产物重新发布，不重新构建，产物缺失直接拒绝
8. 【server】【web-vue】新增 流水线产物下载（断点续传）、版本快照查询与快速回滚
9. 【server】【web-vue】新增 流水线删除运行记录与日志，删除流水线时级联清理磁盘数据
10. 【server】【web-vue】新增 流水线运行与产物保留策略，默认关闭且先展示将清理数量
11. 【server】【web-vue】新增 流水线发布目标版本快照参数，按发布方式收口可用性
12. 【server】【web-vue】新增 流水线支持 YAML 配置：可在编排与 YAML 之间切换，保存后保留原文与注释
13. 【server】【web-vue】新增 流水线日志按阶段查看：显示每阶段耗时，支持单阶段日志下载
14. 【server】【web-vue】新增 SSH 隧道：为 SSH 记录配置 -L / -R / SOCKS5 转发，支持启停与自动拉起

### 🐞 解决BUG、优化功能

1. 【server】修复 流水线本地构建报「没有可用的命令执行方式」：默认执行器未注册为 Spring Bean，现补注册并加装配兜底
2. 【server】优化 机器资产「构建并发上限」成为服务端派发配额：占满排队等待，超时给出可操作提示
3. 【web-vue】优化 机器资产「构建并发上限」说明写清「服务端派发上限 / 插件端本机硬上限」的关系
4. 【server】【web-vue】修复 发布方式不支持版本快照时仍能开开关、点快速回滚：现置灰说明原因，接口直接拒绝
5. 【server】【web-vue】修复 流水线阶段必填项只有前端校验：接口可写入「打开编辑页就存不住」的配置，现前后端同一套规则并指向具体阶段
6. 【web-vue】修复 流水线仓库源未选仓库时被静默丢弃后保存成功，现直接提示第几行未选仓库
7. 【web-vue】修复 流水线删除弹窗被「触发器」弹窗包住导致入口打不开，删除成功后也不再挡住整页
8. 【server】【web-vue】修复 流水线「下载产物」点了没反应、明明有产物却提示没有，现在直接下载
9. 【server】【web-vue】修复 流水线引用的仓库等被删后点开报「无效的仓库信息」：删除端拦截、保存端校验、失效引用标红
10. 【web-vue】修复 流水线在编排视图改完配置后切到 YAML 看不到改动：切换即按最新编排重新生成并提示
11. 【server】【agent-go】修复 节点构建日志流在洪峰时中断后一直停在「构建中」，现插件端不丢终态、服务端断流自动对账续传
12. 【web-vue】优化 流水线「运行选项」表单按触发/差异/保留分组，标签列对齐、禁用项写明原因
13. 【server】修复 流水线发布阶段与节点构建的输出未写入运行日志，失败时看不到上传进度与节点侧原因
14. 【server】修复 流水线命令阶段的附加 .env 与执行方式配置不生效，现与构建阶段行为一致
15. 【server】修复 流水线多个节点构建阶段共用产物目录导致互相覆盖，现按阶段隔离
16. 【server】修复 含审批阶段的流水线能保存但运行必失败，现保存阶段直接拒绝并说明
17. 【server】【agent】【agent-go】【web-vue】修复 错误响应用真实状态码：未匹配路径回 404，服务端响应体 code 同口径
18. 【web-vue】调整 流水线「运行选项」独立为第 3 步，事件通知（Hooks）顺延为第 4 步
19. 【server】【web-vue】优化 流水线构建与命令合并为「执行」节点，产物由开关控制
20. 【server】优化 流水线文案补齐四语言，运行状态与阶段消息不再硬编码中文
21. 【server】【web-vue】修复 删除正在运行或发布中的流水线会留下孤儿日志与产物，现在提示「先停止并等待结束再删除」
22. 【server】修复 通知阶段选择脚本库时被当成脚本校验、提示「脚本不存在」，现在按脚本库校验并点名缺失项
23. 【server】修复 流水线节点构建每跑一次就占住一个机器派发配额与一条日志连接，导致同机后续构建排队到超时
24. 【server】修复 国际化提示在容器就绪前被取用后整进程失效，现在退化为返回原文 key 并在下次重新尝试

### ⚠️ 升级说明

1. **机器资产「构建并发上限」现在真正生效**：超过该值的构建在服务端排队，默认最多等 30 分钟（`jpom.build.node-wait-minutes`，0 表示不排队）。未填写按 1 处理，**在线构建与流水线同样受限**：同一台机器会变串行；需要并发请调大该字段。
2. **版本快照只在「节点分发」「项目」「SSH 项目」可用**：其它发布方式的「版本快照」开关与「快速回滚」入口置灰并说明原因，已有构建配置不受影响。
3. **流水线引用开始校验存在性**：删除被流水线引用的仓库/节点/项目/SSH/分发/脚本/脚本库会被拒绝并点名流水线；保存时引用失效会被拒并指出「哪个源/阶段/钩子」。已存在的失效引用会在列表与编辑页标出，改选后可正常保存（不迁移、不删数据）。
4. **构建/命令合并为一个「执行」节点**：旧数据里的 BUILD/COMMAND 原样可用；编辑页只保留一个入口，用「产出构建产物」开关区分。命令阶段现在也会执行附加 .env 与执行方式配置（此前被静默忽略）。
5. **节点构建产物目录改为按阶段隔离**：新路径为 data/build/<流水线ID>-<阶段ID>/history/<运行号>/result。旧目录不会自动迁移（仅影响历史产物定位，不影响运行记录与发布），如无保留价值可手工清理。
6. **审批阶段暂不开放**：含 APPROVAL 阶段的流水线保存时会被拒绝（此前可保存但运行必失败）；历史数据需删除该阶段才能保存，期间改用「执行 + 通知」两阶段替代。
7. **错误响应改用真实状态码**：未知路径回 404、服务端异常回 5xx，响应体 code 同口径；业务失败与鉴权错误仍是 200。插件端同步生效：调用插件端失败提示「节点响应异常,状态码错误」，业务错误提示不变。
8. **调用方调整**：按 HTTP 200 判断成败的外部脚本请改读响应体 code；本次不提供「回退成 200」的开关，需要旧口径请回滚版本。
9. **SSH 隧道需要单独授权**：新增功能权限「SSH 隧道管理」，超级管理员默认可用；其它成员需在「用户管理 → 权限组」勾选。未授权时菜单可见，但保存、启停、删除会被拒绝。
10. **流水线工作目录与仓库缓存会常驻磁盘**：开启「复用工作目录」后源码留在 data 下的流水线工作区，仓库另有一份跨流水线缓存。删除流水线会清理该流水线的工作区、日志与产物，跨流水线仓库缓存需手工清理。
11. **流水线保存开始做必填校验**：与编辑页同一套规则，此前接口能写入的缺命令、缺节点、未选仓库的配置，现在保存会被拒并指出是哪个阶段缺什么。

------

## 2.11.15.4-beta (2026-11-26)

### 🐞 解决BUG、优化功能

1. 【web-vue】优化 流水线阶段编排头部的重复「收起配置」按钮去掉，收起入口只保留分割线一处（与「收起阶段编排」成对）
2. 【server】【web-vue】修复 混合集群只能升级一类插件端：按集群类型提示并分别提供升级包下载，缺包节点置灰
3. 【server】修复 Java 插件端升级推同版本包，现直接提示先换新包
4. 【docs】调整 版本清单补充 Go 各平台地址与 tar.gz 地址（主地址过渡期仍 zip）
5. 【server】优化 Go 插件端在线升级优先用清单里的平台地址（升级 jpom-core 1.0.12）
6. 【server】优化 升级包下载优先用清单里的 tar.gz 地址，不再依赖 zip 后缀改写
7. 【agent】【agent-go】优化 出站请求统一 User-Agent 与头名常量，两端共用契约向量

### ⚠️ 升级说明

1. **版本清单新增 Go 平台地址，并给出 tar.gz 显式地址**：`release-versions.json` / `beta-versions.json` 新增 `goAgentUrls`、`goUpgradeUrls`（按平台，key 形如 `linux/amd64`）与 `agentTarGzUrl`、`serverTarGzUrl`。**主地址 `agentUrl`/`serverUrl` 过渡期仍指向 zip**，已安装版本的一键升级不受影响。
2. **最低兼容 2.11.13.3-beta / 2.11.14**：更早版本只认 zip。清单已给出 `agentTarGzUrl`，新版本直接用 tar.gz；主地址保持 zip 只为旧版本，旧版本退出后再切 `--online-ext tar.gz`。
3. **旧版本升级路径不受影响的前提是主地址保持 zip**：服务端自升级（`system/remote_upgrade.json` 的兜底）与插件端包下载都走 `RemoteVersion.download → zipFileFind`，2.11.13.2 及更早只认 zip，因此清单主地址过渡期不切 tar.gz；等已安装版本 ≥ 2.11.13.3-beta / 2.11.14 后再切。

------

## 2.11.15.3-beta (2026-11-26)

### 🐣 新增功能

1. 【server】新增 流水线触发器：开放接口可按 token 触发运行、查询最近一次运行状态
2. 【web-vue】新增 流水线列表「触发器」入口，可复制触发地址并重置
3. 【server】【agent】新增 版本检查超时时间可用 `JPOM_REMOTE_VERSION_TIMEOUT` 配置（默认 10 秒）
4. 【server】【web-vue】新增 流水线发布方式支持「文件中心」，产物存入文件中心可再分发或下载
5. 【server】【web-vue】新增 流水线事件钩子：按事件选择服务端脚本，脚本输出实时写进运行日志
6. 【server】【web-vue】新增 流水线 webhook 通知：多地址、按事件过滤、GET/POST、失败重试一次
7. 【server】【web-vue】新增 流水线事件钩子支持选「全部事件」，不用逐个勾选
8. 【server】【web-vue】新增 SSH 终端会话录制与回看：资产开关控制，可按命令跳转回放
9. 【server】新增 流水线仓库源本地缓存：同仓库同引用同深度的后续运行只做增量拉取，不再每次全量克隆

### 🐞 解决BUG、优化功能

1. 【server】修复 生成触发器地址时传了不存在的 id 报 500 程序错误，现在提示「没有对应数据」
2. 【server】优化 触发器地址统一走同一套生成逻辑，构建、脚本、SSH 命令、环境变量、文件存储等 10 类触发器的校验与提示一致
3. 【server】【web-vue】修复 流水线触发器「查询状态」地址缺参数打不开，现在可直接查看运行状态
4. 【server】优化 流水线运行状态改为受控转换，终态不可再被改写，非法转换写日志并标注
5. 【server】优化 流水线通知脚本输出实时写入运行日志，取消运行能终止正在执行的脚本
6. 【web-vue】优化 流水线页面配色改用主题变量，暗色/紧凑主题与系统一致，不再是白底黑字
7. 【web-vue】优化 流水线编辑改为步骤指示器（仓库源/阶段编排/事件通知），阶段配置可拖拽调宽，操作按钮固定在抽屉底部
8. 【web-vue】优化 代码编辑器只保留深/浅两档皮肤并按系统主题自动识别，不再需要手动选皮肤
9. 【web-vue】优化 流水线阶段配置表单标签列改为按像素分档，面板拖窄自动竖排，不再左侧大片空白
10. 【server】【web-vue】优化 流水线分组改为与构建/项目一致的虚拟逻辑分组下拉框，可选已有、可在下拉内新增，列表分组筛选改精确下拉
11. 【server】修复 使用新分组字段（groupName）的表启动时不再漏修空分组：NULL/空串统一归到「默认」分组
12. 【web-vue】修复 发布失败帮助仍写脚本非 0 只记录，现指向「其他配置 → 严格执行」口径
13. 【server】修复 流水线「克隆深度」不生效（未切系统 git，参数被丢弃），现真实浅克隆并写进运行日志
14. 【web-vue】优化 流水线「克隆深度」帮助写明需服务端安装 git，未安装时深度不生效
15. 【server】修复 流水线触发器用纯 token（不带登录会话）调用时报「没有对应的用户」，现按 token 所属用户执行

------

## 2.11.15.2-beta (2026-11-25)

### 🐞 解决BUG、优化功能

1. 【server】修复 开启「严格执行」时 SSH 发布命令/SSH 项目重启退出码读取不到（-1）仍判成功，现按该目标失败处理
2. 【web-vue】修复 发布前/后命令帮助仍写「返回非 0 不参与发布判定」，现按「严格执行」开关实际口径说明

### ⚠️ 升级说明

1. **严格执行口径补齐**：开启「严格执行」的 SSH / SSH 项目构建，发布命令或重启脚本退出码读取不到（-1）时不再当作成功，会判该目标失败；未开启该开关的构建行为不变。

------

## 2.11.15.1-beta (2026-11-25)

### 🐣 新增功能

1. 【server】【web-vue】新增 流水线模块：多仓库源按序编排构建、命令、发布、通知，与在线构建并存
2. 【server】新增 流水线运行记录与阶段结果，服务重启后中断的运行自动标记异常关闭
3. 【server】【web-vue】新增 流水线运行日志查看与下载，超长日志分页读取
4. 【web-vue】新增 流水线可视化编排：阶段可拖动排序、配置可折叠，画布自适应高度
5. 【web-vue】新增 流水线仓库源按仓库选择分支/标签，不用再手写
6. 【web-vue】新增 流水线发布目标按发布方式渲染对应字段，并可查看可用环境变量
7. 【server】【web-vue】新增 流水线构建阶段支持构建环境变量，节点构建支持产物目录

### 🐞 解决BUG、优化功能

1. 【server】修复 取消构建后子进程（mvn/java）继续运行，现确认进程树退出后再标「已取消」
2. 【server】修复 排队中的构建取消后仍会起跑，现在直接从队列摘除
3. 【server】修复 取消请求在没有执行体时仍写「已取消」，现如实标记异常关闭并提示残留进程
4. 【server】修复 发布中、重发、回滚的任务无法取消，现在同样能终止发布进程
5. 【server】修复 节点构建取消失败被当成成功，现在等节点确认后再落终态
6. 【server】优化 取消状态新增「取消中」，界面可区分「已受理」与「已取消」
7. 【server】修复 SSH 发布的发布前/后命令不记录退出码（偶发读到 -1），现在每次都写入构建日志
8. 【server】修复 SSH 项目重启失败只记日志，严格执行开启时按该目标失败处理
9. 【server】优化 文件发布任务记录发布前/后脚本退出码，发布判定不变
10. 【server】修复 在线构建保存不传扩展数据（脚本/第三方直连）时报 500，历史空扩展数据同样兜底
11. 【web-vue】优化 仓库信息列表在名称旁标识「全局共享」，隐藏「共享」列时也能分清归属
12. 【server】修复 同一流水线并发点「运行」会互相覆盖取消登记（取消打到错误的运行、先结束的那次还会把它注销），现在同一流水线同时只允许一个运行，第二次直接提示「正在运行」
13. 【server】【web-vue】优化 取消提示按三态返回可读文案（已受理 / 已在取消中 / 未找到执行体），不再把 REQUESTED、NOT_FOUND 这类枚举名直接显示给用户
14. 【server】优化 流水线运行日志改为按窗口读取（只读到当前页末尾），长日志翻页不再每次把整个日志文件读进内存

### ⚠️ 升级说明

1. **严格执行范围扩大**：已开启「严格执行」的 SSH / SSH 项目构建，发布命令脚本返回非 0 现在判该目标失败（此前只记录）；退出码读不到（-1）不判失败。要延续旧行为请关闭该构建的「严格执行」

------

## 2.11.14.7-beta (2026-11-24)

### 🐞 解决BUG、优化功能

1. 【server】【agent-java】优化 在线升级与下载升级包：远端信息拉取失败自动重试并回退本机缓存
2. 【server】【agent-java】修复 升级失败提示里的「:-1」看不懂，改为可操作的网络检查说明
3. 【server】优化 页面检查更新与升级动作共用同一份远端版本信息，不再按钮点了才报错
4. 【agent-go】优化 远端版本信息拉取失败自动重试并回退缓存，与服务端同口径
5. 【agent-go】修复 控制台日志备份失败时仍被清空，现保留原日志并报错，与 Java 插件端一致
6. 【agent-go】新增 启动时自动迁移旧版布局的项目控制台日志到备份目录，升级后不再"看着丢日志"

------

## 2.11.14.6-beta (2026-11-24)

### 🐣 新增功能

1. 【server】【web-vue】新增 构建发布到 SSH 项目支持多选：按顺序逐个上传产物并重启，各项目独立保留版本快照
2. 【server】【web-vue】新增 发布「任一目标失败即终止」开关（默认开启），关闭后继续发布剩余目标但仍标记失败

### 🐞 解决BUG、优化功能

1. 【web-vue】修复 构建配置「版本快照」开关不显示开启/关闭状态，现与同页其它开关一致
2. 【web-vue】优化 构建配置「版本保留个数」：建议值与 0/空取值规则移到字段下方说明，字段名只留名称
3. 【server】修复 SSH 项目多选发布后「被构建引用的项目禁止删除」失效，现在多选目标也能正确识别引用
4. 【agent-java】修复 用 `bin/Service.sh install` 装的插件端，`systemctl stop/restart`（含在线升级）会把该节点项目全部停掉
5. 【server】【web-vue】修复 快速回滚弹窗不提示多选发布里已被删除的 SSH 项目，现在会列出缺失目标
6. 【web-vue】修复 SSH 项目超过 100 个时，已选目标被误报「不存在或已移出工作空间」
7. 【agent-java】【server】优化 `Service.sh reinstall`：先写新 unit 再重启，不再先停一次项目，也不会丢开机自启
8. 【server】修复 被构建引用的 FTP 资产仍可删除，现在会按构建引用拦住
9. 【server】修复 FTP 发布目标不存在或发布目录为空时构建仍算成功，现在按目标失败处理
10. 【web-vue】修复 繁体（港/台）语言包缺 14 个版本快照文案，界面回落简体
11. 【agent-go】【agent-java】修复 macOS 上「硬盘」总量被 APFS 同容器多卷重复累加
12. 【agent-java】修复 Linux 上「硬盘」把 tmpfs 与网络盘一起累加（1.27TB 显示成 17.65TB），与 Go 插件端同口径
13. 【agent-go】修复 macOS「磁盘」页同一 APFS 容器被算成多块盘、容量重复累加
14. 【server】修复 SSH 资产监控脚本在 macOS 上把 APFS 伪卷计入磁盘（与插件端同一放大问题）
15. 【server】修复 机器信息接口把插件端通讯凭据与机器登录口令下发给浏览器
16. 【server】修复 发布方式为「项目」时目标节点未校验工作空间归属，可向他人空间投放产物
17. 【server】修复 发布方式「分发」失败仍判定构建成功
18. 【server】修复 SSH 项目保存不校验 SSH 资产归属，且项目 ID 可拼出远端 shell 命令
19. 【server】修复 远程下载白名单只按字符串前缀匹配，可用子域或 userinfo 绕过（SSRF）
20. 【server】修复 用户操作日志/登录日志的用户过滤未强制，客户端可叠加同字段过滤参数
21. 【server】修复 删除构建后定时任务残留、节点版本记录不清理导致工作空间无法删除
22. 【server】修复 发布方式为 FTP 时保存校验读错字段，新建 FTP 构建无法保存（校验读到 SSH 分支残留目录）
23. 【web-vue】修复 文件中心「文件已存在」提示缺文案，界面直接显示国际化 key
24. 【server】修复 节点列表与机器下拉仍把机器资产的插件端通讯凭据（authorizeToken）下发给浏览器（上一版只修了机器信息页与机器列表，兄弟入口遗漏）：现在机器下拉搜索、节点列表携带的 machineNodeData、模板节点列表统一按同一口径脱敏（authorizeToken / jpomPassword 一律清空），并补行为级单测与反证

### ⚠️ 升级说明

1. **缺失发布目标现在算失败**：发布方式为 SSH、SSH 项目或 FTP 时，目标已不存在不再只记日志，默认判定本次构建失败；要沿用老行为请关闭该构建的「任一目标失败即终止」
2. **systemd unit 变化**：插件端 unit 带 `KillMode=process`（重启不停项目），服务端 unit 保持 systemd 默认（重启会结束构建子进程，避免孤儿构建）；升级后各执行一次 `./bin/Service.sh reinstall` 即可
3. **回滚到 2.11.14.5 会静默不发布**：多选目标以逗号分隔保存，老版本按单值取项目会取不到，构建显示成功但产物没发出去；回退前请先把构建改回单选目标
4. **FTP 发布与删除口径收紧**：发布目录为空、目标已删除都不再算成功；被构建引用的 FTP 资产禁止删除，请先在构建配置里解除引用
5. **硬盘/磁盘统计口径变化**：只统计本地存储（Linux 排除 tmpfs 与 cifs/nfs/smbfs、macOS 排除 /System/Volumes 伪卷），升级后「硬盘」数值会比之前小并与 `df`/「关于本机」一致；Java 与 Go 插件端同口径

------

## 2.11.14.5-beta (2026-11-23)

### 🐞 解决BUG、优化功能

1. 【server】修复 非超级管理员「新增项目」被误判越权（2.11.13.1 起，只有 `sys` 账号能建），现在项目 ID 未入库不再按无权限拒绝
2. 【server】修复 服务端读不到 IP 授权配置时被当成「IP 拒绝」（跳转 `/prohibit-access`、接口回 999），现在提示「IP授权配置读取失败」

------

## 2.11.14.4-beta (2026-11-21)

### 🐣 新增功能

1. 【server】【web-vue】新增 SSH 项目：不装插件端，用一台 SSH 机器 + 生命周期脚本管理项目，配置沿用 DSL 语义
2. 【server】【web-vue】新增 SSH 项目内置 9 个模板（Spring Boot、Docker Compose、systemd、Node.js 等），表单渲染成可改的 YAML
3. 【server】新增 SSH 项目启停/重载、状态与端口探测、控制台实时日志、文件与日志管理、自动启动、执行审计
4. 【server】【web-vue】新增 SSH 项目触发器，与项目、脚本触发器统一在「系统 → 触发器」管理
5. 【server】【web-vue】新增 在线构建「发布方式 = SSH 项目」：产物上传到项目目录后按生命周期脚本重启，被引用的项目禁止删除
6. 【server】【web-vue】新增 SSH 项目版本快照与快速回滚：发布后保留版本，回滚直接切换本地版本并校验内容

### 🐞 解决BUG、优化功能

1. 【server】【web-vue】修复 SSH 项目「机器 SSH」列与编辑弹窗显示为空、下拉没有提示文案
2. 【server】【agent】修复 项目 DSL 配置含中文时保存失败（`special characters are not allowed`）
3. 【server】【agent-go】修复 反向隧道下 Go 插件端控制台、脚本执行、在线升级的通道建连后立即断开
4. 【server】修复 在线升级「所有节点」页的引擎、平台、版本、运行时间刷新页面或换标签后变空
5. 【agent-go】修复 Go 节点「运行时间」被缩小 1000 倍、机器列表「JDK 版本」显示成 Go 版本
6. 【server】【agent-java】【web-vue】新增 在线升级「所有节点」页展示 Java 插件端运行平台，旧版插件端显示「未上报」
7. 【web-vue】修复 资产管理「FTP 管理」列表缺少表格边框，与其它资产列表不一致
8. 【server】【web-vue】优化 机器管理新增「插件端类型」列，Java 插件端上「可作为构建节点」直接禁用并提示需换成 Go 插件端
9. 【server】【web-vue】新增 机器资产「通讯方式」（自动 / 仅反向隧道 / 仅正向拉取），默认自动、老数据行为不变
10. 【server】【agent-go】修复 节点构建拉取产物「重试成功后仍判定失败」，现在支持断点续传并按字节对账
11. 【web-vue】修复 机器资产「可作为构建节点」的说明文字深色模式几乎看不见、字号偏小，现与其它表单项一致
12. 【server】【web-vue】修复 SSH 项目控制台打开后提示权限不足或项目不存在（握手缺参数），并改为抽屉内打开
13. 【server】修复 SSH 项目控制台看不到日志（`$HOME` 未展开导致 tail 一直失败），现在文件为空或不存在会明确提示
14. 【server】【web-vue】修复 SSH 项目「文件」抽屉一直「暂无数据」，现在只有一个授权目录时自动进入项目目录
15. 【server】【web-vue】修复 SSH 项目触发器仍是手工填 token、`/openapi` 前缀自成一套，现与项目触发器统一
16. 【web-vue】优化 调度日志、项目版本、仓库导入等 6 个列表的「操作」列固定到最右侧，新增列表由门禁校验
17. 【web-vue】优化 全系统列表「操作」列宽度改为按内容自适应，不再写死 80～400px 或挤压换行
18. 【server】修复 反向隧道离线时接口只回「服务异常」，现在能直接看到「节点未通过反向隧道连接」
19. 【server】【agent】新增 反向隧道自动注册的节点自动绑定通讯凭据，老节点握手时自动补齐，不覆盖人工配置
20. 【server】新增 配置 `jpom.agent.tunnel.auto-register-workspace`：自动注册的节点直接分配到指定工作空间
21. 【server】修复 机器资产列表带 `workspaceId` 参数时 500，现在没有该字段的列表接口自动忽略该参数
22. 【agent-go】修复 Go 插件端 `allowEditSuffix` 多值配置报 `Unsupported charset`，现与 Java 端解析一致
23. 【server】【agent-java】【web-vue】修复 直接 `java -jar` 启动（无外置配置）时「系统配置」页 500，现只读展示并说明原因
24. 【server】【agent】修复 插件端刚上线 30～60 秒内被误判「长时间未主动上报状态」

------

## 2.11.14.3-beta (2026-11-20)

### 🐣 新增功能

1. 【server】【agent-go】新增 构建节点：构建配置可指定由某个 Go 插件端拉代码、执行构建、收集产物，服务端只做编排与发布
2. 【server】新增 构建节点能力校验：只有开启「可作为构建节点」的 Go 插件端能被选中，容器构建与 SVN 仓库直接拒绝
3. 【server】新增 构建节点异常收敛：并发已满自动排队、日志流断开自动对账、节点重启后任务按「丢失」处理
4. 【server】新增 构建产物回收与校验：服务端拉取后校验大小与 sha1 再解压，并拦截 zip-slip 路径
5. 【server】【web-vue】新增 构建方式「节点构建」，机器资产新增「可作为构建节点」开关与并发上限
6. 【server】【agent】【web-vue】新增 DSL 项目控制台查看运行日志：配置 `config.log` 后可在控制台实时跟踪应用日志

### 🐞 解决BUG、优化功能

1. 【server】修复 docker 资产控制台 6 个接口缺权限校验，工作空间用户可借未分配的资产创建特权容器，现要求系统管理权限
2. 【server】修复 docker 资产与集群列表回显仓库密码；编辑资产时密码留空表示沿用原密码
3. 【server】修复 工作空间「拉取镜像」把资产仓库账号密码发到调用者指定的第三方仓库，现在只在同域时才附加凭据
4. 【web-vue】修复 新建构建选了「发布方式 = 项目」但没选节点项目时，点保存毫无反应，现在会提示「请选择节点项目」
5. 【web-vue】修复 产品内多处提示的菜单路径过时（如「插件端配置」），四个语言包同步更新
6. 【server】【agent】【web-vue】修复 构建只开「版本快照」开关、保留个数留空时快照从未生效，现在 0/空按 3 处理
7. 【server】修复 文件发布任务可跨工作空间指定目标、发布目录可用 `..` 越界写文件，现在按工作空间与父目录校验
8. 【server】修复 反向隧道下所有下载类接口失效，项目文件、备份、日志回溯下载都报参数缺失
9. 【server】修复 文件发布任务创建报「空指针」，并统一 13 处「数据不存在」提示，不再回「Server程序错误」
10. 【server】【web-vue】修复 权限组编辑弹窗打不开（空「执行时段」被前端解析报错），现统一存空数组
11. 【server】修复 镜像导入只校验扩展名（任意文件都提示导入成功），并让未知路由返回 404 而不是 500
12. 【server】修复 操作监控规则不选报警人、项目触发地址传错项目 ID 时返回「空指针」，现在给出明确提示
13. 【server】修复 「同步节点项目」会把节点分发项目删掉（同步一次就消失），现在只清理节点上真实存在的项目
14. 【server】修复 脚本模板可重复添加同名脚本，导致 DSL 项目引用的脚本 ID 悄悄失效；现在重名直接提示
15. 【server】修复 构建「已取消」被随后的退出码覆盖成「失败」，现在取消后到达的终态统一为「已取消」
16. 【server】修复 X.509 证书包只放一张自签名证书时恒报「公钥或者私钥不存在」，现按自签名处理
17. 【agent-java】插件端控制台支持指令不带 projectId（回退连接时的项目），与 Go 插件端对齐
18. 【server】修复 证书列表与列表全部明文回显私钥口令（只读用户也能拿到），现在一律不回显
19. 【server】修复 用户空间绑定查询恒为空（绑定实际挂在权限组上），现在按用户与权限组聚合
20. 【server】修复 项目保存接口静默忽略 `outGivingProject` 却回「修改成功」，现在明确提示需通过节点分发创建
21. 【server】【agent】修复 容器构建缺基础镜像时只回「当前还不支持：xxx」，现在提示缺失镜像名与 `runsOn` 含义
22. 【server】修复 SSH 交互终端建连失败只回「connection timed out」，现在会显示真实原因
23. 【server】【agent】【web-vue】修复 已生成版本快照但项目文件页仍提示「版本快照未开启」，现在有版本即可查看与切换
24. 【server】修复 接口直传「节点构建 + 容器构建」专属参数被静默接受，现在保存时直接拒绝
25. 【web-vue】修复 构建列表与卡片把「节点构建」显示成「本地构建」，现在三种构建方式分别显示

### ⚠️ 升级说明

1. **docker 资产控制台要求系统管理权限**：`/system/assets/docker/*` 六个控制台接口只允许系统管理员；工作空间用户仍可在自己的 docker 菜单操作已分配的资产
2. **仓库密码不再回显**：docker 资产列表、集群列表不再返回 `registryPassword`；编辑时密码留空即沿用原密码
3. **拉取镜像的仓库凭据**：只有镜像地址与资产仓库地址同域时才使用保存的账号密码，其它仓库改为匿名拉取
4. **版本快照保留个数 0 的语义变更**：打开「版本快照」的构建，留空或 0 以前等于关闭，现在按默认 3 个保留；未开启的构建不受影响
5. **新增构建方式「节点构建」，默认不使用**：既有构建仍为本地构建；需把目标机器插件端升级到本版本（Java 插件端不支持）并打开「可作为构建节点」
6. **文件发布校验收紧**：任务目标必须属于当前工作空间，发布二级目录不能越出父目录；同工作空间的正常发布与已保存模板不受影响

------

## 2.11.14.2-beta (2026-11-19)

### 🐣 新增功能

1. 【agent】新增 插件端主动连接服务端的反向连接隧道：插件端只要能出站访问服务端，不再要求服务端直连插件端端口
2. 【server】新增 反向隧道在线状态查询接口（`/tunnel/online`、`/tunnel/status`），可按节点判断是否通过隧道在线
3. 【server】新增 反向隧道默认拒绝未注册节点；开启 `jpom.agent.tunnel.allow-auto-register` 后按上报标识自动创建机器资产
4. 【server】【agent】新增 插件端主动推送节点状态：隧道收到推送后不再轮询，超过 90 秒未更新按无法连接处理
5. 【server】【agent】新增 构建发布版本快照与快速回滚：发布后保留完整版本，回滚只切换本地版本并重启项目
6. 【web-vue】新增 项目文件页「版本」入口：查看、切换、删除版本快照，切换时可选是否重启项目
7. 【server】【agent】新增 版本快照开关 `jpom.project.version-count`（默认 0 关闭）与存放路径配置，可按项目覆盖

### 🐞 解决BUG、优化功能

1. 【web-vue】修复 新增构建弹窗点「保存/保存并构建」没有反应（无请求无提示），现在编辑器未就绪会给出提示
2. 【server】修复 反向代理改写 Host 时在线升级页 WebSocket 被判跨站、提示无权限；新增 `jpom.web.allowed-origins` 可指定对外域名
3. 【server】优化 WebSocket 来源校验失败的提示，明确告知需配置 `jpom.web.allowed-origins` 或让反向代理透传 `Host`
4. 【web-vue】修复 在线升级页 WebSocket 断开后点「更新」没有任何反馈，现在会提示检查 ws 代理
5. 【server】修复 节点/资产状态可能永久显示「正常」，超过约 90 秒未刷新改为显示「检测超时」
6. 【server】修复 SSH/FTP 文件管理的路径穿越：构造的文件名不再能读写授权目录之外的文件
7. 【all】修复 未登录、权限拦截等接口提示中文显示为问号，服务端与 Java 插件端统一按 UTF-8 输出
8. 【agent-java】修正 反向隧道未启用时日志里的配置键前缀写错（实际为 `jpom.tunnel.*`）
9. 【server】修复 docker 构建 `fromTag` 的 SQL 注入，并限制标签只允许镜像名与标签字符
10. 【server】修复 `/oauth2-{provide}` 未授权反射型 XSS，平台标识只接受已启用平台的白名单值
11. 【server】修复 开启反向隧道后项目文件/脚本里含 `&` 的内容保存会被截断
12. 【server】修复 编辑构建仓库时把其它工作空间仓库凭据发到调用者地址，现在按工作空间校验仓库归属

### ⚠️ 升级说明

1. **反向隧道默认关闭**：服务端配置 `jpom.agent.tunnel.key` 并重启才启用；插件端需同时配置 `jpom.tunnel.server-url`、`key`、`machine-id` 三项
2. **反向代理部署**：在线升级页仍提示无权限时，把对外域名配置到 `jpom.web.allowed-origins` 后重启，或让反向代理透传 `Host`
3. **节点状态新增「检测超时」**：超过约 90 秒未刷新不再显示「正常」，属只读折算，无需配置
4. **SSH/FTP 文件管理校验收紧**：文件名、重命名目标与子目录都校验，`..` 越界会被拒绝；正常浏览与上传不受影响
5. **版本快照默认关闭**：不开启不占磁盘；开启后每个版本约占一份产物大小，回滚会覆盖项目目录并保留 `logs`、`temp`
6. **主动推送默认开启（先升级服务端）**：服务端在前升级；插件端可用 `jpom.tunnel.push-enabled: false` 关闭，多服务端部署仍保持拉取
7. **`fromTag` 与 `/oauth2-{provide}` 校验收紧**：`fromTag` 只允许镜像名与标签字符，非法平台标识不再注入首页
8. **仓库编辑校验收紧**：仓库 ID 不属于当前工作空间时直接提示「无效的仓库信息」，不再连接请求里的地址

------

## 2.11.14.1-beta (2026-11-16)

### 🐞 解决BUG、优化功能

1. 【server】修复 2.11.13 起构建「获取分支」时仓库凭证被脱敏置空导致认证失败的问题：分支列表接口改为在工作空间校验后使用不脱敏的仓库查询，HTTP 账号密码与 SSH 私钥重新可用，构建可以正常选择分支（[Gitee issues IKVPL6](https://gitee.com/dromara/Jpom/issues/IKVPL6)）

### ⚠️ 升级说明

1. **影响 2.11.13 / 2.11.14**：这两个版本在构建配置「选择分支」时会提示认证失败（HTTP 为账号密码不正确、SSH 为 Auth fail for methods 'publickey'），无法获取分支列表。升级到 2.11.14.1 后恢复正常，已保存的仓库地址、账号密码与私钥无需重新填写。

------


## 2.11.13.3-beta

### 🐣 新增功能

1. 【mcp】新增 npm 包 jpom-mcp-server（MCP stdio Server，npm 独立发版，当前 0.1.1）：配置 Jpom 地址与长期 token 后，Claude Desktop/Cursor/VS Code/DeepSeek Harness 等 MCP 客户端可查询节点、项目、构建、脚本、资产、监控、分发、系统与审计日志，并支持日志读取/有界实时跟随；默认只读，写操作需显式开启。
2. 【server】发布包默认改为 tar.gz 格式（server/agent 各自 tar.gz + sha1），过渡窗口内同时提供 zip 供旧版本客户端在线升级；Go 插件端 5 平台安装包统一 tar.gz（Windows 也是 tar.gz，内含 `bin/agent.exe`），升级容器不变。

### 🐞 解决BUG、优化功能

1. 【server】修复 SSH 文件管理新建文件/文件夹（`new_file_folder.json`）的命令注入风险：创建动作改为 SFTP 调用（`ChannelSftp.put`/`mkdir`），不再把文件名/路径拼接进远程 shell 命令；文件名同时校验：不能包含 `/`、`\` 与 CR/LF/NUL，且不能为 `.`、`..`。
2. 【mcp】修复 jpom-mcp-server 0.1.0 的 CLI bin 缺少 shebang 导致 `npx jpom-mcp-server` 无法执行的问题（0.1.1 已发布，0.1.0 已在 npm 标记废弃，请升级到 0.1.1+）。

### ⚠️ 升级说明

1. **SSH 文件管理名称校验**：新建文件/文件夹名称不能包含 `/`、`\`、CR/LF/NUL，且不能是 `.` 或 `..`（含点号的普通名称如 `.hidden`、`...` 仍可创建）；包含 `;`、`|`、`&`、`$()` 等字符的名称会按普通文件名创建，不再被 shell 解释。正常的文件创建、上传、重命名不受影响。
2. **发布包格式变化**：server/agent 安装包默认 tar.gz；旧版本（≤ 2.11.13.1）在线升级依赖过渡窗口内的 zip（`legacy_zip` 关闭后仅产 tar.gz）。不再提供合并包 `jpom-<version>.tar.gz`，请分别下载 server/agent 安装包。
3. **Go 升级容器兼容别名下线**：不再生成 `agent-go-<version>-upgrade.jar`（2.11.13.2-beta 升级说明第 4 条所述 linux-amd64 手工上传别名失效），5 平台容器 `agent-go-<version>-upgrade-<os>-<arch>.jar` 已覆盖全部平台；旧版 Server 手工上传请直接选择与节点平台一致的容器。
4. **jpom-mcp-server 为 npm 独立发版**：不随 Jpom 安装包分发，通过 `npx -y jpom-mcp-server` 使用；0.1.0 用户请升级到 0.1.1+。

------


## 2.11.13.2-beta (2026-11-09)

### 🐣 新增功能

1. 【agent-go】新增 Go 语言插件端：单二进制、低内存、免 JDK，兼容 Java 插件端的配置、数据和协议，可在 Java/Go 之间平滑切换。
2. 【server】在线升级支持 Go 插件端：自动识别节点类型与运行平台并下发匹配的升级包，Java 节点升级方式不变。
3. 【agent-go】提供多平台安装包与在线升级包（Linux/macOS 的 amd64、arm64 与 Windows amd64），升级容器按节点平台精确匹配。
4. 【agent-go】支持国际化、Windows/macOS 系统监控、7z 解压、GBK 编码、cron 年份/分组，以及升级失败自动回滚。

### 🐞 解决BUG、优化功能

1. 【all】修复 项目/节点脚本控制台、系统日志等日志监听在频繁打开关闭时，WebSocket 会话与文件监听 Tailer 线程可能未被释放、持续占用内存的问题：会话集合改为并发安全并按会话 ID 去重，watcher 的 add/close/restart 原子化且关闭幂等，关闭后不再接收新会话；发送失败立即移除并关闭会话；切换日志文件时先离线上一个监听；服务端 WebSocket 装饰器缓存与传输层代理缓冲在关闭/发送失败时即时释放
2. 【agent】优化 控制台 WebSocket 会话增加空闲超时（依赖前端 5s 心跳），异常断开（未收到 close 帧）的会话由容器回收；脚本执行会话与执行中缓存增加异常路径兜底清理，避免长期运行后堆内存持续增长导致进程假死/OOM
3. 【server】修复 重装/迁移服务端后“同步节点项目（脚本）”只提示拉取到 N 个、实际更新 0 个的问题：插件端项目/脚本仍带已不存在的旧工作空间时，现在会回退到节点当前工作空间再同步；工作空间仍然存在但不同（共享机器多空间）与 GLOBAL 数据保持原逻辑（[Gitee issues ICH1VK](https://gitee.com/dromara/Jpom/issues/ICH1VK)）
4. 【server】优化 严格构建下 sh 脚本在环境模板之后、用户命令之前注入 `set -e`（bash 下同时 `set -o pipefail`），中间命令或管道失败立即中断构建，不再继续执行后续命令；非严格构建与 Windows 批处理语义保持不变（[Gitee issues ICW9KZ](https://gitee.com/dromara/Jpom/issues/ICW9KZ)）
5. 【server】修复 Gitea/Gogs 的 GET webhook 把 push JSON 作为 `payload` 查询串携带、超过 Tomcat 默认请求行/请求头上限（8KB）导致接口直接返回 400 的问题：放宽 `server.max-http-header-size` 到 64KB（[Gitee issues IDG4PT](https://gitee.com/dromara/Jpom/issues/IDG4PT)）
6. 【web-vue】优化 逻辑节点、项目列表、分发列表的自动刷新：默认关闭（开关仍按用户+表格持久化在浏览器本地），项目列表/分发列表刷新间隔由 5s 调整为 30s，浏览器标签页不可见时暂停自动刷新；项目列表按节点查询运行状态增加防重入与 15s 超时，避免节点离线时请求长期挂起并随刷新叠加，占满同源连接导致同页/同标签其它列表请求 20s 超时（[Gitee issues ICXOGI](https://gitee.com/dromara/Jpom/issues/ICXOGI)）
7. 【server】修复 重置超级管理员密码（`--rest:super_user_pwd`）后新密码仅写入 `logs/server.log`、Windows 无控制台导致用户误以为重置失败的问题：命令执行结果同时输出到标准输出（`logs/stdout.log`/控制台）；超级管理员查询统一为 `systemUser=1`（保留 `parent=sys` 回退兼容旧数据），避免历史数据下静默失败（[Gitee issues IJNJZJ](https://gitee.com/dromara/Jpom/issues/IJNZJZ)）
8. 【agent】优化 远程下载文件保存为 URL 原始文件名（此前保存为随机文件名），Java/Go 插件端行为一致。

### ⚠️ 升级说明

1. **严格构建语义变化**：开启【严格构建】后，sh 构建脚本会在环境模板之后、用户命令之前注入 set -e（bash 同时 set -o pipefail），中间命令或管道中任一命令失败会立即中断，不再继续执行后续命令（此前仅在脚本整体退出码非 0 时才判定失败）。依赖“某条命令失败后继续执行”的严格构建脚本，请在脚本开头显式 set +e 自行管理；非严格构建（推荐用于允许中间命令失败的场景）与 Windows 批处理不受影响。
2. **Gitea/Gogs GET webhook 请求头上限**：新安装包默认 server.max-http-header-size: 65536（64KB）。已安装实例的外部配置文件 conf/application.yml 不会随升级自动覆盖，如仍遇到 Gitea/Gogs GET webhook 400，请在该文件 server: 下增加 max-http-header-size: 65536（或在【系统管理 → 外部配置文件】中重置为默认配置后按需调整），再重启服务端。
3. **列表自动刷新默认值变化**：逻辑节点、项目列表、分发列表的自动刷新默认关闭（此前默认开启），仍可在页面右上角手动开启，并按“用户+表格”持久化在浏览器本地；项目列表/分发列表刷新间隔调整为 30 秒，浏览器标签页不可见时暂停自动刷新。此前已手动开启自动刷新的用户不受影响（本地配置优先）。
4. **Go 插件端（可选新组件）**：安装包与在线升级包按平台区分（linux/darwin 的 amd64、arm64，windows-amd64），升级容器必须与节点平台一致；旧版 Server 手工上传时 linux-amd64 可用 agent-go-<version>-upgrade.jar 兼容别名。Windows 请使用包内 AgentGo.bat，服务托管只保留一种方式（nssm/sc 或手工启动）。
5. **Go 插件端配置提示**：JPOM_SERVICE 与 Java 的 -D 启动参数对 Go 插件端无效；AES 密钥请用环境变量 JPOM_ENCRYPT_AES_KEY（与服务端一致），升级后拉起由 systemd/nssm 配置负责。
6. **Java 插件端远程下载文件名变化**：远程下载的文件现在按 URL 原始文件名保存（此前为随机文件名）；如同名文件已存在会使用随机名回退。
------


## 2.11.13.1-beta (2026-11-09)

### 🐣 新增功能


### 🐞 解决BUG、优化功能

1. 【server】修复 文件中心下载接口未认证 SQL 注入风险：Hutool 会把查询参数值解析为 SQL 条件表达式（如 `token=is not null` 绕过别名+token 校验），`sort` 参数可注入原生 ORDER BY，且数据库异常会把完整 SQL 回显给客户端；现在查询 Bean 值统一使用占位符绑定，`sort`/`filter_*` 增加字段白名单，token 增加格式校验，并修复别名下载可跨文件读取的越权问题
2. 【server】修复 通用分页查询的 `:in` 过滤字段（如 `workspaceId:in`）在字段白名单校验前未剥离后缀而被静默丢弃的问题，避免工作空间隔离条件失效导致项目列表、节点脚本列表、文件中心（含触发器 token）、证书、仓库、环境变量（明文值）等数据跨工作空间串显/泄露
3. 【server】修复 权限拦截器在处理器方法缺少 `@Feature` 时静默放行的问题：属于权限管理模块的控制器改为 fail-closed，并补齐证书导出等接口的方法级权限声明（证书导出需要 `DOWNLOAD` 权限），避免未授权用户直达敏感业务接口
4. 【server】修复 WebSocket 鉴权降级：握手改用登录会话（HttpOnly Cookie）认证，不再仅凭 URL 中的密码摘要 `userId` 通过校验；补充禁用账号校验、IP 白名单与 Origin 同源校验，避免绕过 HTTP 侧拦截器；同时修复 `system_log` 及项目日志 WebSocket 日志文件名路径穿越（含符号链接逃逸），服务端与插件端同步修复
5. 【server】加固 工作空间强制过滤与导出范围：客户端伪造 `workspaceId`/`workspaceId:in`/`%workspaceId%` 等同字段参数不再能覆盖服务端强制的工作空间条件；项目导出、仓库导出改为仅导出“当前工作空间 + GLOBAL”，仓库分组下拉与 SSH 终端执行日志列表按工作空间过滤；非时间字段的 `xxx[0]`/`xxx[1]` 过滤参数不再导致 500
6. 【web-vue】修复 触发器/构建说明文案中的 JSON 大括号被前端国际化组件误判为插值占位符、打开相关弹窗时控制台报 `SyntaxError: Invalid token in placeholder` 的问题（文案改为转义输出大括号，显示内容不变）
7. 【all】修复 数据库异常响应回显完整 SQL/列名/表名的信息暴露问题：数据库类异常统一返回通用错误文案，完整异常堆栈仅记录在服务端日志（正常业务/参数/权限异常提示不受影响）


### ⚠️ 升级说明

1. **权限收紧（需要管理员确认）**：以下接口现在要求对应工作空间的方法权限（此前仅有登录/节点数据权限即可访问），升级后如提示“没有对应管理权限”，请到【用户管理 → 权限组】为相关用户的工作空间勾选对应权限；超级管理员不受影响：
   - 证书管理 → 证书导出：需要 `DOWNLOAD`（下载）权限；
   - 节点项目文件备份：下载需要 `DOWNLOAD`，删除需要 `DEL`，创建/恢复备份需要 `EDIT`。
2. **列表数据范围恢复**：项目列表、节点脚本列表、文件中心、静态文件存储、证书、仓库、脚本列表/执行记录、环境变量等“全局/工作空间共享”列表恢复为仅展示**当前工作空间 + 全局（GLOBAL）**数据；此前因工作空间过滤条件失效会显示其他工作空间数据（本次为安全修复，非故障）。
3. **触发器 token 格式校验**：文件下载、构建/脚本/SSH/项目/环境变量等触发器 token 仅接受**字母数字 6~128 位**；标准 32 位十六进制（当前版本）和历史 10 位字母数字 token 兼容。若仍在使用更早期非标准格式 token 且升级后提示无效，请重置该触发器 token。
4. **文件中心下载接口参数语义**：
   - `sort` 仅接受文件记录的真实字段（如 `createTimeMillis:desc`），非法字段会被忽略；
   - `filter_*` 仅接受真实字段，非法字段/非法值会被忽略（不再返回 500）；
   - 按别名下载时按“别名 + token”精确匹配；同一别名对应多个文件时，以 token 实际绑定的记录为准。
5. **错误提示变化**：非法或无权限 token 会提前返回“token 错误或已失效”；按别名下载且过滤条件无匹配时，当前也会提示“token 错误或已失效”（已记录为后续体验优化项，不影响功能）。
6. **无数据库表结构/字段变更**，无需手工迁移；升级前仍建议按惯例备份 `data`/`conf`。
7. **WebSocket 鉴权与日志安全收紧**：
   - WebSocket 改用登录会话（HttpOnly Cookie）认证，不再支持在 URL 中传 `userId=密码摘要`；前端已同步适配，升级后建议刷新页面；**自定义 WebSocket 客户端**需先登录或调用任意接口获取会话 Cookie，并按与页面同源的 `Origin` 连接；非浏览器客户端也可改用 `Authorization`（JWT）或 `JPOM-USER-TOKEN`（长期 token）请求头认证。
   - WebSocket 现在同样受 IP 访问限制；**禁用账号无法建立新的 WebSocket 连接**；已经建立的连接不会因账号随后被禁用而立即断开（重连时会校验）。
   - 系统日志、插件端日志、项目日志的 WebSocket 日志文件名限制在日志/项目目录内，防止路径穿越与符号链接逃逸；若自定义日志文件不在默认日志/项目目录，可能无法通过 WebSocket 实时查看（安全收紧）。
   - 反向代理需保留 `Host`（或设置 `X-Forwarded-Host`）并允许 WebSocket Upgrade；否则同源校验可能拒绝连接（浏览器直连/常规 Nginx 反代无需额外配置）。
8. **导出与空间过滤范围变化（需要管理员确认）**：
   - 【节点&项目 → 项目列表】导出、【在线构建 → 仓库信息】导出：仅导出**当前工作空间 + GLOBAL**数据（此前不受当前空间限制）；需要其它空间数据时请切换工作空间后分别导出；
   - 仓库分组下拉、SSH 终端执行日志列表现在按当前工作空间过滤（系统管理员同样受当前空间约束）；
   - 节点数据权限校验在服务端缓存未同步/数据不存在时由“放行”改为“拒绝”（fail-closed）：刚创建或同步数据后立即操作如提示无对应权限，请稍后重试或刷新页面；
   - 非时间字段带 `[0]`/`[1]` 的过滤参数将被忽略（不再返回 500）。
9. **数据库异常提示变化**：数据库类异常统一返回通用错误提示，不再在接口响应中展示 SQL/列名/表名等细节；排查时请查看服务端日志（完整堆栈仍会记录）。正常业务/参数/权限异常提示不变。


------

## 2.11.12.3-beta (2026-11-07)

### 🐣 新增功能

1. 【server】新增 容器构建 java 插件支持 JDK 21、25（#114）
2. 【server】新增 仓库导入支持 GitLab 私人令牌方式，可直接使用 token 拉取项目（[Gitee issues I9AZSS](https://gitee.com/dromara/Jpom/issues/I9AZSS)）

### 🐞 解决BUG、优化功能

1. 【all】升级 fastjson2 及 fastjson1 兼容包到 2.0.66，修复 fastjson2 AutoType 哈希碰撞绕过导致的远程代码执行风险（影响 fastjson2 ≤2.0.62，QVD-2026-45876；openapi 批量接口在鉴权前会解析请求体）
2. 【all】修复 后端参数校验失败时直接返回 i18n key 未翻译的问题（例如节点注册接口 `workspaceId` 为空时会提示 `i18n.workspace_id_required.c967`），现在按请求语言返回提示文案
3. 【all】优化 补全后端 i18n 遗漏：构建差异检查、JWT 密钥、可信代理、数据库初始化/备份/导入、达梦列 SQL 长度、节点注册错误等 31 处提示与日志支持多语言（新增/补登记 19 个 key，同步 4 种语言），并修正登录验证码提示 key 未登记 words.json、后缀不符合规范的问题
4. 【all】修复 管理脚本通过 `sh xxx.sh` 调用时报语法错误的问题，脚本自动切换到 bash 执行（[Gitee issues IC20RL](https://gitee.com/dromara/Jpom/issues/IC20RL)）
5. 【server】修复 终端在空命令行按退格、方向键等按键时数组越界的问题（#109）
6. 【server】优化 容器构建 runsOn 镜像构建失败时输出明确错误并中断构建，避免后续流程只报 `404 No such image`（#103）
7. 【server】修复 构建产物目录配置为绝对路径时构建列表接口 500 的问题（[Gitee issues IA6VM8](https://gitee.com/dromara/Jpom/issues/IA6VM8)）
8. 【server】优化 构建记录仓库提交说明字段长度加宽至 1000，避免较长提交信息写入失败（[Gitee issues ID35HQ](https://gitee.com/dromara/Jpom/issues/ID35HQ)）
9. 【server】修复 构建配置别名缺少规则校验提示的问题（[Gitee issues IBI5AF](https://gitee.com/dromara/Jpom/issues/IBI5AF)）
10. 【server】修复 权限组工作空间穿梭窗勾选计数错误的问题（[Gitee issues IBHK0I](https://gitee.com/dromara/Jpom/issues/IBHK0I)）

------

## 2.11.12.2-beta (2026-11-02)

### 🐣 新增功能

1. 【server】新增 差异构建支持配置监听路径、排除路径（Ant 风格通配），仅当变更文件匹配规则时才触发构建（感谢@凉拌西瓜 [Gitee pr 295](https://gitee.com/dromara/Jpom/pulls/295) ）
2. 【server】新增 项目文件列表支持分页展示，可切换每页条数（感谢@Justubborn [Gitee pr 294](https://gitee.com/dromara/Jpom/pulls/294) ）

### 🐞 解决BUG、优化功能

1. 【server】修复 跨工作空间越权访问问题：Docker、SSH 命令、构建仓库、SSH/FTP 文件、监控、节点项目与节点分发等接口未校验资产所属工作空间（#115 #119 #120，CVE-2026-91993、CVE-2026-111605）
2. 【server】修复 用户身份校验（checkUser）将入参解析为查询条件，可能被利用匹配任意用户的越权风险（#121，CVE-2026-120201）
3. 【server】修复 系统初始化接口缺少用户名、密码参数校验，可能被绕过初始化的问题
4. 【server】修复 数据库查询条件注入风险：主键条件以及分页过滤、排序字段统一使用占位符绑定和字段名白名单校验
5. 【all】升级 Tomcat 9.0.123、JGit、BouncyCastle、commons-lang3 等依赖，修复已知安全漏洞（#118；#116 已评估为不受影响）
6. 【all】优化 下载中心域名由 `d.jpom.download` 切换为 `d2.jpom.download`
7. 【server】优化 节点监控异常通知内容不再包含完整异常堆栈，仅保留错误信息，减少正式环境无效日志（感谢@Robot [Gitee pr 293](https://gitee.com/dromara/Jpom/pulls/293) ）
8. 【server】修复 JWT 签名密钥未配置时回退到源码公开固定值的问题：现在首次启动自动生成随机密钥并持久化到 `<data>/.jwt-key`（权限 600），空白配置也视为未配置；建议显式配置至少 32 位随机 `jpom.user.token-jwt-key`
9. 【server】修复 客户端可通过伪造 `X-Forwarded-For` / `X-Real-IP` 绕过 IP 白名单和登录 IP 失败锁定的问题：新增可信代理配置 `jpom.web.trusted-proxies`（默认仅信任本机回环），统一 IP 解析并在存在 IPv4 白名单时拒绝非 IPv4 客户端
10. 【agent】修复 Agent 未配置授权密码时把自动生成的明文密码写入日志的问题：日志不再输出密码，`data/agent_authorize.json` 权限收紧为 600
11. 【server】修复 `/tools/net-ping`、`/tools/net-telnet`、`/tools/ip-list` 缺少功能权限、任意登录用户可做服务端网络探测和网卡信息读取的问题：现在要求系统管理员权限，并限制端口/超时、增加操作日志；普通用户仍可使用 Cron 工具
12. 【server】修复 登录验证码可被空串绕过、账号不存在与密码错误返回码不同导致账号枚举的问题：验证码校验前移并改为一次性、5 分钟有效，账号不存在与密码错误统一返回 501

### ⚠️ 升级说明

1. 未配置 `jpom.user.token-jwt-key` 的部署升级后会自动生成 `<data>/.jwt-key`，旧登录 token 将失效，用户需要重新登录；集群部署请为所有节点显式配置相同的 key。
2. 反向代理不在本机时，请将代理地址配置到 `jpom.web.trusted-proxies`，否则 IP 白名单和登录 IP 锁定将看到代理 IP（这是安全收紧，不是故障）。
3. `/tools/net-ping`、`/tools/net-telnet`、`/tools/ip-list` 现在仅系统管理员可访问，普通用户菜单会隐藏；验证码失败或过期后需要重新获取。

------

## 2.11.12.1-beta

### 🐣 新增功能

1. 【server】新增 数据库支持使用达梦数据库（感谢[@wxyShine](https://gitee.com/wxyShine) ）
2. 【server】新增 FTP 管理，文件查看和构建发布方式新增 FTP 支持

### 🐞 解决BUG、优化功能

1. 【server】优化 数据库表支持配置前缀 `jpom.db.table-prefix` （感谢@ccx2480）
2. 【server】修复 终端输入命令，按Backspace 会退出终端（感谢[@dgs](https://gitee.com/dgs0924) [Gitee issues ICA57K](https://gitee.com/dromara/Jpom/issues/ICA57K) ）
3. 【server】优化 脚本日志和 SSH 命令日志支持批量删除（感谢[@lin_yeqi](https://gitee.com/lin_yeqi) [Gitee issues IBIM6W](https://gitee.com/dromara/Jpom/issues/IBIM6W) ）
4. 【server】修复 表格自定义列在部分字段不生效情况
5. 【server】优化 构建发布方式中 Docker 镜像支持配置网络模式（感谢@酱总）

------

## 2.11.11.4-beta (2025-05-06)

### 🐣 新增功能

1. 【server】新增 远程安装时的授权码支持（感谢@奇奇）

### 🐞 解决BUG、优化功能

1. 【server】修复 SSH控制台输入Control + R后无法记录日志的问题
2. 【server】优化 容器构建镜像新增 [毫秒镜像](https://1ms.run/) 临时仓库
3. 【all】优化 修改 tomcat版本到9.0.99安全版本 （感谢@[龙猫](https://gitee.com/woyeshimao) [Gitee pr 292](https://gitee.com/dromara/Jpom/pulls/292)）

------

## 2.11.11.3-beta (2025-01-10)

### 🐞 解决BUG、优化功能

1. 【server】优化 构建页面保存按钮使用 loading （感谢[@hhh](https://gitee.com/who9264) [Gitee issues IBD8WF](https://gitee.com/dromara/Jpom/issues/IBD8WF) ）
2. 【server】优化 SSH 文件列表支持跟随目录排序
3. 【server】优化 用户操作日志记录表中用户 id 长度不够照成登录失败问题（感谢[@Halo](https://gitee.com/halo-lmf) [Gitee issues IBFNKE](https://gitee.com/dromara/Jpom/issues/IBFNKE) ）
4. 【agent】优化 DSL 项目备份支持配置开启或者关闭差异备份（默认使用差异备份：仅备份变动过的文件）（感谢[@ercats](https://gitee.com/ercats) [Gitee issues IBF73J](https://gitee.com/dromara/Jpom/issues/IBF73J) ）
5. 【server】优化 构建 webhook 新增 git 的提交id和提交信息参数（感谢[@皮儿卡啦没有丘](https://gitee.com/Aimeia) [Gitee issues IBDEU0](https://gitee.com/dromara/Jpom/issues/IBDEU0) ）
6. 【server】优化 文件中心发布文件支持保存为模板方便后续使用（感谢[@lin_yeqi](https://gitee.com/lin_yeqi) [Gitee issues IB2FRF](https://gitee.com/dromara/Jpom/issues/IB2FRF) ）

------

## 2.11.11.2-beta (2024-12-26)

### 🐣 新增功能

1. 【all】升级 hutool 版本
2. 【server】新增 服务端在线升级页面支持配置下载授权码，方便国内用户使用全速 CDN

### 🐞 解决BUG、优化功能

1. 【server】修复 ssh文件管理显示错位（感谢[@lin_yeqi](https://gitee.com/lin_yeqi) [Gitee issues IB98AU](https://gitee.com/dromara/Jpom/issues/IB98AU) ）

------

## 2.11.11.1-beta (2024-12-03)

### 🐣 新增功能

1. 【server】新增 支持使用 TOPIAM 企业数字身份管控平台登录（oauth2）

------

## 2.11.10.2-beta (2024-12-02)

### 🐞 解决BUG、优化功能

1. 【server】修复 容器构建自定义插件，环境变量不匹配问题（感谢[@杨晓龙](https://gitee.com/pubresyang) [Gitee pr 285](https://gitee.com/dromara/Jpom/pulls/285) ）
2. 【agent】优化 项目日志文件编码格式支持独立配置（感谢[@不渡](https://gitee.com/zhangjxing) [Gitee issues IB3DCP](https://gitee.com/dromara/Jpom/issues/IB3DCP) ）
3. 【all】优化 使用默认语言时增加判断所在时区来识别中文环境
4. 【all】升级 fastjson 依赖版本

------

## 2.11.10.1-beta (2024-11-21)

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

------

## 2.11.9.3-beta (2024-09-02)

### 🐞 解决BUG、优化功能

1. 【server】优化 构建 webhook 携带工作空间和集群id参数（workspaceId、clusterInfoId、workspaceName）（感谢@🦁子）
2. 【server】修复 构建命令引用脚本时相关脚本引用脚本库未生效问题（感谢@木迷榖）
3. 【server】优化 构建命令、本地发布命令支持直接引起脚本库（`G@("xx")` xx 为脚本标记）
4. 【server】修复 构建时日志记录器异常关闭未提示并且构建状态未修改（感谢@陈晨🍊）
5. 【server】优化 构建日志弹窗支持查看可用环境变量
6. 【server】优化 构建支持查看可用环境变量（感谢[@慌i](https://gitee.com/L_FaN) [Gitee issues IALAUW](https://gitee.com/dromara/Jpom/issues/IALAUW) ）
7. 【server】升级 mysql 驱动版本到 8.2.0
8. 【server】优化 ssh docker 独立配置是否需要 sudo 执行
9. 【server】修复 ssh docker 选型固定只有最新 10 条调整为搜索下拉（@山上雪）

------

## 2.11.9.2-beta (2024-08-22)

### 🐞 解决BUG、优化功能

1. 【server】修复 git仓库账号/密码包含特殊符号导致系统Git工具无法成功认证的问题（感谢@🇩）
2. 【server】修复 SSH 分片上传极大概率上传失败问题（感谢@勤思·、@张飞鸿）
3. 【all】升级 hutool、logback、tomcat 版本
4. 【server】优化 时长格式化工具支持 i18n 国际化
5. 【server】修复 终端日志处理字节'7'导致的日志补全记录不全 （感谢@[adao](https://github.com/YazaiHu) [Github issues 91](https://github.com/dromara/Jpom/issues/91) ）
6. 【server】升级 spring 包到 5.3.39 修复漏洞 CVE-2024-38808，CVE-2024-38809（感谢@[龙猫](https://gitee.com/woyeshimao)）[Gitee Pr 281](https://gitee.com/dromara/Jpom/pulls/281)

------

## 2.11.9.1-beta (2024-08-08)

### 🐣 新增功能

1. 【server】新增 项目监控新增沉默时间配置，避免报警后不再触发报警

### 🐞 解决BUG、优化功能

1. 【all】修复 多会话使用文件跟踪器可能出现多个线程未关闭问题（感谢[@沐剑屏](https://gitee.com/MuJianPing) [Gitee issues IAI0I1](https://gitee.com/dromara/Jpom/issues/IAI0I1) ）
2. 【all】修复 windows 管理脚本在 JDK 1.8 无法正常启动（感谢@流浪的墨染青衫、@LL）
3. 【server】修复 多个工作空间分组后子工作空间层级异常造成不能正常使用
4. 【server】修复 监控日志标题字段长度太短在英语模式下字段异常（感谢@Deer）
5. 【server】优化 监控新增使用语言来实现通知消息国际化

------

## 2.11.8.5-beta (2024-08-02)

### 🐞 解决BUG、优化功能

1. 【server】优化 更多组件的页面层级问题，避免层级错乱无法正常使用页面相关功能
2. 【server】修复 容器构建 DSL 配置示例错乱

------

## 2.11.8.4-beta (2024-07-25)

### 🐞 解决BUG、优化功能

1. 【server】优化 登录验证码去除易混淆字母（oO0、lL1、q9Q、pP）
2. 【server】修复 批量构建引起环境变量丢失问题（感谢@[xieliangza](https://github.com/xieliangza) [Github issues 88](https://github.com/dromara/Jpom/issues/88) ）
3. 【all】优化 解析 HTTP `Accept-Language` 请求头支持多语言最高优先级
4. 【server】修复 页面未刷新情况下打开弹窗次数过多不能提示窗口层级太低（感谢[@lin_yeqi](https://gitee.com/lin_yeqi) [Gitee issues IAEBUZ](https://gitee.com/dromara/Jpom/issues/IAEBUZ) ）
5. 【server】优化 分发日志显示关联数据信息（感谢[@pumpkinor](https://gitee.com/pumpkinor) [Gitee issues IAF7IV](https://gitee.com/dromara/Jpom/issues/IAF7IV) ）
6. 【server】优化 分发文件使用文件中心或者静态文件上传至节点使用实际文件名（感谢[@pumpkinor](https://gitee.com/pumpkinor) [Gitee issues IAF7GD](https://gitee.com/dromara/Jpom/issues/IAF7GD) ）
7. 【server】优化 SSH 文件管理支持浏览器分片上传（感谢[@超人那个超i](https://gitee.com/chao_a) [Gitee issues IAD9W4](https://gitee.com/dromara/Jpom/issues/IAD9W4) ）
8. 【all】优化 管理脚本判断 JDK9+ 自动添加解除限制反射参数：--add-opens=xxxx

------

## 2.11.8.3-beta (2024-07-05)

### 🐞 解决BUG、优化功能

1. 【server】修复 淘汰 javax.security.cert.X509Certificate（感谢[@Jie](https://github.com/index-jie) [Github issues 84](https://github.com/dromara/Jpom/issues/86) ）
2. 【all】优化 启动控制台日志完善 i18n
3. 【server】修复 证书删除后弹窗未正常关闭

------

## 2.11.8.2-beta (2024-07-04)

### 🐞 解决BUG、优化功能

1. 【server】修复 非管理员用户无法使用脚本库数据（感谢[@丁炳坤](https://gitee.com/dbk12138) [Gitee issues IA8ZKP](https://gitee.com/dromara/Jpom/issues/IA8ZKP) ）
2. 【server】修复 构建编辑页面未输入构建命令提示错误（感谢[@yt](https://gitee.com/a1127583020) [Gitee issues IAAI8D](https://gitee.com/dromara/Jpom/issues/IAAI8D) ）
3. 【server】优化 构建容器镜像支持推送到远程仓库后自动删除本地镜像（感谢 [@爱琳琳真是太好了](https://gitee.com/qiqi513_admin) [Gitee issues IA6UBO](https://gitee.com/dromara/Jpom/issues/IA6UBO) ）

------

## 2.11.8.1-beta (2024-07-03)

### 🐞 解决BUG、优化功能

1. 【server】修复 静态文件扫描到空时更新数据库异常（感谢[@blackcat](https://gitee.com/kylin_lawliet) [Gitee issues IA6UO0](https://gitee.com/dromara/Jpom/issues/IA6UO0) ）
2. 【server】修复 SSH命令行操作日志支持更全展示（感谢[@beens](https://gitee.com/beens) [Gitee issues IA6P3J](https://gitee.com/dromara/Jpom/issues/IA6P3J) ）
3. 【all】优化 升级 hutool、oshi、mwiede-jsch、fastjson2 版本

------

## 2.11.7.1-beta (2024-06-20)

### 🐞 解决BUG、优化功能

1. 【server】修复 操作确认交互弹窗层级过低无法正常显示使用（感谢@ccx2480）

------

## 2.11.6.6-beta (2024-06-19)

### 🐣 新增功能

1. 【all】新增 国际化语言支持：繁體中文（中國香港）、繁體中文（中國臺灣）

### ⚠️ 注意

- 前端国际化翻译程度：98%
- 后端已翻译语言可以度：95%（部分异步执行日志等目前未支持）

------

## 2.11.6.5-beta (2024-06-17)

### 🐣 新增功能

1. 【server】新增 服务端脚本、SSH 脚本支持引用全局脚本库（`G@("xx")` xx 为脚本标记）
2. 【agent】新增 节点脚本支持引用全局脚本库（`G@("xx")` xx 为脚本标记）

### 🐞 解决BUG、优化功能

1. 【agent】修复 不同工作空间下同一个机器节点相同的项目ID的项目数据被覆盖（感谢@小朱）
2. 【agent】优化 DSL 项目支持引用脚本库中的脚本（G@xxxx）xxxx 为脚本标记
3. 【all】优化 新增系统语言配置 `jpom.system.lang`
4. 【server】优化 前端紧凑模式在浅色模式下也生效

### ⚠️ 注意

- 前端国际化翻译程度：90%
- 后端已翻译语言可以度：80%（部分异步执行日志等目前未支持）

后端日志国际化需要新增或者修改 `jpom.system.lang` 配置项

------

## 2.11.6.4-beta (2024-06-14)

### 🐣 新增功能

1. 【all】新增 支持 i18n 语言国际化（zh-CN、en-US）

### ⚠️ 注意

#### 翻译进度

- 前端国际化翻译程度：80%
- 后端国际化翻译程度：90%

#### 使用程度

- 前端已翻译语言可以度：100%
- 后端已翻译语言可以度：60%（后端日志、异步执行日志等目前未支持）

### 🤝致谢

感谢 [@a20070322](https://gitee.com/a20070322) / Controllers 大佬贡献 Jpom 前端 i18n 工具。

------

## 2.11.6.3-beta (2024-06-14)

### 🐣 新增功能

1. 【agent】新增 全局脚本库（DSL 项目可引用）

### 🐞 解决BUG、优化功能

1. 【server】修复 gogs 仓库令牌导入异常（感谢@张飞鸿）
2. 【server】修复 自定义仓库令牌导入后页面异常（感谢@张飞鸿）

------

## 2.11.6.2-beta (2024-06-06)

### 🐞 解决BUG、优化功能

1. 【server】修复 没有端口的容器重建页面异常（感谢@冰淇淋还是冰激凌）
2. 【server】修复 工作空间菜单配置错误（感谢@Again... .）
3. 【server】优化 ssh 管理独立 tab 页面使用默认的字符串排序
4. 【server】修复 服务端脚本无法执行、参数值描述不对应（感谢@冰淇淋还是冰激凌）

------

## 2.11.6.1-beta (2024-06-04)

### 🐣 新增功能

1. 【agent】新增 项目文件支持快捷复制到当前文件夹
2. 【agent】新增 项目文件夹支持快捷压缩（感谢[@yiziyu](https://gitee.com/yiziyu) [Gitee issues I9737L](https://gitee.com/dromara/Jpom/issues/I9737L) ）

### 🐞 解决BUG、优化功能

1. 【server】优化 部分参数、环境变量配置交互优化取消文本输入框采用标签模式（感谢@湘江夜色）
2. 【server】修复 部分页面中文描述未正常显示
3. 【server】优化 文件发布支持选择脚本模板（感谢[@linCodeTest](https://gitee.com/linWorld) [Gitee issues I9P0EU](https://gitee.com/dromara/Jpom/issues/I9P0EU) ）
4. 【server】优化 升级 postgresql 版本（感谢@ʟᴊx💎💎）
5. 【server】修复 机器相关授权配置文件后缀输入框未正常显示（@感谢@ccx2480）

------

## 2.11.5.2-beta (2024-05-30)

### 🐞 解决BUG、优化功能

1. 【server】优化 自动续签采用无感模式（感谢@湘江夜色）
2. 【server】优化 容器构建执行配置自定义 host 参数（感谢@冰淇淋还是冰激凌）
3. 【all】升级 tomcat、yaml 版本（感谢@佳驰）
4. 【all】升级 bcprov-jdk18on 版本

------

## 2.11.5.1-beta (2024-04-30)

### 🐣 新增功能

1. 【agent】新增 项目支持配置禁止扫描目录避免大目录页面超时（感谢@我）

------

## 2.11.5.0-beta (2024-04-29)

### 🐣 新增功能

1. 【all】新增 自由脚本方便调试机器节点

### 🐞 解决BUG、优化功能

1. 【server】修复 资产管理 SSH 配置禁用命令无法回显（感谢@zhangw）
2. 【server】修复 资产管理 SSH 未配置授权目录时 NPE （感谢[@Anley](https://gitee.com/MrAnley) [Gitee issues I9J17G](https://gitee.com/dromara/Jpom/issues/I9J17G) ）
3. 【agent】优化 监控机器网络流程支持配置排除网卡或者仅统计对应的网卡
4. 【server】修复 退出登录时页面会提示需要登录相关信息
5. 【server】优化 页面检测新版本判断是否加入 beta
6. 【agent】优化 添加数据记录修改人（感谢[@陈旭](https://gitee.com/chenxu8989) [Gitee issues I9JSY7](https://gitee.com/dromara/Jpom/issues/I9JSY7) ）
7. 【server】优化 插件端注册到服务端，网络测试支持 ping + telnet （感谢@泊凉青川）

------

## 2.11.4.2-beta (2024-04-22)

### 🐣 新增功能

1. 【server】新增 发布系统公告

### 🐞 解决BUG、优化功能

1. 【server】升级 前端组件版本
2. 【all】优化 管理脚本删除 `-XX:-UseBiasedLocking` 使其能在高版本 jdk 运行
3. 【server】修复 构建列表卡片模式按钮文字错乱
4. 【server】修复 项目列表和逻辑节点卡片视图冲突
5. 【server】修复 docker管理新增docker选择证书界面权重异常 （感谢[@伤感的风铃草](https://gitee.com/bwy-flc) [Gitee issues I9GYVA](https://gitee.com/dromara/Jpom/issues/I9GYVA) ）
6. 【server】修复 系统管理中用户管理中登录日志无法筛选
7. 【server】优化 用户登录记录操作日志（保证操作监控能记录）
8. 【server】修复 系统管理中用户登录日志无法分页
9. 【server】优化 Oauth2 支持配置创建账号配置权限组
10. 【server】修复 文件发布权限为执行权限、文件发布记录删除无记录日志 （感谢@蓝枫）

------

## 2.11.4.1-beta (2024-04-12)

### 🐞 解决BUG、优化功能

1. 【server】优化 构建相关页面无法正常打开
2. 【server】优化 Git 仓库地址不正确相关提示更准确（感谢@易自玉）

------

## 2.11.4.0-beta (2024-04-12)

### 🐣 新增功能

1. 【server】新增 Oauth2 新增【飞书账号】、【自建 Gitlab】登录（感谢[@鸡皮蒜毛与鸡毛蒜皮](https://gitee.com/cuia) [Gitee issues I9ELGS](https://gitee.com/dromara/Jpom/issues/I9ELGS) ）
2. 【server】新增 Oauth2 新增企业微信登录

### 🐞 解决BUG、优化功能

1. 【server】优化 oauth2 第三方平台登录解析用户名将依次尝试：平台用户名、邮箱、uuid
2. 【server】修复 无法查询到分组信息（页面下拉框）（感谢[@Robot](https://gitee.com/robot1937) [Gitee issues I9FN9U](https://gitee.com/dromara/Jpom/issues/I9FN9U) ）
3. 【all】升级 hutool 版本
4. 【server】修复 修复孤独数据描述错别字（感谢[@cuiyongsheng](https://github.com/Cuiys1458) [Github issues 77](https://github.com/dromara/Jpom/issues/77) ）
5. 【server】修复 前端地址栏输入二级路径 404 页面卡死问题

------

## 2.11.3.2-beta (2024-04-07)

### 🐣 新增功能

1. 【server】新增 Oauth2 新增钉钉扫码登录

### 🐞 解决BUG、优化功能

1. 【agent】优化 DSL 项目支持配置在特定目录执行脚本（run.execPath）
2. 【agent】优化 管理脚本 -Xss 默认值修改为 512k（感谢@Again... ）
3. 【server】优化 管理脚本 -Xss 默认值修改为 1024k（感谢@Again... ）
4. 【server】优化 声明使用开源软件列表、增加本软件开源协议声明

------

## 2.11.3.1-beta (2024-04-02)

### 🐣 新增功能

1. 【server】新增 数据库支持 *mariadb*

### 🐞 解决BUG、优化功能

1. 【server】修复 无法查询到分组信息（页面下拉框）（感谢@猫猫向钱跑）
2. 【server】修复 【项目文件管理远程下载】、【镜像创建容器】确认按钮无法使用（感谢@猫猫向钱跑）
3. 【server】修改 资产管理机器管理删除按钮无法正常使用（感谢@🇩）
4. 【server】修复 SSH 面板文件管理无法正常切换（感谢@勤思·）
5. 【server】优化 部分页面在火狐浏览器无法正常打开（感谢[@sparkarvin](https://gitee.com/arvinlovegood_admin) [Gitee issues I96IOA](https://gitee.com/dromara/Jpom/issues/I96IOA) ）
   （感谢[@a20070322](https://gitee.com/a20070322) [Gitee Pr 221](https://gitee.com/dromara/Jpom/pulls/221)  ）

------

## 2.11.3.0-beta (2024-03-21)

### 🐣 新增功能

1. 【server】新增 数据库支持 *postgresql* （感谢[@王先生](https://gitee.com/whz_gmg1)）[Gitee Pr 223](https://gitee.com/dromara/Jpom/pulls/223)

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

------

## 2.11.2.3 (2024-02-29)

### 🐞 解决BUG、优化功能

1. 【server】优化 系统文件占用空间统计周期调整为每天2次（感谢[@singlethread](https://gitee.com/zengwei_joni) [Gitee issues I9302U](https://gitee.com/dromara/Jpom/issues/I9302U) ）
2. 【server】优化 支持配置前端所有参数编码来规避部分安全规则检查（感谢[@zhaozxc2010](https://gitee.com/zhaozxc2010) [Gitee issues I8Z1VJ](https://gitee.com/dromara/Jpom/issues/I8Z1VJ) ）
3. 【server】优化 上传文件空文件提示文件路径（感谢[@SchuckBate](https://gitee.com/skBate) [Gitee issues I93FI6](https://gitee.com/dromara/Jpom/issues/I93FI6) ）
4. 【server】优化 监听日志文件消息发送失败后自动移除会话（感谢[@singlethread](https://gitee.com/zengwei_joni) [Gitee issues I93ZFX](https://gitee.com/dromara/Jpom/issues/I93ZFX) ）
5. 【server】优化 容器构建产物为文件时保存路径层级错误（感谢[@vfhky](https://github.com/vfhky) [Github Pr 71](https://github.com/dromara/Jpom/pull/71) ）

------

## 2.11.2.2 (2024-02-22)

### 🐞 解决BUG、优化功能

1. 【server】优化 升级 docker-java、jgit 版本
2. 【all】优化 升级 commons-compress 版本
3. 【agent】优化 升级 oshi 版本
4. 【server】优化 新增配置节点 websocket 通讯消息大小限制（jpom.node.web-socket-message-size-limit）（感谢@长弘）

------

## 2.11.2.1 (2024-02-19)

### 🐞 解决BUG、优化功能

1. 【server】优化 构建代码未变动流程打断触发器未传入原因（statusMsg）（感谢@烛孩）
2. 【server】修复 项目控制台日志删除弹窗未能正常关闭（感谢@%）
3. 【server】修复 脚本日志时间筛选不生效（感谢[@zhaozxc2010](https://gitee.com/zhaozxc2010) [Gitee issues I8ZNKL](https://gitee.com/dromara/Jpom/issues/I8ZNKL) ）
4. 【server】优化 页面左侧菜单固定悬浮不跟随屏幕滚动条滚动（感谢[@a20070322](https://gitee.com/a20070322) [Gitee issues I8ZOOB](https://gitee.com/dromara/Jpom/issues/I8ZOOB) / [Gitee Pr 201](https://gitee.com/dromara/Jpom/pulls/201) ）
5. 【server】优化 新增机器节点提示未选择协议（感谢[@a20070322](https://gitee.com/a20070322) [Gitee issues I8ZDZT](https://gitee.com/dromara/Jpom/issues/I8ZDZT) / [Gitee Pr 202](https://gitee.com/dromara/Jpom/pulls/202) ）
6. 【server】修复 SSH 资产硬盘信息显示错误（感谢[@a20070322](https://gitee.com/a20070322) [Gitee issues I8ZY7K](https://gitee.com/dromara/Jpom/issues/I8ZY7K) ）
7. 【server】优化 表格搜索区域小屏幕适配 （感谢[@a20070322](https://gitee.com/a20070322) [Gitee issues I8ZY0B](https://gitee.com/dromara/Jpom/issues/I8ZY0B) ）
8. 【server】优化 SSH 文件管理树操作优化 （感谢[@a20070322](https://gitee.com/a20070322) [Gitee issues I9054L](https://gitee.com/dromara/Jpom/issues/I9054L) / [Gitee issues I5DMKG](https://gitee.com/dromara/Jpom/issues/I5DMKG) ）
9. 【server】优化 整体页面顶部菜单吸顶效果（感谢[@a20070322](https://gitee.com/a20070322) [Gitee issues I907Y8](https://gitee.com/dromara/Jpom/issues/I907Y8) ）
10. 【server】优化 资产监控线程池独立管理（感谢[@singlethread](https://gitee.com/zengwei_joni) [Gitee issues I918AB](https://gitee.com/dromara/Jpom/issues/I918AB) ）
11. 【server】优化 构建回滚使用构建独立线程池
12. 【all】优化 升级 hutool 版本（主要解决版本号排序异常）（感谢 [@Tom Xin](https://gitee.com/meiMingle) [Gitee issues I8Z3TI](https://gitee.com/dromara/Jpom/issues/I8Z3TI) / [Hutool issues I8Z3VE](https://gitee.com/dromara/hutool/issues/I8Z3VE)）
13. 【all】优化 升级 fastjson 版本
14. 【server】优化 页面整体滚动条兼容高版本浏览器（感谢@Controllers）

### 🤝致谢

感谢 [@a20070322](https://gitee.com/a20070322) / Controllers 大佬帮助优化 Jpom 前端部分老大难问题。

------

## 2.11.2.0 (2024-01-22)

### 🐞 解决BUG、优化功能

1. 【agent】修复 修改项目日志路径如果文件夹不存在报错（感谢@长弘）
2. 【server】修复 节点机器日志无法下载（感谢@Again...）
3. 【all】升级 hutool 版本
4. 【agent】升级 oshi 版本
5. 【server】升级 mwiede、apache-sshd 版本（感谢@*斌）
6. 【server】优化 项目列表 file 类型正常排序（不再排序到最后）（感谢[@pal865](https://gitee.com/pal865) [Gitee issues I8XU32](https://gitee.com/dromara/Jpom/issues/I8XU32) ）
7. 【all】修复 windows 环境保存配置并重启失败（感谢[@Robot](https://gitee.com/robot1937) [Gitee issues I8Y01T](https://gitee.com/dromara/Jpom/issues/I8Y01T) ）
8. 【server】修复 新版本页面部分分页切换失效（构建详情、资产机器、逻辑节点）（感谢@zac）

------

## 2.11.1.5 (2024-01-18)

### 🐞 解决BUG、优化功能

1. 【agent】修复 插件端非默认工作空间项目重启后变为孤独数据（感谢@ccx2480）
2. 【server】修复 新增节点分发项目数据为孤独数据

------

## 2.11.1.3/4-beta (2024-01-17)

### 🐞 解决BUG、优化功能

1. 【server】优化 修复页面打包页面底部白屏

------

## 2.11.1.2-beta (2024-01-17)

### 🐣 新增功能

1. 【server】新增 触发器调用次数统计、触发器统一管理
2. 【server】新增 本地构建命令执行支持配置多线程方式（多线程接收输出流，避免极端情况卡死）

### 🐞 解决BUG、优化功能

1. 【all】优化 机器状态新增：资源监控异常（资源监控异常不影响功能使用）
2. 【server】优化 取消登录页动态背景图
3. 【server】修复 节点分发文件中心、静态文件后文件自动被删除（感谢@九問）
4. 【server】优化 容器构建支持配置容器资源（HostConfig）（感谢@珂儿）

------

## 2.11.1.1-beta (2024-01-16)

### 🐞 解决BUG、优化功能

1. 【server】修复 静态文件名太短（100个字符）（感谢@*斌）
2. 【server】修复 还原数据库弹窗内容提示为空（感谢@伤感的风铃草🌿）
3. 【server】优化 echarts 支持跟随深色模式
4. 【server】修复 编辑节点分发服务端脚本弹窗被挡住（感谢@🇩）
5. 【server】优化 前端打包（缩减首屏加载时间）（感谢@曾梦想仗剑走天涯）

------

## 2.11.1.0-beta (2024-01-15)

### 🐞 解决BUG、优化功能

1. 【server】修复 docker TLS 证书无法查看全部、证书无法编辑（新版遗漏）
2. 【server】优化 docker 资产监控支持自定义配置 cron `jpom.assets.docker.monitor-cron`
3. 【server】修复 容器终端、容器日志无法正常使用
4. 【server】修复 新版本页面多处无法正常使用相关问题（优化部分提示说明）

------

## 2.11.0.13-beta (2024-01-12)

### 🐞 解决BUG、优化功能

1. 【server】修复 部分 mysql 存储创建索引异常
2. 【agent】优化 插件端自由脚本（分发文件脚本）大小限制调整为 5M（感谢@九問）
3. 【server】修复 新版本 UI 部分错别字、日志阅读查看无法正常使用等
4. 【server】优化 编辑器样式、DSL 配置样式

------

## 2.11.0.12-beta (2024-01-12)

### 🐣 新增功能

1. 【server】新增 资产总览统计

### 🐞 解决BUG、优化功能

1. 【server】修复 mysql 存储使用游标查询报错（不使用游标）（感谢@🇩）
2. 【server】修复 新版 UI 下拉框搜索不生效
3. 【server】优化 **添加**关键词替换为**新增**
4. 【server】优化 部分页面无数据提示
5. 【server】修复 节点分发构建产物选择构建历史为匹配对应构建
6. 【server】修复 部分操作构建环境变量丢失（保存并构建、后台构建、直接构建）

------

## 2.11.0.11-beta (2024-01-11)

### 🐞 解决BUG、优化功能
