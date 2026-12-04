# 문제 해결 기록 (Troubleshooting)

본 문서는 프로젝트 개발 중 실제로 발생한 문제와  
원인 분석 및 해결 과정을 정리한 문서입니다.

> 새 이슈는 아래 카테고리 중 적절한 곳의 마지막에 추가한다.  
> 카테고리: **개발 환경 / 인프라** · **빌드 / 의존성** · **애플리케이션 / 런타임**

---

## 개발 환경 / 인프라

Docker, WSL, 로컬 DB, IDE 관련 환경 구성 문제를 기록한다.

### WSL에서 docker 명령어를 찾을 수 없는 문제

#### 오류 메시지

```
The command 'docker' could not be found in this WSL 2 distro.
```

#### 원인

Docker Desktop에서 WSL Integration이 활성화되지 않았습니다.

#### 해결 방법

1. Docker Desktop 실행
2. Settings → Resources → WSL Integration 이동
3. 다음 항목 활성화
    - "Enable integration with my default WSL distro"
    - Ubuntu 토글 ON
4. Apply & Restart

확인:

```bash
docker version
docker compose version
```

---

### Docker 권한 오류 (docker.sock)

#### 오류 메시지

```
permission denied while trying to connect to the Docker daemon socket
```

#### 원인

현재 사용자가 docker 그룹에 포함되어 있지 않았습니다.

#### 해결 방법

```bash
sudo usermod -aG docker $USER
```

이후 Ubuntu 종료:

```powershell
exit
```

Ubuntu 재접속 후 확인:

```bash
wsl -d Ubuntu
groups
```

출력에 `docker`가 포함되어 있어야 정상입니다.

---

### menu 테이블 스키마 재생성 전 기존 데이터 확인 (2026-07-07)

#### 배경

`Menu` 엔티티는 모든 필드가 `String`으로 되어 있어(`useYn`→`Boolean`, `ord`→`Integer`, `upMenuNo`→`Long` 등) 타입 정합화가 필요하다. `application-dev.yml`의 `ddl-auto: update`는 기존 컬럼의 타입 변경·삭제를 자동 반영하지 않으므로, dev 로컬 `menu` 테이블을 drop 후 재생성하는 방식을 계획했다. 다만 dev 로컬 DB에 기존 데이터가 남아 있는지 확인 없이 drop하면 데이터 손실 위험이 있어(Codex 적대적 리뷰 지적), 재생성 착수 전 row 수를 먼저 확인했다.

#### 확인 절차 및 결과

```bash
bash scripts/dev-db.sh   # cms-db-dev 컨테이너 기동 (localhost:3307)
docker exec cms-db-dev mariadb -u admin -p1234 cms -e "SELECT COUNT(*) FROM menu;"
```

결과: `menu` 테이블 row 수 **0건** 확인.

#### 결정

row가 0건이므로 데이터 손실 우려 없이 `menu` 테이블 drop 후 재생성을 그대로 진행한다(백업·`ALTER TABLE` 전환 불필요).

---

### Codex 코드 리뷰가 "닫히지 않은 문자열/컴파일 불가"를 대량 오탐 (PowerShell 5.1 인코딩)

#### 오류 메시지

`/codex:review` 실행 시 실제로는 `./gradlew test` 전체 통과 상태인데, 한글 리터럴이 있는 줄마다 P1으로 아래와 같은 지적이 발생:

> `summary` 문자열이 닫히지 않아 이 컨트롤러가 컴파일되지 않습니다 / `log.debug` 문자열이 닫히지 않아 ... / placeholder 속성의 따옴표가 닫히지 않아 ...

#### 원인

Codex CLI는 Windows에서 파일 읽기를 `powershell.exe -Command 'Get-Content -Raw ...'`(Windows PowerShell 5.1)로 수행한다. PS 5.1의 `Get-Content`는 인코딩 미지정 시 시스템 ANSI(**CP949**)로 읽으므로, UTF-8 소스의 한글 주석·문자열이 모지바케로 깨진다. 깨진 바이트가 따옴표를 삼키면 리뷰어가 "닫히지 않은 문자열 → 빌드 실패"로 오판한다. 지적된 위치가 전부 한글 리터럴 줄이라는 것이 특징적 신호다.

#### 해결 방법

이중 방어를 적용 (2026-07-13):

1. **PowerShell 사용자 프로필** (`$PROFILE` = `Documents\WindowsPowerShell\Microsoft.PowerShell_profile.ps1`)에 읽기 기본 인코딩 고정 — Codex가 `-NoProfile` 없이 powershell.exe를 띄우므로 적용된다:

```powershell
$PSDefaultParameterValues['Get-Content:Encoding'] = 'utf8'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$OutputEncoding = [System.Text.Encoding]::UTF8
```

2. **`AGENTS.md`에 "파일 인코딩 지침" 절 추가** — 한글 모지바케는 인코딩 문제로 간주하고 UTF-8로 재독해할 것, 빌드 실패 주장 전 `./gradlew compileJava compileTestJava`로 검증할 것 (다른 머신·CI에서 실행돼도 판단 오류 방지).

검증 명령 (자식 powershell.exe에서 기본 읽기와 UTF-8 명시 읽기가 일치하면 정상):

```bash
powershell.exe -Command "\$a = Get-Content -Raw <한글 포함 파일>; \$b = Get-Content -Raw <같은 파일> -Encoding UTF8; \$a -ceq \$b"   # True 기대
```

### Flyway 이전 세대 로컬 dev DB에서 통합 테스트 전체가 컨텍스트 로드 실패 (2026-07-18)

**오류 메시지**:

```
FlywayException: Found non-empty schema(s) `cms` but no schema history table. Use baseline() ...
IllegalStateException: ApplicationContext failure threshold (1) exceeded (이후 테스트 전부 도미노 실패)
```

