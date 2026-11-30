// 임시 기록 탭 : 인터넷이 끊기면 화면 왼쪽에 "임시 기록" 탭이 나타난다
//   탭을 누르면 시트에서 건물을 고르고 내용을 적어 폰에 보관 (사진 · 서버 저장 없음)
//   연결이 돌아와도 보관한 기록이 남아 있으면 탭은 "임시 기록 n" 으로 남고, 그 건물의 현장 기록 화면을 열면 메모칸에 [임시] 로 들어간다
import { useEffect, useMemo, useRef, useState } from 'react';
import { useLocation } from 'react-router-dom';
import { useStore } from '../store/AppStore';
import { Btn, Sheet } from './ui';
import { addTempNote, removeTempNotes, tempLine, useOnline, useTempNotes } from '../lib/tempNotes';
import './TempNotes.css';

/** 지금 보고 있는 건물 (현장 기록 · 길 안내 · 확인 결과 화면) */
function currentBuilding(pathname: string): string | null {
  const m = pathname.match(/^\/(?:record|result)\/([^/]+)/) ?? pathname.match(/^\/route\/[^/]+\/nav\/([^/]+)/);
  return m ? decodeURIComponent(m[1]) : null;
}

export default function TempNotes() {
  const { state, act } = useStore();
  const { pathname } = useLocation();
  const online = useOnline();
  const notes = useTempNotes();
  const [open, setOpen] = useState(false);
  const [bld, setBld] = useState('');
  const [text, setText] = useState('');
  const wasOnline = useRef(online);

  const buildings = useMemo(
    () => Object.values(state.buildings).sort((a, b) => a.dong.localeCompare(b.dong, 'ko')),
    [state.buildings],
  );
  const nameOf = (id: string | null) => (id ? state.buildings[id]?.dong ?? id : '건물 미지정');

  // 연결이 끊기거나 돌아올 때 한 번 알림
  useEffect(() => {
    if (wasOnline.current === online) return;
    wasOnline.current = online;
    if (!online) act.toast('인터넷 연결이 끊겼어요. 왼쪽 "임시 기록" 탭에 적어 두면 폰에 보관돼요.');
    else if (notes.length) act.toast(`연결이 돌아왔어요. 임시 기록 ${notes.length}건은 그 건물의 현장 기록 메모칸에 [임시]로 들어가요.`);
  }, [online, notes.length, act]);

  if (online && !notes.length) return null;

  const openSheet = () => {
    const cur = currentBuilding(pathname);
    setBld(cur && state.buildings[cur] ? cur : '');
    setText('');
    setOpen(true);
  };

  const save = () => {
    if (!text.trim()) { act.toast('내용을 적어 주세요.'); return; }
    if (!addTempNote(bld || null, text)) { act.toast('폰에 보관하지 못했어요. 저장 공간을 확인해 주세요.'); return; }
    act.toast(online ? '임시 기록을 보관했어요.' : '임시 기록을 폰에 보관했어요. 연결이 돌아오면 현장 기록 메모칸에 [임시]로 들어가요.');
    setText('');
  };

  return (
    <>
      <button
        className={`tmp-tab ${online ? '' : 'is-offline'}`}
        onClick={openSheet}
        aria-label={online ? `임시 기록 ${notes.length}건` : '인터넷 연결 끊김, 임시 기록 쓰기'}
      >
        {!online && <span className="tmp-tab__dot" aria-hidden />}
        <span className="tmp-tab__tx">임시 기록</span>
        {notes.length > 0 && <span className="tmp-tab__n">{notes.length}</span>}
      </button>

      {open && (
        <Sheet
          onDismiss={() => setOpen(false)}
          close
          title="임시 기록"
          desc={online ? '인터넷이 연결되어 있어요. 보관한 기록은 그 건물의 현장 기록 메모칸에 [임시]로 들어가요.' : '인터넷 연결이 끊겼어요. 적은 내용은 이 폰에만 보관돼요.'}
          className="tmp"
        >
          <div className="sheet__field">
            <label className="sheet__label" htmlFor="tmpBld">건물</label>
            <select id="tmpBld" className="tmp__select" value={bld} onChange={(e) => setBld(e.target.value)}>
              <option value="">건물 미지정 (현장 기록 화면에서 붙이기)</option>
              {buildings.map((b) => <option key={b.id} value={b.id}>{b.dong}</option>)}
            </select>
          </div>
          <div className="sheet__field">
            <label className="sheet__label" htmlFor="tmpText">내용<small>사진은 보관하지 않아요</small></label>
            <textarea
              id="tmpText"
              className="tmp__text"
              value={text}
              maxLength={2000}
              onChange={(e) => setText(e.target.value)}
              placeholder="예) 반지하 출입구 배수구 막힘, 거주자 부재"
            />
          </div>
          <div className="sheet__btns">
            <Btn variant="ghost" onClick={() => setOpen(false)}>닫기</Btn>
            <Btn variant="primary" onClick={save}>폰에 보관</Btn>
          </div>

          {notes.length > 0 && (
            <div className="sheet__field">
              <p className="sheet__label">보관한 기록<small>{notes.length}건</small></p>
              <ul className="tmp__list">
                {notes.map((n) => (
                  <li key={n.id}>
                    <div className="tmp__item">
                      <span className="tmp__bld">{nameOf(n.buildingId)}</span>
                      <span className="tmp__line">{tempLine(n)}</span>
                    </div>
                    <button className="tmp__del" aria-label="이 임시 기록 지우기" onClick={() => removeTempNotes([n.id])}>×</button>
                  </li>
                ))}
              </ul>
            </div>
          )}
        </Sheet>
      )}
    </>
  );
}
