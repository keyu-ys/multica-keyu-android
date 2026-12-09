#!/usr/bin/env bash
# Multica Android 客户端本地静态自检与提交前防回归护栏
# 用法：
#   ./scripts/preflight.sh           # 检查源码 UI/布局契约 + 仓库卫生（含本机可选 .redline-patterns.local）
#   ./scripts/preflight.sh --staged  # 额外重点扫描 git 暂存区 diff（提交/推送前必跑）
#   ./scripts/preflight.sh --build   # 全部静态检查通过后执行 Release 构建

set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

CHECK_STAGED=0
RUN_BUILD=0
for arg in "$@"; do
  case "$arg" in
    --staged) CHECK_STAGED=1 ;;
    --build) RUN_BUILD=1 ;;
    -h|--help)
      sed -n '2,6p' "$0"
      exit 0
      ;;
    *)
      echo "[FAIL] Unknown option: $arg" >&2
      exit 2
      ;;
  esac
done

FAIL=0
pass() { printf "  [OK] %s\n" "$1"; }
fail() { printf "  [FAIL] %s\n" "$1" >&2; FAIL=1; }
note() { printf "  [INFO] %s\n" "$1"; }

SRC_DIR="app/src/main/java/com/mtk/keyu"

echo "==> 1. UI 组件与布局契约检查"

# 1a. CollapsibleContentBox 严禁默认写入 fillMaxWidth（会撑爆聊天与任务短气泡）
if awk '/fun CollapsibleContentBox\(/,/^}/' "$SRC_DIR/UiKit.kt" | grep -q 'fillMaxWidth'; then
  fail "UiKit.kt 的 CollapsibleContentBox 出现 fillMaxWidth()，会撑宽短消息气泡"
else
  pass "CollapsibleContentBox 保持自然宽度（无 fillMaxWidth）"
fi

# 1b. 运行态全面禁绿：禁止旧版绿色运行点/绿底色值，禁止在活跃会话浮层引入 Brand.Success
if grep -rnE '0xFF12A150|0xFFF4FBF7' "$SRC_DIR" >/dev/null 2>&1; then
  grep -rnE '0xFF12A150|0xFFF4FBF7' "$SRC_DIR" >&2
  fail "源码出现已废弃的绿色运行态色值（0xFF12A150 / 0xFFF4FBF7）"
else
  pass "源码无旧版绿色运行态色值"
fi

if grep -rn 'Brand\.Success' "$SRC_DIR/SpatialSessionDeck.kt" "$SRC_DIR/ThinkingProgress.kt" "$SRC_DIR/WorkRoundtable.kt" >/dev/null 2>&1; then
  grep -rn 'Brand\.Success' "$SRC_DIR/SpatialSessionDeck.kt" "$SRC_DIR/ThinkingProgress.kt" "$SRC_DIR/WorkRoundtable.kt" >&2
  fail "运行态浮层/思考/圆桌组件中误用 Brand.Success，请改用 Brand.Navy / Brand.Lavender"
else
  pass "活跃会话浮层、思考与圆桌组件无绿色运行态"
fi

# 1c. 工作列表禁止回退引入跨源「进行中」Tab
if grep -rnE 'WorkThreeModeFilterBar|buildRunningWorkGroups|INPROG_ITEM_PREFIX' "$SRC_DIR" >/dev/null 2>&1; then
  grep -rnE 'WorkThreeModeFilterBar|buildRunningWorkGroups|INPROG_ITEM_PREFIX' "$SRC_DIR" >&2
  fail "工作列表重新引入了已否决的跨源「进行中」筛选逻辑"
else
  pass "工作列表保持「与我相关 / 全部」同源二态筛选"
fi

# 1d. Work.kt 的 Z 轴层级检查：IssueRightDrawer 需在 10f、ActiveWorkDeckOverlay 需在 20f，主内容不得抬高为 zIndex(1f)
if grep -n 'zIndex(1f)' "$SRC_DIR/Work.kt" >/dev/null 2>&1; then
  grep -n 'zIndex(1f)' "$SRC_DIR/Work.kt" >&2
  fail "Work.kt 中出现 zIndex(1f)，可能遮挡同级右侧抽屉（请遵循 0f/10f/20f 层级表）"
else
  pass "Work.kt 无低层 zIndex(1f) 遮挡风险"
fi

if ! grep -q 'zIndex(10f)' "$SRC_DIR/Work.kt" || ! grep -q 'zIndex(20f)' "$SRC_DIR/Work.kt"; then
  fail "Work.kt 缺少标准抽屉/浮层层级声明（期望 IssueRightDrawer=10f, ActiveWorkDeckOverlay=20f）"
else
  pass "Work.kt 叠加层级符合 10f / 20f 契约"
fi

# 1e. 键盘唤起防回归检查：输入胶囊容器禁挂 claimHorizontalGestures；聊天与任务页均须具备 focusAndShowKeyboard
if grep -B2 -A2 'claimHorizontalGestures' "$SRC_DIR/MainActivity.kt" | grep -q 'imeVisible'; then
  fail "MainActivity.kt 底栏输入容器疑似挂了 claimHorizontalGestures，会在轻点时重组分页器/侧栏导致偶发无法唤起键盘"
else
  pass "聊天底栏输入区未挂 claimHorizontalGestures"
fi

if ! grep -q 'fun focusAndShowKeyboard()' "$SRC_DIR/MainActivity.kt" || ! grep -q 'fun focusAndShowKeyboard()' "$SRC_DIR/Work.kt"; then
  fail "聊天页或任务页缺少统一的 focusAndShowKeyboard() 键盘唤起封装"
else
  pass "聊天页与任务页均具备 focusAndShowKeyboard() 统一唤起"
fi

