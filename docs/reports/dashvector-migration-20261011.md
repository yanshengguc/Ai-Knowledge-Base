# DashVector 迁移验收报告（2026-10-11–12）

## 最终结果（2026-10-12 07:10，北京时间）

**B-131 / OPT-02迁移完成，生产已恢复。** 新免费集群`aikb-free-20261011`的endpoint为`vrs-cn-ln34zxgau0002h.dashvector.cn-shenzhen.aliyuncs.com`，到期时间**2026-11-10 19:47:21（北京时间）**。原旧集群已按用户到期后明确确认释放；阿里云服务协议与生产IP白名单分别取得明确确认。没有付费升级或新建API key，仅允许生产服务器`120.55.76.141`访问。

已验证的事实：

- **1127条切片向量全部恢复**：1104条复用源向量；23条正文不符按最终生产SQL重嵌入，3批共23条，先保存checkpoint，续作不重复调用embedding。**15条当前账号记忆恢复**，另外23条孤儿账号记忆完整保留在两地私有源备份，未回灌。
- SDK gRPC续作只写回读不一致项：984条切片与15条记忆逐条确认；后续原恢复工具再次回读，对两集合准确总数、全部ID、严格字段类型/正文及有限维度向量逐条验证通过。空GET/空query成功且缺output兼容，不放过失败code、额外ID、字段差异或实质向量偏移。
- 10项真实REST召回与隔离通过：复用/重算向量各1项自召回、3账号文件范围（其中1账号无文件）、3账号记忆精确集合、孤儿记忆缺席、不存在文件无结果；该验收embedding调用0。
- 切换前以只读一致性SQL事务比较用户ID、文件ID/归属/状态、全部切片ID/文件ID/正文，**3用户/71文件/1127切片全部与最终快照一致**。不据此声称检查了整库所有业务表或所有不可见写入者。
- **07:07:34启动`aikb`，07:08:04本机8080健康JSON为UP**；实际仅更换env中的DASHVECTOR_ENDPOINT，其余配置逐行相同，jar保持原SHA256 `b1b9577d2a5fe257a464024efeacb68e4f92b6e9ae496b3f88b0fd1b83ffb0c9`。新env SHA256为`6dbe97f83f8ce7461aad65d6d69bc468d3009236d585dfbce673f1a317b603232`。
- 真实公网应用JWT验收通过：匿名检索401、本人登录/资料列表可用、定位检索返回3条且均归本人、他人profile和knowledge访问拒绝、前端HTML200。当前服务Invocation日志确认1次DashVector返回结果成功，向量/记忆初始化与向量查询失败标记均为false；因此这次检索并非仅凭BM25结果宣告向量服务可用。07:09:58再读目标stats仍为1127/15。
- 当前Python全组101项退出0，0失败/错误/跳过；实际最终快照dry-run退出0。未新发布Java/Vue业务功能，未执行DDL、commit或push，前序未提交改动保留。

实际停服到服务重新启动约**11小时44分39秒**（systemd monotonic差42279.014177秒），恢复健康比启动晚约30秒，明显超出计划中的短窗口。上轮REST兼容/安全拦截与续作中断导致停服跨夜，不能描述为无感迁移。后续先在新目标验证官方SDK与完整小批回读、准备依赖，再尽量缩短停写窗口；当前源与SQL未漂移已核实。

### 私有证据与恢复材料

源备份和全部38条记忆原件始终保留在以下目录，10月5日及14:29预备快照也保留：

```text
C:\Users\yansheng\aikb-backups\dashvector-20261011T112255Z
/opt/aikb/backups/dashvector-20261011T112255Z
```

最终manifest的独立可信SSH哈希为`6798c2d624d8101bf49ad438675662a97a80bdcc953bbc24b31768e06ebd0f8d`；原三份源JSON与manifest未改字节。checkpoint两地SHA256为`6978ba049b3f9edcc81d26acc5341be909ec76297cad695e05cee16925e02aeb`。新增`migration-acceptance-20261012.tar.gz`为8146字节，SHA256 `48b5f27a7821f9da03f897585c62fc8b87e8e089661d04baf694c745a77a6110`；包含target recall、SQL一致性、server cutover、实际应用向量、JWT验收JSON、新env副本及执行过的私有helper。服务器脚本另存本机`executed-server-code`，不覆盖原Windows wrapper。私有材料包含配置/原文，不能加入Git或发给外部agent。

