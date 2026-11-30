package com.cms.admin.board.service;

import com.cms.admin.board.domain.Board;
import com.cms.admin.board.domain.Post;
import com.cms.admin.board.dto.request.PostCreateRequest;
import com.cms.admin.board.dto.request.PostPublishPeriodRequest;
import com.cms.admin.board.dto.request.PostSearchRequest;
import com.cms.admin.board.dto.request.PostUpdateRequest;
import com.cms.admin.board.dto.response.DeletedPostPageResponse;
import com.cms.admin.board.dto.response.DeletedPostSummaryResponse;
import com.cms.admin.board.dto.response.PostPageResponse;
import com.cms.admin.board.dto.response.PostResponse;
import com.cms.admin.board.dto.response.PostSummaryResponse;
import com.cms.admin.board.repository.BoardRepository;
import com.cms.admin.board.repository.PostAttachmentRepository;
import com.cms.admin.board.repository.PostRepository;
import com.cms.admin.contentimage.domain.ImageOwnerType;
import com.cms.admin.contentimage.domain.ImageScope;
import com.cms.admin.contentimage.service.ContentImageService;
import com.cms.admin.contentimage.service.ContentImageThumbnailService;
import com.cms.admin.log.annotation.AdminActionLogged;
import com.cms.admin.log.constant.AdminActionTypes;
import com.cms.common.exception.ConflictException;
import com.cms.common.exception.InvalidRequestException;
import com.cms.common.exception.ResourceNotFoundException;
import com.cms.common.html.ContentBodyPolicy;
import com.cms.common.html.SanitizedHtml;
import com.cms.config.auth.AdminSecurityService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Set;

/**
 * 게시글 관리(PLAN-board.md 쟁점 7). 공지({@code NoticeService})와 같은 구조 — 본문은 {@link ContentBodyPolicy}로 정리하고, 게시판별 권한은
 * 핸들러의 {@code @RequireBoardPermission}이 판정한다(서비스는 권한이 아니라 대상의 존재·소속만 본다).
 *
 * <p>잠금: 생성은 게시판 행 {@code FOR SHARE}(게시판 삭제의 {@code FOR UPDATE}와 직렬화 — 삭제 검사 직후 생기는 고아 게시글 방지),
 * 수정·삭제는 게시글 행 {@code FOR UPDATE}. 모든 조회는 경로의 게시판 소속을 함께 확인해(IDOR) 다른 게시판의 글은 같은 404다.
 *
 * <p><b>상단 고정</b>(PLAN-board-definition.md PR 3 D3-4): 요청이 {@code pinned=true}이면 게시판을 처음부터 {@code FOR UPDATE}로 잡고(읽은 뒤
 * 공유 잠금에서 올리면 교착) 그 잠금 뒤에 고정 개수를 센다. {@code FOR SHARE}끼리는 서로 막지 않아 상한 직전의 동시 고정이 상한을 넘기 때문이다.
 * 잠금 순서는 게시글 X → 게시판 X/S로 기존과 같은 방향이다. 개수 COUNT가 직렬화된 앞 고정을 반드시 보도록 {@link #createPost}·{@link #updatePost}는
 * {@code READ_COMMITTED}로 실행되는 <b>최상위 트랜잭션 진입점</b>이다(호출자는 컨트롤러뿐 — 다른 트랜잭션 안에서 부르면 격리 수준 설정이
 * 무시돼 REPEATABLE READ 스냅샷이 오래된 개수를 볼 수 있으므로 그렇게 부르지 않는다. {@code SiteService}와 같은 규약).
 */
@Service
@RequiredArgsConstructor
public class PostService {

    /** 목록 페이지 크기 상한 — 공지 목록과 같다. */
    private static final int MAX_PAGE_SIZE = 100;

    static final String BOARD_NOT_FOUND = "게시판을 찾을 수 없습니다.";
    static final String POST_NOT_FOUND = "게시글을 찾을 수 없습니다.";
    static final String DELETED_POST_NOT_FOUND = "삭제된 게시글을 찾을 수 없습니다.";
    static final String COVER_NOT_IN_BODY = "대표 이미지는 본문에 들어 있는 이미지 중에서 골라야 합니다.";

