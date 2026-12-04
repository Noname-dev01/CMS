# Dependabot 운영 가이드

`.github/dependabot.yml`이 하는 일과 이 프로젝트에서의 운영 방식을 정리한다(감사 M-06 CI 배포 게이트의 일부, `docs/deployment.md` "CI 배포 게이트"·`adversarial-review/plan/PLAN-ci-prod-gates.md` 참조).

## Dependabot이란

GitHub에 내장된 **의존성 자동 갱신 봇**이다. 저장소의 설정 파일(`.github/dependabot.yml`)을 읽고, 정해진 주기마다 의존성의 새 버전을 확인해 **갱신 PR을 대신 만들어 준다.** 코드를 직접 머지하지는 않으며 PR만 열어 둔다. 머지는 사람이 한다.

## 동작 순서

1. 설정된 주기(이 프로젝트는 주 1회)에 각 생태계의 파일을 읽는다.
2. 현재 버전보다 새 버전이 있으면 그 버전으로 바꾼 브랜치를 만들고 PR을 연다.
3. PR이 열리면 CI(`test`, `prod-smoke`)가 자동으로 돌아 "올려도 되는지" 결과가 PR에 표시된다.
4. 사람이 확인해 머지하거나 닫는다. 닫은 버전은 다시 열지 않지만, 더 새 버전이 나오면 새 PR을 연다.

## 이 프로젝트가 감시하는 곳

| 생태계 | 보는 파일 | 하는 일 | 소음 관리 |
|---|---|---|---|
| `docker` | `Dockerfile` | `eclipse-temurin` 베이스 이미지 상향 PR(digest도 함께 갱신) | 메이저 상향 무시 |
| `docker-compose` | `docker-compose.*.yml` | `mariadb` 이미지 상향 PR | 메이저 상향 무시 |
| `github-actions` | `.github/workflows/*.yml` | `actions/checkout` 등 액션 버전 상향 PR | 메이저 무시 안 함, **한 PR로 그룹핑** |
| `gradle` | `build.gradle`, Gradle wrapper | Spring Boot, springdoc 등 상향 PR(동시 5개까지) | 메이저 상향 무시(wrapper 포함) |
| `npm` | `frontend/package.json`, `frontend/package-lock.json` | React 관리자 아일랜드 의존성(react·vite·typescript 등, 전이 의존성 포함 lock) 상향 PR | **cooldown 14일**, 메이저 상향 무시(버전 업데이트만), 마이너·패치 **한 PR로 그룹핑** |

### 소음 관리 결정 (2026-09-29)

- **메이저 상향은 자동 PR로 받지 않는다.** Spring Boot 4, Java 25, MariaDB 13 같은 이행은 코드·설정 변경이 따르는 별도 프로젝트라서 자동 PR 대상이 아니다. 첫 실행에서 이런 PR 4개가 올라왔고 CI가 전부 실패시켰다. 마이너·패치 상향과 같은 태그의 digest 갱신은 계속 받는다.
- **Gradle wrapper의 메이저 상향(8→9)도 자동으로 받지 않는다.** 필요하면 사람이 직접 시작한다.
- **GitHub Actions는 예외다.** 액션 버전이 `v4`→`v7`처럼 메이저 태그라서 메이저를 무시하면 갱신이 전부 막힌다. 대신 한 PR로 묶어 개수를 줄인다.

### npm 운영 (2026-12-04, 이슈 #299 — `adversarial-review/plan/PLAN-npm-dependency-scan.md`)

npm 버전 규칙은 `frontend/.npmrc` 주석과 루트 `CLAUDE.md` "npm 버전 규칙"이 원본이다: **전이 의존성까지 배포 후 14일 지난 버전만** 쓰고(lock은 `npm install --before=<오늘-14일>`로 만든다), **알려진 취약점을 고치는 버전은 예외**다. Dependabot 설정은 이 규칙에 맞춘다.

