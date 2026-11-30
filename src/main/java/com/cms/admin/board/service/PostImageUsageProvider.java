package com.cms.admin.board.service;

import com.cms.admin.board.domain.Post;
import com.cms.admin.board.repository.PostRepository;
import com.cms.admin.contentimage.domain.ImageOwnerType;
import com.cms.admin.media.service.ImageUsageProvider;
import com.cms.admin.permission.AdminPermissionEvaluator;
import com.cms.admin.permission.PermissionAction;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/**
 * 미디어 라이브러리 사용처의 게시글 표시 — 제목은 호출자가 <b>그 글의 게시판</b> 읽기 권한일 때만 보이고, 아니면 게시판도 ID도 드러내지 않는 고정 문구다
 * (PLAN-media-library.md D3). 409 요약은 종류·ID만 싣는다.
 */
@Component
@RequiredArgsConstructor
public class PostImageUsageProvider implements ImageUsageProvider {

    static final String HIDDEN_POST_LABEL = "권한이 없는 게시판의 게시글";

    private final PostRepository postRepository;
    private final AdminPermissionEvaluator permissionEvaluator;

    @Override
    public ImageOwnerType ownerType() {
        return ImageOwnerType.POST;
    }

    @Override
    public String kindName() {
        return "게시글";
    }

    @Override
    public Map<Long, String> labels(Collection<Long> ownerIds, Authentication authentication) {
        Map<Long, Post> posts = new HashMap<>();
        for (Post post : postRepository.findAllById(ownerIds)) {
            posts.put(post.getId(), post);
        }
        Map<Long, String> labels = new HashMap<>();
        for (Long id : ownerIds) {
            Post post = posts.get(id);
            labels.put(id, post != null && permissionEvaluator.allowsBoard(authentication, post.getBoardId(), PermissionAction.READ)
                    ? "게시글 · " + post.getTitle()
                    : HIDDEN_POST_LABEL);
        }
        return labels;
    }
}
