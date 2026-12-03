package com.cms.admin.inquiry;

import com.cms.admin.inquiry.service.InquiryNotifier;
import com.cms.admin.member.domain.Member;
import com.cms.admin.member.domain.MemberStatus;
import com.cms.admin.member.domain.Role;
import com.cms.admin.member.repository.MemberRepository;
import com.cms.admin.permission.PermissionCache;
import com.cms.support.CmsTestApplication;
import com.cms.support.LockWaitObserver;
import com.cms.support.MariaDbContainerSupport;
import com.cms.support.TestMembers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 새 문의 알림의 수신자 규칙과 대기 상한(PLAN-inquiry.md 쟁점 9, R1-4·R2-2·R3-1·R5-1·R6-1). {@link InquiryNotifier}는 트랜잭션 밖에서 호출되는
 * 진입점이다 — 실제 호출 모양 그대로 시험한다.
 */
@SpringBootTest(classes = CmsTestApplication.class)
class InquiryNotificationIntegrationTest extends MariaDbContainerSupport {

    @Autowired InquiryNotifier notifier;
    @Autowired JdbcTemplate jdbc;
    @Autowired MemberRepository memberRepository;
    @Autowired PermissionCache cache;

    private final List<Long> memberIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM notification WHERE type = 'INQUIRY_RECEIVED'");
    }

    @AfterEach
    void cleanUp() {
        TestMembers.delete(jdbc, memberIds);
        jdbc.update("DELETE FROM notification WHERE type = 'INQUIRY_RECEIVED'");
        cache.invalidate();
    }

    private Member member(String prefix, Role role) {
        Member member = TestMembers.save(memberRepository, prefix, role);
        memberIds.add(member.getId());
        return member;
    }

    private void grant(Member member, String feature, String action) {
        jdbc.update("INSERT INTO member_permission (member_id, feature, action) VALUES (?, ?, ?)", member.getId(), feature, action);
        cache.invalidate();
    }

    private int notifications(Member member) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE member_id = ? AND type = 'INQUIRY_RECEIVED'", Integer.class, member.getId());
    }

    /**
     * 서버 전체에서 {@code max_statement_time} 초과로 끊긴 문장 수. 끊기는 쪽은 앱 풀 커넥션이라 이 연결의 세션 값으로는 볼 수 없어 GLOBAL을 읽는다 —
     * 시험 JVM당 컨테이너 1개·직렬 실행이라 다른 시험의 문장이 섞이지 않는다.
     */
    private long statementTimeouts() {
        return jdbc.queryForObject("SELECT VARIABLE_VALUE FROM information_schema.GLOBAL_STATUS WHERE VARIABLE_NAME = 'MAX_STATEMENT_TIME_EXCEEDED'", Long.class);
    }

    @Test
    @DisplayName("수신자: ACTIVE ADMIN과 INQUIRY/READ 행이 있는 ACTIVE MANAGER만 — 권한 없음·다른 기능·UPDATE만·비ACTIVE·변형 행은 제외")
    void recipients() {
        Member admin = member("pn-admin", Role.ROLE_ADMIN);
        Member lockedAdmin = member("pn-locked", Role.ROLE_ADMIN);
        jdbc.update("UPDATE member SET status = ? WHERE id = ?", MemberStatus.LOCKED.name(), lockedAdmin.getId());
        Member granted = member("pn-granted", Role.ROLE_MANAGER);
        grant(granted, "INQUIRY", "READ");
        Member noGrant = member("pn-nogrant", Role.ROLE_MANAGER);
        Member otherFeature = member("pn-other", Role.ROLE_MANAGER);
        grant(otherFeature, "FAQ", "READ");
        Member updateOnly = member("pn-update", Role.ROLE_MANAGER);
        grant(updateOnly, "INQUIRY", "UPDATE");
        Member lockedManager = member("pn-lockedmgr", Role.ROLE_MANAGER);
        grant(lockedManager, "INQUIRY", "READ");
        jdbc.update("UPDATE member SET status = ? WHERE id = ?", MemberStatus.LOCKED.name(), lockedManager.getId());
        // 기본 콜레이션(general_ci, PAD SPACE)이면 일치해 버리는 변형 행 — 판정기는 이 행을 무시하므로 알림도 가면 안 된다 (R1-4·R2-2)
        List<Member> variants = new ArrayList<>();
        for (String[] variant : new String[][]{{"inquiry", "READ"}, {"INQUIRY", "read"}, {"INQUIRY ", "READ"}, {"INQUIRY", "READ "}}) {
            Member m = member("pn-var", Role.ROLE_MANAGER);
            grant(m, variant[0], variant[1]);
            variants.add(m);
        }

        notifier.notifyReceived();

        assertThat(notifications(admin)).isEqualTo(1);
        assertThat(notifications(granted)).isEqualTo(1);
        assertThat(notifications(lockedAdmin)).as("LOCKED ADMIN").isZero();
        assertThat(notifications(noGrant)).isZero();
        assertThat(notifications(otherFeature)).isZero();
        assertThat(notifications(updateOnly)).as("READ 행 없는 UPDATE").isZero();
        assertThat(notifications(lockedManager)).as("LOCKED MANAGER").isZero();
        for (Member variant : variants) {
            assertThat(notifications(variant)).as("변형 행 회원").isZero();
        }
    }

    @Test
    @DisplayName("대기 상한 (R3-1·R5-1·R6-1): 수신자 회원 행을 서로 다른 트랜잭션이 순차 해제(각 대기 1초 미만, 누적 4초 이상 > 문장 상한 3초)해도 문장 전체 상한에서 끊기고(DB의 max_statement_time 초과 카운터로 확인) 알림은 하나도 남지 않으며 예외는 삼켜진다")
    void lockWaits_areBoundedByStatementTimeout() throws Exception {
        List<Member> admins = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            admins.add(member("pn-lock" + i, Role.ROLE_ADMIN));
        }
        CountDownLatch locksHeld = new CountDownLatch(admins.size());
        CountDownLatch start = new CountDownLatch(1);
        AtomicLong firstHolderConnection = new AtomicLong();
        AtomicReference<Future<Long>> call = new AtomicReference<>();
        List<Thread> holders = new ArrayList<>();
        ExecutorService caller = Executors.newSingleThreadExecutor();
        long timeoutsBefore;
        long elapsedMillis;
        try {
            for (int i = 0; i < admins.size(); i++) {
                long memberId = admins.get(i).getId();
                // 해제 시각은 "알림 문장이 첫 잠금에서 기다리는 것을 관측한 뒤" 기준 0·0.8·…·5.6초. 첫 대기 = 관측 지연(폴링 1회),
                // 이후 대기는 약 0.8초라 개별 락 대기 상한(1초)에 걸리지 않는다. 마지막 해제는 문장 시작 + 3초보다 2.6초 이상 늦다 — 상한 중단이
                // 락 대기 중에 약 1초 늦게(문장 시작 + 4.0~4.05초) 닿는 실행이 있어(실측 32회 중 4회, 이슈 #327), 해제가 문장 시작 + 4초 근처면
                // 중단보다 먼저 끝나 문장이 정상 완료된다(카운터 0). 원인 메커니즘(MariaDB 내부)은 확인하지 않았다.
                long holdMillis = 800L * i;
                boolean first = i == 0;
                Thread holder = new Thread(() -> {
                    try (Connection connection = DriverManager.getConnection(MARIA_DB.getJdbcUrl(), MARIA_DB.getUsername(), MARIA_DB.getPassword())) {
                        connection.setAutoCommit(false);
                        if (first) {
                            try (PreparedStatement id = connection.prepareStatement("SELECT CONNECTION_ID()"); ResultSet rs = id.executeQuery()) {
                                rs.next();
                                firstHolderConnection.set(rs.getLong(1));
                            }
                        }
                        try (PreparedStatement lock = connection.prepareStatement("SELECT id FROM member WHERE id = ? FOR UPDATE")) {
                            lock.setLong(1, memberId);
                            lock.executeQuery();
                        }
                        locksHeld.countDown();
                        start.await();
                        Thread.sleep(holdMillis);       // 관측 시점 기준으로 순차 해제
                        connection.commit();
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                });
                holder.start();
                holders.add(holder);
            }
            assertThat(locksHeld.await(20, TimeUnit.SECONDS)).isTrue();

            timeoutsBefore = statementTimeouts();
            // 해제 시계는 INSERT가 첫 잠금에서 실제로 기다리는 것을 관측한 뒤에 연다(이슈 #327). 예전처럼 호출 직전에 시계를 열면, 부하로 커넥션 획득·앞선
            // SELECT가 1초 넘게 늦어질 때 남은 대기 합이 3초에 못 미쳐 문장이 상한 전에 정상 완료됐다(INSERT 시작을 1.2초 늦춘 재현: 카운터 0, 시작부터
            // 4.0초 — 전체 시험 실패와 같은 모양). 알림 호출은 관측 연결이 첫 조회를 마친 뒤(훅)에 시작한다 — 관측 연결 생성·첫 조회 전 대기가 첫 잠금의
            // 대기 예산(1초)을 먹지 않게, 관측 지연을 폴링 1회분으로 묶는다.
            Callable<Long> notify = () -> {
                long begin = System.nanoTime();
                notifier.notifyReceived();              // 예외가 새면 get()에서 시험이 실패한다
                return (System.nanoTime() - begin) / 1_000_000;
            };
            try {
                // 수신자 INSERT의 FK 검사는 id 오름차순이라 첫 대기는 첫 holder의 잠금이다 — 이 전제가 깨지면 여기서 관측 실패로 드러난다
                new LockWaitObserver(MARIA_DB.getJdbcUrl(), MARIA_DB.getPassword(), () -> call.set(caller.submit(notify)))
                        .awaitWaiterFor(firstHolderConnection.get(), Duration.ofSeconds(20));
            } finally {
                start.countDown();
            }
            assertThat(call.get()).as("알림 호출은 관측의 첫 빈 조회 뒤에 시작됐다").isNotNull();
            elapsedMillis = call.get().get(20, TimeUnit.SECONDS);
        } finally {
            // 준비·관측·호출 어디서 실패해도 holder가 잠금을 쥔 채 남지 않게 연다
            start.countDown();
            caller.shutdownNow();
            caller.awaitTermination(10, TimeUnit.SECONDS);
            for (Thread holder : holders) {
                holder.join(10_000);
            }
        }

        // 직접 증거: DB가 이 문장을 max_statement_time 초과로 끊었다. 개별 락 대기 초과(1205)·정상 완료는 이 카운터를 올리지 않는다.
        // 경과 시간은 부하에 따라 흔들려(전체 시험에서 상한 3초로 끊겨도 4초 이상, 이슈 #287) 판정 근거로 쓰지 않는다.
        assertThat(statementTimeouts() - timeoutsBefore).as("문장 전체 상한(max_statement_time)에서 끊긴 문장 수").isEqualTo(1L);
        assertThat(elapsedMillis).as("기본 락 대기(50초)로 되돌아가는 큰 회귀만 막는 넉넉한 상한").isLessThan(10_000L);
        for (Member admin : admins) {
            assertThat(notifications(admin)).as("끊긴 문장은 일부 행도 남기지 않는다").isZero();
        }
        // 락이 모두 풀린 뒤에는 정상 생성된다
        notifier.notifyReceived();
        for (Member admin : admins) {
            assertThat(notifications(admin)).isEqualTo(1);
        }
    }
}
