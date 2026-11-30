package com.cms.admin.contentimage.domain;

import com.cms.admin.banner.repository.BannerRepository;
import com.cms.admin.contentimage.repository.ContentImageRefRepository;
import com.cms.admin.popup.repository.PopupRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 출처·소유자 enum이 DB 값과 JPQL 리터럴에 묶여 있음을 고정한다(PLAN-image-usage-provider.md D7·F3). JPQL 검사는 의미 검증이 아니라
 * "enum을 고치면 쿼리도 고치라"는 동기화 경보다 — 공개 판정의 의미는 공개 이미지 통합 시험이 지킨다.
 */
class ImageScopeTest {

    @Test
    @DisplayName("출처 값과 속성: 이름이 DB 값이고 라이브러리 계열은 LIBRARY·BANNER·POPUP, 소유 출처는 BANNER·POPUP이다")
    void scopeNamesAndAttributes() {
        assertThat(Arrays.stream(ImageScope.values()).map(Enum::name)).containsExactly("BOARD", "LIBRARY", "BANNER", "POPUP");
        assertThat(ImageScope.BOARD.isLibrary()).isFalse();
        assertThat(ImageScope.BOARD.isOwned()).isFalse();
        assertThat(ImageScope.LIBRARY.isLibrary()).isTrue();
        assertThat(ImageScope.LIBRARY.isOwned()).as("라이브러리 직접 업로드는 소유자 삭제가 날리지 않는다").isFalse();
        assertThat(ImageScope.BANNER.isLibrary()).isTrue();
        assertThat(ImageScope.BANNER.isOwned()).isTrue();
        assertThat(ImageScope.POPUP.isLibrary()).isTrue();
        assertThat(ImageScope.POPUP.isOwned()).isTrue();
        assertThat(ImageScope.libraryNames()).containsExactlyInAnyOrder("LIBRARY", "BANNER", "POPUP");
        assertThat(ImageScope.allNames()).containsExactlyInAnyOrder("BOARD", "LIBRARY", "BANNER", "POPUP");
    }

    @Test
    @DisplayName("DB 원문 판정: 대소문자가 다르거나 enum에 없는 값(옛 NOTICE 포함)·null은 어느 계열도 아니다")
    void rawScopeParsing() {
        assertThat(ImageScope.isLibrary("LIBRARY")).isTrue();
        assertThat(ImageScope.isLibrary("BOARD")).isFalse();
        assertThat(ImageScope.isLibrary("library")).isFalse();
        assertThat(ImageScope.isLibrary("NOTICE")).isFalse();
        assertThat(ImageScope.isLibrary(null)).isFalse();
        assertThat(ImageScope.isOwned("BANNER")).isTrue();
        assertThat(ImageScope.isOwned("LIBRARY")).isFalse();
        assertThat(ImageScope.isOwned("WEIRD")).isFalse();
        assertThat(ImageScope.parse("POPUP")).contains(ImageScope.POPUP);
        assertThat(ImageScope.parse("NOTICE")).isEmpty();
    }

    @Test
    @DisplayName("소유자 종류: 이름이 DB 값(POST·BANNER·POPUP)이고 원문 해석은 대소문자를 구분하며 모르는 값은 빈 값이다")
    void ownerTypeNames() {
        assertThat(Arrays.stream(ImageOwnerType.values()).map(Enum::name)).containsExactly("POST", "BANNER", "POPUP");
        assertThat(ImageOwnerType.parse("BANNER")).contains(ImageOwnerType.BANNER);
        assertThat(ImageOwnerType.parse("banner")).isEmpty();
        assertThat(ImageOwnerType.parse("LEGACY")).isEmpty();
        assertThat(ImageOwnerType.parse(null)).isEmpty();
    }

    @Test
    @DisplayName("JPQL 동기화 경보: 공개 판정 쿼리의 라이브러리 계열 리터럴 목록·POST·BOARD, 배너·팝업 쿼리의 소유자 리터럴이 enum과 같다")
    void jpqlLiteralsMatchEnums() {
        String libraryLiteral = Arrays.stream(ImageScope.values()).filter(ImageScope::isLibrary)
                .map(scope -> "'" + scope.name() + "'").collect(Collectors.joining(", ", "in (", ")"));
        String publishedRef = queryOf(ContentImageRefRepository.class, "existsPublishedPostRef");
        assertThat(publishedRef)
                .contains("i.scopeType " + libraryLiteral)
                .contains("i.scopeType = '" + ImageScope.BOARD.name() + "'")
                .contains("r.ownerType = '" + ImageOwnerType.POST.name() + "'");

        assertThat(queries(BannerRepository.class)).isNotEmpty()
                .allSatisfy(query -> assertThat(query).doesNotContain("r.ownerType = 'POPUP'"))
                .anySatisfy(query -> assertThat(query).contains("r.ownerType = '" + ImageOwnerType.BANNER.name() + "'"));
        assertThat(queries(PopupRepository.class)).isNotEmpty()
                .anySatisfy(query -> assertThat(query).contains("r.ownerType = '" + ImageOwnerType.POPUP.name() + "'"));
    }

    private static String queryOf(Class<?> repository, String methodName) {
        for (Method method : repository.getDeclaredMethods()) {
            Query query = method.getAnnotation(Query.class);
            if (method.getName().equals(methodName) && query != null) {
                return query.value();
            }
        }
        throw new AssertionError(repository.getSimpleName() + "." + methodName + "의 @Query를 찾지 못했다");
    }

    private static List<String> queries(Class<?> repository) {
        return Arrays.stream(repository.getDeclaredMethods())
                .map(method -> method.getAnnotation(Query.class))
                .filter(query -> query != null && query.value().contains("r.ownerType"))
                .map(Query::value)
                .toList();
    }
}
