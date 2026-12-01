# PLAN: 병행 작업·Orca·오케스트레이션 규칙 재구성

> 상태: **구현·코드 리뷰 완료 (2026-12-01), PR 머지 대기** — 설계 v6(계획 리뷰 5라운드, 구현 승인 2026-12-01), D8 인계 시험 통과 · 경로: **경량 + 계획서·계획 리뷰**(사용자 결정 2026-12-01 — 코드·설정·의존성 변경 없음, 교훈 누락을 대조표로 검증하려고 계획 리뷰를 더함)
> 위험 변경: 없음(문서·전역 스킬·메모리·Orca 기록만)
> 기준: 저장소 `6a74802`, Orca **1.4.284**(`orca --version`). 원본 가이드는 `orca skills get orchestration --full`, `orca skills get orca-cli --full`, 각 명령 `--help`.

## 개정 이력

- v1 (2026-12-01): 최초 작성.
- v2 변경 (리뷰 1라운드, 9건 — 수용 6·일부 수용 3): ① codex 대행: 팀장은 한 명(대행 뒤 원래 팀장은 사용자 지시 없이 `run-use`로 되찾지 않음), 인계 실패 시 수동 경로, **이번 작업 안에서 시험 Run으로 `run-use` 인계·메일 수신을 시험**(사용자 결정 D8) — 작업 단계 3a. ② 재시도 전 대조 목록과 `--worktree`를 포함한 완전한 명령(6·7절). ③ `preview`의 `recently-active`는 다른 사유를 가리므로 점검 근거가 아니다 — 근거는 직접 한 4항목 점검, 자동 정리 여부는 검사 뒤 `report`로 확인(8절). ④ 수동 정리의 내용 동일성은 `patch-id`가 아니라 고정 범위 정확 비교, `git branch -d` 거부 시 멈추고 보고(L13·8절). ⑤ codex에서 작동하지 않는 장치(마이그레이션 보호 훅·패키지 `CLAUDE.md` 자동 로드·스킬)와 그 대신 지킬 것 목록(4·7절), F5를 이 목록 기준으로. ⑥ `rateLimits`가 없거나 `null`·`error`·낡으면 "모름"으로 보고만, `worker-start --agent codex --model gpt-6.1-sol`은 U6으로 — 기각: 상태를 바꾸는 명령 전부를 계획 단계에서 실행해 보는 것(과함, S4는 옵션 대조 + 읽기 명령 실행). ⑦ 정리 계기는 사용자의 "머지했어"이고 어느 세션이든 처리 가능, 즉시 수동 삭제는 사용자 요청 때만(8절). ⑧ 반영 순서(CMS PR 머지 → 스킬 push → 메모리 삭제)와 전환 문구, S6을 원격 반영까지. ⑨ G·L 표에 성격·확인일, S1 대조표에 현재 유효성 — 기각: 가이드 발췌문 수록(F2와 충돌, 절 이름까지만).
- v3 변경 (리뷰 2라운드, 3건 — 수용 3): ① 재시도는 원래 Task 스펙을 그대로 쓴다(`worker-start`는 `--task`·`--spec`·`--spec-file` 중 하나, G14) → 스펙을 처음부터 "재개 가능"하게(시작 시 진행 상황 확인 단계·codex 대체 규칙 경로 상시 포함), 추가 지시는 재시도 직후 `send --to dispatch:<새 id> --type handoff --body-file`(4·6절). ② G13을 실제 훅 두 개의 보호 항목 기준으로 고침(`protect-files.js`: 마이그레이션 두 디렉터리·`.env`/`.env.*` 편집 금지, `protect-temp-writes.js`: 시스템 임시 폴더·드라이브 루트 쓰기 금지), 7절 대체 규칙과 F5 대조를 항목별로. ③ D8 시험 순서 고정 — Task만 만들고 codex가 `run-use`한 **뒤에** codex가 팀원을 시작, `worker_done` 시각·codex 수신 시각·원래 팀장 수신 여부 기록(3a·S8).
- v4 변경 (리뷰 3라운드, 1건 — 수용): 재시도 직후 팀장이 `send`하는 추가 지시는 팀원이 메일함을 확인한 뒤에 도착할 수 있다(경쟁 조건). → 밀어 넣기를 없애고 **팀원이 묻는 방식**으로: 스펙의 재개 단계가 흔적(커밋 안 한 변경·`origin/master..HEAD` 커밋·PR)을 보면 재개로 판단하고, 변경 전에 `ask`로 팀장에게 "어디부터"를 묻고 답을 받은 뒤 시작한다. 흔적이 없으면 처음 시작으로 진행(4·6절).
- v5 변경 (리뷰 4라운드, 1건 — 수용): Git 흔적이 없어도 재시도일 수 있다(설계 질문·승인·외부 자원 준비 뒤 파일 수정 전 중단). `gh pr list`는 기본이 열린 PR만(GitHub CLI 2.95.0 `--help`). → 재시도 판정을 팀원이 아니라 **Task·Dispatch 이력을 아는 팀장**이 한다: 팀원은 **매번** 변경 전에 `ask`로 시작 확인을 하고, 팀장이 "처음" 또는 "재시도: 어디부터·받은 결정"을 `reply`한다. 팀원이 보내는 상태 요약의 PR 조회는 `--state all`, 조회 실패는 "흔적 없음"과 구분(4·6절).
- v6 변경 (리뷰 5라운드, 1건 — 수용): H4는 스킬 파일을 읽는 방법만 대체하고, 스킬 안의 Claude 전용 실행 지시(`feature` SKILL.md의 `Agent` 도구 `model: sonnet` 위임, `code-review-loop`의 `Skill` 호출, `commitPR`의 `run_in_background`·완료 알림, `AskUserQuestion`)는 처리하지 않았다 → 7절 H4에 도구별 대체 표 추가.

## 사용자 결정 (2026-12-01 대화)

