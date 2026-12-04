package com.baeksuescape.user.service.email;

// FP-87 N-02-3 인증코드 보내기 — avenue.auth.email.mode(LOG·FIXED·SMTP)에 맞는 구현 하나만 뜬다.
public interface EmailCodeSender {

    // email로 인증코드를 보낸다. purpose는 메일 제목·로그 구분용(SIGNUP·RESET_PASSWORD·CHANGE_EMAIL).
    void send(String email, String code, String purpose);

    // FP-295 유효 시간(초)을 메일에 적는 판 — 발송 흐름은 이것을 부른다. 기본은 위 send(유효 시간을 쓰지 않는 LOG·FIXED·시험용 구현).
    //   SMTP 구현은 실패하면 503 EMAIL_SEND_FAILED(AuthErrors.emailSendFailed)를 던진다. 부르는 쪽 트랜잭션이 인증 기록을 되돌린다.
    default void send(String email, String code, String purpose, int validSeconds) {
        send(email, code, purpose);
    }

    // FP-295 N-01-3 비밀번호 10회 실패로 계정이 잠겼다는 알림(본인 이메일). 기본은 아무것도 하지 않는다.
    //   실패하면 예외를 던지고, 부르는 쪽(AccountLockNotifier)이 삼키고 시스템 로그만 남긴다.
    default void sendAccountLocked(String email) {
    }
}
