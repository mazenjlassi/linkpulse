import { Link } from 'react-router-dom';
import { Compass } from 'lucide-react';
import { Logo } from '../components/Logo';
import { useAuth } from '../context/AuthContext';

export function NotFoundPage() {
  const { user } = useAuth();
  return (
    <div className="notfound-page">
      <div className="notfound-card">
        <Logo />
        <div className="notfound-code" aria-hidden="true">
          4<span>0</span>4
        </div>
        <h1>This page went off the grid</h1>
        <p>The page you were looking for doesn&apos;t exist — or the short link behind it was never created.</p>
        <Link to={user ? '/' : '/login'} className="btn btn-primary">
          <Compass size={16} aria-hidden="true" />
          {user ? 'Back to dashboard' : 'Go to sign in'}
        </Link>
      </div>
    </div>
  );
}
