package com.cms.admin.media.service;

import com.cms.admin.contentimage.domain.ImageOwnerType;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 소유자 종류별 사용처 표시 공급자 모음(PLAN-image-usage-provider.md D4). 생성 시점에 {@link ImageOwnerType}의 모든 값에 공급자가 정확히 하나씩
 * 있는지 검사한다 — 빠지거나 겹치면 예외로 컨텍스트 시작이 실패해, 새 사용처를 공급자 없이 기동할 수 없다(싱글톤 즉시 초기화 전제 — 지연 초기화 설정이 없다).
 */
@Component
public class ImageUsageProviders {

    private final Map<ImageOwnerType, ImageUsageProvider> byType = new EnumMap<>(ImageOwnerType.class);

    public ImageUsageProviders(List<ImageUsageProvider> providers) {
        for (ImageUsageProvider provider : providers) {
            ImageUsageProvider previous = byType.putIfAbsent(provider.ownerType(), provider);
            if (previous != null) {
                throw new IllegalStateException("이미지 사용처 공급자가 겹칩니다: " + provider.ownerType() + " ("
                        + previous.getClass().getName() + ", " + provider.getClass().getName() + ")");
            }
        }
        List<ImageOwnerType> missing = Arrays.stream(ImageOwnerType.values()).filter(type -> !byType.containsKey(type)).toList();
        if (!missing.isEmpty()) {
            throw new IllegalStateException("이미지 사용처 공급자가 없는 소유자 종류: " + missing);
        }
    }

    /** DB 원문 소유자 종류의 공급자. enum에 없는 값이면 빈 값 — 호출자가 원문으로 표시한다. */
    public Optional<ImageUsageProvider> find(String ownerType) {
        return ImageOwnerType.parse(ownerType).map(byType::get);
    }
}
