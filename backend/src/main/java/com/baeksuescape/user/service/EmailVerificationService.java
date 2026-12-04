package com.baeksuescape.user.service;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import com.baeksuescape.global.config.AvenueProperties;
import com.baeksuescape.global.exception.ApiException;
import com.baeksuescape.global.exception.ErrorResponse.FieldErrorItem;
import com.baeksuescape.global.log.SystemLogService;
import com.baeksuescape.global.util.PiiCrypto;
import com.baeksuescape.global.util.PiiHmac;
import com.baeksuescape.user.dto.AuthRequests;
import com.baeksuescape.user.dto.AuthResponses;
import com.baeksuescape.user.dto.UserAccount;
import com.baeksuescape.user.dto.VerificationCode;
import com.baeksuescape.user.mapper.UserAccountMapper;
import com.baeksuescape.user.mapper.VerificationCodeMapper;
import com.baeksuescape.user.service.email.EmailCodeSender;

// FP-87 N-02-3·N-03-2·N-04-3 이메일 인증 — AUTH-07 발송, AUTH-08 확인, 그리고 가입·재설정·이메일 변경이 인증 토큰을 한 번 쓰는 일(consume).
// VERIFICATION_CODE에는 이메일 HMAC과 코드 BCrypt 해시만 저장한다(원문 저장 안 함).
@Service
public class EmailVerificationService {

    public static final int CODE_TTL_SECONDS = 300;
    static final int MAX_ATTEMPTS = 5;
    static final String CHANNEL_EMAIL = "EMAIL";

    static final String INVALID_CODE = "INVALID_VERIFICATION_CODE";
    static final String INVALID_CODE_MESSAGE = "인증코드가 올바르지 않거나 만료되었습니다.";
    static final String VERIFICATION_REQUIRED = "EMAIL_VERIFICATION_REQUIRED";
    static final String VERIFICATION_REQUIRED_MESSAGE = "이메일 인증을 다시 진행해 주세요.";

    private final VerificationCodeMapper codeMapper;
    private final UserAccountMapper userMapper;
    private final VerificationTokenService tokenService;
    private final EmailCodeSender sender;
    private final PasswordEncoder passwordEncoder;
    private final PiiHmac hmac;
    // FP-258 재설정 목적 확인에서 가입 이름을 복호화해 입력한 이름과 비교한다.
    private final PiiCrypto crypto;
    private final AvenueProperties properties;
    private final Clock clock;
    private final CodeSendGuard sendGuard;
    // FP-299 N-28-1 발송·비밀번호 찾기 확인 로그(트랜잭션이 끝난 뒤 남긴다).
    private final AuthEventLog authLog;
    private final SecureRandom random = new SecureRandom();

    public EmailVerificationService(VerificationCodeMapper codeMapper, UserAccountMapper userMapper, VerificationTokenService tokenService,
            EmailCodeSender sender, PasswordEncoder passwordEncoder, PiiHmac hmac, PiiCrypto crypto, AvenueProperties properties, Clock clock,
            CodeSendGuard sendGuard, AuthEventLog authLog) {
        this.sendGuard = sendGuard;
        this.authLog = authLog;
        this.crypto = crypto;
        this.codeMapper = codeMapper;
        this.userMapper = userMapper;
        this.tokenService = tokenService;
        this.sender = sender;
        this.passwordEncoder = passwordEncoder;
        this.hmac = hmac;
        this.properties = properties;
        this.clock = clock;
    }