| # | 결정 | 이유 |
|---|---|---|
| D1 | `docs/development-workflow.md` "병행 작업" 절(84~145행)을 **공통 규칙까지 전부 지우고 새로 쓴다**. 옛 내용은 교훈 목록(아래 L)으로 뽑아 대조표로 누락을 확인한다 | 가이드 옛 버전 명령, 시험 중 덧붙인 예외, 실제 운영이 서로 엇갈렸다(아래 K) |
| D2 | 새 규칙은 **별도 문서 `docs/parallel-work.md`** 에 둔다. `development-workflow.md`는 `/feature` 단계 규칙·머지 예약만 남긴다 | 한 파일에 한 관심사. 루트 `CLAUDE.md`·`commitPR`이 이 문서 하나를 가리키게 한다 |
| D3 | 운영 방식: **오케스트레이션(팀장·팀원)이 기본**, **hand-off는 사용자가 요청할 때만**, Claude 사용량이 바닥났을 때를 위한 **"codex 대행" 절**을 둔다 | hand-off는 사용자가 직접 붙을 때만 쓸모가 있다. 바닥나면 팀장·팀원이 같은 계정이라 함께 멈춘다 |
| D4 | 팀장은 팀원을 띄우기 전과 깨어날 때마다 `orca account list --json`의 `rateLimits.claude`를 보고, **5시간 창이나 주간 중 하나라도 90% 이상**이면 codex로 띄우기·넘기기를 **사용자에게 제안**한다(결정은 사용자) | 팀장이 사용량을 볼 수 있다(실측). 에이전트가 바뀌면 규칙·스킬·메모리·승인 방식이 달라지므로 사용자 결정이다 |
| D5 | 이 작업은 **이 세션이 worktree `orchestration-rules`(브랜치 `chore/orchestration-rules`)에서 직접** 한다 | 메인 체크아웃 브랜치를 건드리지 않는다. 새 규칙 시험은 다음 실제 작업에서 한다 |
| D6 | 오케스트레이션 찌꺼기를 **정리한다**: `ready`로 남은 `task_d59198c30361`을 닫고, 이후 작업은 새 Run에서 시작한다 | 끝나지 않은 일로 보이는 기록이 남아 있다 |
| D7 | hand-off·에이전트 교체는 **사용자가 요청하거나 승인할 때만** 한다 | 작업 방식이 바뀌는 결정이다 |
| D8 | codex 대행(`run-use` 인계)을 **이번 작업 안에서 시험 Run으로 시험**한 뒤 7절에 반영한다. 실패하면 7절은 수동 경로만 남긴다 | 리뷰 1라운드 1번 — 장애 때 처음 써 보는 복구 절차는 믿을 수 없다 |

## Context

