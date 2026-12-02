import * as SecureStore from 'expo-secure-store';
import { Platform } from 'react-native';

/**
 * 사용자가 '서버에서 방 불러오기'에서 고른 서버 방 ID.
 * 고르지 않았거나 가장 최근 방을 골랐으면 null → 동기화할 때 가장 최근 방을 쓴다.
 * 앱을 다시 켜거나 다시 로그인해도 고른 방이 유지되도록 저장해 둔다 (토큰 저장과 같은 방식).
 */

const STORAGE_KEY = 'room.selected';

let current: number | null = null;
let loaded: Promise<void> | null = null;

async function readStored(): Promise<string | null> {
  if (Platform.OS === 'web') {
    try {
      return globalThis.localStorage?.getItem(STORAGE_KEY) ?? null;
    } catch {
      return null;
    }
  }
  return SecureStore.getItemAsync(STORAGE_KEY).catch(() => null);
}

async function writeStored(value: string | null): Promise<void> {
  if (Platform.OS === 'web') {
    try {
      if (value === null) globalThis.localStorage?.removeItem(STORAGE_KEY);
      else globalThis.localStorage?.setItem(STORAGE_KEY, value);
    } catch {
      // 저장소를 못 쓰면 메모리에만 유지
    }
    return;
  }
  await (value === null ? SecureStore.deleteItemAsync(STORAGE_KEY) : SecureStore.setItemAsync(STORAGE_KEY, value)).catch(() => {});
}

/** 저장된 선택을 읽어 온다 (처음 한 번만 읽는다) */
export function loadRoomChoice(): Promise<number | null> {
  loaded ??= readStored().then((raw) => {
    const id = raw ? Number(raw) : NaN;
    current = Number.isInteger(id) ? id : null;
  });
  return loaded.then(() => current);
}

export async function saveRoomChoice(roomId: number | null): Promise<void> {
  current = roomId;
  loaded ??= Promise.resolve();
  await writeStored(roomId === null ? null : String(roomId));
}