- **cooldown 14일**(`cooldown.default-days: 14`): 직접 의존성의 버전 업데이트 PR은 배포 후 14일 지난 버전만 제안한다. cooldown은 **버전 업데이트에만** 적용되고 보안 업데이트에는 적용되지 않는다(GitHub Docs "Dependabot options reference" — `cooldown`). 이것이 규칙의 "보안 수정 예외"와 맞는다.
- **메이저 무시는 버전 업데이트에만 적용된다.** 보안 업데이트에서는 `ignore`의 `update-types`가 적용되지 않는다(`dependabot-core` `common/lib/dependabot/config/ignore_condition.rb`의 `ignored_versions` — `security_updates_only`이면 `versions`만 쓴다). 수정판이 다음 메이저에만 있는 보안 PR이 올라오면 머지하지 않고 이슈로 바꿔 이행 작업으로 계획한다. 그동안의 위험은 `.trivyignore.yaml` 예외(사유·만료일)로 기록하거나, 영향이 크면 우선 처리한다.
- **그룹핑**: `react`·`react-dom`처럼 함께 올라야 하는 패키지가 따로 오면 하나만 올라 CI가 깨지므로 마이너·패치를 한 PR(`npm` 그룹)로 묶는다. 그룹은 버전 업데이트에만 적용되고, 보안 업데이트는 의존성마다 따로 온다(열린 보안 PR 상한은 별도로 10개 고정).
- **보안 업데이트 통로**: 14일 예외를 자동으로 받으려면 저장소 설정의 Dependabot 경고(alerts)와 보안 업데이트(security updates)가 켜져 있어야 한다. 2026-12-03 조회 시 둘 다 꺼져 있었고, 이 PR 머지 뒤 켠다(켠 날짜와 확인 결과는 아래 "설정 상태"에 적는다). 확실히 기대하는 대상은 npm이다 — gradle 보안 업데이트는 의존성 그래프 제출(dependency submission)이 필요해 이 저장소에서는 기대하지 않는다.
- **새 취약점 알림**: 이미 들어온 의존성에 새 취약점이 공개되면 Dependabot 경고가 쓰기 이상 권한자에게 이메일로 알린다(기본, critical·high — GitHub Docs "Configuring notifications for Dependabot alerts"). CI의 npm lock 스캔은 lock 등 차단 대상 파일을 바꾼 PR만 막고 그 밖의 PR에서는 보고만 하므로(`docs/deployment.md` "CI 배포 게이트"), 새 취약점의 주 알림 경로는 이 경고다. **master 예약 스캔은 두지 않는다**(2026-12-04 결정) — 경고와 같은 일을 두 번 하지 않고, 예약 워크플로의 관리 대상(공개 저장소 60일 비활성 자동 꺼짐·알림 수신자)을 늘리지 않기 위해서다. 한계: Trivy DB만 아는(GitHub 권고 DB 밖) 취약점은 다음 lock 변경 PR이나 비차단 보고에서야 드러난다.

#### 설정 상태

| 항목 | 상태 |
|---|---|
| Dependabot 경고(alerts) | 2026-12-03 꺼짐 확인 — 이 PR 머지 뒤 켠다 |
| Dependabot 보안 업데이트 | 2026-12-03 꺼짐 확인 — 이 PR 머지 뒤 켠다 |

## 도입 이유

M-06에서 컨테이너 이미지를 digest(`image:tag@sha256:...`)로 고정했다. digest 고정은 같은 커밋에서 같은 이미지를 쓰게 해 재현성을 주지만, **보안 패치가 자동으로 들어오지 않는다**는 단점이 있다. Dependabot이 그 갱신을 PR로 대신 제안해 이 단점을 상쇄한다.

## 한계

