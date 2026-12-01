package com.baeksuescape.notification.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.concurrent.RejectedExecutionException;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baeksuescape.global.exception.ApiException;
import com.baeksuescape.notification.config.NotificationTaskRunner;
import com.baeksuescape.notification.dto.NotificationCreatedEvent;
import com.baeksuescape.notification.dto.NotificationItemResponse;
import com.baeksuescape.notification.dto.NotificationListResponse;
import com.baeksuescape.notification.dto.NotificationRow;
import com.baeksuescape.notification.mapper.NotificationMapper;

/** FP-284·D-23 본인 알림 조회·읽음 처리와 공통 알림 생성을 맡는다. */
@Service
public class NotificationService {
    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    private static final int MAX_LIST_LIMIT = 50;
    // FP-301·D-23 종류별로 보관하는 최대 개수. 넘으면 읽은 알림부터, 그다음 안 읽은 알림 중 가장 오래된 것부터 지운다.
    private static final int MAX_KEEP_PER_TYPE = 100;
    private static final String COMMENT_NEW = "COMMENT_NEW";
    // FP-301·D-23 묶인 댓글 알림 내용 형식. 개수를 읽어 한 줄에 누적한다.
    // D-23 묶기는 이 정규식으로 옛 문구(개수 없음)와 현재 문구에서 개수를 읽는다. 댓글 알림 문구를 바꾸면 commentContent()와 이 정규식을 함께 고친다.
    private static final Pattern COMMENT_CONTENT = Pattern.compile("「(.*)」에 새 댓글(?:이| (\\d+)개가) 달렸어요\\.");
    private static final Set<String> TYPE_CODES = Set.of("SCORE_NEW", "COMMENT_NEW", "REPORT_RESULT", "WELCOME");

    private final NotificationMapper notificationMapper;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate notificationTransaction;
    private final NotificationTaskRunner notificationTaskRunner;
    private final Clock clock;

    public NotificationService(NotificationMapper notificationMapper, ApplicationEventPublisher eventPublisher,
            @Qualifier("notificationTransaction") TransactionTemplate notificationTransaction,
            @Qualifier("notificationTaskRunner") NotificationTaskRunner notificationTaskRunner, Clock clock) {
        this.notificationMapper = notificationMapper;
        this.eventPublisher = eventPublisher;
        this.notificationTransaction = notificationTransaction;
        this.notificationTaskRunner = notificationTaskRunner;
        this.clock = clock;
    }

    // FP-301·D-23 내 글에 새 댓글이 달렸을 때 글쓴이에게 알린다. 같은 글의 안 읽은 댓글 알림이 있으면 저장 단계에서 개수를 올려 묶는다.
    public void notifyCommentQuietly(long postAuthorId, String titleExcerpt, long postId) {
        notifyQuietly(postAuthorId, COMMENT_NEW, "내 글에 새 댓글이 달렸어요", commentContent(titleExcerpt, 1),
                "/lounge?post=" + postId);
    }

