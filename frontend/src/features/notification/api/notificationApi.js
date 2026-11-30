import { apiGet, apiPatch } from '../../../common/api/client.js'
import { USE_MOCK } from '../../../common/config/env.js'
import { registerNotificationReadMock } from '../mocks/notificationMockHandlers.js'

// D-23 알림 API 경로 모음이다. 목록(NOTI-01), 읽음(NOTI-02), 모두 읽음(NOTI-03) 경로를 한곳에 둔다(정의서 2-9-1 기준).
export const NOTIFICATION_API = Object.freeze({
  LIST: '/api/members/me/notifications',
  READ_ALL: '/api/members/me/notifications/read-all',
  read: (id) => `/api/members/me/notifications/${encodeURIComponent(id)}/read`,
})

// D-23 알림 목록 조회와 읽음 처리 API를 기존 공통 client로 호출한다.
// D-23 목록 쿼리는 요청된 조건만 추가해 기존 경로와 응답 모양을 유지한다.
export function fetchNotifications({ unreadOnly = false, type, before, size } = {}) {
  const query = new URLSearchParams()
  if (unreadOnly) query.set('unreadOnly', 'true')
  if (type) query.set('type', type)
  if (before != null) query.set('before', String(before))
  if (size != null) query.set('size', String(size))
  const queryText = query.toString()
  return apiGet(queryText ? `${NOTIFICATION_API.LIST}?${queryText}` : NOTIFICATION_API.LIST)
}
// D-23 mock 경로는 정확히 매칭되므로 ID별 읽음 핸들러를 요청 전에 등록한다.
export const markNotificationRead = (id) => {
  if (USE_MOCK) registerNotificationReadMock(id)
  return apiPatch(NOTIFICATION_API.read(id))
}
// D-23 안 읽은 알림을 모두 읽음 처리한다(NOTI-03).
export const markAllNotificationsRead = () => apiPatch(NOTIFICATION_API.READ_ALL)
