package com.cms.admin.board.service;

import com.cms.admin.board.domain.Board;
import com.cms.admin.board.domain.Post;
import com.cms.admin.board.dto.request.PostCreateRequest;
import com.cms.admin.board.dto.request.PostPublishPeriodRequest;
import com.cms.admin.board.dto.request.PostSearchRequest;
import com.cms.admin.board.dto.request.PostUpdateRequest;
import com.cms.admin.board.dto.response.PostPageResponse;
import com.cms.admin.board.dto.response.PostResponse;
import com.cms.admin.board.repository.BoardRepository;
import com.cms.admin.board.repository.PostAttachmentRepository;
import com.cms.admin.board.repository.PostRepository;
import com.cms.admin.contentimage.domain.ImageOwnerType;
import com.cms.admin.contentimage.domain.ImageScope;
import com.cms.admin.contentimage.service.ContentImageService;
import com.cms.common.exception.ConflictException;
import com.cms.common.exception.InvalidRequestException;
import com.cms.common.exception.ResourceNotFoundException;
import com.cms.config.auth.AdminSecurityService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 게시글 서비스 단위 시험. 옛 {@code NoticeServiceTest}를 이식했다(공지가 공지 게시판으로 흡수됨, PLAN-notice-to-board.md) — 본문 HTML 계약·
 * 부분 수정·소프트 삭제·첨부 잔존 409·목록 clamp 규칙은 공지와 같고, 게시글은 게시판 소속(행 잠금 조회가 {@code (postId, boardId)}) 검사가 더해진다.
 */
@ExtendWith(MockitoExtension.class)
class PostServiceTest {

    static final Long BOARD_ID = 3L;

    @Mock
    PostRepository postRepository;

    @Mock
    PostAttachmentRepository postAttachmentRepository;

    @Mock
    BoardRepository boardRepository;

    @Mock
    AdminSecurityService adminSecurityService;

    @Mock
    ContentImageService contentImageService;

    /** UTC 2026-09-29 15:00 = KST 2026-09-30 00:00 — 시스템 시각·기본 시간대와 무관하게 저장 시각을 단언한다. */
    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime FIXED_NOW = LocalDateTime.of(2026, 9, 30, 0, 0);

    @Spy
    Clock clock = Clock.fixed(Instant.parse("2026-09-29T15:00:00Z"), KST);

    @InjectMocks
    PostService postService;

    /** 수정·삭제를 하는 관리자 — 작성자(admin01)와 다르게 두어 최종 수정자가 바뀌는지 본다. 생성 시험은 admin01로 덮어쓴다. */
    static final String EDITOR_ID = "editor01";

    @BeforeEach
    void currentAdmin() {
        lenient().when(adminSecurityService.getCurrentAdminUserId()).thenReturn(EDITOR_ID);
    }

    private Board board() {
        return Board.builder().id(BOARD_ID).name("공지사항").publicYn(true).attachmentYn(true).deleted(false).build();
    }

    private Post existingPost() {
        LocalDateTime now = LocalDateTime.now();
        return Post.builder()
                .id(1L)
                .boardId(BOARD_ID)
                .title("기존 제목")
                .content("<p>기존 본문</p>")
                .useYn(true)
                .deleted(false)
                .authorId("admin01")
                .createDate(now)
                .updateDate(now)
                .build();
    }

    /** 게시판이 살아 있다고 가정(수정·삭제·조회의 게시판 미삭제 확인). */
    private void boardAlive() {
        lenient().when(boardRepository.findByIdAndDeletedFalse(BOARD_ID)).thenReturn(Optional.of(board()));
        // 수정은 게시판을 FOR SHARE로 읽는다(쓰기 중지 판정과 전환 직렬화) — 삭제는 잠금 없는 읽기라 둘 다 준비한다
        lenient().when(boardRepository.findByIdAndDeletedFalseForShare(BOARD_ID)).thenReturn(Optional.of(board()));
    }

    private void givenSaveEchoesWithId() {
        given(adminSecurityService.getCurrentAdminUserId()).willReturn("admin01");
        given(boardRepository.findByIdAndDeletedFalseForShare(BOARD_ID)).willReturn(Optional.of(board()));
        given(postRepository.save(any(Post.class))).willAnswer(invocation -> {
            Post p = invocation.getArgument(0);
            return Post.builder().id(7L).boardId(p.getBoardId()).title(p.getTitle()).content(p.getContent()).useYn(p.getUseYn())
                    .deleted(p.getDeleted()).authorId(p.getAuthorId()).createDate(p.getCreateDate())
                    .updateDate(p.getUpdateDate()).updaterId(p.getUpdaterId()).build();
        });
    }

    // ===================== createPost =====================

    @Test
    @DisplayName("생성 성공 시 author가 자동 채워지고 useYn 누락 시 true로 기본화되며 게시판 공유 잠금으로 확인한다")
    void createPost_success_authorAutoFilled_defaultUseYnTrue() {
        givenSaveEchoesWithId();

        PostResponse response = postService.createPost(BOARD_ID, PostCreateRequest.builder()
                .title("글 제목").content("<p>글 본문</p>").contentFormat("HTML").build());

        assertEquals("admin01", response.getAuthorId());
        assertTrue(response.getUseYn());
        verify(boardRepository).findByIdAndDeletedFalseForShare(BOARD_ID);

        ArgumentCaptor<Post> captor = ArgumentCaptor.forClass(Post.class);
        verify(postRepository).save(captor.capture());
        assertEquals(BOARD_ID, captor.getValue().getBoardId());
        assertFalse(captor.getValue().getDeleted());
        // 저장 시각은 주입된 KST Clock에서 나오며 createDate == updateDate
        assertEquals(FIXED_NOW, captor.getValue().getCreateDate());
        assertEquals(FIXED_NOW, captor.getValue().getUpdateDate());
        // 최종 수정자는 생성 시 작성자 — updateDate를 만든 사람이다(null은 V5 이전 글만)
        assertEquals("admin01", captor.getValue().getUpdaterId());
        assertEquals("admin01", response.getUpdaterId());
    }