    private final PostRepository postRepository;
    private final PostAttachmentRepository postAttachmentRepository;
    private final BoardRepository boardRepository;
    private final ContentImageService contentImageService;
    private final ContentImageThumbnailService thumbnailService;
    private final AdminSecurityService adminSecurityService;
    private final Clock clock;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    @AdminActionLogged(actionType = AdminActionTypes.POST_CREATE, targetType = "POST", targetIdExpression = "id")
    public PostResponse createPost(Long boardId, PostCreateRequest request) {
        String authorId = requireCurrentAdminUserId();
        String title = requireNonBlank(request.getTitle(), "제목은 공백일 수 없습니다.");
        SanitizedHtml content = ContentBodyPolicy.sanitize(request.getContent(), request.getContentFormat());
        boolean useYn = request.getUseYn() == null || request.getUseYn();
        boolean pinned = Boolean.TRUE.equals(request.getPinned());
        PostPublishPeriodRequest.Period period = request.getPublishPeriod() != null
                ? request.getPublishPeriod().toPeriod()
                : new PostPublishPeriodRequest.Period(null, null);

        // 게시판 행 잠금 — 삭제된 게시판이면 404, 이 트랜잭션이 끝날 때까지 게시판 삭제·수정(FOR UPDATE)이 기다린다.
        // 고정하는 글이면 공유가 아니라 배타 잠금(고정 개수 판정을 직렬화)
        Board board = lockBoard(boardId, pinned);
        requireWritable(board);
        requirePeriodAllowed(board, period);
        if (pinned) {
            requirePinAllowed(board);
        }

        LocalDateTime now = LocalDateTime.now(clock);
        Post saved = postRepository.save(
                Post.builder()
                        .boardId(boardId)
                        .title(title)
                        .content(content.html())
                        .useYn(useYn)
                        .pinned(pinned)
                        .deleted(false)
                        .authorId(authorId)
                        .createDate(now)
                        .updateDate(now)
                        .updaterId(authorId)
                        .publishStart(period.start())
                        .publishEnd(period.end())
                        .build()
        );
        Set<Long> refs = contentImageService.replaceRefs(ImageOwnerType.POST, saved.getId(),
                ImageScope.BOARD, boardId, content.imageIds(), Boolean.TRUE.equals(board.getBodyImageYn()));
        if (request.getCoverImageId() != null) {
            applyCoverImage(saved, request.getCoverImageId(), refs);
        }

        return PostResponse.from(saved, now);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    @AdminActionLogged(actionType = AdminActionTypes.POST_UPDATE, targetType = "POST", targetIdExpression = "id")
    public PostResponse updatePost(Long boardId, Long postId, PostUpdateRequest request) {
        if (request.getTitle() == null && request.getContent() == null && request.getUseYn() == null
                && request.getPinned() == null && request.getPublishPeriod() == null && !request.hasCoverImageId()) {
            throw new InvalidRequestException("변경할 필드가 없습니다.");
        }
        // 기간 검증은 잠금 전에 — 400이 행 잠금을 쥔 채 나가지 않게 한다. 객체가 있으면 시작·종료를 통째로 교체한다(null = 그쪽 열림).
        PostPublishPeriodRequest.Period period = request.getPublishPeriod() != null
                ? request.getPublishPeriod().toPeriod()
                : null;
        // 현재 사용자도 잠금 전에 — 403이 행 잠금을 쥔 채 나가지 않게 한다
        String updaterId = requireCurrentAdminUserId();

        // 고정하려는 요청이면(현재 값과 무관) 게시판을 처음부터 배타 잠금 — 읽은 뒤 승격하면 교착한다
        boolean pinRequested = Boolean.TRUE.equals(request.getPinned());
        LockedPost locked = lockPostForWrite(boardId, postId, pinRequested);
        Post target = locked.post();
        Board board = locked.board();
        requirePeriodAllowed(board, period);
        // 새로 고정하는 경우만 판정한다 — 이미 고정된 글에 true를 다시 보내는 것과 해제는 개수가 늘지 않아 통과(상한을 낮춘 뒤에도)
        if (pinRequested && !Boolean.TRUE.equals(target.getPinned())) {
            requirePinAllowed(board);
        }

        String title = request.getTitle() != null
                ? requireNonBlank(request.getTitle(), "제목은 공백일 수 없습니다.")
                : null;
        SanitizedHtml content = request.getContent() != null
                ? ContentBodyPolicy.sanitize(request.getContent(), request.getContentFormat())
                : null;

        LocalDateTime now = LocalDateTime.now(clock);
        target.update(title, content != null ? content.html() : null, request.getUseYn(), request.getPinned(), updaterId, now);
        if (period != null) {
            target.changePublishPeriod(period.start(), period.end());
        }
        Set<Long> refs = null;
        if (content != null) {
            // 게시글 행 잠금 안에서 본문과 참조를 함께 바꾼다 — 같은 게시글의 동시 저장이 직렬화된다
            refs = contentImageService.replaceRefs(ImageOwnerType.POST, target.getId(),
                    ImageScope.BOARD, boardId, content.imageIds(), Boolean.TRUE.equals(board.getBodyImageYn()));
        }
        // 대표 이미지(PR 5 D3): 키가 있으면 그 값(null = 해제)이 우선이고, 키 없이 본문만 바뀌었을 때는 저장 시점의 현재 대표가 새 참조에 남아 있는지로
        // 자동 해제를 정한다 — 낡은 화면이 보낸 값이 아니라 DB 값 기준이라 다른 관리자가 그 사이 바꾼 대표를 덮어쓰지 않는다
        if (request.hasCoverImageId()) {
            if (request.getCoverImageId() == null) {
                target.changeCoverImage(null);
            } else {
                Set<Long> current = refs != null
                        ? refs
                        : contentImageService.findReferencedImageIds(ImageOwnerType.POST, target.getId());
                applyCoverImage(target, request.getCoverImageId(), current);
            }
        } else if (refs != null && target.getCoverImageId() != null && !refs.contains(target.getCoverImageId())) {
            target.changeCoverImage(null);
        }

        return PostResponse.from(target, now);
    }

    @Transactional
    @AdminActionLogged(actionType = AdminActionTypes.POST_DELETE, targetType = "POST", targetIdExpression = "id")
    public PostResponse deletePost(Long boardId, Long postId) {
        String updaterId = requireCurrentAdminUserId();
        Post target = lockPost(boardId, postId);

        // 첨부가 남아 있으면 삭제를 차단한다 — 게시글 소프트 삭제는 API로 도달 불가능해지므로 그 상태에서 첨부만 남으면 영구 오펀이 된다
        // (공지와 같은 규칙). 관리자가 첨부를 먼저 모두 삭제해야 한다.
        if (postAttachmentRepository.countByPostId(postId) > 0) {
            throw new ConflictException("첨부파일이 남아있어 삭제할 수 없습니다. 첨부를 먼저 삭제해주세요.");
        }

        LocalDateTime now = LocalDateTime.now(clock);
        target.softDelete(updaterId, now);

        return PostResponse.from(target, now);
    }

    /**
     * 삭제된 글 복원(PLAN-post-trash.md D3·D4). 항상 비노출·고정 해제로 되살린다({@link Post#restore}).
     *
     * <p><b>첫 DB 문장은 게시글 잠금 읽기여야 한다</b> — 앞에 일관 읽기를 두면 {@code innodb_snapshot_isolation=ON}에서 동시 복원의 늦은 쪽이
     * 404가 아니라 오류 1020(→409)을 받는다. 현재 사용자는 보안 컨텍스트에서 읽는 값이라 DB 문장이 아니다. 그다음 게시판 행 {@code FOR SHARE}
     * (게시글 X → 게시판 S, 수정과 같은 방향) — 삭제된 게시판이면 404(게시판 복원 API가 없다)이고, 게시판 삭제와 쓰기 중지 전환과 직렬화된다.
     * 쓰기 중지 게시판은 400(복원도 게시판에 글을 되돌리는 쓰기다). 고정 개수 판정이 없어 게시판 배타 잠금·{@code READ_COMMITTED}가 필요 없다.
     */
    @Transactional
    @AdminActionLogged(actionType = AdminActionTypes.POST_RESTORE, targetType = "POST", targetIdExpression = "id")
    public PostResponse restorePost(Long boardId, Long postId) {
        String updaterId = requireCurrentAdminUserId();
        Post target = postRepository.findByIdAndBoardIdAndDeletedTrueForUpdate(postId, boardId)
                .orElseThrow(() -> new ResourceNotFoundException(DELETED_POST_NOT_FOUND));
        Board board = lockBoard(boardId, false);
        requireWritable(board);

        LocalDateTime now = LocalDateTime.now(clock);
        target.restore(updaterId, now);

        return PostResponse.from(target, now);
    }

    /** 휴지통 목록 — 삭제된 게시판이면 404. 정렬은 삭제 시각 내림차순 고정이고 페이지 크기는 관리 목록과 같은 상한으로 줄인다. */
    @Transactional(readOnly = true)
    public DeletedPostPageResponse getDeletedPosts(Long boardId, Pageable pageable) {
        requireBoard(boardId);
        Pageable effectivePageable = PageRequest.of(pageable.getPageNumber(), Math.min(pageable.getPageSize(), MAX_PAGE_SIZE));

        Page<Post> page = postRepository.searchDeleted(boardId, effectivePageable);

        return DeletedPostPageResponse.builder()
                .content(page.getContent().stream().map(DeletedPostSummaryResponse::from).toList())
                .page(page.getNumber())
                .size(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .last(page.isLast())
                .build();
    }

    @Transactional(readOnly = true)
    public PostResponse getPost(Long boardId, Long postId) {
        requireBoard(boardId);
        Post post = postRepository.findByIdAndBoardIdAndDeletedFalse(postId, boardId)
                .orElseThrow(() -> new ResourceNotFoundException(POST_NOT_FOUND));
        return PostResponse.from(post, LocalDateTime.now(clock));
    }

    @Transactional(readOnly = true)
    public PostPageResponse getPosts(Long boardId, PostSearchRequest request, Pageable pageable) {
        requireBoard(boardId);
        Pageable effectivePageable = pageable.getPageSize() > MAX_PAGE_SIZE
                ? PageRequest.of(pageable.getPageNumber(), MAX_PAGE_SIZE, pageable.getSort())
                : pageable;

        Page<Post> page = postRepository.searchPosts(boardId, request, effectivePageable);
        LocalDateTime now = LocalDateTime.now(clock);

        return PostPageResponse.builder()
                .content(page.getContent().stream().map(post -> PostSummaryResponse.from(post, now)).toList())
                .page(page.getNumber())
                .size(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .last(page.isLast())
                .build();
    }

    /** 게시글 행을 잠그고(FOR UPDATE) 게시판이 삭제되지 않았는지 확인한다. 소속이 다른 글·삭제된 글·삭제된 게시판은 같은 404. */
    private Post lockPost(Long boardId, Long postId) {
        Post target = postRepository.findByIdAndBoardIdAndDeletedFalseForUpdate(postId, boardId)
                .orElseThrow(() -> new ResourceNotFoundException(POST_NOT_FOUND));
        requireBoard(boardId);
        return target;
    }

    /**
     * 수정용 잠금 — 게시글 행 {@code FOR UPDATE} → 게시판 행 {@code FOR SHARE} 후 쓰기 중지면 400. 게시판 공유 잠금이 쓰기 중지 전환(게시판
     * {@code FOR UPDATE})과 진행 중 수정을 직렬화한다(PLAN-board-definition.md §4 D5). 게시판 쪽 잠금(PATCH·삭제)은 게시글 행을 잠그지 않아
     * 순환이 없고, 이미지 참조 교체보다 먼저 잡아 이미지 잠금과도 순환하지 않는다. 삭제는 판정이 없어 {@link #lockPost}를 그대로 쓴다.
     */
    private LockedPost lockPostForWrite(Long boardId, Long postId, boolean exclusiveBoard) {
        Post target = postRepository.findByIdAndBoardIdAndDeletedFalseForUpdate(postId, boardId)
                .orElseThrow(() -> new ResourceNotFoundException(POST_NOT_FOUND));
        Board board = lockBoard(boardId, exclusiveBoard);
        requireWritable(board);
        return new LockedPost(target, board);
    }

    /**
     * 게시판 행 잠금 — 기본은 공유({@code FOR SHARE}, 게시판 PATCH·삭제와 직렬화). 상단 고정으로 개수 판정이 필요한 쓰기는 배타
     * ({@code FOR UPDATE})로 잡아 같은 게시판의 다른 고정 쓰기와 직렬화한다. 삭제된 게시판이면 404.
     */
    private Board lockBoard(Long boardId, boolean exclusive) {
        return (exclusive
                ? boardRepository.findByIdAndDeletedFalseForUpdate(boardId)
                : boardRepository.findByIdAndDeletedFalseForShare(boardId))
                .orElseThrow(() -> new ResourceNotFoundException(BOARD_NOT_FOUND));
    }

    /**
     * 새로 고정하는 쓰기의 판정 — 고정을 끈 게시판(상한 0)은 400, 현재 고정 개수가 상한 이상이면 409(첨부 개수 초과와 같은 성질: 입력은 옳고
     * 현재 상태와 충돌). 개수는 게시판 배타 잠금을 쥔 뒤에 센 값이어야 한다(PLAN-board-definition.md PR 3 D3-4).
     */
    private void requirePinAllowed(Board board) {
        int max = board.getPinMaxCount();
        if (max <= 0) {
            throw new InvalidRequestException(Board.PIN_DISABLED_MESSAGE);
        }
        if (postRepository.countByBoardIdAndPinnedTrueAndDeletedFalse(board.getId()) >= max) {
            throw new ConflictException("상단 고정은 최대 " + max + "개까지 가능합니다. 다른 글의 고정을 먼저 해제하세요.");
        }
    }

    /**
     * 대표 이미지를 지정한다 — 그 글의 참조(저장 후 집합)에 있어야 하고(없으면 400, 존재하지 않는 이미지도 참조에서 빠졌으므로 같은 400),
     * 썸네일을 보장한 뒤(디코딩 실패 400·용량 409·자리 없음 503이 이 저장 전체를 롤백한다) 값을 바꾼다. 새 잠금은 없다 — 게시글 행 잠금이 같은 글의
     * 동시 저장을 직렬화하고, 대표 후보는 이 글이 참조 중이라 라이브러리 삭제가 409로 막힌다.
     */
    private void applyCoverImage(Post post, Long coverImageId, Set<Long> referencedImageIds) {
        if (!referencedImageIds.contains(coverImageId)) {
            throw new InvalidRequestException(COVER_NOT_IN_BODY);
        }
        thumbnailService.ensureThumbnail(coverImageId);
        post.changeCoverImage(coverImageId);
    }

    /** 수정용으로 잠근 게시글과 게시판 — 게시판 정책(작성 정책)은 공유 잠금이 돌려준 이 행의 값으로 판정한다. */
    private record LockedPost(Post post, Board board) {
    }

    /**
     * 예약 게시를 허용하지 않는 게시판은 시작·종료 중 하나라도 값이 있는 새 입력을 거부한다. 기존 기간은 계속 유효하고, 기간을 비우는 입력
     * (둘 다 null)과 기간 필드가 없는 요청은 통과한다(PLAN-board-definition.md PR 2 D2-5).
     */
    private static void requirePeriodAllowed(Board board, PostPublishPeriodRequest.Period period) {
        if (period != null && (period.start() != null || period.end() != null)
                && !Boolean.TRUE.equals(board.getPublishPeriodYn())) {
            throw new InvalidRequestException(Board.PUBLISH_PERIOD_DISABLED_MESSAGE);
        }
    }

    static void requireWritable(Board board) {
        if (!Boolean.TRUE.equals(board.getWritableYn())) {
            throw new InvalidRequestException(Board.WRITE_STOPPED_MESSAGE);
        }
    }

    private void requireBoard(Long boardId) {
        boardRepository.findByIdAndDeletedFalse(boardId)
                .orElseThrow(() -> new ResourceNotFoundException(BOARD_NOT_FOUND));
    }

    /**
     * 현재 로그인 관리자의 userId를 반환한다. 인가 통과 후라면 null이 되지 않는 방어 코드지만, null이면 AccessDeniedException(→ 403)으로 처리해
     * 인증 연계 버그가 조용히 작성자 없는 데이터로 이어지는 것을 막는다.
     */
    private String requireCurrentAdminUserId() {
        String userId = adminSecurityService.getCurrentAdminUserId();
        if (userId == null) {
            throw new AccessDeniedException("인증 정보를 확인할 수 없습니다.");
        }
        return userId;
    }

    private static String requireNonBlank(String value, String message) {
        String trimmed = value.trim();
        if (trimmed.isBlank()) {
            throw new InvalidRequestException(message);
        }
        return trimmed;
    }
}
