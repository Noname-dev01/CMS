package com.cms.admin.contentimage.domain;

import java.util.Optional;

/**
 * 이미지를 참조하는 콘텐츠 종류({@code content_image_ref.owner_type}, PLAN-image-usage-provider.md D2). 이름이 곧 DB 값이고 JPQL 리터럴
 * ({@code 'POST'}·{@code 'BANNER'}·{@code 'POPUP'})과 같아야 한다. 엔티티·리포지토리는 {@code String}을 그대로 쓰고 서비스 경계에서 {@link #name()}으로 넘긴다.
 *
 * <p>값을 더하면 그 종류의 사용처 표시 공급자({@code ImageUsageProvider})도 함께 등록해야 한다 — 빠지면 애플리케이션이 기동하지 않는다.
 */
public enum ImageOwnerType {

    /** 게시글 본문(공지도 공지 게시판의 게시글). */
    POST,
    /** 공개 메인 배너 — 소유자 테이블에 이미지 컬럼을 두지 않는다(PLAN-media-library.md D4). */
    BANNER,
    /** 공개 메인 팝업(이미지형). */
    POPUP;

    /** DB 원문(대소문자 그대로)을 해석한다. 없거나 enum에 없는 값이면 빈 값. */
    public static Optional<ImageOwnerType> parse(String ownerType) {
        if (ownerType == null) {
            return Optional.empty();
        }
        for (ImageOwnerType type : values()) {
            if (type.name().equals(ownerType)) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }
}