    @Test
    @DisplayName("삭제됐거나 없는 게시판에는 생성할 수 없다 — 404이고 저장하지 않는다")
    void createPost_boardMissing_notFound() {
        given(adminSecurityService.getCurrentAdminUserId()).willReturn("admin01");
        given(boardRepository.findByIdAndDeletedFalseForShare(BOARD_ID)).willReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> postService.createPost(BOARD_ID,
                PostCreateRequest.builder().title("제목").content("<p>본문</p>").contentFormat("HTML").build()));
        verify(postRepository, never()).save(any());
    }

    // ===================== 본문 HTML 계약 (PLAN-html-editor.md) =====================

    @Test
    @DisplayName("생성 시 본문은 sanitize되어 저장되고 이미지 참조가 게시글 ID·게시판 출처로 교체된다")
    void createPost_sanitizesAndReplacesRefs() {
        givenSaveEchoesWithId();
        PostCreateRequest request = PostCreateRequest.builder()
                .title("제목")
                .content("<p onclick=\"x\">안녕<script>alert(1)</script><img src=\"/content-images/3\"><img src=\"https://evil.test/a.png\"></p>")
                .contentFormat("HTML")
                .build();

        postService.createPost(BOARD_ID, request);

        ArgumentCaptor<Post> captor = ArgumentCaptor.forClass(Post.class);
        verify(postRepository).save(captor.capture());
        assertEquals("<p>안녕<img src=\"/content-images/3\"></p>", captor.getValue().getContent());
        verify(contentImageService).replaceRefs(ImageOwnerType.POST, 7L, ImageScope.BOARD, BOARD_ID, java.util.Set.of(3L), true);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "TEXT", "html"})
    @DisplayName("형식 표식이 HTML이 아니면 400(배포 전 평문 편집 화면 차단, R2-2)")
    void createPost_missingFormat_invalidRequest(String format) {
        given(adminSecurityService.getCurrentAdminUserId()).willReturn("admin01");
        PostCreateRequest request = PostCreateRequest.builder()
                .title("제목").content("<h2>안내</h2>").contentFormat(format).build();

        InvalidRequestException e = assertThrows(InvalidRequestException.class, () -> postService.createPost(BOARD_ID, request));
        assertTrue(e.getMessage().contains("새로고침"));
        verify(postRepository, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"<p><br></p>", "<p>&nbsp;</p>", "<script>x</script>", "<p><img src=\"https://evil.test/a.png\"></p>"})
    @DisplayName("보이는 텍스트도 이미지도 없는 본문은 400")
    void createPost_blankHtml_invalidRequest(String content) {
        given(adminSecurityService.getCurrentAdminUserId()).willReturn("admin01");
        PostCreateRequest request = PostCreateRequest.builder()
                .title("제목").content(content).contentFormat("HTML").build();

        assertThrows(InvalidRequestException.class, () -> postService.createPost(BOARD_ID, request));
    }

    @Test
    @DisplayName("이미지만 있는 본문은 허용된다")
    void createPost_imageOnly_allowed() {
        givenSaveEchoesWithId();
        PostCreateRequest request = PostCreateRequest.builder()
                .title("제목").content("<p><img src=\"/content-images/1\"></p>").contentFormat("HTML").build();

        postService.createPost(BOARD_ID, request);

        verify(postRepository).save(any(Post.class));
    }

    @Test
    @DisplayName("보이는 텍스트 10,001자는 허용, 10,002자는 400(공백도 정규화 없이 센다)")
    void createPost_textLengthBoundary() {
        givenSaveEchoesWithId();
        // "<p>" + 10,000자 + "</p>" = 10,000 + 블록 종료 1 = 10,001
        PostCreateRequest atLimit = PostCreateRequest.builder()
                .title("제목").content("<p>" + "가".repeat(10_000) + "</p>").contentFormat("HTML").build();
        postService.createPost(BOARD_ID, atLimit);

        PostCreateRequest overBySpaces = PostCreateRequest.builder()
                .title("제목").content("<p>A" + " ".repeat(9_999) + "B</p>").contentFormat("HTML").build();
        assertThrows(InvalidRequestException.class, () -> postService.createPost(BOARD_ID, overBySpaces));
    }

    @Test
    @DisplayName("정리된 HTML이 200,000바이트를 넘으면 400")
    void createPost_tooManyBytes_invalidRequest() {
        given(adminSecurityService.getCurrentAdminUserId()).willReturn("admin01");
        // 글자 수는 상한 안(1,000개 링크 × 1자)이지만 링크 마크업으로 바이트가 넘친다
        String links = "<a href=\"https://example.com/" + "x".repeat(150) + "\">a</a>";
        PostCreateRequest request = PostCreateRequest.builder()
                .title("제목").content("<p>" + links.repeat(1_000) + "</p>").contentFormat("HTML").build();

        InvalidRequestException e = assertThrows(InvalidRequestException.class, () -> postService.createPost(BOARD_ID, request));
        assertTrue(e.getMessage().contains("서식"));
    }

    @Test
    @DisplayName("useYn만 바꾸는 PATCH는 형식 표식 없이 허용되고 참조를 건드리지 않는다")
    void updatePost_useYnOnly_noFormatNeeded() {
        Post target = existingPost();
        boardAlive();
        given(postRepository.findByIdAndBoardIdAndDeletedFalseForUpdate(1L, BOARD_ID)).willReturn(Optional.of(target));

        postService.updatePost(BOARD_ID, 1L, PostUpdateRequest.builder().useYn(false).build());

        assertFalse(target.getUseYn());
        verify(contentImageService, never()).replaceRefs(any(), any(), any(), any(), any(), anyBoolean());
    }

    @Test
    @DisplayName("본문 수정은 형식 표식이 필요하고, 성공 시 참조를 교체한다")
    void updatePost_content_requiresFormatAndReplacesRefs() {
        Post target = existingPost();
        boardAlive();
        given(postRepository.findByIdAndBoardIdAndDeletedFalseForUpdate(1L, BOARD_ID)).willReturn(Optional.of(target));

        assertThrows(InvalidRequestException.class,
                () -> postService.updatePost(BOARD_ID, 1L, PostUpdateRequest.builder().content("<p>새 본문</p>").build()));

        postService.updatePost(BOARD_ID, 1L, PostUpdateRequest.builder()
                .content("<p>새 본문<img src=\"/content-images/9\"></p>").contentFormat("HTML").build());

        assertEquals("<p>새 본문<img src=\"/content-images/9\"></p>", target.getContent());
        verify(contentImageService).replaceRefs(ImageOwnerType.POST, 1L, ImageScope.BOARD, BOARD_ID, java.util.Set.of(9L), true);
    }

    @Test
    @DisplayName("응답 본문은 출력 시에도 sanitize된다(저장 경로 밖 데이터 방어)")
    void response_sanitizesStoredContent() {
        Post tainted = Post.builder().id(1L).boardId(BOARD_ID).title("t").content("<p>x<img src=x onerror=alert(1)></p><script>y</script>")
                .useYn(true).deleted(false).authorId("a").build();
        boardAlive();
        given(postRepository.findByIdAndBoardIdAndDeletedFalse(1L, BOARD_ID)).willReturn(Optional.of(tainted));

        assertEquals("<p>x</p>", postService.getPost(BOARD_ID, 1L).getContent());
    }

    @Test
    @DisplayName("author를 확인할 수 없으면 AccessDeniedException")
    void createPost_authorNull_accessDenied() {
        given(adminSecurityService.getCurrentAdminUserId()).willReturn(null);

        PostCreateRequest request = PostCreateRequest.builder()
                .title("글 제목").content("<p>글 본문</p>").contentFormat("HTML").build();

        assertThrows(AccessDeniedException.class, () -> postService.createPost(BOARD_ID, request));
        verify(postRepository, never()).save(any());
    }

    // ===================== updatePost =====================

    @Test
    @DisplayName("수정 성공 — null 필드는 기존값 유지, 게시글 락 조회 메서드를 사용한다")
    void updatePost_success_partialUpdate_usesLockQuery() {
        Post target = existingPost();
        boardAlive();
        given(postRepository.findByIdAndBoardIdAndDeletedFalseForUpdate(1L, BOARD_ID)).willReturn(Optional.of(target));

        PostResponse response = postService.updatePost(BOARD_ID, 1L, PostUpdateRequest.builder().title("변경된 제목").build());

        assertEquals("변경된 제목", response.getTitle());
        assertEquals("<p>기존 본문</p>", response.getContent());
        assertEquals(FIXED_NOW, target.getUpdateDate()); // 수정 시각은 주입된 KST Clock
        verify(postRepository).findByIdAndBoardIdAndDeletedFalseForUpdate(1L, BOARD_ID);
        // 최종 수정자는 현재 관리자로 바뀌고 작성자는 그대로다
        assertEquals(EDITOR_ID, target.getUpdaterId());
        assertEquals(EDITOR_ID, response.getUpdaterId());
        assertEquals("admin01", response.getAuthorId());
    }

    @Test
    @DisplayName("수정: 현재 관리자를 알 수 없으면 403이고 게시글 잠금 조회 전에 끝난다")
    void updatePost_noCurrentAdmin_accessDeniedBeforeLock() {
        given(adminSecurityService.getCurrentAdminUserId()).willReturn(null);

        assertThrows(AccessDeniedException.class,
                () -> postService.updatePost(BOARD_ID, 1L, PostUpdateRequest.builder().title("변경").build()));
        verify(postRepository, never()).findByIdAndBoardIdAndDeletedFalseForUpdate(anyLong(), anyLong());
    }

    @Test
    @DisplayName("값이 온 title이 공백이면 400 INVALID_REQUEST")
    void updatePost_blankTitle_invalidRequest() {
        given(postRepository.findByIdAndBoardIdAndDeletedFalseForUpdate(1L, BOARD_ID)).willReturn(Optional.of(existingPost()));
        boardAlive();

        PostUpdateRequest request = PostUpdateRequest.builder().title("   ").build();

        assertThrows(InvalidRequestException.class, () -> postService.updatePost(BOARD_ID, 1L, request));
    }

    @Test
    @DisplayName("title·content·useYn 전체가 null인 PATCH는 400 INVALID_REQUEST — 락 조회보다 먼저 거부된다")
    void updatePost_allFieldsNull_invalidRequest() {
        PostUpdateRequest request = PostUpdateRequest.builder().build();

        assertThrows(InvalidRequestException.class, () -> postService.updatePost(BOARD_ID, 1L, request));
        verify(postRepository, never()).findByIdAndBoardIdAndDeletedFalseForUpdate(anyLong(), anyLong());
    }

    @Test
    @DisplayName("존재하지 않거나 이미 삭제된(또는 다른 게시판의) 게시글 수정 시 404")
    void updatePost_notFound() {
        given(postRepository.findByIdAndBoardIdAndDeletedFalseForUpdate(99L, BOARD_ID)).willReturn(Optional.empty());

        PostUpdateRequest request = PostUpdateRequest.builder().title("변경").build();

        assertThrows(ResourceNotFoundException.class, () -> postService.updatePost(BOARD_ID, 99L, request));
    }

    @Test
    @DisplayName("삭제된 게시판의 게시글은 수정할 수 없다 — 404")
    void updatePost_boardDeleted_notFound() {
        given(postRepository.findByIdAndBoardIdAndDeletedFalseForUpdate(1L, BOARD_ID)).willReturn(Optional.of(existingPost()));
        given(boardRepository.findByIdAndDeletedFalseForShare(BOARD_ID)).willReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> postService.updatePost(BOARD_ID, 1L, PostUpdateRequest.builder().title("변경").build()));
    }

    // ===================== deletePost =====================

    @Test
    @DisplayName("삭제 성공 — deleted=true로 전환되고 락 조회 메서드를 사용하며 응답을 반환한다")
    void deletePost_success_softDelete_usesLockQuery_returnsResponse() {
        Post target = existingPost();
        boardAlive();
        given(postRepository.findByIdAndBoardIdAndDeletedFalseForUpdate(1L, BOARD_ID)).willReturn(Optional.of(target));

        PostResponse response = postService.deletePost(BOARD_ID, 1L);

        assertEquals(1L, response.getId());
        assertTrue(target.getDeleted());
        assertEquals(FIXED_NOW, target.getUpdateDate()); // 삭제 시각도 주입된 KST Clock
        verify(postRepository).findByIdAndBoardIdAndDeletedFalseForUpdate(1L, BOARD_ID);
        assertEquals(EDITOR_ID, target.getUpdaterId(), "삭제도 수정 시각과 함께 최종 수정자를 남긴다");
    }

    @Test
    @DisplayName("삭제: 현재 관리자를 알 수 없으면 403이고 게시글 잠금 조회 전에 끝난다")
    void deletePost_noCurrentAdmin_accessDeniedBeforeLock() {
        given(adminSecurityService.getCurrentAdminUserId()).willReturn(null);

        assertThrows(AccessDeniedException.class, () -> postService.deletePost(BOARD_ID, 1L));
        verify(postRepository, never()).findByIdAndBoardIdAndDeletedFalseForUpdate(anyLong(), anyLong());
    }

    @Test
    @DisplayName("존재하지 않거나 이미 삭제된 게시글 삭제 시 404")
    void deletePost_notFound() {
        given(postRepository.findByIdAndBoardIdAndDeletedFalseForUpdate(99L, BOARD_ID)).willReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> postService.deletePost(BOARD_ID, 99L));
    }

    @Test
    @DisplayName("첨부파일이 남아있으면 409 ConflictException — 오펀 방지(쟁점 14)")
    void deletePost_hasAttachments_conflict() {
        Post target = existingPost();
        boardAlive();
        given(postRepository.findByIdAndBoardIdAndDeletedFalseForUpdate(1L, BOARD_ID)).willReturn(Optional.of(target));
        given(postAttachmentRepository.countByPostId(1L)).willReturn(2L);

        assertThrows(ConflictException.class, () -> postService.deletePost(BOARD_ID, 1L));
        assertFalse(target.getDeleted());
    }

    // ===================== restorePost (PLAN-post-trash.md) =====================

    private Post deletedPost() {
        Post post = existingPost();
        post.softDelete("deleter01", LocalDateTime.of(2026, 9, 1, 0, 0));
        post.update(null, null, true, true, "deleter01", LocalDateTime.of(2026, 9, 1, 0, 0));   // 삭제 전 노출·고정 상태를 흉내
        return post;
    }

    @Test
    @DisplayName("복원 성공 — 삭제된 글 잠금 조회 뒤 게시판 공유 잠금을 읽고, 비노출·고정 해제로 되살리며 복원자·주입된 Clock 시각을 남긴다")
    void restorePost_success_hiddenUnpinnedAndStamped() {
        Post target = deletedPost();
        boardAlive();
        given(postRepository.findByIdAndBoardIdAndDeletedTrueForUpdate(1L, BOARD_ID)).willReturn(Optional.of(target));

        PostResponse response = postService.restorePost(BOARD_ID, 1L);

        assertFalse(target.getDeleted());
        assertFalse(target.getUseYn(), "항상 비노출로 복원");
        assertFalse(target.getPinned(), "고정은 해제");
        assertEquals(EDITOR_ID, target.getUpdaterId());
        assertEquals(FIXED_NOW, target.getUpdateDate());
        assertEquals(1L, response.getId());
        // 잠금 순서 — 게시글 X 다음 게시판 S(수정과 같은 방향), 일반 읽기 조회는 쓰지 않는다
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(postRepository, boardRepository);
        order.verify(postRepository).findByIdAndBoardIdAndDeletedTrueForUpdate(1L, BOARD_ID);
        order.verify(boardRepository).findByIdAndDeletedFalseForShare(BOARD_ID);
        verify(boardRepository, never()).findByIdAndDeletedFalse(anyLong());
    }

    @Test
    @DisplayName("복원: 현재 관리자를 알 수 없으면 403이고 게시글 잠금 조회 전에 끝난다")
    void restorePost_noCurrentAdmin_accessDeniedBeforeLock() {
        given(adminSecurityService.getCurrentAdminUserId()).willReturn(null);

        assertThrows(AccessDeniedException.class, () -> postService.restorePost(BOARD_ID, 1L));
        verify(postRepository, never()).findByIdAndBoardIdAndDeletedTrueForUpdate(anyLong(), anyLong());
    }

    @Test
    @DisplayName("복원: 삭제된 글이 없으면(살아 있는 글·다른 게시판·이미 복원) 404이고 게시판 잠금은 잡지 않는다")
    void restorePost_notFound() {
        given(postRepository.findByIdAndBoardIdAndDeletedTrueForUpdate(99L, BOARD_ID)).willReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> postService.restorePost(BOARD_ID, 99L));
        verify(boardRepository, never()).findByIdAndDeletedFalseForShare(anyLong());
    }

    @Test
    @DisplayName("복원: 삭제된 게시판이면 404, 글은 삭제된 채로 남는다")
    void restorePost_deletedBoard_notFound() {
        Post target = deletedPost();
        given(postRepository.findByIdAndBoardIdAndDeletedTrueForUpdate(1L, BOARD_ID)).willReturn(Optional.of(target));
        given(boardRepository.findByIdAndDeletedFalseForShare(BOARD_ID)).willReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> postService.restorePost(BOARD_ID, 1L));
        assertTrue(target.getDeleted());
    }

    @Test
    @DisplayName("복원: 쓰기 중지 게시판은 — 공유 잠금이 돌려준 행의 값으로 판정해 — 400이고 글은 삭제된 채로 남는다")
    void restorePost_writeStopped_badRequestUsingLockedRow() {
        Post target = deletedPost();
        Board stopped = Board.builder().id(BOARD_ID).name("보관").publicYn(true).attachmentYn(true).deleted(false).writableYn(false).build();
        given(postRepository.findByIdAndBoardIdAndDeletedTrueForUpdate(1L, BOARD_ID)).willReturn(Optional.of(target));
        given(boardRepository.findByIdAndDeletedFalseForShare(BOARD_ID)).willReturn(Optional.of(stopped));

        assertThrows(InvalidRequestException.class, () -> postService.restorePost(BOARD_ID, 1L));
        assertTrue(target.getDeleted());
    }

    // ===================== getPost =====================

    @Test
    @DisplayName("존재하지 않는 게시글 조회 시 404")
    void getPost_notFound() {
        boardAlive();
        given(postRepository.findByIdAndBoardIdAndDeletedFalse(99L, BOARD_ID)).willReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> postService.getPost(BOARD_ID, 99L));
    }

    @Test
    @DisplayName("삭제됐거나 없는 게시판의 게시글 조회는 404")
    void getPost_boardMissing_notFound() {
        given(boardRepository.findByIdAndDeletedFalse(BOARD_ID)).willReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> postService.getPost(BOARD_ID, 1L));
    }

    @Test
    @DisplayName("게시글 상세 조회 성공 시 본문을 포함해 반환한다")
    void getPost_success() {
        boardAlive();
        given(postRepository.findByIdAndBoardIdAndDeletedFalse(1L, BOARD_ID)).willReturn(Optional.of(existingPost()));

        PostResponse response = postService.getPost(BOARD_ID, 1L);

        assertEquals("<p>기존 본문</p>", response.getContent());
    }

    // ===================== getPosts =====================

    @Test
    @DisplayName("목록 조회는 요약 DTO(본문 제외)로 매핑된다")
    void getPosts_summaryMapping() {
        boardAlive();
        Page<Post> page = new PageImpl<>(List.of(existingPost()), PageRequest.of(0, 20), 1);
        given(postRepository.searchPosts(any(), any(), any())).willReturn(page);

        PostPageResponse response = postService.getPosts(BOARD_ID, PostSearchRequest.builder().build(), PageRequest.of(0, 20));

        assertEquals(1, response.getContent().size());
        assertEquals("기존 제목", response.getContent().get(0).getTitle());
    }

    @Test
    @DisplayName("size가 100을 초과하면 100으로 clamp되어 Repository에 전달된다")
    void getPosts_sizeClamp_over100() {
        boardAlive();
        given(postRepository.searchPosts(any(), any(), any()))
                .willReturn(new PageImpl<>(List.of(), PageRequest.of(0, 100), 0));

        Pageable requested = PageRequest.of(2, 200, Sort.by("title").ascending());
        postService.getPosts(BOARD_ID, PostSearchRequest.builder().build(), requested);

        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(postRepository).searchPosts(any(), any(), captor.capture());

        Pageable effective = captor.getValue();
        assertEquals(100, effective.getPageSize());
        assertEquals(2, effective.getPageNumber());
        assertEquals(Sort.by("title").ascending(), effective.getSort());
    }

    @Test
    @DisplayName("size가 100 이하면 clamp 없이 원래 Pageable이 그대로 전달된다")
    void getPosts_sizeWithinLimit_unchanged() {
        boardAlive();
        given(postRepository.searchPosts(any(), any(), any()))
                .willReturn(new PageImpl<>(List.of(), PageRequest.of(0, 50), 0));

        Pageable requested = PageRequest.of(0, 50);
        postService.getPosts(BOARD_ID, PostSearchRequest.builder().build(), requested);

        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(postRepository).searchPosts(any(), any(), captor.capture());

        assertEquals(requested, captor.getValue());
    }

    @Test
    @DisplayName("목록은 조회할 게시판이 삭제됐거나 없으면 404이고 게시글 저장소를 조회하지 않는다")
    void getPosts_boardMissing_notFound() {
        given(boardRepository.findByIdAndDeletedFalse(BOARD_ID)).willReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> postService.getPosts(BOARD_ID, PostSearchRequest.builder().build(), PageRequest.of(0, 20)));
        verify(postRepository, never()).searchPosts(any(), any(), any());
    }

    // ===================== 작성 정책 (PLAN-board-definition.md PR 2) =====================

    private Board policyBoard(boolean bodyImageYn, boolean publishPeriodYn) {
        return Board.builder().id(BOARD_ID).name("공지사항").publicYn(true).attachmentYn(true).deleted(false)
                .bodyImageYn(bodyImageYn).publishPeriodYn(publishPeriodYn).build();
    }

    private static PostCreateRequest createWithPeriod(PostPublishPeriodRequest period) {
        return PostCreateRequest.builder().title("제목").content("<p>본문</p>").contentFormat("HTML").publishPeriod(period).build();
    }

    @Test
    @DisplayName("생성: 예약 게시를 끈 게시판에서 시작 또는 종료가 있는 기간은 400이고 저장하지 않는다")
    void createPost_periodDisabled_rejectsSetPeriod() {
        given(adminSecurityService.getCurrentAdminUserId()).willReturn("admin01");
        given(boardRepository.findByIdAndDeletedFalseForShare(BOARD_ID)).willReturn(Optional.of(policyBoard(true, false)));

        for (PostPublishPeriodRequest period : new PostPublishPeriodRequest[] {
                new PostPublishPeriodRequest("2026-12-01T00:00", null),
                new PostPublishPeriodRequest(null, "2026-12-31T00:00"),
                new PostPublishPeriodRequest("2026-12-01T00:00", "2026-12-31T00:00")}) {
            InvalidRequestException e = assertThrows(InvalidRequestException.class, () -> postService.createPost(BOARD_ID, createWithPeriod(period)));
            assertEquals(Board.PUBLISH_PERIOD_DISABLED_MESSAGE, e.getMessage());
        }
        verify(postRepository, never()).save(any());
    }

    @Test
    @DisplayName("생성: 예약 게시를 끈 게시판도 기간 없음·빈 기간 객체({})는 통과한다")
    void createPost_periodDisabled_allowsNoPeriod() {
        given(adminSecurityService.getCurrentAdminUserId()).willReturn("admin01");
        given(boardRepository.findByIdAndDeletedFalseForShare(BOARD_ID)).willReturn(Optional.of(policyBoard(true, false)));
        given(postRepository.save(any(Post.class))).willAnswer(invocation -> invocation.getArgument(0));

        postService.createPost(BOARD_ID, createWithPeriod(null));
        postService.createPost(BOARD_ID, createWithPeriod(new PostPublishPeriodRequest(null, null)));
        verify(postRepository, org.mockito.Mockito.times(2)).save(any(Post.class));
    }

    @Test
    @DisplayName("수정: 예약 게시를 끈 게시판은 기간 설정 400, 비우기({})와 기간 필드 없는 수정은 통과 — 기존 기간은 그대로다")
    void updatePost_periodDisabled_clearAllowedSetRejected() {
        Post target = existingPost();
        target.changePublishPeriod(LocalDateTime.of(2026, 12, 1, 0, 0), null);
        given(boardRepository.findByIdAndDeletedFalseForShare(BOARD_ID)).willReturn(Optional.of(policyBoard(true, false)));
        given(postRepository.findByIdAndBoardIdAndDeletedFalseForUpdate(1L, BOARD_ID)).willReturn(Optional.of(target));

        assertThrows(InvalidRequestException.class, () -> postService.updatePost(BOARD_ID, 1L, PostUpdateRequest.builder()
                .publishPeriod(new PostPublishPeriodRequest("2027-01-01T00:00", null)).build()));
        assertEquals(LocalDateTime.of(2026, 12, 1, 0, 0), target.getPublishStart());

        postService.updatePost(BOARD_ID, 1L, PostUpdateRequest.builder().title("제목만 수정").build());
        assertEquals("제목만 수정", target.getTitle());
        assertEquals(LocalDateTime.of(2026, 12, 1, 0, 0), target.getPublishStart());

        postService.updatePost(BOARD_ID, 1L, PostUpdateRequest.builder().publishPeriod(new PostPublishPeriodRequest(null, null)).build());
        assertEquals(null, target.getPublishStart());
    }

    @Test
    @DisplayName("본문 이미지를 끈 게시판: 생성·수정이 replaceRefs에 allowNewImages=false를 넘긴다")
    void bodyImagePolicy_passedToReplaceRefs() {
        given(adminSecurityService.getCurrentAdminUserId()).willReturn("admin01");
        given(boardRepository.findByIdAndDeletedFalseForShare(BOARD_ID)).willReturn(Optional.of(policyBoard(false, true)));
        given(postRepository.save(any(Post.class))).willAnswer(invocation -> {
            Post p = invocation.getArgument(0);
            return Post.builder().id(7L).boardId(p.getBoardId()).title(p.getTitle()).content(p.getContent()).useYn(p.getUseYn())
                    .deleted(false).authorId("admin01").createDate(p.getCreateDate()).updateDate(p.getUpdateDate()).build();
        });

        postService.createPost(BOARD_ID, createWithPeriod(null));
        verify(contentImageService).replaceRefs(ImageOwnerType.POST, 7L, ImageScope.BOARD, BOARD_ID, java.util.Set.of(), false);

        Post target = existingPost();
        given(postRepository.findByIdAndBoardIdAndDeletedFalseForUpdate(1L, BOARD_ID)).willReturn(Optional.of(target));
        postService.updatePost(BOARD_ID, 1L, PostUpdateRequest.builder().content("<p>글자만</p>").contentFormat("HTML").build());
        verify(contentImageService).replaceRefs(ImageOwnerType.POST, 1L, ImageScope.BOARD, BOARD_ID, java.util.Set.of(), false);
    }

    @Test
    @DisplayName("정책 판정은 게시판 공유 잠금이 돌려준 행의 값을 쓴다 — 잠금 없는 읽기가 다른 값을 돌려줘도 영향이 없다")
    void policyReadFromLockedBoardRow() {
        Post target = existingPost();
        // 잠금 없는 읽기는 예약 허용, 잠금(FOR SHARE) 읽기는 예약 금지 — 판정은 잠금 읽기 값을 따라야 한다
        lenient().when(boardRepository.findByIdAndDeletedFalse(BOARD_ID)).thenReturn(Optional.of(policyBoard(true, true)));
        given(boardRepository.findByIdAndDeletedFalseForShare(BOARD_ID)).willReturn(Optional.of(policyBoard(true, false)));
        given(postRepository.findByIdAndBoardIdAndDeletedFalseForUpdate(1L, BOARD_ID)).willReturn(Optional.of(target));

        assertThrows(InvalidRequestException.class, () -> postService.updatePost(BOARD_ID, 1L, PostUpdateRequest.builder()
                .publishPeriod(new PostPublishPeriodRequest("2027-01-01T00:00", null)).build()));
    }

    // ===================== 상단 고정 (PLAN-board-definition.md PR 3) =====================

    private Board pinBoard(int pinMaxCount) {
        return Board.builder().id(BOARD_ID).name("공지사항").publicYn(true).attachmentYn(true).deleted(false).pinMaxCount(pinMaxCount).build();
    }

    private static PostCreateRequest createPinned(Boolean pinned) {
        return PostCreateRequest.builder().title("제목").content("<p>본문</p>").contentFormat("HTML").pinned(pinned).build();
    }

    private void saveEchoesPinned() {
        given(postRepository.save(any(Post.class))).willAnswer(invocation -> {
            Post p = invocation.getArgument(0);
            return Post.builder().id(7L).boardId(p.getBoardId()).title(p.getTitle()).content(p.getContent()).useYn(p.getUseYn())
                    .pinned(p.getPinned()).deleted(false).authorId("admin01").createDate(p.getCreateDate()).updateDate(p.getUpdateDate()).build();
        });
    }

    @Test
    @DisplayName("생성: 고정하지 않는 요청(누락·false)은 게시판을 공유 잠금으로 읽고 개수를 세지 않는다")
    void createPost_notPinned_sharedLockNoCount() {
        given(adminSecurityService.getCurrentAdminUserId()).willReturn("admin01");
        given(boardRepository.findByIdAndDeletedFalseForShare(BOARD_ID)).willReturn(Optional.of(pinBoard(2)));
        saveEchoesPinned();

        postService.createPost(BOARD_ID, createPinned(null));
        postService.createPost(BOARD_ID, createPinned(false));

        verify(boardRepository, never()).findByIdAndDeletedFalseForUpdate(any());
        verify(postRepository, never()).countByBoardIdAndPinnedTrueAndDeletedFalse(any());
    }

    @Test
    @DisplayName("생성: 고정하는 요청은 게시판을 배타 잠금(FOR UPDATE)으로 읽고, 잠금 뒤에 개수를 세며, 상한 미만이면 pinned로 저장한다")
    void createPost_pinned_exclusiveLockThenCount() {
        given(adminSecurityService.getCurrentAdminUserId()).willReturn("admin01");
        given(boardRepository.findByIdAndDeletedFalseForUpdate(BOARD_ID)).willReturn(Optional.of(pinBoard(2)));
        given(postRepository.countByBoardIdAndPinnedTrueAndDeletedFalse(BOARD_ID)).willReturn(1L);
        saveEchoesPinned();

        PostResponse response = postService.createPost(BOARD_ID, createPinned(true));

        assertTrue(response.getPinned());
        verify(boardRepository, never()).findByIdAndDeletedFalseForShare(any());
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(boardRepository, postRepository);
        order.verify(boardRepository).findByIdAndDeletedFalseForUpdate(BOARD_ID);
        order.verify(postRepository).countByBoardIdAndPinnedTrueAndDeletedFalse(BOARD_ID);
    }

    @Test
    @DisplayName("생성: 고정을 끈 게시판(상한 0)은 400(개수를 세지 않음), 개수가 상한 이상이면 409이고 둘 다 저장하지 않는다")
    void createPost_pinRejected() {
        given(adminSecurityService.getCurrentAdminUserId()).willReturn("admin01");
        given(boardRepository.findByIdAndDeletedFalseForUpdate(BOARD_ID)).willReturn(Optional.of(pinBoard(0)), Optional.of(pinBoard(2)));

        InvalidRequestException disabled = assertThrows(InvalidRequestException.class, () -> postService.createPost(BOARD_ID, createPinned(true)));
        assertEquals(Board.PIN_DISABLED_MESSAGE, disabled.getMessage());
        verify(postRepository, never()).countByBoardIdAndPinnedTrueAndDeletedFalse(any());

        given(postRepository.countByBoardIdAndPinnedTrueAndDeletedFalse(BOARD_ID)).willReturn(2L);
        assertThrows(ConflictException.class, () -> postService.createPost(BOARD_ID, createPinned(true)));
        verify(postRepository, never()).save(any());
    }

    @Test
    @DisplayName("생성: 판정 순서는 쓰기 중지 → 예약 → 고정 — 쓰기 중지 게시판은 고정 판정(개수 조회)까지 가지 않는다")
    void createPost_writeStoppedBeforePin() {
        given(adminSecurityService.getCurrentAdminUserId()).willReturn("admin01");
        Board stopped = Board.builder().id(BOARD_ID).name("보관").publicYn(true).attachmentYn(true).deleted(false)
                .pinMaxCount(2).writableYn(false).build();
        given(boardRepository.findByIdAndDeletedFalseForUpdate(BOARD_ID)).willReturn(Optional.of(stopped));

        InvalidRequestException e = assertThrows(InvalidRequestException.class, () -> postService.createPost(BOARD_ID, createPinned(true)));
        assertEquals(Board.WRITE_STOPPED_MESSAGE, e.getMessage());
        verify(postRepository, never()).countByBoardIdAndPinnedTrueAndDeletedFalse(any());
    }

    @Test
    @DisplayName("수정: 고정 요청은 게시글 잠금 뒤 게시판을 배타 잠금으로 읽고, 고정 아닌 글은 상한 미만일 때만 고정한다")
    void updatePost_pin_exclusiveLockAndLimit() {
        Post target = existingPost();
        given(postRepository.findByIdAndBoardIdAndDeletedFalseForUpdate(1L, BOARD_ID)).willReturn(Optional.of(target));
        given(boardRepository.findByIdAndDeletedFalseForUpdate(BOARD_ID)).willReturn(Optional.of(pinBoard(1)));
        given(postRepository.countByBoardIdAndPinnedTrueAndDeletedFalse(BOARD_ID)).willReturn(1L, 0L);

        assertThrows(ConflictException.class, () -> postService.updatePost(BOARD_ID, 1L, PostUpdateRequest.builder().pinned(true).build()));
        assertEquals(false, target.getPinned());

        postService.updatePost(BOARD_ID, 1L, PostUpdateRequest.builder().pinned(true).build());
        assertEquals(true, target.getPinned());
        verify(boardRepository, never()).findByIdAndDeletedFalseForShare(any());
    }

    @Test
    @DisplayName("수정: 이미 고정된 글에 true는 개수를 세지 않고 통과하며(상한을 낮춘 뒤에도), 해제는 고정을 끈 게시판에서도 통과한다")
    void updatePost_alreadyPinnedAndUnpin() {
        Post target = existingPost();
        target.update(null, null, null, true, "admin01", FIXED_NOW);
        given(postRepository.findByIdAndBoardIdAndDeletedFalseForUpdate(1L, BOARD_ID)).willReturn(Optional.of(target));
        given(boardRepository.findByIdAndDeletedFalseForUpdate(BOARD_ID)).willReturn(Optional.of(pinBoard(0)));
        lenient().when(boardRepository.findByIdAndDeletedFalseForShare(BOARD_ID)).thenReturn(Optional.of(pinBoard(0)));

        postService.updatePost(BOARD_ID, 1L, PostUpdateRequest.builder().pinned(true).build());
        verify(postRepository, never()).countByBoardIdAndPinnedTrueAndDeletedFalse(any());
        assertEquals(true, target.getPinned());

        postService.updatePost(BOARD_ID, 1L, PostUpdateRequest.builder().pinned(false).build());
        assertEquals(false, target.getPinned());
        verify(postRepository, never()).countByBoardIdAndPinnedTrueAndDeletedFalse(any());
    }

    @Test
    @DisplayName("수정: 고정 필드가 없는 수정은 게시판을 공유 잠금으로 읽고 고정 상태를 건드리지 않는다")
    void updatePost_withoutPinned_sharedLockKeepsPin() {
        Post target = existingPost();
        target.update(null, null, null, true, "admin01", FIXED_NOW);
        boardAlive();
        given(postRepository.findByIdAndBoardIdAndDeletedFalseForUpdate(1L, BOARD_ID)).willReturn(Optional.of(target));

        postService.updatePost(BOARD_ID, 1L, PostUpdateRequest.builder().title("제목만").build());

        assertEquals("제목만", target.getTitle());
        assertEquals(true, target.getPinned());
        verify(boardRepository, never()).findByIdAndDeletedFalseForUpdate(any());
    }

    @Test
    @DisplayName("고정만 보낸 수정은 변경할 필드가 있는 요청이다 (빈 요청은 여전히 400)")
    void updatePost_pinnedOnlyIsAChange() {
        assertThrows(InvalidRequestException.class, () -> postService.updatePost(BOARD_ID, 1L, PostUpdateRequest.builder().build()));
        verify(postRepository, never()).findByIdAndBoardIdAndDeletedFalseForUpdate(any(), any());
    }
}
