import { useEffect, useMemo, useState } from 'react'
import Button from '../../../common/components/Button.jsx'
import Card from '../../../common/components/Card.jsx'
import Chip from '../../../common/components/Chip.jsx'
import Notice from '../../../common/components/Notice.jsx'
import TextInput from '../../../common/components/TextInput.jsx'
import { useAdminErrorHandler } from '../../admin/useAdminErrorHandler.js'
import { adminConversation, fetchRooms } from '../api/chatApi.js'
import { CHAT_READ_EVENT, SEARCH_MAX, SENDER, formatChatTime } from '../chatConstants.js'
import Conversation from '../components/Conversation.jsx'
import { useChatSignal } from '../useChatSignal.js'
import '../chat.css'

// N-07-3·4 관리자의 1:1 문의 화면 — 왼쪽 문의 목록(최근 메시지 순)에서 하나를 고르면 오른쪽에서 답장한다.
export default function AdminInquiryPage() {
  const tick = useChatSignal()
  const handleAdminError = useAdminErrorHandler()
  // 쪽과 닉네임 검색어. 검색어를 바꾸면 1쪽부터 다시 본다
  const [query, setQuery] = useState({ page: 1, q: '' })
  const [searchText, setSearchText] = useState('')
  // q: data를 읽을 때 쓴 검색어(결과가 없을 때 문구가 다르다)
  const [list, setList] = useState({ data: null, q: '', error: '' })
  const [selected, setSelected] = useState(null)
  // 읽음 처리 뒤에 목록의 안 읽은 개수를 다시 불러오려고 1씩 올린다
  const [readVersion, setReadVersion] = useState(0)

  useEffect(() => {
    const onRead = () => setReadVersion((value) => value + 1)
    window.addEventListener(CHAT_READ_EVENT, onRead)
    return () => window.removeEventListener(CHAT_READ_EVENT, onRead)
  }, [])

  useEffect(() => {
    let alive = true
    fetchRooms(query.page, query.q)
      .then((data) => alive && setList({ data, q: query.q, error: '' }))
      .catch(async (err) => {
        if (await handleAdminError(err)) return
        if (alive) setList((prev) => ({ ...prev, error: err.message }))
      })
    return () => {
      alive = false
    }
  }, [query, tick, readVersion, handleAdminError])

  const roomId = selected?.roomId
  const api = useMemo(() => (roomId == null ? null : adminConversation(roomId)), [roomId])
  const rooms = list.data?.items ?? []
  const totalPages = list.data ? Math.max(1, Math.ceil(list.data.totalCount / list.data.size)) : 1
  const goPage = (page) => setQuery((prev) => ({ ...prev, page }))
  const search = (q) => {
    setSearchText(q)
    setQuery({ page: 1, q })
  }
  const handleSearch = (event) => {
    event.preventDefault()
    search(searchText.trim())
  }

  return (
    <div className="chat-page">
      <div className="page-head">
        <div>
          <p className="page-head__tag">관리자</p>
          <h1 className="page-head__title">1:1 문의</h1>
          <p className="page-head__lead">회원의 문의를 확인하고 답장합니다.</p>
        </div>
      </div>
      <div className="chat-admin">
        <Card title="문의 목록">
          {/* 검색 폼을 div로 감싼다 — 카드 바로 아래에 두면 공통 layout.css의 검색 줄 규칙이 목록까지 가로로 놓는다 */}
          <div>
            <form className="chat-form" onSubmit={handleSearch} role="search">
              <TextInput label="닉네임 검색" value={searchText} onChange={setSearchText} maxLength={SEARCH_MAX} />
              <div className="chat-search__actions">
                {query.q && (
                  <span className="chat-search__reset">
                    <Button size="sm" onClick={() => search('')}>전체 보기</Button>
                  </span>
                )}
                <Button type="submit">검색</Button>
              </div>
            </form>
          </div>
          {list.error && <Notice type="warn">{list.error}</Notice>}
          {!list.data && !list.error && <p className="hint">목록을 불러오는 중입니다.</p>}
          {list.data && rooms.length === 0 && <p className="hint">{list.q ? '검색 결과가 없습니다.' : '접수된 문의가 없습니다.'}</p>}
          <ul className="chat-rooms">
            {rooms.map((room) => (
              <li key={room.roomId}>
                <button type="button" className="chat-room" aria-current={room.roomId === roomId ? 'true' : undefined}
                  onClick={() => setSelected(room)}>
                  <span className="chat-room__name">{room.nickname} {room.locked && <Chip>잠긴 회원</Chip>}</span>
                  <time className="chat-room__time num" dateTime={room.lastMessageAt}>{formatChatTime(room.lastMessageAt)}</time>
                  <span className="chat-room__last">{room.lastMessage}</span>
                  {room.unreadCount > 0 && <span className="chat-badge" aria-label={`안 읽은 메시지 ${room.unreadCount}개`}>{room.unreadCount}</span>}
                </button>
              </li>
            ))}
          </ul>
          {totalPages > 1 && (
            <div className="chat-pager">
              <Button size="sm" disabled={query.page <= 1} onClick={() => goPage(query.page - 1)}>이전</Button>
              <span className="num">{query.page} / {totalPages}</span>
              <Button size="sm" disabled={query.page >= totalPages} onClick={() => goPage(query.page + 1)}>다음</Button>
            </div>
          )}
        </Card>
        <Card title={selected ? `${selected.nickname} 님의 문의` : '대화'}>
          {api
            ? <Conversation key={roomId} api={api} tick={tick} mySide={SENDER.ADMIN} otherName={selected.nickname}
                inputLabel="답장" emptyText="대화 내용이 없습니다." />
            : <p className="hint">왼쪽 목록에서 문의를 고르세요.</p>}
        </Card>
      </div>
    </div>
  )
}
