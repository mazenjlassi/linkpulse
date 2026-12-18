// Types mirroring the LinkPulse backend DTOs.

export type Role = 'USER' | 'ADMIN';

export interface User {
  id: number;
  email: string;
  role: Role;
  enabled: boolean;
  createdAt: string;
}

export interface TokenPair {
  accessToken: string;
  refreshToken: string;
  tokenType: string;
  expiresIn: number;
}

export interface ApiErrorPayload {
  timestamp?: string;
  status?: number;
  error?: string;
  message?: string;
  path?: string;
  details?: Record<string, string>;
}

export interface PageResponse<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  last: boolean;
}

export interface ShortUrl {
  id: number;
  shortUrl: string;
  shortCode: string;
  originalUrl: string;
  title: string | null;
  active: boolean;
  expired: boolean;
  totalClicks: number;
  expiresAt: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface DailyClicks {
  date: string;
  clicks: number;
}

export interface HourlyClicks {
  hour: number;
  clicks: number;
}

export interface BreakdownItem {
  name: string;
  clicks: number;
}

export type DeviceType = 'DESKTOP' | 'MOBILE' | 'TABLET' | 'BOT' | 'OTHER';
export type Browser = 'CHROME' | 'FIREFOX' | 'SAFARI' | 'EDGE' | 'OPERA' | 'OTHER';
export type OperatingSystem = 'WINDOWS' | 'MACOS' | 'LINUX' | 'ANDROID' | 'IOS' | 'OTHER';

export interface RecentClick {
  clickedAt: string;
  referrer: string | null;
  deviceType: DeviceType;
  browser: Browser;
  operatingSystem: OperatingSystem;
  shortCode: string;
}

export interface TopLink {
  id: number;
  shortCode: string;
  originalUrl: string;
  clicks: number;
}

export interface DashboardAnalytics {
  totalLinks: number;
  activeLinks: number;
  totalClicks: number;
  from: string;
  to: string;
  clicksInPeriod: number;
  averageClicksPerDay: number;
  clicksPerDay: DailyClicks[];
  topLinks: TopLink[];
  recentClicks: RecentClick[];
}

export interface LinkAnalytics {
  linkId: number;
  shortCode: string;
  originalUrl: string;
  totalClicks: number;
  from: string;
  to: string;
  clicksInPeriod: number;
  averageClicksPerDay: number;
  clicksPerDay: DailyClicks[];
  clicksPerHour: HourlyClicks[];
  byDevice: BreakdownItem[];
  byBrowser: BreakdownItem[];
  byOs: BreakdownItem[];
  byReferrer: BreakdownItem[];
  recentClicks: RecentClick[];
}

export interface AdminUser {
  id: number;
  email: string;
  role: Role;
  enabled: boolean;
  createdAt: string;
}

export interface AdminUrl {
  id: number;
  shortCode: string;
  originalUrl: string;
  title: string | null;
  ownerId: number;
  ownerEmail: string;
  active: boolean;
  expired: boolean;
  totalClicks: number;
  expiresAt: string | null;
  createdAt: string;
}

export interface AdminStats {
  totalUsers: number;
  enabledUsers: number;
  totalLinks: number;
  activeLinks: number;
  totalClicks: number;
  clicksToday: number;
  redirectCache: {
    enabled: boolean;
    hits: number;
    misses: number;
    hitRatio: number;
    dbLoads: number;
    stampedeWaits: number;
    stampedeFallbacks: number;
    cacheErrors: number;
  };
  analyticsCache: {
    hits: number;
    misses: number;
    hitRatio: number;
  };
  clickPipeline: {
    asyncEnabled: boolean;
    recorded: number;
    dropped: number;
    failed: number;
  };
  rateLimiter: {
    rejected: number;
    failOpen: number;
  };
  redis: {
    usedMemoryHuman: string | null;
    connectedClients: number | null;
    uptimeSeconds: number | null;
  };
  topLinks: TopLink[];
}

export interface DateRange {
  from: string;
  to: string;
}
