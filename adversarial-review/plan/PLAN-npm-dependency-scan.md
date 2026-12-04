# PLAN — npm 의존성 취약점 감시: Dependabot npm + package-lock Trivy 스캔 (이슈 #299)

> 상태: v7 (v6 적대적 리뷰 6라운드 ship·사용자 승인 2026-12-04 → 구현 중 CI 검증으로 차단 구현 방식 수정) · 구현·CI 검증 완료(§9), PR #340 머지 대기 · 머지 뒤 저장소 설정 켜기 남음 · 브랜치 `security/npm-dependency-scan`(기준 `origin/master` 297443f) · 출처: `PLAN-react-admin-faq.md` 결정 4·9
> 위험 변경: 보안 설정(CI 차단 게이트), 의존성 관리. 스키마·인가 정책·애플리케이션 코드 변경 없음.

## 개정 이력

- v1: 최초 작성.
- v2 변경(리뷰 1라운드):
  - #1 수용: 결정 5의 lock 재생성이 항상 가능하지 않다(정확한 버전 고정 + 새 최소 범위면 날짜 조건을 만족하는 트리가 없을 수 있음, [npm `before`](https://docs.npmjs.com/cli/v11/using-npm/config/#before)). 기본 처리를 "기다리기"로 바꾸고, 재생성은 Gradle이 받은 Node의 npm으로만 하며 실패하면 PR을 닫는다.
  - #2 수용: 보안 PR 전체를 면제하지 않는다. 권고 ID의 수정판과 그에 필요한 부모 갱신만 예외로 둔다.
  - #3 수용: `paths` 예외는 그 lock의 같은 ID 전부에 적용된다. 패키지·버전 단위는 `purls`를 쓴다(R12 실측). `statement`·`expired_at` 필수는 Trivy가 아니라 리뷰 규칙이라고 밝힌다.
  - #4 부분 수용: 단계에 `timeout-minutes: 5`를 주고, "결과가 남는다"를 조건부로 고치고, 보호 범위를 머지 차단으로 명시한다. **기각: checkout 직후로 옮기기** — 사용자 결정(Q3)이고, `prod-smoke`는 최근 5회 2분 36초~3분 21초라(R13) 30분 job 제한에 닿을 위험이 낮다.
  - #5 수용: 보안 업데이트를 켰을 때 gradle 보안 PR이 열린다고 단정하지 않는다(Gradle은 dependency submission 필요). 확실한 대상은 npm이다.
  - #6 수용: 성공 기준을 "실제로 검사함"으로 강화한다. 최종 경로·옵션 그대로의 일회성 검증 커밋 + 되돌린 커밋의 CI 성공 + 로컬 패키지 수 확인.
  - 참고 수용: `trivy-action` 갱신 PR에서 기본 Trivy 버전이 바뀌므로 dev 포함·예외 경로를 다시 확인한다는 규칙을 문서에 둔다.
- v3 변경(리뷰 2라운드):
  - #1 수용: 기존 lock을 둔 채 `--before`를 돌리면 이미 잠긴 날짜 미달 버전이 유지된 채 성공할 수 있다(npm 11.19.1 Arborist가 유효한 lock 항목을 재사용 — 리뷰 인용, R15). 재생성은 lock·`node_modules`를 지우고 하며, 성공 후 바뀐 항목의 배포일을 다시 확인한다.
  - #2 수용: PR을 닫으면 같은 버전을 다시 제안하지 않는다(`docs/dependabot.md` "동작 순서" 4). 날짜 대기의 기본은 **PR을 열어 두기**와 재검토 날짜 기록이다. 닫았을 때의 수동 갱신 절차를 둔다.
  - #3 수용: 보안 업데이트에는 `update-types` 무시가 적용되지 않는다(R16, 코드 확인). 결정 4 문구를 "버전 업데이트의 메이저 무시"로 좁히고, 메이저 이행이 필요한 보안 PR의 처리 절차를 둔다.
- v4 변경(2026-12-04 사용자 수정 요청 — 3라운드 ship 뒤 승인 단계에서 받음):
  - 요청 1: npm 스캔은 차단 대상 파일을 바꾼 PR만 차단하고 그 밖의 PR은 보고만 한다(결정 7 신설, 결정 3 보호 범위 변경). 기존 이미지 스캔은 범위 밖. master 예약 스캔은 넣지 않는다(결정 10, 사용자 결정).
  - 요청 2: `dependabot.yml` 스키마 검증은 scratchpad 임시 가상환경의 로컬 일회 검증(결정 9, 사용자 결정 — 저장소에 도구 추가 없음).
  - 요청 3: DB 다운로드 완화 — 저장소 폴백·캐시가 이미 기본으로 켜져 있음을 확인해 기록만 한다(결정 8).
  - 정찰 사실 R17~R22 추가.
- v5 변경(리뷰 4라운드, 4건 모두 수용):
  - #1: 판정 스크립트가 부모 검사·`git diff`를 직접 실행하고 종료 코드를 확인한다(파이프 금지 — 기본 `bash -e`에 `pipefail` 없음). 결과는 `true`로 시작해 모두 성공했을 때만 끝에서 `false`를 한 번 쓴다. `continue-on-error`는 판정 단계 성공 + 출력이 정확히 `'false'`일 때만.
  - #2: `--no-renames`로 이름 변경 시 옛 경로도 판정한다. 성공 기준 6을 임시 git 저장소 시험(삭제·이름 변경·여러 커밋 병합·diff 실패)으로 바꾼다.
  - #3: 보고 단계 `if`에 `!cancelled()`를 명시한다(생략하면 암묵적 `success()`). 검증 커밋 ②b로 앞 단계 실패 뒤 보고를 확인한다.
  - #4: 보고 문구를 "취약점 검출 또는 실행 오류 — 로그 확인", 대상을 "차단 대상 파일 변경 없음"으로 바꾼다. ②b가 실행 오류의 비차단·중립 보고를 확인한다.
- v6 변경(리뷰 5라운드, 2건 모두 수용 — 검증 절차만 수정, 설계 변경 없음):
  - #1: 이 PR은 `.trivyignore.yaml`도 바꾸므로 ② 동안 임시 목록을 `frontend/package-lock.json` 하나로 좁히고, 스캔 전에 `blocking=false`를 로그로 먼저 확인한다.
  - #2: "diff만 실패" 시험은 `git` 래퍼로 `diff` 호출에만 실패를 주입한다(잘못된 `GIT_DIR`는 부모 검사에서 먼저 실패).
