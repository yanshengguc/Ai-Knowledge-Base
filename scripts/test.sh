#!/usr/bin/env bash
# ============================================================
# AKB 默认回归测试(排除外部集成、付费 e2e、运维迁移)
# 用法:bash scripts/test.sh
# 看结果:输出 "Tests run: N, Failures: 0, Errors: 0" 且 BUILD SUCCESS = 绿
#         任何 Failures/Errors 非 0 = 红,必须修
# 深度验证(真实 LLM,烧钱):bash scripts/test-e2e.sh
# ============================================================
set -euo pipefail
cd "$(dirname "$0")/.."

MH="C:/Users/yansheng/.m2/wrapper/dists/apache-maven-3.9.16/0daed3be3ebd1c706f0e69e8b07c6b73f5cc4ea3dfce72a8d0ec2e849ca2ddb0"

echo ">>> AKB 一键回归开始: $(date '+%H:%M:%S')"
# 只做已有分类的默认回归；严格审阅清单见 python scripts/test-offline.py。
set +e
java -classpath "$MH/boot/plexus-classworlds-2.11.0.jar" \
  -Dclassworlds.conf="$MH/bin/m2.conf" \
  -Dmaven.home="$MH" \
  -Dmaven.multiModuleProjectDirectory="$(pwd)" \
  org.codehaus.plexus.classworlds.launcher.Launcher -DexcludedGroups=integration,e2e,maintenance test 2>&1 \
  | grep -aE "Tests run:|BUILD|ERROR" | tail -20
# grep 没匹配也会退出 1；取 Maven 本身的退出码，避免过滤器改变结果。
maven_exit=${PIPESTATUS[0]}
set -e
if (( maven_exit != 0 )); then
  exit "$maven_exit"
fi

echo ">>> 完成: $(date '+%H:%M:%S')"
echo ">>> 判定:看上方 BUILD SUCCESS 且 Tests run Failures/Errors = 0 即为绿"
