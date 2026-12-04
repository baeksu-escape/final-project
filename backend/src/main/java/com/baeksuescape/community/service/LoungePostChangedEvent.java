package com.baeksuescape.community.service;

/**
 * FP-306 라운지 글이 바뀌었다는 알림(작성·수정·삭제·숨김·복구). 받는 쪽(LoungeSearchIndexer)이 커밋 뒤에 검색 색인을 맞춘다.
 * 무엇이 바뀌었는지는 싣지 않는다 — 받는 쪽이 DB에서 그 글을 다시 읽어 판단한다(DB가 원본).
 */
public record LoungePostChangedEvent(long postId) {
}
