/**
 * Holds the raw `Cookie` header the Chrome extension forwards over the control
 * WebSocket. The header is opaque to us: ytmusicapi consumes it as-is, so we
 * never parse or re-serialize it.
 *
 * The extension may push a fresh header at any time; that restarts the TTL so a
 * long-lived session keeps working while the extension is open. When the TTL
 * lapses the manager reports itself invalid and callers surface UNAUTHENTICATED
 * until the extension pushes a new header.
 */
export class CookieManager {
  private cookies: string | null = null;
  private expiresAt = 0;

  constructor(private readonly ttlMs: number) {}

  setCookies(header: string): void {
    const trimmed = typeof header === 'string' ? header.trim() : '';
    if (!trimmed) {
      this.clear();
      return;
    }
    this.cookies = trimmed;
    this.expiresAt = Date.now() + this.ttlMs;
  }

  getCookies(): string | null {
    return this.isValid() ? this.cookies : null;
  }

  isValid(): boolean {
    return this.cookies !== null && Date.now() < this.expiresAt;
  }

  clear(): void {
    this.cookies = null;
    this.expiresAt = 0;
  }
}