    // AUTH-07 인증코드 발송. 가입·이메일 변경 목적이면 이미 가입된 이메일을 막는다. 재설정 목적은 계정이 있는지 알려 주지 않고 항상 보낸다.
    // FP-258 같은 이메일의 발송은 sendGuard 잠금 안에서 한 트랜잭션으로 한다(동시 요청이 하루 상한을 넘지 않게, 잠금은 커밋 뒤에 푼다).
    // FP-299 N-28-1 보냈으면 잠금·트랜잭션이 끝난 뒤 INFO "인증코드 발송 (이메일·가입)"을 남긴다(이메일·코드는 넣지 않는다). 거절(400·409·429)은 남기지 않는다.
    // FP-295 같은 이메일 재요청 대기(429 CODE_SEND_COOLDOWN)와 SMTP 전체 하루 상한(503 EMAIL_DAILY_LIMIT, WARN 한 줄)을 더했다.
    public AuthResponses.EmailSent send(AuthRequests.EmailSend request) {
        EmailPurpose purpose = purposeOf(request.purpose());
        String email = AccountRules.normalizeEmail(request.email());
        boolean validFormat = purpose.usesNewEmailRule() ? AccountRules.isValidEmail(email) : AccountRules.isBasicEmail(email);
        if (!validFormat) throw invalidEmail();
        String target = hmac.email(email);
        AuthResponses.EmailSent sent;
        try {
            sent = sendGuard.run(CHANNEL_EMAIL, target, () -> sendInGuard(purpose, email, target));
        } catch (ApiException e) {
            // FP-295 전체 하루 상한에 걸린 요청은 운영자가 알 수 있게 WARN 한 줄(트랜잭션이 끝난 뒤, 주소 없이).
            if (AuthErrors.EMAIL_DAILY_LIMIT.equals(e.getCode())) {
                authLog.record(SystemLogService.Type.WARN, AuthService.LOG_SOURCE,
                        dailyLimitLogMessage(properties, "인증코드 보내지 않음 (이메일·" + purposeLabel(purpose) + ")"), null);
            }
            throw e;
        }
        authLog.record(SystemLogService.Type.INFO, AuthService.LOG_SOURCE, "인증코드 발송 (이메일·" + purposeLabel(purpose) + ")", null);
        return sent;
    }

    // 발송 잠금·트랜잭션 안의 검사와 저장·발송. 거절(409·429·503)은 모두 저장 전이라 인증 기록·하루 횟수가 남지 않는다.
    private AuthResponses.EmailSent sendInGuard(EmailPurpose purpose, String email, String target) {
        if (purpose.blocksUsedEmail() && userMapper.countByEmailHmac(target) > 0) throw AuthErrors.duplicateEmail();

        LocalDateTime now = LocalDateTime.now(clock);
        // FP-295 같은 이메일로 마지막 인증코드를 만든 지 대기 시간(기본 60초)이 안 됐으면 429. 목적이 달라도 같이 센다(관리자 번호 제외).
        int wait = properties.getAuth().getEmail().getResendWaitSeconds();
        if (wait > 0) {
            LocalDateTime lastSentAt = codeMapper.selectLatestSentAt(CHANNEL_EMAIL, target);
            if (lastSentAt != null) {
                long remainingMillis = Duration.between(now, lastSentAt.plusSeconds(wait)).toMillis();
                if (remainingMillis > 0) throw AuthErrors.codeSendCooldown(wait, Math.max(1, (remainingMillis + 999) / 1000));
            }
        }
        // FP-258 같은 이메일로 오늘(0시부터) 보낸 횟수가 상한이면 429. 가입 여부와 상관없이 보내는 목적(FIND_ID·RESET_PASSWORD)도 같이 센다.
        if (codeMapper.countSentSince(CHANNEL_EMAIL, target, now.toLocalDate().atStartOfDay()) >= AuthErrors.DAILY_CODE_SEND_LIMIT) {
            throw AuthErrors.codeSendDailyLimit("이메일");
        }
        // FP-295 SMTP 모드에서 서비스 전체 오늘 발송이 상한이면 503(Gmail 계정 정지 방지).
        if (dailyGlobalLimitReached(codeMapper, properties, clock)) throw AuthErrors.emailDailyLimit();
        String code = newCode();
        VerificationCode row = new VerificationCode();
        row.setPurposeCode(purpose.dbCode());
        row.setChannelCode(CHANNEL_EMAIL);
        row.setTargetHmac(target);
        row.setCodeHash(passwordEncoder.encode(code));
        row.setExpiresAt(now.plusSeconds(CODE_TTL_SECONDS));
        row.setCreatedAt(now);
        codeMapper.insertCode(row);
        // FP-295 메일에 유효 시간을 적는다. 발송이 실패하면(503 EMAIL_SEND_FAILED) 이 트랜잭션이 되돌아가 인증 기록·하루 횟수가 남지 않고, 발송 로그도 없다.
        sender.send(email, code, purpose.name(), CODE_TTL_SECONDS);
        return new AuthResponses.EmailSent(CODE_TTL_SECONDS);
    }

