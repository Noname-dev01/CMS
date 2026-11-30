package com.cms.admin.media.service;

import com.cms.admin.contentimage.domain.ImageOwnerType;
import org.springframework.security.core.Authentication;

import java.util.Collection;
import java.util.Map;

/**
 * 이미지 사용처 한 종류의 표시 공급자(PLAN-image-usage-provider.md D3). 미디어 라이브러리 상세의 사용처 라벨과 사용 중 삭제(409)의 요약이 이것만 쓴다 —
 * 미디어 패키지는 배너·팝업·게시글을 직접 알지 않는다. 새 사용처를 더하면 그 도메인 패키지에 구현 빈을 하나 두고 {@link ImageOwnerType}에 값을
 * 더한다(빠지면 {@link ImageUsageProviders}가 기동을 막는다).
 *
 * <p><b>제목은 호출자가 그 소유자를 읽을 수 있을 때만</b> 보인다 — 권한 판정은 구현이 그 도메인의 규칙대로 한다(위임 권한 노출 경계).
 * 구현은 트랜잭션을 선언하지 않고 호출자(상세 조회의 읽기 전용 트랜잭션)에 참여한다.
 */
public interface ImageUsageProvider {

    ImageOwnerType ownerType();

    /** 409 요약에 쓰는 종류 이름(예: "배너"). DB를 보지 않는다 — 삭제 트랜잭션의 잠금 순서에 끼어들지 않는다. */
    String kindName();

    /**
     * 각 소유자 ID의 표시 이름. 호출자가 볼 수 없거나 소유자 행이 없으면 제목 없는 대체 라벨을 준다. 반환 맵은 {@code ownerIds}의 모든 ID를 담는다.
     *
     * @param ownerIds 비어 있지 않은 소유자 ID 모음(중복 없음)
     */
    Map<Long, String> labels(Collection<Long> ownerIds, Authentication authentication);
}
