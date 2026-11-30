package com.cms.admin.banner.service;

import com.cms.admin.banner.domain.Banner;
import com.cms.admin.banner.repository.BannerRepository;
import com.cms.admin.contentimage.domain.ImageOwnerType;
import com.cms.admin.media.service.ImageUsageProvider;
import com.cms.admin.permission.AdminFeature;
import com.cms.admin.permission.AdminPermissionEvaluator;
import com.cms.admin.permission.PermissionAction;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/** 미디어 라이브러리 사용처의 배너 표시 — 제목은 호출자가 {@code BANNER} 읽기 권한일 때만 보인다(PLAN-media-library.md D3). */
@Component
@RequiredArgsConstructor
public class BannerImageUsageProvider implements ImageUsageProvider {

    private final BannerRepository bannerRepository;
    private final AdminPermissionEvaluator permissionEvaluator;

    @Override
    public ImageOwnerType ownerType() {
        return ImageOwnerType.BANNER;
    }

    @Override
    public String kindName() {
        return "배너";
    }

    @Override
    public Map<Long, String> labels(Collection<Long> ownerIds, Authentication authentication) {
        boolean canSee = permissionEvaluator.allows(authentication, AdminFeature.BANNER, PermissionAction.READ);
        Map<Long, String> titles = new HashMap<>();
        if (canSee) {
            for (Banner banner : bannerRepository.findAllById(ownerIds)) {
                titles.put(banner.getId(), banner.getTitle());
            }
        }
        Map<Long, String> labels = new HashMap<>();
        for (Long id : ownerIds) {
            String title = titles.get(id);
            labels.put(id, title != null ? "배너 · " + title : "배너 #" + id);
        }
        return labels;
    }
}
