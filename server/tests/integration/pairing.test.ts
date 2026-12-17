import express from 'express';
import type { NetworkInterfaceInfo } from 'os';
import request from 'supertest';
import type { AppDeps } from '../../src/app';
import { loadConfig } from '../../src/config';
import { createPairingRouter } from '../../src/routes/pairing';
import { makeHarness } from './helpers';

type Interfaces = NodeJS.Dict<NetworkInterfaceInfo[]>;

function iface(address: string, family: string | number, internal: boolean): NetworkInterfaceInfo {
  return {
    address,
    netmask: '255.255.255.0',
    family: family as NetworkInterfaceInfo['family'],
    mac: '00:00:00:00:00:00',
    internal,
    cidr: `${address}/24`,
  } as NetworkInterfaceInfo;
}

function mount(interfaces: Interfaces, port = 8765) {
  const deps = { config: { ...loadConfig(), port } } as unknown as AppDeps;
  const app = express();
  app.use('/api/pairing', createPairingRouter(deps, { networkInterfaces: () => interfaces }));
  return app;
}

describe('GET /api/pairing', () => {
  test('lists external IPv4 addresses in interface order with the config port', async () => {
    const app = mount({
      lo: [iface('127.0.0.1', 'IPv4', true)],
      eth0: [iface('192.168.1.50', 'IPv4', false), iface('fe80::1', 'IPv6', false)],
      wlan0: [iface('10.0.0.7', 'IPv4', false), iface('192.168.1.50', 'IPv4', false)],
    });

    const res = await request(app).get('/api/pairing');

    expect(res.status).toBe(200);
    expect(res.body).toEqual({ serverUrls: ['http://192.168.1.50:8765', 'http://10.0.0.7:8765'] });
  });

  test('uses the configured port', async () => {
    const app = mount({ eth0: [iface('192.168.1.50', 'IPv4', false)] }, 9000);

    const res = await request(app).get('/api/pairing');

    expect(res.body).toEqual({ serverUrls: ['http://192.168.1.50:9000'] });
  });

  test('accepts the numeric family 4 from older Node typings', async () => {
    const app = mount({ eth0: [iface('172.16.0.5', 4, false)] });

    const res = await request(app).get('/api/pairing');

    expect(res.body.serverUrls).toEqual(['http://172.16.0.5:8765']);
  });

  test('returns an empty list when the machine has no LAN IPv4 address', async () => {
    const loopbackOnly = await request(mount({ lo: [iface('127.0.0.1', 'IPv4', true)] })).get('/api/pairing');
    const none = await request(mount({})).get('/api/pairing');

    expect(loopbackOnly.body).toEqual({ serverUrls: [] });
    expect(none.body).toEqual({ serverUrls: [] });
  });

  test('is mounted by the app and needs no cookies', async () => {
    const { app } = makeHarness({ cookies: null });

    const res = await request(app).get('/api/pairing');

    expect(res.status).toBe(200);
    expect(Array.isArray(res.body.serverUrls)).toBe(true);
    for (const url of res.body.serverUrls) {
      expect(url).toMatch(/^http:\/\/\d+\.\d+\.\d+\.\d+:\d+$/);
    }
  });
});