### 判断与后续边界

- **架构推断**：REST的405与特定正文有关，而SDK gRPC成功；HTML含security/aliyun，但具体拦截规则未获厂商确认。没有关闭保护或删除正文来获得成功。
- **实验边界**：这轮验证了迁移、召回过滤及应用烟测，没有验证学习效率、并发容量或整库还原；没有聊天/出题验收调用。线上检索使用必要查询embedding/rerank，未核对本轮供应商账单费用与完整tokens。
- **下一模型**：迁移已完成，生产已产生新运行状态，**不要再次运行旧final快照恢复或套用旧env**；旧endpoint已不可用。需要再迁移时重新备份并核对当时范围。不要重建集群、重算全部向量或重复付费验收。一次定时续作已删除，没有下一次自动迁移；11月到期前需另行准备。
- **产品下一步**：单独发布已经本机实现的LEARN-01D2，并用一份有原文/标题的生产Markdown完成自主学习闭环；本轮不发布D2、不批处理65份旧资料，不宣称所有旧文件已能按章节练习。

下面是准备/失败/中间执行的历史证据，不能当作当前状态。

## 2026-10-12 续作（尚在验收）

06:57重新连接生产，停服窗口generation、env及jar仍与最终导出一致；目标实际为140条切片向量/0条记忆，checkpoint完整缓存23条embedding，SHA256 `6978ba049b3f9edcc81d26acc5341be909ec76297cad695e05cee16925e02aeb`。中断后未把准备或部分回灌写成成功；本轮优先恢复服务，不继续等待云控制台。

REST upsert返回HTTP405 HTML（标题405，含aliyun/security标记），没有redirect，路径OPTIONS仍声明POST可用。拆为单条和降低速率仍在文档ID148处阻塞；文档5单条可成功，部分目标已新增。证据支持“特定正文触发安全拦截”的推断，具体规则未获厂商确认；未更换HTTP方法、去掉正文或关闭安全保护。

23条重算向量字段逐条相符，回读与模型缓存的最大坐标差约1.79e-7至4.92e-7，符合六位小数序列化舍入。仅将向量比较绝对容差从1e-7改为5.1e-7，相对容差1e-6不变；字段类型/ID/总量/额外目标拒绝保持不变。新增舍入接受及更大偏移拒绝2项，先RED后GREEN；当前Python全组**101项，0失败/错误/跳过**。最新恢复工具SHA256 `555211bf97a22d103e8c0ac03f9f4c06976c219294b2f6654d2733882849f3da`，替代下方99项时的旧hash。

改用生产jar已有官方Java SDK 1.0.21的gRPC写入，代码及依赖只解出到私有迁移目录；未改jar/env/应用、白名单或系统包。私有`run-grpc-restore.py`再次检查可信源manifest/原jar/停服generation、目标schema/额外ID、源与checkpoint绑定，只写回读不一致项；`GrpcRestoreWriter.java`每20条校验批次成功及每个ID唯一成功确认。私有输入/SDK日志不进入Git，不含命令行密钥。SDK回灌后仍须原恢复工具完整REST回读、10项召回/隔离及真实JWT应用验收，不能仅以SDK成功回包宣告迁移完成。

## 到期后的实际执行进展（回灌进行中）

19:37:08到期后旧集群仍显示运行，实际REST仍可读且免费申请仍被占用。用户随后明确确认永久释放；阿里云触发手机号验证，用户完成后旧集群列表已清空。用户又明确同意订单中的产品服务协议与服务等级协议，19:47:21创建免费`aikb-free-20261011`，控制台确认运行正常，到期时间**2026-11-10 19:47:21（北京时间）**，无付费升级。

实际新endpoint为`vrs-cn-ln34zxgau0002h.dashvector.cn-shenzhen.aliyuncs.com`。新集群默认IP白名单仅127.0.0.1，首次本机只读预检返回-2939，没有写入或embedding。用户明确批准只添加生产服务器`120.55.76.141`，19:49:50控制台确认添加成功，未开放所有IP。本机不在白名单内，恢复/向量验收改在服务器执行。

