import type { ReactNode } from 'react';
import { MousePointerClick, ShieldCheck, Zap } from 'lucide-react';
import { Logo } from './Logo';

interface AuthShellProps {
  title: string;
  subtitle: string;
  children: ReactNode;
  footer: ReactNode;
}

const FEATURES = [
  {
    icon: Zap,
    title: 'Redis cache-aside redirects',
    text: 'Hot links are served straight from Redis with jittered TTLs and stampede protection.',
  },
  {
    icon: MousePointerClick,
    title: 'Async click analytics',
    text: 'Redirects answer instantly while clicks are persisted off the request thread.',
  },
  {
    icon: ShieldCheck,
    title: 'Secure by default',
    text: 'JWT access tokens, rotating refresh tokens and per-user rate limits.',
  },
];

export function AuthShell({ title, subtitle, children, footer }: AuthShellProps) {
  return (
    <div className="auth-page">
      <section className="auth-showcase" aria-label="About LinkPulse">
        <div className="auth-showcase-inner">
          <Logo />
          <div className="auth-hero">
            <span className="eyebrow-pill">
              <span className="pulse-dot" aria-hidden="true" />
              URL shortener &amp; click analytics
            </span>
            <h1>
              Short links that
              <br />
              <span className="text-gradient">tell you what happens next.</span>
            </h1>
            <p className="auth-lead">
              Create branded short links, watch traffic in real time, and keep redirects fast with a Redis
              cache-aside layer in front of PostgreSQL.
            </p>
          </div>

          <ul className="auth-features">
            {FEATURES.map((feature) => {
              const Icon = feature.icon;
              return (
                <li key={feature.title}>
                  <span className="auth-feature-icon" aria-hidden="true">
                    <Icon size={18} />
                  </span>
                  <div>
                    <strong>{feature.title}</strong>
                    <p>{feature.text}</p>
                  </div>
                </li>
              );
            })}
          </ul>

          <div className="auth-preview" aria-hidden="true">
            <div className="preview-url">
              <span className="preview-dot" />
              <span className="preview-short">linkpulse.dev/launch-2026</span>
              <span className="preview-pill">302 · cached</span>
            </div>
            <div className="preview-bars">
              {[32, 48, 40, 66, 58, 82, 72, 94, 78, 100, 86, 92].map((height, index) => (
                <span key={index} style={{ height: `${height}%` }} />
              ))}
            </div>
            <div className="preview-foot">
              <span>Redirect hit ratio</span>
              <strong>99.9%</strong>
            </div>
          </div>
        </div>
      </section>

      <section className="auth-panel">
        <div className="auth-card">
          <div className="auth-card-logo">
            <Logo />
          </div>
          <h2>{title}</h2>
          <p className="auth-subtitle">{subtitle}</p>
          {children}
          <div className="auth-footer">{footer}</div>
        </div>
      </section>
    </div>
  );
}
