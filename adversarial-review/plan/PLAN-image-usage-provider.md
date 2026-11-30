# PLAN: SOLID 검토 3번 — 이미지 사용처 확장 지점(`ImageUsageProvider`)과 출처·소유자 enum

> 상태: **구현·실기·코드 리뷰 완료 (2026-11-27), PR 머지 대기** — 설계 v3(리뷰 2라운드 ship, 구현 승인 2026-11-26) · 경로: **정식**(사용자 확인 2026-11-26)
> 위험 변경: **위임 권한**(사용처 라벨을 가리는 `BANNER`/`POPUP` 기능 READ·게시판 READ 판정이 공급자로 옮겨 감 — 잘못 옮기면 권한 없는 MANAGER에게 제목이 노출된다), **행 잠금 서비스**(`MediaService.delete`의 409 요약을 바꾸지만 잠금 순서·격리 수준은 그대로). 동작 보존 리팩터링이다.

## 개정 이력

- v1 (2026-11-26): 최초 작성.
- v2 변경 (리뷰 1라운드, 5건 — 수용 4·일부 수용 1): ① `NOTICE` 부재 근거에 dev DB 읽기 전용 조회 결과(출처 `BOARD` 1건, `NOTICE` 0건, 스키마 V9)와 **배포 전 대상 DB 0건 확인 전제**(0이 아니면 진행하지 않고 정리부터)를 추가. ② F1에 엇갈린 권한 조합 추가 — `BANNER` READ만·`POPUP` READ만·두 게시판 중 한 곳만 READ(공급자가 다른 기능·아무 게시판 권한을 검사하는 회귀를 잡는다). ③ F4에서 "첫 5건" 순서 단언 제거 — 참조 조회에 정렬이 없다(`ContentImageRefRepository:39·46`). 접두 문구·5개 항목이 넣은 값의 부분집합·`외 2건`만 단언. ④ F2를 `ApplicationContextRunner` 컨텍스트 시험으로 — 정상·누락·중복의 컨텍스트 시작 결과. 지연 초기화 설정이 없다는 사실(grep 0건)과 Boot 4.0.8 기록. ⑤ D7은 동기화 경보로만 두고(기각: JPQL을 고치지 않으므로 의미 검증은 이 작업의 범위가 아니다 — 기존 공개 판정 시험이 `BOARD` 같은/다른 게시판·`LIBRARY`·`BANNER` 소유를 다룬다), 비어 있던 **`POPUP` 소유 이미지의 공개 글 참조 → 익명 200** 시험과 `isLibrary`·`isOwned` 속성 고정을 추가.
- v3 변경 (리뷰 2라운드 **ship**, 새 지적 없음): 상태 표시만 갱신.

## 사용자 결정 (grilling, 2026-11-26)

| # | 결정 | 이유 |
|---|---|---|
| Q1 | 옛 `"NOTICE"` 출처 문자열은 **지운다**(enum에 넣지 않음) | 죽은 값이다(아래 정찰 사실 ④). 남겨 두면 enum이 실재하지 않는 출처를 안는다 |
| Q2 | 소유자 종류도 **`ImageOwnerType` enum**으로 바꾸고 `OWNER_*` 사용처를 모두 옮긴다. 엔티티 필드·JPQL 리터럴·DB 값은 그대로 | 공급자 누락을 enum 기준으로 검사하려면 필요하다 |
| Q3 | 공급자 모음이 생성 시점에 **enum의 모든 값에 공급자가 정확히 하나**인지 검사해 빠지거나 겹치면 **기동 실패**, 시험으로 고정 | "빠뜨려도 `default`로 흘러가 컴파일러가 알려 주지 않는다"는 지적을 직접 막는다 |
| Q4 | DB에 enum에 없는 `owner_type`이 있으면 **지금처럼 `"<값> #id"`**(라벨·409 모두) | 동작 보존, 파싱 실패로 500이 나지 않게 |
| Q5 | `SCOPE_*`·`isLibraryScope`·`isOwnedScope`·`LIBRARY_SCOPES`·`ALL_SCOPES`를 **출처 enum `ImageScope` 한 곳**으로 | 같은 목록이 두 곳(목록 노출 / 선택 허용)에 있어 한쪽만 고치면 어긋난다 |

## Context