恢复工具与现有纯Python pymysql依赖放在`/opt/aikb/migration-tools/20261011/tools`，源备份、checkpoint与执行wrapper仍在`/opt/aikb/backups/dashvector-20261011T112255Z`；代码和私有数据分目录，未安装系统包或改生产Python。原工具新建集合时遇到暂态，停止后只读确认1024/FLOAT/cosine/SERVING；没有自动删集合。

真实GET docs在请求ID全部不存在时返回code=0但省略output，原恢复工具因此KeyError。已新增3项回归（初次恢复、不可掩盖额外ID、非文档元数据缺output仍拒绝），先失败后通过；仅对成功的指定ID GET docs缺output按空字典处理，stats/全部ID最终对账保持不变。Python全组**99项，0失败/错误/跳过**，退出0。修正后的服务器工具SHA256为`93bf0b0968adee301943697770392ada9d58c2873231804a3cd6e0079a744a31`，与本机一致。

**本节更新时仍未完成真实回灌/召回/生产切换，应用继续停服。** 完成后的最终验收记录须另外明确补充；下面白天与19:26状态为历史时点。

## 晚间执行记录（19:26，仍在进行）

本对话主控已执行迁移准备，请勿并行操作。19:22暂停`aikb`，19:22:55–19:23:09运行当前导出工具`--final-snapshot`成功；前后inactive与服务generation一致。最终源仍为3用户（33/34/44）、71文件、1127切片/向量、38记忆；当前账号15记忆恢复与23孤儿保留范围未变化。最终快照离线预检1104向量复用、23按SQL重算，外部模型调用0。

最终私有目录`C:\Users\yansheng\aikb-backups\dashvector-20261011T112255Z`与服务器`/opt/aikb/backups/dashvector-20261011T112255Z`；最终manifest可信SSH SHA256 `6798c2d624d8101bf49ad438675662a97a80bdcc953bbc24b31768e06ebd0f8d`另存在私有`trusted-export-record.json`。11350620字节压缩副本SHA256 `0c2cbe4e2bc690fe69f7d605ed4a4bbd9d9a0a02a1bb2cae0754e5e5f533d0f0`，本机压缩文件、manifest及三份源文件校验和全部一致；env/unit另存最终目录。冻结后本项目数据库可见其他连接数0；未声称这个检查覆盖不可见的外部写入者。

服务器requests可用、pymysql缺失，试建独立venv因缺ensurepip失败；没有安装系统包或改生产Python。改从本机现有依赖执行恢复，私有wrapper只从配置副本读取两provider key到进程环境，实际执行命令没有密钥。wrapper以最终快照dry-run退出0；placeholder只用于离线语法预检，不能当新目标。

**此刻应用停服，配置/jar未切换；旧集群仍未到期，新免费集群/回灌/真实召回尚未执行。** 下面“未停服/工具未在服务器运行”等仅描述白天准备阶段，最终进展以本节及后续执行记录为准。

另以同一停服窗口新增全库`mysqldump --single-transaction --skip-lock-tables --no-tablespaces`私有压缩备份`mysql-full.sql.gz`，292118字节，服务器/本机SHA256均为`d6aff4148c45bc31ea0e9492e4273976b1c0a8d5792d0b5029262b270030824f`；原jar SHA256仍为`b1b9577d2a5fe257a464024efeacb68e4f92b6e9ae496b3f88b0fd1b83ffb0c9`。全库备份是独立追加文件，不改最终manifest/原三份源文件，也未做数据库还原演练。19:27已通过应用工具删除一次定时续作`dashvector`，因为当前对话主控已经执行，避免本轮结束后再启动重复迁移；迁移本身继续。

## 白天准备记录（历史）

**已完成当前预备备份、生产来源核对和恢复范围确认；尚未形成最终停写快照、创建新集群、回灌或切换。**

本轮用户要求先迁移，允许登录阿里云；延续免费试用方案。未购买付费资源，未释放旧集群，未修改生产配置/数据库，也未发布学习功能。

