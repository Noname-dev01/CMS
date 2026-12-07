# 병행 작업 — worktree·Orca 팀원 운영 규칙

> **기계 장치(명령·옵션·메일·재시도·해제)의 원본은 `orca skills get orchestration`과 `orca skills get orca-cli`다.** 이 문서는 CMS가 더하는 규칙과 **가이드와 다르게 하는 것(이유 포함)**만 둔다. 기준 Orca 1.4.287(2026-12-06).
> 가이드가 이미 말하는 내용(`worker_done`·`escalation` 처리 일반론, 4명 안팎, 폴링 금지 등)은 다시 쓰지 않는다 — `orchestration` 가이드의 "Recipe"·"When Orca wakes you" 절을 본다. 참조 파일은 `orca skills get orchestration --reference references/<파일>.md`로 읽는다.
> 관찰 사실에는 성격과 확인일을 붙인다. Orca 버전이 바뀌면 다시 확인한다.

## 1. 운영 방식

- **기본은 오케스트레이션**이다. 메인 체크아웃 세션 하나가 **팀장**, worktree마다 **팀원** 한 명이 일한다.
- **새 Task를 시작하는 팀원은 항상 새 worktree**에서 일한다(재시도는 6절 3번대로 이전 Dispatch의 worktree에서 이어 간다. 메인 폴더를 `--worktree current`로 함께 쓰지 않는다). 가이드와 다른 점이 아니다 — 팀원 여럿이 병렬로 일하므로 가이드의 "sharing would conflict" 조건에 해당한다(`references/coordinator-loop.md` "Workers editing the same files at once need separate workspaces").
- **팀원 에이전트는 묻지 않고 팀장과 같은 에이전트로 띄운다**(가이드 기본: "the agent you are running as") — Claude 팀장은 Claude 팀원, codex 팀장(7절 대행)은 codex 팀원.
  - **Claude 팀장이 codex 팀원으로 바꾸는 것**은 사용자가 먼저 말하거나, 사용량 90% 이상일 때 팀장이 제안해 사용자가 승인할 때만 한다(2절 4번·6절 5번). 사용량 한도로 멈춘 뒤에는 같은 계정인 팀장도 멈추므로, 7절 codex 대행을 세울지 한도가 풀린 뒤 이어 갈지는 사용자가 정한다(6절 5번).
  - **codex 팀원을 띄울 때는** 누가 팀장이든 모델·effort를 정해 두지 않고 매번 사용자에게 묻는다(4절). 대행 codex 팀장은 사용자에게 직접 묻는다(7절). 같은 모델·effort로 재시도할 때는 다시 묻지 않는다(6절 3번).
- **hand-off(결과를 돌려받지 않고 넘기기)는 사용자가 요청할 때만** 한다(9절). 작업 방식·승인 방식이 달라지므로 사용자 결정이다.
- 에이전트끼리는 Orca 메일(`send`·`reply`·`check`)로만 연락한다. 터미널에 직접 쳐 넣지 않는다(`orca-cli` 가이드 "Messaging agents").
- **팀장**은 배정·조율·사용자 창구만 한다. 코드도 문서도 직접 고치지 않고, 고칠 일은 문서 수정이라도 `new-child` 팀원에게 넘긴다(가이드 "Send fixes to a worker"). **메인 체크아웃에서 브랜치를 만들거나 바꾸지 않는다.**
  - 사례: 2026-11-26 팀장이 메인 체크아웃에서 `git switch -c`로 브랜치를 만들자 같은 디렉터리의 다른 세션 작업 트리가 함께 옮겨졌다.
- **팀원**은 worktree 하나에 한 명이고 그 작업의 `/feature` 전 단계(정찰~커밋·PR)를 맡는다.

## 2. 시작 전 (팀장)

1. 이슈의 선행 조건과 `deferred`·`blocked` 라벨을 확인한다.
2. 큰 작업의 설계 질문을 먼저 끝내고 작은 작업을 시작한다(질문이 몰리지 않게).
3. **충돌 점검**: 메인 체크아웃과 모든 worktree의 `git status --short`, `git diff --stat origin/master...<브랜치>`를 모아 새 작업이 고칠 파일과 겹치는지 본다. 겹치면 스펙에 적고(누가 어떤 변경을 하는지) 순서를 사용자에게 묻는다.
4. **사용량 확인**: 팀원을 띄우기 전과 깨어날 때마다 `orca account list --json`의 `rateLimits.claude`를 본다. 5시간 창(`session`)이나 `weekly` 중 하나라도 `usedPercent` 90% 이상이면 codex로 띄우기·넘기기를 **사용자에게 제안**한다(결정은 사용자). 팀장·팀원은 같은 Claude 계정이라 한쪽이 바닥나면 둘 다 멈춘다.
   - `rateLimits`가 없거나 `null`·`status`가 `ok`가 아님·`error`·`updatedAt`이 낡았으면 "사용량 모름"으로 보고만 하고 막지 않는다.
   - (1.4.284 실측, 2026-12-01 — 미문서화 출력이라 바뀔 수 있다. `updatedAt` 갱신 주기는 부록 U3.)
5. **작업 묶음마다 `orca orchestration run-create --environment local --objective "<목적>"`으로 새 Run**을 만들고 Run id를 사용자에게 알린다. 실제 작업을 시험 Run에 섞지 않는다(2026-11-30 실제 작업이 시험 Run에 들어갔던 사례).

