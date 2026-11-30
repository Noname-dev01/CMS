package com.cms.admin.contentimage.domain;

import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 이미지 업로드 출처({@code content_image.scope_type}) — 출처 목록과 판정의 유일한 원본이다(PLAN-image-usage-provider.md D1).
 *
 * <p>이름이 곧 DB 값이고 JPQL 리터럴(`ContentImageRefRepository.existsPublishedPostRef`의 {@code 'BOARD'}·{@code in ('LIBRARY', 'BANNER', 'POPUP')})과
 * 같아야 한다 — 값·속성을 바꾸면 그 쿼리도 함께 고친다({@code ImageScopeTest}가 동기화를 확인한다). 엔티티 필드는 {@code String} 그대로라
 * enum에 없는 DB 값이 있어도 행 로딩은 실패하지 않는다(문자열 판정은 {@code false}).
 */
public enum ImageScope {

    /** 게시판 편집기 업로드(scope_id = 게시판 ID). 그 게시판의 글에만 넣을 수 있다. */
    BOARD(false, false),
    /** 미디어 라이브러리 직접 업로드. 소유자 삭제가 날리지 않는다. */
    LIBRARY(true, false),
    /** 배너에서 직접 올림 — 마지막 소유자와 함께 사라진다. */
    BANNER(true, true),
    /** 팝업에서 직접 올림 — 마지막 소유자와 함께 사라진다. */
    POPUP(true, true);

    private static final Set<String> LIBRARY_NAMES = Arrays.stream(values()).filter(ImageScope::isLibrary)
            .map(Enum::name).collect(Collectors.toUnmodifiableSet());
    private static final Set<String> ALL_NAMES = Arrays.stream(values()).map(Enum::name).collect(Collectors.toUnmodifiableSet());

    private final boolean library;
    private final boolean owned;

    ImageScope(boolean library, boolean owned) {
        this.library = library;
        this.owned = owned;
    }

    /** 라이브러리 계열 — 게시판 권한이 아니라 미디어 라이브러리 권한({@code MEDIA})이 지키고, 어느 곳에서나 고를 수 있다(scope_id NULL). */
    public boolean isLibrary() {
        return library;
    }

    /** 소유 출처 — 소유자(배너·팝업)와 함께 태어나고 마지막 소유자와 함께 사라진다. */
    public boolean isOwned() {
        return owned;
    }

    /** DB 원문(대소문자 그대로)을 해석한다. 없거나 enum에 없는 값이면 빈 값. */
    public static Optional<ImageScope> parse(String scopeType) {
        if (scopeType == null) {
            return Optional.empty();
        }
        for (ImageScope scope : values()) {
            if (scope.name().equals(scopeType)) {
                return Optional.of(scope);
            }
        }
        return Optional.empty();
    }

    public static boolean isLibrary(String scopeType) {
        return parse(scopeType).map(ImageScope::isLibrary).orElse(false);
    }

    public static boolean isOwned(String scopeType) {
        return parse(scopeType).map(ImageScope::isOwned).orElse(false);
    }

    /** 라이브러리 계열 출처의 DB 값 집합(검색 조건용). */
    public static Set<String> libraryNames() {
        return LIBRARY_NAMES;
    }

    /** 모든 출처의 DB 값 집합(검색 조건용). */
    public static Set<String> allNames() {
        return ALL_NAMES;
    }
}
