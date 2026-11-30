package com.baeksuescape.notification.config;

import org.springframework.beans.factory.DisposableBean;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/** FP-301·D-23 알림 저장 작업을 전용 스레드 풀에 넘기고, 앱 종료 때 그 풀을 정리한다. */
public class NotificationTaskRunner implements DisposableBean {
    private final ThreadPoolTaskExecutor executor;

    public NotificationTaskRunner(ThreadPoolTaskExecutor executor) {
        this.executor = executor;
    }

    // FP-301·D-23 작업을 큐에 넣는다. 큐가 가득 차면 TaskRejectedException이 그대로 올라오므로 호출부가 처리한다.
    public void execute(Runnable task) {
        executor.execute(task);
    }

    // FP-301·D-23 스프링 종료 때 실행 중인 스레드 풀을 닫는다.
    @Override
    public void destroy() {
        executor.destroy();
    }
}
