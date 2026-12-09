import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { useState } from 'react';
import { BrowserRouter, Navigate, Route, Routes, useLocation } from 'react-router-dom';
import { SessionProvider, useSession } from '../shared/session/SessionProvider';
import { AppShell } from './AppShell';
import { LoginScreen } from '../features/auth/LoginScreen';
import { RegisterScreen } from '../features/auth/RegisterScreen';
import { JoinScreen } from '../features/membership/JoinScreen';
import { JoinRequestsScreen } from '../features/membership/JoinRequestsScreen';
import { ProposalListScreen } from '../features/proposal/ProposalListScreen';
import { NewProposalScreen } from '../features/proposal/NewProposalScreen';
import { ProposalDetailScreen } from '../features/proposal/ProposalDetailScreen';
import { MembersScreen } from '../features/members/MembersScreen';
import { MemberProfileScreen } from '../features/members/MemberProfileScreen';
import { TaskScreen } from '../features/task/TaskScreen';
import { TaskListScreen } from '../features/task/TaskListScreen';
import { SubtaskScreen } from '../features/subtask/SubtaskScreen';
import { ProfileScreen } from '../features/profile/ProfileScreen';
import { Button, ErrorState, Skeleton } from '../shared/ui/components';

/**
 * Корень веб-клиента.
 *
 * <p>Маршрут решает три состояния: не вошёл — вход и регистрация; вошёл, но
 * не принят — заявка; принят — приложение (`BR-WEB-1`, `BR-WEB-4`). Пока
 * профиль не прочитан, контент не показывается: иначе истёкший токен успел бы
 * мелькнуть чужими данными.
 */
export function App() {
  const [queryClient] = useState(
    () =>
      new QueryClient({
        defaultOptions: {
          queries: {
            // `401` и прочие ответы сервера повторять бессмысленно.
            retry: (failureCount, error) =>
              !(error instanceof Error && 'status' in error) && failureCount < 2,
            refetchOnWindowFocus: true,
          },
        },
      }),
  );

  return (
    <QueryClientProvider client={queryClient}>
      <SessionProvider>
        <BrowserRouter>
          <Root />
        </BrowserRouter>
      </SessionProvider>
    </QueryClientProvider>
  );
}

/**
 * Маршруты по состоянию сессии. Вынесены отдельно: их проверяют тесты в
 * окружении своих провайдеров, без сети и настоящего браузерного адреса.
 */
export function Root() {
  const { state, retrySession, signOut } = useSession();

  if (state.status === 'loading') {
    return (
      <div className="center-screen" role="status" aria-live="polite">
        <div className="auth-card">
          <p className="muted">Загружаем сообщество…</p>
          <Skeleton count={2} />
        </div>
      </div>
    );
  }

  if (state.status === 'offline') {
    // Сохранённый вход цел, но сервер не ответил (`BR-WEB-4`). Стирать токен
    // из-за обрыва связи нельзя: человек повторит, когда связь вернётся.
    return (
      <div className="center-screen">
        <div className="auth-card stack">
          <ErrorState
            message="Нет связи с сервером. Вход сохранён — повторите попытку, пароль вводить не нужно."
            onRetry={() => void retrySession()}
          />
          <div>
            <Button variant="ghost" onClick={signOut}>
              Выйти
            </Button>
          </div>
        </div>
      </div>
    );
  }

  if (state.status === 'anonymous') {
    return <AnonymousRoutes />;
  }

  if (!state.profile.member) {
    // Вне оболочки нет `.app-main`, который держит поля, поэтому обёртка
    // задаёт их сама: иначе заголовок и кнопка «Выйти» упираются в края.
    return (
      <div className="app-plain">
        <Routes>
          <Route path="/join" element={<JoinScreen />} />
          <Route path="*" element={<Navigate to="/join" replace />} />
        </Routes>
      </div>
    );
  }

  return (
    <AppShell>
      <Routes>
        {/* Два раздела — два адреса (`BR-RANK-5`, `BR-WEB-8`). `/` ведёт в
            «Задачи»: раздел «Задачи» первый в навигации. */}
        <Route path="/" element={<Navigate to="/tasks" replace />} />
        <Route path="/tasks" element={<TaskListScreen />} />
        <Route path="/tasks/:taskId" element={<TaskScreen />} />
        <Route path="/tasks/:taskId/subtasks/:subtaskId" element={<SubtaskScreen />} />
        <Route path="/proposals" element={<ProposalListScreen />} />
        <Route path="/proposals/new" element={<NewProposalScreen />} />
        <Route path="/proposals/:proposalId" element={<ProposalDetailScreen />} />
        <Route path="/members" element={<MembersScreen />} />
        <Route path="/members/:userId" element={<MemberProfileScreen />} />
        <Route path="/join-requests" element={<JoinRequestsScreen />} />
        <Route path="/profile" element={<ProfileScreen />} />
        <Route path="/login" element={<Navigate to="/tasks" replace />} />
        <Route path="/register" element={<Navigate to="/tasks" replace />} />
        <Route path="*" element={<Navigate to="/tasks" replace />} />
      </Routes>
    </AppShell>
  );
}

function AnonymousRoutes() {
  const location = useLocation();
  return (
    <Routes>
      <Route path="/login" element={<LoginScreen />} />
      <Route path="/register" element={<RegisterScreen />} />
      <Route
        path="*"
        element={<Navigate to="/login" replace state={{ from: location.pathname }} />}
      />
    </Routes>
  );
}