    // FP-295 N-02-3 서비스 전체 하루 인증 메일 상한 — SMTP 모드에서 오늘(한국 시간 0시부터) 이메일로 만든 인증 기록 수가 상한 이상이면 true.
    // LOG·FIXED 모드는 메일을 보내지 않으므로 늘 false. 사용자 인증코드·관리자 인증번호·잠금 알림이 함께 쓴다.
    // 수를 센 뒤 저장하기 전에 다른 요청이 들어오면 상한을 몇 통 넘을 수 있다(서버 메모리 잠금은 같은 이메일끼리만 줄을 세운다).
    public static boolean dailyGlobalLimitReached(VerificationCodeMapper codeMapper, AvenueProperties properties, Clock clock) {
        AvenueProperties.Email settings = properties.getAuth().getEmail();
        if (settings.getMode() != AvenueProperties.EmailMode.SMTP) return false;
        LocalDateTime startOfDay = LocalDateTime.now(clock).toLocalDate().atStartOfDay();
        return codeMapper.countChannelSince(CHANNEL_EMAIL, startOfDay) >= settings.getDailyGlobalLimit();
    }

    // FP-295 상한에 걸려 보내지 않았을 때 시스템 로그 WARN 문구. what은 보내지 않은 메일과 가린 아이디(주소 원문 금지).
    public static String dailyLimitLogMessage(AvenueProperties properties, String what) {
        return "인증 메일 하루 발송 상한(" + properties.getAuth().getEmail().getDailyGlobalLimit() + "통) 도달 — " + what;
    }

    // FP-299 로그에 쓰는 인증 목적 이름.
    static String purposeLabel(EmailPurpose purpose) {
        return switch (purpose) {
            case SIGNUP -> "가입";
            case FIND_ID -> "아이디 찾기";
            case RESET_PASSWORD -> "비밀번호 찾기";
            case CHANGE_EMAIL -> "이메일 변경";
        };
    }

    // AUTH-08 인증코드 확인. 같은 목적·대상의 최근 코드만 본다. 틀리면 시도 횟수를 올리고 5회가 되면 그 코드는 쓸 수 없다.
    // 재설정 목적이면 코드가 맞은 뒤 아이디·이메일·이름(FP-258)이 같은 일반 회원이 있는지 보고, 없으면 404(프론트 mock과 같은 순서).
    // FP-297 찾은 회원이 관리자가 잠근 계정이면 423 ACCOUNT_LOCKED_BY_ADMIN.
    // 아이디 찾기(FIND_ID) 목적은 계정을 보지 않는다 — 찾기 요청(AUTH-09)이 토큰을 쓸 때 이름과 함께 확인한다.
    // FP-299 N-28-1 재설정 목적에서 코드를 맞힌 뒤 정보가 맞지 않으면 WARN "비밀번호 찾기 정보 불일치 (ab***)"(입력한 아이디를 가린 값),
    //   관리자가 잠근 계정이면 WARN "비밀번호 찾기 거절 — 관리자 잠금 계정 (ab***)"를 트랜잭션이 끝난 뒤 남긴다.
    //   ApiException이어도 커밋한다(틀린 코드의 시도 횟수를 저장, 예전 @Transactional(noRollbackFor = ApiException.class)과 같음).
    public AuthResponses.EmailVerified verify(AuthRequests.EmailVerify request) {
        return authLog.runCommittingApiErrors(draft -> verifyInTransaction(request, draft));
    }

