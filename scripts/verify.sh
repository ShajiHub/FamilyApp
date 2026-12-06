#!/usr/bin/env bash
# FamilyApp verification: unit tests, Android Lint and the shrunk releaseCheck build, reported strictly.
#
# Usage (from anywhere in the project):
#   scripts/verify.sh                       # tests + lint + release
#   scripts/verify.sh tests                 # all unit tests
#   scripts/verify.sh "tests:*TimerScreenTest" "tests:com.shajitha.familyapp.timer.*"
#   scripts/verify.sh lint                  # lint (errors fail the run)
#   scripts/verify.sh lint-compare:4387d05  # lint here and on that commit: new vs existing warnings
#   scripts/verify.sh release               # assembleReleaseCheck
#
# Guarantees:
# - Only one verification runs at a time for this project (a lock in build/), so two Gradle runs
#   can never write the same test-results folder (the cause of an earlier false failure).
# - Each step keeps its full Gradle log in build/verify-logs/, retries only network problems, and
#   prints Gradle's "What went wrong" section when it fails.
# - A step is PASS only if Gradle succeeded AND its results were produced by this run: every test
#   class has a fresh result with no failures, the lint report is new, the APK was built or is
#   up to date. The final line is OVERALL: PASS or OVERALL: FAIL (exit code 0 or 1).
# Needs bash, git and python3 (macOS, Linux, or Git Bash on Windows).
set -u
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || exit 2
LOGDIR="$ROOT/build/verify-logs"
LOCK="$ROOT/build/verify.lock"
mkdir -p "$LOGDIR"

# ---- one run at a time (mkdir is atomic on every platform) ----
if ! mkdir "$LOCK" 2>/dev/null; then
  holder=$(cat "$LOCK/pid" 2>/dev/null || echo "")
  if [ -n "$holder" ] && kill -0 "$holder" 2>/dev/null; then
    echo "Another verification (process $holder) is running for this project. Not starting a second one."
    exit 3
  fi
  echo "Removing a stale lock left by a verification that stopped early."
  rm -rf "$LOCK"; mkdir "$LOCK" || exit 3
fi
echo $$ > "$LOCK/pid"
trap 'rm -rf "$LOCK"' EXIT INT TERM