## 3. worktree — 전제 조건: 브랜치 접두사 없음

worktree는 가이드대로 **`worker-start`가 만든다**("Never make checkouts yourself"). 팀장이 `orca worktree create`로 먼저 만들지 않는다. `worker-start`에는 `--branch`가 없으므로(1.4.287 `--help`) 브랜치 전략(`feat/`·`fix/` 등 접두사, `docs/branching.md`)은 `--name`으로 지킨다. 그 전제 조건이 아래 Orca 설정이다.

- **Orca 설정 "브랜치 접두사" = 없음**(`branchPrefix: none`, 2026-12-05 사용자 설정). 이때 `--name feat/xxx`가 그대로 브랜치 `feat/xxx`가 된다. 설정을 되돌리면 `Noname-dev01/<이름>`처럼 Orca 접두사가 붙어 브랜치 전략을 지킬 수 없다.
- **고급 설정 "브랜치 이름 명령 템플릿"은 비워 둔다.** `--name` 없이 만든 작업 공간의 자동 이름 변경에만 쓰이고, `--name`을 주면 대상이 아니다.
- 폴더 이름은 `--name`의 `/`를 `-`로 바꾼 것이다(예: `C:/Users/user/orca/workspaces/CMS/chore-prefix-trial`).
- 원격에 같은 이름의 브랜치가 있으면 Orca가 숫자 접미사를 붙인다(1.4.284 실측, 2026-12-01 — `-2`). 미리 `git ls-remote`로 확인하지 않고, 시작 결과의 브랜치 이름을 본다.

팀장 시험(Orca 1.4.287, 2026-12-05~06):

| 명령 | 결과 |
|---|---|
| `--worktree new-top-level --name chore/prefix-trial` | 브랜치 `chore/prefix-trial`, 폴더 `…/CMS/chore-prefix-trial`, `keptOpen: true` |
| `--worktree new-child --name chore/child-trial`(`--repo`·`--base-branch` 생략) | 브랜치 `chore/child-trial`, 출발 커밋 = `master`(7363f21), `worktree show`의 parent = 메인 폴더, `keptOpen: true` |

## 4. 팀원 시작 — CMS 고유

스펙은 **팀장 scratchpad에 파일로** 쓰고 `--spec-file`로 넘긴다(여러 줄이라 가이드가 파일을 권한다). **worktree 안에 인수인계 파일을 두지 않는다** — `--spec-file`은 내용을 프롬프트로 넘기므로 둘 이유가 없고, 남은 추적 안 된 파일이 자동 정리를 막는다.

```
orca orchestration worker-start --environment local --spec-file <팀장 scratchpad의 스펙 경로> \
  --task-title "<제목>" --worktree new-child --name <접두사/이름> --agent <id>
```

- **`--worktree new-child`**로 한다. 팀장 메인 폴더가 Orca 부모가 되어 사이드바에 묶여 보인다(`new-top-level`은 쓰지 않는다).
- **`--repo`는 생략**한다 — 같은 프로젝트다(`references/placement-and-remote.md` "Omit --repo for same-project Git work").
- **`--base-branch`는 생략**한다 — Orca가 저장소 기본 기준(`origin/HEAD` → `origin/master`)에서 출발한다(`orca-cli` 가이드 "Lineage rules": "omit `--base-branch` so Orca uses the repo default base"). 3절 시험에서 출발 커밋이 `master`임을 확인했다.
- `<id>`는 팀장과 같은 에이전트다(1절 — Claude 팀장이면 `claude`, 대행 codex 팀장이면 `codex`). **codex일 때만** 사용자가 고른 `--model <id> --effort <level>`을 붙인다 — 모델과 effort를 **둘 다 매번 사용자에게 묻는다**(고정하지 않는다). `--effort`는 `--model`과 함께만 받는다(`worker-start --help`). 재시도는 6절 3번.
- **여러 팀원을 한 번에 띄울 때**는 `references/parallel-start.md`의 형식(한 셸 명령에서 함께 시작, 시작마다 결과·오류 파일)을 따르되, 결과 파일 위치는 가이드의 `mktemp -d`·`$env:TEMP` 대신 **팀장 scratchpad 아래**를 쓴다(훅 `protect-temp-writes.js`가 시스템 임시 폴더 쓰기를 막는다).
- **끝난 팀원은 팀장이 해제한다**: `worker_done`을 받은 뒤 `orca orchestration worker-release --environment local --dispatch <dispatchId>`. 새 worktree(`new-child`·`new-top-level`) 팀원은 `keptOpen: true`라 `worker_done` 뒤에도 자동으로 닫히지 않는다(`worker-start --help` "kept open when the receipt says keepOpenByDefault, so release it", 3절 시험). 단, 사용자가 그 팀원 채팅을 계속 쓰겠다고 해 `--keep-open`·`worker-keep-open`으로 열어 둔 팀원은 해제하지 않는다 — 해제하면 그 설정도 풀린다(`worker-release --help` "clear a worker-keep-open").

**스펙 필수 항목**

