// 화면 맨 위 고정 연결 상태 알림
//   끊기면 빨간 바탕 "인터넷 연결 끊어짐" (연결될 때까지 계속)
//   다시 연결되면 초록 바탕 "인터넷 다시 연결됨" → 5초 뒤 사라짐
//   알림이 떠 있는 동안 <html class="net-on"> 으로 각 화면 위쪽 여백을 알림 높이만큼 내린다 (NetBanner.css)
import { useEffect, useState } from 'react';
import { useOnline } from '../lib/network';
import './NetBanner.css';

const SHOW_BACK_MS = 5000;

export default function NetBanner() {
  const online = useOnline();
  const [phase, setPhase] = useState<'off' | 'back' | null>(() => (online ? null : 'off'));

  useEffect(() => {
    if (!online) { setPhase('off'); return; }
    setPhase((p) => (p === 'off' ? 'back' : p));
  }, [online]);

  useEffect(() => {
    if (phase !== 'back') return;
    const t = setTimeout(() => setPhase(null), SHOW_BACK_MS);
    return () => clearTimeout(t);
  }, [phase]);

  useEffect(() => {
    document.documentElement.classList.toggle('net-on', phase !== null);
    return () => document.documentElement.classList.remove('net-on');
  }, [phase]);

  if (!phase) return null;
  return (
    <div className={`netbar netbar--${phase}`} role={phase === 'off' ? 'alert' : 'status'}>
      <span className="netbar__dot" aria-hidden />
      {phase === 'off' ? '인터넷 연결 끊어짐 · 임시 기록 중' : '인터넷 다시 연결됨'}
    </div>
  );
}