- **Java 소스 안의 문자열은 추적하지 못한다.** `MariaDbContainerSupport`의 `mariadb@sha256:...`와 `scripts/prod-backup.sh`·`scripts/prod-restore.sh`의 이미지 참조는 갱신 대상이 아니다. compose만 바뀐 PR은 `scripts/ci/check-image-refs.sh`가 digest 불일치로 CI를 실패시키므로, 그 PR에서 나머지 mariadb 참조를 같은 digest로 직접 맞춰야 한다(`docs/deployment.md` "이미지 digest 갱신").
- **마이너 상향도 호환성을 보장하지 않는다.** 메이저를 무시해도 마이너 PR은 올라오므로 CI 결과로 판단해야 한다.
- **npm 전이 의존성은 14일을 보장하지 않는다.** Dependabot은 lock을 다시 만들 때 `--before`를 쓰지 않는다. 직접 의존성 갱신이 전이 의존성의 범위를 올리거나 새 의존성을 끌어오면, 범위 안 최신(배포 14일 미만일 수 있음) 버전이 lock에 들어올 수 있다. cooldown이 lock에서만 바뀌는 전이 의존성에도 적용되는지는 문서에 없다(미확인). 그래서 아래 "갱신 PR 처리 원칙" 5의 배포일 확인을 머지 전에 한다.
- **`frontend/.npmrc`(`save-exact`·`ignore-scripts`)를 Dependabot이 따르는지는 확인하지 않았다.** 첫 npm PR에서 `package.json`이 정확한 버전으로 유지되는지 본다.
- **머지는 자동이 아니다.** 사람이 눌러야 한다. 다만 브랜치 보호의 필수 체크에 `test`와 `prod-smoke`가 등록돼 있어(2026-09-29) `prod-smoke`가 실패한 갱신 PR은 머지할 수 없다(`docs/branching.md`).

## 갱신 PR 처리 원칙

1. **CI 결과부터 본다.** `test`와 `prod-smoke`가 모두 통과해야 머지 후보다. 실패하면 로그로 원인을 확인한다.
2. **이미지 PR은 참조 일치를 맞춘다.** `mariadb` compose PR은 스크립트·테스트 리터럴을 같은 digest로 함께 수정한다.
3. **Boot BOM 오버라이드 확인.** `build.gradle`의 `ext['jackson-bom.version']`(Jackson 3)·`ext['jackson-2-bom.version']`(Jackson 2, SpringDoc 경유)·`ext['tomcat.version']`(11.0.x)은 Spring Boot가 그 버전 이상을 관리하게 되면 제거한다(파일 주석 참조). Boot 4.0.x 패치 PR이 올라오면 그때 확인한다. **메이저가 바뀌어 BOM 버전 숫자가 높아져도 오버라이드를 그냥 지우지 않는다** — 2026-10-06 Boot 4.0.8 전환에서 Tomcat 11.0.24·Jackson 3.1.5가 이미 해소했던 CVE를 다시 들여왔다(새 라인의 수정판 버전을 권고에서 확인할 것).
4. **필요 없는 PR은 닫는다.** 닫을 때 댓글로 `@dependabot ignore this major version`을 달면 그 메이저를 이후로 무시한다(설정 파일을 바꾸지 않고 PR 단위로 쓸 수 있는 수단).
5. **npm PR은 머지 전에 lock의 배포일을 확인한다**(14일 규칙, 위 "한계").
   1. lock diff에서 바뀐 패키지·버전마다 `npm view <패키지> time --json`으로 그 버전의 배포일을 본다.
   2. 14일 미만이 있으면 **기본은 기다리기**다. PR은 **닫지 않고 열어 둔 채** 재검토 날짜(가장 늦은 배포일 + 14일)를 PR 댓글로 남긴다 — 닫으면 Dependabot은 같은 버전을 다시 제안하지 않는다. 대기 중 Dependabot이 PR을 다시 만들어 lock이 바뀌면 1부터 다시 한다.
   3. 기다릴 수 없으면 PR 브랜치에서 Gradle이 받은 Node의 npm(`build.gradle` `node { version }` 동봉본 — Node 24.22.2는 npm 11.19.1)으로 lock을 다시 만든다. **기존 `frontend/package-lock.json`과 `frontend/node_modules`를 지운 뒤** `npm install --before=<오늘-14일>`을 실행한다(기존 lock을 두면 이미 잠긴 날짜 미달 버전이 그대로 남을 수 있다). 성공하면 결과 lock에 1을 다시 한다. 날짜 조건을 만족하는 트리가 없어 npm이 실패하면 2로 돌아가 기다린다.
   4. **보안 업데이트 PR의 예외는 좁다.** 권고 ID의 수정판과 그 수정에 필요한 부모 갱신만 14일을 면제한다. 같은 PR에 무관한 14일 미만 변경이 섞이면 기다리거나 분리한다. 머지 커밋 본문에 권고 ID를 남긴다(`.npmrc` 규칙).
   5. 이미 닫은 PR의 갱신이 필요해지면 사람이 3의 방식으로 직접 갱신 PR을 만든다.