2026-11-23(#310)·11-24(#320)·11-26(#330)에 세 번에 걸쳐 쌓은 병행 작업 규칙이 Orca 1.4.277 시절 가이드를 옮겨 적은 부분, 시험하며 덧붙인 예외, 실제 운영과 어긋났다. 11-30~12-01 PR #333·#334 정리 중 자동 정리가 한 번도 끝까지 되지 않았고(아래 L9~L12), 조사하니 꼬인 지점이 7개였다(K1~K7). 관련 GitHub 이슈는 없다(`worktree OR Orca OR 오케스트레이션 OR 병행` 검색 0건).

## 정찰 사실

### 바꿀 곳

| 위치 | 지금 | 비고 |
|---|---|---|
| `docs/development-workflow.md` 84~145행 | "병행 작업": 시작·섞이지 않게·동시 실행 제한·팀장·팀원·worktree 정리 | 다른 곳에서 이 절 내용을 시험하는 코드는 없다 |
| 같은 문서 162행 | "머지 예약" 5번 — 머지 뒤 `commitPR` 9단계, worktree 정리의 프로세스 종료는 승인 | 새 문서를 가리키게 고친다 |
| 같은 문서 3행 | "8단계 절차의 원본은 전역 명령 `~/.claude/commands/feature.md`" — 실제 원본은 `~/claude-skills/projects/cms/skills/feature` | **범위 밖**(후속 후보) |
| 루트 `CLAUDE.md` 161행 | "worktree를 여러 개 쓰거나 정리할 때는 `docs/development-workflow.md` "병행 작업"을 따른다" | 새 문서로 |
| `~/claude-skills/projects/cms/skills/commitPR/SKILL.md` 9단계 2번 | Orca worktree 분기(자동 정리에 맡김, 무시 파일 처리, `cleanup report`) | **별도 git 저장소** — `syncSkills`로 커밋·push(따로 승인) |
| 메모리 | `project-orca-cleanup-check`(전부), `feedback-memory-cleanup-after-merge` 17행, `project-test-speed` 24행, `MEMORY.md` 색인 | `reference-orca-rate-limits`(12-01 새로 씀), `project-test-env`(일회용 DB 요령)은 유지 |

### 가이드·CLI 사실 (Orca 1.4.284)

성격: **보장** = 가이드·`--help`에 적힌 동작, **관찰** = 우리 환경에서 본 것(재현 조건이 바뀌면 다를 수 있음). 확인일은 모두 1.4.284 기준.

| # | 사실 | 출처 | 성격·확인일 |
|---|---|---|---|
| G1 | `worker-start`에는 `--branch`가 없다(`--name`·`--base-branch`·`--repo`만). 새 worktree는 Orca 접두사 브랜치가 된다 | `worker-start --help` | 보장(옵션 부재)·관찰(접두사 11-26) · 12-01 |
| G2 | `worktree create`는 `--branch`(접두사 없이, 이미 있으면 숫자 접미사)와 `--agent`·`--prompt`를 받는다 | `worktree create --help` | 보장 · 12-01, 접미사는 관찰(원격 `origin/chore/parallel-work-rules`로 `-2`) |
| G3 | 끝난 팀원은 `worker_done` 약 2분 뒤 자동 해제(`autoReleaseAt`). 단 새 worktree(`new-child`·`new-top-level`)로 시작하면 `keepOpenByDefault` | `worker-release --help`, `worker-start --help` | 보장 · 12-01, 관찰 11-30 |
| G4 | `--retry-of`는 같은 Task를 재시도하고 배치를 물려받지 않는다(`--worktree` 다시 줌). `--agent`를 주면 다른 에이전트로 바꿀 수 있다 | `worker-start --help` | 보장 · 12-01 |
| G5 | `orchestration run-use --id <run_id>`: "Resume coordinating a Run". 밀린 메일은 `inbox --terminal run:<run_id> --full` | `run-use --help`, `check --help` | 보장(문구) · 12-01, **인계 동작은 D8 시험으로 확인** |
| G6 | 다른 에이전트와는 Orca 메일(`send`·`reply`·`check`)로만 연락한다. 터미널에 쳐 넣지 않는다 | orca-cli 가이드 "Messaging agents" | 보장 · 12-01 |
| G7 | 결과가 필요 없는 일(hand-off)은 `worktree create --name … --no-parent --agent <id> --prompt "<brief>"` | orca-cli 가이드 "Full Handoffs" | 보장 · 12-01 |
| G8 | Task 취소: 팀원을 멈추거나 포기한 뒤 `task-update --id <task> --status failed --result cancelled` | `task-update --help` | 보장 · 12-01 |
| G9 | 남은 사용량: `orca account list --json` → `result.rateLimits.claude`·`.codex`의 `session`(5시간)·`weekly`의 `usedPercent`·`resetsAt`·`updatedAt`·`status`·`error` | 실측 | **관찰(미문서화)** · 12-01 |
| G10 | `orca workspace cleanup run`은 같은 규칙으로 지금 돈다. 마지막 활동 1시간 조건은 건너뛰지 않는다 | `cleanup run --help`("nothing is forced") | 보장(문구)·관찰(preview) · 12-01 |
| G11 | 가이드: "Never make checkouts yourself; let `worker-start` create", "Never poll or run watch scripts"(메일함 `check`를 스크립트가 가져가는 문제) | orchestration 가이드 Recipe | 보장 · 12-01 |
| G12 | `codex exec -m gpt-6.1-sol`이 동작한다 | 이 계획의 리뷰 1라운드 실행 | 관찰 · 12-01. `worker-start --agent codex --model gpt-6.1-sol`은 미확인(U6) |
| G13 | Claude Code 전용 장치(`.claude/settings.json` 훅 2개 + 로드·스킬·메모리): **H1** `protect-files.js`(Edit/Write) — `src/main/resources/db/migration/`·`src/main/java/db/migration/`에서 `origin/master`(없으면 `master`)에 있는 파일 수정 금지, `.env`·`.env.*` 편집 금지(`.env.example` 허용). **H2** `protect-temp-writes.js`(Bash/PowerShell) — 시스템 임시 폴더(`/tmp`·`$TEMP`·`AppData/Local/Temp`, 세션 scratchpad 제외)·드라이브 루트 쓰기 금지. **H3** 디렉터리별 `CLAUDE.md` 자동 로드. **H4** 스킬(`/feature`·`commitPR` 등). **H5** 메모리. codex에서는 작동한다는 근거가 없다 | 두 훅 파일 머리 주석·코드, `.claude/settings.json`, 루트 `CLAUDE.md` 지침 파일 지도 | 관찰 · 12-01 |
| G14 | `worker-start`는 `--task <id>`·`--spec`·`--spec-file` 중 **하나**만 받는다 → `--retry-of` 재시도는 원래 Task 스펙을 쓰고 새 스펙을 함께 줄 수 없다. 끝난·진행 중 팀원에게는 `send --to dispatch:<id>`로 지시를 보낼 수 있다(진행 중이면 현재 차례가 끝날 때 받는다) | `worker-start --help` 사용법 줄, orchestration 가이드 "To talk to a worker" | 보장 · 12-01 |

### 꼬인 지점 (K)

| # | 내용 | 근거 |
|---|---|---|
| K1 | 문서는 worktree를 먼저 만들게 하는데 가이드는 직접 만들지 말라고 한다 — 의도한 예외인데 표시가 없다 | G1, G11, 112행 |
| K2 | 인수인계 문서를 팀원 worktree 루트에 둔다 — `--spec-file`은 내용을 프롬프트로 넘기므로 둘 이유가 없고, 남으면 자동 정리가 막힌다 | 118행, #333 추정(L11) |
| K3 | "끝난 팀원 터미널은 남아 있으니 놓아 준다" — 지금은 자동 해제 | 113행, G3 |
| K4 | hand-off가 `agent launch` + 루트의 인수인계 파일 — 가이드는 `worktree create --agent --prompt` 한 번 | 114행, G7 |
| K5 | 멈춘 팀원을 새 Task("이어받기")로 시작해 원래 Task가 `ready`로 남았다 | G4, `task_d59198c30361` |
| K6 | 실제 작업이 시험 Run("worker-start 시험(읽기 전용)", `run_d738df8521ee`)에 들어갔다 — Run을 언제 만드는지 규칙이 없다 | `run-list` |
| K7 | 머지 후 정리의 주체가 없다 — 팀원은 이미 해제됐는데 `commitPR` 9단계는 "작업한 세션"이 하는 것처럼 쓰여 있다 | G3, `commitPR` 9단계 |

## 교훈 목록 (L) — 옛 문서·메모·이번 대화에서 옮길 것

| # | 교훈 | 출처 |
|---|---|---|
| L1 | 이슈의 선행 조건과 `deferred`·`blocked` 라벨을 확인한 뒤 시작 | 옛 87행 |
| L2 | 큰 작업의 설계 질문을 먼저 끝내고 작은 작업을 시작(질문이 몰리지 않게) | 옛 88행 |
| L3 | 세션마다 다른 앱 포트(8081부터), 띄우기 전 비어 있는지 확인 | 옛 91행 |
| L4 | 앱은 띄울 때 PID를 기록하고 끌 때 대조, 포트만 보고 끄지 않음, 실기 끝나면 바로 끔 | 옛 92행 |
| L5 | dev DB는 공유 — 임시 데이터에 세션 구분 이름, 자기 것만 지움. 실기는 일회용 DB(3397부터) 권장 | 옛 93·117행 |
| L6 | 이전 작업의 완료 표시는 먼저 PR을 만드는 세션 하나만, 열린 PR에 같은 수정이 있으면 안 함 | 옛 94행 |
| L7 | `master` 반영은 코드 리뷰 뒤 한 번(충돌 예상 시 앞당김), PR 뒤 `strict`로 다시 반영, 재시험 범위는 루트 `CLAUDE.md` 4항 | 옛 95행 |
| L8 | 다른 세션도 겪을 함정은 발견 즉시 메모리에 | 옛 96행 |
| L9 | 동시 실행 개수 제한 없음, 신호 표(겹친 시험 실패·15분 초과·메모리 부족)가 나오면 제한 제안 | 옛 98~105행 |
| L10 | 살아 있는 codex broker(`app-server-broker.mjs`, `--cwd`가 그 worktree)가 있으면 자동 삭제가 "open in another program"으로 실패하고 반쯤 지워진 채 남는다. 이후 자동 정리는 다시 시도하지 않는다 | #323·#330 (11-26) |
| L11 | 세션이 살아 있는 터미널은 `terminal-running`으로 유지, 추적 안 된 파일은 `uncommitted-changes`로 유지 | #326, #333 |
| L12 | 메인 폴더 같은 경로에 같은 내용이 없는 무시 파일은 `ignored-files`로 유지 — 스크린샷은 복사, `data/**`는 출처 확인 뒤 삭제 승인, `.playwright-mcp/`는 삭제 승인, 그 밖(`.env.dev` 등)은 보고만. "무시된 파일이 있는 워크스페이스 유지" 설정은 끄지 않는다 | 옛 131~135행, #334 |
| L13 | 수동 정리 순서(**사용자 요청 때만**): 변경 없음·idle 확인 → 브랜치 내용이 squash 커밋과 같은지 **고정 범위 정확 비교**(`git diff <merge-base(PR head, squash^)> <PR head>`와 `git diff <squash>^ <squash>`를 바이트 비교 — `patch-id`는 공백 차이를 무시해 쓰지 않음, 다르면 멈추고 보고) → 무시 파일 처리 → broker 종료(PID·자식 보이고 승인, 종료 직전 재확인, 그 트리만) → `orca worktree rm`(`--force` 없이) → `git branch -d`(거부되면 멈추고 보고, `-D`는 승인 없이 쓰지 않음) | 옛 139~145행, 11-30·12-01 실행(그때는 patch-id — 리뷰 1라운드 4번으로 교체) |
| L14 | 검사는 매시간, 마지막 활동 1시간 뒤부터 대상. `recently-active`가 다른 사유보다 먼저 나오므로 1시간 전 판정으로 결론 내지 않는다. `report`(지난 검사)·`preview`(현재)는 조회만 | 옛 129·137행, 메모 |
| L15 | 팀장은 배정·조율·사용자 창구만, 코드 안 고침, 메인 체크아웃에서 브랜치를 만들거나 바꾸지 않음(11-26 `git switch -c` 사고). 팀장이 직접 고칠 일은 자기 worktree에서 | 옛 111·126행 |
| L16 | 팀원은 worktree 하나에 한 명, `/feature` 전 단계 | 옛 111행 |
| L17 | 배정 전 충돌 점검 — 모든 worktree의 `git status --short`·`git diff --stat origin/master...<브랜치>`, 겹치면 스펙에 적고 순서를 사용자에게 | 옛 116행 |
| L18 | 인수인계(스펙) 내용: 무엇을·왜와 받은 결정, 확인된 사실(줄 번호·"다시 확인할 것"), 위험 영역·경로(판정은 팀원), 병행 주의, 배정 자원, 첫 할 일 | 옛 118~124행 |
| L19 | 질문 경계 — 사실 확인은 팀장이 답, 사용자 결정(경로·grilling·계획 승인·커밋·PR·이슈·범위)은 대신 답하지 않음 | 옛 125행 |
| L20 | 팀원 사용량 한도(`usageLimitReached`)는 `escalation`으로 온다 | 옛 113행(11-26 실측) |
| L21 | 머지 예약 PR도 머지 뒤 `commitPR` 9단계, 프로세스 종료는 승인 | 옛 162행 |
| L22 | `cleanup run`은 1시간 조건을 건너뛰지 못한다 → 즉시 지우려면 점검 통과 뒤 수동 정리 | G10 |
| L23 | 원격에 같은 이름 브랜치가 남아 있으면 `worktree create --branch`가 숫자 접미사를 붙인다 — 만들기 전에 `git ls-remote --heads origin <브랜치>` | G2 |
| L24 | 팀장·팀원은 같은 Claude 계정 — 한쪽이 바닥나면 둘 다 멈춘다. 남은 양은 G9 | 12-01 대화 |

L 표의 성격: L1~L9·L15~L19·L21은 **CMS가 정한 규칙**(유효성 = 지금도 그 규칙을 원하는가, S1에서 확인), L10~L14·L20·L22~L24는 **관찰**(확인일은 출처 열의 날짜 — 1.4.277~1.4.284).

## 설계

### 새 문서 `docs/parallel-work.md` 구성

맨 위에 **원본 선언**: "기계 장치(명령·옵션·메일·재시도·해제)의 원본은 `orca skills get orchestration`과 `orca skills get orca-cli`다. 이 문서는 CMS가 더하는 규칙과 **가이드와 다르게 하는 것(이유 포함)** 만 둔다. 기준 Orca 1.4.284." 가이드가 이미 말하는 내용(`worker_done`·`escalation` 처리, 4명 안팎, 폴링 금지 등)은 다시 쓰지 않는다.

| 절 | 내용 | 옮겨 온 교훈·해소하는 꼬임 |
|---|---|---|
| 1. 운영 방식 | 팀장·팀원이 기본. hand-off·에이전트 교체는 사용자 요청·승인 때만(D3·D7). 에이전트끼리는 Orca 메일만(G6). 팀장 역할·금지, 팀원 한 worktree 한 명 | L15, L16 |
| 2. 시작 전 (팀장) | ① 이슈 선행 조건·라벨 ② 큰 작업 설계 질문 먼저 ③ 충돌 점검 ④ 사용량 확인(D4, 90%) ⑤ **작업 묶음마다 `run-create --objective`로 새 Run, Run id를 사용자에게 알림** | L1, L2, L17, L24, K6 |
| 3. worktree 만들기 | `git ls-remote --heads origin <브랜치>` 확인 → `orca worktree create --name <이름> --branch <접두사/이름> --base-branch origin/master --no-parent`. **가이드와 다른 점**: 가이드는 `worker-start`가 만들게 하지만 `--branch`가 없어(G1) 브랜치 전략을 못 지킨다 | L23, K1 |
| 4. 팀원 시작 | 스펙 파일은 **팀장 scratchpad**에 쓰고 `worker-start --environment local --spec-file <경로> --task-title … --worktree id:<repoId>::<경로> --agent <claude|codex>`(codex면 `--model gpt-6.1-sol`). worktree에 인수인계 파일을 두지 않는다. 스펙 필수 항목: L18의 6개 + **결과물과 완료 증거** + **읽을 규칙 파일 경로**(루트·손댈 패키지의 `CLAUDE.md`, 이 문서, 절차 `SKILL.md` 경로)와 커밋 규칙(한국어·본문 필수·attribution 줄 금지·모델명 금지) + **시작 확인 단계**("시작하면 파일을 바꾸기 전에 `git status --short`·`git log --oneline origin/master..HEAD`·`gh pr list --head <브랜치> --state all`을 보고(조회가 실패하면 '조회 실패'로 적는다), 그 결과를 담아 `ask`로 팀장에게 시작 확인을 보낸 뒤 **답을 받고 나서** 시작한다. 팀장이 '처음'이라고 하면 처음부터, '재시도'면 답에 적힌 위치와 결정대로 이어 간다") — 재시도 판정은 Task·Dispatch 이력을 아는 팀장이 한다 + **"codex로 실행되면 이 문서 7절의 대체 규칙을 따른다"** 한 줄. 재시도는 같은 스펙을 다시 쓰므로(G14) 이 항목이 처음부터 있어야 한다 | L18, K2, K3(자동 해제 전제), G13, G14 |
| 5. 진행 중 공통 | 포트·PID, dev DB·일회용 DB, 완료 표시 한 세션, `master` 반영, 함정 공유, 동시 실행 신호 표, 질문 경계 | L3~L9, L19 |
| 6. 멈춤·교체 | ① 멈춘 팀원은 가이드대로 판단(`lost`면 `worker-show`) ② **재시도 전 대조**: 이전 Dispatch가 settled인지(`worker-show`), 그 worktree에서 도는 앱·시험 프로세스(PID), `git status`·로컬 커밋, 원격 브랜치·PR(`gh pr list --head <브랜치>`), 답하지 않은 질문(`inbox --run`) — 이미 커밋·PR까지 갔으면 재시도 스펙에 "어디부터"를 적는다 ③ **같은 Task**로 `worker-start --environment local --task <id> --retry-of <dispatch> --worktree id:<repoId>::<경로> --agent <id>`(새 Task 금지 — 스펙은 원래 Task 것, G14) ③-1 추가 지시는 밀어 넣지 않는다 — 모든 팀원은 시작 확인 `ask`를 보낸다(4절). 팀장은 그 Task에 이전 Dispatch가 있으면(`worker-list --run`) "재시도"로 보고 ②의 대조 결과와 이전 Dispatch에서 받은 사용자 결정(`inbox --run`)을 담아 `reply`한다. 없으면 "처음"으로 답한다. 사용자 결정이 필요한 내용이면 사용자에게 먼저 묻는다 ④ 사용량 한도 `escalation`·사용량 90% 이상(D4)이면 codex 재시도(`--agent codex --model gpt-6.1-sol`)를 사용자에게 제안. `rateLimits`가 없거나 `null`·`status≠ok`·`error`면 "사용량 모름"으로 보고만 하고 막지 않는다 | L20, K5, D4, G4, G9 |
| 7. codex 대행 | Claude가 바닥나 팀장이 멈췄을 때 **사용자가** 메인 폴더에서 codex를 열고 "이 절을 읽고 Run `<id>`를 이어 가"라고 한다. codex 팀장 순서: `run-use --id` → `inbox --terminal run:<id> --full`·`worker-list --run`·`task-list` → 6절 ②의 대조 → 멈춘 Task 재시도 → 사용자 승인은 직접 받는다. **팀장은 한 명**: 대행이 시작되면 원래 Claude 팀장은 사용자 지시 없이 `run-use`로 되찾지 않는다. **인계가 실패하면**(`run-use` 거부, 메일 미수신) codex는 오케스트레이션 없이 그 worktree에서 PR·커밋·`git status`를 읽고 사용자와 직접 이어 간다. **"codex일 때 대신 지킬 것"** 표(G13 항목별): H1 — `src/main/resources/db/migration/`·`src/main/java/db/migration/`의 파일은 수정 전 `git cat-file -e origin/master:<경로>`로 확인해 있으면 고치지 않고 새 버전 파일을 만든다, `.env`·`.env.*`(`.env.example` 제외)는 편집하지 않는다 · H2 — 시스템 임시 폴더·드라이브 루트에 쓰지 않는다, 임시 파일은 저장소 밖 `~/codex-scratch/<작업명>/`에 · H3 — 손댈 패키지 디렉터리의 `CLAUDE.md`를 직접 읽는다(루트 `CLAUDE.md` 지침 파일 지도) · H4 — 절차는 `~/claude-skills/projects/cms/skills/<이름>/SKILL.md`를 읽고 따르되 Claude 전용 실행 지시는 이렇게 바꾼다: `Skill` 도구 호출 → 그 스킬의 `SKILL.md`를 직접 읽고 따름 / `Agent` 서브에이전트 위임(`feature`의 3파일 이상 위임 등) → 위임 없이 직접 구현(다른 에이전트에 맡기려면 사용자 승인 뒤 Orca 팀원으로) / `run_in_background`·완료 알림 → 포그라운드로 실행해 끝까지 기다림(긴 시험이면 사용자에게 알리고) / `AskUserQuestion` 질문 창 → 같은 선택지를 글로 보여 주고 사용자에게 직접 묻는다 / 그 밖에 대응이 없는 지시 → 멈추고 사용자에게 묻는다(임의 생략 금지) · H5 — 메모리 대신 스펙과 이 문서만 근거로, 모르면 사용자에게 묻는다 · 커밋 규칙(4절). D8 시험 결과를 여기에 적는다 | L24, G5, G13, D3, D8 |
| 8. 머지 후 정리 | **계기**: 사용자가 "머지했어"라고 할 때(머지 예약 PR 포함). 어느 세션이든(팀장이 바뀌었어도) `commitPR` 9단계로 처리 — 대상은 `gh pr view`·`git worktree list`로 찾는다. ① 머지 확인 ② **정리 전 점검**(이 점검이 근거다): 터미널(L11) · broker(L10, 살아 있는 프로세스만 종료 승인) · `git status --porcelain`(L11) · 무시 파일(L12). `cleanup preview`는 참고만 — `recently-active`가 다른 사유를 가리므로 깨끗하다는 증거가 아니다 ③ 기본은 자동 정리에 맡기고, 마지막 활동 1시간 뒤 검사가 지난 다음 `report`로 삭제됐는지 확인(남았으면 사유 보고) ④ **즉시 수동 정리는 사용자가 요청할 때만**(L13) | L10~L14, L21, L22, K7 |
| 9. hand-off (사용자 요청 시) | `orca worktree create --name … --branch … --base-branch origin/master --no-parent --agent <id> --prompt "<brief>"` 한 번, 인수인계는 프롬프트로만(파일 없음). 그 뒤 진행·머지 후 정리는 그 세션(사용자). 정리 전 점검은 8절과 같다 | K4, K2 |
| 부록. 첫 사용 때 확인 | U1~U5(아래) | — |

### 다른 파일

- `docs/development-workflow.md`: 84~145행 삭제, 그 자리에 "병행 작업은 `docs/parallel-work.md`" 한 줄. "머지 예약" 5번은 "머지가 확인되면 `commitPR` 9단계(Orca worktree면 `docs/parallel-work.md` 8절)"로.
- 루트 `CLAUDE.md` 161행: 새 문서를 가리킨다.
- `commitPR` 9단계 2번 Orca 분기: 세부 절차를 지우고 "프로젝트의 병행 작업 문서(CMS는 `docs/parallel-work.md` 8절, 없으면 `docs/development-workflow.md` "병행 작업")의 머지 후 정리를 따른다. 어느 세션이든 처리할 수 있다"로. 메인 폴더 pull·메모리 즉시 정리는 유지. 이 스킬은 CMS 전용(`projects/cms`)이라 다른 저장소에는 영향이 없다.
- **반영 순서**: CMS PR 머지 → 그 뒤 `commitPR` 스킬을 claude-skills에 커밋·push(`syncSkills`, 별도 승인) → 두 쪽 원격 반영을 확인한 뒤 메모리 삭제. 스킬 push가 늦어져도 옛 스킬 문구("프로젝트의 worktree 정리 문서")가 새 문서를 찾지 못할 뿐 삭제 동작은 하지 않으므로, 전환 기간에는 새 문서 8절을 직접 따른다.
- 메모리: `project-orca-cleanup-check` 삭제(교훈은 새 문서로, 남은 시험 항목은 U로) — 백업 뒤, 위 순서의 마지막에. `feedback-memory-cleanup-after-merge` 17행과 `project-test-speed` 24행은 새 문서를 가리키게. `MEMORY.md` 색인 정리.
- Orca 기록: `orca orchestration task-update --id task_d59198c30361 --status failed --result cancelled --run run_d738df8521ee`(Dispatch는 이미 `abandoned`·`exited`). Run은 지우는 명령이 없어 그대로 두고 다음 작업부터 새 Run(2절).

### 대안과 결정

| 쟁점 | 선택지 | 결정과 이유 |
|---|---|---|
| 가이드 내용을 문서에 얼마나 적나 | (a) 명령 전부 옮겨 적기 (b) 원본 선언 + CMS 예외·고유 규칙만 | **(b)** — (a)가 K3처럼 낡았다. 명령 예시는 CMS가 다르게 하는 것(3·4·7·9절)만 |
| 인수인계 위치 | (a) worktree 루트 (b) 팀장 scratchpad + `--spec-file` (c) `--spec` 문자열 | **(b)** — 여러 줄이라 가이드가 파일을 권하고(Recipe), worktree에 남지 않는다 |
| 정리 전 점검을 어디에 | (a) `commitPR`에 세부 (b) 문서에 세부, `commitPR`은 가리키기만 | **(b)** — 두 곳에 쓰면 어긋난다(F4) |

## 성공 기준

- S1 **대조표**: L1~L24 각각이 새 문서의 어느 절 몇 번째 항목으로 갔는지(또는 "가이드가 원본이라 뺌 + 가이드 위치", 또는 "더는 유효하지 않아 뺌 + 이유")와 **현재 유효성**(지금 Orca·지금 규칙과 맞는지, 다른 규칙과 충돌하지 않는지)을 표로 남긴다. 빠진 것 0.
- S2 K1~K7 각각의 해소 위치를 표로 남긴다.
- S3 `development-workflow.md`에 `orca ` 명령이 0건(가리키는 한 줄 제외), 저장소 안 "병행 작업" 참조가 새 문서로 바뀐다(`grep -rn "병행 작업"`).
- S4 새 문서의 모든 `orca …` 명령·옵션이 1.4.284 `--help`에 있다 — 문서에서 명령 줄을 뽑아 서브커맨드별 `--help`에 옵션 이름이 있는지 스크립트로 대조(scratchpad), 결과를 이 계획서에 붙인다. 읽기 명령(`account list --json`·`worker-list`·`inbox`·`cleanup preview`·`report`)은 실제로 실행해 출력 형태를 확인한다. 상태를 바꾸는 명령은 D8 시험에서 쓰는 것만 실행된다.
- S5 새 문서·바뀐 문서의 상대 링크가 모두 존재하는 파일을 가리킨다.
- S6 `commitPR` 9단계가 새 문서를 가리키고 Orca 세부 절차가 남아 있지 않다 — 로컬(`grep -n "orca workspace" SKILL.md` 0건)과 **claude-skills `origin/main`**(`git -C ~/claude-skills show origin/main:projects/cms/skills/commitPR/SKILL.md`) 둘 다.
- S7 `task_d59198c30361`이 `failed`(`cancelled`)로 보인다(`task-list --run run_d738df8521ee`).
- S8 D8 시험 결과: 시험 Run에서 codex 세션이 `run-use`로 팀장이 된 **뒤** codex가 시작한 팀원의 `worker_done`을 codex 쪽이 받는지. `worker_done` 발생 시각(`inbox --run`), codex 수신 시각, 원래 Claude 팀장 메일함에 그 메일이 오는지를 기록한다. 결과(성공·실패·관찰)를 7절과 이 계획서에 적는다.

## 실패 모드와 고정 수단 (문서 작업이라 시험 대신 점검)

| # | 실패 모드 | 고정 |
|---|---|---|
| F1 | 옛 교훈이 빠진다(전부 새로 쓰기의 위험) | S1 대조표 |
| F2 | 가이드 내용을 다시 옮겨 적어 또 낡는다 | 리뷰 점검: 새 문서의 각 명령 예시에 "가이드와 다른 이유" 또는 "CMS 고유"가 붙어 있어야 한다 |
| F3 | 없는 옵션·명령을 적는다(1.4.277→1.4.284 차이 포함) | S4 `--help` 대조 스크립트 |
| F4 | `commitPR`과 문서가 같은 절차를 따로 적어 어긋난다 | S6 |
| F5 | codex 대행 절이 codex에서 작동하지 않는 장치(훅·자동 로드·스킬·메모리)에 기댄다 | 리뷰 점검: G13의 H1~H5(H1은 마이그레이션 두 경로와 `.env` 각각) 마다 7절 대체 규칙에 대응 항목이 있는지 표로 대조, 훅 파일이 바뀌면 이 표도 바꾼다 |

## 첫 사용 때 확인 (U) — 새 문서 부록에 둔다

| # | 확인할 것 | 언제 |
|---|---|---|
| U1 | 원래 팀장이 **한도로 멈춘** 채 Run에 묶여 있을 때 다른 세션의 `run-use`가 받아들여지는지(D8 시험은 원래 팀장이 살아 있는 상태라 이 조건은 재현하지 못한다) | 첫 실제 codex 대행 |
| U2 | codex **팀원**이 Orca 메일(`ask`·`worker_done`)을 제대로 쓰는지(D8은 codex 팀장의 수신만 본다) | 첫 codex 팀원 |
| U3 | `rateLimits`의 갱신 주기(`updatedAt`) | 다음 팀장 운영 |
| U4 | 살아 있는 프로세스 없이 낡은 `broker.json`만 있을 때 자동 삭제가 되는지 | 다음 worktree 작업(사용자 결정 2026-12-01) |
| U5 | playwright MCP 출력 위치를 worktree 밖으로 바꿀 수 있는지(`.playwright-mcp/` 유지 사유 제거) | 다음 실기 검증 |
| U6 | `worker-start --agent codex --model gpt-6.1-sol`이 받아들여지는지(`codex exec -m`은 G12로 확인) | 첫 codex 팀원 |

## 작업 단계

1. 새 문서 `docs/parallel-work.md` 작성(위 구성).
2. `development-workflow.md`·루트 `CLAUDE.md` 수정.
3. S1·S2 대조표, S3·S5 grep·링크 점검, S4 `--help` 대조 → 결과를 이 계획서에.
3a. **D8 시험**(실행 전 명령 목록을 보이고 승인, 순서 고정): ① Claude 팀장이 시험 Run 생성(`run-create --objective "codex 대행 시험"`)과 읽기 전용 Task 생성(`task-create --spec "git log -1 --oneline 결과를 보고하라. 파일을 바꾸지 마라"`)만 한다 — 팀원은 띄우지 않는다 ② 사용자가 메인 폴더에 codex 세션을 열고 codex가 `run-use --id <시험 Run>` ③ **codex가** `worker-start --environment local --task <id> --worktree current --agent claude`로 팀원 시작 ④ `worker_done` 발생 시각, codex의 `check` 수신 시각, 원래 Claude 팀장의 `check`·`inbox --terminal run:<id>` 결과를 기록 ⑤ 시험 Task·팀원 정리(자동 해제 확인). 결과를 7절에 반영.
4. 코드 리뷰(`code-review-loop` 경량) → `commitPR`(CMS PR).
5. CMS PR 머지 뒤 `commitPR` 스킬 수정 → `syncSkills`로 claude-skills 저장소 커밋·push(별도 승인) → S6 원격 확인.
6. 메모리 정리(백업 뒤, 5 확인 뒤), Orca Task 정리(S7 — 이것은 4 전에 해도 된다).
7. 계획 인덱스에 행 추가(83), 결과 기록.

## 점검 결과 (2026-12-01, 구현 뒤)

### S1 교훈 대조표 (L → `docs/parallel-work.md`)

| L | 들어간 곳 | 현재 유효성 |
|---|---|---|
| L1 | 2절 1번 | 유효(규칙) |
| L2 | 2절 2번 | 유효(규칙) |
| L3 | 5절 포트 | 유효(규칙) |
| L4 | 5절 앱 종료 | 유효(규칙) |
| L5 | 5절 dev DB, 4절 스펙 "배정 자원" | 유효(규칙) |
| L6 | 5절 완료 표시 | 유효(규칙) |
| L7 | 5절 `master` 반영 | 유효 — 루트 `CLAUDE.md` 4항과 충돌 없음(4항을 가리킴) |
| L8 | 5절 함정 공유 | 유효 — codex는 메모리가 없어 `ask`로 팀장에게(구현 중 추가) |
| L9 | 5절 동시 실행 제한 표 | 유효(규칙, 수치는 2026-11-23 실측) |
| L10 | 8절 점검 표 broker 행, ④-4 | 관찰 유효(11-26), 낡은 `broker.json`만 있는 경우는 U4 |
| L11 | 8절 점검 표 터미널·추적 안 된 변경 행 | 관찰 유효(#326·#333) |
| L12 | 8절 무시된 파일 표·설정 유지 문구 | 관찰 유효(#323·#334), `.playwright-mcp/` 행 추가 |
| L13 | 8절 ④ 1~6번 | **바뀜** — `patch-id` → 고정 범위 정확 비교(리뷰 1라운드 4번), 사용자 요청 때만 |
| L14 | 8절 자동 정리 전제·`preview`/`report` 문단·③ | 관찰 유효(12-01) |
| L15 | 1절 팀장 역할·사례 | 유효(규칙) |
| L16 | 1절 팀원 | 유효(규칙) |
| L17 | 2절 3번 | 유효(규칙) |
| L18 | 4절 스펙 필수 항목 표 | 유효 + 결과물·규칙 파일·커밋 규칙·시작 확인·codex 한 줄 추가 |
| L19 | 5절 질문 경계 | 유효(규칙) |
| L20 | 5절 마지막 항목, 6절 5번 | 관찰(1.4.277, 11-26) — 1.4.284에서 재확인 안 함 |
| L21 | 8절 계기, `development-workflow.md` 머지 예약 5번 | 유효 |
| L22 | 8절 자동 정리 전제 | 보장(`--help`)·관찰 |
| L23 | 3절, 9절 | 관찰 유효(12-01) |
| L24 | 2절 4번 | 관찰 유효(12-01) |

빠진 것 0. 옛 문서에만 있던 "넘기고 끝이면 인수인계 파일을 worktree 루트에 두고 `orca agent launch`"와 "끝난 팀원 터미널을 놓아 준다"는 **더는 유효하지 않아 뺐다**(K2·K3·K4).

### S2 꼬인 지점 해소

| K | 해소 위치 |
|---|---|
| K1 | 3절 "가이드와 다른 점" — 예외와 이유(`--branch` 없음) 명시 |
| K2 | 4절 — 스펙은 팀장 scratchpad + `--spec-file`, worktree에 파일 없음 / 9절 프롬프트로만 |
| K3 | 4절 — 자동 해제(약 2분) |
| K4 | 9절 — `worktree create --branch … --agent --prompt` 한 번 |
| K5 | 6절 3번 — 같은 Task `--retry-of`, 새 Task 금지(사례) |
| K6 | 2절 5번 — 작업 묶음마다 새 Run |
| K7 | 8절 계기 — "머지했어", 어느 세션이든 |

### S3·S4·S5
- S3: `development-workflow.md`의 `orca ` 0건, "병행 작업" 참조는 새 문서 한 줄뿐(나머지 2건은 옛 계획서의 일반 문장).
- S4: 문서의 Orca 명령 16개·옵션 전부 1.4.284 `--help`에 있음. `gh pr view --json headRefOid,mergeCommit`·`gh pr list --state all`(GitHub CLI 2.95.0) 있음. 읽기 명령(`account list --json`·`worker-list`·`inbox`·`cleanup preview`·`report`)은 작업 중 실제로 실행해 출력 형태 확인.
- S5: 링크 깨짐 0.
- S7: `task_d59198c30361` → `failed`(17:1x 실행, `task-list` 확인).

### 코드 리뷰(경량, 2라운드)
- 1라운드 `review`: 지적 0건.
- 2라운드 `adversarial-review`(초점: 계획·시험 결과 일치, 명령 정확성, 교훈 누락, codex 단독 이해): 2건 수용 — ① [high] 7절 인계 실패 경로가 옛 팀원 종료를 확인하지 않고 같은 worktree 편집을 허용 → 6절 2번 대조 필수, 확인 불가면 조회만 ② [medium] 8절 ④ 정확 비교가 프로세스 치환으로 `git` 실패를 삼켜 빈 출력끼리 같음 처리(리뷰어 재현) → fetch·객체 확인·파일 저장·`cmp`, 단계별 종료 코드 확인, 오류 시 삭제 중단. 2라운드 반영분은 재리뷰를 받지 않았다(경량 상한).

## D8 시험 결과 (2026-12-01)

- 1차(17:14, 시험 Run `run_f0f57ff06cb6`·Task `task_37ed8aa32aa1`): codex(v0.172.0, Windows `sandbox = "elevated"`)가 샌드박스 안에서 `orca`를 찾지 못함 — 이름으로도 전체 경로(`C:\Users\user\AppData\Local\Programs\orca\resources\bin\orca.exe`)로도 `CommandNotFoundException`(`ObjectNotFound`). 사용자가 승인한 샌드박스 밖 실행에서는 `check`·`reply` 성공. 원인 추정: 샌드박스가 사용자 프로필의 Orca 설치 폴더를 보지 못함(미확인).
- 사용자가 `~/.codex/rules/default.rules`에 `prefix_rule(pattern = ["orca", "orchestration"], decision = "allow")` 추가.
- 2차(17:51, 새 codex 세션): ① `run-use` 성공 ② `worker-start --worktree current --agent claude` 성공(`ctx_adc9e06fb569`) ③ 팀원 `worker_done`(msg_7a34266574c5) → Orca가 codex를 깨움, codex `check` 수신(17:51:59), 원래 팀장(이 세션)의 같은 Run `check`는 `consumer_fenced` ④ 승인 0회 ⑤ 원래 팀장의 `run-use` 재요청은 거부 없이 받아들여짐 → "되찾지 않는다"는 사람이 지키는 규칙. 팀원 약 2분 뒤 자동 해제, Task `succeeded`.
- 문서 반영: 7절 "codex가 Orca 명령을 쓰려면"(허용 규칙)·"인계 시험 결과" 표, 부록 U2 문구.
- 3차(18:00, 사용자 지적 — 실제 상황은 codex 팀장 + **codex 팀원**): 원래 팀장이 되찾은 뒤라 메일로 codex를 부를 수 없어(팀장 터미널 앞 메일은 Run 팀장 메일함으로 가고, 팀장 없는 Run의 메일은 아무도 깨우지 않음) 사용자가 codex 탭에 직접 `run-use`·`check` 지시. codex 팀장이 `worker-start --agent codex --model gpt-6.1-sol` 성공(`ctx_e8dab8babad9`, U6 해소). 팀원은 시작 직후 `orca skills get orchestration`이 허용 규칙 밖이라 승인 창에서 `needs-input`(사용자 승인으로 진행) → `worker_done`(`orca orchestration send --type worker_done`)은 규칙으로 실행, codex 팀장 수신(18:01:28). 문서: `["orca","skills","get"]` 허용 규칙 추가 권고, 메일 경로 관찰, U2를 `ask` 확인으로 좁힘.

## 범위 밖 (후속 후보)

- `development-workflow.md` 3행의 낡은 `/feature` 원본 경로.
- `AGENTS.md`(codex가 읽는 파일)에 "CMS 규칙은 `CLAUDE.md`와 `docs/parallel-work.md`"를 가리키는 줄 — 7절이 사용자 지시로 해결하므로 지금은 넣지 않는다.
- 원격의 옛 브랜치 `origin/chore/parallel-work-rules`(11-24, #310 계열) — 원격 브랜치는 사용자 몫.
