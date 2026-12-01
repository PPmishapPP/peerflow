import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react';
import type { ReactNode } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { createApiClient } from '../api/client';
import { ApiError } from '../api/client';
import { createApi } from '../api/api';
import type { Api } from '../api/api';
import { browserTokenStore } from '../api/tokenStore';
import type { TokenStore } from '../api/tokenStore';
import type { Profile } from '../api/types';
import { createRealtimeClient } from '../realtime/realtime';
import type { RealtimeClient } from '../realtime/realtime';
import { clearAvatarCache } from '../ui/avatarCache';

/**
 * Сессия человека (`BR-WEB-4`).
 *
 * <p>Единая точка: здесь токен, профиль, выход и реакция на `401`. Экраны
 * получают только `session`, `api` и `realtime`, поэтому никто не решает
 * «что делать при истечении токена» по-своему.
 */

export type SessionState =
  | { status: 'loading' }
  | { status: 'anonymous' }
  | { status: 'authenticated'; profile: Profile };

export interface SessionContextValue {
  state: SessionState;
  api: Api;
  realtime: RealtimeClient;
  /**
   * Почему сессия закончилась без нажатия «Выйти» — истёк токен или сервер
   * отказал в доступе. Экран входа показывает эту причину (`BR-WEB-4`).
   */
  endedReason: string | null;
  /** Токен появился (после входа или регистрации) — читаем профиль. */
  signedIn(token: string): Promise<void>;
  /**
   * Перечитать профиль после правки (`BR-WEB-10`).
   *
   * <p>Имя и фото видны в шапке и в карточках, поэтому обновляется не только
   * экран профиля: сессия — единственное место, откуда берётся профиль.
   */
  refreshProfile(): Promise<void>;
  signOut(): void;
}

const SessionContext = createContext<SessionContextValue | null>(null);

/** Общая формулировка истечения сессии: один текст на все `401`. */
export const SESSION_EXPIRED_REASON =
  'Сессия истекла. Войдите снова — данные сообщества не показываются без входа.';

export interface SessionProviderProps {
  children: ReactNode;
  /** Подмена для тестов: хранилище, адрес API, транспорт. */
  tokenStore?: TokenStore;
  baseUrl?: string;
  fetchImpl?: typeof fetch;
  realtime?: RealtimeClient;
  /** Готовый API для тестов: сеть не поднимается. */
  apiOverride?: Api;
  onUnauthorized?: () => void;
}

export function SessionProvider({
  children,
  tokenStore = browserTokenStore,
  baseUrl = import.meta.env.VITE_PEERFLOW_API_URL as string | undefined,
  fetchImpl,
  realtime: providedRealtime,
  apiOverride,
  onUnauthorized,
}: SessionProviderProps) {
  const [state, setState] = useState<SessionState>(() =>
    tokenStore.read() ? { status: 'loading' } : { status: 'anonymous' },
  );
  const [endedReason, setEndedReason] = useState<string | null>(null);

  // Свой кэш запросов после выхода: данные прошлого человека не должны
  // оставаться ни на экране, ни в памяти до следующего входа (`BR-WEB-4`).
  const queryClient = useQueryClient();

  const signOutRef = useRef<() => void>(() => {});

  const apiClient = useMemo(
    () =>
      createApiClient({
        tokenStore,
        ...(baseUrl ? { baseUrl } : {}),
        ...(fetchImpl ? { fetchImpl } : {}),
        onUnauthorized: () => {
          signOutRef.current();
          onUnauthorized?.();
        },
      }),
    [tokenStore, baseUrl, fetchImpl, onUnauthorized],
  );

  const api = useMemo(() => apiOverride ?? createApi(apiClient), [apiOverride, apiClient]);
  const realtime = useMemo(
    () => providedRealtime ?? createRealtimeClient({ client: apiClient }),
    [providedRealtime, apiClient],
  );

  const endSession = useCallback(
    (reason: string | null) => {
      realtime.stop();
      tokenStore.clear();
      // Кэш запросов — тоже часть сессии: иначе следующий вошедший на секунду
      // увидел бы список прошлого человека, пока не придёт свой ответ.
      queryClient.clear();
      // Загруженные фото — тоже данные прошлого человека (`BR-WEB-4`).
      clearAvatarCache();
      setEndedReason(reason);
      setState({ status: 'anonymous' });
    },
    [queryClient, realtime, tokenStore],
  );

  /** Выход по кнопке: человек сам решил уйти, объяснять нечего. */
  const signOut = useCallback(() => endSession(null), [endSession]);

  // `401` — не выход по кнопке: человек должен понять, почему его выкинуло.
  signOutRef.current = () => endSession(SESSION_EXPIRED_REASON);

  const loadProfile = useCallback(async () => {
    try {
      const profile = await api.me();
      // Пустой профиль — не «вошёл»: без него показывать нечего.
      if (!profile) {
        endSession(SESSION_EXPIRED_REASON);
        return;
      }
      setEndedReason(null);
      setState({ status: 'authenticated', profile });
    } catch (caught) {
      // `401` уже привёл к выходу в HTTP-слое; прочие ошибки — не повод
      // показывать чужой контент, поэтому тоже уводим ко входу. Но причину
      // называем свою: «нет связи» и «сессия истекла» — разные вещи.
      const unauthorized = caught instanceof ApiError && caught.status === 401;
      endSession(
        unauthorized
          ? SESSION_EXPIRED_REASON
          : 'Не удалось проверить сессию: нет связи с сервером. Войдите, когда связь вернётся.',
      );
    }
  }, [api, endSession]);

  const signedIn = useCallback(
    async (token: string) => {
      tokenStore.write(token);
      setEndedReason(null);
      setState({ status: 'loading' });
      await loadProfile();
    },
    [loadProfile, tokenStore],
  );

  /**
   * Повторное чтение профиля без ухода в «загрузку»: экран не должен
   * схлопываться в скелет из-за правки имени или фото (`BR-WEB-10`).
   */
  const refreshProfile = useCallback(async () => {
    if (state.status !== 'authenticated') {
      return;
    }
    try {
      const profile = await api.me();
      if (profile) {
        setState({ status: 'authenticated', profile });
      }
    } catch {
      // Профиль уже показан — оставляем его. Ошибку назовёт тот, кто правил:
      // у него есть текст отказа и место, куда его вывести.
    }
  }, [api, state.status]);

  // Профиль читается один раз при старте: наличие токена ещё не значит, что
  // он действителен, — это решает сервер.
  useEffect(() => {
    if (!tokenStore.read()) {
      setState({ status: 'anonymous' });
      return;
    }
    setState({ status: 'loading' });
    void loadProfile();
    // Профиль перечитывается только при смене хранилища: смена токена идёт
    // через `signedIn` и явно запрашивает профиль.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [tokenStore]);

  // Живые обновления нужны только вошедшему члену: гостю сервер ответил бы 403.
  useEffect(() => {
    if (state.status !== 'authenticated' || !state.profile.member) {
      realtime.stop();
      return;
    }
    realtime.start();
    return () => realtime.stop();
  }, [state, realtime]);

  const value = useMemo<SessionContextValue>(
    () => ({ state, api, realtime, endedReason, signedIn, refreshProfile, signOut }),
    [state, api, realtime, endedReason, signedIn, refreshProfile, signOut],
  );

  return <SessionContext.Provider value={value}>{children}</SessionContext.Provider>;
}

export function useSession(): SessionContextValue {
  const value = useContext(SessionContext);
  if (!value) {
    throw new Error('useSession вызван вне SessionProvider');
  }
  return value;
}
