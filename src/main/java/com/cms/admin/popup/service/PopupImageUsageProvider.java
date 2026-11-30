package com.cms.admin.popup.service;

import com.cms.admin.contentimage.domain.ImageOwnerType;
import com.cms.admin.media.service.ImageUsageProvider;
import com.cms.admin.permission.AdminFeature;
import com.cms.admin.permission.AdminPermissionEvaluator;
import com.cms.admin.permission.PermissionAction;
import com.cms.admin.popup.domain.Popup;
import com.cms.admin.popup.repository.PopupRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/** 미디어 라이브러리 사용처의 팝업 표시 — 제목은 호출자가 {@code POPUP} 읽기 권한일 때만 보인다(PLAN-media-library.md D3). */
@Component
@RequiredArgsConstructor
public class PopupImageUsageProvider implements ImageUsageProvider {

    private final PopupRepository popupRepository;
    private final AdminPermissionEvaluator permissionEvaluator;

    @Override
    public ImageOwnerType ownerType() {
        return ImageOwnerType.POPUP;
    }

    @Override
    public String kindName() {
        return "팝업";
    }

    @Override
    public Map<Long, String> labels(Collection<Long> ownerIds, Authentication authentication) {
        boolean canSee = permissionEvaluator.allows(authentication, AdminFeature.POPUP, PermissionAction.READ);
        Map<Long, String> titles = new HashMap<>();
        if (canSee) {
            for (Popup popup : popupRepository.findAllById(ownerIds)) {
                titles.put(popup.getId(), popup.getTitle());
            }
        }
        Map<Long, String> labels = new HashMap<>();
        for (Long id : ownerIds) {
            String title = titles.get(id);
            labels.put(id, title != null ? "팝업 · " + title : "팝업 #" + id);
        }
        return labels;
    }
}