    private AuthResponses.EmailVerified verifyInTransaction(AuthRequests.EmailVerify request, AuthEventLog.Draft draft) {
        EmailPurpose purpose = purposeOf(request.purpose());
        // FP-258 재설정 목적은 이름을 코드보다 먼저 본다(틀리면 400 name 칸, 시도 횟수는 그대로). FP-297 빈 값·최대 길이만 보고 가입 형식은 보지 않는다.
        if (purpose == EmailPurpose.RESET_PASSWORD) AuthErrors.requireFindName(request.name());
        String email = AccountRules.normalizeEmail(request.email());
        String target = hmac.email(email);
        LocalDateTime now = LocalDateTime.now(clock);

        VerificationCode row = codeMapper.selectLatest(purpose.dbCode(), target);
        boolean usable = row != null && row.getVerifiedAt() == null && row.getAttemptCount() < MAX_ATTEMPTS && row.getExpiresAt().isAfter(now);
        if (!usable) throw invalidCode();
        if (!passwordEncoder.matches(request.code().strip(), row.getCodeHash())) {
            codeMapper.increaseAttempt(row.getVerificationId());
            throw invalidCode();
        }

        Long userId = null;
        if (purpose == EmailPurpose.RESET_PASSWORD) {
            UserAccount account = request.loginId() == null ? null
                    : userMapper.selectUserByLoginIdAndEmailHmac(AccountRules.normalizeLoginId(request.loginId()), target);
            if (account == null || !AccountRules.nameMatches(request.name(), crypto.decrypt(account.getNameEnc()))) {
                draft.set(SystemLogService.Type.WARN, AuthService.LOG_SOURCE,
                        "비밀번호 찾기 정보 불일치 (" + SystemLogService.maskLoginId(AccountRules.normalizeLoginId(request.loginId())) + ")", null);
                throw AuthErrors.accountNotFound();
            }
            // FP-297 관리자가 잠근 회원은 재설정으로 풀 수 없어 여기서 막는다(코드는 사용 처리하지 않는다).
            if (account.isLockedByAdmin()) {
                draft.set(SystemLogService.Type.WARN, AuthService.LOG_SOURCE,
                        "비밀번호 찾기 거절 — 관리자 잠금 계정 (" + SystemLogService.maskLoginId(account.getLoginId()) + ")", account.getUserId());
                throw AuthErrors.accountLockedByAdmin();
            }
            userId = account.getUserId();
        }
        codeMapper.markVerified(row.getVerificationId(), userId, now, now.plus(VerificationTokenService.LIFETIME));
        return new AuthResponses.EmailVerified(tokenService.issue(row.getVerificationId(), purpose.dbCode(), target));
    }

    // 인증 토큰을 한 번 쓴다. 목적·이메일이 토큰과 같아야 하고, expectedUserId를 주면 확인할 때 찾은 계정과도 같아야 한다.
    // 호출하는 쪽의 트랜잭션 안에서 부른다(가입이 실패하면 사용 처리도 되돌아간다).
    public void consume(String token, EmailPurpose purpose, String email, Long expectedUserId) {
        VerificationTokenService.Claim claim = tokenService.parse(token).orElseThrow(EmailVerificationService::verificationRequired);
        String target = hmac.email(AccountRules.normalizeEmail(email));
        if (!claim.purposeCode().equals(purpose.dbCode()) || !claim.targetHmac().equals(target)) throw verificationRequired();
        VerificationCode row = codeMapper.selectById(claim.verificationId());
        if (row == null || !purpose.dbCode().equals(row.getPurposeCode()) || !target.equals(row.getTargetHmac())) throw verificationRequired();
        if (expectedUserId != null && !expectedUserId.equals(row.getUserId())) throw verificationRequired();
        if (codeMapper.consume(claim.verificationId(), LocalDateTime.now(clock)) != 1) throw verificationRequired();
    }

    // 6자리 숫자 코드. FIXED 모드면 고정 코드.
    private String newCode() {
        if (properties.getAuth().getEmail().getMode() == AvenueProperties.EmailMode.FIXED) {
            return properties.getAuth().getEmail().getFixedCode();
        }
        return String.format("%06d", random.nextInt(1_000_000));
    }

    private static EmailPurpose purposeOf(String value) {
        return EmailPurpose.fromRequest(value).orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "인증 목적이 올바르지 않습니다.",
                List.of(new FieldErrorItem("purpose", "인증 목적이 올바르지 않습니다."))));
    }

    private static ApiException invalidEmail() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "이메일 형식이 올바르지 않습니다.",
                List.of(new FieldErrorItem("email", "이메일 형식이 올바르지 않습니다.")));
    }

    private static ApiException invalidCode() {
        return new ApiException(HttpStatus.BAD_REQUEST, INVALID_CODE, INVALID_CODE_MESSAGE);
    }

    static ApiException verificationRequired() {
        return new ApiException(HttpStatus.BAD_REQUEST, VERIFICATION_REQUIRED, VERIFICATION_REQUIRED_MESSAGE);
    }
}