## 已通过实际操作验证的事实

- SSH 核实生产 `aikb` 服务 active；配置仍指向旧集群。
- 用户完成 Edge 登录后，控制台显示仅有 `aikb-free-2026`，运行正常，到期时间 **2026-10-11 19:37:08（北京时间）**。
- 创建页选择免费试用、填写 `aikb-free-20261011` 后，价格显示 0 元/小时，但返回“您已经购买过此类型实例”，错误码 `B6000000382`，创建不可用。没有提交订单。
- 两个源集合均为 **1024 / FLOAT / cosine / SERVING**，默认分区 SERVING，无向量量化，字段 schema 为空。
- 最新预备快照开始于 **2026-10-11 14:29:09 北京时间**（JSON 保存 UTC `2026-10-11T06:29:09.670747+00:00`）。导出期间应用仍运行；此快照不是切换停写快照。

| 来源 | 实际核对结果 |
| --- | --- |
| 生产 MySQL | 3 用户、71 文件、1127 切片；用户/文件/切片同一只读一致性事务导出 |
| 切片向量 | 1127 个唯一 ID，与 SQL ID 全部对应，源 stats 前后均相符，全部为 1024 个有限数 |
| 切片字段 | 1104 条与 SQL 相符；23 条正文不同，file_id 相符；换行/首尾空白归一化仍不同 |
| 长期记忆 | 38 条、38 唯一 ID；源 stats 前后均为 38；必需字段、向量维度和数值有效 |
| 归属 | 按数据库中仍存在的 3 个账号筛选得到 15 条；另 23 条归属已不存在的账号；文件/知识所有者不一致与切片孤儿均为 0 |
| 用户决定 | **恢复上述 15 条**，按所有仍存在的账号筛选，不仅指本次登录账号；其余 23 条保留在完整私有备份中 |

23 条正文不同的切片 ID 为 5–27。保留旧向量原始副本，以生产 SQL 正文为迁移来源，这些记录不能直接作为字段一致的回灌输入。1104 条可复用是“与本次快照相符”的判断，最终停写快照若变动需重新计算。

## 备份与恢复点

原始正文、向量和用户清单仅保存在私有位置，不进入 Git：

```text
C:\Users\yansheng\aikb-backups\dashvector-20261011T062909Z
/opt/aikb/backups/dashvector-20261011T062909Z
```

本机已下载并验证的原始文件：

| 文件 | 字节 | SHA256 |
| --- | ---: | --- |
| `long_term_memory.json` | 879147 | `d8ba46f4ee549336d97769569d2fd9cef61531e0faf71ab11dd2abde688d558f` |
| `mysql-source.json` | 910260 | `f2f2d27e1a8a29c1707bd3e0e7e0a0eab88573b16dffc8cf0a7078df5cea1d7b` |
| `knowledge_chunk_vector.json` | 26578237 | `e69686af4b6c9d44cae91ccf3b7093f9bb7ed33859654fbbe00f67d0127f3de3` |

同目录 `manifest.json` 保存源元数据/stats/文件校验和；`audit.json` 保存本机核对结果。`long_term_memory-active-users.json` 是用户明确选择的 15 条恢复输入，全量文件保持原样，选择文件 SHA256 为 `0145b2292d6201472a02d097eeeae6b39594ba4bbcc653170da82ceb1eeeca2d`。

服务器备份目录权限 700，原始文件 600。当前 env 与 systemd unit 已分别保存在服务器和本机私有目录，两份本机配置副本与脱敏 `configuration-backup-audit.json` 的字节数/哈希均一致。本轮没有修改 env、unit 或 jar，jar 哈希与此前发布版本相同。切换前仍需保存当时的最新配置，且过期旧 endpoint 不能恢复向量服务。

10 月 5 日原备份保留，没有覆盖。

## 验证与独立复核

工作目录为 `C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base`：

```powershell
& 'C:\Users\yansheng\AppData\Local\Programs\Python\Python312\python.exe' -B -X utf8 -m unittest discover -s scripts/tests -p test_dashvector_migrate.py -v
& 'C:\Users\yansheng\AppData\Local\Programs\Python\Python312\python.exe' -B -X utf8 target/dashvector-backup-audit.py 'C:\Users\yansheng\aikb-backups\dashvector-20261011T062909Z'
```

