// Shared test bootstrap: keep env deterministic so one test file's env changes
// cannot leak into another's assertions.
beforeEach(() => {
  delete process.env.PORT;
  delete process.env.PYTHON_PATH;
  delete process.env.COOKIE_TTL_MS;
  delete process.env.WS_PING_INTERVAL_MS;
  delete process.env.WS_PONG_TIMEOUT_MS;
  delete process.env.LOG_LEVEL;
});