- v7 변경(구현 중 PR CI 검증으로 발견, 2026-12-04): 검증 커밋 ②a에서 비차단이어야 할 실패가 job을 실패시켰다. 원인은 composite 액션 단계의 `continue-on-error`가 액션 내부 `steps` 문맥으로 평가되는 runner 동작(R23). 스캔 단계는 `continue-on-error: true`로 고정하고, 바깥 문맥의 `Enforce npm scan gate` 단계가 차단을 맡는다(결정 7). 차단·보고 의미는 같다. 검증 커밋 ①·②a·②b를 이 구조로 다시 돌린다.

## 1. Context

React 관리자 아일랜드(`frontend/`)를 들이면서 npm 의존성이 생겼다. 그런데 이를 감시하는 장치가 없다.

- CI의 Trivy는 prod 이미지(`cms-prod-app`, OS 레이어 + fat jar)만 본다(`.github/workflows/ci.yml` 165~178행). 번들 JS와 빌드 도구는 보지 않는다.
- `.github/dependabot.yml`에는 docker·docker-compose·github-actions·gradle만 있고 npm이 없다.
- npm 버전 규칙은 `frontend/.npmrc` 주석과 `PLAN-react-admin-faq.md` 결정 4에 있다. lock은 `npm install --before=<오늘-14일>`로 만들어 **전이 의존성까지 배포 후 14일 지난 버전**만 쓴다. 알려진 취약점을 고치는 버전은 예외다.

이슈 완료 기준:
1. `dependabot.yml`에 `npm`(`/frontend`)을 추가하고, 14일 규칙과 맞춘 운영 방식을 `docs/dependabot.md`에 기록한다.
2. CI에서 `package-lock.json`을 Trivy(`fs`)로 스캔해 수정판이 있는 HIGH·CRITICAL을 차단한다. 예외는 `.trivyignore.yaml` 규칙을 따른다.

### 정찰 사실 (2026-12-03~04, 297443f)