| 항목 | 내용 |
|---|---|
| 무엇을·왜 | 배경과 **이미 받은 사용자 결정**(다시 묻지 않게) |
| 확인된 사실 | 기준 커밋·파일·줄 번호와 "다시 확인할 것" 표시(추측과 사실을 나눈다) |
| 위험 영역·경로 | 예상 영역과 정식/경량 — **판정은 팀원이 직접** 한다 |
| 수정 범위 | 고쳐도 되는 파일·디렉터리와 건드리면 안 되는 곳(가이드 Task spec "what the worker may edit") |
| 병행 주의 | 충돌 점검 결과, 다른 세션이 쓰는 위치, 메인 체크아웃은 건드리지 않음 |
| 배정 자원 | 앱 포트(8081부터)·일회용 DB 포트(3397부터), 겹치지 않게 |
| 첫 할 일 | 읽을 문서, `/feature` 호출 인자, 남은 단계 순서 |
| 결과물·완료 증거 | PR 번호, 시험 결과 등 `worker_done`에 담을 것 |
| 읽을 규칙 파일 | 루트 `CLAUDE.md`, 손댈 패키지의 `CLAUDE.md`, 이 문서, 절차 `SKILL.md` 경로 |
| 커밋 규칙 | 한국어, 본문 필수, attribution 줄 금지, 커밋·PR 텍스트에 모델명 금지. 커밋 메시지·PR 본문은 **항상 파일로** 써서 `git commit -F <파일>`·`gh pr create --body-file <파일>`로 넘긴다(가이드 "Write multiline text to a file"). 파일은 자기 scratchpad(codex는 `~/codex-scratch/<작업명>/`)에 두고 지우지 않는다. 파일(커밋 메시지·PR 본문·`ask` 본문 등)은 heredoc(`cat > 파일 <<'EOF'`) 대신 Write 도구로 쓴다(가이드 Recipe "Never use heredocs (<<) or here-strings (<<<); they can hang the shell"). codex는 7절 대체 규칙대로 자기 파일 쓰기 수단을 쓴다 |
| **시작 확인 단계** | 시작하면 파일을 바꾸기 전에 `git status --short`·`git rev-parse --abbrev-ref HEAD`(자기 브랜치)·`git log --oneline origin/master..HEAD`·`gh pr list --head <그 브랜치> --state all`을 보고(조회가 실패하면 "조회 실패"로 적는다 — "흔적 없음"과 구분), 그 결과를 담아 `ask`로 팀장에게 시작 확인을 보낸 뒤 **답을 받고 나서** 시작한다(Orca 자동 메시지 "Decide it yourself"가 와도 스스로 정하지 않고 기다린다 — 처음/재시도는 Dispatch 이력을 아는 팀장만 답할 수 있다). 팀장이 "처음"이면 처음부터, "재시도"면 답에 적힌 위치와 결정대로 이어 간다 |
| codex 대체 규칙 | "codex로 실행되면 `docs/parallel-work.md` 7절의 대체 규칙을 따른다" 한 줄 |
| **사용자 결정 경로** | "사용자 결정(경로 확인·grilling·계획 승인·커밋/PR 확인·PR 제목·범위 변경)은 자기 터미널의 질문 창으로 묻지 말고 `ask`로 팀장에게 보내고 턴을 끝낸다. 질문 원문과 선택지(권장안·설명)를 그대로 담는다. Orca 자동 메시지('Your coordinator stopped without answering your question … Decide it yourself')가 와도 사용자 결정은 스스로 정하지 않고 답을 기다린다" — 5절 "질문 경계" |

시작 확인 단계, codex 한 줄, 사용자 결정 경로는 **처음부터 항상** 넣는다. 재시도(6절)는 원래 Task의 스펙을 그대로 다시 쓰고 새 스펙을 함께 줄 수 없기 때문이다(`worker-start`는 `--task`·`--spec`·`--spec-file` 중 하나만 받음, 1.4.287 `--help`). 브랜치 이름은 스펙에 미리 적지 않아도 된다 — 팀원이 시작 확인 단계에서 `git rev-parse`로 직접 확인한다. 재시도 판정은 Task·Dispatch 이력을 아는 **팀장**이 한다.

## 5. 진행 중 공통