第一条退出 0，26 项通过，HTTP/MySQL 边界为受控 mock。第二条退出 0，对实际私有备份进行全部哈希/ID/字段类型/向量/集合元数据核对，再以 dry-run 预检 1127 切片和 15 条记忆；外部调用为 0。真实导出另使用只读 SQL 与向量 GET/query；没有 embedding 或对话模型调用。

独立轻量模型审查了迁移脚本和本轮临时只读导出 helper，指出目标主机名语法不能证明是新目标、备份可选 count 不能证明全集、导出 helper 的 `backup_saved` 不代表全部 chunk 字段一致。执行层已分别采用新旧 endpoint 核对、独立 stats/全部唯一 ID 核对和本机 audit；23 条不一致明确保留为待修复输入。没有把导出成功当成回灌成功。

先前临时运维 helper 在忽略目录 `target`，继续保留，不能假定换机器后存在。本轮把只读导出能力整理为可交接的`scripts/dashvector-source-backup.py`，另新增`scripts/dashvector-snapshot-restore.py`复用旧`scripts/dashvector-migrate.py`的REST/embedding校验；旧脚本仍保留，但其全量重嵌入路径不作为今晚的默认方案。

## 可交接的恢复工具与晚间顺序

**本轮仅完成工具和本机验证；没有停生产服务、调用真实embedding、回灌或切换。** 新工具尚未在服务器运行。

工具绝对路径：

```text
C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base\scripts\dashvector-source-backup.py
C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base\scripts\dashvector-snapshot-restore.py
C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base\scripts\dashvector-migrate.py
```

1. 19:20先确认SSH、云控制台登录、新脚本/依赖、私有备份空间、应用与旧源状态，不立即把应用长期停掉。最终导出必须在19:37:08旧集群失效前完成；避免拖至过期才备份。不要提前释放或购买资源。
2. 执行者停止本项目`aikb`，确认没有其它写入者；随后在服务器运行新导出脚本`python3 /tmp/aikb-dashvector-source-backup-20261011.py --final-snapshot`（需先上传本轮`scripts/dashvector-source-backup.py`替换该临时脚本）。脚本不自行停服/重启：导出前后必须确认inactive，systemd启动与停服时间/InvocationID须一致，不能在备份途中启动又停掉。完整性/冻结失败时只保留部分私有文件，不标final；不能手改标记绕过。
3. 保留可信SSH `backup_saved`输出中的实际`remote_directory`与`manifest_sha256`；这个hash独立于下载快照记录，不从修改后的本机manifest重新算出充当可信输入。压缩该新目录再下载，核对传输与解压后文件哈希；25MB原始向量文件此前逐文件传输较慢。保留历史快照、当前env/unit和原应用版本恢复点。
4. 自然到期后只申请免费集群。控制台确认新集群实际存在且可服务，记录确切endpoint，必须不同于旧源；主机名校验不能证明账户已获免费实例。申请失败或登录失效保留备份，明确记录服务状态并安排恢复/降级，不能无限停服或报告成功。
5. 在本机用下面命令先dry-run，再实际恢复。`DASHVECTOR_API_KEY`/`DASHSCOPE_API_KEY`只通过私有文件读取到进程环境，不放命令行/日志。真实执行删除`--dry-run`，必须填可信SSH独立记录的hash、真实新endpoint及最终私有快照路径。保持同一checkpoint用于重试；账号或筛选数量变化先重新核对用户批准范围。

```powershell
& 'C:\Users\yansheng\AppData\Local\Programs\Python\Python312\python.exe' -B -X utf8 `
  'C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base\scripts\dashvector-snapshot-restore.py' `
  --snapshot-dir '<最终私有快照目录>' `
  --endpoint '<控制台实际新endpoint，无协议>' `
  --approved-user-ids '33,34,44' --approved-memory-count 15 `
  --expected-manifest-sha256 '<可信SSH导出记录中的64位SHA256>' `
  --checkpoint '<仓库外私有目录中的restore-checkpoint.json>' --dry-run
```

