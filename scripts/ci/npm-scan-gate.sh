#!/usr/bin/env bash
# npm lock 스캔 차단 판정 — 이번 변경이 차단 대상 파일을 건드렸으면 blocking=true, 아니면 false를
# $GITHUB_OUTPUT에 한 번 쓴다. ci.yml prod-smoke의 npm lock Trivy 단계가 이 값으로
# 실패를 머지 차단으로 볼지(true) 보고만 할지(false) 정한다.
# 계획: adversarial-review/plan/PLAN-npm-dependency-scan.md 결정 7
#
# 사용: bash scripts/ci/npm-scan-gate.sh <github.event_name>
#   checkout은 fetch-depth: 2여야 한다(HEAD와 그 부모).
#   pull_request: HEAD는 PR 병합 커밋(refs/pull/N/merge)이고 첫 부모가 base 끝이다.
#   push: HEAD^1이 직전 커밋이다.
#
# 판정이 불확실하면 차단한다(fail-closed): 결과는 true로 시작하고, 부모 검사와 git diff가 모두
# 성공하고 차단 대상이 하나도 없을 때만 false가 된다. git diff를 파이프로 넘기지 않고 여기서
# 직접 실행해 종료 코드를 확인한다(Actions 기본 bash -e에는 pipefail이 없어 상류 실패가 빈
# 목록으로 보인다). 이 스크립트가 출력 없이 죽으면 워크플로 조건(== 'false'만 비차단)이 차단으로 본다.
set -uo pipefail

# 하나라도 바뀌면 차단하는 파일(저장소 루트 기준 정확한 경로).
# 바꾸면 ci.yml 'Report npm scan result' 문구와 docs/deployment.md "CI 배포 게이트"도 함께 고친다.
BLOCKING_FILES=(
  frontend/package-lock.json
  .trivyignore.yaml
  .github/workflows/ci.yml
  scripts/ci/npm-scan-gate.sh
)

event="${1:-}"
result=true
reason=""

decide() {
  local parents parent_count changed rc path blocking_file
  if ! parents="$(git rev-list --parents -n 1 HEAD)"; then
    reason="HEAD의 부모를 조회하지 못했다"
    return
  fi
  echo "HEAD와 부모: $parents"
  # rev-list --parents 출력은 "HEAD 부모1 [부모2]"다.
  parent_count=$(( $(wc -w <<<"$parents") - 1 ))
  if [ "$event" = "pull_request" ] && [ "$parent_count" -ne 2 ]; then
    reason="pull_request인데 HEAD가 병합 커밋(부모 2개)이 아니다(부모 ${parent_count}개)"
    return
  fi
  if [ "$parent_count" -lt 1 ]; then
    reason="비교할 부모(HEAD^1)가 없다"
    return
  fi

  # --no-renames: 이름 변경을 감지하면 --name-only가 새 경로만 내므로, 옛 경로(삭제)도 나오게 한다.
  changed="$(git diff --no-renames --name-only HEAD^1 HEAD)"
  rc=$?
  if [ "$rc" -ne 0 ]; then
    reason="git diff 실패(종료 코드 $rc)"
    return
  fi
  echo "변경 파일(HEAD^1..HEAD):"
  printf '%s\n' "$changed" | sed 's/^/  /'

  while IFS= read -r path; do
    for blocking_file in "${BLOCKING_FILES[@]}"; do
      if [ "$path" = "$blocking_file" ]; then
        reason="차단 대상 파일 변경: $path"
        return
      fi
    done
  done <<<"$changed"

  result=false
  reason="차단 대상 파일 변경 없음"
}

decide
echo "판정: blocking=$result ($reason)"
echo "blocking=$result" >>"${GITHUB_OUTPUT:?GITHUB_OUTPUT이 없다}"
