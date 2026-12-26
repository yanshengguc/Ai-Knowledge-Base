# Round 78A 任务契约：P3-5 工程收口（打包防泄露、依赖瘦身、离线测试补漏与原子发布脚本）

- 状态：[ ] 待实施
- 对应路线图：`docs/ROADMAP-V2-OPTIMIZATION.md` -> `P3-5`（工程收口部分）
- 负责角色：Round 78A Build & Release Hygiene Implementer（单写者）
- 允许修改/新增文件（严禁越界）：
  - `pom.xml`
  - `.dockerignore`（新增）
  - `.gitignore`
  - `scripts/run-dev.sh`
  - `scripts/verify_deploy.py`
  - `scripts/release.ps1`（新增）
  - `scripts/test-offline.py`（仅核验并补充已存在但遗漏的纯单测 `ChatKnowledgeCatalogTest`、`WebSearchToolTest`）
- 严禁触碰：`src/**`、`frontend/**`、真实数据库、任何 `git commit` / `git push` / 线上部署操作；**绝不输出或泄露 `application-local.properties` 内容**。

---

## 1. 验收工作项

1. **`pom.xml` 依赖瘦身与资源防泄露（保留本地测试可用性）**：
   - 删除 `src/` 下 0 引用的 `<dependency>org.testng:testng:7.1.0</dependency>`（当前误标 `<scope>compile</scope>`）。
   - 保持已删重复 `lombok` 状态不变（全文件仅保留 `optional=true` 的唯一声明与 `spring-boot-maven-plugin` exclude）。
   - 配置 `<build><resources>`：包含 `src/main/resources` 并显式排除 `application-local.properties*`（确保 `target/classes` 与生产可执行 JAR 绝对不含本地密钥与配置样例；保留 `application.properties`、`application-prod.properties`、`mapper/**`、`prompts/**`）。
   - 配置 `<build><testResources>`：保留 `src/test/resources`，并额外声明仅将 `src/main/resources/application-local.properties` 拷贝至 `target/test-classes`（Maven 打包绝不会将 `test-classes` 放入可执行 JAR，同时 34 个 `@ActiveProfiles("local")` 的 `integration/e2e/maintenance` 测试 classpath 仍完整可用）。
   - 若旧 `target/classes/application-local.properties*` 残留，打包验证必须先执行 `clean package` 或显式清理确认。
2. **`scripts/run-dev.sh` 兼容修复**：
   - 由于 `target/classes` 不再包含 `application-local.properties`，在 `spring-boot:run` 命令上显式追加 `-Dspring-boot.run.arguments="--spring.config.additional-location=optional:file:src/main/resources/"`，确保本地开发启动仍能读取本地配置。
3. **新增 `.dockerignore`**：
   - 排除 `.git/`、`target/`、`frontend/node_modules/`、`frontend/dist/`、`src/main/resources/application-local.properties`、`.env`、`.env.*`（保留 `!.env.example`）、`eval-results/`、`**/__pycache__/`、`*.py[cod]`、`docs/plans/`、`*.log`。
4. **`.gitignore` 补充**：
   - 追加 `eval-results/` 与 `*.eval.json`，避免离线/在线评测临时输出误入版本库。
5. **`scripts/verify_deploy.py` 增强**：
   - 增加 `/actuator/health` 存活检查（需兼容 `DEPLOY_BASE` 末尾带 `/api` 的约定，如派生 `base_root = base[:-4]` 探测 `GET {base_root}/actuator/health`，确认 HTTP 200 且 `status == "UP"`）。
   - 保持原有 8 项/3 项（`REGISTER_ENABLED=false`）检查契约不破坏。
6. **新增 `scripts/release.ps1`（安全默认演练，绝不自动推线上）**：
   - 参数：`[switch]$Deploy`（默认 `$false` 仅本地门禁+构建+包校验演练）、`[switch]$SkipFrontend`、`[switch]$SkipTests`（仅用于诊断，默认均执行）、`[string]$JarPath`（默认 `target/Ai-Knowledge-Base-0.0.1-SNAPSHOT.jar`）。
   - 使用仓库根目录 `mvnw.cmd`（若不存在则回退 `mvn`），优先 `-o` 离线打包；若检测到 `application-local.properties` 或 `application-local.properties.example` 出现在最终 JAR 条目中（用 Python `zipfile` 精确扫描 `BOOT-INF/classes/` 与顶层条目），**立即报错退出码 1**。
   - 在 `-DryRun`/默认模式下执行完离线后端单测、Python `scripts/tests/` 单测、前端 `npm run build`、`clean package -DskipTests` 与 JAR 零泄露 + SHA256 校验后即打印清晰的发布清单并退出 0，**不发起任何 SSH/网络操作**。
   - 仅在显式 `-Deploy` 时：检查 `DEPLOY_HOST`/`DEPLOY_PASSWORD` 环境变量（缺失直接退出 1，绝不硬编码密钥）→ 调用 `scripts/deploy.py` 上传至 `/opt/aikb/app.jar.new`（或可配置 `$RemoteJar`）→ 远端先备份旧 JAR 为 `.bak.<timestamp>` → 原子 `mv` 替换 → `systemctl restart aikb` → 轮询 `/actuator/health` → 失败时自动还原最新备份并重启回滚。
7. **`scripts/test-offline.py` 补漏检查**：
   - 仅把确认属于纯离线 JUnit 5 且无 `@SpringBootTest`/`@Tag("integration|e2e|maintenance")` 的 `ChatKnowledgeCatalogTest`、`WebSearchToolTest` 核实后加入 `OFFLINE_TESTS`（保持字母序）。

---

## 2. 本任务自测要求

- 执行 `mvn -o -B clean package -DskipTests`（注意使用仓库 `mvnw.cmd` 或 `mvn`），再用 Python `zipfile` 验证：
  1. `target/Ai-Knowledge-Base-0.0.1-SNAPSHOT.jar` 中 **0 个** `application-local.properties*` 条目，且**不包含** `testng` JAR；
  2. `target/Ai-Knowledge-Base-0.0.1-SNAPSHOT.jar` 中**包含** `application.properties`、`application-prod.properties`、`mapper/LearningProfileMapper.xml`、`prompts/learning-feedback-v2.txt`；
  3. `target/classes/` 中 **0 个** `application-local.properties*` 文件。
- 运行 `python -B -X utf8 -m unittest discover -s scripts/tests -v`（确认全部现有 Python 单测通过）。
- 运行 `python -B -X utf8 scripts/test-offline.py --dry-run` 与 `python -B -X utf8 scripts/test-offline.py --list`（先不跑全量 `mvn test`，由主控集成 78B 后统一跑全量）。
- 运行 `pwsh -NoProfile -Command "& { $null = [System.Management.Automation.Language.Parser]::ParseFile('scripts/release.ps1', [ref]$null, [ref]$errors); if ($errors) { $errors; exit 1 } }"` 验证 `release.ps1` 语法零错误。