| # | 사실 | 출처 |
|---|---|---|
| R1 | 저장소의 Dependabot 경고가 꺼져 있다(`GET /repos/Noname-dev01/CMS/vulnerability-alerts` → 404). 보안 업데이트도 꺼져 있다(`automated-security-fixes` → `{"enabled":false}`, `security_and_analysis.dependabot_security_updates.status = disabled`) | `gh api` 조회 |
| R2 | 필수 체크는 `test`·`prod-smoke`·`browser-test` | `gh api .../branches/master/protection/required_status_checks` |
| R3 | `cooldown` 키: `default-days`(미지정 시 3일)·`semver-major-days`·`semver-minor-days`·`semver-patch-days`·`include`·`exclude`. 범위는 1~90일. npm은 default·SemVer 일수를 모두 지원한다 | GitHub Docs [Dependabot options reference](https://docs.github.com/en/code-security/dependabot/working-with-dependabot/dependabot-options-reference) "cooldown", [Optimizing PR creation](https://docs.github.com/en/code-security/tutorials/secure-your-dependencies/optimizing-pr-creation-version-updates) (2026-12-03 조회) |
| R4 | "The `cooldown` option is only available for *version* updates, not *security* updates." | 같은 문서 |
| R5 | lock에서만 바뀌는 전이 의존성에 cooldown이 적용되는지는 문서에 없다 → **미확인** | 같은 문서(해당 서술 없음) |
| R6 | `groups`의 `applies-to`는 미지정 시 version-updates. 보안 업데이트 PR은 열린 PR 상한이 별도로 10개로 고정이다 | 같은 문서 "groups"·"open-pull-requests-limit" |
| R7 | Trivy는 `package-lock.json`을 npm으로 해석한다. **dev 의존성은 기본 제외**이고 `--include-dev-deps`로 포함한다 | [trivy.dev Node.js](https://trivy.dev/latest/docs/coverage/language/nodejs/), `trivy fs --help`(0.69.3) 실측 |
| R8 | 현재 lock은 dev 포함 패키지 92개, 제외 7개다. 두 경우 모두 취약점 0건(전 등급) | Trivy 0.69.3 로컬 실측 |
| R9 | 고정 액션 `aquasecurity/trivy-action@ed142fd…`(v0.36.0)의 기본 Trivy 버전은 `v0.70.0`. 입력은 호출마다 `trivy_envs.txt`에 쓰고 끝나면 지워서 두 번 호출해도 새지 않는다(#422). `skip-setup-trivy` 기본 false라 호출마다 `setup-trivy`를 거친다. YAML ignore 파일은 `TRIVY_IGNOREFILE`로 넘긴다. 입력에 없는 옵션은 환경변수로 준다(README "Trivy environment variables") | 해당 SHA의 `action.yaml`·`entrypoint.sh`(gh api 조회), README |
| R10 | Trivy 0.70.0으로 `frontend/package-lock.json`을 대상으로 스캔했다(dev 의존성 lodash 4.17.15를 넣은 scratchpad 사본). 결과: ① 기본은 0건·exit 0 ② `TRIVY_INCLUDE_DEV_DEPS=true`이면 HIGH 검출·exit 1 ③ `.trivyignore.yaml`의 `paths: "package-lock.json"`는 맞아서 그 CVE가 빠지지만, `paths: "frontend/package-lock.json"`는 맞지 않는다 | 로컬 실측(`aquasec/trivy:0.70.0`, `-w /work`, 대상 `frontend/package-lock.json`) |
| R11 | 기존 `.trivyignore.yaml` 머리 주석은 "prod 이미지 스캔 전용"이다. `docs/deployment.md` "CI 배포 게이트"와 루트 `CLAUDE.md` 102행이 Trivy 이미지 스캔만 적고 있다 | 파일 |
| R12 | 같은 사본(검출 4건: CVE-2020-8203·CVE-2021-23337·CVE-2026-4800·NSWG-ECO-516)에서 예외별 결과: `purls: "pkg:npm/lodash@4.17.15"` → 그 ID만 빠짐. **다른 버전** `purls: "pkg:npm/lodash@4.17.14"` → 빠지지 않음. **만료된** 예외(`expired_at: 2020-01-01`) → 빠지지 않음. 예외가 남아 있어도 exit 1 | 로컬 실측(Trivy 0.70.0, JSON 출력) |
| R13 | `prod-smoke` job은 최근 master 5회에 2분 36초~3분 21초 걸렸다(job 제한 30분) | `gh run view`(2026-11-26~12-03) |
| R15 | `build.gradle`의 Node `24.22.2`에 동봉된 npm은 `11.19.1`이다 | `nodejs/node` v24.22.2 `deps/npm/package.json`(gh api 조회) |
| R16 | Dependabot은 보안 업데이트에서 `ignore`의 `update-types`를 적용하지 않는다(`ignored_versions`: `return versions if security_updates_only`). `versions` 없이 `version-update:semver-major`만 둔 현재 형태로는, 수정판이 다음 메이저에만 있는 보안 PR이 올라올 수 있다 | `dependabot/dependabot-core` `common/lib/dependabot/config/ignore_condition.rb`(main, 2026-12-04 조회) |
| R17 | "By default, GitHub sends notifications about new alerts by email to people with write, maintain, or admin permissions to a repository." 새 경고 알림은 critical·high 취약점일 때 간다 | [Configuring notifications for Dependabot alerts](https://docs.github.com/en/code-security/dependabot/dependabot-alerts/configuring-notifications-for-dependabot-alerts)(2026-12-04 조회) |
| R18 | `pull_request`: "`GITHUB_SHA` for this event is the last merge commit of the pull request merge branch", `GITHUB_REF` = `refs/pull/N/merge`. 병합 커밋의 첫 부모가 base 끝이라는 점은 git 병합 커밋 규약이며 GitHub 문서에 직접 서술은 없다 → CI 로그로 확인(성공 기준) | [Events that trigger workflows — pull_request](https://docs.github.com/en/actions/writing-workflows/choosing-when-your-workflow-runs/events-that-trigger-workflows#pull_request) |
| R19 | `jobs.<job_id>.steps.continue-on-error`에 쓸 수 있는 컨텍스트에 `steps`가 포함된다. `continue-on-error` 단계가 실패하면 `outcome`은 `failure`, `conclusion`은 `success`다(후자는 문서 요약으로 확인 → CI로 확인) | [Contexts reference](https://docs.github.com/en/actions/reference/workflows-and-actions/contexts) 가용성 표, workflow syntax |
| R20 | Trivy 0.70.0 `--db-repository` 기본값 `[mirror.gcr.io/aquasec/trivy-db:2,ghcr.io/aquasecurity/trivy-db:2]`("in order of priority"), `--java-db-repository`도 같은 두 곳 | `trivy fs --help`(aquasec/trivy:0.70.0) 실측 |
| R21 | SchemaStore `dependabot-2.0.json`(draft-07, `$id` `https://json.schemastore.org/dependabot-2.0.json`)에 `cooldown`이 있고 `/definitions/update`·`update/properties/cooldown`·`groups/additionalProperties`·`ignore/items` 등이 `additionalProperties: false` | 2026-12-04 내려받아 구조 확인(scratchpad) |
| R22 | 이 저장소는 PUBLIC이다. 의존성 그래프 SBOM API(`GET /repos/.../dependency-graph/sbom`)가 404를 돌려준다 — 의존성 그래프가 꺼져 있을 수 있다(경고의 전제) → 결정 1 실행 때 함께 확인 | `gh repo view`, `gh api` |
| R23 | composite 액션(`uses:`) 단계의 `continue-on-error` 표현식은 단계 실행 **뒤** 그 단계의 `ExecutionContext.ExpressionValues`로 평가되는데(`StepsRunner.cs` → `ExecutionContext.ApplyContinueOnError`), composite 핸들러가 실행 중에 그 값의 `steps`를 액션 내부 범위로 바꾼다(`Handlers/CompositeActionHandler.cs` 174행 `ExecutionContext.ExpressionValues["steps"] = ...GetScope(childScopeName)`). 그래서 바깥 단계(`steps.npm-scan-gate`)를 볼 수 없어 거짓이 된다. 같은 job의 일반 단계 `if`는 바깥 문맥이라 정상 | PR #340 검증 커밋 ②a CI(run 47291626338: 판정 `blocking=false`, 보고 단계 실행, 스캔 conclusion `failure`, job 실패) + `actions/runner` main 소스(2026-12-04 조회) |
| R14 | GitHub의 Gradle 보안 업데이트는 dependency submission API로 의존성 그래프를 제출해야 한다. 이 저장소 workflow에는 제출 단계가 없다 | [Supported ecosystems — Gradle](https://docs.github.com/en/code-security/reference/supply-chain-security/supported-ecosystems-and-repositories#gradle)(리뷰 1라운드 인용), `ci.yml` |

## 2. 설계 제약

- 새 서드파티 액션을 들이지 않는다. 이미 SHA로 고정한 `trivy-action`을 같은 SHA로 한 번 더 호출한다.
- 브랜치 보호(필수 체크)는 바꾸지 않는다. 기존 필수 job 안에 둔다.
- `frontend/package*.json`·`build.gradle`은 최종 diff에서 바꾸지 않는다. 바꾸면 lock 재생성과 공용 코드 전체 시험 대상이 된다. 일회성 검증 커밋(§7)의 변경은 되돌린다.
- 기존 예외 규칙(`statement`·`expired_at` 필수, 범위 축소)은 그대로 둔다. 다만 이 "필수"는 Trivy가 강제하지 않는 리뷰 규칙이다(Trivy에서 두 필드는 선택이고 `statement`는 필터링에 쓰이지 않는다 — [Trivy filtering](https://trivy.dev/docs/latest/configuration/filtering/#trivyignoreyaml)). `expired_at`이 지나면 예외가 적용되지 않는 것은 R12로 확인했다.

## 3. 쟁점과 결정 (사용자 결정 2026-12-03~04, grilling Q1~Q6)

### 결정 1 — 보안 수정 통로: Dependabot 경고 + 보안 업데이트를 켠다 (Q1)
- 이유: 14일 규칙의 예외("알려진 취약점 수정은 기다리지 않음")를 자동으로 받을 통로다. cooldown은 보안 업데이트에 적용되지 않으므로(R4) 규칙과 맞는다. 꺼 두면(R1) 보안 수정 PR이 아예 오지 않는다.
- 범위: 이번에 확실히 기대하는 대상은 **npm**(lock이 있음)이다. gradle은 의존성 그래프 제출이 없어 보안 PR을 기대하지 않는다(R14). docker의 보안 업데이트 지원 여부는 **미확인**이라 문서에 단정하지 않는다. 열린 보안 PR 상한은 10개로 고정이다(R6).
- 시점(Q6): **PR 머지 뒤** 실행 직전에 다시 확인받고 켠다(`gh api -X PUT repos/Noname-dev01/CMS/vulnerability-alerts`, 이어서 `-X PUT .../automated-security-fixes`). 저장소 설정이라 이 PR의 diff에는 없다. 켠 날짜와 재조회 결과는 이 문서 §9와 `docs/dependabot.md`에 적는다(문서 반영은 후속 커밋 또는 머지 전이면 이 PR).

### 결정 2 — Trivy 스캔에 dev 의존성을 포함한다 (Q2)
- 이유: vite·rolldown·esbuild·vitest 같은 빌드 도구는 CI와 개발 PC에서 실행되는 공급망이다. 빼면 92개 중 7개만 본다(R8).
- 방법: 액션 입력에 해당 옵션이 없어 단계 `env`에 `TRIVY_INCLUDE_DEV_DEPS: 'true'`를 준다(R9·R10 ②).
- 소음(개발 서버 전용 취약점 등)은 `.trivyignore.yaml` 예외로 처리한다(결정 6).

### 결정 3 — 단계 위치: `prod-smoke` job 끝 (Q3)
- 이유: 필수 체크라 브랜치 보호를 바꿀 필요가 없다. 기존 이미지 스캔 바로 뒤라 보안 스캔이 한곳에 모인다.
- `if: ${{ !cancelled() }}`: 앞 단계(스모크·이미지 스캔)가 **실패해도** 이 단계는 돈다. job 시간 제한(30분) 초과나 취소에는 돌지 않는다 — 실측 3분 내외라(R13) 위험은 낮다. `!`로 시작하는 맨 표현식은 YAML 태그로 해석되므로 반드시 `${{ }}`로 감싼다.
- `timeout-minutes: 5`: DB 다운로드가 멈춰도 job 제한을 다 쓰지 않게 한다.
- 보호 범위(v4 변경): 이 단계는 **npm 의존성을 바꾼 PR만 머지 차단**한다(결정 7). 그 밖의 PR에서는 돌되 결과만 보고한다. Q3의 의미가 "모든 PR 차단"에서 "lock 변경 PR 차단"으로 바뀌었다(2026-12-04 사용자 수정 요청). 빌드 도구는 이 단계 전에 이미지 빌드 안에서 실행되므로 CI 실행 환경을 미리 보호하지는 않는다.
- `skip-setup-trivy`는 쓰지 않는다. 앞 이미지 스캔이 건너뛰어지면(스모크 실패) Trivy가 설치되지 않은 상태이기 때문이다.

### 결정 4 — npm Dependabot: 주 1회, cooldown 14일, 메이저 무시, 마이너·패치 묶음 (Q4)

```yaml
  - package-ecosystem: "npm"
    directory: "/frontend"
    schedule:
      interval: "weekly"
    cooldown:
      default-days: 14
    ignore:
      - dependency-name: "*"
        update-types: ["version-update:semver-major"]
    groups:
      npm:
        patterns:
          - "*"
        update-types:
          - "minor"
          - "patch"
```

- cooldown 14: 직접 의존성의 버전 업데이트를 배포 후 14일 지난 버전으로 제한한다(R3). 보안 업데이트에는 적용되지 않는다(R4, 의도한 예외).
- 메이저 무시: **버전 업데이트**의 메이저 상향만 막는다. 다른 생태계와 같다. React 20·Vite 9 같은 이행은 코드 수정이 따르는 별도 작업이다. 보안 업데이트에는 이 무시가 적용되지 않아(R16), 수정판이 다음 메이저에만 있으면 메이저 보안 PR이 올라올 수 있다. 그때는 그 PR을 머지하지 않고 이슈로 바꿔 이행 작업으로 계획한다. 그동안의 위험은 `.trivyignore.yaml` 예외(사유·만료일)로 기록하거나, 영향이 크면 우선 처리한다. 설정으로 보안 PR을 막지는 않는다.
- 묶음: `react`·`react-dom`처럼 함께 올라야 하는 패키지가 따로 오면 하나만 올라 CI가 깨진다. `patterns: ["*"]`를 명시한다(github-actions 묶음과 같은 형태).

### 결정 5 — 전이 의존성 14일 구멍: 한계 기록 + 머지 전 배포일 확인 절차 (Q5)
- Dependabot은 lock을 다시 만들 때 `--before`를 쓰지 않는다. 그래서 직접 의존성 갱신이 범위를 올리거나 새 의존성을 끌어오면, 범위 안 최신(14일 미만일 수 있음) 전이 버전이 lock에 들어올 수 있다(R5 미확인).
- `docs/dependabot.md` "한계"에 적고, 처리 원칙에 다음을 더한다.
  1. 머지 전 lock diff에서 바뀐 패키지의 배포일을 `npm view <패키지> time --json`으로 확인한다(그 버전의 항목).
  2. 14일 미만이 있으면 **기본은 기다리기**다. PR은 **열어 둔 채** 재검토 날짜(가장 늦은 배포일 + 14일)를 PR 댓글로 남긴다. 닫지 않는다 — 닫으면 Dependabot은 같은 버전을 다시 제안하지 않는다. 대기 중 Dependabot이 PR을 다시 만들어 lock이 바뀌면 1을 다시 한다.
  3. 기다릴 수 없으면 PR 브랜치에서 Gradle이 받은 Node의 npm(11.19.1, R15 — `.gradle/nodejs/node-v*/`, 루트 `CLAUDE.md` "npm 버전 규칙")으로 lock을 다시 만든다. **기존 `frontend/package-lock.json`과 `frontend/node_modules`를 지운 뒤** `npm install --before=<오늘-14일>`을 실행한다(기존 lock을 두면 이미 잠긴 날짜 미달 버전이 그대로 남을 수 있다). 성공하면 1을 결과 lock에 다시 한다. 날짜 조건을 만족하는 트리가 없어 npm이 실패하면 2로 돌아가 기다린다.
  - 이미 닫은 PR의 갱신이 필요해지면 사람이 같은 방식(3)으로 직접 갱신 PR을 만든다.
  4. **보안 업데이트 PR의 예외는 좁다.** 권고 ID의 수정판과 그 수정에 필요한 부모 갱신만 14일을 면제한다. 같은 PR에 무관한 14일 미만 변경이 섞이면 기다리거나 분리한다. 머지 커밋 본문에 권고 ID를 남긴다(`.npmrc` 규칙).
- 새 도구는 만들지 않는다. CI 배포일 검사는 후속 이슈 후보로 둔다.

### 결정 6 — 예외 파일의 범위 지정 방식
- `paths: "package-lock.json"`는 그 lock 안의 **같은 ID 전부**에 적용된다(R10 ③). 파일 대상 스캔이라 `frontend/package-lock.json`으로는 맞지 않는다.
- 특정 패키지·버전만 예외로 둘 때는 `purls: "pkg:npm/<이름>@<버전>"`을 쓴다(R12). 같은 ID가 다른 패키지·버전에 생기면 계속 검출된다.
- `.trivyignore.yaml` 머리 주석을 "prod 이미지 + npm lock 스캔 공용"으로 고치고, 형식 예에 이미지(`paths: app/app.jar`)와 npm(`purls`·`paths: package-lock.json`)을 함께 둔다.

### 결정 7 — 변경 파일에 따른 차단/보고 (v4, 사용자 수정 요청 1)
- 목적: 무관한 PR(문서·Java 코드 등)이 그 PR과 상관없이 새로 공개된 npm 취약점 때문에 막히지 않게 한다. 이미 들어온 의존성의 새 취약점은 Dependabot 경고(결정 1 — 기본으로 쓰기 이상 권한자에게 critical·high 이메일, R17)와 결정 10으로 잡는다.
- **차단 대상 파일**(하나라도 바뀌면 차단): `frontend/package-lock.json`, `.trivyignore.yaml`, `.github/workflows/ci.yml`(스캔 설정이 있는 파일 — 단계 단위로 좁히지 않는다. 워크플로 변경은 드물고, 좁히려면 YAML 구조 비교가 필요해 과하다), 판정 스크립트 `scripts/ci/npm-scan-gate.sh`. `frontend/package.json`은 넣지 않는다 — 의존성 변경은 lock 변경을 동반하고(`npm ci`가 불일치를 거부), 스크립트·설명만 바뀐 경우 스캔 결과에 영향이 없다.
- **판정 방법(새 액션 없음)**: `prod-smoke`의 `actions/checkout`에 `fetch-depth: 2`를 준다. `pull_request`에서 체크아웃되는 커밋은 PR 병합 커밋(`refs/pull/N/merge`, `GITHUB_SHA` = "last merge commit of the pull request merge branch", R18)이고, 병합 커밋의 첫 부모가 base 끝이므로 `git diff --no-renames --name-only HEAD^1 HEAD`가 PR이 바꾸는 파일이다. `--no-renames`: 이름 변경을 감지하면 `--name-only`가 새 경로만 내므로(리뷰 4라운드 #2, [git diff](https://git-scm.com/docs/git-diff)), 삭제·추가 두 경로가 모두 나오게 한다. `push`(master)에서는 squash 커밋의 첫 부모가 직전 master라 같은 명령이 그 커밋의 변경이다.
- **스크립트가 판정 전체를 소유한다**(리뷰 4라운드 #1): `scripts/ci/npm-scan-gate.sh`가 이벤트 이름을 인자로 받아 부모 검사와 `git diff`를 **직접 실행하고 종료 코드를 확인**한다(파이프로 목록을 넘기지 않는다 — Actions 기본 `bash -e`에는 `pipefail`이 없어 상류 실패가 빈 목록으로 보인다). 결과 변수는 `true`로 시작하고, 부모 검사·diff가 모두 성공하고 차단 대상이 목록에 없을 때만 `false`가 된다. `$GITHUB_OUTPUT`에는 끝에서 **한 번만** 쓴다. 스크립트가 중간에 죽어 출력이 없으면 아래 조건 때문에 차단으로 처리된다.
- **판정 실패 시 차단(fail-closed)**: `HEAD^1`이 없거나 `git diff`가 실패하면 `true`. `pull_request`인데 HEAD가 병합 커밋(부모 2개)이 아니어도 `true`. 로그에 HEAD·부모·변경 파일 목록·판정을 찍는다.
- **차단하지 않을 때**(v7 변경): 스캔 단계는 `continue-on-error: true`로 고정하고 결과는 `outcome`으로만 읽는다(실패해도 단계 `conclusion`은 `success`, `outcome`은 `failure` — R19). 차단은 뒤의 `Enforce npm scan gate` 단계가 한다: `if: ${{ !cancelled() && steps.npm-scan.outcome != 'success' && steps.npm-scan-gate.outputs.blocking != 'false' }}`이면 `exit 1`. 출력이 **정확히** `'false'`일 때만 비차단이다(누락·비정상값 → 차단, 판정 단계 실패는 그 자체로 job 실패). v6까지는 스캔 단계에 `continue-on-error: ${{ steps.npm-scan-gate.outcome == 'success' && steps.npm-scan-gate.outputs.blocking == 'false' }}`를 두었으나 **composite 액션(`uses:`) 단계에서는 동작하지 않았다**(R23).
- **보고 단계**: `if: ${{ !cancelled() && steps.npm-scan-gate.outputs.blocking == 'false' && steps.npm-scan.outcome == 'failure' }}` — 상태 함수를 명시해 앞 단계(스모크·이미지 스캔)가 실패한 뒤에도 돈다(리뷰 4라운드 #3, 생략하면 암묵적 `success()`). `::warning::`과 `$GITHUB_STEP_SUMMARY`에 "npm lock 스캔 실패: 취약점 검출 또는 실행 오류 — 로그 확인 필요. 이 PR은 차단 대상 파일(목록) 변경이 없어 머지를 막지 않음"을 남긴다. `outcome`은 실패 원인(취약점·설치·DB·대상 오류)을 구분하지 않으므로 "취약점 발견"으로 단정하지 않는다(리뷰 4라운드 #4).
- 새 액션(`dorny/paths-filter` 등)을 쓰지 않는 이유: 새 서드파티 의존성 없이 git 두 커밋 비교로 충분하다(설계 제약).
- **기존 prod 이미지 Trivy는 바꾸지 않는다**(범위 밖). 그 단계는 여전히 모든 PR을 차단한다 — 두 스캔의 동작 차이를 `docs/deployment.md`에 적는다.

### 결정 8 — 취약점 DB 다운로드 간헐 실패 완화 (v4, 사용자 수정 요청 3)
- 확인 결과 **이미 지원되고 이미 켜져 있다**. 추가 설정은 넣지 않는다.
  - 저장소 폴백: Trivy 0.70.0의 `--db-repository` 기본값이 `[mirror.gcr.io/aquasec/trivy-db:2, ghcr.io/aquasecurity/trivy-db:2]`(우선순위 순)다(`trivy fs --help` 실측, R20). Java DB도 같은 두 곳이다.
  - 캐시 재사용: 고정 SHA의 액션은 `cache` 입력 기본 `true`로 `actions/cache`(v5.0.5 SHA 고정)에 `cache-dir`를 키 `cache-trivy-<날짜>`·복원 키 `cache-trivy-`로 저장·복원한다(R9 `action.yaml` 140~146행). 이미지 스캔과 npm 스캔이 같은 기본 `cache-dir`라 같은 job에서 받은 DB를 재사용한다.
- 이미지 스캔과 어긋나지 않게 `cache`·`cache-dir`·DB 저장소를 두 단계 모두 기본값으로 둔다.

### 결정 9 — `dependabot.yml` 머지 전 스키마 검증: 로컬 일회 검증 (v4, 사용자 결정 2026-12-04)
- SchemaStore `dependabot-2.0.json`(draft-07)에 `cooldown`이 있고, `update`·`cooldown`·`groups`·`ignore` 항목이 `additionalProperties: false`라 키 오타를 잡는다(2026-12-04 내려받아 확인, R21).
- 검증 도구가 로컬·CI 어디에도 없다(Python `jsonschema` 미설치). 사용자 결정: **scratchpad 임시 Python 가상환경(`jsonschema`·`PyYAML`)으로 머지 전에 한 번 검증**하고 결과(도구 버전·스키마 내려받은 날짜·통과 여부·일부러 넣은 오타의 실패)를 §9에 기록한다. **저장소에는 도구를 추가하지 않는다**(CI 단계 없음). 같은 절차를 `docs/dependabot.md`에 적어 앞으로 `dependabot.yml`을 바꿀 때 따른다.
- 이유: 저장소·CI에 새 의존성을 들이지 않고 이번 변경의 키 오류를 머지 전에 잡는다. `dependabot.yml`은 드물게 바뀐다.
- 한계: 앞으로의 변경은 사람이 절차를 따라야 검증된다. 스키마로 못 잡는 의미 오류(디렉터리 오타, 생태계 인식 실패 등)는 F4(머지 뒤 확인)로 남긴다.

### 결정 10 — master 예약 스캔을 넣지 않는다 (v4, 사용자 결정 2026-12-04)
- 이미 들어온 npm 의존성의 새 취약점은 **Dependabot 경고 메일**로 받는다(결정 1 — 기본으로 쓰기 이상 권한자에게 critical·high 이메일, R17).
- 이유: Trivy 예약 스캔과 경고가 같은 일을 두 번 하는 것을 피하고, 예약 워크플로의 관리 대상(공개 저장소 60일 비활성 자동 꺼짐·알림 수신자 — 문서 요약으로만 확인)을 늘리지 않는다.
- 한계: Trivy DB가 GitHub 권고 DB 밖의 출처에서만 아는 취약점은 다음 lock 변경 PR이나 비차단 보고(결정 7)에서야 드러난다. 이 선택과 이유를 `docs/dependabot.md`에 적는다.

## 4. 바꿀 파일

| 파일 | 변경 |
|---|---|
| `.github/dependabot.yml` | npm 항목(결정 4), 머리 주석에 npm·14일·보안 예외 한 단락 |
| `.github/workflows/ci.yml` | `prod-smoke`의 checkout에 `fetch-depth: 2`. 끝에 세 단계: ① `Decide npm scan gate`(id `npm-scan-gate`, `if: ${{ !cancelled() }}`, `bash scripts/ci/npm-scan-gate.sh "${{ github.event_name }}"`) ② `Scan frontend npm lock (Trivy)`(id `npm-scan`, `if: ${{ !cancelled() }}`, `continue-on-error: true`, `timeout-minutes: 5`, `scan-type: fs`, `scan-ref: frontend/package-lock.json`, `scanners: vuln`, `severity: CRITICAL,HIGH`, `ignore-unfixed: true`, `exit-code: '1'`, `trivyignores: .trivyignore.yaml`, `env: TRIVY_INCLUDE_DEV_DEPS: 'true'`) ③ `Report npm scan result`(결정 7의 `if`, 비차단 실패일 때 `::warning::`·step summary) ④ `Enforce npm scan gate`(결정 7의 `if`, 차단 대상이면 `::error::` + `exit 1`). 기존 이미지 스캔 주석의 "trivy fs로는 앱 의존성을 해석할 수 없다"가 Gradle 이야기임을 밝힌다 |
| `scripts/ci/npm-scan-gate.sh`(신규) | 부모 검사·`git diff --no-renames --name-only HEAD^1 HEAD`를 직접 실행하고 종료 코드를 확인해 `blocking=true\|false`를 끝에서 한 번 `$GITHUB_OUTPUT`에 쓴다(결정 7, fail-closed). 차단 대상 목록을 한곳에 둔다 |
| `.trivyignore.yaml` | 머리 주석(결정 6). 목록은 그대로 `[]` |
| `docs/dependabot.md` | 감시 표에 npm 행, npm 운영(14일·cooldown·묶음), 보안 업데이트 설정·범위(결정 1), 새 취약점 알림 경로와 예약 스캔을 두지 않은 이유(결정 10), 한계(전이 14일·`.npmrc` 반영 미확인), 처리 원칙(결정 5), `dependabot.yml` 변경 시 스키마 검증 절차(결정 9), `trivy-action` 갱신 PR 재확인 규칙 |
| `docs/deployment.md` | "CI 배포 게이트"에 npm lock 스캔 항목(차단 대상 파일을 바꾼 PR만 차단, 나머지는 보고 — 이미지 스캔은 모든 PR 차단이라는 차이). "스캔 실패 시 절차"에 npm 경우: 그 패키지만 수정판으로 올리고(`--before` 예외) 커밋 본문에 권고 ID, 예외는 `purls` 우선 |
| `CLAUDE.md`(루트) | 102행 CI 배포 게이트 문장에 "npm lock 스캔"을 더하고, npm 버전 규칙 문장에 Dependabot(cooldown 14일)을 한 구절 더한다 |
| `adversarial-review/plan/README.md` | 인덱스 행 |

## 5. 성공 기준

1. **최종 설정이 실제 lock을 검사한다.** 로컬에서 CI와 같은 옵션(Trivy 0.70.0, `TRIVY_INCLUDE_DEV_DEPS=true`, 같은 ignore 파일·대상)으로 `--list-all-pkgs --format json` 스캔해 대상 유형 `npm`, 패키지 92개, 취약점 0건, exit 0을 확인한다.
2. **PR CI에서 단계가 돈다.** `prod-smoke`에 새 단계가 성공으로 찍히고 로그에 `Running Trivy with options: trivy fs frontend/package-lock.json`과 `TRIVY_INCLUDE_DEV_DEPS: true`(단계 env 표시)가 보인다. 판정 단계 로그에 HEAD가 부모 2개인 병합 커밋이고 `HEAD^1`이 PR의 base 끝(`github.event.pull_request.base.sha`와 같음)이며, 변경 목록에 `.github/workflows/ci.yml`이 있어 `blocking=true`로 찍힌다.
3. **차단 경로(일회성 검증 커밋 ①).** 최종 설정 그대로 `frontend/package.json`에 dev 의존성 `lodash: 4.17.15`를 넣고 Gradle Node의 npm으로 lock을 갱신해 push한다. 기대: 이미지 빌드·스모크 성공(`ignore-scripts`), npm 스캔 단계만 **lodash 4.17.15의 CVE로** 실패하고(설치·DB 오류 아님) `prod-smoke` job이 실패한다.
4. **보고 경로(일회성 검증 커밋 ②a·②b).** 이 PR은 `ci.yml`·스크립트·`.trivyignore.yaml`(주석)을 바꾸므로 목록을 좁히지 않으면 비차단 경로를 탈 수 없다. 그래서 ①을 되돌린 뒤(lock은 base와 같아짐) 차단 대상 목록을 잠시 **`frontend/package-lock.json` 하나로** 좁힌다. 스캔 결과를 보기 전에 판정 단계 로그에서 변경 목록에 그 파일이 없고 `blocking=false`인지 먼저 확인한다. 검증이 끝나면 목록·`scan-ref`·넣은 단계를 최종 설정으로 되돌린다(성공 기준 5).
   - ②a: `scan-ref`를 lodash 사본(`.ci-verify/package-lock.json`)으로 잠시 바꾼다. 기대: 판정 `blocking=false`, 스캔 단계 `outcome=failure`(lodash CVE), `prod-smoke` job **성공**, `::warning::` 주석과 step summary가 보인다.
   - ②b: `scan-ref`를 존재하지 않는 경로로 바꾸고, 스모크 앞에 잠시 `run: exit 1` 단계를 넣는다. 기대: 스캔 단계가 **실행 오류**로 실패하고, 보고 단계가 앞 단계 실패 뒤에도 돌아 중립 문구("취약점 검출 또는 실행 오류")로 남긴다. job은 넣은 실패 단계 때문에 실패한다(npm 스캔 때문이 아님을 로그로 확인).
   이 검증은 `continue-on-error`·보고 경로를 본다. 목록 판정 자체는 성공 기준 6이 본다.
5. **되돌린 최종 커밋**으로 CI가 다시 모두 성공한다(①·② 변경이 최종 diff에 남지 않음, squash 머지).
6. **판정 스크립트 확인(로컬, 임시 git 저장소)**: scratchpad에 base·PR 브랜치를 만들어 `git merge --no-ff`로 병합 커밋을 만든 뒤 스크립트를 실행한다(`GITHUB_OUTPUT`은 임시 파일). 기대값 — 문서만 → false, `frontend/package-lock.json` 수정 → true, 같은 파일 **삭제** → true, 같은 파일 **이름 변경** → true(`--no-renames`), `.trivyignore.yaml` → true, `.github/workflows/ci.yml` → true, 스크립트 자신 → true, `frontend/package.json`만 → false, 경로 부분 일치(`frontend/package-lock.json.bak` 추가) → false, **여러 커밋 PR**의 병합 결과 → 전체 변경 기준으로 판정, 부모 1개 커밋에서 `pull_request` → true, `HEAD^1` 없음(커밋 1개 저장소) → true, **부모 검사 성공 후 diff만 실패** → true. 마지막 경우는 `PATH` 앞에 `git` 래퍼(첫 인자가 `diff`면 종료 코드 128, 나머지는 실제 git으로 전달)를 둬서 만들고, 로그로 부모 검사 통과 → diff 호출·실패 → `blocking=true`가 `GITHUB_OUTPUT`에 한 번만 쓰였는지 확인한다(잘못된 `GIT_DIR`는 부모 검사에서 먼저 실패해 이 경로를 검증하지 못한다 — 리뷰 5라운드 #2). 워크플로 조건은 출력 누락·비정상값(`''`·`'yes'`)이 비차단이 되지 않음을 표현식 검토로 확인한다(`== 'false'`만 허용).
7. **예외 동작**: `purls`는 그 패키지·버전만, `paths: package-lock.json`은 lock 안 같은 ID 전부를 빼고, 다른 버전 `purls`·만료된 예외는 빼지 않는다(R10 ③·R12, 로컬 실측 기록).
8. **스키마 검증**(결정 9, 로컬 일회): `dependabot.yml`이 SchemaStore 스키마를 통과한다. 일부러 넣은 오타(예: `cooldown.default-day`)는 실패한다.
9. **머지 뒤**: Dependabot이 npm 설정을 오류 없이 읽는다(Insights → Dependency graph → Dependabot의 `/frontend` 행). 의존성 그래프·경고·보안 업데이트가 켜져 있다(`gh api` 재조회, R22).

## 6. 놓치기 쉬운 실패 모드와 고정 수단

TDD 제외 대상(설정·문서)이라 실측과 CI 로그로 고정한다.

| # | 실패 모드 | 고정 수단 |
|---|---|---|
| F1 | 단계 `env`가 composite 액션 안의 Trivy까지 전달되지 않아 dev 의존성이 조용히 빠진다(7개만 검사) | 성공 기준 3: lodash는 dev 의존성이라 env가 전달되지 않으면 검출되지 않는다. 실패하면 전달된 것이다 |
| F2 | `if`·`continue-on-error` 표현식을 잘못 써서 워크플로 파싱 실패 → CI 전체가 돌지 않거나, 비차단이어야 할 PR이 막힘 | `${{ }}` 감싸기 + 성공 기준 2·4 |
| F3 | 예외를 `paths: frontend/package-lock.json`으로 적어 듣지 않거나, `paths`로 넓게 적어 다른 패키지의 같은 ID까지 숨김 | 결정 6 형식을 `.trivyignore.yaml` 주석·`docs/deployment.md`에 고정, 성공 기준 7 |
| F4 | `dependabot.yml` 의미 오류는 스키마로도 PR CI로도 잡히지 않는다(머지 뒤에야 드러남) | 결정 9의 스키마 검증(문법·키) + 성공 기준 9를 머지 후 확인 항목으로 남기고 결과를 §9에 적는다 |
| F5 | 취약점 DB 다운로드 실패(레지스트리 요청 제한)로 단계가 간헐 실패 | 결정 8(기본 폴백·캐시) + `timeout-minutes: 5`. 비차단 PR에서는 실패가 머지를 막지 않는다. 차단 PR에서 실패하면 외부 원인으로 판정해 재실행한다(루트 `CLAUDE.md` 4항) |
| F6 | 변경 파일 판정이 틀려 lock을 바꾼 PR이 비차단으로 빠진다(얕은 checkout으로 `HEAD^1` 없음, 병합 커밋이 아님, diff 실패가 빈 목록으로 보임, 이름 변경으로 옛 경로 누락, 경로 부분 일치, 출력 누락) | 스크립트의 diff 소유·fail-closed, `--no-renames`, 정확한 경로 일치, `== 'false'`만 비차단, 성공 기준 2·6 |
| F7 | 비차단 실패가 아무도 보지 않는 곳에 묻힌다 | `::warning::` 주석·step summary(성공 기준 4) + Dependabot 경고 메일(결정 1, R17) |

## 7. 검증 계획

- 로컬: 성공 기준 1·6·7·8. YAML 문법은 파서로 확인한다.
- Gradle 시험: 애플리케이션 코드·`build.gradle`·`frontend/package*.json`을 최종 diff에서 바꾸지 않으므로 관련 시험이 없다. 전체 시험은 PR CI에 맡긴다(루트 `CLAUDE.md` 4항, 공용 코드 목록에 해당 없음). 성공 기준 3·4의 일회성 커밋은 PR CI가 검증한다.
- PR CI: 성공 기준 2 → 3(검증 커밋 ①) → 4(②a·②b) → 5(되돌림 → 성공). CI 5회 정도(회당 약 6분).
- 머지 후: 결정 1 설정 켜기(재확인), 성공 기준 5.
- 실기(Playwright): 화면 변경이 없어 해당 없음.

## 8. 범위 밖 · 후속 후보

- CI에서 lock 전체의 배포일(14일)을 검사하는 스크립트(결정 5).
- npm `audit signatures`(레지스트리 서명·출처 증명 검사).
- Gradle 의존성 그래프 제출(dependency submission) — gradle 보안 업데이트를 받으려면 필요(R14).
- Node 버전(`build.gradle`의 `node { version }`)은 Dependabot이 추적하지 않는다. 사람이 올린다.

## 9. 구현·검증 결과 (2026-12-04, PR #340)

### 구현 파일
- `.github/workflows/ci.yml`(prod-smoke checkout `fetch-depth: 2`, 판정·스캔·보고·차단 4단계), `scripts/ci/npm-scan-gate.sh`(신규), `.trivyignore.yaml`(공용 주석), `.github/dependabot.yml`(npm), `docs/dependabot.md`·`docs/deployment.md`·루트 `CLAUDE.md`, 이 계획서·인덱스.
- 구현 중 설계 조정 1건: 결정 7의 비차단 구현을 composite 단계의 `continue-on-error` 표현식에서 `continue-on-error: true` + `Enforce npm scan gate` 단계로 바꿨다(v7, R23 — PR CI ②a에서 발견, runner 소스로 원인 확인).

### 로컬 검증
| 성공 기준 | 결과 |
|---|---|
| 1 실제 lock 검사 | Trivy 0.70.0, CI와 같은 옵션·예외 파일: 대상 `package-lock.json`(npm), 패키지 92개, 취약점 0건, exit 0 |
| 6 판정 스크립트 | 임시 git 저장소(Git 2.45.1) 17건 통과 — 문서만 false, lock 수정·삭제·이름 변경 true, `.trivyignore.yaml`·`ci.yml`·스크립트 true, `package.json`만 false, 부분 일치 false, 여러 커밋 true, lock 수정 후 되돌림 false, PR인데 병합 커밋 아님 true, push 문서만 false, 부모 없음 true, **부모 검사 통과 후 diff만 실패**(git 래퍼) true + 로그 경로 확인, `GITHUB_OUTPUT` 없음 → 종료 코드 1. `--no-renames`를 뺀 변이 사본은 이름 변경만 실패(시험의 판별력) |
| 7 예외 동작 | R10 ③·R12 실측대로 |
| 8 스키마 검증 | scratchpad 임시 가상환경(jsonschema 4.26.0·PyYAML 6.0.4), SchemaStore `dependabot-2.0.json`(Last-Modified 2026-12-02) — 실제 파일 통과, 오타 사본 `cooldown.default-day`·`groups.npm.update-type` 거부. `ci.yml`·`.trivyignore.yaml` YAML 파싱 정상 |

### PR CI 검증 (PR #340)
| 단계 | 커밋 | run | 결과 |
|---|---|---|---|
| 성공 기준 2 최종 설정 | `2383753`(병합) | 47290040721 | 3 job 성공. 판정 로그: HEAD 부모 2개, 첫 부모 `0f996d2` = base, `blocking=true`(ci.yml). 스캔 env `TRIVY_INCLUDE_DEV_DEPS: true`, `trivy fs frontend/package-lock.json` 성공 |
| ① 차단(v6 구조) | `35fd479` | 47290733081 | 스모크·이미지 스캔 성공, npm 스캔이 lodash 4.17.15 HIGH 4건(CVE-2020-8203·CVE-2021-23337·CVE-2026-4800 등)으로 실패 → prod-smoke 실패. dev 의존성이라 env 전달 확인(F1) |
| ②a 비차단(v6 구조) | `675165c` | 47291626338 | 판정 `blocking=false`, 보고 단계 실행됐으나 스캔 conclusion `failure`로 **job 실패 — 결함 발견(R23)** |
| ②a 비차단(v7 구조) | `b75a691` | 47292954695 | 1차: Maven Central 응답 오류로 이미지 빌드 실패(외부 원인) — 이때도 판정·스캔·보고는 돌았다. 재실행(2차): **prod-smoke 성공**, 스캔 conclusion `success`(outcome failure), 보고 실행·경고 주석, Enforce skipped |
| ① 차단(v7 구조) | `9fd18a9` | 47294502324 | 판정 `blocking=true`, lodash HIGH 4건, 보고 skipped, **Enforce 실패 → prod-smoke 실패**(오류 주석) |
| ②b 실행 오류 + 앞 단계 실패 | `04d4ba2` | 47295384417 | 강제 실패 단계 뒤 스모크·이미지 스캔 skipped, 판정 `blocking=false`·스캔·보고는 실행. 스캔은 Trivy `FATAL ... lstat`(대상 없음)로 실패, 중립 문구 경고, Enforce skipped, job 실패는 강제 단계 때문 |
| 5 되돌림 | `181d6c0` | (아래 최종 CI) | 설정이 수정 커밋 `700734d`와 동일, `frontend/`는 master와 동일, `.ci-verify` 없음 |

### 남은 확인(머지 뒤)
- 결정 1: Dependabot 경고·보안 업데이트 켜기(팀장이 사용자에게 따로 확인), 의존성 그래프 상태(R22) 확인.
- 성공 기준 9: Insights → Dependency graph → Dependabot의 `/frontend` 행, 첫 npm PR에서 `package.json` 정확한 버전 유지 여부.
