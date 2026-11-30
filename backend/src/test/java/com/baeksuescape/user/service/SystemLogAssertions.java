package com.baeksuescape.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mockingDetails;

import java.util.List;

import com.baeksuescape.global.log.SystemLogMapper;

// FP-299 N-28-1 시험 도우미 — 가짜 SystemLogMapper에 남긴 시스템 로그를 읽고, 글에 개인정보가 없는지 본다.
final class SystemLogAssertions {

    private SystemLogAssertions() {
    }

    // insertLog 호출을 차례대로 "구분|글|관련 회원" 줄로 꺼낸다(저장이 예외를 던진 호출도 포함).
    static List<String> lines(SystemLogMapper mapper) {
        return mockingDetails(mapper).getInvocations().stream()
                .filter(invocation -> invocation.getMethod().getName().equals("insertLog"))
                .map(invocation -> invocation.getArgument(0) + "|" + invocation.getArgument(2) + "|" + invocation.getArgument(3))
                .toList();
    }

    // 로그 글에 forbidden(이름·이메일·휴대폰·아이디 원문·비밀번호·토큰 등)이 하나도 없어야 한다.
    static void assertNoPersonalData(SystemLogMapper mapper, String... forbidden) {
        for (String line : lines(mapper)) {
            String message = line.split("\\|")[1];
            assertThat(message).as("로그 글").doesNotContain(forbidden);
        }
    }
}