    // FP-301·D-23 커밋 뒤 실행기에 작업을 넘겨 요청 스레드 트랜잭션과 분리하고, 큐 포화도 원 업무에 전파하지 않는다.
    public void notifyQuietly(long userId, String typeCode, String title, String content, String linkUrl) {
        Runnable submit = () -> {
            try {
                notificationTaskRunner.execute(() -> saveQuietly(userId, typeCode, title, content, linkUrl));
            } catch (RejectedExecutionException e) {
                log.warn("알림 생성 작업 폐기 typeCode={} userId={} exception={}", typeCode, userId, e.getClass().getSimpleName());
            } catch (RuntimeException e) {
                log.warn("알림 생성 작업 제출 실패 typeCode={} userId={} exception={}", typeCode, userId,
                        e.getClass().getSimpleName());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    submit.run();
                }
            });
        } else {
            submit.run();
        }
    }

    // FP-301·D-23 저장과 커밋 뒤 알림 생성 이벤트를 실행기 스레드에서 처리해 요청 스레드 커넥션 점유와 분리한다.
    private void saveQuietly(long userId, String typeCode, String title, String content, String linkUrl) {
        try {
            notificationTransaction.execute(status -> create(userId, typeCode, title, content, linkUrl));
        } catch (RuntimeException e) {
            log.warn("알림 생성 실패 typeCode={} userId={} exception={}", typeCode, userId, e.getClass().getSimpleName());
        }
    }
    // FP-300·D-23 기본 목록은 유지하면서 읽지 않음·종류·커서 조건을 적용하고 다음 페이지 유무를 계산한다.
    @Transactional(readOnly = true)
    public NotificationListResponse list(long userId, boolean unreadOnly, String typeCode, Long before, int size) {
        if (size < 1 || size > MAX_LIST_LIMIT || (typeCode != null && !TYPE_CODES.contains(typeCode))
                || (before != null && before <= 0)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "알림 목록 조건을 확인해 주세요.");
        }
        // 헤더 드롭다운 조회(안 읽은 것만·조건 없음)는 목록과 개수를 한 문장으로 받아 같은 시점 기준으로 맞춘다.
        boolean unreadSnapshot = unreadOnly && typeCode == null && before == null;
        List<NotificationRow> rows = unreadSnapshot
                ? notificationMapper.selectUnreadWithTotal(userId, size + 1)
                : notificationMapper.selectFiltered(userId, unreadOnly, typeCode, before, size + 1);
        List<NotificationItemResponse> fetched = rows.stream().map(NotificationService::toResponse).toList();
        boolean hasMore = fetched.size() > size;
        List<NotificationItemResponse> items = hasMore ? fetched.subList(0, size) : fetched;
        long unreadCount = unreadSnapshot
                ? (rows.isEmpty() || rows.get(0).getUnreadTotal() == null ? 0 : rows.get(0).getUnreadTotal())
                : notificationMapper.countUnread(userId);
        return new NotificationListResponse(unreadCount, items, hasMore);
    }

    /** FP-284·D-23 본인 알림을 읽음 처리한다. 정상 갱신 또는 이미 읽은 본인 알림은 성공하고, 본인 소유 행이 없으면 404로 응답한다. */
    @Transactional
    public void markRead(long userId, long notificationId) {
        if (notificationMapper.markRead(userId, notificationId, LocalDateTime.now(clock)) == 0
                && notificationMapper.selectOwned(userId, notificationId) == null) {
            throw notFound();
        }
    }

    /** FP-284·D-23 본인 안 읽은 알림을 모두 읽음 처리하고 변경 건수를 반환한다. */
    @Transactional
    public int markAllRead(long userId) {
        return notificationMapper.markAllRead(userId, LocalDateTime.now(clock));
    }

    /** FP-284·D-23 검증한 알림을 저장하고, 후속 SSE 전달기가 구독할 생성 이벤트를 발행한다. */
    @Transactional
    public NotificationItemResponse create(long userId, String typeCode, String title, String content, String linkUrl) {
        validate(userId, typeCode, title, content, linkUrl);
        // FP-301·D-23 같은 회원의 생성 요청을 잠금으로 줄 세워, 동시에 온 댓글 알림도 서로의 결과를 보고 묶는다.
        notificationMapper.lockRecipient(userId);
        String text = content;
        // FP-301·D-23 같은 글의 안 읽은 댓글 알림이 있으면 개수를 올린 내용으로 바꾸고, 기존 행은 지워 새 행을 목록 맨 위에 둔다.
        if (COMMENT_NEW.equals(typeCode) && linkUrl != null) {
            NotificationRow existing = notificationMapper.selectUnreadByLink(userId, typeCode, linkUrl);
            Matcher matcher = existing == null ? null : COMMENT_CONTENT.matcher(existing.getContent());
            // 조회 뒤 사용자가 먼저 읽었으면 삭제 건수가 0이라 묶지 않고 새 알림을 그대로 둔다.
            if (matcher != null && matcher.matches()
                    && notificationMapper.deleteOwned(userId, existing.getNotificationId()) == 1) {
                // 배포 전 옛 형식("새 댓글이 달렸어요.")은 댓글 한 개를 뜻한다.
                int count = matcher.group(2) == null ? 1 : Integer.parseInt(matcher.group(2));
                text = commentContent(matcher.group(1), count + 1);
            }
        }
        NotificationRow row = new NotificationRow();
        row.setUserId(userId);
        row.setTypeCode(typeCode);
        row.setTitle(title);
        row.setContent(text);
        row.setLinkUrl(linkUrl);
        row.setCreatedAt(LocalDateTime.now(clock));
        notificationMapper.insert(row);
        if (row.getNotificationId() == null) {
            throw new IllegalStateException("알림 저장 결과에 생성된 번호가 없습니다.");
        }
        // FP-301·D-23 종류별 상한을 넘은 만큼 읽은 알림부터 지운다. 방금 저장한 행은 가장 나중이라 남는다.
        long total = notificationMapper.countByType(userId, typeCode);
        if (total > MAX_KEEP_PER_TYPE) {
            notificationMapper.deleteExcessByType(userId, typeCode, total - MAX_KEEP_PER_TYPE);
        }
        NotificationItemResponse response = toResponse(row);
        eventPublisher.publishEvent(new NotificationCreatedEvent(userId, response));
        return response;
    }

    // FP-300·D-23 저장 전에 알림 필수값과 내부 링크 형식·제어문자 미포함을 검증한다.
    private static void validate(long userId, String typeCode, String title, String content, String linkUrl) {
        if (userId <= 0 || typeCode == null || !TYPE_CODES.contains(typeCode)
                || title == null || title.isBlank() || title.length() > 200
                || content == null || content.isBlank() || content.length() > 1000
                || (linkUrl != null && (!linkUrl.startsWith("/") || linkUrl.startsWith("//")
                        || linkUrl.length() > 500 || linkUrl.indexOf('\\') >= 0 || linkUrl.contains("://") || linkUrl.chars().anyMatch(Character::isISOControl)))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "알림 입력값을 확인해 주세요.");
        }
    }

    // FP-301·D-23 댓글 알림 내용을 만든다. 개수가 1이면 "1개"로 쓴다.
    private static String commentContent(String titleExcerpt, int count) {
        return "「" + titleExcerpt + "」에 새 댓글 " + count + "개가 달렸어요.";
    }

    private static NotificationItemResponse toResponse(NotificationRow row) {
        return new NotificationItemResponse(row.getNotificationId(), row.getTypeCode(), row.getTitle(),
                row.getContent(), row.getLinkUrl(), row.getReadAt() != null, row.getCreatedAt());
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "알림을 찾을 수 없습니다.");
    }
}
