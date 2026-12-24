import { Link, NavLink, Route, Routes } from 'react-router-dom';
import { useAuth } from './lib/auth';
import { AuthPage } from './pages/AuthPage';
import { HomePage } from './pages/HomePage';
import { MatchPage } from './pages/MatchPage';
import { ProfilePage } from './pages/ProfilePage';

export function App() {
  const { user } = useAuth();
  return (
    <>
      <a href="#main" className="sr-only focus:not-sr-only focus:absolute focus:z-10 focus:bg-white focus:p-3">Skip to content</a>
      <header className="on-pitch bg-pitch text-white">
        <nav aria-label="Main" className="mx-auto flex h-14 max-w-6xl items-center gap-6 px-4">
          <Link to="/" className="flex items-center gap-2 font-score text-2xl font-bold">
            <img src="/ball.svg" alt="" className="size-6" />
            Krikbuzz Live
          </Link>
          <NavLink to={user ? '/profile' : '/login'} className="ml-auto max-w-40 truncate py-2 font-semibold underline-offset-4 hover:underline">
            {user ? user.name : 'Log in'}
          </NavLink>
        </nav>
      </header>
      <main id="main">
        <Routes>
          <Route path="/" element={<HomePage />} />
          <Route path="/match/:id" element={<MatchPage />} />
          <Route path="/login" element={<AuthPage key="login" mode="login" />} />
          <Route path="/signup" element={<AuthPage key="signup" mode="signup" />} />
          <Route path="/profile" element={<ProfilePage />} />
          <Route path="*" element={
            <div className="mx-auto max-w-6xl px-4 py-16">
              <h1 className="font-score text-4xl font-bold">Page not found</h1>
              <Link to="/" className="mt-4 inline-block font-semibold text-boundary underline">Go to live matches</Link>
            </div>
          } />
        </Routes>
      </main>
    </>
  );
}