# 1f. 操作反馈与轻提示禁荧光绿（已复制/Toast 统一深靛/纯白克制单色）
if grep -rn '0xFF4ADE80' "$SRC_DIR" >/dev/null 2>&1; then
  grep -rn '0xFF4ADE80' "$SRC_DIR" >&2
  fail "源码出现已废弃的荧光绿轻提示色值（0xFF4ADE80），请改用深靛或纯白"
else
  pass "源码无荧光绿轻提示色值（0xFF4ADE80）"
fi

if grep -rn 'Brand\.Success' "$SRC_DIR/Buddy3D.kt" >/dev/null 2>&1; then
  grep -rn 'Brand\.Success' "$SRC_DIR/Buddy3D.kt" >&2
  fail "Buddy3D.kt（MicroToastHost）误用 Brand.Success，请改用 Color.White / Brand.Navy"
else
  pass "MicroToastHost 无绿色确认勾号"
fi

# 1g. 液态玻璃与底部渐隐防退化护栏：禁止在玻璃边框重绘顶部硬白线 drawLine，禁止底部渐隐写死 56.dp
if awk '/fun Modifier\.liquidGlassCausticTray\(/,/^}/' "$SRC_DIR/LiquidGlass.kt" | grep -q 'drawLine(' || \
   awk '/private fun DrawScope\.drawCrystalTintAndRim\(/,/^}/' "$SRC_DIR/LiquidGlass.kt" | grep -q 'drawLine('; then
  fail "LiquidGlass.kt 中出现顶部水平硬白杠 drawLine()，会破坏圆角胶囊边角质感"
else
  pass "LiquidGlass.kt 无顶部硬白杠 drawLine"
fi

if grep -A5 'LiquidGlassScrollEdgeFade(' "$SRC_DIR/MainActivity.kt" "$SRC_DIR/Work.kt" | grep -q 'height = 56\.dp'; then
  fail "MainActivity.kt 或 Work.kt 的底部 LiquidGlassScrollEdgeFade 仍写死 56.dp，请保持动态跟随底部 Dock 高度"
else
  pass "聊天与工作页底部渐隐高度动态跟随 Dock"
fi

echo "==> 2. 开源仓库与敏感文件防泄漏检查"

# 2a. 禁止将本机私密文件加入 git 索引或追踪
FORBIDDEN_TRACKED="$(git ls-files -- 'local.properties' '*.keystore' '*.jks' 'WORKLOG.local.md' '.redline-patterns.local' 'releases/*' 'ota-site/*' '.archive/*' 2>/dev/null || true)"
if [ -n "$FORBIDDEN_TRACKED" ]; then
  echo "$FORBIDDEN_TRACKED" >&2
  fail "敏感或仅本机保留的文件已被 git 追踪"
else
  pass "无敏感/本机文件进入 git 索引"
fi

# 2b. 检查开源代码里是否硬编码明显凭据/私钥
if grep -rnE 'BEGIN (RSA|EC|PRIVATE) KEY|ghp_[A-Za-z0-9]{20,}|AKIA[0-9A-Z]{16}' app/src/ scripts/ AGENTS.md README.md 2>/dev/null | grep -v 'preflight\.sh' >/dev/null 2>&1; then
  fail "源码或文档疑似包含凭据/私钥字样"
else
  pass "通用凭据/私钥扫描通过"
fi

# 2c. 可选加载本机私有红线正则（.redline-patterns.local 已 gitignore，不入库）
# 唯一允许的历史桌面入口别名：cn.sjzn.multicafloat
if [ -f ".redline-patterns.local" ]; then
  PATTERNS="$(grep -v '^[[:space:]]*$' .redline-patterns.local | grep -v '^[[:space:]]*#' | paste -sd '|' - || true)"
  if [ -n "$PATTERNS" ]; then
    SCAN_HITS=""
    if [ "$CHECK_STAGED" -eq 1 ]; then
      SCAN_HITS="$(git diff --cached | grep -E '^[+]' | grep -vE '^[+]{3}' | grep -iE "$PATTERNS" | grep -v 'cn\.sjzn\.multicafloat' || true)"
      SCOPE_LABEL="暂存区 diff"
    else
      SCAN_HITS="$(git grep -inE "$PATTERNS" | grep -v 'cn\.sjzn\.multicafloat' || true)"
      SCOPE_LABEL="已追踪源码"
    fi
    if [ -n "$SCAN_HITS" ]; then
      echo "$SCAN_HITS" >&2
      fail "本机红线扫描（${SCOPE_LABEL}）命中受限词，请清理后再提交/推送"
    else
      pass "本机红线扫描通过（${SCOPE_LABEL}）"
    fi
  fi
else
  note "未发现 .redline-patterns.local（可选本机私有词表），已跳过私有词扫描"
fi

if [ "$FAIL" -ne 0 ]; then
  echo ""
  echo "[PREFLIGHT FAILED] 请先修复上述阻断项。" >&2
  exit 1
fi

if [ "$RUN_BUILD" -eq 1 ]; then
  echo "==> 3. Release 构建验证"
  if [ -z "${JAVA_HOME:-}" ]; then
    if [ -d "$HOME/Developer/amazon-corretto-17.jdk/Contents/Home" ]; then
      export JAVA_HOME="$HOME/Developer/amazon-corretto-17.jdk/Contents/Home"
    elif command -v /usr/libexec/java_home >/dev/null 2>&1; then
      export JAVA_HOME="$(/usr/libexec/java_home -v 17 2>/dev/null || true)"
    fi
  fi
  ./gradlew :app:assembleRelease
  pass "Release 构建通过"
fi

echo ""
echo "[PREFLIGHT PASSED] 静态契约与红线检查全部通过。"