2026-11-25 SOLID 검토의 3번(OCP·DIP, 우선순위 높음) 지적: `MediaService.usages()`가 배너·팝업·게시글 리포지토리를 직접 조회하고 종류별로 분기하며, `describe()`·`requestedScopes()`도 문자열로 분기한다. 새 사용처를 더하려면 이 클래스 여러 곳을 고쳐야 하고 빠뜨려도 `default`로 흘러간다. 라이브러리 출처 목록은 `MediaService.LIBRARY_SCOPES`와 `ContentImageService.isLibraryScope()`에 따로 있다. 1번 작업(PR #331, `PLAN-solid-small-cleanup.md`)이 출처 목록 통합을 이 작업으로 넘겼다. 관련 GitHub 이슈 없음(`ImageUsageProvider`·`사용처`·`SOLID` 검색 0건).

### 정찰 사실 (기준 커밋 `e7f2f4b`)

**① 사용처 라벨** — `MediaService.java:236-271`
- 참조를 `ownerType`으로 묶어 `bannerRepository`·`popupRepository`·`postRepository.findAllById`를 **항상 세 번** 부르고, `permissionEvaluator.allows(BANNER, READ)`·`allows(POPUP, READ)`를 **항상** 판정한다.
- 라벨: 배너 `banner != null && canSeeBanners ? "배너 · " + title : "배너 #" + id`, 팝업 같은 형태(`"팝업 · "`/`"팝업 #"`), 게시글 `post != null && allowsBoard(auth, post.boardId, READ) ? "게시글 · " + title : HIDDEN_POST_LABEL("권한이 없는 게시판의 게시글")`, 그 밖 `ownerType + " #" + ownerId`.
- 결과 순서는 `refs` 순서(`refRepository.findByImageIdIn(List.of(id))`)이고 `Usage(ownerType 원문, ownerId, label)`.
- 호출: `getDetail`(`@Transactional(readOnly = true)`)뿐.

**② 409 요약** — `MediaService.java:278-292`, `delete()`:184에서 호출
- 종류 이름 `배너`/`팝업`/`게시글`, 그 밖 `ownerType` 원문 + `" #" + ownerId`, `LinkedHashSet`으로 중복 제거, 최대 5건 + `" 외 N건"`. DB를 보지 않는다.
- `delete()`는 `@Transactional(isolation = READ_COMMITTED)`, 순서: 이미지 `findByIdForUpdate` → `remover.lockRefs`(참조 잠금 읽기) → (409 또는) `deleteLocked`(카운터).

**③ 출처 목록·판정 — 6곳**

| 위치 | 내용 |
|---|---|
| `MediaService:73-76` | `LIBRARY_SCOPES = {LIBRARY, BANNER, POPUP}`, `ALL_SCOPES = 위 + {BOARD, "NOTICE"}` |
| `MediaService:198-210` | `requestedScopes`: `null`·공백·`ALL`(대소문자 무시)이면 가시 출처 전체, `LIBRARY`/`BANNER`/`POPUP`/`BOARD`(대소문자 무시, `BOARD`는 `+ "NOTICE"`), 그 밖 400 `"지원하지 않는 출처입니다."` → 가시 출처와 교집합 |
| `ContentImageService:80-87` | `isLibraryScope`(LIBRARY·BANNER·POPUP), `isOwnedScope`(BANNER·POPUP) |
| `MediaResponse:26-30` | `origin`: `BOARD`·`"NOTICE"` → `BOARD`, 그 밖 원문. `selectable = isLibraryScope` |
| `MediaImageRemover:49`, `MediaImageSelector:44`, `ContentImageService:182`, `PublicContentImageService:71·74` | `isOwnedScope`·`isLibraryScope`·`SCOPE_BOARD` 판정 |
| JPQL `ContentImageRefRepository:58·64` | `r.ownerType = 'POST'`, `i.scopeType = 'BOARD'`, `i.scopeType in ('LIBRARY', 'BANNER', 'POPUP')` |

**④ `"NOTICE"` 출처는 생길 수 없다**
- 공지 흡수의 옛 V32(`PLAN-notice-to-board.md:75` ⑤)가 `content_image.scope_type='NOTICE'` → `'BOARD'` + 공지 게시판 `scope_id`로 바꾸고 `owner_type='NOTICE'` 참조를 `POST`로 옮겼다(`NoticeAbsorbMigrationTest`가 "NOTICE 참조 0건"을 고정했었다). 이 V32는 2026-10-21 `V1__baseline_schema.sql`로 합쳐졌다.
- `V3__drop_legacy_schema.sql:16-17`이 기본값 `'NOTICE'`를 없앴다. 앱의 모든 `ContentImage` 생성은 출처를 넣는다(`MediaImageRegistrar.register`의 인자).
- 그래서 `"NOTICE"` 처리 3곳(③)은 실재하지 않는 값을 다룬다. 확인 SQL: `SELECT COUNT(*) FROM content_image WHERE scope_type NOT IN ('BOARD','LIBRARY','BANNER','POPUP');`
- **실측(2026-11-26, dev DB `cms-db-dev` 읽기 전용)**: 출처 분포 `BOARD` 1건뿐, 참조 `POST` 1건, 스키마 V9 — `NOTICE` 0건. 운영 DB는 없다(이 CMS는 배포하지 않기로 함). **배포 전제**: 대상 DB에서 위 SQL이 0이어야 하고, 0이 아니면 이 변경을 올리기 전에 해당 행을 정리(게시판 출처로 변환 또는 삭제)한다 — `docs/deployment.md`의 업로드 출처 문단에 한 줄 추가.

**⑤ 소유자 종류 상수 `OWNER_*` 사용처** (`ContentImageService:48·51·52`)
`BannerService`(:173·216·258·269·275)·`PopupService`(:92·184·244·268)·`PostService`(:111·160·171)·`MediaService`(①)·`PublicBannerService:51`·`PublicPopupService:56`. 받는 메서드: `ContentImageService.replaceRefs`·`findReferencedImageIds`, `MediaImageRemover.detachOwner`, `MediaImageLookup.forOwners`·`forOwner`, 엔티티 생성자 `new ContentImageRef(String, …)`.

**⑥ 의존 방향**
- `media → banner·popup·board`는 `MediaService`의 import 6줄(`Banner`·`BannerRepository`·`Post`·`PostRepository`·`Popup`·`PopupRepository`)뿐이다.
- `banner`·`popup → media`는 이미 있다(`BannerService:19-23`, `PopupService:10-12`의 `MediaImageLookup` 등). `board → media`는 아직 없다.
- `contentimage ↔ media`는 이미 서로 참조한다(`ContentImageService → MediaImageRegistrar`, `media → contentimage.*`) — 범위 밖.

**⑦ 시험**
- 단언이 있는 것: 배너 라벨에 제목 포함(ADMIN, `MediaLibraryApiIntegrationTest:294`), 게시글 라벨에 "게시글" 포함(ADMIN, :449), 409에 `"배너 #id"`(:297)·`"게시글 #id"`(:451), `origin=WEIRD` 400(:264), MANAGER `origin=BOARD` 빈 목록(:418), `isLibraryScope`·`isOwnedScope` 직접 호출(:507-509).
- **공백**: 권한이 없을 때 숨기는 라벨(`배너 #id`·`팝업 #id`·`HIDDEN_POST_LABEL`), 팝업 라벨, 소유자 행이 없는 참조의 라벨, 409의 `" 외 N건"`, enum에 없는 `owner_type`.
- 문자열 상수를 직접 쓰는 시험: `PostServiceTest:190·284·661·666`(`replaceRefs("POST", …, "BOARD", …)`), `BannerServiceTest:322·332`(`forOwner("BANNER", …)`·`detachOwner("BANNER", …)`), `MediaConcurrencyIntegrationTest:192·326·394·417`. `new ContentImageRef("BANNER", …)`(엔티티 직접 생성) 5곳은 엔티티 생성자를 그대로 두므로 바뀌지 않는다.

## 설계 결정

**D1. 출처 enum `ImageScope`** — `com.cms.admin.contentimage.domain` (선택지: ⓐ `contentimage.domain` enum ⓑ `ContentImageService` 안의 상수 유지 + 집합 하나 ⓒ 엔티티 필드를 `@Enumerated`로)
- 값 `BOARD(library=false, owned=false)`·`LIBRARY(true, false)`·`BANNER(true, true)`·`POPUP(true, true)`. 메서드: `isLibrary()`·`isOwned()`, 정적 `isLibrary(String)`·`isOwned(String)`(문자열 원문 판정 — enum에 없는 값은 `false`), `libraryNames()`·`allNames()`(`Set<String>`, 리포지토리 검색 인자용), `parse(String)`(`Optional`, 대소문자 그대로 — DB 원문용).
- **ⓐ 선택 이유**: 출처 판정은 media·contentimage·publicweb이 함께 쓰는 도메인 개념이라 엔티티 옆이 맞다. ⓒ는 `@Enumerated(STRING)`이 enum에 없는 값을 만나면 행 로딩 자체가 실패하고(DB 값 계약을 엔티티 로딩에 묶는다) 엔티티 매핑 변경은 위험 영역이라 범위 밖. ⓑ는 지적("출처는 enum으로 모은다")을 풀지 못한다.
- 엔티티 `ContentImage.scopeType`은 `String` 유지, 생성 경계(`MediaImageRegistrar.register`)는 `ImageScope`를 받아 `.name()`으로 넣는다.

**D2. 소유자 enum `ImageOwnerType`** — 같은 패키지, 값 `POST`·`BANNER`·`POPUP`, 정적 `parse(String)`(`Optional`). 서비스 메서드 인자(`replaceRefs`·`findReferencedImageIds`·`detachOwner`·`forOwners`·`forOwner`)를 enum으로 바꾸고, 엔티티 생성자 `ContentImageRef(String, …)`와 리포지토리 메서드(`deleteByOwner`·`findImageIdsByOwner` 등)는 `String` 그대로 두고 경계에서 `.name()`.
- **이유**: 서비스 경계가 enum이어야 호출자가 오타를 낼 수 없다. 엔티티·리포지토리는 DB 원문 계약이라 바꾸지 않는다(D1 ⓒ와 같은 이유). 필요하면 편의 생성자 `ContentImageRef(ImageOwnerType, …)`를 둔다 — 시험의 문자열 생성 5곳은 그대로.

**D3. 공급자 `ImageUsageProvider`** — `com.cms.admin.media.service` (선택지: ⓐ 종류별 공급자 빈 + 모음 ⓑ `MediaService` 안 `EnumMap<ImageOwnerType, Function>` ⓒ enum에 라벨 로직)

```java
public interface ImageUsageProvider {
    ImageOwnerType ownerType();
    /** 409 요약에 쓰는 종류 이름("배너"). DB를 보지 않는다. */
    String kindName();
    /** ownerIds 각각의 표시 이름 — 호출자가 볼 수 없거나 소유자 행이 없으면 공급자가 정한 숨김 라벨. 반환 맵은 모든 ownerId를 담는다. */
    Map<Long, String> labels(Collection<Long> ownerIds, Authentication authentication);
}
```

- 구현 3개 — 각 도메인 패키지에 둔다: `admin.banner.service.BannerImageUsageProvider`(`BannerRepository`·`AdminPermissionEvaluator`), `admin.popup.service.PopupImageUsageProvider`, `admin.board.service.PostImageUsageProvider`(`PostRepository`·`allowsBoard`, `HIDDEN_POST_LABEL`이 여기로 옮겨 간다). 라벨 문자열은 ①과 글자 단위로 같다.
- **ⓐ 선택 이유**: 새 사용처는 그 도메인에 구현 하나를 더하는 것으로 끝나고(OCP) `media`가 `banner·popup·board`를 모르게 된다(DIP, ⑥의 import 6줄 제거). ⓑ는 `media`가 여전히 세 리포지토리를 주입받는다. ⓒ는 enum이 리포지토리·권한 판정기를 알아야 해 불가능하다.
- 공급자 메서드에는 `@Transactional`을 달지 않는다 — `getDetail`의 읽기 전용 트랜잭션에 참여한다(지금과 같은 트랜잭션 안의 조회).
- `board → media` 의존이 새로 생긴다(인터페이스 import 하나). `banner·popup → media`와 같은 방향이고 순환이 아니다.
- 권한 판정 호출 시점: 지금은 배너·팝업 READ를 사용처가 없어도 항상 판정하지만, 공급자는 그 종류 참조가 있을 때만 불린다. 판정은 읽기다(`AdminPermissionEvaluator.allows:43` → `cache::snapshot` 지연 조회 — ADMIN은 스냅샷을 보지 않고, MANAGER는 캐시 미스 때 DB에서 적재해 캐시를 채우는 것이 유일한 부수 효과). 응답 결과는 같다. 게시글은 지금처럼 참조마다 `allowsBoard`.

**D4. 모음 `ImageUsageProviders`** — `media.service`의 `@Component`, 생성자에서 `List<ImageUsageProvider>`로 `EnumMap`을 만들고 **누락·중복이면 `IllegalStateException`**(메시지에 종류 이름). `Optional<ImageUsageProvider> find(String ownerTypeRaw)` — `ImageOwnerType.parse`가 실패하면 빈 값.
- **이유**: Q3. 싱글톤 빈의 생성자 검사라 애플리케이션 컨텍스트 시작이 실패한다 — 공급자 구현을 빼먹은 채 기동할 수 없다.
- **전제(출처)**: 싱글톤 빈은 기본적으로 컨텍스트 시작 때 즉시 생성된다(Spring Framework 참조 문서 "Lazy-initialized Beans", Boot 4.0.8 관리 버전). 저장소에 `spring.main.lazy-initialization`·`@Lazy`가 없다(2026-11-26 grep 0건). 누가 지연 초기화를 켜면 이 보장은 첫 사용 시점으로 밀린다 — F2 시험이 컨텍스트 시작으로 확인하므로 기본 설정의 보장만 주장한다.

**D5. `MediaService` 변경**
- `usages`: 참조를 원문 `ownerType`으로 묶고(순서 유지 `LinkedHashMap`) 공급자가 있는 종류는 `provider.labels(ids, auth)`, 없는 종류(Q4)는 `ownerType + " #" + ownerId`. 결과는 `refs` 순서대로 `Usage(원문 ownerType, ownerId, label)`.
- `describe`: 종류 이름 = 공급자 `kindName()` 또는 원문 `ownerType`. 나머지(중복 제거·5건·`외 N건`) 그대로. **DB·잠금 없음** — `delete()`의 잠금 순서(이미지 → 참조 → 카운터)는 바뀌지 않는다.
- `visibleScopes`: `ImageScope.allNames()` / `libraryNames()`. `selectableOnly` 필터는 `ImageScope.isLibrary(name)`.
- `requestedScopes`: `null`·공백·`ALL`(대소문자 무시) → 그대로. 그 밖은 `origin.toUpperCase(Locale.ROOT)`를 `ImageScope` 이름과 비교(값이 정확히 4개라 지금의 `switch`와 같은 입력 집합 — `" library "` 같은 공백 포함 값은 지금처럼 400). `BOARD`의 `+ "NOTICE"`는 지운다(Q1).
- 주입에서 `PostRepository`·`BannerRepository`·`PopupRepository`·`AdminPermissionEvaluator`가 빠지고 `ImageUsageProviders`가 들어온다.

**D6. 나머지 출처 판정 교체** — `ContentImageService.isLibraryScope`·`isOwnedScope`·`SCOPE_*`·`OWNER_*` 상수 삭제. 호출처(③·⑤)를 `ImageScope`·`ImageOwnerType`으로. `MediaResponse.origin`은 `scopeType` 원문(Q1 — `NOTICE` 접기 제거), `selectable = ImageScope.isLibrary(scopeType)`.

**D7. JPQL 리터럴 동기화 시험** — `ImageScopeTest`가 enum 이름 집합과 라이브러리 계열 집합을 고정하고, **`ContentImageRefRepository.existsPublishedPostRef`의 `@Query` 문자열을 리플렉션으로 읽어** 라이브러리 계열 리터럴 목록(`in ('LIBRARY', 'BANNER', 'POPUP')`, enum 선언 순서로 조립)과 `'POST'`·`'BOARD'`가 들어 있는지 단언한다. `BannerRepository`·`PopupRepository`의 `'BANNER'`·`'POPUP'`도 같은 방식으로 확인한다.
- **이유**: enum을 고치고 JPQL을 잊으면 공개 판정이 조용히 어긋난다(라이브러리 계열이 하나 늘었는데 공개 글에서 404). JPQL을 enum에서 조립하는 것은 `@Query` 상수식 제약으로 어렵고 쿼리 변경은 공개 노출 조건이라 범위 밖 — 시험으로 묶는다.

## 성공 기준

1. `src/main/java/com/cms/admin/media/**`에 `com.cms.admin.banner`·`popup`·`board` import가 0건.
2. `ContentImageService`에 `OWNER_*`·`SCOPE_*`·`isLibraryScope`·`isOwnedScope`가 없고, `src/main/java`에 `"NOTICE"` 출처 리터럴이 0건(`Board.NOTICE_KEY`·V11 마이그레이션의 게시판 키는 별개 — 출처가 아님).
3. `MediaDetailResponse.Usage`의 `ownerType`·`label`, 409 문구, `MediaResponse.origin`·`selectable`, `origin` 필터의 허용값·400이 기존과 같다(아래 고정 시험 + 기존 시험 통과).
4. 공급자 하나를 빼거나 겹치게 등록하면 기동이 실패한다(F2 시험).
5. 관련 시험(`admin.media`·`admin.contentimage`·`admin.banner`·`admin.popup`·`admin.board`·`publicweb.contentimage`·`publicweb.banner`·`publicweb.popup`·`*ConventionTest`) 통과. 정식 경로라 코드 리뷰 뒤 로컬 전체 시험(`-PbrowserTests=exclude`) 1회.

## 실패 모드와 고정 시험

| # | 실패 모드 | 고정 시험 |
|---|---|---|
| F1 | 권한 판정을 옮기다 권한 없는 MANAGER에게 배너·팝업·게시글 제목이 보인다(또는 반대로 권한자에게 숨겨진다, 다른 기능·다른 게시판 권한을 검사한다) | **새** `MediaLibraryApiIntegrationTest.usageLabelsFollowCallerPermissions` — 한 이미지를 배너·팝업·공지 게시판 글·**두 번째 게시판**(시험이 만들고 지움) 글이 함께 참조. 단계별로 권한을 더하며 상세 라벨을 본다: ⓪ `MEDIA` READ만 → `"배너 #id"`·`"팝업 #id"`·게시글 2건 모두 `"권한이 없는 게시판의 게시글"` ① + `BANNER` READ → 배너만 제목, 팝업은 `#id` ② `BANNER` 회수 + `POPUP` READ → 팝업만 제목 ③ + 공지 게시판 READ → 공지 글만 제목, 두 번째 게시판 글은 숨김 라벨. ADMIN은 전부 제목. **리팩터링 전 코드에서 먼저 통과시킨다**(특성 시험) |
| F2 | 공급자 누락·중복이 조용히 기본 라벨로 흘러간다 | **새** `ImageUsageProvidersTest` — `ApplicationContextRunner`(spring-boot-test)에 `ImageUsageProviders`와 가짜 공급자 빈을 등록해 3종 정상 → 시작 성공, 하나 빠짐 → 시작 실패(원인 `IllegalStateException`, 메시지에 빠진 종류), 같은 종류 둘 → 시작 실패. enum에 없는 원문은 `find` 빈 값. 실제 공급자 3개의 등록은 전체 컨텍스트를 쓰는 기존 통합 시험이 기동으로 확인한다 |
| F3 | enum 이름·속성과 DB 값·JPQL 리터럴이 어긋난다 | **새** `ImageScopeTest`·`ImageOwnerTypeTest`(D7 — 이름 집합, 값별 `isLibrary`·`isOwned`, JPQL 리터럴 동기화 경보) + **새** `MediaLibraryApiIntegrationTest.popupOwnedImageInPublicPost_isPublic`(팝업이 올린 이미지를 공개 공지에 넣으면 `/content-images/{id}` 익명 200 — 출처별 공개 결과 중 유일하게 비어 있던 `POPUP`. 나머지는 기존 `ContentImageIntegrationTest:278·322`(`BOARD` 같은/다른 게시판)·`MediaLibraryApiIntegrationTest:432`(`LIBRARY`)·:476(`BANNER`)) |
| F4 | enum에 없는 `owner_type`을 만나 `valueOf` 예외로 500이 난다 | **새** `MediaLibraryApiIntegrationTest.unknownOwnerTypeAndMissingOwners` — JDBC로 `owner_type='LEGACY'` 참조와, 행이 없는 배너 ID의 `BANNER` 참조 6건을 넣는다: 상세 200·라벨 `"LEGACY #id"`·`"배너 #id"`, 삭제 409 문구가 `"사용 중인 이미지는 삭제할 수 없습니다. 사용처: "`로 시작하고 `" 외 2건"`으로 끝나며, 그 사이 쉼표로 나뉜 항목이 정확히 5개이고 모두 넣은 7개(`"LEGACY #id"`·`"배너 #id"` 6개) 중 하나다. **순서는 단언하지 않는다** — 참조 조회에 정렬이 없다(`ContentImageRefRepository:39·46`). **리팩터링 전 코드에서 먼저 통과시킨다** |
| F5 | `origin` 필터의 입력 처리(대소문자·`ALL`·`BOARD`)가 바뀐다 | 기존 :264(WEIRD 400)·:418(MANAGER `BOARD` 빈 목록) + **새 단언**(기존 `boardOriginImagesAreAdminOnly`에 추가): ADMIN `origin=board`(소문자)가 게시판 이미지를 포함하고 `origin=all`이 전체와 같은 총건수, `origin=" library "` 400 |

## 작업 단계

1. 특성 시험 F1·F4·F5를 현재 코드에 추가하고 통과 확인(동작 고정).
2. `ImageScope`·`ImageOwnerType` + F3 시험 → `./gradlew compileJava`.
3. `ImageUsageProvider`·`ImageUsageProviders` + F2 시험.
4. 공급자 구현 3개(banner·popup·board).
5. `MediaService`(D5)·`MediaResponse` 교체.
6. 나머지 호출처(D6: `ContentImageService`·`MediaImageRemover`·`MediaImageSelector`·`MediaImageLookup`·`MediaImageRegistrar`·`BannerService`·`PopupService`·`PostService`·`PublicBannerService`·`PublicPopupService`·`PublicContentImageService`) 교체, 상수·판정 메서드 삭제. 시험의 문자열 호출(⑦)을 enum으로.
7. 관련 시험 → 성공 기준 1·2 grep 확인.
8. 실기(아래) → 문서: `admin/media`·`admin/contentimage` `CLAUDE.md`(출처 판정 위치·공급자 추가 방법), 루트 `CLAUDE.md` 지도표 문구 필요 시, `docs/deployment.md` 업로드 출처 문단에 배포 전 `NOTICE` 0건 확인 한 줄, `plan/README.md` 행 추가.

## 실기 검증 계획

일회용 MariaDB(포트 3399) + 앱(포트 8085). ADMIN으로 라이브러리 이미지 업로드 → 배너·팝업·공지 글에서 사용 → 미디어 관리 화면 상세 모달의 사용처 3줄 확인(스크린샷) → 삭제 시도 409 문구 확인 → MANAGER(MEDIA READ만)로 같은 상세 → 숨김 라벨 3종 확인 → 출처 필터 4종 화면 확인 → 정리. 화면 코드는 바꾸지 않으므로 회귀 확인 목적이다.

## 범위 밖

- 엔티티 필드 enum 매핑(`@Enumerated`)·JPQL 리터럴을 enum에서 조립하는 것(D1·D7).
- `contentimage ↔ media` 상호 참조, `ContentImageService → board` 의존.
- 화면(`manage.html`·`media-picker.js`)의 출처 이름 표시.
- 409 응답에 구조화 필드 추가.

## 구현 결과 (2026-11-27, 브랜치 `refactor/image-usage-provider`)

### 핵심 확정 사항
- 계획 v3 그대로 구현했다. 계획과 달라진 점은 하나다: `ContentImageRef`에 편의 생성자 `ContentImageRef(ImageOwnerType, …)`를 실제로 더했다(D2가 "필요하면"으로 열어 둔 것 — 배너·팝업 서비스가 참조 행을 만들 때 쓴다). 문자열 생성자는 그대로라 시험의 직접 생성 5곳은 바뀌지 않았다.
- 공급자 구현은 권한이 없으면 리포지토리를 부르지 않는다(배너·팝업). 결과 라벨은 옛 코드와 같다(옛 코드는 항상 조회한 뒤 권한으로 걸렀다).
- `MediaService` 주입에서 `PostRepository`·`BannerRepository`·`PopupRepository`·`AdminPermissionEvaluator`가 빠지고 `ImageUsageProviders`가 들어왔다. `describe`는 정적 메서드에서 인스턴스 메서드가 됐다(공급자 모음을 쓰므로).

### 구현 파일
- 새 파일: `contentimage/domain/ImageScope`·`ImageOwnerType`, `media/service/ImageUsageProvider`·`ImageUsageProviders`, `banner/service/BannerImageUsageProvider`, `popup/service/PopupImageUsageProvider`, `board/service/PostImageUsageProvider`
- 수정: `MediaService`·`MediaResponse`·`MediaImageRegistrar`·`MediaImageLookup`·`MediaImageRemover`·`MediaImageSelector`·`ContentImageService`(상수·판정 메서드 삭제, 인자 enum화)·`ContentImageRef`·`BannerService`·`PopupService`·`PostService`·`PublicBannerService`·`PublicPopupService`·`PublicContentImageService`
- 시험: 새 `ImageScopeTest`(F3)·`ImageUsageProvidersTest`(F2), `MediaLibraryApiIntegrationTest`에 특성 시험 3건(F1 `usageLabelsFollowCallerPermissions`·F4 `unknownOwnerTypeAndMissingOwners`·F3 `popupOwnedImageInPublicPost_isPublic`)과 F5 단언 추가, 문자열 호출을 enum으로(`PostServiceTest`·`BannerServiceTest`·`MediaConcurrencyIntegrationTest`)
- 문서: `admin/media`·`admin/contentimage`·`admin/board` `CLAUDE.md`, 루트 `CLAUDE.md` 지도표, `docs/deployment.md`(배포 전 `NOTICE` 0건 확인)

### 검증 결과
- **특성 시험 선행**: F1·F4·F5와 팝업 공개 시험을 리팩터링 전 코드에 먼저 넣어 `MediaLibraryApiIntegrationTest` 16건 통과를 확인했다(동작 고정).
- **관련 시험**: `admin.media`·`admin.contentimage`·`admin.banner`·`admin.popup`·`admin.board`·`publicweb.contentimage`·`publicweb.banner`·`publicweb.popup`·`*ConventionTest` — **68개 클래스, 661건 통과**(`-PbrowserTests=exclude`, 3분 32초). 로컬 전체 시험은 정식 경로 규칙대로 코드 리뷰·`master` 반영 뒤 1회 돌린다.
- **코드 리뷰**(`code-review-loop`, 2라운드): 기본 리뷰 지적 0건 → 위험 변경이라 실패 모드·초점을 붙인 적대적 리뷰 `approve`(지적 0건). 수용·기각·보류 모두 0건.
- **로컬 전체 시험**(`master` #332·#333 반영 후, `-PbrowserTests=exclude`): 323개 클래스, 3,316건 통과·실패 0·건너뜀 12(8분 44초). 화면을 바꾸지 않아 브라우저 시험은 PR CI `browser-test`에 맡긴다.
- **변이 실험 2건**: ① 팝업 공급자가 `POPUP` 대신 `BANNER` 권한을 보게 하면 `usageLabelsFollowCallerPermissions`가 "BANNER READ는 배너 제목만 연다"에서 실패 ② 게시글 공급자가 글의 게시판 대신 공지 게시판(ID 1) 권한을 보게 하면 "공지 게시판 READ는 그 게시판 글만 연다"에서 실패. 둘 다 되돌린 뒤 원본과 같음을 확인했다.
- **성공 기준 grep**: `media` → `banner·popup·board` import 0건, 옛 상수·판정 메서드 0건(main·test), `"NOTICE"` 출처 리터럴 0건(`Board.NOTICE_KEY`·V11 제외).
- **실기**(일회용 MariaDB 3399 + 앱 8085, PID 58588 기록·대조 후 종료): 실제 공급자 3개로 컨텍스트 기동(누락 검사 통과). 라이브러리 이미지 1장을 배너·팝업·공지 글·두 번째 게시판 글이 함께 쓰게 하고 — ① ADMIN 상세: 사용처 4건 모두 제목(`배너 · IUP 실기 배너` 등), 사용 중이라 삭제 버튼 숨김(스크린샷 `docs/screenshots/media/iup-01-admin-usages.png`), API 삭제 409 문구 `사용처: 배너 #1, 팝업 #1, 게시글 #1, 게시글 #2` ② MANAGER(`MEDIA`·`POPUP` READ + 공지 게시판 READ만): `배너 #1`·`팝업 · IUP 실기 팝업`·`게시글 · IUP 공지 글`·`권한이 없는 게시판의 게시글`(스크린샷 `iup-02-manager-usages.png`), `origin=BOARD` 빈 목록, 권한 없는 `/admin/api/banners` 403 ③ 되돌리기: 배너·팝업·게시글 삭제 204 → 삭제된 글의 참조가 남아 이미지 삭제는 여전히 409(기존 휴지통 규칙 그대로) → 일회용 DB에서 남은 참조를 지운 뒤 이미지 삭제 204, 카운터 0/0·이미지·참조 0행 ④ 앱 로그 ERROR 0건(의도한 409 경고 2건, favicon 404 경고).

### 이슈
- 관련 시험 첫 실행이 51초 만에 DB 시험 38건 실패 — 원인은 시험 도중 Docker Desktop이 꺼진 것(`Could not find a valid Docker environment`)이었고 코드와 무관했다. 사용자 승인(팀장 경유)으로 Docker를 다시 켠 뒤 같은 명령으로 전부 통과.
- 실기 중 ADMIN 2단계 등록 직후 재로그인에 설정 키가 필요한데 보관하지 않아, 일회용 DB에서 `member_totp` 행을 지우고 다시 등록했다. Playwright MCP의 `browser_run_code_unsafe`는 호출 사이에 `globalThis`를 유지하지 않고 scratchpad 파일도 읽지 못한다(허용 루트가 worktree뿐) — 등록부터 로그인 완료까지 한 호출에 넣어야 한다.

### 후속
- 없음(이슈로 만들 후속 과제를 발견하지 못했다).