6. **`trivy-action` 갱신 PR**(github-actions 그룹)은 기본 Trivy 버전이 바뀔 수 있다. 머지 전에 npm lock 스캔의 dev 의존성 포함(`TRIVY_INCLUDE_DEV_DEPS`)과 `.trivyignore.yaml` npm 예외 범위(`purls`·`paths: package-lock.json`)가 그대로 듣는지 확인한다(Trivy 0.70.0에서 실측한 동작 — `PLAN-npm-dependency-scan.md` R10·R12).

## `dependabot.yml`을 바꿀 때 — 머지 전 스키마 검증

Dependabot 설정 오류는 PR CI가 잡지 않고 머지 뒤 Insights → Dependency graph → Dependabot 화면에서야 드러난다. 그래서 바꿀 때마다 머지 전에 로컬에서 [SchemaStore의 `dependabot-2.0.json`](https://json.schemastore.org/dependabot-2.0.json)으로 한 번 검증한다(저장소에는 도구를 두지 않는다 — 2026-12-04 결정). 이 스키마는 `cooldown`을 포함하고 `update`·`cooldown`·`groups`·`ignore` 항목이 `additionalProperties: false`라 키 오타를 잡는다. 디렉터리 오타·생태계 인식 실패 같은 의미 오류는 잡지 못하므로 머지 뒤 위 화면도 확인한다.

```bash
# 저장소 밖 임시 디렉터리에서(Python 3)
python -m venv .venv && .venv/bin/pip install jsonschema pyyaml   # Windows는 .venv/Scripts/pip
curl -sSL https://json.schemastore.org/dependabot-2.0.json -o dependabot-2.0.json
.venv/bin/python - <저장소>/.github/dependabot.yml dependabot-2.0.json <<'EOF'
import json, sys, yaml, jsonschema
config = yaml.safe_load(open(sys.argv[1], encoding="utf-8"))
schema = json.load(open(sys.argv[2], encoding="utf-8"))
jsonschema.Draft7Validator(schema).validate(config)
print("OK")
EOF
```

## 첫 실행 스냅샷과 처리 결과 (2026-09-29)

`dependabot.yml`이 머지되자 밀려 있던 업데이트가 한꺼번에 9개 PR로 열렸다.

| PR | 내용 | CI(`prod-smoke` / `test`) | 처리 |
|---|---|---|---|
| #48 | `actions/upload-artifact` 4→7 | pass / pass | 머지 |
| #51 | `actions/setup-java` 4→6 | pass / pass | 머지 |
| #54 | `actions/checkout` 4→7 | pass / pass | 머지 |
| #55 | `actions/cache` 4→6 | pass / pass | 머지 |
| #56 | gradle-wrapper 8.12.1→9.8.0 | pass / pass | 열어 둠(빌드 도구 메이저라 별도 검토) |
| #49 | Spring Boot 3.5.16→4.1.1 | fail / fail | 닫음 + 메이저 무시 댓글 |
| #52 | springdoc 2.8.14→3.1.1 | fail / fail | 닫음 + 메이저 무시 댓글 |
| #50 | `eclipse-temurin` 17-jre→25-jre | fail / pass | 닫음 + 메이저 무시 댓글 |
| #53 | `mariadb` 10.11→13.0 | fail / pass | 닫음 + 메이저 무시 댓글 |

**이후 상태(2026-10-06 확인)**: "열어 둠"이던 #56은 같은 날(2026-09-29) Dependabot이 직접 닫았다("gradle-wrapper is no longer being updated by Dependabot" — 같은 날 추가한 메이저 무시 설정이 wrapper에도 적용된 결과). wrapper는 같은 날 Dependabot이 대신 연 마이너 상향 #60(8.12.1→8.14.5)으로 갱신됐다. 위 표는 첫 실행 당시의 스냅샷이라 그대로 둔다.

실패한 4건의 원인은 로그로 확인하지 않았고 다음은 추정이다: #49·#52는 Boot 4 이행이 필요한 상향, #50은 런타임 JRE만 25로 올라 빌더 JDK 17과 불일치, #53은 compose만 바뀌어 `check-image-refs.sh` 일치 검사에 걸림. 새 게이트가 위험한 메이저 상향을 실제로 걸러낸 사례다.