6. 工具先读取两目标集合，拒绝额外ID及不兼容schema；相符向量直接复用，差异/缺失chunk才用SQL正文重算。每批新向量在upsert前保存原子checkpoint，绑定源manifest hash/目标/model/正文hash。写入结果未知则保留checkpoint，重跑先回读并只补差异；不自动删ID或循环模型调用。checkpoint含向量但不含API key/正文，仍属于私有数据；文件按0600创建，Windows实际隐私依赖用户目录ACL。
7. 最后核对全部ID/fields/数量及向量（允许FLOAT存储精度差异），再分别做真实召回、记忆过滤、跨用户隔离、登录/业务验收，通过后切换配置/恢复应用。旧源过期后不能靠回改旧endpoint恢复向量服务。服务generation不能代替“没有其它直接数据库写入者”的运维确认；manifest hash是来源核对，未声称能防止恶意运维人员伪造可信记录。

本轮新增22项离线测试（15恢复+7导出）通过，覆盖源篡改/不完整、旧目标/预备快照、独立manifest hash、记忆范围变化、只重算差异、未知写结果续跑、额外目标ID、错误目标向量、停服前/后与中途start-stop。HTTP、MySQL、systemctl在测试边界受控，临时文件真实写入；未操作真实服务。独立轻量模型发现的两项冻结风险已补对应RED→GREEN验证。

最终在上述工作目录运行Python 3.12 `-B -X utf8 -m unittest discover -s scripts/tests -v`，退出0，**96项、0失败/错误/跳过**（25.974秒）。独立只读复核整改后未发现上述运维可信边界下的阻断。未运行Java/前端构建、真实服务器新工具或新向量服务，因为本轮仅修改运维Python工具与文档。

实际私有14:29备份以仅供离线语法校验的placeholder endpoint执行dry-run，退出0：1127chunk中1104复用、23重算，15记忆恢复、23仅保留；未请求placeholder或任何provider，没有checkpoint写入。真实目标仍未创建。官方[get-docs契约](https://help.aliyun.com/zh/document_detail/2510324.html)说明不存在ID对应空Doc，续跑预检按此处理，不把空Doc计为成功恢复。

## 下一步与待验收

1. **用户已选择等今晚自然到期后迁移**，不提前释放。已创建当前对话的一次定时续作 `dashvector`，北京时间2026-10-11 **19:20**开始准备到期前最终备份；19:37:08自然到期后继续申请/恢复。工具确认创建成功，配置核实ACTIVE、当前对话、仅一次。电脑和Codex须运行，晚间实际执行结果仍待；不将定时创建当作迁移执行成功。
2. 若等待到期，**到期前**仍需再次导出最近数据并明确停写窗口；本次 14:29 备份不能覆盖之后的写入。过期后仅靠本次快照不能承诺零丢失。
3. 新免费集群实际创建后，核对 endpoint 与旧 endpoint 不同、凭证有效、集合 schema/分区就绪及目标没有额外 ID；不要把旧 endpoint 当作目标。
4. 根据最终快照恢复当前用户记忆；优先使用上述新快照恢复工具，字段相符向量直接回灌、差异/新增切片才重嵌入，失败保留checkpoint并先回读目标。
5. 逐条写入确认、目标总数/全部 ID/fields 对账；另外验证真实向量召回、记忆过滤、跨用户隔离和普通问答/降级。
6. 验收通过后切换配置并恢复应用，确认登录和实际检索。配置、目标 API、调用日志及回滚结果只写脱敏摘要。

目前 **新集群创建、回灌、最终停写快照、真实新集群召回、生产切换均未执行**。不因为 26 项离线测试通过就勾选 B-131/OPT-02。参见 [任务卡](../plans/20261011-dashvector-migration.md)。

官方依据：[免费实例使用与重申请限制](https://help.aliyun.com/zh/document_detail/2510263.html)、[按 ID 获取原始向量与字段](https://help.aliyun.com/zh/document_detail/2510324.html)、[条件检索与返回向量](https://help.aliyun.com/zh/document_detail/2510319.html)。本轮具体创建失败来自实际控制台，不把官方“可重新申请”当作本账户此刻已经获批。
