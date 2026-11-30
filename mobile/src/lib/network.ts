// 인터넷 연결 여부 : @capacitor/network
//   앱 = 안드로이드 시스템의 연결 상태를 직접 받는다 (웹뷰의 online / offline 이벤트에 기대지 않음)
//   웹(npm run dev) = 플러그인이 브라우저의 연결 상태로 알려 준다
import { useEffect, useState } from 'react';
import { Network } from '@capacitor/network';

export function useOnline(): boolean {
  const [online, setOnline] = useState(true);
  useEffect(() => {
    let alive = true;
    Network.getStatus().then((s) => { if (alive) setOnline(s.connected); }).catch(() => undefined);
    const sub = Network.addListener('networkStatusChange', (s) => setOnline(s.connected));
    return () => { alive = false; sub.then((h) => h.remove()).catch(() => undefined); };
  }, []);
  return online;
}
