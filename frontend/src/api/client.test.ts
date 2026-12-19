import { readCookie } from './client';

describe('readCookie', () => {
  it('reads and decodes a cookie by name', () => {
    document.cookie = 'XSRF-TOKEN=a%2Bb';
    expect(readCookie('XSRF-TOKEN')).toBe('a+b');
  });

  it('returns undefined for a missing cookie', () => {
    expect(readCookie('NOPE')).toBeUndefined();
  });
});