**원인**: 로컬 `cms-db-dev` 컨테이너의 `cms` 스키마가 Flyway 도입(#7, V1 baseline) 이전 세대로 남아 있었다 — `flyway_schema_history` 없음, `visit_log` 테이블 없음, V4 잠금 컬럼 없음. Flyway는 "비어 있지 않은데 이력 없는" 스키마에서 기동을 거부하고, 첫 컨텍스트 로드 실패가 threshold에 걸려 이후 모든 `@SpringBootTest`/`@DataJpaTest`가 같은 메시지로 스킵된다(진짜 원인은 첫 실패 클래스 리포트의 `Caused by`에만 있음). `docs/migration-guide.md`의 일회성 baseline 절차는 "기존 스키마 = V1"일 때만 허용되는데, 이 DB는 V1보다 오래된 드리프트라 체크리스트 기준 중단 대상이었다.

**해결 방법**: dev 데이터가 폐기 가능함을 확인(사용자 승인)한 뒤 스키마를 재생성해 빈 DB 경로로 V1~V7 전체를 실행시켰다. 부수 확인: 테스트를 호스트에서 돌릴 때 `.env.dev`를 그대로 source하면 `DB_URL`이 컨테이너 내부 호스트명(`db`) 기준이라 접속 실패한다 — `DB_URL`은 unset해서 `application-dev.yml` 기본값(`localhost:3307`)을 쓰게 한다.

```bash
docker exec cms-db-dev mariadb -uroot -p"$MYSQL_ROOT_PASSWORD" \
  -e "DROP DATABASE cms; CREATE DATABASE cms CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;"
set -a; source .env.dev; set +a; unset DB_URL; ./gradlew test   # V1~V7 자동 적용 + 전체 통과 확인
```

**후기 (2026-07-27)**: Testcontainers 전환(`com.cms.support.MariaDbContainerSupport`, `adversarial-review/plan/PLAN-testcontainers.md`) 이후 이 문제 자체가 원천 해소됐다. DB 접속 테스트가 매 실행마다 빈 컨테이너에서 V1부터 전체 마이그레이션을 새로 적용하므로 "로컬 DB가 이전 세대로 드리프트된 상태"라는 전제 자체가 성립하지 않는다. 다만 이 항목은 Flyway의 "비어 있지 않은데 이력 없는 스키마" 거부 동작과 컨텍스트 로드 실패 도미노의 원리를 보여주는 사례로 보존한다.

### Windows에서 Docker Desktop 재기동 직후 `bootRun`이 "Port already in use"로 반복 실패 (2026-08-10)

**오류 메시지**:

```
***************************
APPLICATION FAILED TO START
***************************

Description:

Web server failed to start. Port 8080 was already in use.
```

**원인**: `netstat`/`Get-NetTCPConnection`으로 확인해도 8080(그리고 대체로 시도한 8090)을 점유한 프로세스가 전혀 없는데도 바인딩이 계속 실패했다. `netsh interface ipv4 show excludedportrange protocol=tcp`로 확인한 결과 Windows가 **7506~8280 범위 전체를 TCP 포트 제외 범위(excluded port range)로 예약**하고 있었다 — 8080·8090 둘 다 이 범위 안에 있어 애초에 어떤 프로세스도 bind()할 수 없는 상태였다. 이 범위는 Docker Desktop(WSL2 백엔드)이 내부적으로 Hyper-V 가상 스위치를 재구성할 때 동적으로 예약되며, 특히 Docker Desktop을 방금 재기동한 직후에 넓게 잡히는 경향이 있다. Spring Boot DevTools의 `restartedMain` 스레드명 때문에 처음엔 devtools 재시작 레이스로 오인했으나(`SPRING_DEVTOOLS_RESTART_ENABLED=false`로도 동일하게 재현되어 devtools는 무관함을 확인), 실제 원인은 OS 레벨 포트 예약이었다.

**해결 방법**: 제외 범위 밖의 포트를 확인해 그 포트로 기동한다.

```powershell
# 현재 제외된 범위 확인
netsh interface ipv4 show excludedportrange protocol=tcp

# 범위 밖 포트(예: 9000)로 bootRun
./gradlew bootRun --args="--server.port=9000"
```

근본 해결(관리자 권한 필요, 이번엔 적용하지 않음)은 `net stop winnat && net start winnat`으로 WinNAT을 재시작해 예약을 초기화하는 것이지만, Docker Desktop이 사용 중인 네트워킹을 함께 재설정할 위험이 있어 로컬 개발 중에는 포트를 우회하는 쪽을 권장한다.

### `docker run`으로 컨테이너 내부 경로를 직접 인자로 넘기면 Windows Git Bash(MSYS)가 host 경로로 잘못 치환한다 (2026-08-12, PLAN-db-backup.md 구현 중)

#### 오류 메시지

```
tar: C\:/Program Files/Git/source: Cannot open: No such file or directory
tar: Error is not recoverable: exiting now
```
또는
```
df: 'C:/Program Files/Git/target': No such file or directory
```

#### 원인

MSYS(Git Bash)는 `/`로 시작하는 커맨드라인 인자를 자동으로 Windows 경로로 바꾸는 휴리스틱을 갖고 있다. `docker exec ... sh -c '...'`처럼 경로가 **컨테이너 안의 셸이 해석할 문자열 안에 들어있으면** 영향받지 않지만, `docker run --rm -v vol:/source:ro image tar czf - -C /source .`처럼 `/source`가 **`docker run`에 직접 전달되는 별도 인자**면 MSYS가 이를 "호스트 절대 경로"로 오인해 `C:/Program Files/Git/source` 같은 존재하지 않는 host 경로로 바꿔버린다. `docker run -v vol:/path` 형태의 볼륨 마운트 지정 자체는 `:`로 시작 문자가 다르기 때문에 영향받지 않는다 — 문제는 어디까지나 **컨테이너 내부 경로를 가리키는 후속 커맨드 인자**(`tar -C /path`, `df -Pk /path` 등)뿐이다.

#### 해결 방법

영향받는 `docker run`/`docker exec` 호출 앞에 `MSYS_NO_PATHCONV=1`을 붙여 자동 변환을 끈다:

```bash
MSYS_NO_PATHCONV=1 docker run --rm -v myvolume:/source:ro myimage tar czf - -C /source .
```

`sh -c '...'`로 감싼 스크립트 문자열 안의 경로는 애초에 영향받지 않으므로(컨테이너 안의 `sh`가 해석) 그 경로에는 이 플래그가 불필요하다. 텍스트만으로 하는 코드 리뷰(codex 등)는 이 상호작용을 잡아내지 못한다 — 실제 Windows Git Bash + Docker 환경에서 스크립트를 직접 실행해야만 드러난다.

### `sha256sum` 출력 형식이 플랫폼(텍스트/바이너리 모드 기본값)에 따라 다르다 (2026-08-12, PLAN-db-backup.md 구현 중)

#### 증상

자체 생성한 `sha256sum`을 정규식으로 검증하는 로직이 스스로 만든 정상 체크섬 파일도 형식 불일치로 거부한다.

#### 원인

GNU coreutils `sha256sum`은 텍스트 모드일 때 `<해시>  <파일명>`(스페이스 2개), 바이너리 모드일 때 `<해시> *<파일명>`(스페이스+별표) 형식을 출력한다. **Windows Git Bash(MSYS)는 기본이 바이너리 모드, 대부분의 Linux 배포판은 기본이 텍스트 모드**다 — 같은 `sha256sum file1 file2 > SHA256SUMS` 명령이라도 플랫폼에 따라 출력 형식이 갈린다.

#### 해결 방법

체크섬 파일 형식을 직접 정규식으로 검증할 때는 두 형식을 모두 허용한다:

```bash
grep -qE "^[0-9a-f]{64} [ *]<파일명>\$" line   # 스페이스 뒤 공백 또는 별표 모두 허용
```

### `set -e` 상태에서 `EXIT` 트랩의 마지막 명령이 조건부로 실패하면 트랩 자체의 실패가 스크립트 종료 코드를 덮어쓴다 (2026-08-12, PLAN-db-backup.md 구현 중)

#### 증상

`prod-backup.sh`가 실제로는 완전히 성공(모든 산출물 생성·무결성 검증 통과, `✅ 백업 완료` 출력)했는데도 호출자(`prod-restore.sh`)가 "안전 백업 생성 실패"로 판정하고 복구를 중단한다. **이 버그가 있는 채로는 복구가 단 한 번도 성공할 수 없었다** — 계획 리뷰 6라운드(codex 적대적 리뷰)로도 잡히지 않고 실기 검증 중에야 발견됐다.

#### 원인

트랩 함수의 마지막 문장이 다음과 같은 형태였다:

```bash
cleanup() {
  ...
  [ "$lock_acquired" = "1" ] && { rmdir "$LOCK_DIR" 2>/dev/null || echo "경고"; }
}
trap 'cleanup $?' EXIT
```

`lock_acquired`가 `"1"`이 아닌 경로(예: 다른 스크립트가 내부 호출해 잠금 획득 자체를 건너뛴 경우)에서는 `[ ... ]`가 거짓이 되고 `&&`가 단락평가돼 `{ ... }`는 실행되지 않는다 — 이때 **이 bare `[ cond ] && cmd` 문장 자체가 함수의 마지막 실행 문장이라 그 진위값(거짓=1)이 그대로 `cleanup()` 함수의 반환값이 된다.** `set -e` 활성 상태에서 `EXIT` 트랩의 실행 결과가 비정상(0이 아님)이면, 트랩 실행 전에 이미 결정돼 있던 원래 종료 코드(여기서는 성공, 0)가 트랩 자신의 실패로 **덮어써진다** — 스크립트는 실제로 성공했는데도 호출자에게는 실패(1)로 보고된다.

최상위(트랩이 아닌) 위치의 동일한 `[ cond ] && cmd` 패턴은 이 문제가 없다 — AND-OR 리스트에서 `&&`/`||`의 마지막 항목이 아닌 명령의 실패는 `set -e`를 트리거하지 않기 때문이다(별도로 직접 확인). 문제는 오직 **트랩 함수 자체의 반환값**이 스크립트의 최종 종료 코드에 영향을 주는 `EXIT` 트랩이라는 특수한 위치에서만 발생한다.

#### 해결 방법

트랩 함수의 마지막 문장을 조건부로 실패할 수 있는 bare `[ ] && cmd` 대신 `if ... fi`로 바꾸고, 함수 끝에 명시적으로 `return 0`을 추가해 트랩이 항상 성공으로 끝나도록 보장한다:

```bash
cleanup() {
  ...
  if [ "$lock_acquired" = "1" ]; then
    rmdir "$LOCK_DIR" 2>/dev/null || echo "경고"
  fi
  return 0   # EXIT 트랩은 항상 성공으로 끝나야 원래 종료 코드가 그대로 전파된다
}
```

**검증 방법**: `cleanup() { [ "$lock_acquired" = "1" ] && { echo ok; }; }; trap cleanup EXIT; echo done` 형태의 최소 재현으로 `echo $?`가 1이 되는지 직접 확인 후 고친다. EXIT 트랩이 있는 스크립트는 트랩 함수의 **모든 실행 경로**가 명시적으로 성공(`return 0` 또는 마지막 명령이 항상 성공)으로 끝나는지 반드시 점검한다.

### Windows에서 TCP backlog를 포화시켜도 후속 connect()가 즉시 성공한다 — connection timeout을 결정적으로 재현하지 못함 (감사 M-02, 2026-09-27)

#### 오류 메시지

없음(예외 아님) — SMTP connection timeout(`mail.smtp.connectiontimeout`)을 소켓 fault로 자동 검증하려던 테스트 설계가 예상과 다르게 동작한 사례.

#### 원인

`ServerSocket(port, backlog=0, ...)`을 만들고 `accept()`를 전혀 호출하지 않은 채 여러 클라이언트를 연속으로 `connect()`시켜 accept 큐를 포화시키면, 이후의 `connect()` 시도가 TCP handshake 단계에서 블로킹되다 `connectiontimeout`으로 종료될 것이라 예상했다(Linux 기반 네트워크 fault 테스트 기법으로 흔히 인용됨). 실제로 Windows(loopback, JDK 17)에서 최소 재현 코드로 실측한 결과 `backlog=0`이어도 필러 연결 5개 + 추가 probe 연결까지 전부 0~1ms 만에 즉시 성공했다 — Windows의 TCP/IP 스택이 `backlog` 힌트를 사실상 무시하거나 더 큰 기본 큐로 대체하는 것으로 보인다(커널 구현이 OS별로 다름). `connect()`가 즉시 성공해버리므로 connection timeout이 전혀 트리거되지 않는다.

#### 해결 방법

이 기법은 OS 커널의 TCP accept 큐 구현에 의존하는 network fault 재현이라 크로스플랫폼(Windows dev / Linux CI) 결정성을 보장할 수 없다는 것을 실측으로 확인 후, connection timeout의 자동 시험 자체를 범위에서 제외했다 — 대신 **설정 전달 계약**(YAML `${VAR:default}` → compose `${VAR:-default}` → 실제 `JavaMailSenderImpl.getJavaMailProperties()`에 `mail.smtp.connectiontimeout` 값이 정확히 반영되는지)만 검증하고, 실제 TCP 연결 지연 재현은 Gate F(운영 staging 검증)의 수동 확인으로 남겼다. 자동화하려면 실제 방화벽 드롭·라우팅 블랙홀 등 OS 외부의 네트워크 fault 주입 도구가 필요하며, 이번 범위(PR 5, M-02)를 벗어난다.

**검증**: 최소 재현 코드(`ServerSocket(0, 0, loopback)` + 필러 커넥션 5개 + probe 커넥션, 전부 `System.nanoTime()`으로 경과 시간 측정)를 `java`/`javac` 직접 실행으로 확인 — 전 연결이 0~1ms. 관련 결정 근거는 `adversarial-review/remediation-plan.md` "PR 5 실행 기록" 참조.

### 8080을 쥔 프로세스가 앱이 아니라 Docker Desktop 백엔드일 수 있다 — PID로 바로 종료하면 Docker가 내려간다 (2026-10-11, PLAN-content-menu-unify.md 실기 검증 중)

#### 증상

`bootRun`이 "Web server failed to start. Port 8080 was already in use"로 실패해 `netstat -ano | grep :8080`으로 찾은 PID를 `taskkill //PID <pid> //F`로 종료했더니 **Docker Desktop 전체가 내려가** dev DB(`cms-db-dev`)에 접속할 수 없게 되었다(`failed to connect to the docker API … dockerDesktopLinuxEngine`, 앱은 `Connection refused: localhost:3307`).

#### 원인

8080을 점유한 프로세스는 `com.docker.backend.exe`였다. 컨테이너 `cms-app-dev`(dev compose의 앱)가 `0.0.0.0:8080->8080`을 게시하면 Windows에서는 **Docker 백엔드가 호스트 포트를 대신 listen**하므로 `netstat`의 PID는 앱이 아니라 Docker다. 앞서 `bootRun`이 8080에서 문제없이 떴던 것은 그때 이 컨테이너가 떠 있지 않았기 때문이다.

#### 해결 방법

- **종료 전에 프로세스 이름을 확인한다**: `Get-Process -Id <pid>`(PowerShell) 또는 `wmic process where "ProcessId=<pid>" get Name` — `java`일 때만 종료한다. 이름 확인과 `taskkill`을 같은 명령줄에 이어 붙이면 확인 결과를 보기 전에 종료가 실행된다.
- `docker ps`에 8080을 게시하는 컨테이너가 있으면 그 컨테이너를 쓰는 사람의 환경이다. 지우지 말고 `SERVER_PORT=8081 ./gradlew bootRun`처럼 **다른 포트**로 띄운다(`localhost`의 쿠키는 포트와 무관하게 공유되므로 두 앱을 브라우저로 동시에 쓸 때는 `127.0.0.1`과 `localhost`로 호스트 이름을 달리해 JSESSIONID 충돌을 피한다).
- 이미 Docker를 종료했다면 `Docker Desktop.exe`를 다시 실행하면 된다. 데이터 볼륨은 유지되고 컨테이너는 재시작 정책으로 되살아난다(이번에는 약 1분, `menu`·`member`·`flyway_schema_history` 데이터 그대로 확인).

---

## 빌드 / 의존성

Gradle 빌드, QueryDSL Q클래스 생성, 라이브러리 호환성 등 빌드·의존성 관련 문제를 기록한다.

### `./gradlew bootRun` 실행 중 템플릿(리소스) 파일만 수정하면 devtools가 재시작을 감지하지 못함 (2026-07-22)

#### 증상

`bootRun`을 이미 띄운 상태에서 `src/main/resources/templates/**/*.html`을 수정한 뒤 브라우저를 새로고침해도 변경 사항이 전혀 반영되지 않는다. `spring-boot-devtools`가 붙어 있고 로그에 "Devtools property defaults active!"가 찍혀 있어 자동 재시작이 되고 있다고 착각하기 쉽다.

#### 원인

`bootRun`은 `build/resources/main`을 classpath로 사용한다. IDE(IntelliJ 등)에서 저장 시 자동으로 리소스를 컴파일 출력 디렉터리에 복사해주는 것과 달리, `src/main/resources`의 소스 파일을 텍스트 에디터나 CLI 도구로 직접 수정하는 것만으로는 `build/resources/main`이 갱신되지 않는다. `spring-boot-devtools`의 재시작 트리거는 classpath 디렉터리(`build/classes`, `build/resources`)의 변경을 감시하는 것이지, `src/main/resources` 원본을 감시하지 않는다 — 즉 devtools가 감지할 대상 자체가 갱신되지 않아 재시작이 아예 트리거되지 않는다.

#### 해결 방법

리소스(템플릿·정적 파일)를 수정한 뒤 별도 프로세스에서 다음을 실행한다:

```bash
./gradlew processResources
```

이 명령이 `src/main/resources`를 `build/resources/main`으로 복사하면, devtools가 그 변경을 감지해 자동으로 애플리케이션을 재시작한다(수 초 내). `bootRun`을 매번 처음부터 재시작할 필요는 없다.

**주의**: devtools 재시작은 인메모리 세션(로그인 상태 등)을 초기화한다 — 재시작 후에는 다시 로그인해야 한다.

IDE로 개발할 때는 저장 시 자동 컴파일(Build project automatically)이 켜져 있으면 이 문제가 발생하지 않는다. CLI/에이전트로 파일만 직접 편집하는 워크플로우에서만 겪는 함정이다.

### Spring Boot 4 전환 시 조용히 지나가는 함정 — BOM 취약 버전 재유입·정적 ObjectMapper 형식·리다이렉트 Location·EnvironmentPostProcessor 키 (2026-10-06, PLAN-spring-boot-4.md)

**증상**: Boot 3.5.16 → 4.0.8 전환(CVE-2026-47884, `spring-webmvc` 6.2.x 수정판 없음)에서 컴파일·테스트가 통과해도 놓치기 쉬운 네 가지가 있었다.

**원인과 해결**
1. **BOM 오버라이드의 의미가 바뀐다.** Boot 4에서 `jackson-bom.version`은 Jackson 3(`tools.jackson`), `jackson-2-bom.version`은 Jackson 2 BOM이다. Boot 3 시절 `ext['jackson-bom.version'] = '2.21.7'`을 지우면 Boot 4.0.8 BOM의 Jackson 3.1.5·2.21.5가 들어와 이미 해소했던 CVE-2026-68497(< 3.1.6 / < 2.21.6)이 재유입된다. Jackson 2는 SpringDoc(swagger-core)이 계속 끌어온다. → 두 BOM을 각각 수정판으로 오버라이드(`3.1.7`·`2.21.7`). **Tomcat도 같다**: Boot 3.5의 `tomcat.version=10.1.60`을 "BOM이 11.0.24로 더 높다"는 이유로 지웠더니 CVE-2026-65182·65905·68525(CRITICAL, 11.0.x 수정판 11.0.25)가 재유입돼 PR #97의 Trivy가 실패했다(로컬 테스트·이미지 빌드는 모두 통과) → `tomcat.version=11.0.26`. 메이저 전환 시 기존 오버라이드는 숫자 비교가 아니라 **각 CVE의 새 라인 수정판**과 대조해 판단한다.
2. **정적 `ObjectMapper`는 `spring.jackson.*`을 받지 않는다.** `ApiAuthenticationEntryPoint`·`ApiAccessDeniedHandler`·`AdminSessionExpiredStrategy`·`RateLimitFilter`가 쓰던 `new ObjectMapper().findAndRegisterModules()`(Jackson 2)는 `WRITE_DATES_AS_TIMESTAMPS` 기본값이 켜져 있어, 401·403·세션 만료·429의 `timestamp`가 **배열**(`[2026,10,6,...]`)이었다 — 컨트롤러 오류 응답은 문자열이라 같은 `ApiErrorResponse`가 경로마다 달랐다. 기존 테스트는 `$.timestamp` 존재만 봐서 몰랐다. Jackson 3 `new ObjectMapper()`는 기본이 ISO 문자열이라 전환으로 통일됐다(사용자 결정). 형식 단언 테스트로 고정.
3. **MockMvc의 `Location`과 실제 응답이 다르다.** Security 7은 로그인 리다이렉트에 상대 URI(`/admin/login`)를 넘겨 MockMvc가 그 값을 보여 주므로 기존 `redirectedUrlPattern("**/admin/login")`(절대 URL 전제)이 10건 실패한다. 그러나 실서버(Tomcat 11) 응답은 여전히 `http://host/admin/login` 절대 URL이었다 — 클라이언트 영향 없음. 테스트는 `redirectedUrl("/admin/login")` 정확값으로 바꿨다.

4. **`spring.factories`의 옛 `EnvironmentPostProcessor` 키는 Boot 4에서 조용히 무시된다.** `org.springframework.boot.env.EnvironmentPostProcessor` 키로 등록된 `ProfileGuardEnvironmentPostProcessor`(dev+prod 동시 활성화 차단)가 실행되지 않는데도 컴파일·기존 테스트는 전부 통과했다(기존 테스트는 클래스를 직접 호출). 키를 `org.springframework.boot.EnvironmentPostProcessor`로, 인터페이스를 `org.springframework.boot.EnvironmentPostProcessor`로 바꾸고, 실제 `SpringApplication.run("--spring.profiles.active=dev,prod")`이 실패하는지 보는 테스트를 추가했다 — 옛 키로 되돌리는 변이 실험에서 이 테스트만 실패함을 확인했다.

또한 `application.yml`의 `spring.jackson.serialization.write-dates-as-timestamps`는 Jackson 3에서 `DateTimeFeature`로 옮겨져 `spring.jackson.datatype.datetime.write-dates-as-timestamps`가 됐다.

**검증**: `./gradlew dependencies --configuration runtimeClasspath`로 `tools.jackson.core:jackson-databind`·`com.fasterxml.jackson.core:jackson-databind`·`spring-webmvc` 해석 버전 확인, prod 이미지 `app.jar` 내 jar 이름 확인, `curl -D - http://localhost:<port>/admin/member/settings`로 실제 `Location` 확인.

### bootRun(dev)에서만 잘못된 인코딩 주소의 400 화면에 `Apache Tomcat/버전`이 보인다 — devtools가 Boot의 오류 밸브 숨김 조건을 끈다 (2026-11-10, 이슈 #223, PLAN-tomcat-error-report.md)

**증상**: `GET /main/%zz`·`/admin/%zz`·`/main/%00`·`/main/a%2fb` 같은 요청이 프로젝트 오류 화면이 아니라 Tomcat 기본 화면(`HTTP Status 400 – Bad Request`)을 돌려주고, 본문에 `Message Invalid URI: [The hexadecimal encoding is invalid]`와 `<h3>Apache Tomcat/11.0.26</h3>`가 보였다. 그런데 같은 코드의 실서버 통합 시험(`RANDOM_PORT`)과 운영 jar에서는 버전이 보이지 않았다.

**원인**: 이 요청들은 Tomcat `CoyoteAdapter`가 URI 디코딩 단계에서 거절해 Spring까지 오지 않고, 본문은 Host 파이프라인의 `ErrorReportValve`가 그린다. Boot 4.0.8 `TomcatWebServerFactoryCustomizer.customizeErrorReportValve`는 **`spring.web.error.include-stacktrace == NEVER`일 때만** `showServerInfo=false`·`showReport=false` 밸브를 넣는다(javap로 확인). `spring-boot-autoconfigure-4.0.8.jar!/META-INF/spring-devtools.properties`의 `defaults.spring.web.error.include-stacktrace=always`가 bootRun(devtools 활성)에서 이 조건을 꺼, Tomcat 기본 밸브(서버 정보·상세 보고 표시)가 쓰였다. devtools는 `developmentOnly`라 bootJar에는 없다.

**해결**: `com.cms.config.TomcatErrorReportConfig`가 Host 시작 직후(`AFTER_START`) 파이프라인의 모든 `ErrorReportValve`에서 두 플래그를 끈다 — `include-stacktrace` 값과 무관. 커스터마이저 실행 시점에 밸브를 고치거나 추가하면 안 된다: Boot는 기존 밸브를 확인하지 않고 자기 밸브를 추가하므로 실행 순서에 따라 밸브가 둘이 되거나 보호에서 빠진다.

**교훈·검증 요령**: "시험·운영에서는 안 보이는데 bootRun에서만 보인다"면 devtools 기본 속성(`spring-devtools.properties`의 `defaults.*`)을 먼저 의심한다(로그 `Devtools property defaults active!`). 이런 요청은 `java.net.http.HttpClient`(`URI.create`가 거부)와 MockMvc(커넥터 미경유)로 보낼 수 없어 원시 소켓·`curl --path-as-is`로 보낸다. `ErrorReportValve`는 요청 언어로 제목을 번역하므로 본문 단언 시험은 `Accept-Language: en`을 고정한다.

---

### 의존성 하나 추가로 모든 API가 CBOR 본문을 받게 됐다 — 전이 `jackson-dataformat-cbor`를 보고 MVC가 변환기를 자동 추가 (2026-11-19, PLAN-passkey-second-factor.md 구현 중)

**증상**: 오류는 없다. `spring-security-webauthn`(→ `webauthn4j-core 0.31.6` → `jackson-dataformat-cbor 3.1.7`)을 추가한 뒤 `RequestMappingHandlerAdapter.getMessageConverters()`에 `JacksonCborHttpMessageConverter`가 새로 생겼다(실측). 그 결과 모든 `@RequestBody` API가 `Content-Type: application/cbor` 본문을 받고 `Accept: application/cbor`로 응답하게 됐다 — 이 매퍼는 앱의 JSON 설정(중복 키 거부 등 입력 계약)을 거치지 않는다.

**원인**: Spring Framework 7의 기본 메시지 변환기 구성은 클래스패스에 CBOR 데이터 형식 모듈이 있으면 CBOR 변환기를 더한다. 앱이 CBOR를 쓰지 않아도 전이 의존성만으로 켜진다.

**해결**: `com.cms.config.HttpMessageConverterConfig`가 `configureMessageConverters(HttpMessageConverters.ServerBuilder)`의 `configureMessageConvertersList`에서 `JacksonCborHttpMessageConverter`를 지운다(→ CBOR 본문 415, CBOR Accept 406). `PasskeyModuleWiringIntegrationTest#noCborMessageConverter`가 고정한다(설정 없이 먼저 실패 확인). **새 의존성을 넣을 때는 전이 의존성 목록(`./gradlew dependencies --configuration runtimeClasspath`)에서 `jackson-dataformat-*`·`*-xml`처럼 MVC 기본 변환기를 켜는 모듈을 확인한다.**

### CI에서만 시험 컨텍스트 로드가 `OutOfMemoryError: Java heap space`로 실패한다 — 한 JVM이 캐시하는 Spring 컨텍스트가 Gradle 기본 힙(512MB)을 넘김 (2026-11-19, PR #282)

**오류 메시지**: CI `test` job에서 `PublicTransferLimitServerTest` 10건이 모두 실패. `Failed to instantiate [org.springframework.security.config.annotation.web.builders.HttpSecurity] … Java heap space` → 이어서 `ApplicationContext failure threshold (1) exceeded`. 시험 단언 실패가 아니라 컨텍스트 생성 실패다.

**원인**: 시험은 `maxParallelForks = 1`·`forkEvery = 0`이라 JVM 하나가 전 시험(약 3,200건)을 돌리고, Spring 시험 컨텍스트 캐시(기본 최대 32개)가 서로 다른 구성(`@MockitoBean`·`@TestPropertySource`·`webEnvironment` 등)마다 컨텍스트를 하나씩 쌓아 둔다. `build.gradle`에 힙 설정이 없어 Gradle 기본 `-Xmx512m`이었는데, PR #282가 `@MockitoBean` 시험 클래스(새 컨텍스트 1개)를 더하자 CI(Linux)에서 한도를 넘었다. 로컬(Windows)은 같은 512MB로 통과했다(실행 순서·GC 차이 — 측정하지 않음). 같은 구조로 커넥션 한도가 먼저 터졌던 사례가 위 "전체 테스트에서만 `Too many connections`"다.

**해결**: `build.gradle`의 `test` 태스크에 `maxHeapSize = '1g'`. 확인: `./gradlew test -PbrowserTests=exclude -i` 출력의 시험 워커 명령줄에 `-Xmx1g`가 보이고 전체 통과, PR CI `test` job 재통과. 컨텍스트가 계속 늘면 다시 부족해질 수 있다 — 그때는 새 구성(`@MockitoBean` 등)을 기존 컨텍스트와 맞추거나 `spring.test.context.cache.maxSize`를 실측해 낮추는 것을 검토한다.

### GitHub Actions에서 composite 액션(`uses:`) 단계의 `continue-on-error` 표현식이 앞 단계 출력(`steps.<id>`)을 보지 못한다 (2026-12-04, 이슈 #299, PR #340)

**오류 메시지**: 없음. `prod-smoke`에서 npm lock 스캔을 비차단으로 두려고 Trivy 액션 단계에 `continue-on-error: ${{ steps.npm-scan-gate.outcome == 'success' && steps.npm-scan-gate.outputs.blocking == 'false' }}`를 줬다. 판정 단계는 `blocking=false`를 냈고, 같은 조건을 쓰는 뒤 단계의 `if`도 참으로 평가돼 실행됐는데, 스캔 단계 로그는 `##[end-action id=npm-scan.__run_4;outcome=failure;conclusion=failure]`였고 job이 실패했다(run 47291626338).

**원인**: runner는 단계 실행(`RunAsync`)이 **끝난 뒤** 그 단계의 `ExecutionContext.ExpressionValues`로 `continue-on-error`를 평가한다(`src/Runner.Worker/StepsRunner.cs` → `ExecutionContext.ApplyContinueOnError`). 그런데 composite 액션 핸들러가 실행 중에 그 값의 `steps`를 액션 내부 범위로 바꿔 둔다(`src/Runner.Worker/Handlers/CompositeActionHandler.cs`의 `ExecutionContext.ExpressionValues["steps"] = ...GetScope(childScopeName)`). 그래서 바깥 단계 `steps.npm-scan-gate`가 없는 것으로 보여 식이 거짓이 된다. 일반 `run:` 단계나 단계 `if`는 바깥 문맥이라 문제가 없다. 공식 문서의 컨텍스트 가용성 표는 `continue-on-error`에 `steps`를 허용한다고만 적고 이 차이를 말하지 않는다.

**해결**: composite 단계에는 `continue-on-error: true`(상수)를 두고 결과를 `steps.<id>.outcome`(continue-on-error 적용 전 결과)으로만 읽는다. 차단 여부는 바깥 문맥의 별도 `run:` 단계가 정한다 — `.github/workflows/ci.yml`의 `Enforce npm scan gate`(`if: ${{ !cancelled() && steps.npm-scan.outcome != 'success' && steps.npm-scan-gate.outputs.blocking != 'false' }}` → `exit 1`). 검증은 PR #340의 일회성 커밋으로 했다: 비차단 실패에서 job 성공·경고 주석(run 47292954695 재실행), 차단에서 Enforce 실패(run 47294502324). 상세는 `adversarial-review/plan/PLAN-npm-dependency-scan.md` R23·§9. **composite 액션 단계에 단계 수준 표현식을 쓸 때는 평가 시점(실행 전/후)과 문맥을 먼저 확인한다** — 같은 단계의 `timeout-minutes`는 실행 전에 평가돼(`StepsRunner.cs`) 영향이 없다.

## 애플리케이션 / 런타임

Spring Security 필터, AOP 로깅, 트랜잭션 경계, JPA/QueryDSL 동작 등 런타임 문제를 기록한다.

### remember-me(Spring Security 7) 도입 때 조용히 지나가는 함정 — 강제 만료 무력화·권한 부족 401·탈취 500·0행 갱신 (2026-11-10, PLAN-remember-me-login.md, 이슈 #222)

> **2026-11-12 기능 제거**(`PLAN-remember-me-removal.md`): remember-me는 걷어 냈고 아래 해결책의 코드도 함께 사라졌다. 다시 넣을 때 참고할 Spring 동작 기록으로 남긴다.

**증상/위험**: `rememberMe()`만 켜면 컴파일·기존 시험이 모두 통과해도 다음이 생긴다.
1. **세션 강제 만료가 무력화된다** — 역할 변경·비밀번호 변경·재설정·세션 관리 화면의 만료로 세션이 끊겨도, 다음 요청에서 remember-me 쿠키가 새 세션을 만든다(상태 변경만 `loadUserByUsername`이 막는다).
2. **자동 로그인 사용자의 권한 부족이 403이 아니라 401/로그인 302**가 된다 — `ExceptionTranslationFilter`가 `isRememberMe`도 `isAnonymous`처럼 진입점으로 보낸다. 게다가 `sendStartAuthentication`이 진입점 호출 **전에** 컨텍스트를 비우므로 진입점에서 `SecurityContextHolder`를 봐도 인증이 없다.
3. **탈취 감지(교체된 옛 쿠키 재사용)가 500**이 된다 — `autoLogin`이 `CookieTheftException`을 쿠키 취소 뒤 다시 던지고, 그 필터는 `ExceptionTranslationFilter`보다 앞이다. 라이브러리는 토큰만 지우고 공격자가 이미 만든 세션은 그대로 둔다.
4. `JdbcTokenRepositoryImpl.updateToken`은 영향 행 수를 버려, 조회 직후 폐기된 토큰으로도 자동 로그인이 진행된다. 기본 `logout`은 회원의 **모든 기기** 토큰을 지운다.
5. AFTER_COMMIT 리스너에서 토큰을 JDBC로 지우면 이미 커밋된 트랜잭션의 연결에 참여해 확정되지 않을 수 있다(Spring `@TransactionalEventListener` 문서의 경고).

**해결**: 폐기는 항상 "토큰 삭제 → 세션 만료" 순서, 회원 변경 이벤트는 BEFORE_COMMIT, 자동 로그인은 세션 등록 뒤 사후 검증 필터, 진입점은 예외의 `getAuthenticationRequest()`로 remember-me를 판별해 접근 거부 처리기를 직접 호출, `autoLogin`에서 탈취 예외를 잡아 세션까지 끊고 익명 처리. 전체 표는 `com.cms.config`의 `CLAUDE.md` "로그인 상태 유지".

**시험 요령**: `MockHttpServletResponse.getCookie(name)`은 **첫 번째** 쿠키를 돌려준다 — 토큰 교체 쿠키 뒤에 취소 쿠키가 같은 응답에 실리는 경우(교체 후 상태 거부 등) 브라우저가 적용하는 마지막 값을 보려면 `getCookies()`의 마지막 항목을 본다. 401 응답 과정에서 요청 캐시가 새 익명 세션을 만들 수 있으므로 "세션이 없다"가 아니라 "세션에 인증이 없다"를 단언한다.

### Thymeleaf 조각 이름을 `body`·`script`로 지으면 `th:replace`가 HTML 요소 `<body>`·`<script>`를 통째로 끌어온다 (2026-10-11, PLAN-content-menu-unify.md 구현 중 시험으로 발견)

#### 증상

화면을 조각으로 나누며 `<div th:fragment="body">`·`<th:block th:fragment="script">`를 만들고 `th:replace="~{… :: body}"`로 포함했더니, 조각 파일의 **`<body>` 전체**(마크업·모달·스크립트)가 포함되었다. 모달이 두 번 렌더링돼 `id`가 중복됐고, 조각 안의 스크립트가 하단 의존성(jQuery·jstree)보다 **먼저** 실행되는 위치에 들어갔다(`$ is not defined` 위험). MANAGER용 응답에 ADMIN 전용 마크업이 새는 형태로도 나타났다.

#### 원인

`~{template :: selector}`의 selector는 `th:fragment` 이름만이 아니라 **마크업 선택자(요소 이름)**로도 해석된다. 조각 이름이 `body`·`script`처럼 HTML 요소 이름과 같으면 선택자가 요소로 먼저 매칭된다.

#### 해결 방법

조각 이름을 HTML 요소 이름과 겹치지 않게 짓는다(`menuPanel`·`menuModals`·`menuScript`·`pagePanel`·`pageScript`). 이 프로젝트에서는 `ContentManagePageIntegrationTest`가 중복 `id`, 모달 위치, 스크립트 배치 순서, MANAGER 응답의 마크업 누출을 렌더링 결과로 고정한다. **같은 시험으로 일반 HTML 주석도 응답에 그대로 나간다는 점**(`<!-- -->`에 쓴 설명이 MANAGER 응답에 노출)도 잡았다 — 응답에 나가면 안 되는 설명은 파서 수준 주석 `<!--/* … */-->`로 쓴다.

---

### 동시성 시험이 잠금을 제거해도 통과한다 — Hikari 기본 풀(10)이 경합을 한도와 같은 수로 제한하고 "병렬로 시작"만으로는 요청이 겹치지 않는다 (2026-10-05, PLAN-admin-message.md 구현 중 변이 실험으로 발견)

#### 증상

쪽지 발송 한도의 동시성 시험(같은 발신자의 병렬 12건 중 정확히 10건만 201)이 처음부터 통과했는데, 발신자별 상태 행 잠금 호출을 **주석 처리한 변이 실험에서도 통과**했다 — 잠금이 한도를 지킨다는 증거가 아니었다.

#### 원인 (두 가지)

1. **요청이 겹치지 않는다.** `CountDownLatch`로 12개 스레드를 동시에 풀어도 각 요청의 처리 시간(수 ms)이 짧고 스레드 시작이 어긋나, 집계(COUNT)와 저장(INSERT) 사이의 경합 창에 두 요청이 함께 들어가지 못한다.
2. **HikariCP 기본 풀 크기 10이 동시 서비스 트랜잭션 수를 한도(10)와 우연히 같게 만든다.** 풀을 넘는 요청은 연결을 기다리므로 먼저 들어간 10건이 모두 COUNT=0을 읽고 10건을 저장하고, 나머지 2건이 COUNT=10을 보고 거부된다 — 잠금이 없어도 결과가 똑같다.

#### 해결 방법

- **경합 창을 강제로 넓힌다**: 리포지토리 프록시 advice(`BeanPostProcessor`)로 한도 집계 직후 120ms 지연을 주입한다.
- **한도를 풀 크기보다 낮추고 스레드를 풀 크기 아래로 둔다**: `cms.message.send-per-minute=4`(`@SpringBootTest(properties=...)`)·스레드 8 — 잠금이 없으면 8건이 모두 성공해 실패한다. 이 조합에서 잠금 제거 변이가 시험을 실제로 실패시킴을 확인했다.

#### 교훈

동시성 시험은 **통과만 보지 말고 보호 장치를 제거한 변이 실험으로 실패하는지** 확인한다. 이 프로젝트에서 같은 방식으로 감도를 확인한 변이는 쪽지에 모두 기록돼 있다(`com.cms.admin.message`의 `CLAUDE.md` "시험").

### 시험이 DB `NOW()`로 시각을 넣으면 앱의 `Clock`(KST) 창 밖에 놓인다 — Testcontainers MariaDB는 UTC다 (2026-10-05, PLAN-admin-message.md 구현 중)

#### 증상

"외부 RR 스냅샷에서 호출해도 서비스가 직전 커밋된 발송 이력 10건을 본다"는 시험이 `Expecting code to raise a throwable`로 실패했다 — 시험이 JDBC로 넣은 이력(`NOW(6)`)이 서비스의 1분 한도 창에 잡히지 않았다. 일일 한도 시험(`NOW(6) - INTERVAL 12 HOUR`)은 **시차 덕분에 우연히 통과**하고 있었다.

#### 원인

앱의 시각 원천은 KST `Clock` 하나다(`AppConfig.clock()` — 루트 `CLAUDE.md`). 쪽지 한도 창도 `LocalDateTime.now(clock) - 1분`으로 계산하는데, 시험이 `NOW(6)`으로 넣은 값은 **DB 서버(컨테이너) 시간대(UTC)**의 naive 시각이라 앱 기준으로 9시간 과거다.

#### 해결 방법

시험 데이터의 시각은 DB 함수가 아니라 **주입한 `Clock`에서 만든 `LocalDateTime` 파라미터**로 넣는다(`LocalDateTime.now(clock).minusHours(25)` 등).

### MariaDB 10.11에는 `@@transaction_isolation`이 없다 — 변수명은 `@@session.tx_isolation`이다 (2026-10-05, PLAN-admin-message.md 2라운드 리뷰 + 구현 중)

`transaction_isolation`은 11.1.1에서 도입된 이름이다. 10.11(운영·시험 이미지 10.11.19)에서 `SELECT @@transaction_isolation`은 `Unknown system variable`로 실패하고, 값은 `READ-COMMITTED`·`REPEATABLE-READ`(하이픈) 형식이다. 트랜잭션 계약 시험은 서비스가 쓰는 연결에서 `@@session.tx_isolation`을 읽는다. 이미지를 11.x로 올릴 때 이 질의와 `innodb_snapshot_isolation` 기본값 변화(11.6+ ON 방향)를 함께 재확인한다. 참고로 `innodb_snapshot_isolation`은 10.11.9+에서 존재하고 10.11.19의 기본값은 `OFF`다.

### `innodb_snapshot_isolation=ON`에서 REPEATABLE READ 트랜잭션의 잠금 문장이 오류 1020으로 실패하고 `PessimisticLockingFailureException`으로 변환되지 않는다 (2026-10-05, PLAN-admin-message.md 2라운드 리뷰 + 변이 실험으로 재현)

#### 증상

이 설정이 ON이고 트랜잭션이 일관 읽기로 스냅샷을 연 뒤, **스냅샷 이후 다른 트랜잭션이 커밋한 행**을 잠그려 하면(외래키 검사의 공유 잠금 포함) MariaDB가 오류 1020(`Record has changed since last read`)을 낸다. 쪽지 발송에서 집계(COUNT) 뒤 수신자 행이 수정·커밋되면 INSERT의 FK 검사가 실패한다. `GlobalApiExceptionHandler`는 `PessimisticLockingFailureException`만 409로 처리하고 1020은 Hibernate·Spring 변환 규칙에 없어 `JpaSystemException`으로 올라와 **500**이 될 수 있었다.

#### 해결 방법

- 쪽지 발송·삭제 서비스는 `@Transactional(propagation = REQUIRES_NEW, isolation = READ_COMMITTED)`다. RC에서는 일관 읽기가 문장마다 최신 커밋을 보고 스냅샷 격리 오류가 적용되지 않는다. `REQUIRES_NEW`가 필수인 이유는 `REQUIRED`가 기존 트랜잭션에 **참여하면서 격리 수준을 무시**하기 때문이다.
- 방어로 `GlobalApiExceptionHandler`가 `UncategorizedDataAccessException`·`TransactionSystemException`의 **원인 체인에서 MariaDB 오류 1020·1213**을 찾아 409로 매핑한다(없으면 기존 catch-all 500).

#### 검증

`AdminMessageSnapshotIsolation{Off,On}IntegrationTest`(`connection-init-sql`로 풀 전체에 설정, 전용 컨텍스트 + `@DirtiesContext`). 변이 실험으로 발송 격리를 `REPEATABLE_READ`로 바꾸면 **ON 컨텍스트에서 이 오류가 실제로 재현돼** 시험이 실패한다. `SET SESSION innodb_snapshot_isolation`을 공유 컨텍스트의 풀에 설정하면 HikariCP가 임의 세션 변수를 복원하지 않아 다른 시험을 오염시키므로 전용 컨텍스트로 격리한다.

### 이벤트 리스너 순서가 설정과 다르게 동작함 — 클래스 `@Order`는 메서드 리스너에 적용되지 않고 `AFTER_COMMIT`은 `AFTER_COMPLETION`보다 항상 먼저 실행된다 (2026-10-05, PLAN-admin-notification.md 계획 리뷰 2라운드 + 구현 중 발견)

#### 증상 (구현 전에 계획 리뷰와 코드 확인으로 발견 — 운영 사고 아님)

알림 저장(`AFTER_COMMIT`, 연결·락 대기가 길어질 수 있음)이 **세션 만료·권한 캐시 무효화를 막지 않도록** "알림 리스너에 `@Order(30)`을 붙여 기존 리스너 뒤에 실행한다"고 계획했다. 그대로 구현하면 알림이 오히려 **먼저** 실행되거나, 순서 설정 자체가 적용되지 않는다.

#### 원인 (두 가지)

1. **메서드 리스너는 메서드의 `@Order`만 읽는다.** `@TransactionalEventListener` 메서드(`ApplicationListenerMethodAdapter`)는 클래스에 붙은 `@Order`를 무시하고, 메서드에 없으면 `LOWEST_PRECEDENCE`다. 기존 `AdminSessionRevokeListener`(`@Order(10)`)·`AdminAccountAutoLockListener`(`@Order(20)`)는 `@Order`가 **클래스**에 있어 사실상 우선순위가 없었다 — 그래서 알림에 `@Order(30)`을 **메서드**에 붙이면 기존 두 리스너보다 먼저 실행된다.
2. **`AFTER_COMMIT` 콜백은 모두 실행된 뒤에야 `AFTER_COMPLETION`이 실행된다.** 권한 캐시 무효화(`PermissionChangedListener`)는 커밋·롤백·결과 불명을 모두 덮으려고 `AFTER_COMPLETION`에 있다. 같은 트랜잭션의 알림 저장이 `AFTER_COMMIT`이므로 `@Order`를 어떻게 매겨도 **알림 저장이 끝날 때까지 캐시 무효화가 늦어진다**(알림 저장이 연결 풀 포화·락 대기로 막히면 회수한 권한이 그동안 계속 허용된다).

#### 해결 방법

- 순서가 필요한 리스너의 **메서드에 `@Order`를 명시**한다: 세션 만료 `10`, 감사 `20`, 권한 캐시 무효화 `10`, 알림 `100`(클래스 `@Order`는 그대로 두되 메서드 값이 실제 순서를 정한다는 주석을 남김).
- 캐시 무효화를 **`AFTER_COMMIT`(`@Order(10)`)에도 추가**하고 기존 `AFTER_COMPLETION` 무효화는 롤백·결과 불명용 백스톱으로 유지한다. 무효화는 멱등이라 커밋 성공 경로에서 `invalidate()`가 2회 호출돼도 안전하다 — 단, 기존 시험의 `verify(cache, times(1)).invalidate()`는 커밋 성공 경로에서 `atLeastOnce()`로 바꿔야 한다(롤백·결과 불명 경로는 `AFTER_COMPLETION`뿐이라 `times(1)` 유지).

#### 검증

`NotificationGenerationIntegrationTest.sessionRevokeAndCacheInvalidation_runBeforeNotificationSave`가 세션 만료·캐시 무효화·알림 저장 호출 순서를 단언한다. 변이 실험으로 `PermissionChangedListener.onCommitted`의 `@Order(10)`을 제거하면 이 시험이 실패함을 확인했다.

#### 교훈

`@Order`는 **어느 위치에 붙었는지**(클래스 vs 메서드)와 **어느 단계의 콜백인지**(`AFTER_COMMIT` vs `AFTER_COMPLETION`)를 함께 봐야 의미가 있다. 순서 계약은 설정을 믿지 말고 호출 순서를 직접 단언하는 시험으로 고정한다.

### 커밋 응답이 유실돼도 `afterCompletion` 상태는 `STATUS_UNKNOWN`이 아니라 `STATUS_ROLLED_BACK`이다 — DB는 커밋됐는데 "롤백"으로 보고된다 (2026-10-08, PLAN-board.md PR A 구현 중 시험으로 발견)

#### 증상

권한 변경 전체 diff 로그를 트랜잭션 완료 후 `TransactionSynchronization.afterCompletion(int status)`에서 `COMMITTED`·`ROLLED_BACK`·`UNKNOWN`으로 나눠 남기도록 구현했다. 커밋 응답 유실을 주입한 시험(`MemberPermissionApiIntegrationTest.commitResultLost_cacheStillInvalidated` — DataSource 프록시가 **실제 커밋을 수행한 뒤** `SQLException`을 던진다)에서 DB에는 변경이 커밋돼 있는데 로그는 `권한 변경 ROLLED_BACK`이었다. 계획(적대적 리뷰 v3·v6)은 이 경우를 `STATUS_UNKNOWN`으로 구분한다고 가정했다.

#### 원인

`AbstractPlatformTransactionManager.processCommit`은 `doCommit`에서 `RuntimeException`이 나면 `doRollbackOnCommitException`으로 롤백을 시도하고 `afterCompletion`에 `STATUS_ROLLED_BACK`을 넘긴다(롤백 시도 자체가 실패할 때만 `STATUS_UNKNOWN`). 커넥션이 이미 커밋을 마친 뒤의 롤백 시도는 아무것도 되돌리지 못하지만 상태 코드는 "롤백"이다. 즉 **상태 코드만으로는 "커밋 시도 전 실제 롤백"과 "커밋은 됐지만 응답이 유실된 경우"를 구분할 수 없다.**

#### 해결 방법

동기화에 `beforeCommit(boolean)` 호출 여부를 함께 기록한다. `beforeCommit`은 `doCommit` 직전에 불리므로, `afterCompletion`에서 상태가 `COMMITTED`가 아니면서 `beforeCommit`이 **불리지 않았으면** 커밋 시도 전에 끝난 확정 롤백이고, **불렸으면** 적용 여부를 모르는 `UNKNOWN`으로 본다(`MemberPermissionService.logAfterCompletion`). 다른 동기화의 `beforeCommit`(예: `BEFORE_COMMIT` 이벤트 리스너)이 먼저 예외를 던지면 이 동기화의 `beforeCommit`은 불리지 않아 확정 롤백으로 분류된다 — 실제로도 커밋이 시도되지 않았으므로 맞다.

#### 검증

`MemberPermissionApiIntegrationTest`가 정상 커밋 → `COMMITTED`, `BEFORE_COMMIT` 리스너 예외 → `ROLLED_BACK`, 커밋 응답 유실 → `UNKNOWN(적용 여부 DB 확인 필요)`을 출력 캡처로 단언한다.

#### 교훈

"롤백이면 정리, 아니면 보존"처럼 **`afterCompletion` 상태 코드에 기대는 보상 처리**(업로드 파일 삭제 등)는 커밋 응답 유실 시 커밋된 데이터의 짝을 지울 수 있다. 같은 판정이 필요한 곳(`FileStorageTransactionSupport.deleteOnRollback` — PLAN-board.md PR B)도 `beforeCommit` 표시로 확정 롤백만 골라야 한다.

### 최후 활성 ADMIN 계정이 로그인 실패 자동 잠금(LOCKED)으로 잠긴 경우 복구

#### 오류 메시지

```
로그인 화면에서 올바른 비밀번호를 입력해도 /admin/login-error로 거부됨
(서버 로그: "로그인 5회 연속 실패로 계정 잠금" WARN, admin_action_log에 ACCOUNT_AUTO_LOCK 기록)
```

#### 원인

연속 5회 로그인 실패 시 계정이 `LOCKED`로 자동 전이된다 (2026-07-14 도입, `LoginFailureService`).
활성 ADMIN이 1명뿐인 환경에서 그 계정이 잠기면, 화면(PATCH)으로 해제해 줄 다른 ADMIN이 없어
애플리케이션 차원의 즉시 복구 경로가 사라진다.

#### 해결 방법

1. **기본 복구 (권장)**: 자동 잠금은 **30분 후 자동 해제**된다 — 잠금 시각(`locked_at`)에서 30분이
   지난 뒤 올바른 비밀번호로 다시 로그인하면 된다. "비밀번호 찾기"(재설정 메일) 경로도 30분 경과 후엔 동작한다.
2. **즉시 복구 (비상)**: DB에서 직접 해제한다.
   ```sql
   UPDATE member SET status='ACTIVE', failed_login_count=0, locked_at=NULL WHERE user_id='<잠긴 계정>';
   ```
   dev 환경 실행 예: `docker exec cms-db-dev mariadb -uadmin -p1234 cms -e "<위 SQL>"`
3. 참고: `locked_at`이 `NULL`인 LOCKED는 관리자가 화면에서 **수동 잠금**한 계정이다 — 자동 해제되지
   않으며(의도된 영구 잠금), 다른 ADMIN의 PATCH 또는 위 SQL로만 해제된다.

검증: 해제 후 올바른 비밀번호로 로그인 성공, `failed_login_count`가 0으로 리셋됐는지 확인.

### @DataJpaTest 슬라이스에서 JPAQueryFactory 빈을 찾지 못해 컨텍스트 로딩 실패

#### 오류 메시지

```
NoSuchBeanDefinitionException: No qualifying bean of type
'com.querydsl.jpa.impl.JPAQueryFactory' available
  → UnsatisfiedDependencyException: Error creating bean 'adminActionLogRepositoryImpl'
  → Failed to load ApplicationContext
```

#### 원인

`@DataJpaTest`는 JPA 관련 컴포넌트(엔티티, Spring Data 리포지토리)만 로드하는 슬라이스 테스트다.
`JPAQueryFactory` 빈을 정의하는 `QuerydslConfig`는 일반 `@Configuration`이라 슬라이스 컨텍스트에 포함되지 않는다.
이 때문에 `JPAQueryFactory`에 의존하는 QueryDSL 커스텀 구현체(`*RepositoryImpl`: `MemberRepositoryImpl`, `AdminActionLogRepositoryImpl`)가 빈 생성에 실패하고, ApplicationContext 자체가 뜨지 못한다.

#### 해결 방법

테스트 클래스에 `QuerydslConfig`를 명시적으로 import 한다.

```java
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(QuerydslConfig.class) // *RepositoryImpl이 의존하는 JPAQueryFactory 빈을 슬라이스 컨텍스트에 포함
@ActiveProfiles("dev")
class VisitLogRepositoryDataJpaTest { ... }
```

검증:

```bash
./gradlew test --tests "com.cms.admin.visit.repository.VisitLogRepositoryDataJpaTest"
```

> 참고 (2026-07-27 갱신): Testcontainers 전환 이후 `VisitLogRepositoryDataJpaTest`는
> `MariaDbContainerSupport`를 상속해 `DB_PASS` 등 환경변수 없이도 실행된다 — 위 컨텍스트 문제만
> 재현하면 된다. (Testcontainers 전환 전에는 `.env.dev` 미주입 시 `Access denied for user 'admin'`이
> 먼저 발생해 컨텍스트 문제와 혼동하기 쉬웠다.)

---

### `th:replace`로 치환되는 `<head>` 안에 페이지 전용 CSS를 넣으면 조용히 무시됨

#### 증상

`manage.html`에 jstree CSS `<link>`와 페이지 전용 `<style>`(비활성 메뉴 회색 처리 등)을 `<head th:replace="~{admin/fragments/head :: adminHead}">` 태그 **안**에 작성했더니, 브라우저에 아무 오류도 없이 해당 CSS가 전혀 적용되지 않았다(예: 비활성 메뉴가 회색으로 표시되어야 하는데 파란색 그대로 렌더링됨).

#### 원인

Thymeleaf `th:replace`는 **호스트 엘리먼트 자체(자식 포함 전체)를 프래그먼트로 치환**한다. 즉 `<head th:replace="...">...내용...</head>`은 `...내용...` 부분이 렌더링 결과에서 통째로 사라지고 `adminHead` 프래그먼트만 남는다. `document.head.innerHTML`을 직접 확인해 jstree CSS `<link>`와 `<style>`이 렌더링 결과에 전혀 없음을 확인해 원인을 특정했다.

이미 `admin-manage.html`(회원 관리 화면)도 동일한 이유로 페이지 전용 `<link rel="stylesheet">`를 `</head>` 밖, `<body>` 시작 직후에 두는 방식으로 이 문제를 우회하고 있었다(기존 코드에 이미 존재하던 컨벤션).

#### 해결 방법

페이지 전용 `<link>`·`<style>`을 `<head th:replace="...">` **안이 아니라 `</head>` 다음, `<body>` 시작 지점**에 둔다(기존 `admin-manage.html` 컨벤션과 동일).

```html
<head th:replace="~{admin/fragments/head :: adminHead}">
    <title>메뉴 관리</title>
</head>
<body id="page-top">
<link rel="stylesheet" href="...">
<style> ... </style>
...
```

검증: `document.head.innerHTML`에 원하는 태그가 포함되는지, 또는 `getComputedStyle(el).color` 등으로 실제 스타일이 적용되는지 브라우저에서 직접 확인한다.

---

### jstree `instance.destroy()`가 컨테이너에 바인딩한 커스텀 이벤트까지 함께 제거함

#### 오류 메시지

```
TypeError: Cannot read properties of undefined (reading 'menuNo')
    at HTMLDivElement.<anonymous> ... select_node.jstree 핸들러
    at a.jstree.plugins.types.select_node (jstree.min.js)
```

#### 원인

메뉴 트리를 새로고침할 때 `instance.settings.core.data`만 바꾸고 `refresh()`를 호출하는 대신 매번 `instance.destroy()` 후 `$tree.jstree({...})`로 재초기화하도록 구현했다. 문제는 `destroy()`가 해당 컨테이너 엘리먼트(`#menuTree`)에 바인딩된 **모든** jQuery 이벤트(우리가 페이지 로드 시 한 번만 등록한 `select_node.jstree` 커스텀 핸들러 포함)를 제거한다는 점이었다. 첫 로드 직후에는 정상 동작하지만, "비활성 포함" 토글 등으로 트리를 한 번이라도 재생성한 뒤에는 노드를 클릭해도 우리 핸들러가 더 이상 호출되지 않아, jstree 내부 `trigger`가 참조하는 데이터 접근 경로가 어긋나며 위 오류가 발생했다. (실제로는 `data.node.original.data.menuNo`가 아니라 `data.node.data.menuNo`가 맞는 접근 경로였다는, 별개의 API 오용도 같은 클릭 흐름에서 함께 발견되어 같이 수정했다.)

`$._data(element, 'events')`로 바인딩된 이벤트 목록을 직접 조회해 `select_node`가 사라졌음을 확인하여 원인을 특정했다.

#### 해결 방법

트리를 재초기화하는 함수(`initTree()`) **내부에서** 매번 이벤트를 다시 바인딩한다.

```js
function initTree(data) {
    $tree.jstree({ ... });
    // destroy()가 기존 바인딩을 지우므로 재초기화할 때마다 다시 바인딩한다.
    $tree.off('select_node.jstree').on('select_node.jstree', handleSelectNode);
}
```

검증: 트리를 한 번 이상 새로고침(비활성 포함 토글 등)한 뒤 노드를 클릭해도 상세 폼이 정상적으로 채워지는지 playwright로 확인한다.

---

### PATCH 본문의 `null`(의미 있는 값)을 자바 `Long`으로 받으면 `{}`·`""`·`10.9` 같은 잘못된 입력이 실제 최상위 승격·이동이 된다 (2026-09-30, PLAN-menu-move.md 계획 리뷰 중 발견)

#### 증상 (구현 전에 발견 — 운영에 나간 적 없음)

메뉴 부모 이동 API의 본문 `{ "upMenuNo": null }`은 "최상위로 승격"이라는 **의미 있는 값**이다. 요청 DTO의 `upMenuNo`를 `Long`으로 받으면:

- 본문 `{}`(필드 없음)와 `{"upMenuNo": null}`(명시적 null)이 둘 다 자바 `null`이라 **구분되지 않는다** — 빈 본문·오타 본문이 메뉴를 최상위로 올린다.
- 더 나쁘게는 Jackson의 기본 **강제 변환**이 setter 호출 **전에** 일어나 `""`·`" "`·`"null"` 문자열을 `null`로, `10.9`를 `10`으로 바꾼다. 그러면 `@JsonSetter`로 "명시 여부" 플래그를 기록하더라도 `{"upMenuNo": ""}`가 **명시 여부=true인 승격 요청**이 된다. 일반적인 `"abc"` 타입 오류 테스트로는 잡히지 않는다.

#### 해결 방법

필드를 `JsonNode`로 받아 **원본 토큰**을 그대로 검사한다(자바 `null` = 필드 없음, `NullNode` = 명시적 null). 검증은 `@AssertTrue @JsonIgnore` 메서드로 하고 "명시 여부"를 담는 별도 필드는 두지 않는다(클라이언트가 JSON으로 조작할 수 없게).

```java
private JsonNode upMenuNo;   // null=필드 없음, NullNode=명시적 null

@JsonIgnore @AssertTrue(message = "upMenuNo는 필수이며 정수 또는 null만 허용됩니다.")
public boolean isUpMenuNoValid() {
    if (upMenuNo == null) return false;                       // 필드 없음
    if (upMenuNo.isNull()) return true;                        // 최상위 승격
    return upMenuNo.isIntegralNumber() && upMenuNo.canConvertToLong();   // "10"·10.9·true·[]·{}·범위 초과는 모두 거부
}
```

검증: `MenuControllerTest`가 `{}`·`""`·`" "`·`"null"`·`"10"`·`10.9`·`10.0`·`true`·`[]`·`{}`·범위 초과 정수를 모두 400 `VALIDATION_ERROR`(서비스 미호출)로, 명시적 `null`을 승격으로 확인하고, 실서버에서도 같은 본문이 400이며 대상 메뉴가 그대로임을 확인했다. 교훈: PATCH에서 `null`이 값 자체로 의미를 가지면 자바 래퍼 타입으로 받지 말고 원본 토큰으로 받는다.

---

### 부모가 바뀔 수 있는 트리에서는 "스냅샷으로 정한 잠금 목록"이 어떤 정적 잠금 순서로도 교착을 완전히 피하지 못한다 (2026-09-30, PLAN-menu-move.md 계획 리뷰 1라운드)

#### 상황

메뉴 부모 이동을 설계하면서 처음에는 전역 잠금 순서 `(−깊이, menuNo)` + 사전 읽기 + `TransactionTemplate` 구조로 **무교착**을 주장했다. 적대적 리뷰가 반례를 냈고 단계별로 검증해 성립함을 확인했다.

| 순서 | 실행 |
|---|---|
| 1 | 재조정 R이 최상위 형제 `[N=10, T=20]`을 읽고(스냅샷) 첫 잠금 전에 정지 |
| 2 | 이동 M이 `10→20` 순서로 잠그고 T를 N 아래로 옮겨 커밋 |
| 3 | R이 낡은 목록대로 N(10)을 잠금 |
| 4 | 재활성화 U가 T(20)를 잠근 뒤 부모 N(10)을 기다림(자식→부모) |
| 5 | R이 다음 행 T(20)를 기다림 → **R은 N을, U는 T를 잡고 서로 기다린다** |

#### 원인

`(−깊이, menuNo)`는 **계층이 고정된 동안에만** 성립하는 순서다. 재조정은 "스냅샷으로 정한 잠금 목록"을 그 뒤에 바뀐 계층에서도 그대로 쓰므로, 부모가 바뀔 수 있는 한 정적 잠금 순서로는 "스냅샷 → 잠금" 구조의 교착을 막을 수 없다. 부모 재검사 한 줄로도 못 막는다(T를 잠그기 전에 교착한다).

#### 해결 방법 (방향 전환)

- 사전 읽기·별도 트랜잭션·전역 순서 구조를 **폐기**하고 잠금 순서를 요청의 두 id `menuNo` 오름차순으로 단순화했다. 최상위 형제끼리의 일반 경합(루트 재조정 ↔ 최상위 이동)은 이 순서로 무교착이다.
- 교착은 InnoDB 탐지로 한쪽을 롤백하고 기존 `GlobalApiExceptionHandler`가 **409 `RESOURCE_CONFLICT`** 로 응답하는 계약으로 **허용**한다. 정합성(불변식)은 모든 검사를 **잠근 최신 값**으로 하는 것으로 보장하고, 재조정은 잠근 형제의 부모를 재검사한다. 전역 뮤텍스는 모든 변경 경로를 고쳐야 해 채택하지 않았다.
- 알려진 교착 계열: ① 낡은 스냅샷 재조정 + 이동 + 재활성화(3자), ② 무변경 이동 ↔ 재활성화, ③ 이동·재활성화가 둘씩 얽힌 4자 이상, ④ **결국 거부될 이동 ↔ 재활성화**(검증이 두 잠금을 얻은 뒤라 검증 전에 교착 가능).

검증: 일반 경합은 무교착을, 알려진 교착은 "잠금 예외는 정확히 하나, HTTP 409는 피해자에 따라 하나 또는 둘(R이 피해자면 U 성공·U가 피해자면 R이 부모 불일치로 409), 이동은 유지"를 `MenuConcurrencyIntegrationTest`가 고정한다. 잠금 순서를 어기면(변이 실험) 일반 경합 테스트가 교착으로 실패한다. 교훈: "무교착" 주장은 스냅샷과 잠금 사이에 구조가 바뀔 수 있는지부터 따지고, 증명할 수 없다면 가용성 문제(409 재시도)로 계약을 명시한다.

---

### jstree `check_callback`에서 `more.dnd`를 요구하면 정상 드롭도 최종 검사에서 거부된다 (2026-09-30, PLAN-menu-reorder.md 계획 리뷰 중 발견)

#### 증상 (구현 전에 발견 — 운영에 나간 적 없음)

메뉴 트리 드래그 앤 드롭 계획이 `core.check_callback`을 "`operation === 'move_node'`이고 **`more.dnd`이고** 같은 부모이고 `more.pos !== 'i'`일 때만 true"로 설계했다. 이대로면 드래그 중에는 이동 가능 표시가 뜨는데도 마우스를 놓으면 이동이 거부되고, 저장을 담당하는 `move_node.jstree` 이벤트도 발생하지 않아 서버 호출이 한 번도 나가지 않는다.

#### 원인

jstree 3.3.12는 `check_callback`을 두 단계에서 호출하며 `more`에 담는 값이 다르다.

| 단계 | `more`에 담기는 값 |
|---|---|
| 드래그 중 위치 검사(dnd 플러그인) | `{ dnd: true, pos: 'b'\|'a'\|'i', ... }` |
| 드롭 후 `move_node()` 내부 최종 검사 | `{ core: true, origin, is_multi, is_foreign }` — **`dnd`·`pos`가 없다** |

설치된 CDN 빌드(`cdnjs .../jstree/3.3.12/jstree.min.js`)의 `move_node` 내부 `this.check("move_node", ...)` 호출부에서 `{core:!0,origin:i,is_multi:...,is_foreign:...}`만 넘기는 것을 직접 확인해 특정했다(적대적 리뷰 1라운드 P1 지적을 소스로 검증).

#### 해결 방법

"같은 부모" 조건(`parent.id === node.parent`)은 **두 단계 모두**에 적용하고, `more.dnd`는 요구하지 않는다. "안으로 넣기" 차단(`more.dnd && more.pos === 'i'`)만 드래그 중 검사에 적용한다. `pos === 'i'`일 때 `parent`는 대상 노드 자신이 되어 같은 부모 조건에서 이미 거부되며, jstree는 거부된 위치 대신 같은 부모의 앞/뒤 위치로 대체한다.

```js
check_callback: function (operation, node, parent, position, more) {
    if (operation !== 'move_node') return false;
    if (!canDrag()) return false;
    if (!parent || parent.id !== node.parent) return false;      // 같은 부모만 — 두 단계 공통
    if (more) {
        if (more.is_multi || more.is_foreign) return false;
        if (more.dnd && more.pos === 'i') return false;          // 안으로 넣기 — 드래그 중에만 존재하는 정보
    }
    return true;
}
```

검증: Playwright에서 **표시만이 아니라 실제 마우스 드롭 → `PUT /admin/api/menus/order` 요청 발생 → 새로고침 후 순서 유지**까지 확인했다. 검사 함수에 계측을 넣어 `pos=i, parent=대상 노드 → false`(안으로 넣기 거부)와 다른 부모 위에 놓았을 때 PUT이 0회임도 확인했다. 교훈: 라이브러리 콜백의 인자는 호출 단계마다 다를 수 있으므로, 조건을 설계할 때 "어느 단계에서 어떤 값이 오는지"를 소스로 확인하고 브라우저 실기에서 최종 결과(요청 발생)까지 검증한다.


> 2026-10-01 후속: 위 `check_callback`은 PLAN-menu-structure-apply.md PR C에서 "같은 부모는 항상 허용, 다른 부모는 순환·깊이만 검사"로 바뀌었고 `PUT /order`도 삭제됐다. **두 단계 호출(`more.dnd`는 드래그 중에만 존재)** 교훈은 그대로 유효하다.
---

### 드래그 초안 화면을 자동 검증할 때 스크롤 영역 밖 대상은 "거부"와 구분되지 않고, 남은 초안의 이탈 경고(beforeunload)가 후속 스크립트를 막는다 (2026-10-01, PLAN-menu-structure-apply.md PR C 실기 검증)

#### 증상

Playwright로 "깊이 초과·순환 드롭은 거부된다"를 검증하다가, 허용돼야 하는 양성 대조군(3단 허용)조차 "변경 없음"으로 보여 거부 결과를 믿을 수 없었다. 또 초안(반영 대기)이 남은 채 다음 스크립트가 `page.goto`를 호출하자 `beforeunload` 대화상자가 떠서 스크립트가 멈추거나, 대화상자 핸들러를 달아 두면 이어서 **다음 단계(반영 버튼)까지 실행돼 서버 구조가 바뀌었다.**

#### 원인

- `.tree-container`가 `overflow:auto`·`height: calc(100vh - 200px)`라 기본 뷰포트에서는 트리 아래쪽 노드(QA-C 등)가 보이는 영역 밖이다. 마우스 드롭 좌표가 대상에 닿지 않으면 jstree가 아무 일도 하지 않으므로 "거부"와 "닿지 않음"이 같은 결과(변경 없음)가 된다.
- 초안이 있으면 `beforeunload`로 이탈 경고를 띄우도록 의도했으므로(반영 안 한 변경 보호) 자동화가 초안을 정리하지 않은 채 이동하면 대화상자가 뜬다. `page.on('dialog', accept)` 핸들러는 스크립트마다 누적 등록돼 "이미 처리된 대화상자" 오류도 낸다.

#### 해결 방법

- 검증 전에 **뷰포트를 크게**(예: 1400×1600) 잡아 모든 노드가 보이게 하고, **양성 대조군(허용되는 드롭)을 먼저 확인**해 좌표가 닿는지 입증한 뒤 거부 케이스를 본다.
- 거부 규칙은 마우스 위치에 의존하지 않게 `$('#menuTree').jstree(true).check('move_node', node, parent, 'last')`를 **직접 호출**해 결정적으로 검증한다(허용 4·거부 4 케이스를 이렇게 확인).
- 각 시나리오 끝에 **[취소]로 초안을 정리**해 다음 `goto`에서 대화상자가 뜨지 않게 하고, 대화상자 핸들러는 한 번만 등록한다.

**교훈**: "거부됨"을 주장하려면 같은 조건에서 "허용됨"이 성공하는 대조군이 먼저 있어야 한다. 이탈 경고 같은 보호 장치는 자동화에서 부작용(다음 단계 진행)을 낳을 수 있으므로 시나리오 사이에 상태를 명시적으로 정리한다.

---

### `@SpringBootTest(classes = ...)` 명시 시 중첩 `@TestConfiguration`이 조용히 무시됨

#### 오류 메시지

```
Wanted but not invoked:
mailSender.send(<any org.springframework.mail.SimpleMailMessage>);
Actually, there were zero interactions with this mock.
```

`PasswordResetConcurrencyIntegrationTest.concurrentRequestWithSameEmail_onlyOneMailSent`가 간헐 실패 (플레이키).

#### 원인

테스트 안에 메일 발송 executor를 동기(`SyncTaskExecutor`)로 교체하는 중첩 `@TestConfiguration`(`SyncMailExecutorConfig`)을 두었지만, `@SpringBootTest(classes = CmsTestApplication.class)`처럼 **`classes` 속성을 명시하면 중첩 `@TestConfiguration` 자동 감지가 비활성화**된다(자동 감지는 classes/locations 미지정일 때만 동작). 그 결과 테스트 빈은 등록되지 않고 Boot 자동 구성 `applicationTaskExecutor`(비동기)가 `PasswordResetService`에 주입돼, `verify(mailSender)` 시점과 백그라운드 발송이 경합했다.

로그의 스레드명으로 원인을 특정했다: 발송 성공 로그가 `[task-1]`(applicationTaskExecutor 기본 접두사)에서 찍혀 있어 동기 교체가 적용되지 않았음을 확인.

#### 해결 방법

중첩 `@TestConfiguration` 클래스를 `classes` 배열에 **명시적으로 함께 나열**한다.

```java
@SpringBootTest(classes = {
        CmsTestApplication.class,
        PasswordResetConcurrencyIntegrationTest.SyncMailExecutorConfig.class
})
```

`applicationTaskExecutor` 자동 구성은 `@ConditionalOnMissingBean(Executor.class)`라(Boot 3.5.16 기준), 테스트 Executor 빈이 등록되면 물러나서 컨텍스트에 executor가 하나만 남는다 — 빈 이름 충돌·모호성 걱정 없이 동기 executor가 주입된다.

검증: 테스트 실행 후 리포트 XML에서 발송 성공 로그의 스레드가 executor 스레드(`task-1`)가 아니라 호출자 스레드(`pool-N-thread-M`)인지 확인한다.

---

### KST 고정 Clock 빈과 테스트의 `LocalDateTime.now()` 혼용 — 로컬(KST)만 통과하고 CI(UTC)에서 실패

#### 오류 메시지

```
PasswordResetConcurrencyIntegrationTest > 같은 토큰 동시 제출 2건 중 정확히 1건만 성공한다 FAILED
org.opentest4j.AssertionFailedError: 같은 토큰 동시 제출은 정확히 1건만 성공해야 한다 ==> expected: <1> but was: <0>
```

로컬에서는 통과하는데 GitHub Actions(UTC 러너) CI에서만 실패.

#### 원인

`AppConfig`의 `Clock` 빈은 `Clock.system(ZoneId.of("Asia/Seoul"))`(KST 고정)이고, `PasswordResetService`는 토큰 만료 판정에 `LocalDateTime.now(clock)`(KST)를 쓴다. 그런데 테스트는 만료 시각을 **시스템 기본 타임존**의 `LocalDateTime.now().plusMinutes(30)`으로 생성했다.

- 로컬(KST 머신): 테스트 now = 서비스 clock now → 통과
- CI(UTC 러너): 테스트가 UTC 기준 naive 시각으로 저장(예: 17:02+30분) ↔ 서비스는 KST now(다음날 02:02)와 비교 → `expiryAt.isAfter(now)`가 거짓 → **발급 직후인데 만료 판정** → 두 스레드 모두 잠금 후 재검증에서 거부

진단 단서: CI 테스트 리포트(아티팩트)의 Hibernate SQL 로그에서 두 스레드 모두 `SELECT ... FOR UPDATE`까지 도달했지만 `UPDATE`문과 에러 로그가 전혀 없음 — 수정 없는 조용한 거부는 잠금 후 재검증(만료/불일치/무자격) 경로뿐이다.

#### 해결 방법

시간 비교 로직(만료 판정 등)을 검증하는 테스트에서 기준 시각을 만들 때는 반드시 **서비스와 같은 `Clock` 빈을 주입**받아 사용한다.

```java
@Autowired
Clock clock; // AppConfig의 KST 고정 Clock

Member member = createMember(sha256Hex(plainToken), LocalDateTime.now(clock).plusMinutes(30));
```

검증(CI 재현): `JAVA_TOOL_OPTIONS=-Duser.timezone=UTC ./gradlew test --tests "...PasswordResetConcurrencyIntegrationTest"` — 수정 전 동일 실패 재현, 수정 후 통과. (`JAVA_TOOL_OPTIONS`는 Gradle이 포크하는 테스트 JVM까지 전달된다)

단순 `createDate`/`updateDate`처럼 서비스가 시각 비교를 하지 않는 필드는 시스템 기본 `LocalDateTime.now()`여도 무방하다.

### 메뉴 URL이 `javascript:`로 저장되면 사이드바 렌더링 예외로 모든 관리자 페이지가 500이 된다 (2026-10-05, 메뉴 URL 저장 검증)

#### 오류 메시지

```
org.thymeleaf.exceptions.TemplateProcessingException: 'javascript:' is forbidden in this context.
Link expressions cannot contain inlined JavaScript code. (template: "admin/fragments/sidebar" - line 49, col 33)
```

#### 원인

메뉴 URL은 저장 시 길이(`@Size(max=255)`)만 검사했고, 사이드바는 `th:href="@{${menu.menuUrl}}"`로 그 값을 그대로 링크 표현식에 넣는다. Thymeleaf는 `javascript:`로 시작하는 링크 표현식을 **예외로 거부**하므로(XSS 방어 동작), 그런 메뉴가 하나라도 활성 상태로 저장되면 사이드바를 그리는 **모든 `/admin` 페이지가 500**이 된다 — 메뉴 관리 화면도 같은 사이드바를 쓰므로 화면에서 고칠 수도 없다. 가용성 문제이며, 실측(dev 앱에 직접 삽입)으로 확인했다. 그 밖의 값은 예외 없이 그대로 출력됐다: `//evil.example/x`·`https://evil.example/x`·`admin/rel`은 원문 그대로, `data:text/html,...`은 HTML 이스케이프만 된 채 href로 나갔다.

#### 해결 방법

1. 저장 검증: 생성·수정 DTO의 `menuUrl`에 `@SafeMenuUrl`(같은 출처 경로 `/...` 또는 외부 `http(s)://호스트...`만 허용, userinfo `@`·`//host`·역슬래시·공백·제어문자 거부). 규칙은 `com.cms.common.web.SafeUrls` 한 곳에 두고 통합 검색(`AdminSearchService`)도 참조한다. 빈 문자열은 서비스가 `null`(그룹 메뉴)로 정규화한다.
2. 렌더링 방어(이미 저장된 값 대비, 마이그레이션 없음): `SidebarMenuResponse.of`가 규칙을 통과하지 못한 URL을 `null`로 바꿔 담아 템플릿이 `#`을 그린다. 템플릿 3곳에서 각각 판정하지 않고 서버에서 걸러야 `javascript:` 500이 구조적으로 막힌다. 외부 http(s)는 `SidebarMenuResponse.isExternal()`로 판정해 `target="_blank" rel="noopener noreferrer"`로 연다.
3. 회귀 시험: `MenuUrlSidebarRenderingIntegrationTest`가 DB에 위험 값을 직접 넣고 `/admin`이 200이며 href가 `#`임을 확인한다.

주의: 외부 http(s) 메뉴는 `AdminFeature.forMenuUrl`(문자열 완전 일치)에 걸리지 않아 MANAGER에게는 항상 숨겨지고(ADMIN 전용), 통합 검색 결과에서도 제외된다(같은 출처 경로만 이동 대상).

### Quill 2 편집기 왕복에서 공백·빈 줄·끝 문단이 사라지거나 공개 화면이 줄바꿈되지 않는다 (2026-10-07, PLAN-html-editor.md 스파이크·실기 검증)

#### 증상

- 연속 공백·문단 앞 공백·탭이 들어간 본문을 편집기로 다시 열면 공백이 1칸으로 접히고, 그대로 저장하면 영구 유실된다.
- 편집기 출력(`getSemanticHTML()`)을 그대로 저장하면 공개 화면에서 긴 문장이 **단어 사이에서 줄바꿈되지 않는다**(`&nbsp;`만 있음).
- 빈 줄이 공개 화면에서 사라진다(`<p></p>`는 높이 0).
- 본문 끝의 빈 문단이 열고 저장할 때마다 하나씩 줄어든다.

#### 원인 (Quill 2.0.3 실측)

1. `clipboard.convert({html})`(HTML → Delta)은 일반 공백 연속을 하나로 접고, 블록 앞뒤 공백을 지우며, 탭을 공백으로 바꾼다. **U+00A0(`&nbsp;`)은 접지 않는다.**
2. `getSemanticHTML()`(Delta → HTML)은 **모든** 공백을 `&nbsp;`로 내보내고, 빈 줄을 `<p></p>`로 내보낸다.
3. `clipboard.convert()`는 서식 없는 마지막 개행 하나를 버린다 — `setContents()`가 이를 복원하지 않아 끝 빈 문단이 하나씩 줄어든다(Quill 자신의 초기 로딩은 `<p><br></p>`를 덧붙여 변환해 이를 피한다).
4. 덤: 붙여넣은 `<script>`·`<style>`의 **내용**은 기본 매처가 일반 텍스트로 넣는다(실행되지는 않음).
5. 테스트 함정: jsoup `Element.wholeText()`는 `<br>`을 `"\n"`으로 돌려줘 빈 문단을 두 줄로 센다 — 텍스트 비교에는 텍스트 노드만 모은다.

#### 해결 방법

- 저장 형식을 서버가 단일 원본으로 정한다: `HtmlContentSanitizer`가 블록마다 "연속 공백의 첫 칸만 일반 공백, 나머지와 블록 앞뒤는 `&nbsp;`, 탭·개행 문자는 공백 1칸"으로 정규화하고(멱등), 빈 블록에는 `<br>`을 보충한다. 이 형식은 Quill이 다시 읽어도 공백이 보존되고 브라우저가 단어 사이에서 줄바꿈할 수 있다.
- 편집기 로딩은 `quill.setContents(quill.clipboard.convert({ html: html + '<p><br></p>', text: '\n' }), 'silent')`.
- 붙여넣기 매처로 `SCRIPT`·`STYLE`을 빈 Delta로 만든다.
- 표시 CSS는 편집기(`.ql-editor`)와 같게 `white-space: pre-wrap` + 문단 여백 0.
- 실측 스파이크 절차와 결과는 `adversarial-review/plan/PLAN-html-editor.md` "구현·검증 결과" 참조.

### 비관리자(공개) Thymeleaf 페이지 컨트롤러의 예외가 HTML이 아니라 JSON으로 응답됨

#### 오류 메시지

```
비로그인 사용자가 접근하는 페이지 컨트롤러에서 예외가 나면 브라우저에
{"timestamp":"...","path":"/notices/abc","code":"INTERNAL_ERROR","message":"서버 오류가 발생했습니다."}
같은 JSON이 그대로 뿌려짐 (404/500 HTML 페이지가 아님)
```

#### 원인

`GlobalApiExceptionHandler`는 `@RestControllerAdvice`다. Spring의 `@ControllerAdvice`/`@RestControllerAdvice`는 기본적으로 **모든 컨트롤러**(`@RestController`뿐 아니라 `@Controller` 페이지 컨트롤러도 포함)에 적용된다 — `basePackages`나 `assignableTypes` 같은 selector를 지정하지 않으면 admin API 전용으로 설계한 전역 예외 처리기가 새로 추가한 공개 페이지 컨트롤러(`com.cms.publicweb`)의 예외까지 가로채 JSON으로 바꿔버린다. `@PathVariable Long id`처럼 Spring이 자동 타입 변환을 시도하는 파라미터는 변환 실패 시 `MethodArgumentTypeMismatchException`이 **컨트롤러 진입 전**에 발생하므로, 컨트롤러 안에서 `Optional`/try-catch로 방어해도 이 경로는 흡수되지 않는다.

#### 해결 방법

1. `@PathVariable`/`@RequestParam`을 `Long`/`Integer` 대신 `String`으로 받아 컨트롤러가 직접 파싱한다 — 파싱 실패를 404 등 원하는 응답으로 직접 제어할 수 있고, Spring이 타입 변환 예외를 던질 여지 자체가 없어진다.
2. 남는 예외(Service/DB 장애 등)를 위해 문제 되는 패키지에만 적용되는 별도 `@ControllerAdvice(basePackages = "...")`를 신설하고 `@Order(Ordered.HIGHEST_PRECEDENCE)`를 붙인다 — advice 빈은 대상 컨트롤러에 selector가 일치하는 빈들 중 `@Order`로 우선순위가 갈리므로, 범위를 좁힌 advice가 전역 advice보다 먼저 매칭된다. 전역 `GlobalApiExceptionHandler`는 selector가 다른 패키지 컨트롤러에는 애초에 적용 후보가 되지 않으므로 admin API 동작에는 영향이 없다.
3. 이 범위 한정 advice의 보장 범위는 **컨트롤러·Service 실행 중 예외**로 한정된다 — Thymeleaf 렌더링(뷰 반환 이후) 단계 예외는 `DispatcherServlet.doDispatch()`가 핸들러 실행만 try/catch로 감싸고 `render()`는 별도로 감싸지 않아 이 advice가 잡지 못하고 컨테이너 `/error` 경로로 전파된다. 신규 템플릿이 항상 유효한 모델로만 렌더링되도록 테스트로 보증해 이 경로가 실제로 트리거되지 않게 하는 것으로 보완한다.

참고: `com.cms.publicweb.notice.controller.PublicNoticeController`(파싱 안전성) + `com.cms.publicweb.support.PublicWebExceptionAdvice`(범위 한정 advice) 구현. 상세 설계 결정은 `adversarial-review/plan/PLAN-public-notice.md` 결정 3-1·3-2 참조.

### 핸들러가 아예 없는 경로(정적 리소스 미존재 등)가 404가 아니라 500으로 응답됨 (2026-07-30, 해결: 2026-08-06)

#### 오류 메시지

```
매핑되는 컨트롤러·정적 리소스가 전혀 없는 경로에 접근하면 404 대신
{"timestamp":"...","path":"/swagger-ui.html","code":"INTERNAL_ERROR","message":"서버 오류가 발생했습니다."}
같은 JSON 500이 응답됨
```

#### 원인

바로 위 항목("비관리자 페이지 컨트롤러의 예외가 JSON으로 응답됨")과 같은 근본 원인(`GlobalApiExceptionHandler`가 selector 없는 전역 `@RestControllerAdvice`)이지만, 이번엔 컨트롤러 예외가 아니라 **핸들러 자체가 없는 요청**이 대상이다. Spring MVC는 매핑되는 핸들러·정적 리소스를 못 찾으면 `NoResourceFoundException`(또는 유사 예외)을 던지는데, 이 예외도 `@ExceptionHandler(Exception.class)` catch-all에 그대로 잡혀 500으로 바뀐다. prod 프로파일에서 `springdoc.swagger-ui.enabled=false`·`springdoc.api-docs.enabled=false`로 springdoc 핸들러 자체를 껐을 때 `/swagger-ui.html`·`/v3/api-docs`에서 이 현상이 재현됨을 실측 확인했다(PLAN-prod-profile.md Docker 실기 검증, 2026-07-30). `GET /admin/logout`(POST 전용 설계)·`GET /favicon.ico`도 `PLAN-public-notice.md` 실기 검증 당시 같은 증상으로 이미 발견된 바 있다.

#### 해결 방법

`GlobalApiExceptionHandler`(selector 없는 전역 `@RestControllerAdvice`) 안에 `NoResourceFoundException`·`NoHandlerFoundException` 전용 `@ExceptionHandler`를 `Exception` catch-all보다 먼저(같은 클래스 내 구체 예외 우선 매칭 규칙) 추가했다. 신규 advice를 별도로 만들지 않은 이유는, 위 항목의 패키지 범위 한정 advice(`PublicWebExceptionAdvice`)는 `basePackages` selector가 있어 "컨트롤러가 아예 없는 요청"(handler type이 없거나 다른 패키지에 속함)에는 애초에 적용 후보가 되지 않기 때문이다 — selector가 없는 전역 advice에 추가하는 것만이 모든 미매핑 경로를 잡을 수 있다.

응답 형식은 경로로 분기한다 — `/admin/api/**`는 `Content-Type: application/json`을 명시한 `ApiErrorResponse` JSON 404(`RESOURCE_NOT_FOUND`), 그 외는 `response.sendError(404)` + `null` 반환으로 기존 `error/404.html`(또는 `/admin` 하위는 `error/admin/404.html`)을 그대로 재사용한다(`PublicNoticeController.attachment()`가 이미 쓰던 `sendError`+null 패턴 재사용 — `HttpEntityMethodProcessor`가 반환값 null이면 `requestHandled=true`로 처리하고 종료하므로 `ResponseEntity` 반환 타입에서도 안전하다). `/admin/api/**` 판정에는 `SecurityConfig`가 인가 규칙에 쓰는 것과 **동일한** `RequestMatcher` 인스턴스(`GlobalApiExceptionHandler.API_MATCHER`, `SecurityConfig`·`AdminSessionExpiredStrategy`가 정적 임포트로 재사용)를 쓴다 — raw 문자열 비교(`uri.startsWith(...)`)는 컨텍스트 경로·세미콜론 매트릭스 파라미터가 섞인 경로에서 Security의 판정과 어긋날 수 있다(`/admin/api;v=1/foo`처럼 `PathPattern`은 매칭하지만 문자열 비교는 실패하는 경우가 실측으로 확인됨).

같은 리뷰 과정에서 `CustomErrorController`의 `requestURI.startsWith("/admin")` 분기도 함께 고쳤다 — 이 raw 문자열 비교는 `/administrator/missing`·`/admin-api/missing` 같은 비-admin 경로를 관리자 404로 오분류했다. `request.getContextPath()`를 제거한 뒤 `PathPattern.parse("/admin/**")`+`PathContainer.parsePath()`로 판정하도록 교체했다 — 이 컨트롤러는 컨테이너 ERROR 디스패치(`/error`) 시점에 실행되므로 `RequestMatcher.matches(HttpServletRequest)`를 쓸 수 없다(그 시점의 `request.getRequestURI()`는 원 경로가 아니라 포워드 대상인 `/error` 자체를 가리킨다 — 원 경로는 `jakarta.servlet.error.request_uri` 속성 문자열로만 존재한다). `PathPattern`을 문자열에 직접 적용하는 이 방식이 컨텍스트 경로·매트릭스 파라미터 양쪽을 실측으로 정확히 처리함을 확인했다(`/admin/**` 패턴 하나로 `/admin`(루트)·`/admin;v=1/missing` 전부 매칭, `/administrator/missing`은 불일치).

**검증**: `spring.mvc.throw-exception-if-no-handler-found`는 Spring Boot 3.5.16에 존재하지 않는 프로퍼티다(javap로 `WebMvcProperties`에 대응 필드 없음 확인) — `DispatcherServlet`(Spring Framework 6.2.19)의 `throwExceptionIfNoHandlerFound` 기본값이 이미 `true`이므로(생성자 바이트코드 `iconst_1` 확인) `spring.web.resources.add-mappings=false` 단독으로 실제 `NoHandlerFoundException` 디스패치를 재현할 수 있다(`NoHandlerFoundDispatchTest`). 관련 코드: `GlobalApiExceptionHandler.handleNoHandlerFound()`, `CustomErrorController.isAdminPath()`. 상세 설계 결정·적대적 리뷰 4라운드 기록은 `adversarial-review/plan/PLAN-not-found-handling.md` 참조.

### 일반적인 클라이언트 입력 오류(경로 변수 타입 불일치·미지원 메서드/미디어타입/Accept)가 500으로 오분류됨 (감사 M-03, 2026-09-26)

#### 오류 메시지

```
GET /admin/api/menus/abc (경로 변수 id는 Long) 요청 시
{"timestamp":"...","path":"/admin/api/menus/abc","code":"INTERNAL_ERROR","message":"서버 오류가 발생했습니다."}
같은 JSON 500이 응답됨 (405/415/406 상황도 동일하게 500으로 떨어짐)
```

#### 원인

바로 위 항목("핸들러가 아예 없는 경로가 404가 아니라 500으로 응답됨")과 같은 근본 패턴이 반복됐다 — `GlobalApiExceptionHandler`의 `Exception` catch-all이 `MethodArgumentTypeMismatchException`(경로 변수/쿼리 파라미터 타입 불일치)·`HttpRequestMethodNotSupportedException`(미지원 HTTP 메서드)·`HttpMediaTypeNotSupportedException`(미지원 요청 Content-Type)까지 전부 잡아 정상적인 클라이언트 입력 오류를 서버 오류로 바꿔버렸다. 계획 리뷰(codex CLI) 1라운드에서 네 번째 예외인 `HttpMediaTypeNotAcceptableException`(응답 형식/Accept 협상 실패)도 원래 계획의 세 handler에 빠져 있어 같은 catch-all로 새는 구멍이 추가로 발견됐다 — `HttpMediaTypeNotSupportedException`(요청 Content-Type 문제)과는 서로 다른 예외라는 점이 계획 단계에서는 간과됐다.

부수적으로 발견된 문제 2건: (1) 신규 handler를 추가해도 `@RestControllerAdvice`만으로는 `Accept: text/html` 요청에 JSON 응답이 보장되지 않는다 — 기존 handler 대부분이 응답 `Content-Type`을 명시하지 않았다. (2) 기존 `BindException` 처리(`buildValidationMessage()`)가 `FieldError.getDefaultMessage()`를 그대로 응답해, 타입 변환 실패(예: 열거형 필드에 정의되지 않은 값)로 생기는 Spring 기본 메시지에 입력값 원문이 그대로 반영되는 실제 경로가 있었다(`GET /admin/api/members?userType=FAKE_TOKEN_MARKER` 등).

#### 해결 방법

`GlobalApiExceptionHandler`에 4개의 좁은 `@ExceptionHandler`(400/405/415/406)를 `Exception` catch-all보다 먼저 추가했다. `MethodArgumentTypeMismatchException`은 `e.getName()`(파라미터명)만 메시지에 담고 잘못 입력된 값 원문은 재출력하지 않는다. `HttpRequestMethodNotSupportedException`은 `e.getSupportedHttpMethods()`로 실제 지원 메서드 집합을 `Allow` 헤더에 구성한다(`ResponseEntity.BodyBuilder.allow(HttpMethod...)`는 가변 인자라 `Set<HttpMethod>`를 그대로 넘기면 컴파일 오류 — `toArray(new HttpMethod[0])`로 변환해야 한다).

모든 오류 응답의 JSON Content-Type 보장은 `jsonError(status, path, code, message)` 공통 조립 메서드로 중앙화했다 — 기존 12개 handler 전부가 이 메서드를 거치도록 리팩터링해 개별 handler에서 `.contentType(...)` 누락 여지를 없앴다. `@ExceptionHandler(produces = "application/json")`로 handler 선택 자체를 제한하는 방식은 `Accept: text/html`에서 handler가 아예 선택되지 않는 별도 문제를 만들 수 있어 채택하지 않았다(계획 리뷰 2라운드에서 확인).

`buildValidationMessage()`는 `FieldError.isBindingFailure()`로 타입 변환 실패와 일반 Bean Validation 실패를 구분한다 — 문구·언어에 의존하지 않는 신뢰성 있는 판별 수단이며, `@Valid @ModelAttribute` 바인딩 실패(`MethodArgumentNotValidException`, `BindException`의 하위 타입)도 같은 공통 함수를 호출하므로 두 경로 모두 함께 보호된다. 타입 변환 실패로 판정되면 고정된 안전한 문구("입력값 형식이 올바르지 않습니다.")로 대체하고, 일반 Bean Validation 문구는 그대로 유지한다.

catch-all의 진단 로그는 `request.getMethod()`·`HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE`(라우트 패턴, 없으면 고정 `"unmatched"`)·`e.getClass().getName()`·`StackTraceElement[]` 상위 10개 프레임만 남긴다. 예외 인스턴스를 SLF4J 로거의 마지막 인자(Throwable)로 직접 넘기지 않은 것은, 그렇게 하면 로거가 `message`/`cause` 체인까지 자동 출력하기 때문이다 — 메일 본문·재설정 토큰을 담은 예외가 이 catch-all로 흘러올 수 있어 의도적으로 피했다. raw URI/query/body/header/cookie도 로그에 넣지 않는다.

**검증**: `GlobalApiExceptionHandlerTest`(순수 단위, ERROR 이벤트 정확히 1개·민감정보 미노출·Allow 헤더 구성·타입 변환 메시지 대체 검증)·`ApiErrorContractIntegrationTest`(실제 `SecurityConfig` 포함 400/405/406/415/500 요청 행렬, `Accept: text/html`에도 JSON 유지 회귀)·`MenuControllerTest`/`AdminMemberControllerTest`의 실제 프로덕션 엔드포인트 신규 케이스(경로 변수 타입 불일치, 검색 열거형 필드에 입력 표식을 담은 값) 전부 통과. `SPRING_PROFILES_ACTIVE=dev ./gradlew test` 전체 통과(신규 순증). 관련 코드: `GlobalApiExceptionHandler`. 상세 설계 결정·적대적 리뷰 2라운드 기록은 `adversarial-review/remediation-plan.md` "PR 3" 섹션 참조.

### Spring Data JPA 리포지토리를 `Mockito.spy()`로 감싸면 `UnfinishedStubbingException`이 난다 (2026-08-11)

#### 오류 메시지

```
java.lang.IllegalStateException
	Caused by: org.mockito.exceptions.misusing.UnfinishedStubbingException
	at (doAnswer(...).when(repoSpy).someMethod(...) 호출 지점)
```

#### 원인

Spring Data JPA가 리포지토리 인터페이스(`MemberRepository` 등)의 실제 구현체로 런타임에 생성하는 것은 일반 POJO가 아니라 동적 프록시다. `Mockito.spy(realInstance)`는 해당 인스턴스의 런타임 클래스를 서브클래싱(바이트버디)해 스파이를 만드는데, Spring Data가 생성한 프록시 클래스를 다시 서브클래싱하는 과정이 Mockito의 스터빙 상태 추적과 충돌해 `doAnswer(...).when(spy).method(matchers)` 형태의 스터빙 중에 `UnfinishedStubbingException`이 발생한다. 순수 POJO나 일반 `@Component` 구현체(예: `LocalDiskFileStorage`)를 스파이할 때는 이 문제가 재현되지 않는다 — Spring Data 리포지토리 인터페이스에 한정된 증상이다.

`ProfileImageMigrationRunnerIntegrationTest`의 동시성 보조 검증 테스트(`run_concurrentRunners_migratesExactlyOnce`)에서, `MemberRepository`의 특정 메서드 호출만 계측(barrier 동기화 + 실제 위임 호출 성공/예외 기록)하기 위해 `Mockito.spy(memberRepository)`를 시도하다가 실측으로 재현됐다(적대적 리뷰 3·4라운드에서 "Spring Data 동적 프록시에 대한 `callRealMethod()` 위임이 문서화된 계약이 아니다"라고 지적했던 우려가 실제 오류로 나타난 사례).

#### 해결 방법

`spy()` 대신 순수 `mock(MemberRepository.class)`을 만들고, 계측이 필요한 메서드는 `doAnswer` 안에서 **원본 리포지토리 빈(`@Autowired`로 별도 보관한 참조)을 명시적으로 호출**하도록 전부 위임한다. 계측 대상(mock)과 실제 위임 대상(원본 빈)을 프록시 서브클래싱 없이 완전히 분리하면 문제가 사라진다. 반면 일반 구체 클래스(`FileStorage`의 `LocalDiskFileStorage` 구현체 등)는 `Mockito.spy()` + `invocation.callRealMethod()`가 표준적으로 안전하다.

**검증**: 위 방식으로 전환 후 `ProfileImageMigrationRunnerIntegrationTest` 4개 테스트 전부 통과(`./gradlew test --tests`), 락이 실제로 두 동시 실행 중 하나만 이관을 완료하고 다른 하나는 스킵함을 로그로 확인. 관련 코드: `ProfileImageMigrationRunnerIntegrationTest.run_concurrentRunners_migratesExactlyOnce()`. 상세 설계 결정·적대적 리뷰 5라운드 기록은 `adversarial-review/plan/PLAN-profile-image-storage.md` "후속 작업 계획" 섹션 참조.

### `@WebMvcTest` 슬라이스에서 레이트리밋 버킷이 테스트 메서드 간에 공유돼 실행 순서에 따라 실패한다 (2026-08-12)

#### 오류 메시지

```
java.lang.AssertionError
  Expected: 200 OK
  Actual:   429 TOO_MANY_REQUESTS
```
(첫 요청부터 429가 나오거나, 반대로 소진돼야 할 요청이 계속 200으로 통과하는 등 테스트 실행 순서에 따라 증상이 달라짐)

#### 원인

`TokenBucketRateLimiter`(내부 Caffeine 캐시)는 `@WebMvcTest` 슬라이스 컨텍스트에서 싱글턴 Bean이고, Spring TestContext 프레임워크는 같은 테스트 클래스의 모든 `@Test` 메서드가 이 컨텍스트를 공유하게 한다. `MockMvc`가 기본으로 쓰는 원격 주소(`127.0.0.1`)를 그대로 두면, 같은 규칙을 건드리는 여러 테스트 메서드가 사실상 같은 버킷을 나눠 쓰게 되어 실행 순서(JUnit 5는 기본적으로 결정적 순서를 보장하지 않음)에 따라 테스트가 통과하거나 실패한다.

#### 해결 방법

`MockHttpServletRequest.setRemoteAddr(ip)`를 적용하는 `RequestPostProcessor`를 만들어 **테스트 메서드마다 서로 다른 IP**를 부여해 버킷을 격리한다.

```java
private static RequestPostProcessor from(String ip) {
    return request -> { request.setRemoteAddr(ip); return request; };
}
// ...
mockMvc.perform(get("/notices").with(from("10.10.10.1"))).andExpect(status().isOk());
```

**검증**: `RateLimitFilterTest`·`RateLimitResponseTest`·`PasswordResetControllerTest`의 레이트리밋 관련 테스트에 서로 다른 IP를 부여한 뒤 실행 순서를 바꿔도(`--tests` 단독 실행, 클래스 전체 실행 모두) 안정적으로 통과함을 확인. 관련 코드: `com.cms.config.RateLimitFilterTest`. 상세 설계는 `adversarial-review/plan/PLAN-public-endpoint-rate-limit.md` 참조.

### `build.gradle`의 전역 `CMS_RATE_LIMIT_ENABLED=false`가 레이트리밋을 검증하는 슬라이스 테스트에도 적용돼 필터가 항상 통과만 한다 (2026-08-12)

#### 오류 메시지

증상은 "예외 없음, 그러나 기대한 429가 절대 발생하지 않고 항상 200" — 별도 오류 메시지 없이 조용히 실패(assertion만 실패).

#### 원인

`build.gradle`의 `test` 태스크는 같은 IP로 반복 요청하는 기존 MockMvc 테스트 수백 개의 429 회귀를 막기 위해 `environment 'CMS_RATE_LIMIT_ENABLED', 'false'`를 전역 주입한다(PLAN-public-endpoint-rate-limit.md 결정). OS 환경변수는 Spring Boot 프로퍼티 우선순위상 `application.yml`보다 높으므로, 레이트리밋 자체를 검증하려는 슬라이스 테스트에서도 이 값이 그대로 적용돼 `cms.rate-limit.enabled`가 `false`로 바인딩되고, `RateLimitFilter`는 항상 `chain.doFilter()`만 호출한다.

#### 해결 방법

레이트리밋 동작을 실제로 검증하는 테스트 클래스에 `@TestPropertySource(properties = "cms.rate-limit.enabled=true")`를 명시해 전역 환경변수를 오버라이드한다. IDE에서 개별 테스트를 실행하면 이 Gradle 환경변수 자체가 적용되지 않아 `application.yml` 기본값(`enabled: true`)으로 동작하는 차이가 있다는 점도 함께 유의한다 — 반대로 레이트리밋과 무관한 기존 테스트를 IDE에서 개별 실행하면 예상치 못한 429를 만날 수 있다.

**검증**: `PasswordResetControllerTest`에 `@TestPropertySource`를 추가한 뒤 CSRF-레이트리밋 순서 검증 테스트(운영 설정 `capacity=5` 그대로 사용)가 안정적으로 통과함을 확인. 관련 코드: `com.cms.admin.member.controller.PasswordResetControllerTest`.

### MockMvc로 값 없는 쿼리(`?rateLimited`)를 보내면 `@RequestParam`이 null이라 화면 안내 분기를 타지 않는다 — 실제 Tomcat은 빈 문자열 (2026-11-20, 이슈 #288)

#### 오류 메시지

```
java.lang.AssertionError: Model attribute 'error' expected:<로그인 시도가 너무 많습니다. 잠시 후 다시 시도해 주세요.> but was:<null>
```

`mockMvc.perform(get("/admin/login?rateLimited"))`로 로그인 화면 안내(`AdminMainController.login`의 `@RequestParam(required = false) String rateLimited` → `!= null`)를 단언했는데 모델에 문구가 없었다. 같은 컨트롤러·같은 방식인 `?passkeyError`는 실제 브라우저 시험(`PasskeyBrowserTest`)에서 잘 동작한다.

#### 원인

spring-test 7.0.9의 `AbstractMockHttpServletRequestBuilder`는 URL 쿼리를 `UriComponentsBuilder.fromUri(...).build().getQueryParams()`로 나누는데, 값 없는 쿼리 `rateLimited`의 값은 **null**이다. `lambda$addRequestParams$1`은 값이 null이면 디코딩만 건너뛰고 null 그대로 `MockHttpServletRequest.addParameter(name, String[])`에 넣는다(javap로 바이트코드 확인 — 캐시에 소스 jar가 없다). 그래서 `getParameter("rateLimited")`가 null이고 `@RequestParam`도 null이 된다. 실제 Tomcat 11은 같은 쿼리를 **빈 문자열 `""`**로 넘긴다(dev 서버 실기에서 `?rateLimited` 이동 후 안내가 그려짐을 확인). 즉 시험 도구와 컨테이너의 차이이고 컨트롤러 버그가 아니다.

#### 해결 방법

MockMvc 시험은 컨테이너와 같은 값을 명시해 보낸다: `get("/admin/login").param("rateLimited", "")`. 값 없는 쿼리 표지를 쓰는 화면(`?passkeyError`·`?passkeyExpired`·`?totpExpired`·`?rateLimited` 등)을 MockMvc로 시험할 때 같은 함정이 있다. 쿼리 그대로의 실제 동작은 실서버(Playwright·`RANDOM_PORT`) 시험이나 실기로 확인한다.

**검증**: `PasswordLoginRateLimitIntegrationTest.burstThenRefill`이 `.param("rateLimited", "")`로 통과, 실기(Playwright MCP)에서 `POST /admin/login` 한도 초과 → `Location: http://localhost:8080/admin/login?rateLimited` → 안내 문구 표시. 상세는 `adversarial-review/plan/PLAN-login-rate-limit-notice.md` "이슈".

### 메뉴 일반 수정과 비활성화가 같은 행에서 겹치면 방금 커밋된 비활성화가 되돌아간다 (감사 M-04, 2026-09-27)

#### 오류 메시지

```
스레드 A: PATCH /admin/api/menus/1 {"menuName": "새 이름"} (useYn 미포함)
스레드 B: PATCH /admin/api/menus/1 {"useYn": false} (비활성화)
A 조회 → B 비활성화 커밋(useYn=false) → A가 낡은 useYn=true를 그대로 재반영해 커밋
→ 최종 useYn=true (B의 비활성화가 유실됨, lost update)
```

별도 오류·예외 없이 조용히 실패(assertion만 실패) — 독립 검증이 실제 MariaDB 서비스 경합으로 재현해 확정했다.

#### 원인

`MenuService.updateMenu()`가 `useYn=false`(비활성화) 요청일 때만 `menuRepository.findByIdForUpdate()`(`PESSIMISTIC_WRITE`)를 쓰고, 그 외 일반 수정(이름·URL 등, `useYn` 필드를 생략/null로 보낸 요청)은 잠금 없는 `findById()`를 썼다. 같은 서비스의 한 메서드가 분기에 따라 잠금 유무를 달리한 것 — 위 Top5(2026-09-05)의 `AdminMemberService.updateMyInfo` 행 잠금 누락(감사 H-02)과 같은 결함군이 메뉴 도메인에서도 발견된 것이다.

#### 해결 방법

`updateMenu()`의 `deactivationRequested` 조건부 조회 분기를 제거하고, 어떤 수정이든 최초 조회부터 `findByIdForUpdate()`를 쓰도록 통일했다(`deactivateMenu()`와 동일한 잠금). null 필드는 잠금 획득 후 읽은 최신 값을 그대로 유지한다.

**범위 밖으로 남은 잔여 위험(Out of Scope, 계획 리뷰에서 확인)**: Thymeleaf 화면(`templates/admin/menu/manage.html`의 `buildPayload()`)은 어떤 필드를 편집했는지와 무관하게 매 PATCH 요청에 `useYn: menuUseYnInput.checked`(화면에 로드된 시점의 체크박스 상태)를 항상 포함한다. 따라서 "A가 메뉴를 화면에 로드(활성 상태) → B가 비활성화 커밋 → A가 이름만 편집해 저장"하는 실제 UI 순서에서는, A의 요청에 여전히 명시적 `useYn=true`가 실려 있어 이번 수정 이후에도 서버가 이를 "의도된 재활성화"로 처리해 비활성화가 되돌아갈 수 있다. 이는 고전적인 stale-form 전체 재전송 문제이며, 서버는 "명시적으로 보낸 true"와 "우연히 오래된 화면 값인 true"를 구분할 방법이 없어 행 잠금만으로는 해결할 수 없다(무시 처리하면 정상 재활성화 계약이 깨진다). 근본 해결(변경 필드만 전송하는 UI 개편, 또는 optimistic lock 버전 컬럼 도입)은 별도 후속 과제다.

**당시 검증(2026-09-27 이력)**: `MenuServiceTest`의 잠금 호출, MariaDB 잠금 실증 및 barrier 동시 제출, 화면 골든 패스를 확인했다. 당시 전체 테스트/화면 검증 수치·결과는 `adversarial-review/remediation-plan.md` "PR 4 실행 기록"에 남긴다. **barrier는 두 순서를 각각 보장하지 않으므로 결정적 A-first/B-first 검증과 동등하다는 주장은 철회한다.**

**PR4-T1 보완(2026-09-28)**: `MenuConcurrencyIntegrationTest`는 실제 서비스의 최초 `findByIdForUpdate()` 호출에 테스트 전용 advice를 붙여 A-first/B-first를 각각 고정한다(제품 latch 없음). 두 connection ID에 대한 `INNODB_LOCK_WAITS`와 대기 중인 `SELECT FOR UPDATE`를 관측한 뒤 선행 작업을 해제하고, 후행 조회의 최신 값·두 commit·최종 `useYn=false` 및 이름 변경을 확인한다. 보조 timeout 시험은 `PessimisticLockingFailureException`과 MariaDB 1205를 함께 단언해 deadlock/기타 오류를 성공으로 흡수하지 않는다. 실패 경로도 latch 해제·worker 종료 대기·Future 예외 전파·advice 제거·fixture 삭제를 거친다. 부모/자식 시험은 기존 불변식 검증이며 모든 순서를 강제하는 시험으로 표현하지 않는다. 제품의 stale-form 제외 범위는 그대로다.

### `AdminActionLogAspect`와 `@Transactional` 어드바이저의 순서 미지정으로 감사 SUCCESS가 커밋 전에 먼저 커밋될 수 있었음

#### 오류 메시지

```
별도 예외 없이 조용히 발생 — 통합 테스트로 실 MariaDB 경합을 재현해서만 드러남
(@Order 제거 후 재현: "expected: FAIL but was: SUCCESS")
```

#### 원인

`AdminActionLogAspect`(성공 시 `@AfterReturning`, 실패 시 `@AfterThrowing`)가 `@Aspect` 순서를 지정하지 않아 기본값 `Ordered.LOWEST_PRECEDENCE`를 가졌고, `@Transactional`의 프록시 어드바이저(`BeanFactoryTransactionAttributeSourceAdvisor`)도 기본값이 동일한 `Ordered.LOWEST_PRECEDENCE`였다 — 두 어드바이저가 동률이면 어느 쪽이 상대를 감싸는지가 Spring 내부 구현(등록 순서 등)에 의존하는 비결정적 상태가 된다. 감사 Aspect가 트랜잭션 어드바이저보다 안쪽에 위치하면, 대상 메서드가 정상 반환되는 즉시(원 트랜잭션이 아직 커밋되지 않은 시점에) `@AfterReturning`이 실행돼 `AdminActionLogService.log()`(REQUIRES_NEW)가 SUCCESS를 별도 트랜잭션으로 먼저 커밋해버린다. 이후 원 트랜잭션이 커밋 단계에서 실패해도 이미 커밋된 SUCCESS 로그는 되돌릴 수 없다(외부 기술 감사 H-03·M-01).

#### 해결 방법

`AdminActionLogAspect` 클래스에 `@Order(Ordered.LOWEST_PRECEDENCE - 1)`을 명시해 `@Transactional` 어드바이저보다 확실히 바깥(먼저 진입, 나중에 반환)에 위치시켰다. 이 순서에서는 대상 메서드의 반환값이 아니라 커밋까지 포함한 전체 프록시 체인의 결과가 `@AfterReturning`/`@AfterThrowing`의 관측 대상이 되므로, 커밋 실패가 `TransactionInterceptor`의 예외로 전파되어 자동으로 `@AfterThrowing`(FAIL 기록)으로 전환된다.

**보장 범위(중요)**: 이 순서 고정은 `@AdminActionLogged`가 붙은 메서드가 해당 요청의 **최상위 트랜잭션 진입점**일 때만 유효하다 — 이미 열려 있는 다른 `@Transactional` 메서드 안에서 참여 호출(`REQUIRED`)되면, 그 메서드의 반환은 물리 커밋과 무관해져 이 보장이 깨질 수 있다(업무 행은 롤백되지만 SUCCESS 감사 행은 남는 알려진 한계). 오늘 기준 감사 대상 4개 서비스(`AdminMemberService`·`MenuService`·`NoticeService`·`NoticeAttachmentService`)의 11개 메서드 전부가 Controller에서 직접 호출되는 최상위 진입점임을 확인했다 — 향후 이 전제가 깨지면 재검토가 필요하다.

**검증(2026-09-28)**: `AdminActionLogCommitOrderIntegrationTest`(Testcontainers 실 MariaDB)가 `TransactionSynchronizationManager.registerSynchronization`의 `beforeCommit()`에서 예외를 던져 "커밋 직전 실패"를 주입 — 정상 커밋 시 SUCCESS 1건, 커밋 직전 실패 시 FAIL 1건(SUCCESS 0건)·업무 행 롤백을 확인했다. `@Order`를 일시적으로 제거해 재실행하면 실제로 `expected: FAIL but was: SUCCESS`로 실패함을 관측해 회귀를 재현한 뒤 복원했다. 참여 트랜잭션 시나리오(외부 `TransactionTemplate` 안에서 호출 후 외부 트랜잭션 실패)는 별도 "알려진 한계 재현 테스트"로 "업무 행 롤백 + SUCCESS 감사 행 잔존"을 고정 기록만 한다(해결 아님). 상세 설계·리뷰 이력은 `adversarial-review/plan/PLAN-audit-log-integrity.md` 참조.

### 감사 로그·방문 로그·로그인 실패 카운트·비밀번호 재설정 4곳이 각자 `X-Forwarded-For`/`X-Real-IP` 헤더를 신뢰해 IP 위조·파싱 예외에 노출돼 있었음

#### 오류 메시지

```
admin_action_log·visit_log의 requestIp가 클라이언트가 보낸 헤더 값 그대로 저장됨(위조 가능)
X-FORWARDED-FOR: , 헤더를 보내면 ArrayIndexOutOfBoundsException 발생:
  - LockingAuthenticationFailureHandler: 예외가 try-catch에 잡혀 로그인 실패 카운트 기록 자체가 건너뛰어짐
    (5회 연속 실패 시 자동 잠금 방어를 매 요청마다 무력화 가능)
  - PasswordResetController: try-catch 없이 예외가 그대로 전파돼 500 반환
    ("이메일 존재 여부와 무관하게 항상 200"이라는 계정 열거 방지 계약 위반)
```

#### 원인

`AdminActionLogAspect.getClientIp()`·`VisitLoggingAuthenticationSuccessHandler.extractClientIp()`·`LockingAuthenticationFailureHandler.extractClientIp()`·`PasswordResetController.extractClientIp()` 4곳이 완전히 동일한 로직(`X-FORWARDED-FOR` 마지막 홉 → `X-Real-IP` → `RemoteAddr` 순으로 신뢰)을 각자 복제하고 있었다. 이 프로젝트에는 실제 리버스 프록시가 없어(Gate H NOT RUN) 이 헤더들은 클라이언트가 임의로 조작할 수 있다(외부 기술 감사 H-03). 최초 조사에서는 2곳(`AdminActionLogAspect`·`VisitLoggingAuthenticationSuccessHandler`)만 확인됐으나, 계획 적대적 리뷰에서 `LockingAuthenticationFailureHandler`가 **같은 `admin_action_log` 테이블**에 `ACCOUNT_AUTO_LOCK` 항목으로 IP를 기록한다는 사실과, `PasswordResetController`도 동일 로직을 복제하고 있다는 사실이 추가로 드러났다.

또한 `",".split(",")`가 빈 배열을 반환해 `ips[ips.length - 1]`이 예외를 던지는 파싱 버그가 두 곳(`LockingAuthenticationFailureHandler`·`PasswordResetController`)에서 각각 실질적 보안·가용성 결함으로 이어졌다.

#### 해결 방법

`com.cms.common.web.ClientIpResolver`(정적 유틸, `EmailNormalizer`와 동일한 프로젝트 관례)를 신설해 4곳 모두 `request.getRemoteAddr()`만 신뢰하도록 통일했다(레이트리밋(`com.cms.config.ratelimit`)과 동일 정책) — 헤더는 전혀 읽지 않으므로 위조·파싱 예외 가능성 자체가 사라진다. 45자(컬럼 길이) 초과 시 절단하는 방어도 이 유틸 한 곳에만 구현해 4곳에 자동 적용한다. `resolve(null)`·`getRemoteAddr()`가 `null`인 경우도 예외 없이 `null`을 반환하도록 계약을 명시해, 비HTTP 호출 등 요청 컨텍스트가 없는 기존 시나리오(감사 저장 자체는 계속됨)를 회귀시키지 않는다.

**검증**: `ClientIpResolverTest`(단위)로 헤더 무시·null 계약·길이 절단을 확인. `LockingAuthenticationFailureHandlerTest`·`PasswordResetControllerTest`·`VisitLoggingAuthenticationSuccessHandlerTest`에 조작된 `X-Forwarded-For: ,` 헤더로도 각각 로그인 실패 카운트가 정상 기록되고(회귀 확인) 200이 정상 반환됨을 확인하는 회귀 테스트 추가. 실제 리버스 프록시가 도입되면 이 4곳(과 별개로 이미 `getRemoteAddr()`를 직접 쓰는 레이트리밋)의 IP 해석 전체를 함께 재검토해야 한다. 상세 설계·리뷰 이력은 `adversarial-review/plan/PLAN-audit-log-integrity.md` 참조.

### OSIV(기본값 true)가 서비스 트랜잭션 종료 후에도 요청이 끝날 때까지 DB 커넥션을 붙잡는다 (2026-09-29, 공개 첨부 스트리밍 전환)

```text
공개 첨부 다운로드를 스트리밍으로 바꾸면 전송 중에는 DB 커넥션이 필요 없다고 가정했다.
실제 웹 요청에서 서비스 @Transactional 메서드가 끝난 뒤 컨트롤러가 대기하는 동안 Hikari 상태를 재보니:
  [SPIKE] 요청 진행 중 Hikari activeConnections=1, idle=9, total=10   (open-in-view 기본값)
  [SPIKE] 요청 진행 중 Hikari activeConnections=0, idle=10, total=10  (SPRING_JPA_OPEN_IN_VIEW=false)
```

#### 원인

`spring.jpa.open-in-view`를 설정하지 않으면 Boot 기본값이 true라 `OpenEntityManagerInViewInterceptor`가 요청 시작부터 끝까지 EntityManager를 열어 두고, 그 사이 트랜잭션이 끝나도 JDBC 연결이 요청이 끝날 때까지 유지된다. 서비스 빈을 직접 호출하는 테스트는 이 인터셉터를 통과하지 않으므로 이 조건을 재현하지 못한다(응답 전송이 긴 요청이 풀을 점유하는 문제는 `byte[]` 시절에도 이미 있었다).

#### 해결 방법

`application.yml` 공통에 `spring.jpa.open-in-view: false`를 추가했다. 엔티티에 연관관계 매핑이 없어 지연 로딩 의존이 없음을 확인했고, 전체 테스트 813개와 관리자 화면 실기 검증으로 회귀가 없음을 확인했다. `PublicAttachmentStreamingServerTest`의 "전송 진행 중 활성 커넥션 0" 테스트가 실제 웹 요청(latch로 전송 중 대기)으로 회귀를 막는다 — 변이 실험(OSIV 재활성)으로 이 테스트가 `expected: 0 but was: 1`로 실패함을 확인했다.

**교훈**: 트랜잭션 경계와 커넥션 점유 범위는 다르다. "서비스 메서드가 끝나면 커넥션이 반환된다"는 전제는 OSIV 설정에 따라 성립하지 않으며, 서비스 빈 직접 호출 테스트로는 증명할 수 없다.

---

### 컨트롤러가 응답 전송 중 IOException을 삼키면 Tomcat이 연결을 끊지 않아 클라이언트가 무한정 대기한다 (2026-09-29, 공개 첨부 스트리밍 전환)

```text
Content-Length 100000을 선언하고 40000바이트만 보낸 뒤 서버 쪽 읽기가 실패한 상황.
컨트롤러가 IOException을 catch하고 정상 반환하게 바꾸자(변이 실험):
  클라이언트: 남은 60000바이트를 계속 기다림(10초 제한 시간 초과)
  전송 전 오류 케이스: 500이어야 하는데 200 반환
예외를 그대로 던지면(원래 구현): 연결이 끊기고 클라이언트가 잘린 응답을 감지함.
```

#### 원인

소켓 자체는 정상이라, 서블릿 컨테이너 입장에서는 핸들러가 정상 종료한 요청이다. 선언된 Content-Length보다 짧게 끝나도 Tomcat이 연결을 닫지 않는다(코드 리뷰에서 지적된 `IdentityOutputFilter.end()`의 동작을 실서버 테스트로 실증). 또한 미커밋 상태여도 `Content-Length`·`getOutputStream()` 선택 상태가 남아 있어 그대로 HTML 오류 뷰를 렌더링할 수 없다.

#### 해결 방법

응답 상태를 3구간으로 나눠 처리한다: (1) 헤더·출력 스트림에 손대기 전에 첫 청크를 먼저 읽어 실패 시 기존 HTML 500, (2) 미커밋이지만 오염된 구간은 `response.reset()` 후 재던짐, (3) 커밋 후에는 `PublicWebExceptionAdvice`가 뷰를 렌더링하지 않고 예외를 재던져 컨테이너가 연결을 중단하게 한다. 복사 버퍼(4KB)는 컨테이너 출력 버퍼(Tomcat 8KB)보다 작게 유지해 "첫 청크 직후 미커밋"이 컨테이너와 무관하게 성립하게 한다.

**검증**: `PublicAttachmentStreamingServerTest`(실제 Tomcat)가 세 구간을 각각 검증한다(HTML 500·`Content-Length` 미잔존·보안 헤더 복원 / 커밋 후 연결 종료·HTML 미혼입·이후 요청 정상). 변이 실험(컨트롤러가 예외를 삼킴)에서 2건이 실패함을 확인했다.

**교훈**: 응답이 커밋된 뒤의 실패는 "삼켜서 정상 종료"가 아니라 "예외를 컨테이너까지 전파"해야 연결이 끊긴다. MockMvc는 서블릿 컨테이너의 커밋·연결 종료를 재현하지 못하므로 실서버 테스트가 필요하다.

---

### 실서버 스트리밍 테스트가 CI에서 가끔 "스트림 닫힘" 단언으로 실패한다 — 클라이언트 수신 완료가 서버의 close보다 먼저일 수 있다 (2026-10-06, 문서 전용 PR #102 CI에서 발견)

```text
PublicAttachmentStreamingServerTest > 커밋 후 읽기 실패 — ... 다음 요청은 정상이다 FAILED
    org.opentest4j.AssertionFailedError at PublicAttachmentStreamingServerTest.java:341
    (assertThat(healthy.closed.get()).isTrue() — 바로 앞의 200·본문 100000바이트 단언은 통과)
1360 tests completed, 1 failed
```

#### 원인

정상 전송 경로는 `PublicNoticeController.attachment()`가 본문 마지막 바이트를 쓴 **뒤에** try-with-resources를 빠져나가며 스트림을 닫는다. 클라이언트는 `Content-Length`만큼 받으면 응답을 완료로 보므로, 서버 스레드가 close를 실행하기 전에 테스트 스레드가 `closed`를 읽을 수 있다(러너가 느릴 때 드물게). 코드는 같은데 직전 PR(#101)은 통과하고 문서만 바꾼 #102가 실패해 경쟁 조건임이 드러났다.

오류 경로(첫 청크 실패·미커밋 실패·커밋 후 실패)와 HEAD는 스트림을 응답 마무리 **전에** 닫으므로(예외가 try-with-resources를 빠져나가며 close → 그 뒤 HTML 500 렌더링·연결 중단, HEAD는 핸들러 반환 뒤 커밋) 즉시 단언해도 안전하다.

#### 해결 방법

정상 전송 뒤의 두 단언(골든 패스 GET, 잘린 응답 뒤 정상 요청)만 `awaitClosed()`로 바꿔 최대 5초 동안 닫히기를 기다린 뒤 판정한다. 스트림이 끝내 닫히지 않으면 여전히 실패한다.

**검증**: 변이 실험(`FillerStream.close()`를 무력화)에서 `closed`를 단언하는 4건이 모두 실패함을 확인해 검출력이 유지됨을 확인했다. 전체 `./gradlew cleanTest test` 1360건 실패 0.

**교훈**: 실서버 테스트에서 "응답을 받았다"는 서버 핸들러가 끝났다는 뜻이 아니다. 응답 전송 **이후** 서버 쪽에서 일어나는 부수 효과(자원 닫기 등)는 제한 시간 대기로 판정한다.

---

---

# 정리

본 프로젝트는 단순 기능 구현뿐 아니라  
실제 개발 환경에서 발생할 수 있는 문제를 직접 경험하고 해결했습니다.

### 권한 없는 관리자 페이지 접근(403) 오류 화면이 `status: null error: null …`로 표시된다 (2026-10-11, 이슈 #117)

#### 오류 메시지

```
에러가 발생했습니다
- status: null
- error: null
- message: null
- path: null
- timestamp: null
```

MANAGER가 ADMIN 전용 페이지(`/admin/log/manage`·`/admin/permission/manage`·`/admin/session/manage`)를 열 때 상태 코드는 403으로 맞지만 화면 본문이 위와 같았다. 세션 관리 화면 실기 검증 중 발견했다(그 작업과 무관한 기존 동작 — 기존 ADMIN 전용 페이지에서도 똑같이 재현).

#### 원인

- `CustomErrorController`가 Boot의 `BasicErrorController`를 대체하는데 **404와 429에서만** 뷰 이름과 모델을 채웠다. 그 밖의 상태는 뷰 이름 없는 빈 `ModelAndView`를 돌려줘 기본 뷰 `error.html`이 선택됐고, 이 템플릿이 읽는 `status`·`error`·`message`·`path`·`timestamp`는 채워 주는 쪽이 사라져 전부 `null`이었다.
- 페이지 요청의 403은 두 경로로 이 화면에 온다: 권한 부족(`AccessDeniedHandlerImpl`의 `sendError(403)` → ERROR 디스패치 → `/error`)과 **CSRF 검증 실패**(같은 핸들러). 후자 때문에 영향이 이슈 본문보다 넓다 — 만료된 로그인 폼 제출도 이 화면이다(실서버 시험으로 확인: CSRF 없는 `POST /admin/login`이 403 + 이 경로).
- 기존 `DefaultDenyErrorDispatchIntegrationTest (b)`가 "403 + 오류 뷰 본문"을 이미 고정했지만 마커가 `null` 표시 템플릿의 문구(`"에러가 발생했습니다"`)여서 이 결함을 잡지 못했다.

#### 해결 방법

- `CustomErrorController`에 403 분기를 추가했다(관리자 `/admin/**`는 `error/admin/403`, 그 밖은 `error/403` — 404와 같은 `PathPattern` 판정). 전용 템플릿이 없는 그 밖의 상태는 안전한 폴백 `error` 뷰이고 **모델에는 상태 코드(숫자)만** 싣는다 — `jakarta.servlet.error.message`·예외 정보는 내부 메시지를 담을 수 있어 화면에 내보내지 않는다.
- 템플릿: `error/403.html`·`error/admin/403.html` 신규(관리자용은 `admin/404.html` 스타일을 복사), `error.html`은 상태 코드만 표시하는 폴백으로 교체. 문구는 권한 부족과 CSRF 만료를 구분하지 않는 중립 표현("이 화면을 볼 권한이 없거나, 로그인 세션이 만료되었을 수 있습니다")이다.
- 시험: `CustomErrorControllerTest`(403 분기·폴백, 모델에 컨테이너 오류 메시지가 새지 않음), `CustomErrorControllerViewTest`(실제 Thymeleaf 렌더링 — 403 관리자·일반, 폴백, 기존 404·429 무회귀, 전부 `null` 없음), `DefaultDenyErrorDispatchIntegrationTest (b)`·`(b2)`(실서버 — 마커를 새 화면으로 바꾸고 `null` 부재 단언, 관리자 경로 변형 추가). 변이 실험: 403 분기를 무력화하면 4건이 실패한다. 실기: MANAGER가 ADMIN 전용 페이지 3곳에서 새 화면을 보고 "관리자 홈으로" 버튼이 `/admin`으로 이동한다.

#### 교훈

- 오류 화면 시험은 "렌더링됐다"가 아니라 "의도한 문구가 있고 `null`이 없다"를 단언해야 한다. 마커가 결함 있는 화면의 문구면 시험이 결함을 고정해 버린다.
- `ErrorController`를 직접 구현하면 `BasicErrorController`가 채우던 모델 속성도 직접 채워야 한다(또는 상태별 템플릿을 둔다). 채우지 않을 거면 템플릿이 그 속성에 의존하지 않아야 한다.
- 같은 수정 중 발견한 별개의 문제: 쿠키 없는 클라이언트의 CSRF 거부 403 화면에서 링크가 `;jsessionid=…`로 재작성돼 400이다(세션 추적 모드 미설정, 이슈 #123 — 이 수정의 범위 밖. 쿠키가 있으면 — 만료된 세션 쿠키·낡은 CSRF 토큰 포함 — 재작성되지 않음을 실측했다).

### 락 대기를 관측하는 동시성 시험이 CI에서 간헐적으로 "대기를 관측하지 못함"으로 실패한다 — information_schema 락 뷰의 캐시 (2026-10-11, 이슈 #119·#121)

#### 오류 메시지

```
org.opentest4j.AssertionFailedError at AbstractBoardDeleteRaceTest.java:288
  assertThat(awaitSomeoneWaiting()).as("삭제가 생성의 게시판 공유 잠금을 기다린다").isTrue();

org.opentest4j.AssertionFailedError: 실제 DB row-lock 대기를 관측하지 못함: holder=5
```

`BoardDeleteRaceSnapshotIsolation{On,Off}IntegrationTest [쟁점 7]`이 CI(`pull_request`)에서 간헐적으로 실패했다(2026-10-10, PR #115·#118의 `test` 잡 5번 시도 중 3번 실패, master push 실행은 성공). 로컬(Windows)에서는 전체 테스트 4회가 모두 통과했다.

#### 원인

- 시험은 삭제 요청이 생성 트랜잭션의 `FOR SHARE` 때문에 락을 기다리는 모습을 `information_schema.INNODB_LOCK_WAITS`에서 25ms 간격으로 15초 동안 찾았다.
- 실패 순간의 진단(진단 커밋으로 확보한 CI 표본 3건)에서 `SHOW ENGINE INNODB STATUS`에는 삭제 트랜잭션이 정확히 15초 동안 `TRX HAS BEEN WAITING … FOR THIS LOCK TO BE GRANTED`(board 기본키 행의 X 락, 생성이 차단)로 찍혀 있었는데, 같은 순간 `INNODB_TRX`에는 삭제 트랜잭션이 없고 `INNODB_LOCK_WAITS`·`INNODB_LOCKS`는 비어 있었다. **앱의 락 동작은 정상이고 관측 수단이 대기를 놓친 것이다.**
- InnoDB는 이 뷰들을 캐시로 돌려주는데, 25ms마다 계속 읽으면 캐시가 갱신되지 않은 채 **첫 조회 시점의 스냅샷에 머문다.** 삭제 요청이 락에 걸리기 전에 첫 조회가 나가면 이후 폴링이 계속 낡은 스냅샷을 본다. 로컬에서는 관측용 연결을 새로 맺는 시간 동안 삭제가 먼저 락에 걸려 첫 조회에서 보이므로 통과하고, 대기자 경로(MockMvc·보안·트랜잭션)가 느린 CI에서만 순서가 뒤집힌다.
- 로컬 재현(같은 MariaDB 10.11 이미지, 대기자가 생기기 **전에** 폴링 시작): 25ms 간격은 9.3초 뒤에야 보았고 다른 시도에서는 600회(약 15초)를 돌고도 끝까지 못 보았다. 150ms 간격은 26~148ms 안에 보았다.
- 이 시점의 진단 가설 중 연결 고갈(`Too many connections`)은 로그에 증거가 없어 기각했고, Java 쪽 지연(풀 대기 0, 삭제 스레드는 DB 소켓 응답 대기)도 아니었다.

#### 해결 방법

- #119(PR #120): 해당 시험의 폴링 간격을 150ms로 바꿨다. 수정 후 그 PR의 CI 9회 연속 통과(수정 전 약 50% 실패).
- #121: 같은 폴링을 하는 헬퍼가 `MenuConcurrencyIntegrationTest`(2개)·`MemberPermissionConcurrencyIntegrationTest`(1개)에도 복제돼 있었다(#120에서 한 곳만 고쳐 남음). 락 대기 관측을 `com.cms.support.LockWaitObserver` 한 곳으로 모으고(간격 상수·이유를 한 곳에), 복제본 4개를 이 헬퍼 호출로 바꿨다. 헬퍼가 지탱하는 시험은 14개(Menu 9 + MemberPermission 5)이고 시험 본문은 바뀌지 않았다. `LockWaitPollingConventionTest`가 헬퍼 밖의 직접 조회를 CI에서 막는다.
- 시험: `LockWaitObserverTest`가 "대기자가 첫 폴링 뒤에 생기는" 순서를 헬퍼의 시험용 훅(첫 조회가 빈 결과를 낸 직후 호출)으로 **시간 지연 없이 결정적으로** 만든다 — 처음에는 대기자를 400ms 늦추는 방식이었으나 코드 리뷰에서 "관측 스레드가 늦으면 그 순서가 안 나오고 상한 단언이 거짓 실패를 만든다"는 지적을 받아 바꿨다. 간격을 25ms로 되돌리면 이 시험과 결정적 가드(`POLL_INTERVAL_MS > 100`)가 실패한다.
- **같은 캐시의 반대 방향**(코드 리뷰 중 새 시험이 실패하며 발견): 직전 관측이 100ms 이내에 읽은 스냅샷이 갱신되지 않아, 그 스냅샷에 남은 **이미 끝난 대기**를 새 관측이 "대기자 있음"으로 받는다(대기자가 없음을 확인하는 시험이 `true`를 받았다). 헬퍼가 첫 조회 전에 폴링 간격만큼 쉬도록 고쳤고(캐시 위생이며 deadline에 포함, 증거가 아님), `awaitAnyWaiter_doesNotReuseStaleSnapshotOfAFinishedWait`가 이를 고정한다(수정 전 실패 확인). `awaitAnyWaiter`는 전역이라 이런 낡은 스냅샷에 특히 취약하므로 대기자를 특정할 수 있으면 연결 ID로 좁히는 변형을 쓴다.

#### 교훈

- 동시성 시험의 "락 대기 관측"은 **첫 조회가 대기 시작보다 먼저 나갈 수 있다는 순서**를 가정에 넣어야 한다. 로컬에서 통과한다는 것은 그 순서가 안 나왔다는 뜻일 뿐이다 — 헬퍼에 대기자 지연을 주입하면(수정 전 실패·수정 후 통과) 환경 없이 재현된다. 이 프로젝트에서 실측: 평소 42회 측정은 모두 첫 폴링에서 보였지만 대기자를 400ms 늦추자 `MemberPermission`·`Menu`의 실제 시험이 실패했다.
- 엔진 내부 뷰(`information_schema.INNODB_*`)가 실시간이라고 가정하지 않는다. 캐시를 거치지 않는 `SHOW ENGINE INNODB STATUS`·`PROCESSLIST`와 대조하면 "대기가 없다"와 "대기를 못 본다"를 구분할 수 있다.
- 같은 로직이 시험마다 복제돼 있으면 한 곳만 고쳐지고 나머지가 남는다. 공용 헬퍼 + 컨벤션 시험으로 복제의 재발을 막는다.
- 간헐 실패를 "원인 미상의 플레이키"로 두지 말고, 실패 순간의 상태를 실패 메시지에 남기는 진단을 먼저 붙이면 원인이 한 번에 갈린다(이번에는 CI를 반복 재실행해 실패 표본 3건을 확보했다).

### 쿠키 없는 CSRF 거부 403 화면의 링크가 ;jsessionid로 재작성돼 400 — 세션 추적 모드 미설정 (2026-10-11, 이슈 #123)

#### 오류 메시지

```
$ curl -s -X POST http://localhost:8080/admin/login        # 쿠키 없음, CSRF 토큰 없음 → 403
href="/css/error.css;jsessionid=7B521DCAB335EF50971B7811EB47F15D"
href="/admin;jsessionid=7B521DCAB335EF50971B7811EB47F15D"

$ curl -s -o /dev/null -w "%{http_code}" "http://localhost:8080/css/error.css;jsessionid=ABC"   → 400
```

#### 원인

- `server.servlet.session.tracking-modes`를 설정하지 않아 서블릿 컨테이너의 URL 세션 추적(`;jsessionid=` 재작성)이 켜져 있었다. Thymeleaf `@{...}` 링크는 `response.encodeURL`을 거치므로, 쿠키 없이 들어온 요청에서 세션이 만들어지면(CSRF 필터가 토큰을 만들며 세션을 만든다) 오류 화면의 링크에 세션 ID가 붙는다.
- 세션 ID가 붙은 URL은 Spring Security 방화벽이 400으로 막는다. 이 앱에서 URL 세션 추적은 어차피 동작하지 않으므로 재작성은 이득 없이 화면만 깨뜨렸다.
- 쿠키가 있는 요청(만료된 세션 쿠키·낡은 CSRF 토큰 포함)은 재작성되지 않아 영향이 없다.
- 실측으로 확인한 것은 "설정이 없으면 재현되고, `tracking-modes: cookie`를 두면 사라진다"까지다. 쿠키 없는 일반 `GET /admin/login`에는 붙지 않고 CSRF 거부 경로에만 붙는 컨테이너 내부의 정확한 이유는 규명하지 않았다.

#### 해결 방법

- `application.yml`(공통)에 `server.servlet.session.tracking-modes: cookie`를 추가했다. 다른 프로파일 파일에는 세션 설정이 없어 충돌하지 않는다.
- `DefaultDenyErrorDispatchIntegrationTest`의 (b3)이 쿠키 없는 `POST /admin/login`·`POST /notices`의 403 화면 본문에 `jsessionid`가 없음을 고정한다(설정 전에는 이 시험만 실패, 설정 후 통과를 확인).

#### 교훈

- 세션 추적 모드를 명시하지 않으면 URL 재작성이 켜진다. 쿠키로만 세션을 쓰는 앱은 `tracking-modes: cookie`를 명시해 세션 ID가 HTML·로그·Referer에 남을 구성을 없앤다.
- 쿠키 상태가 다른 요청(없음·만료·유효)을 나눠 실측하면 영향 범위를 좁힐 수 있다.

### 요청 DTO의 중복 키 거부 세터가 동작하지 않음 — Jackson 3가 생성자를 creator로 자동 인식 (2026-10-11, 게시글 예약 게시)

#### 오류 메시지

```
{"publishPeriod":{"start":"2090-02-30T10:00","start":null}}  → 201 (400이어야 한다)
{"publishPeriod":{"start":"2090-02-30T10:00"},"publishPeriod":{}} → 201
# 같은 요청 DTO의 알 수 없는 키({"publishStart":…})는 정상적으로 400이다
```

#### 원인

- 같은 JSON 키가 두 번 오면 Jackson은 뒤 값이 앞 값을 덮어쓴다. 앞 값이 잘못된 날짜여도 뒤 값이 `null`(= 기간 열림)이면 서버 검증이 나쁜 값을 보지 못하고 기간이 지워져 글이 즉시 공개될 수 있다. 그래서 세터에서 "두 번째 호출이면 예외"로 거부하려 했다.
- 그런데 `@Builder`용 전 필드 생성자가 있으면 **Jackson 3가 매개변수 이름으로 그 생성자를 properties-based creator로 자동 인식**한다. creator 경로에서는 같은 키의 마지막 값이 이겨 **세터가 호출되지 않는다.** `@JsonAnySetter`는 creator 경로에서도 동작해 "오타 키 거부만 통과하는" 부분 동작이 원인 추적의 단서였다.
- 계획 리뷰 단계에서 리뷰어가 세터만 있는 최소 객체로 "중복 키가 거부된다"고 재현했지만 생성자가 있는 실제 DTO는 달랐다 — 실제 요청 바인딩 시험이 처음 잡았다.

#### 해결 방법

- 해당 생성자(`PostPublishPeriodRequest`·`PostCreateRequest`·`PostUpdateRequest`)에 `@JsonCreator(mode = JsonCreator.Mode.DISABLED)`를 붙여 creator 후보에서 뺀다(디버그 시험으로 세터가 호출되는 것을 확인). 지우면 `PostPublishPeriodApiIntegrationTest`의 중복 키 6건이 실패한다.

#### 교훈

- Jackson 3의 요청 DTO에 생성자를 두면 creator 경로가 켜져 세터 기반 검증(중복 키·세터의 사전 처리)이 우회된다. 세터에 의존하는 DTO의 생성자에는 `@JsonCreator(DISABLED)`를 붙이거나 생성자를 두지 않는다.
- JSON 입력 계약(중복 키·빈 문자열·오프셋·날짜 보정)은 Java에서 DTO를 직접 만드는 시험이나 최소 재현 객체가 아니라 실제 MVC 바인딩으로 검증한다.

### 전체 테스트에서만 `Too many connections` — 캐시된 스프링 컨텍스트가 늘어 테스트 컨테이너 `max_connections` 한도 초과 (2026-10-11)

#### 오류 메시지

```
java.sql.SQLException: Too many connections          (LockWaitObserverTest 5건, 전체 ./gradlew test에서만)
AssertionFailedError: 실제 DB row-lock 대기를 관측하지 못함: holder=570
```

단독 실행(`--tests '*LockWaitObserverTest'`)은 통과했다.

#### 원인

- 테스트는 JVM(워커)당 MariaDB 컨테이너 1개를 공유하고 컨텍스트 캐시(최대 32)에 있는 스프링 컨텍스트마다 Hikari 풀(최대 10)이 연결을 쥔다. 컨테이너 기본 `max_connections`는 151이라 컨텍스트 수 × 10이 한도에 근접해 있었고, 새 시험(`MutableClock`을 `@Primary`로 올린 컨텍스트)이 컨텍스트를 하나 더 늘리자 넘었다. 연결을 새로 여는 시험(`LockWaitObserverTest`)이 먼저 거부됐다.
- "락 관측 실패"로 보이는 메시지는 2차 증상이다 — 관측용 연결을 못 열어 대기를 못 본 것이다. 같은 모양의 과거 간헐 실패(#119)와는 원인이 다르다(그쪽은 `information_schema` 캐시).

#### 해결 방법

- `MariaDbContainerSupport`의 컨테이너에 `.withCommand("--max-connections=500")`. 전체 재실행 통과(기본·UTC 시간대 모두).

#### 교훈

- 새 `@SpringBootTest` 설정(다른 `@Primary` 빈·`@Import`·프로퍼티)은 컨텍스트 캐시를 하나 더 만든다 — 한도 근처에서는 무관한 시험이 전체 실행에서만 깨진다. 단독 통과·전체 실패 패턴이면 연결 수(`SHOW STATUS LIKE 'Max_used_connections'`)를 먼저 의심한다.

### 목록 조회 중에 그려진 화면의 손잡이·▲▼가 조회가 끝난 뒤에도 잠긴 채 남는다 — 렌더링 시점의 잠금 상태 (2026-10-12, FAQ 관리 화면 브라우저 시험)

#### 증상

FAQ 관리 화면(`templates/admin/faq/manage.html`)이 열린 뒤 ▲▼ 버튼이 모두 `disabled`이고 손잡이(`draggable`)가 꺼져 있어 순서를 바꿀 수 없었다. 실제 브라우저 시험 8건이 전부 실패했고(`FaqAdminOrderBrowserTest` — `element is not enabled`, 드래그해도 초안이 생기지 않음), 서버 API 시험(MockMvc)은 모두 통과했다.

#### 원인

- 손잡이의 `draggable`과 ▲▼의 `disabled`는 **목록을 그리는 순간**의 잠금 상태(`busy`·`loadingDetail`·`syncFailed`)로 정해진다. 그런데 목록은 조회 응답을 받는 `fetchTree()` 안에서 그려지고, 그 시점에는 `busy = true`(조회 중)였다.
- 조회가 끝나 `busy = false`가 된 뒤에는 `applyLock()`만 불렀다 — 이 함수는 폼 `fieldset`·편집기·버튼 몇 개의 활성 여부만 갱신하고 **이미 그려진 손잡이·▲▼는 건드리지 않는다**. 그래서 조회 중에 잠긴 채 그려진 목록이 그대로 남았다.

#### 해결 방법

- 잠금 상태가 바뀌는 모든 곳에서 `applyLock()` 대신 `sync()`를 부른다. `sync()`는 서버 상태가 있으면 `render()`(목록을 다시 그리고 마지막에 `applyLock()`)를, 없으면 `applyLock()`만 한다.

#### 교훈

- "그리는 시점의 상태로 속성이 정해지는" 화면은 그 상태가 바뀔 때 **다시 그려야** 한다. 상태를 바꾼 뒤 일부 컨트롤만 갱신하는 보조 함수로는 이미 그려진 요소가 남는다.
- 화면 JS는 MockMvc가 재현하지 못한다 — 이 결함은 서버 시험 전부 통과 뒤에도 실제 브라우저 시험(`FaqAdminOrderBrowserTest`)이 처음 잡았다. 같은 이유로 Playwright의 `isDisabled()`는 `<fieldset disabled>` 자체를 폼 컨트롤로 보지 않아 `false`를 돌려준다 — fieldset의 잠금은 `document.getElementById(id).disabled`로 직접 읽는다.

### 참조를 벌크 삭제한 뒤 `saveAll`이 INSERT를 건너뛰어 게시글 저장 후 이미지 참조가 사라진다 — 영속성 컨텍스트에 남은 참조 엔티티 (2026-10-12, 미디어 라이브러리 `MediaLibraryApiIntegrationTest`)

#### 증상

라이브러리 이미지를 넣은 게시글을 **수정**(PATCH)하면 200으로 성공하는데 `content_image_ref`에 그 게시글의 참조 행이 0개가 됐다. 같은 코드의 생성 경로(참조가 처음 만들어지는 경우)는 정상이었다.

#### 원인

- `ContentImageService.replaceRefs`가 "이 콘텐츠가 이미 참조 중인 이미지"를 알려고 `findByOwnerTypeAndOwnerIdOrderByImageIdAsc`로 **참조 엔티티를 읽었다** → 엔티티가 영속성 컨텍스트에 올라갔다.
- 이어서 `deleteByOwner`(`@Modifying` 벌크 삭제, 컨텍스트를 비우면 호출한 게시글 저장의 더티 체킹이 사라지므로 `clearAutomatically`를 쓰지 않는다)가 DB 행만 지웠다. 컨텍스트에는 같은 키의 엔티티가 그대로 남았다.
- 마지막 `saveAll`은 복합 키(`@IdClass`) 엔티티를 "신규가 아님"으로 보고 `merge`를 부르는데, 같은 키가 이미 관리 중이라 **INSERT 없이** 끝났다.

#### 해결 방법

- 현재 참조는 엔티티가 아니라 **이미지 ID 투영**(`findImageIdsByOwner`, `select r.imageId …`)으로 읽는다. 엔티티를 컨텍스트에 올리지 않으므로 이후 벌크 삭제 → `saveAll`이 정상 INSERT한다.

#### 교훈

- 벌크 `@Modifying` 삭제를 쓰는 코드(컨텍스트를 비우지 않는 것이 계약인 곳)에서는 **같은 트랜잭션의 앞쪽에서 그 엔티티를 읽지 않는다.** 읽어야 하면 투영으로 읽는다. 복합 키 엔티티의 `save`는 존재 확인 때문에 `merge`로 동작해 이 함정이 조용히 드러난다(예외 없음).

### REPEATABLE READ에서 "빈 범위" 잠금 읽기가 다른 행의 INSERT를 막는다 / 참조 INSERT의 FK 검사가 부모 행을 공유 잠금한다 (2026-10-12, 미디어 라이브러리 잠금 계약)

#### 증상 (동시성 시험으로 재현, 변이 실험)

- 이미지 삭제가 `SELECT … FROM content_image_ref WHERE image_id = ? FOR UPDATE`로 참조 존재를 확인하는 동안(결과 0행), **다른 이미지에 대한 참조 INSERT**가 삭제 트랜잭션이 끝날 때까지 막혔다. 삭제가 카운터 행을 기다리는 쪽, 업로드가 카운터를 쥔 채 INSERT를 기다리는 쪽이면 교착이 된다.
- 게시글 저장이 `findAllById`로 이미지 존재를 확인한 뒤 참조를 INSERT하는 사이에 삭제가 커밋되면, INSERT가 FK 위반으로 실패해 **게시글 저장 전체가 롤백**됐다.
- 공유 이미지를 쓰는 소유자 둘이 "자기 참조 삭제 → 이미지 잠금" 순서로 동시에 지우면 `Deadlock found when trying to get lock`.

#### 원인

- `content_image_ref.image_id`는 **비고유 인덱스**다. MariaDB 기본 격리 수준(REPEATABLE READ)에서 비고유 인덱스의 잠금 읽기는 결과가 비어도 **갭(다음 키) 잠금**을 건다. READ COMMITTED는 갭 잠금이 없다.
- 자식(참조) 행 INSERT는 FK 검사로 부모(이미지) 행에 **공유 잠금**을 건다. 존재 확인을 잠금 없이 하면 그 사이 삭제가 끼어든다.
- 같은 이미지를 두 트랜잭션이 각자 "자기 참조 먼저 삭제 → 이미지 잠금"으로 잠그면 서로의 참조 행을 기다린다.

#### 해결 방법

- 이미지를 지우는 최상위 진입점(`MediaService.delete`·`BannerService.deleteBanner`·`PopupService.deletePopup`)은 `@Transactional(isolation = READ_COMMITTED)`. 격리 수준은 `REQUIRED`로 외부 트랜잭션에 참여하면 무시되므로 공통 제거 컴포넌트에는 선언하지 않는다.
- 참조를 지우기 **전에 이미지 행을 먼저 `FOR UPDATE`**로 잠근다(상대는 자기 참조를 지우기 전에 이미지 잠금에서 대기).
- `replaceRefs`는 대상 이미지를 id 오름차순 `FOR SHARE`로 읽는다(존재 확인과 삭제 방지를 한 문장으로).
- 시험 `MediaConcurrencyIntegrationTest`: 격리 수준 단언, 삭제 중 다른 이미지의 참조 INSERT가 막히지 않음, 존재 확인과 INSERT 사이에 삭제가 끼지 못함, 공유 이미지 동시 삭제 반복. **변이 실험으로 확인**: `READ_COMMITTED` 제거 → 2건 실패(갭 락 실증 포함), `FOR SHARE` 제거 → FK 위반으로 저장 롤백 재현, 이미지 잠금 순서를 참조 삭제 뒤로 → 교착 재현.

#### 교훈

- 잠금 계약은 **격리 수준과 실제 SQL(인덱스의 유일성)까지** 포함해야 완성된다. "행을 이 순서로 잠근다"만으로는 갭 잠금 순환을 막지 못한다.
- 동시성 시험은 `@MockitoSpyBean`으로 협력 객체를 감싸 "원하는 지점"(예: 존재 확인 직후)에 다른 스레드를 끼워 넣으면 결정적으로 만들 수 있다 — 단순히 스레드를 동시에 출발시키는 시험은 FK의 암묵적 공유 잠금 때문에 `FOR SHARE` 제거 변이를 못 잡았다.

### 화면 JS에서 `busy`를 풀 때 UI 갱신을 빼먹으면 `busy`에 의존하는 컨트롤이 `disabled`로 남는다 (2026-10-13, 사이트 설정 메뉴 실기 검증)

#### 증상

- 메뉴 구조 탭에서 메뉴를 저장(또는 비활성화·영구삭제)한 직후, **편집할 사이트 셀렉트가 `disabled`인 채로 남는다.** 새로고침하거나 "비활성 포함" 토글로 트리를 다시 읽으면 풀린다. 단위·통합 시험(MockMvc)은 JS를 실행하지 않아 통과했고 Playwright 실기 검증에서만 드러났다.

#### 원인

- 저장 핸들러가 `busy = true`로 올린 **뒤** `await loadTree()`가 성공하며 `refreshDraftUi()`를 부른다 — 이때 `busy`가 아직 `true`라 `siteSelect.disabled = dirty || busy`가 `true`가 된다. 핸들러의 `finally { busy = false; }`는 UI를 다시 그리지 않아 마지막 갱신 상태(잠김)가 그대로 남는다. 반영(`handleApply`)만 `finally`에서 `refreshDraftUi()`를 불러 이 문제가 없었다.

#### 해결 방법

- `busy`를 내리는 모든 `finally`(저장·비활성화·영구삭제 확정)에서 `refreshDraftUi()`를 호출한다(`menu-tab.html`).

#### 교훈

- 상태 변수(`busy`)를 입력으로 삼아 컨트롤을 잠그는 함수가 있으면 **그 변수를 바꾸는 모든 지점이 갱신 호출까지 책임**져야 한다. 새 컨트롤이 기존 상태 변수에 기대기 시작하면 그 변수를 쓰는 모든 핸들러의 `finally`를 훑는다. 상태 전이가 있는 화면 JS는 HTTP 슬라이스 시험으로 검증되지 않으므로 실제 브라우저로 "작업 직후" 상태를 확인한다.
- 실기 검증 중 `./gradlew processResources`로 템플릿을 갱신하면 devtools가 앱을 재시작해 **세션이 사라진다**(트리 조회가 401) — 다시 로그인한 뒤 확인한다(위 "bootRun 실행 중 템플릿 수정" 항목).

### 경로 패턴 문자 클래스에 `/`를 쓰면 `PathPattern` 파서가 기동을 막는다 — 보안·MVC·레이트리밋 세 곳이 같은 파서를 쓴다 (2026-10-13, PLAN-site-menu.md PR ② 계획 리뷰 2라운드)

#### 증상

- 사이트 키 자리를 `{siteKey:[^./]+}`로 쓴 계획을 구현하면 `SecurityConfig`의 `requestMatchers`, `@GetMapping`, 레이트리밋 규칙(`PathPatternRequestMatcher`)이 모두 `PatternParseException: Expected close capture character after variable name }`로 실패해 **애플리케이션이 기동하지 않는다.**

#### 원인

- `PathPatternParser`는 경로를 `/`로 먼저 세그먼트로 나눈 뒤 캡처 안의 정규식을 읽는다. 문자 클래스 안의 이스케이프 안 된 `/`도 세그먼트 경계로 보고 캡처가 닫히지 않았다고 판단한다(Spring 7.0.9 `InternalPathPatternParser`). 부정 선행탐색 `(?!(?:a|b)$)`은 파싱·매칭 모두 정상이다.

#### 해결 방법

- 문자 클래스에서 `/`를 뺀다: `{siteKey:[^.]+}`. 단일 세그먼트 경계는 파서가 이미 처리하므로 `/`를 제외할 필요가 없다(`PublicSiteRoutes.KEY`).

#### 교훈

- 정규식이 든 경로 패턴은 **계획 단계에서 저장소의 실제 Spring 버전으로 파싱해 본다**(리뷰어가 JAR로 직접 실행해 잡았다). 같은 문자열이 보안·MVC·레이트리밋 세 파서를 거치므로 한 곳의 파싱 실패가 곧 기동 실패다.

### 인가보다 먼저 도는 필터의 경로 규칙은 핸들러를 모른다 — 사이트 홈 레이트리밋이 `/admin`까지 삼킬 뻔했다 (2026-10-13, PLAN-site-menu.md PR ② 계획 리뷰 1라운드)

#### 증상

- 공개 사이트 홈용 규칙 `/{siteKey:[^.]+}`(120/60초)가 `/admin`·`/actuator`·`/error` 같은 예약·비공개 단일 세그먼트에도 매칭된다. 공개 홈 버킷을 소진한 IP의 관리자가 로그인 상태로 `/admin` 대시보드를 열면 429를 받는다.

#### 원인

- `RateLimitFilter`는 `CsrfFilter` 다음, **인가·핸들러 선택보다 앞**에서 요청 경로 모양만 본다. 보안 규칙 순서(`/admin/**` 먼저)나 MVC 매핑 우선순위가 여기에는 적용되지 않는다.

#### 해결 방법

- 규칙 패턴에서 `SiteKey.RESERVED`를 부정 선행탐색으로 제외한다(`application.yml`의 `public-site-home`). yml과 상수의 드리프트는 **행동 시험**으로 막는다 — 모든 예약어가 어떤 사이트 규칙에도 매칭되지 않고, 홈 버킷을 소진한 뒤에도 `/admin`이 429가 아니다(`SitePublicRateLimitConventionTest`; 선행탐색을 지우면 3건 실패하는 변이로 확인).

#### 교훈

- 와일드카드 첫 세그먼트 규칙을 필터 계층에 두면 **그 계층이 아는 것은 경로 문자열뿐**이다. 보안 규칙의 우선순위를 믿고 제외를 생략하지 말고, 경로 규칙마다 "기존 비공개 경로가 걸리지 않는다"를 시험으로 고정한다.

### `WebMvcConfigurer` 빈은 `@WebMvcTest` 슬라이스에도 포함되어 서비스 의존이 있으면 컨텍스트가 깨진다 (2026-10-13, PLAN-site-menu.md PR ② 구현 중 시험으로 발견)

#### 증상

- 공개 사이트 해석 인터셉터를 등록하는 `@Configuration implements WebMvcConfigurer`를 생성자 주입으로 서비스에 의존시키자, 이와 무관한 `@WebMvcTest`(보안·에러·공지 슬라이스) 100여 건이 `No qualifying bean of type 'PublicSiteService'`로 컨텍스트 로드에 실패했다.

#### 원인

- `@WebMvcTest`는 `@Controller`·`@ControllerAdvice`와 함께 `WebMvcConfigurer`를 스캔한다. 서비스 빈은 슬라이스에 없다.

#### 해결 방법

- 설정 클래스는 서비스를 `ObjectProvider`로 받고 인터셉터가 **요청 시점에 지연 조회**한다(`PublicWebMvcConfig`). 실제 사이트 범위 컨트롤러를 슬라이스로 시험할 때만 `PublicSiteService`를 mock 빈으로 두고 `findActive("main")`을 stub한다.

#### 교훈

- 웹 계층 설정 빈에 서비스 의존을 직접 걸지 않는다 — 슬라이스 시험이 요구하는 빈이 늘면 관계없는 시험까지 깨진다.

### `@Lob` 필드에 HQL `substring`을 쓰면 시작부터 거부된다 — `mapped to 'CLOB'` (2026-11-04, PLAN-public-list-projection.md 구현 전 spike)

#### 오류 메시지

```text
java.lang.IllegalArgumentException: org.hibernate.query.sqm.produce.function.FunctionArgumentException:
Parameter 1 of function 'substring()' has type 'STRING', but argument is of type 'java.lang.String' mapped to 'CLOB'
```

#### 원인

- `Post.content`는 `@Lob` + `MEDIUMTEXT`다. Java 타입이 `String`이어도 Hibernate에는 CLOB으로 매핑되고, 표준 함수 `substring`의 인자 검사가 이를 거부한다. QueryDSL의 `content.substring(...)`과 `Expressions.stringTemplate("substring({0}, 1, {1})", ...)`이 같은 오류를 낸다.

#### 해결 방법

- 네이티브 쿼리로 읽는다: `SELECT id AS id, SUBSTRING(content, 1, :length) AS head FROM post WHERE id IN (:ids)`(`PostRepository.findContentHeads`). `function('mid', content, 1, n)`도 `String`을 돌려주는 것을 확인했지만 Hibernate에 등록되지 않은 함수 이름에 기대므로 쓰지 않았다.
- MariaDB `SUBSTRING`은 **코드 포인트** 단위다. UTF-16 유닛 상한으로 자를 때는 결과가 상한보다 길 수 있다(이모지 25,000개를 20,000으로 자르면 40,000 유닛).

#### 교훈

- `@Lob` 필드를 쿼리 함수에 넘기는 설계는 구현 전에 실제 DB로 확인한다. 컴파일은 통과하고 실행 시점에 실패한다.

### 세션 ID를 바꾸면 이미 만료 처리한 세션이 되살아날 수 있다 / 폼 로그인의 레지스트리 등록은 세션 뮤텍스 밖이다 — Spring Security 7.0.7 `SessionRegistryImpl` (2026-11-11, PLAN-sensitive-reauthentication.md 계획 리뷰 4~8라운드)

> **2026-11-12 갱신**(`PLAN-remember-me-removal.md`): 재인증(세션 ID를 바꾸던 경로)을 제거하면서 `AdminSessionService`의 레지스트리 모니터·`changeSessionIdIfActive`·`AdminSessionServiceSwapTest`도 사라졌다. **`LoginSessionMutexFilter`는 남겼다** — 같은 세션 두 탭의 동시 폼 로그인(서로 다른 계정)이 만드는 레지스트리 불일치를 막는 독립 방어이고, 시험은 `ConcurrentFormLoginIntegrationTest`로 옮겼다(아래 명령의 시험 이름은 당시 것이다).

#### 오류 메시지

```text
(오류 없음 — 계획 리뷰에서 실행 순서 분석으로 발견, 바이트코드로 확인)
관리자가 강제 만료한 세션이 재인증(세션 ID 교체) 뒤 다시 활성 상태가 됨 /
같은 세션에서 다른 회원 폼 로그인이 겹치면 실제 인증 회원과 레지스트리 회원이 달라짐
```

#### 원인

- `SessionRegistryImpl.onApplicationEvent(SessionIdChangedEvent)`는 옛 항목을 `removeSessionInformation`으로 지운 뒤 같은 principal로 `registerNewSession`을 한다 — **옛 항목의 `expired` 표시를 옮기지 않는다**(`javap -c -cp spring-security-core-7.0.7.jar org.springframework.security.core.session.SessionRegistryImpl`). 만료가 "옛 항목을 집어 든 뒤 ID 교체" 사이에 끼면 만료가 사라진다. 이 프로젝트는 회원 단위 만료가 현재 기기 시리즈를 보존하고, 탈취 감지 후 토큰 삭제가 실패하면 행이 남으므로 DB 재확인만으로는 이 부활을 잡지 못했다.
- 폼 로그인은 `AbstractSessionFixationProtectionStrategy`가 **ID 교체만** `WebUtils.getSessionMutex` 안에서 하고, `RegisterSessionAuthenticationStrategy`는 그 밖에서 `getSession().getId()`를 읽어 등록하며, 컨텍스트 저장·`loginSuccess`는 그 뒤다(`spring-security-web-7.0.7.jar` 바이트코드). 다른 요청이 그 사이 ID를 바꾸면 미리 읽은 옛 ID로 등록된다 — 두 탭 동시 폼 로그인에도 같은 구조가 있다(추론, 재현은 안 함).
- 세션 ID 변경 리스너(Tomcat → `HttpSessionEventPublisher` → 레지스트리)는 `changeSessionId()` 안에서 동기로 돌지만, Tomcat은 리스너 예외를 삼켜 정상 반환이 레지스트리 이동을 보장하지 않는다. MockMvc에는 이 리스너가 아예 없다.

#### 해결 방법

- **만료와 ID 교체를 한 모니터로**: `AdminSessionService`의 모든 만료 메서드와 `changeSessionIdIfActive`가 같은 모니터 안에서 돈다(모니터 안 DB 금지). 교체는 옛 항목이 만료·불일치면 하지 않고, 교체 뒤 새 ID 항목이 없으면 직접 옮긴다. 서비스 밖의 직접 `expireNow()`를 없앴다.
- **세션이 있는 폼 로그인을 세션 뮤텍스 안에서**: `LoginSessionMutexFilter`(`UsernamePasswordAuthenticationFilter` 앞)가 `POST /admin/login`의 나머지 체인을 `WebUtils.getSessionMutex(session)`으로 감싼다(재진입이라 Spring 전략과 교착하지 않음).
- 검증: `AdminSessionServiceSwapTest`(실제 `SessionRegistryImpl` + 이벤트를 발행하는 시험용 `changeSessionId`, 교체 중 만료가 모니터에서 기다림을 `Thread.State.BLOCKED`로 확인), `ReauthenticationApiIntegrationTest` F10·F11(레지스트리 스파이로 등록 직전에 멈추고 다른 요청이 세션 뮤텍스에서 기다림을 확인). 변이: 교체를 모니터 밖으로 → 1건, 로그인 필터 등록 제거 → 2건 실패.

```bash
./gradlew test --tests 'com.cms.config.auth.AdminSessionServiceSwapTest' --tests 'com.cms.config.auth.ReauthenticationApiIntegrationTest'
```

#### 교훈

- 세션 ID를 바꾸는 새 경로를 만들면 레지스트리 만료 표시가 사라지는지부터 본다. "레지스트리가 옮긴다"는 가정은 이벤트를 받는다는 뜻일 뿐 상태를 보존한다는 뜻이 아니다.
- Spring Security의 세션 뮤텍스는 ID 교체만 덮는다 — 인증 확정 전체(등록·저장)를 직렬화하려면 경계를 직접 감싸야 한다.

### 2단계 인증 등록 시험이 가끔 `com.google.zxing.NotFoundException`으로 실패한다 — ZXing이 깨끗한 QR의 데이터 무늬를 위치 기준점으로 오인 (2026-11-16, 이슈 #265)

#### 오류 메시지

```
MemberTotpApiIntegrationTest > S6: 상태(미사용) → 대기 201(QR은 같은 otpauth URI로 디코드) → … FAILED
    com.google.zxing.NotFoundException
```

로컬과 CI(PR #266의 `test` 잡)에서 간헐적으로 실패했다. 실패 예외는 `NotFoundException`뿐 아니라 `FormatException`·`ChecksumException`도 나올 수 있다.

#### 원인

- 시험이 서버가 그린 등록 QR PNG를 `QRCodeReader().decode(...)`로 **힌트 없이** 해석했다. ZXing의 위치 기준점 탐색은 픽셀이 완벽한 이미지에서 데이터 영역의 1:1:3:1:1 비슷한 무늬를 왼쪽 아래 기준점으로 고르는 일이 있다. 그러면 QR 크기를 49칸이 아니라 45·41·37칸으로 잘못 잡아 해석에 실패한다(실패 QR 20장 중 17장, 나머지 3장은 기준점을 못 찾음).
- 실패는 QR 내용에 따라 결정된다. 시험과 같은 형식의 URI 2000장 중 27장(1.35%)이 실패했고, 계정 이름(`nanoTime`) 자릿수별로 0.6~6.8%였다.
- **QR 자체는 정상이다.** `PURE_BARCODE` 힌트로는 2000장 모두 원문대로 읽혔고, 실패 QR 20장을 Google Authenticator가 모두 등록했다(QR 등록까지만 확인했고 다른 앱은 미확인).
- 효과가 없던 것: 여백 2→4(실패 27건 그대로, 오인은 여백이 아니라 데이터 영역에서 생긴다), `TRY_HARDER`(27건 그대로).

#### 해결 방법

- 시험 해석을 `com.cms.support.QrTestSupport.decode`로 모으고 `DecodeHintType.PURE_BARCODE`를 넘긴다. 이 힌트는 이미지 전체가 QR 하나라고 보고 기준점 탐색을 건너뛴다. 서버가 그린 QR에는 이 가정이 정확히 맞는다. 제품 코드(`TotpQrCodes`)는 바꾸지 않았다.
- `TotpQrCodesTest`가 실측에서 실패한 URI 하나를 고정해, 힌트로는 원문대로 읽히고 힌트 없이는 실패함(시험 전제)을 함께 단언한다.
- 확인: 같은 함수로 8000장(자릿수 8종 × 1000)을 해석해 실패 0.

```bash
./gradlew test --tests 'com.cms.admin.member.totp.TotpQrCodesTest' --tests 'com.cms.admin.member.controller.MemberTotpApiIntegrationTest'
```

#### 교훈

- 서버가 그린 QR을 시험에서 읽을 때는 `PURE_BARCODE`를 쓴다. 카메라 영상용 기본 검출은 깨끗한 합성 이미지에서 오히려 흔들린다.
- 간헐 실패를 무작위 입력으로만 시험하면 재현이 확률에 묶인다. 실측에서 실패한 입력을 하나 골라 고정한다.

### 본인 세션을 강제 만료한 요청이 그린 화면에서 CSS가 로그인 화면으로 302된다 — `ConcurrentSessionFilter`는 정적 리소스 요청도 만료 처리한다 (2026-11-19, 이슈 #256 실기 검증)

#### 오류 메시지

```text
Refused to apply style from 'http://localhost:8080/admin/login' because its MIME type ('text/html')
is not a supported stylesheet MIME type, and strict MIME checking is enabled.
```

2단계 인증 강제 등록 완료 화면(`/admin/login/totp-enrollment` POST의 응답)이 스타일 없이 그려졌다. 시험(`TotpLoginBrowserTest`)은 처음에 이 결함을 놓쳤다.

#### 원인

- 등록 확정은 커밋 뒤(AFTER_COMMIT) `AdminSessionRevokeEvent`로 본인 전 세션을 **레지스트리에서 만료 표시**한다. 세션 자체는 그 응답이 끝날 때까지 살아 있다.
- 브라우저는 완료 화면의 CSS를 같은 세션 쿠키로 요청한다. `ConcurrentSessionFilter`는 정적 리소스(`/css/**` — `permitAll`)라도 만료 표시된 세션이면 로그아웃·세션 무효화를 하고 만료 전략(`AdminSessionExpiredStrategy` → `/admin/login` 302)을 실행한다.
- 시험이 놓친 이유: 처음 302된 요청이 세션을 무효화하므로, **그 뒤에** 보낸 확인 요청(`fetch('/css/…', {cache:'no-store'})`)은 200이다. 계산된 스타일로 본 단언도 통과했다(원인 미규명 — 응답 계측으로 302가 있었음은 확인했다).

#### 해결 방법

완료 화면을 그리기 **전에** 컨트롤러가 현재 세션을 직접 무효화한다(`TotpEnrollmentLoginController.confirm`의 `end(request, DONE_VIEW)`). 무효화된 세션 ID는 필터가 찾지 못해 정적 리소스 요청이 그대로 통과한다. 시험은 완료 화면을 불러오는 **동안의** CSS 응답을 `page.onResponse`로 모아 모두 200인지 단언한다.

```bash
./gradlew test --tests 'com.cms.admin.member.TotpLoginBrowserTest' -PbrowserTests=only
```

#### 교훈

- 레지스트리 만료(`expireNow`)는 "다음 요청부터" 효과가 난다. 본인 세션을 끊는 요청이 HTML을 응답하면 그 화면의 하위 리소스가 첫 피해자가 된다. JSON 응답(보안 설정의 등록 API)은 화면이 이미 그려져 있어 드러나지 않는다.
- "나중에 다시 요청해 보기"는 첫 요청의 부작용(세션 무효화)을 거친 상태를 보므로 이런 결함을 놓친다. 문제가 된 요청 자체를 관측한다.

### 브라우저 시험: 화면 이동을 기다린 뒤 `page.evaluate`가 "Execution context was destroyed"로 실패

#### 오류 메시지

```
com.microsoft.playwright.PlaywrightException: Error {
  message='Execution context was destroyed, most likely because of a navigation
```

#### 원인

2026-11-20 #293 작업 중 `PasskeyBrowserTest`의 BFCache 복원 도우미(`restoreFromBackForwardCache`)에서 발생했다. 이 도우미는 `page.waitForResponse(내비게이션 요청, 복원 이벤트 발생)` 뒤 `page.waitForLoadState()`를 호출하는데, 두 대기 모두 **새 문서가 실행 컨텍스트를 갖기 전에** 끝날 수 있다.

- `waitForResponse`는 내비게이션 **응답이 도착한 순간** 돌아온다.
- `waitForLoadState()`(기본 `load`)는 그 시점에 아직 살아 있는 **옛 문서**가 이미 load 상태라 바로 통과한다.

그래서 바로 이어서 부른 `page.evaluate`가 옛 문서에서 시작했다가 화면 교체와 겹쳐 실패했다(간헐). 기존 단언은 `page.locator(...).inputValue()`라 locator가 화면 이동을 넘어 다시 찾아 주어 드러나지 않았다.

#### 해결 방법

화면 이동 직후의 확인은 `evaluate`가 아니라 **locator 대기**로 한다. 이동 전 문서에 표지 속성을 심고, 새 문서에서 그 속성이 사라지기를 기다리면 "실제로 다시 불렸다"는 증거도 된다.

```java
page.evaluate("() => document.body.setAttribute('data-before-restore', '')"); // 이동 전
// ... 이동 유발 ...
page.locator("body[data-before-restore]").waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.DETACHED));
```

```bash
./gradlew cleanTest test --tests 'com.cms.admin.member.PasskeyBrowserTest' -PbrowserTests=only
```

#### 교훈

- `waitForResponse`·`waitForLoadState`는 "새 문서가 준비됐다"를 보장하지 않는다. 이동 뒤의 첫 조회는 자동 재시도하는 locator(`waitFor`·`inputValue`·`expect`)로 한다.
- 식별자가 바뀌었는지로 재로드를 증명하던 시험은, 서버가 같은 값을 다시 주게 되면(#293 챌린지 재사용) 증명력을 잃는다. 문서 단위 표지로 확인한다.

### Playwright 로케이터에 `Pattern.quote`로 만든 정규식을 주면 아무것도 찾지 못한다

#### 오류 메시지

`locator.filter(setHasText(Pattern.compile("^\\s*" + Pattern.quote(name) + "\\s*$")))`가 화면에 보이는 요소도 찾지 못하고 15초 뒤 시간 초과가 났다. 오류에는 "waiting for locator … to be visible"만 나와 화면 문제처럼 보인다.

#### 원인

2026-11-23 메뉴 편집 화면 시험(`MenuStructureScreenBrowserTest`)에서 겪었다. Playwright Java는 `Pattern`의 원문을 브라우저의 JS 정규식으로 넘긴다. `Pattern.quote`가 만드는 `\Q…\E`는 Java에만 있는 문법이라 JS에서는 글자 `Q`·`E`로 읽혀 일치하지 않는다(`new RegExp("\\QSMT_A\\E").test("SMT_A")` → `false`로 확인).

#### 해결 방법

메타 문자를 직접 이스케이프한다(`text.replaceAll("[\\\\^$.|?*+()\\[\\]{}]", "\\\\$0")`). 정규식이 필요 없으면 문자열 인자를 쓴다(부분 일치·공백 정규화).

### 브라우저 시험에서 "Blocked aria-hidden" 콘솔 경고가 잡히지 않아 결함이 있어도 통과한다 (2026-11-25, 이슈 #298)

#### 오류 메시지

오류 없음 — 경고를 세는 시험이 Bootstrap 모달(화면 있는 브라우저에서는 닫을 때마다 경고가 나는 코드)에서도 통과했다.

```
Blocked aria-hidden on an element because its descendant retained focus.
```

#### 원인

헤드리스 Chromium(Playwright 1.65.1) 시험 환경에서는 이 경고가 나오지 않았고, CDP `Accessibility.enable` 하나만 더하자 같은 코드에서 났다. 접근성 트리가 켜져 있지 않아 검사가 돌지 않은 것으로 본다(브라우저 소스로 확인하지는 않았다). 화면 있는 Chromium에서는 켜지 않아도 났다.

#### 해결 방법

경고를 세기 전에 `context.newCDPSession(page).send("Accessibility.enable")`을 부른다(`FaqModalBrowserTest.closingLeavesNoAriaHiddenWarning`). "경고 0"을 단언하는 시험은 결함이 있는 코드에서 실패하는지 먼저 확인한다.

### 네이티브 `<dialog>`를 열면 긴 모달이 아래로 스크롤되고 오른쪽에 빈 띠가 남는다 (2026-11-25, 이슈 #298)

#### 오류 메시지

오류 없음 — 자동 시험은 통과하고 스크린샷에서만 보였다(Chromium에서 위 여백 28px이 잘림, 오른쪽 15px이 어두워지지 않음).

#### 원인

- `showModal()`의 초기 포커스가 화면보다 긴 컨테이너를 화면 안으로 스크롤한다(실측 `scrollTop` 28).
- 배경 스크롤을 잠그며 준 `scrollbar-gutter: stable`이 top layer의 `<dialog>`와 배경막에도 빈 자리를 남긴다(실측 dialog 폭 1265 / 화면 1280).

#### 해결 방법

연 직후 `scrollTop = 0`으로 되돌리고, gutter 대신 스크롤바 폭만큼 `body`에 `padding-right`를 준 뒤 닫을 때 지운다. WebKit에서는 되돌린 뒤에도 조금 스크롤된 채 열린다(모양만, 미해결).

### 화면 JS를 React로 옮겼더니 브라우저 시험의 fetch 가로채기가 상세 조회를 놓친다 — GET 요청에 `method`를 실었다

#### 오류 메시지

```
com.microsoft.playwright.TimeoutError: Timeout 15000ms exceeded.
    at ...FaqModalBrowserTest.waitModalState(FaqModalBrowserTest.java:115)
```

`FaqModalBrowserTest`의 `immediateDetailFailureClosesTheModalAndKeepsTheNotice`·`detailFailureWhileModalShowingClosesThroughPendingClose`(모달이 닫히지 않음)와 `closingWhileLoadingDetailDoesNotLockOrClobber`(`releaseHeldResponse`가 붙잡은 응답이 없음).

#### 원인

2026-11-22 FAQ 관리 화면을 React로 옮기면서(`adversarial-review/plan/PLAN-react-admin-faq.md`) 새 API 클라이언트가 GET에도 `fetch(url, { method: 'GET', headers })`를 보냈다. 브라우저 시험의 fetch 가로채기(`BrowserTestSupport.holdFirstResponse`·`failDetailWhenModalShows`, 시험 안의 즉시 404 스텁)는 **"`options.method`가 없으면 GET"**으로 상세 조회를 식별한다 — 옛 인라인 스크립트가 `fetch(url, { headers })`로 불렀기 때문이다. 그래서 실패 주입·응답 붙잡기가 일어나지 않고 실제 응답이 그대로 와서, 시험이 기다리는 상태에 도달하지 않았다. 서버 동작은 같아(fetch 기본값이 GET) 비브라우저 시험으로는 드러나지 않는다.

#### 해결 방법

GET은 `method`를 싣지 않는다(`frontend/src/api/http.ts` — `method === 'GET' ? { headers } : { method, headers }`), `http.test.ts`가 요청 모양(`{ headers: { Accept } }`)을 고정한다. 화면 구현을 바꿀 때는 DOM 계약(id·클래스·`data-*`)뿐 아니라 **요청 모양**(메서드·헤더 유무)도 시험이 기대는 계약으로 본다. 같은 작업에서 `#faqModal`의 `data-state="closed"` 초기값이 빠져(옛 마크업에 있었다) `draftBlocksOpeningTheModal`이 `null`을 읽은 것도 같은 종류다.

```bash
./gradlew test -PbrowserTests=only --tests 'com.cms.admin.faq.*'
```
