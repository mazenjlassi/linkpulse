import { useEffect, useState } from 'react';
import { NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom';
import {
  ArrowUpRight,
  LayoutDashboard,
  Link2,
  LogOut,
  Menu,
  ShieldCheck,
  X,
} from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { Logo } from './Logo';
import { Spinner } from './Spinner';

interface NavItem {
  to: string;
  label: string;
  icon: typeof LayoutDashboard;
  end?: boolean;
  adminOnly?: boolean;
}

const NAV_ITEMS: NavItem[] = [
  { to: '/', label: 'Dashboard', icon: LayoutDashboard, end: true },
  { to: '/links', label: 'Links', icon: Link2 },
  { to: '/admin', label: 'Administration', icon: ShieldCheck, adminOnly: true },
];

export function Layout() {
  const { user, logout } = useAuth();
  const location = useLocation();
  const navigate = useNavigate();
  const [sidebarOpen, setSidebarOpen] = useState(false);
  const [signingOut, setSigningOut] = useState(false);

  useEffect(() => {
    setSidebarOpen(false);
  }, [location.pathname]);

  useEffect(() => {
    const handleKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') setSidebarOpen(false);
    };
    window.addEventListener('keydown', handleKey);
    return () => window.removeEventListener('keydown', handleKey);
  }, []);

  if (!user) return null;

  const isActive = (item: NavItem): boolean => {
    if (item.end) return location.pathname === '/';
    return location.pathname === item.to || location.pathname.startsWith(`${item.to}/`);
  };

  const items = NAV_ITEMS.filter((item) => !item.adminOnly || user.role === 'ADMIN');

  const handleLogout = async () => {
    setSigningOut(true);
    try {
      await logout();
      navigate('/login', { replace: true });
    } finally {
      setSigningOut(false);
    }
  };

  return (
    <div className="app-shell">
      <aside className={`sidebar ${sidebarOpen ? 'open' : ''}`} aria-label="Main navigation">
        <div className="sidebar-brand">
          <NavLink to="/" className="brand-link" aria-label="LinkPulse dashboard">
            <Logo />
          </NavLink>
          <button
            type="button"
            className="icon-btn sidebar-close"
            onClick={() => setSidebarOpen(false)}
            aria-label="Close navigation"
          >
            <X size={18} aria-hidden="true" />
          </button>
        </div>

        <div className="sidebar-section-label">Workspace</div>
        <nav className="nav-list">
          {items.map((item) => {
            const Icon = item.icon;
            const active = isActive(item);
            return (
              <NavLink
                key={item.to}
                to={item.to}
                end={item.end}
                className={`nav-item ${active ? 'active' : ''}`}
                aria-current={active ? 'page' : undefined}
              >
                <Icon size={18} aria-hidden="true" />
                <span>{item.label}</span>
              </NavLink>
            );
          })}
        </nav>

        <div className="sidebar-spacer" />

        <div className="sidebar-tip">
          <div className="sidebar-tip-title">
            <span className="pulse-dot" aria-hidden="true" />
            Cache-aside redirects
          </div>
          <p>Links resolve from Redis first and only touch PostgreSQL on a miss.</p>
        </div>

        <div className="sidebar-footer">
          <a className="sidebar-link" href="/swagger-ui.html" target="_blank" rel="noreferrer">
            <ArrowUpRight size={15} aria-hidden="true" />
            API reference (Swagger)
          </a>
          <div className="user-card">
            <span className="avatar" aria-hidden="true">
              {user.email.charAt(0).toUpperCase()}
            </span>
            <div className="user-meta">
              <span className="user-email" title={user.email}>
                {user.email}
              </span>
              <span className={`role-tag ${user.role === 'ADMIN' ? 'role-admin' : ''}`}>{user.role}</span>
            </div>
            <button
              type="button"
              className="icon-btn"
              onClick={handleLogout}
              disabled={signingOut}
              aria-label="Sign out"
              title="Sign out"
            >
              {signingOut ? <Spinner size={16} /> : <LogOut size={17} aria-hidden="true" />}
            </button>
          </div>
        </div>
      </aside>

      {sidebarOpen && <div className="sidebar-backdrop" onClick={() => setSidebarOpen(false)} aria-hidden="true" />}

      <div className="main-column">
        <header className="mobile-topbar">
          <button
            type="button"
            className="icon-btn"
            onClick={() => setSidebarOpen(true)}
            aria-label="Open navigation"
          >
            <Menu size={20} aria-hidden="true" />
          </button>
          <Logo />
        </header>
        <main className="main-content">
          <div className="page-container">
            <Outlet />
          </div>
        </main>
      </div>
    </div>
  );
}
