import { CookieManager } from '../../src/auth/cookie-manager';

describe('CookieManager', () => {
  afterEach(() => {
    jest.useRealTimers();
  });

  test('stores and returns the raw cookie header', () => {
    const mgr = new CookieManager(3_600_000);
    expect(mgr.isValid()).toBe(false);
    expect(mgr.getCookies()).toBeNull();

    mgr.setCookies('SID=abc; HSID=def');

    expect(mgr.getCookies()).toBe('SID=abc; HSID=def');
    expect(mgr.isValid()).toBe(true);
  });

  test('expires after the TTL elapses', () => {
    jest.useFakeTimers();
    const mgr = new CookieManager(1_000);
    mgr.setCookies('SID=abc');

    jest.advanceTimersByTime(999);
    expect(mgr.isValid()).toBe(true);

    jest.advanceTimersByTime(2);
    expect(mgr.isValid()).toBe(false);
    expect(mgr.getCookies()).toBeNull();
  });

  test('re-setting the header restarts the TTL', () => {
    jest.useFakeTimers();
    const mgr = new CookieManager(1_000);
    mgr.setCookies('SID=old');

    jest.advanceTimersByTime(900);
    mgr.setCookies('SID=new');
    jest.advanceTimersByTime(900);

    expect(mgr.getCookies()).toBe('SID=new');
  });

  test('clear() drops the header immediately', () => {
    const mgr = new CookieManager(3_600_000);
    mgr.setCookies('SID=abc');
    mgr.clear();

    expect(mgr.isValid()).toBe(false);
    expect(mgr.getCookies()).toBeNull();
  });
});