- **포트**: 세션마다 다른 `SERVER_PORT`(8081부터)를 쓰고, 띄우기 전에 비어 있는지 확인한다.
- **앱 종료**: 띄울 때 그 포트를 쓰는 PID를 기록하고 끌 때 대조한다. 포트만 보고 끄지 않는다. 자기 worktree의 프로세스인지 확인되지 않으면 사용자에게 묻는다. 실기 검증이 끝나면 바로 끈다.
- **dev DB는 모든 세션이 공유**한다. 임시 데이터는 세션을 구분할 이름(예: 이슈 번호)으로 만들고 끝나면 자기 것만 지운다. 실기는 일회용 DB(포트 3397부터)를 권한다.
- **완료 표시**: 이전 작업의 계획 인덱스·계획서 완료 표시는 먼저 PR을 만드는 세션 하나만 한다. 열린 PR에 같은 수정이 있으면 하지 않는다.
- **`master` 반영**: 다른 PR이 머지될 때마다 하지 않고, 코드 리뷰 뒤(로컬 전체 시험이 필요한 변경이면 그 시험 전) 한 번 한다. 충돌이 예상되면 앞당긴다. PR을 만든 뒤 `master`가 앞서면 `strict` 때문에 다시 반영한다. 재시험 범위는 루트 `CLAUDE.md` 작업 방식 4항.
- **함정 공유**: 다른 세션도 겪을 실행·검증 함정은 작업이 끝날 때가 아니라 발견 즉시 기록한다(Claude는 메모리, codex는 팀장에게 `ask`로 알리고 팀장이 사용자에게 보고).
- **질문 경계**: 팀원의 `ask` 중 **사실 확인**(코드·문서·다른 worktree 상태)은 팀장이 확인해 답한다. **사용자 결정**(경로 확인, grilling, 계획 승인, 커밋·PR·이슈 등록 확인, 범위 변경)은 팀장이 대신 답하지 않는다 — **팀원은 `ask`로 팀장에게 보내고, 팀장이 질문 창으로 사용자에게 물어 답을 그대로 `reply`한다**(가이드 기본 흐름, 2026-12-04 사용자 결정).
  - 이유: 팀원이 자기 터미널에 질문 창을 띄우면 메일로 답할 수 없어(`needs-input` escalation — "A message does not answer it") 사용자가 팀원 터미널을 오가야 한다(2026-12-04 #299·#328 관찰). 대화형 터미널 팀원은 `send --interrupt`도 받지 않는다.
  - **팀원은 사용자 결정 질문과 시작 확인(4절)의 답을 끝까지 기다린다.** Orca 자동 메시지 "Your coordinator stopped without answering your question … Decide it yourself"가 와도 스스로 정하지 않는다 — 그 메시지에 따라 진행해도 되는 것은 **팀원이 직접 확인할 수 있는 코드·문서 사실 확인**뿐이다. 시작 확인은 Dispatch 이력과 이전 사용자 결정을 아는 팀장만 답할 수 있어 여기에 들지 않는다. 이유: 팀장이 질문 창으로 사용자 답을 기다리는 동안 팀장 턴이 멈춰 이 메시지가 거의 매번 간다(2026-12-06 관찰 — 한 팀원이 시작 확인·리뷰 모델을 스스로 정함, 사용자 결정).
  - 팀장은 질문을 옮길 때 원문의 선택지·권장안·근거를 줄이지 않는다. 사용자가 "Other"로 설명을 원하면 근거를 확인해 답한 뒤 다시 묻는다.
  - 팀원이 그래도 터미널 질문 창을 띄우면 사용자에게 그 터미널에서 답하도록 알리고, 이 규칙을 `send`로 다시 알린다(질문 창이 끝난 뒤 전달된다).
- **팀원 사용량 한도**(`usageLimitReached`)는 `escalation`으로 온다(1.4.277 실측, 2026-11-26). 처리는 6절 5번.

**동시 실행 제한**: 개수 제한은 두지 않는다. 아래 신호가 나오면 원인이 자원인지 단독 재실행으로 확인하고, 자원이면 제한을 제안한다.

| 신호 | 대응 |
|---|---|
| 겹쳐 돌린 시험이 실패했는데 단독 실행에서는 통과 | 로컬 전체 시험을 동시에 1개로 제한 |
| 로컬 전체 시험(브라우저 제외 + 브라우저)이 15분 초과(2026-11-23 실측 10~12분) | 메모리·CPU를 재고 제한 검토 |
| 메모리 부족 오류, 시험용 DB 기동 실패, PC가 눈에 띄게 느려짐 | 겹친 실행을 줄이고 사용자에게 보고 |

## 6. 멈춤·교체

1. 멈춘 팀원은 가이드대로 판단한다(`lost`면 `orca orchestration worker-show`).
2. **재시도 전 대조**(팀장이 한다): 이전 Dispatch가 settled인지(`worker-show`), 그 worktree에서 도는 앱·시험 프로세스(PID), `git status`·로컬 커밋, 원격 브랜치·PR(`gh pr list --head <브랜치> --state all`), 답하지 않은 질문(`inbox --run`). 이미 커밋·PR까지 갔으면 "어디부터"를 정리해 둔다.
3. **같은 Task**로 다시 시작한다. 새 Task로 "이어받기"를 만들면 원래 Task가 `ready`로 남는다(2026-11-30 실제 사례).

   ```
   orca orchestration worker-start --environment local --task <taskId> --retry-of <dispatchId> \
     --worktree id:<repoId>::<경로> --agent <id>
   ```

   `--retry-of`는 배치를 물려받지 않으므로 `--worktree`·`--agent`를 다시 준다(가이드·`--help`). `--worktree`에는 이전 Dispatch 결과(또는 `worker-show`)의 workspace 선택자를 그대로 준다 — 같은 worktree에서 이어 가고 새로 만들지 않는다. `--model`·`--effort`는 **둘 다 넘기지 않으면 이전 Dispatch 값을 함께 물려받으므로** 다시 묻지 않는다(1.4.287 `worker-start --help`). 에이전트·모델·effort 중 하나라도 바꿀 때는 사용자가 고른 `--model <id> --effort <level>`을 둘 다 준다(effort만 바꿔도 기존 모델을 함께 준다 — `--effort`는 `--model`과 함께만 받는다). 모두 그대로 둘 때만 둘 다 생략한다. 스펙은 원래 Task의 것이다.
4. **추가 지시는 밀어 넣지 않는다.** 재시도한 팀원이 4절의 시작 확인 `ask`를 보내면, 팀장은 그 Task에 이전 Dispatch가 있는지(`worker-list --environment local --run <runId>`) 보고 "처음" 또는 "재시도: 어디부터·받은 결정"을 `reply`한다(2번 대조 결과와 `inbox --run`의 이전 사용자 결정을 담는다). 사용자 결정이 필요한 내용이면 사용자에게 먼저 묻는다.
5. Claude 팀장은 **사용량 90% 이상**이면 codex 재시도(`--agent codex`와 사용자가 고른 `--model <id> --effort <level>`)를 사용자에게 제안한다. 사용량을 모르면 보고만 한다(2절 4번). 사용량 한도 `escalation`만으로는 codex를 제안하지 않는다 — 팀장도 같은 한도로 멈춰 있다가 나중에 깨어나 보게 되므로 상황을 사용자에게 보고하고, 7절 대행으로 이어 갈지, 한도가 풀린 뒤 3번대로 재시도할지는 사용자가 정한다. 깨어났을 때 사용량이 여전히 90% 이상이면(예: 5시간 창은 풀렸지만 `weekly`가 90% 이상) 이 보고에 2절 4번의 codex 제안을 함께 담는다.
6. Task를 포기하면 팀원을 멈춘 뒤 `orca orchestration task-update --id <task> --status failed --result cancelled`(`task-update --help`).

## 7. codex 대행

Claude 사용량이 바닥나 팀장이 멈췄을 때를 위한 절이다. **사용자가** 메인 폴더에서 codex를 열고 "`docs/parallel-work.md` 7절을 읽고 Run `<id>`를 이어 가"라고 지시한다. 이 절은 Claude 전용 개념(스킬 호출·메모리·질문 창) 없이 읽히도록 파일 경로와 명령으로 쓴다.

**codex 팀장 순서**

1. `orca orchestration run-use --id <runId>`(Resume coordinating a Run — 인계 동작은 이 절 끝의 "인계 시험 결과")
2. `orca orchestration inbox --terminal run:<runId> --full`, `worker-list --environment local --run <runId>`, `task-list --environment local --run <runId>`로 밀린 메일·상태를 본다.
3. 멈춘 Task마다 6절 2번 대조 → 같은 Task로 재시도(6절 3번).
4. 사용자 승인이 필요한 일은 사용자에게 직접 묻는다.
5. 새로 띄우거나 재시도하는 팀원은 팀장과 같은 `codex`다(1절). 새로 띄울 때와 Claude 팀원을 codex로 바꿔 재시도할 때는 모델·effort를 사용자에게 직접 묻는다. 이전 Dispatch도 codex이고 모델·effort를 그대로 둘 재시도만 둘 다 생략해 물려받는다(바꾸면 6절 3번대로 둘 다 준다).

**팀장은 한 명**이다. 대행이 시작되면 원래 Claude 팀장은 사용자 지시 없이 `run-use`로 되찾지 않는다.

**인계가 실패하면**(`run-use` 거부, 메일 미수신) 오케스트레이션 없이 사용자와 직접 이어 간다. 다만 인계 실패는 옛 팀원이 끝났다는 증거가 아니므로, **편집하기 전에** 6절 2번 대조를 그대로 한다 — 옛 Dispatch가 settled인지(`worker-show`), 그 worktree에서 도는 앱·시험·에이전트 프로세스가 없는지. 살아 있으면 사용자 승인으로 `worker-stop` 뒤 다시 확인한다. Orca 장애 등으로 **확인할 수 없으면 조회(`git status`·`git log`·`gh pr list --head <브랜치> --state all`)만 하고 작업 재개를 보류**한 채 사용자에게 알린다 — worktree 하나에 에이전트 한 명.

**codex일 때 대신 지킬 것** — Claude Code의 훅·자동 로드·스킬·메모리는 codex에서 작동한다는 근거가 없다(관찰, 2026-12-01). 훅 파일(`.claude/hooks/protect-files.js`·`protect-temp-writes.js`)이 바뀌면 이 표도 바꾼다.

| 장치(Claude 전용) | codex가 대신 지킬 것 |
|---|---|
| H1 `protect-files.js` — 마이그레이션 | `src/main/resources/db/migration/`·`src/main/java/db/migration/`의 파일은 수정 전에 `git cat-file -e origin/master:<경로>`로 확인한다. 있으면(종료 코드 0) 고치지 않고 새 버전 파일을 만든다 |
| H1 `protect-files.js` — `.env` | `.env`·`.env.*` 파일은 편집하지 않는다(`.env.example`만 허용) |
| H2 `protect-temp-writes.js` | 시스템 임시 폴더(`/tmp`·`$TEMP`·`AppData/Local/Temp`)와 드라이브 루트에 쓰지 않는다. 임시 파일은 저장소 밖 `~/codex-scratch/<작업명>/`에 둔다 |
| H3 디렉터리별 `CLAUDE.md` 자동 로드 | 손댈 패키지 디렉터리의 `CLAUDE.md`를 직접 읽는다(루트 `CLAUDE.md`의 "지침 파일 지도" 표가 위치를 알려 준다) |
| H4 스킬(`/feature`·`commitPR` 등) | 절차는 `~/claude-skills/projects/cms/skills/<이름>/SKILL.md`를 읽고 따른다. 그 안의 Claude 전용 실행 지시는 아래 표대로 바꾼다 |
| H5 메모리 | 메모리를 읽을 수 없다. 스펙과 이 문서만 근거로 하고, 모르면 사용자에게 묻는다 |
| 커밋 규칙 | 4절의 커밋 규칙(한국어, 본문 필수, attribution 줄 금지, 모델명 금지, 커밋 메시지·PR 본문은 `~/codex-scratch/<작업명>/`의 파일로)을 그대로 지킨다 |

H4 안의 Claude 전용 지시 대체:

| SKILL.md의 지시 | codex가 할 일 |
|---|---|
| `Skill` 도구 호출 | 그 스킬의 `SKILL.md`를 직접 읽고 따른다 |
| `Agent` 서브에이전트 위임(`feature`의 3파일 이상 위임 등) | 위임 없이 직접 구현한다. 다른 에이전트에 맡기려면 사용자 승인 뒤 Orca 팀원으로 한다 |
| `run_in_background`·완료 알림 | 포그라운드로 실행해 끝까지 기다린다(긴 시험이면 사용자에게 알린다) |
| `AskUserQuestion` 질문 창 | 팀장(대행)이면 같은 선택지를 글로 보여 주고 사용자에게 직접 묻는다. 팀원이면 5절 "질문 경계"대로 `ask`로 팀장에게 보낸다 |
| 그 밖에 대응이 없는 지시 | 멈추고 사용자에게 묻는다(임의로 생략하지 않는다) |

**codex가 Orca 명령을 쓰려면**: codex(Windows `sandbox = "elevated"`)는 샌드박스 안에서 Orca 설치 폴더에 접근하지 못한다 — 이름으로도 전체 경로로도 `CommandNotFoundException`(`ObjectNotFound`). 그래서 `~/.codex/rules/default.rules`에 아래 허용 규칙을 두어 `orca orchestration …`을 승인 없이 샌드박스 밖에서 실행하게 한다(2026-12-01 사용자 설정). 규칙이 없으면 Orca 명령마다 사용자 승인이 필요하다.

```
prefix_rule(
    pattern = ["orca", "orchestration"],
    decision = "allow",
)
prefix_rule(
    pattern = ["orca", "skills", "get"],
    decision = "allow",
)
```

두 번째 규칙은 codex 팀원이 시작할 때 읽는 가이드(`orca skills get orchestration`)용이다(아래 codex 팀원 시험).

**인계 시험 결과**(2026-12-01, Orca 1.4.284·codex v0.172.0, 원래 Claude 팀장이 살아 있는 상태):

| 확인 | 결과 |
|---|---|
| codex의 `run-use --id <시험 Run>` | 성공 — codex가 팀장이 됐다 |
| 넘겨받은 codex의 `worker-start --task … --worktree current --agent claude` | 성공 |
| 팀원의 `worker_done` | Orca가 codex를 깨웠고 codex가 `check`로 받았다. 원래 팀장이 같은 Run을 `check`하면 `consumer_fenced`로 거부된다 |
| 승인 | 위 허용 규칙으로 0회 |
| 원래 팀장의 `run-use` | 거부 없이 받아들여진다 — 그래서 "원래 팀장은 사용자 지시 없이 되찾지 않는다"는 사람이 지키는 규칙이다 |

원래 팀장이 **한도로 멈춘** 상태의 인계는 재현하지 못했다(부록 U1).

**codex 팀원 시험 결과**(2026-12-01, codex 팀장이 `worker-start --agent codex --model gpt-6.1-sol`):

| 확인 | 결과 |
|---|---|
| codex 팀원 시작 | 성공(`agent=codex/gpt-6.1-sol`) |
| 팀원의 `worker_done`(`orca orchestration send --type worker_done …`) | 허용 규칙으로 실행돼 codex 팀장이 받았다 |
| 팀원 시작 직후 `orca skills get orchestration` | 허용 규칙(`orca orchestration`) 밖이라 샌드박스 밖 실행 승인 창에서 멈췄다(`needs-input` escalation) — `["orca", "skills", "get"]` 허용 규칙도 둔다 |

**메일이 가는 곳**(같은 시험 관찰): 팀장 터미널 앞으로 보낸 메일은 그 Run의 팀장 메일함으로 간다. 팀장을 되찾으면 옛 팀장 터미널 앞 메일도 새 팀장이 받고, 팀장이 없는 Run에 쌓인 메일은 아무도 깨우지 않는다. 그래서 자리를 잃은 codex 팀장은 메일로 다시 부를 수 없고 사용자가 그 탭에 직접 지시해야 한다 — "원래 팀장은 되찾지 않는다" 규칙의 이유다.

## 8. 머지 후 정리

- **계기 — 팀장이 머지를 확인하면 묻지 않고 시작한다**(2026-12-04 사용자 결정). 팀장은 머지하지 않는다(사용자 직접 머지가 기본, 머지 예약은 `docs/development-workflow.md` "머지 예약").
  1. 팀원 `worker_done`을 받으면 `gh pr view <번호> --json state`로 본다. `MERGED`면 바로 정리를 시작한다(머지 예약 PR은 팀원이 머지 뒤에 보고한다).
  2. `OPEN`이면 `gh pr checks <번호> --watch`를 백그라운드로 띄운다. 끝나면 결과와 함께 질문 창으로 "머지하셨나요?"를 묻는다. CI가 실패하면 묻지 않고 실패만 보고한다.
  3. "머지했음"이면 `MERGED`를 확인하고 시작한다. "아직"이면 머지(또는 닫힘)를 기다리는 감시를 백그라운드로 띄우고, `MERGED`가 되면 다시 묻지 않고 시작한다. 닫히면 보고만 한다.
  4. 감시는 팀장 세션이 살아 있는 동안만 돈다. 세션이 끝났거나 감시가 끊겼으면 사용자가 "머지했어"라고 할 때 **어느 세션이든**(팀장이 바뀌었어도) 같은 정리를 한다.
- **정리 내용**: `commitPR` 9단계(머지 확인 → 메인 폴더 `master` 동기화 → 메모리 정리)와 아래 ②~③. 메인 폴더가 `master`가 아니거나 변경이 남아 있으면 동기화를 건너뛰고 보고한다. 메모리는 그 PR과 직접 관련된 메모만 고치거나 지우고(다른 작업과 얽힌 메모는 보고만), 바꾼 내용을 한 번에 보고한다. 대상은 `gh pr view`·`git worktree list`로 찾는다. 팀원은 정리하지 않는다 — 팀장이 `worker_done`을 받은 뒤 `worker-release`로 해제했다(4절). 해제하지 않은 팀원이 남아 있으면 `worker-show`로 settled(`worker_done` 받음)인지 확인해 그때만 해제하고, 아직 작업 중이면 유지한 채 사용자에게 알린다(사용자가 열어 두기로 한 팀원도 제외하고 보고만 한다. 터미널이 살아 있으면 아래 점검의 `terminal-running`으로 자동 정리가 유지된다).
- **자동 정리 전제**(Orca 1.4.284, 2026-12-01 관찰): Orca의 "병합된 워크스페이스 삭제"는 매시간 검사하고 마지막 활동 1시간 뒤부터 대상이다. `orca workspace cleanup run`도 1시간 조건을 건너뛰지 못한다(`cleanup run --help` "nothing is forced") — 즉시 지우려면 점검 뒤 수동 정리(4번). 병합 판정은 로컬 git이 아니라 Orca가 캐시한 GitHub PR 상태로 한다 — **Orca가 꺼진 동안 머지된 PR은 다시 켤 때의 시작 검사에서 `no rule matched`로 남을 수 있고, 다음 매시 검사에서 정리된다**(2026-12-07 #344 관찰, Orca 1.4.287). 시작 검사에서 남은 것만으로는 보고하지 않는다.

**① 머지 확인** → **② 정리 전 점검**(이 점검이 근거다):

| 점검 | 내용 |
|---|---|
| 터미널 | `orca terminal list`에서 그 worktree 경로의 터미널. 세션이 살아 있으면 자동 정리가 `terminal-running`으로 유지한다(#326 관찰) — 목록을 보이고 닫을지 승인을 받는다 |
| codex broker | 명령줄 `--cwd`가 그 worktree인 `app-server-broker.mjs` 프로세스. 살아 있으면 자동 삭제가 "open in another program"으로 실패해 worktree가 반쯤 지워진 채 남고, 이후 자동 정리는 다시 시도하지 않는다(2026-11-26 #323·#330 관찰). 살아 있는 프로세스만 종료 승인 대상이다. 살아 있는 프로세스 없이 낡은 `broker.json`만 있으면 자동 삭제를 막지 않는다(2026-12-02 #335 관찰, 부록 U4) |
| 추적 안 된 변경 | `git status --porcelain`에 변경이나 추적 안 된 파일이 있으면 `uncommitted-changes`로 유지된다(#333 관찰) — 목록을 보이고 처리를 묻는다 |
| 무시된 파일 | 아래 목록 |

`orca workspace cleanup preview`는 참고만 한다. 마지막 활동 1시간 전에는 `recently-active`가 다른 사유보다 먼저 나오므로 깨끗하다는 증거가 아니다. `preview`(현재 판정)와 `report`(지난 검사)는 조회만 한다.

**무시된 파일** — 메인 폴더 같은 경로에 같은 내용이 없는 무시 파일이 있으면 worktree가 `ignored-files`로 유지된다(2026-11-26 #323 관찰). **"무시된 파일이 있는 워크스페이스 유지" 설정은 끄지 않는다.**

| 파일 | 처리 |
|---|---|
| `docs/screenshots/**` | 메인 폴더 같은 경로로 복사한다(worktree 원본은 둔다). 이름이 같고 내용이 다르면 덮어쓰지 않고 묻는다 |
| `data/**` | 복사하거나 바로 지우지 않는다. 출처(시험·실기)와 dev DB 참조를 확인해 목록을 보이고 **삭제 승인**을 받는다. Gradle 시험은 `build/test-file-storage`에 쓰므로(PLAN-test-data-leak.md) 2026-11-26 이후 `data/**`는 실기(`bootRun`)나 IDE 단독 실행의 것이다 |
| `.playwright-mcp/` | 삭제 승인을 받는다(playwright MCP 출력 위치 변경 가능 여부는 부록 U5) |
| 그 밖(`.env.dev` 등) | 건드리지 않고 보고만 한다 |

처리한 뒤 `git status --porcelain --ignored`로 직접 다시 본다(빌드 산출물 `build/`·`.gradle/`·`node_modules/` 외에 남은 것이 없어야 한다).

**③ 기본은 자동 정리에 맡긴다.** 마지막 활동 1시간 뒤 검사가 지난 다음 `orca workspace cleanup report`로 삭제됐는지 확인하고, 남았으면 사유를 사용자에게 보고한다.

**④ 즉시 수동 정리는 사용자가 요청할 때만** 한다. 순서:

1. 커밋 전 변경이 없고 세션이 idle인지 확인한다.
2. **브랜치 내용이 squash 커밋과 같은지 고정 범위로 정확 비교한다.** `patch-id`는 공백 차이를 무시하므로 쓰지 않는다.

   ```
   gh pr view <번호> --json headRefOid,mergeCommit   # <PR head> = headRefOid, <squash> = mergeCommit.oid
   git fetch origin
   git cat-file -e <PR head>^{commit} && git cat-file -e <squash>^{commit}
   B=$(git merge-base <PR head> <squash>^)
   git diff $B <PR head> > <scratchpad>/branch.diff
   git diff <squash>^ <squash> > <scratchpad>/squash.diff
   cmp <scratchpad>/branch.diff <scratchpad>/squash.diff
   ```

   **각 명령의 종료 코드를 하나씩 확인한다**(프로세스 치환 `diff <(…) <(…)`는 안쪽 `git` 실패를 삼켜 빈 출력끼리 "같음"이 되므로 쓰지 않는다). 객체 조회·`merge-base`·`diff` 저장 중 하나라도 실패하거나, 저장한 파일이 비었거나, `cmp`가 0이 아니면 **삭제를 멈추고 보고**한다.
3. 무시된 파일을 위 표대로 처리한다.
4. broker 종료: PID와 자식 프로세스를 보이고 **승인**을 받는다. 종료 직전에 PID와 명령줄을 다시 확인하고 **그 프로세스 트리만** 종료한다.
5. `orca worktree rm`을 `--force` 없이 실행한다.
6. 로컬 브랜치는 `git branch -d`로 지운다. **거부되면 멈추고 보고**한다. `-D`는 승인 없이 쓰지 않는다.

## 9. hand-off (사용자가 요청할 때만)

결과를 돌려받지 않고 넘길 때다. `orca-cli` 가이드 "Full Handoffs"의 `worktree create --agent --prompt` 한 번으로 한다. **CMS가 더하는 점**: `--name`에 브랜치 전략의 이름을 주고(3절 전제 조건으로 그대로 브랜치 이름이 된다), 인수인계는 프롬프트로만 한다(worktree에 파일을 두지 않는다 — 4절과 같은 이유). 같은 프로젝트라 `--repo`를 생략하고, 독립 작업이라 `--base-branch`도 생략한다(가이드 "omit `--base-branch` for independent top-level handoffs").

```
orca worktree create --name <접두사/이름> --no-parent --agent <id> --prompt "<brief: 4절 스펙 항목>"
```

브리프에는 4절 스펙 항목을 넣되 **시작 확인 단계와 사용자 결정 경로는 뺀다**(답할 팀장이 없다 — 사용자 결정은 그 세션에서 사용자에게 직접 묻는다). 진행 상황 확인이 필요하면 사용자에게 직접 묻게 한다.

그 뒤 진행과 머지 후 정리(8절)는 그 세션을 쓰는 사용자의 몫이다. 결과는 돌아오지 않으므로 팀장이 기다리지 않는다.

## 부록. 첫 사용 때 확인

| # | 확인할 것 | 언제 |
|---|---|---|
| U1 | 원래 팀장이 **한도로 멈춘** 채 Run에 묶여 있을 때 다른 세션의 `run-use`가 받아들여지는지(7절 인계 시험은 원래 팀장이 살아 있는 조건이라 재현하지 못한다) | 첫 실제 codex 대행 |
| U2 | codex **팀원**의 `ask`(시작 확인)가 허용 규칙 아래에서 승인 없이 되는지(`worker_done`은 7절 시험으로 확인) | 첫 실제 codex 팀원 |
| U3 | `rateLimits`의 갱신 주기(`updatedAt`) | 다음 팀장 운영 |
| U4 | ~~살아 있는 프로세스 없이 낡은 `broker.json`만 있을 때 자동 삭제가 되는지~~ — 2026-12-02 확인(#335 worktree가 Orca 기동 시 검사로 삭제됨, 로컬 브랜치도 삭제) | — |
| U5 | playwright MCP 출력 위치를 worktree 밖으로 바꿀 수 있는지(`.playwright-mcp/` 유지 사유 제거) | 다음 실기 검증 |
| U6 | ~~`worker-start --agent codex --model gpt-6.1-sol`이 받아들여지는지~~ — 2026-12-01 확인(7절 codex 팀원 시험) | — |
| U7 | ~~`new-child` 부모 관계(메인 폴더가 부모)가 머지 후 자동 정리("병합된 워크스페이스 삭제", 8절)에 영향을 주는지~~ — 2026-12-07 확인(#343 `new-child` worktree가 Orca 시작 검사에서 `removed · merged`로 삭제됨, 로컬 브랜치도 삭제) | — |