[ $# -eq 0 ] && set -- tests lint release
overall=0
SUMMARY=()

gradle_step() { # name, gradle args...  (runs in the current directory)
  local name=$1; shift
  local log="$LOGDIR/$name.log" code=1
  for attempt in 1 2 3; do
    ./gradlew --max-workers=1 --console=plain "$@" > "$log" 2>&1; code=$?
    [ $code -eq 0 ] && break
    if grep -qE "Could not (find|resolve|GET|HEAD)|Connection reset|Read timed out" "$log" \
       && ! grep -qE "There were failing tests|Lint found|Compilation failed|error:" "$log"; then
      echo "[$name] network problem on attempt $attempt; retrying"; continue
    fi
    break
  done
  echo "[$name] Gradle exit code $code (full log: $log)"
  if [ $code -ne 0 ]; then
    sed -n '/What went wrong/,/^\* Try/p' "$log" | head -40
    grep -E "FAILED$|error:" "$log" | head -20
  fi
  return $code
}

test_results() { # mode(all|some) -> one summary line, then FAILED/NO RESULT lines
  python3 - "$1" <<'PY'
import glob, os, re, sys
fs = glob.glob('app/build/test-results/testDebugUnitTest/TEST-*.xml')
t = f = e = sk = 0; bad = []
for x in fs:
    s = open(x, encoding='utf-8').read()
    m = re.search(r'<testsuite name="([^"]+)" tests="(\d+)" skipped="(\d+)" failures="(\d+)" errors="(\d+)"', s)
    if not m:
        bad.append(os.path.basename(x) + " (unreadable result)"); continue
    t += int(m[2]); sk += int(m[3]); f += int(m[4]); e += int(m[5])
    if int(m[4]) + int(m[5]):
        bad.append(m[1])
missing = []
if sys.argv[1] == 'all':
    src = set()
    for p in glob.glob('app/src/test/java/**/*.java', recursive=True):
        if '@Test' in open(p, encoding='utf-8').read():
            src.add(p.split('app/src/test/java/')[1][:-5].replace('/', '.').replace('\\', '.'))
    got = {re.sub(r'^TEST-|\.xml$', '', os.path.basename(x)) for x in fs}
    missing = sorted(src - got)
print(f"classes={len(fs)} tests={t} failures={f} errors={e} skipped={sk} missing={len(missing)}")
for b in bad: print("FAILED:", b)
for m in missing: print("NO RESULT:", m)
PY
}

lint_issues() { # report.xml project-root -> JSON list of [id, file, message, severity]
  python3 - "$1" "$2" <<'PY'
import json, re, sys
s = open(sys.argv[1], encoding='utf-8').read(); root = sys.argv[2].rstrip('/') + '/'
out = []
for m in re.finditer(r'<issue(.*?)</issue>', s, re.S):
    b = m[1]
    g = lambda k: (re.search(k + r'="([^"]*)"', b) or [None, ''])[1]
    out.append([g('id'), g('file').replace(root, ''), g('message'), g('severity'), g('line')])
print(json.dumps(out))
PY
}

for step in "$@"; do
  start=$(date +%s)
  case $step in
    tests|tests:*)
      rm -rf app/build/test-results/testDebugUnitTest
      if [ "$step" = tests ]; then
        gradle_step tests testDebugUnitTest; code=$?; mode=all
      else
        gradle_step tests-some testDebugUnitTest --tests "${step#tests:}"; code=$?; mode=some
      fi
      res=$(test_results $mode); echo "$res"; first=$(echo "$res" | head -1)
      if [ $code -eq 0 ] && echo "$first" | grep -q "failures=0 errors=0" && echo "$first" | grep -q "missing=0" \
         && ! echo "$first" | grep -q " tests=0 "; then
        SUMMARY+=("$step: PASS - $first")
      else SUMMARY+=("$step: FAIL - $first (Gradle exit $code)"); overall=1; fi ;;
    lint|lint-compare:*)
      rm -f app/build/reports/lint-results-debug.xml
      gradle_step lint lintDebug; code=$?
      report=app/build/reports/lint-results-debug.xml
      if [ $code -ne 0 ] || [ ! -f $report ]; then
        SUMMARY+=("lint: FAIL - Gradle exit $code, report missing or not new"); overall=1; continue
      fi
      now=$(lint_issues "$report" "$ROOT")
      if [ "$step" = lint ]; then
        base='[]'
      else
        ref=${step#lint-compare:}; wt="$ROOT/build/verify-baseline"
        rm -rf "$wt"; git worktree prune
        if ! git worktree add -q --detach "$wt" "$ref"; then
          SUMMARY+=("lint: FAIL - could not check out $ref for comparison"); overall=1; continue
        fi
        [ -f local.properties ] && cp local.properties "$wt/"
        (cd "$wt" && gradle_step lint-baseline lintDebug); bcode=$?
        if [ $bcode -ne 0 ] || [ ! -f "$wt/$report" ]; then
          git worktree remove --force "$wt"
          SUMMARY+=("lint: FAIL - lint on $ref did not complete"); overall=1; continue
        fi
        base=$(lint_issues "$wt/$report" "$wt")
        git worktree remove --force "$wt"
      fi
      res=$(python3 - "$now" "$base" "$step" <<'PY'
import collections, json, sys
now = json.loads(sys.argv[1]); base = json.loads(sys.argv[2]); compare = sys.argv[3] != 'lint'
key = lambda i: (i[0], i[1], i[2])          # id, file, message (line numbers move)
errors = [i for i in now if i[3] in ('Error', 'Fatal')]
print(f"errors={len(errors)} warnings={len(now) - len(errors)}" + (f" baseline={len(base)}" if compare else ""))
for i in errors: print("  ERROR:", i[0], f"{i[1]}:{i[4]}", i[2][:120])
if compare:
    b = collections.Counter(key(i) for i in base); n = collections.Counter(key(i) for i in now)
    new = [i for i in now if n[key(i)] > b.get(key(i), 0)]
    seen = set(); new = [i for i in new if not (key(i) in seen or seen.add(key(i)))]
    gone = [k for k in b if b[k] > n.get(k, 0)]
    print(f"new={len(new)} fixed={len(gone)} existing={len(now) - len(new)}")
    for i in new: print("  NEW:", i[0], f"{i[1]}:{i[4]}", i[2][:120])
    for k in gone: print("  FIXED:", k[0], k[1], k[2][:120])
else:
    print("by id:", dict(sorted(collections.Counter(i[0] for i in now).items())))
PY
)
      echo "$res"; first=$(echo "$res" | head -1)
      if echo "$first" | grep -q "^errors=0"; then SUMMARY+=("$step: PASS - $first $(echo "$res" | sed -n 2p | grep -o 'new=.*')")
      else SUMMARY+=("$step: FAIL - $first"); overall=1; fi ;;
    release)
      gradle_step release assembleReleaseCheck; code=$?
      apk=app/build/outputs/apk/releaseCheck/app-releaseCheck.apk
      if [ $code -eq 0 ] && [ -f $apk ]; then
        size=$(wc -c < $apk | tr -d ' ')
        if [ "$(python3 -c "import os,sys;print(int(os.path.getmtime('$apk'))>=$start)")" = True ]; then
          SUMMARY+=("release: PASS - $apk built this run, $size bytes")
        else SUMMARY+=("release: PASS - $apk up to date (nothing changed since it was built), $size bytes"); fi
      else SUMMARY+=("release: FAIL - Gradle exit $code"); overall=1; fi ;;
    *) echo "Unknown step: $step"; overall=1 ;;
  esac
done

echo "===== SUMMARY ====="
for l in "${SUMMARY[@]}"; do echo "$l"; done
echo "OVERALL: $([ $overall -eq 0 ] && echo PASS || echo FAIL)"
exit $overall
